// A clip source (feature 009, research R5; data-model.md §6): one decoder on an imported asset and the fifo the disk
// streamer fills ahead of the playhead so the callback only pops. Shared by every clip of the asset (the Kotlin
// registry keeps one handle per asset), so a pop names the source frame it wants and the source re-positions itself.
#ifndef TEMBRA_TIMELINE_CLIP_SOURCE_H
#define TEMBRA_TIMELINE_CLIP_SOURCE_H

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <functional>
#include <memory>
#include <string>
#include <vector>

#include "tembra_engine.h"
#include "timeline/audio_decoder.h"
#include "timeline/spsc_fifo.h"
#include "timeline/stretch_reader.h"

namespace tembra {

/**
 * Producer side (the DiskStreamer's thread, or the control thread while the readers are inactive, serialised by the
 * streamer's work mutex): prime(frame) seeks, empties the fifo and fills it; refill() tops it up. Consumer side (the
 * callback only): pop(frame, n, out) reads n frames that start at source frame [frame]. When the fifo already holds
 * that frame further on, the gap is skipped; when it does not, the source parks itself (it renders silence and touches
 * the fifo no more) and posts a request the streamer answers with a prime. A prime bumps a generation the consumer
 * acquires before it reads again, so the producer's reset never races a read. Nothing here allocates after
 * construction; pop and park are the only members the callback uses and both are bounded by the block size.
 *
 * A source plays at one speed at a time (contracts/clip-tempo.md): at 1 the decoder's own frames, otherwise the frames
 * of a StretchReader, counted in the stretched stream. The speed travels with every prime and every request, and a pop
 * at another speed than the fifo was primed for parks as a pop at a missing frame does. The first stretched prime
 * allocates the stretcher, on the producer's side.
 *
 * The repeat (feature 014; contracts/engine-c-abi-v12.md "Renderer rules" 15): after a wrap the callback reads a
 * source from a head, frames decoded ahead of the wrap that it is handed through takeHead(), and from the fifo where
 * the head ends. A request may therefore name frames to drop: the streamer primes at the request's frame and drops
 * that many before it fills the fifo, so a stretched stream goes on as the run of the stretcher the head began.
 */
class ClipSource {
public:
    static constexpr size_t kFifoFrames = 16384;
    static constexpr size_t kMaxChannels = AudioDecoder::kMaxChannels;
    static constexpr size_t kStretchPrimeFrames = 4096;  // a stretched prime is heard as soon as this much is ready; refill() adds the rest
    static constexpr int64_t kSlipFrames = 2;            // two clips that meet round to frames on their own: this far back still continues
    static constexpr size_t kRefillFrames = 2048;  // one decode; refill() waits until at least this many frames are free

    /** Opens a further decoder on the same audio; null when it cannot. */
    using DecoderFactory = std::function<std::unique_ptr<Decoder>()>;

    ClipSource(std::unique_ptr<Decoder> decoder, const tembra_clip_info& info, std::string path);

    ClipSource(const ClipSource&) = delete;
    ClipSource& operator=(const ClipSource&) = delete;

    // --- Producer (streamer / control thread while the readers are inactive) -------------------------------------

    /**
     * Positions the stream at output frame [frame] of the audio at [speed], drops [discard] frames and fills the fifo
     * with what follows them; clears any request. False when the seek failed. The fifo then begins at
     * [frame] + [discard]; at speed 1 the dropped frames are skipped by the seek, at another speed they are read and
     * thrown away, in the calls a prime makes, so the stretcher's run is the one that began at [frame].
     */
    bool prime(int64_t frame, double speed = 1.0, int64_t discard = 0);

    /** Decodes one chunk when at least kRefillFrames are free and the source is primed and not at its end; frames written. */
    size_t refill();

    /** Replaces the decoder (the stream opened at another rate); control thread, only while no stream is open. */
    void setDecoder(std::unique_ptr<Decoder> decoder);

    /**
     * A decoder of its own for the repeat's heads: the file opened again at this source's rate, or what the factory
     * a test gave makes. Streamer or control thread; null when the file cannot be opened.
     */
    std::unique_ptr<Decoder> openHeadDecoder() const;
    void setHeadDecoderFactory(DecoderFactory factory) { headDecoderFactory_ = std::move(factory); }

    // --- Consumer (audio callback) ------------------------------------------------------------------------------

    /**
     * Fills [interleavedOut] with [frames] frames from source frame [frame]. True when every frame came from the
     * stream or lies past its end; false when silence stood in for missing audio (the fifo ran dry, or the source is
     * parked waiting for a prime), which is what the health counter calls starvation.
     */
    bool pop(int64_t frame, uint32_t frames, float* interleavedOut, double speed = 1.0) { return popStream(frame, frames, interleavedOut, speed); }

    /**
     * The same with the repeat's heads: frames inside the head taken under [headEpoch] come from it, the rest from the
     * stream. A head taken under another epoch is not read (the renderer moves its epoch on when it lets heads go).
     */
    bool pop(int64_t frame, uint32_t frames, float* interleavedOut, double speed, uint32_t headEpoch);

