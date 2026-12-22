// The renderer harness of the engine's tests (feature 009; moved here unchanged by feature 013, T008, so that
// effects_renderer_test drives the renderer exactly as transport_renderer_test does): a TransportRenderer at 48 kHz
// driven through render() with FakeDecoder sources whose samples name their frame, the real DiskStreamer serviced
// synchronously between blocks so every prime goes through its code, and the duplex path of feature 010.
#ifndef TEMBRA_TESTS_RENDERER_HARNESS_H
#define TEMBRA_TESTS_RENDERER_HARNESS_H

#include <catch2/catch_test_macros.hpp>
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>
#include "capture/capture_record.h"
#include "capture/capture_source.h"
#include "fake_decoder.h"
#include "metronome/click_set.h"
#include "metronome/metronome_grid.h"
#include "metronome/metronome_renderer.h"
#include "tembra_engine.h"
#include "timeline/arrangement_snapshot.h"
#include "timeline/clip_source.h"
#include "timeline/disk_streamer.h"
#include "timeline/prime_plan.h"
#include "transport/tempo_map.h"
#include "transport/transport_record.h"
#include "transport/transport_renderer.h"

namespace tembra::harness {

inline constexpr uint32_t kRate = 48000;
inline constexpr std::array<uint32_t, 3> kBlocks{96, 256, 1024};
inline constexpr int64_t kLongSource = 48000LL * 700;  // 11 minutes 40 seconds

inline tembra::TempoMap tempoOf(double bpm, uint32_t beatsPerBar = 4) {
    tembra::TempoMap tempo;
    tempo.bpm = bpm;
    tempo.beatsPerBar = beatsPerBar;
    tempo.rate = kRate;
    return tempo;
}

inline constexpr int64_t kRampPeriod = 500000;  // the ramp wraps so [base] + the value stays under the master clamp

/** A source whose left sample is [base] + (frame mod kRampPeriod) / 1e6: the frame is readable from any output sample. */
inline tembra::FakeDecoder::Sample offsetRamp(float base) {
    return [base](int64_t frame, uint32_t) { return base + static_cast<float>(frame % kRampPeriod) * 1e-6f; };
}

inline tembra::FakeDecoder::Sample constant(float value) {
    return [value](int64_t, uint32_t) { return value; };
}

struct ClipSpec {
    uint32_t track;
    tembra::ClipSource* source;
    double startBeats;
    int64_t offset;
    int64_t length;
    uint32_t tempoBpm = 0;  // the clip's own tempo; 0: it does not follow the project's
};

class Harness {
public:
    Harness() : renderer_(std::make_unique<tembra::TransportRenderer>(kRate)), streamer_(kRate, &renderer_->readersActiveFlag()) {
        renderer_->setTempo(tempoOf(124.0));
        streamer_.setRepeatExchange(&renderer_->repeatExchange());  // feature 014: the repeat's heads, as EngineCore wires them
    }

    tembra::ClipSource* addSource(int64_t frames, tembra::FakeDecoder::Sample sample, uint32_t channels = 1) {
        auto decoder = std::make_unique<tembra::FakeDecoder>(frames, channels, kRate, sample);
        sources_.push_back(std::make_unique<tembra::ClipSource>(std::move(decoder), tembra::fakeInfo(frames, channels, kRate), "fake"));
        // The repeat's heads are decoded through a decoder of their own: a second one over the same samples.
        sources_.back()->setHeadDecoderFactory([frames, channels, sample]() -> std::unique_ptr<tembra::Decoder> {
            return std::make_unique<tembra::FakeDecoder>(frames, channels, kRate, sample);
        });
        std::vector<tembra::ClipSource*> views;
        for (auto& source : sources_) views.push_back(source.get());
        streamer_.setSources(views);
        return sources_.back().get();
    }