    /**
     * From now on [frames] frames from source frame [frame] at [speed] are read from [interleaved] (this source's
     * channels), for as long as the renderer's epoch is [epoch]. The memory outlives the epoch.
     */
    void takeHead(const float* interleaved, int64_t frame, uint32_t frames, double speed, uint32_t epoch);

    /**
     * Parks the source and asks the streamer for [frame] + [discard], needed at output frame [neededAt] (ordering
     * only), as the stream that began at [frame].
     */
    void park(int64_t frame, int64_t neededAt, double speed = 1.0, int64_t discard = 0);

    /** True when a pop at [frame] would read from the fifo (or lies past the end) rather than park. Callback only. */
    bool holds(int64_t frame, double speed = 1.0);

    /** The same with the repeat's heads: a frame inside the head taken under [headEpoch] is held too. */
    bool holds(int64_t frame, double speed, uint32_t headEpoch);

    /**
     * After takeHead() for [frames] frames from [frame]: makes sure the stream goes on where the head ends, as the run
     * that began at [frame]. Nothing happens while the fifo already holds that frame of that run (a span no longer
     * than a head never reads the fifo, pass after pass) or while it was asked for and is on its way; otherwise the
     * source is parked with a request for it, needed at output frame [neededAt].
     */
    void follow(int64_t frame, uint32_t frames, double speed, int64_t neededAt);

    // --- Streamer service and telemetry (any thread) -----------------------------------------------------------

    int64_t pendingRequest() const { return request_.load(std::memory_order_acquire); }
    int64_t pendingNeededAt() const { return requestNeededAt_.load(std::memory_order_relaxed); }
    double pendingSpeed() const { return requestSpeed_.load(std::memory_order_relaxed); }
    int64_t pendingDiscard() const { return requestDiscard_.load(std::memory_order_relaxed); }
    /** A number given when the source is opened and never given again: a head names the source it was decoded from by it. */
    uint64_t serial() const { return serial_; }
    int64_t primedFrom() const { return primedFrom_.load(std::memory_order_acquire); }
    bool eof() const { return eof_.load(std::memory_order_acquire); }
    uint32_t starved() const { return starved_.load(std::memory_order_relaxed); }
    /** Frames the consumer could pop right now. */
    size_t available() const { return fifo_.available() / channels_; }

    uint32_t channels() const { return channels_; }
    uint32_t outputRate() const { return outputRate_; }
    int64_t outputFrames() const { return outputFrames_; }
    const tembra_clip_info& info() const { return info_; }
    const std::string& path() const { return path_; }
    size_t fifoFrames() const { return kFifoFrames; }

    // Scratch the transport renderer uses on the callback to find each source's first needed frame; nobody else.
    int64_t rtNeededAt = INT64_MAX;
    int64_t rtNeededFrame = -1;
    double rtNeededSpeed = 1.0;

private:
    /** The frames a head holds for the callback, valid under one epoch of the renderer. Consumer-owned. */
    struct HeadView {
        const float* data = nullptr;
        int64_t frame = 0;
        uint32_t frames = 0;
        uint32_t epoch = 0;  // 0: none
        double speed = 1.0;
    };

    bool popStream(int64_t frame, uint32_t frames, float* interleavedOut, double speed);
    size_t decodeInto(size_t frames);
    bool dropFrames(int64_t frames);
    int64_t consumedSincePrime() const;
    void syncGeneration();

    const uint64_t serial_;
    DecoderFactory headDecoderFactory_;
    std::unique_ptr<Decoder> decoder_;
    tembra_clip_info info_;
    std::string path_;
    uint32_t channels_;
    uint32_t outputRate_;
    int64_t outputFrames_;
    SpscFifo<float> fifo_;
    std::vector<float> staging_;
    std::unique_ptr<StretchReader> stretch_;  // producer-owned; made by the first prime at another speed than 1

    // Producer-owned; primedFrom_, primedOrigin_, primedSpeed_ and eof_ are read by the consumer after it acquires generation_.
    int64_t writeFrame_ = 0;
    std::atomic<int64_t> primedFrom_{-1};
    std::atomic<int64_t> primedOrigin_{-1};  // the frame the stream was positioned at: primedFrom_ less what was dropped
    std::atomic<double> primedSpeed_{1.0};
    std::atomic<bool> eof_{false};
    std::atomic<uint32_t> generation_{0};

    // Consumer → streamer.
    std::atomic<int64_t> request_{-1};
    std::atomic<int64_t> requestNeededAt_{-1};
    std::atomic<double> requestSpeed_{1.0};
    std::atomic<int64_t> requestDiscard_{0};
    std::atomic<uint32_t> starved_{0};

    // Consumer-owned.
    uint32_t seenGeneration_ = 0;
    int64_t readFrame_ = 0;
    int64_t readOrigin_ = -1;
    double readSpeed_ = 1.0;
    bool parked_ = true;
    // What the last park() asked for, while its prime is on its way: follow() does not ask twice.
    bool asked_ = false;
    int64_t askedFrame_ = -1;
    int64_t askedDiscard_ = 0;
    double askedSpeed_ = 1.0;
    HeadView head_;
};

}  // namespace tembra

#endif  // TEMBRA_TIMELINE_CLIP_SOURCE_H