    /** Builds, validates and publishes an arrangement of [clips] over [tracks] tracks at unity, audible. */
    void arrange(const std::vector<ClipSpec>& clips, uint32_t tracks = 2) {
        auto raw = std::make_unique<tembra_arrangement>();
        raw->track_count = tracks;
        raw->clip_count = static_cast<uint32_t>(clips.size());
        for (uint32_t t = 0; t < tracks; ++t) {
            raw->tracks[t].gain_linear = 1.0f;
            raw->tracks[t].audible = 1;
        }
        std::vector<tembra::ClipSource*> table;
        for (auto& source : sources_) table.push_back(source.get());
        for (size_t i = 0; i < clips.size(); ++i) {
            raw->clips[i].track = clips[i].track;
            raw->clips[i].source = static_cast<int32_t>(std::find(table.begin(), table.end(), clips[i].source) - table.begin());
            raw->clips[i].start_beats = clips[i].startBeats;
            raw->clips[i].offset_frames = clips[i].offset;
            raw->clips[i].length_frames = clips[i].length;
            raw->clips[i].tempo_bpm = clips[i].tempoBpm;
        }
        snapshot_ = std::make_unique<tembra::ArrangementSnapshot>();
        REQUIRE(tembra::ArrangementSnapshot::validate(*raw, table.data(), table.size()) == TEMBRA_OK);
        snapshot_->fill(*raw, table.data(), table.size(), kRate, ++version_);
        snapshot_->sortClipsByTrackAndStart();
        renderer_->setArrangement(*snapshot_);
        tembra::TrackTable tracksTable;
        tracksTable.version = version_;
        tracksTable.count = tracks;
        for (uint32_t t = 0; t < tracks; ++t) tracksTable.tracks[t] = tembra::TrackState{1.0f, 1u};
        renderer_->setTracks(tracksTable);
        streamer_.invalidate();
    }

    void setTrack(uint32_t index, float gain, bool audible, uint32_t tracks = 2) {
        tembra::TrackTable table;
        table.version = ++version_;
        table.count = tracks;
        for (uint32_t t = 0; t < tracks; ++t) table.tracks[t] = tembra::TrackState{1.0f, 1u};
        table.tracks[index] = tembra::TrackState{gain, audible ? 1u : 0u};
        renderer_->setTracks(table);
    }

    /**
     * What EngineCore::transportPlay does: prime synchronously while the readers are inactive and build the heads of a
     * repeat rule's span at the position (feature 014, rule 15), then play.
     */
    void play(const tembra::TempoMap& tempo = tempoOf(124.0)) {
        if (!renderer_->readersActive()) {
            const int64_t position = positionForPrime();
            streamer_.prime(position, tembra::planPrime(*snapshot_, tempo, position));
            tembra::RepeatOrder order;
            if (tembra::repeatOrderAt(renderer_->hostRepeat(), *snapshot_, tempo, position, order)) streamer_.buildRepeatHeads(order);
        }
        renderer_->play();
    }

    /** tembra_transport_set_repeat without the state checks: the rule, or with null none. */
    void setRepeat(const tembra_repeat_rule* rule, bool atSpanEnd = false) { renderer_->setRepeat(rule, atSpanEnd); }

    int64_t positionForPrime() const {
        const tembra::TransportRecord record = renderer_->record();
        return record.seekSequence < renderer_->pendingSeekSequence() ? pendingSeekFrame_ : record.frame;
    }

    void seek(int64_t frame) {
        pendingSeekFrame_ = frame;
        renderer_->seek(frame);
    }

    /** Renders [frames] in [block]-frame blocks (the last one shorter), servicing the streamer after each; left channel. */
    std::vector<float> render(uint32_t frames, uint32_t block) {
        std::vector<float> left;
        left.reserve(frames);
        std::vector<float> stereo(static_cast<size_t>(block) * 2);
        for (uint32_t done = 0; done < frames;) {
            const uint32_t n = std::min(block, frames - done);
            renderer_->render(stereo.data(), n);
            for (uint32_t i = 0; i < n; ++i) left.push_back(stereo[2 * i]);
            streamer_.serviceOnce();
            done += n;
        }
        return left;
    }

    /** Like render(), both channels interleaved (feature 012: pan and the meters are heard on both sides). */
    std::vector<float> renderStereo(uint32_t frames, uint32_t block) {
        std::vector<float> out;
        out.reserve(static_cast<size_t>(frames) * 2);
        std::vector<float> stereo(static_cast<size_t>(block) * 2);
        for (uint32_t done = 0; done < frames;) {
            const uint32_t n = std::min(block, frames - done);
            renderer_->render(stereo.data(), n);
            out.insert(out.end(), stereo.begin(), stereo.begin() + static_cast<ptrdiff_t>(n) * 2);
            streamer_.serviceOnce();
            done += n;
        }
        return out;
    }

    tembra::TransportRenderer& renderer() { return *renderer_; }
    tembra::DiskStreamer& streamer() { return streamer_; }

    // --- Feature 010: the duplex path (the fake device feeds one input block per rendered block) ---------------------

    /** Arms with a capture source of [channels] and [alignment] frames (the host's tembra_transport_arm). */
    tembra::CaptureSource& arm(uint32_t channels = 1, int64_t alignment = 0) {
        capture_ = std::make_unique<tembra::CaptureSource>(kRate);
        capture_->prepare(channels, alignment);
        renderer_->setCapture(capture_.get());
        return *capture_;
    }

    /**
     * Renders [frames] in [block]-frame blocks with an input block per render whose samples encode the input stream's
     * frame index (0.2 + (frame mod 500000) / 1e6, both channels), servicing the streamer after each; left channel.
     */
    std::vector<float> renderDuplex(uint32_t frames, uint32_t block, uint32_t channels = 1, float inputBase = 0.2f, uint32_t inputGeneration = 0, uint32_t outputGeneration = 0) {
        std::vector<float> left;
        left.reserve(frames);
        std::vector<float> stereo(static_cast<size_t>(block) * 2);
        std::vector<float> input(static_cast<size_t>(block) * channels);
        for (uint32_t done = 0; done < frames;) {
            const uint32_t n = std::min(block, frames - done);
            for (uint32_t i = 0; i < n; ++i) {
                const float value = inputBase + static_cast<float>((inputFrames_ + i) % kRampPeriod) * 1e-6f;
                for (uint32_t c = 0; c < channels; ++c) input[i * channels + c] = value;
            }
            tembra::InputBlock in;
            in.interleaved = input.data();
            in.channels = channels;
            in.frames = n;
            in.shortFrames = 0;
            in.inputGeneration = inputGeneration;
            in.outputGeneration = outputGeneration;
            renderer_->render(stereo.data(), n, in);
            inputFrames_ += n;
            for (uint32_t i = 0; i < n; ++i) left.push_back(stereo[2 * i]);
            streamer_.serviceOnce();
            done += n;
        }
        return left;
    }

    /** Everything the callback pushed into the capture fifo so far (mono). */
    std::vector<float> drainCapture() {
        std::vector<float> out(capture_->fifo().available());
        const size_t n = capture_->fifo().read(out.data(), out.size());
        out.resize(n);
        return out;
    }

    int64_t inputFramesFed() const { return inputFrames_; }

private:
    std::unique_ptr<tembra::CaptureSource> capture_;
    int64_t inputFrames_ = 0;
    std::unique_ptr<tembra::TransportRenderer> renderer_;
    tembra::DiskStreamer streamer_;
    std::vector<std::unique_ptr<tembra::ClipSource>> sources_;
    std::unique_ptr<tembra::ArrangementSnapshot> snapshot_;
    uint64_t version_ = 0;
    int64_t pendingSeekFrame_ = 0;
};

/** The frame (mod kRampPeriod) a left sample from offsetRamp([base]) encodes, or -1 when it is not from that source. */
inline int64_t frameOf(float sample, float base) {
    if (sample < base - 1e-4f || sample > base + 0.5f + 1e-4f) return -1;
    return std::llround((sample - base) * 1e6f);
}

inline int64_t wrapped(int64_t frame) { return frame % kRampPeriod; }

inline tembra::ClickSet impulseSet() {
    tembra::ClickSet set;
    set.sub = tembra::ClickSample{{0.1f}, kRate};
    set.click = tembra::ClickSample{{0.3f}, kRate};
    set.accent = tembra::ClickSample{{0.9f}, kRate};
    return set;
}

inline tembra::MetronomeGrid sevenEight(double bpm) {
    tembra::MetronomeGrid grid;
    grid.bpm = bpm;
    grid.ticksPerBeat = 1;
    grid.ticksPerBar = 7;
    grid.levels[0] = TEMBRA_CLICK_ACCENT;
    for (uint32_t i = 1; i < 7; ++i) grid.levels[i] = TEMBRA_CLICK_CLICK;
    return grid;
}

inline tembra::MetronomeGrid fourFour(double bpm) {
    tembra::MetronomeGrid grid;
    grid.bpm = bpm;
    grid.ticksPerBeat = 1;
    grid.ticksPerBar = 4;
    grid.levels[0] = TEMBRA_CLICK_ACCENT;
    grid.levels[1] = grid.levels[2] = grid.levels[3] = TEMBRA_CLICK_CLICK;
    return grid;
}

}  // namespace tembra::harness

#endif  // TEMBRA_TESTS_RENDERER_HARNESS_H
