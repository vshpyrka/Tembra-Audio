// The repeat's heads (feature 014; contracts/engine-c-abi-v12.md "Renderer rules" 15 and 16; research R11): the audio
// every clip source needs right after a wrap, decoded ahead of it, so the callback goes back to a span's start without
// waiting for a prime. Four parts:
//
//  - RepeatOrder, what the callback asks for: a span's start, how many frames, and for every source the arrangement
//    needs within a fifo's length of that start its serial, its frame and its speed, computed as requestSources does.
//  - RepeatHeads, what the builder makes of an order: one immutable object with an entry of decoded frames per source.
//  - RepeatExchange, the three lock-free channels between the two: the newest orders (callback to builder), the built
//    objects (builder to callback) and the ones the callback no longer holds (callback to builder, which frees them).
//  - RepeatHeadBuilder, which decodes: on the streamer thread, and on the control thread for tembra_transport_play,
//    always under the streamer's work mutex.
//
// Heads are named by the beat their span starts at, not by its frame: a new tempo moves the frame and leaves the rule
// armed (the entries then no longer match, the sources park as after a seek, and the builder builds again).
//
// The callback's side of the exchange, collectRepeatNeeds and RepeatHeads::find are real-time code: no allocation,
// lock, I/O or tracing (this header is compiled into transport_renderer.cpp, one of TEMBRA_RT_SOURCES).
#ifndef TEMBRA_TRANSPORT_REPEAT_HEADS_H
#define TEMBRA_TRANSPORT_REPEAT_HEADS_H

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <unordered_map>
#include <vector>

#include "metronome/triple_buffer.h"
#include "tembra_engine.h"
#include "timeline/arrangement_snapshot.h"
#include "timeline/audio_decoder.h"
#include "timeline/clip_source.h"
#include "timeline/spsc_fifo.h"
#include "timeline/stretch_reader.h"
#include "transport/repeat_rule.h"
#include "transport/tempo_map.h"

namespace tembra {

/** One source a span's start needs: which one, the frame of its stream it is first asked for and the speed. */
struct RepeatNeed {
    ClipSource* source = nullptr;  // looked at by the builder only while the streamer still serves that source
    uint64_t serial = 0;
    int64_t frame = 0;
    double speed = 1.0;

    bool same(const RepeatNeed& other) const { return serial == other.serial && frame == other.frame && speed == other.speed; }
};

/** What the callback asks the builder for. Trivially copyable; id 0 is no order. */
struct RepeatOrder {
    /** As many sources as two full sets of tracks. A source past this count has no entry: it parks at the wrap, and the wrap is counted. */
    static constexpr uint32_t kMaxNeeds = 2 * TEMBRA_MAX_TRACKS;

    uint32_t id = 0;
    uint32_t count = 0;
    double startBeats = 0.0;  // the beat the playhead will be set to: the heads' name
    int64_t start = 0;        // its frame at the tempo the needs were computed for
    uint32_t length = 0;      // frames of every entry: min(kFifoFrames, the span's length)
    uint32_t _pad = 0;
    RepeatNeed needs[kMaxNeeds];

    bool present() const { return id != 0; }

    /** The same heads would come of both. */
    bool sameWork(const RepeatOrder& other) const {
        if (startBeats != other.startBeats || start != other.start || length != other.length || count != other.count) return false;
        for (uint32_t i = 0; i < count; ++i) {
            if (!needs[i].same(other.needs[i])) return false;
        }
        return true;
    }
};

/** The two orders the callback keeps: for the rule's span at the playhead, and for the place a pending rule takes over at. */
struct RepeatOrders {
    RepeatOrder rule;
    RepeatOrder pending;
};

/**
 * Fills [order]'s needs for a playhead set to frame [start]: every source a clip asks for within a fifo's length of
 * it, with the frame of its stream it is first asked for and the speed, the earliest clip winning as in
 * TransportRenderer::requestSources. The four arrays are the clips' frames as the renderer keeps them
 * (computeClipFrames). No allocation: the callback calls this when a span, the tempo or the arrangement changed.
 */
inline void collectRepeatNeeds(const ArrangementSnapshot& arrangement, const int64_t* clipStart, const int64_t* clipEnd, const int64_t* clipOffset, const double* clipSpeed,
                               int64_t start, RepeatOrder& order) {
    int64_t neededAt[RepeatOrder::kMaxNeeds];
    order.count = 0;
    const uint32_t count = std::min<uint32_t>(arrangement.clipCount, TEMBRA_MAX_CLIPS);
    for (uint32_t i = 0; i < count; ++i) {
        ClipSource* source = arrangement.clips[i].source;
        if (source == nullptr || clipEnd[i] <= start) continue;
        const int64_t at = std::max(clipStart[i], start);
        if (at - start >= static_cast<int64_t>(ClipSource::kFifoFrames)) continue;  // first needed later: the prime path serves it
        const int64_t frame = clipOffset[i] + (at - clipStart[i]);
        uint32_t n = 0;
        while (n < order.count && order.needs[n].source != source) ++n;
        if (n == order.count) {
            if (order.count == RepeatOrder::kMaxNeeds) continue;
            ++order.count;
            order.needs[n].source = source;
            order.needs[n].serial = source->serial();
        } else if (at >= neededAt[n]) {
            continue;
        }
        neededAt[n] = at;
        order.needs[n].frame = frame;
        order.needs[n].speed = clipSpeed[i];
    }
}

/** The decoded heads of one span start. Immutable once built; the callback reads it, the builder frees it. */
class RepeatHeads {
public:
    struct Entry {
        uint64_t serial = 0;
        int64_t frame = 0;     // the first frame of the source's stream at [speed]
        double speed = 1.0;
        uint32_t channels = 1;
        uint32_t frames = 0;   // fewer than the heads' length only where the source ends
        size_t at = 0;         // the entry's first sample in the storage
    };

    double startBeats = 0.0;
    int64_t start = 0;
    uint32_t length = 0;
    uint32_t orderId = 0;  // 0: built for tembra_transport_play, without an order of the callback's

    /** The entry for a source that will be asked for [frame] at [speed], or null: all three must be the same (rule 15). */
    const Entry* find(uint64_t serial, int64_t frame, double speed) const {
        for (const Entry& entry : entries_) {
            if (entry.serial == serial && entry.frame == frame && entry.speed == speed) return &entry;
        }
        return nullptr;
    }

    const float* data(const Entry& entry) const { return samples_.data() + entry.at; }
    size_t entryCount() const { return entries_.size(); }

    /** True when these heads are what [order] asks for: its start, its length or more, and an entry for each need. */
    bool serves(const RepeatOrder& order) const {
        if (startBeats != order.startBeats || start != order.start || length < order.length) return false;
        for (uint32_t i = 0; i < order.count; ++i) {
            if (find(order.needs[i].serial, order.needs[i].frame, order.needs[i].speed) == nullptr) return false;
        }
        return true;
    }

private:
    friend class RepeatHeadBuilder;
    std::vector<Entry> entries_;
    std::vector<float> samples_;
};

/**
 * The channels between the callback and the builder. Each has one writer and one reader; nothing blocks. The builder
 * keeps at most kMaxAlive objects alive, so the fifo of returned objects, which holds more, is never full.
 */
class RepeatExchange {
public:
    static constexpr size_t kMaxAlive = 8;

    RepeatExchange() : delivered_(kMaxAlive), retired_(2 * kMaxAlive) {}

    RepeatExchange(const RepeatExchange&) = delete;
    RepeatExchange& operator=(const RepeatExchange&) = delete;

    // --- The callback ---------------------------------------------------------------------------------------------

    /** Publishes the orders the builder works from. */
    void order(const RepeatOrders& orders) { orders_.write(orders); }

    /** The next built object, or null. */
    const RepeatHeads* take() {
        const RepeatHeads* heads = nullptr;
        return delivered_.read(&heads, 1) == 1 ? heads : nullptr;
    }

    /** Gives back an object the callback no longer reads from. */
    void retire(const RepeatHeads* heads) {
        if (heads != nullptr) retired_.write(&heads, 1);
    }

    // --- The builder ----------------------------------------------------------------------------------------------

    const RepeatOrders& orders() { return orders_.latest(); }
    bool deliver(const RepeatHeads* heads) { return delivered_.write(&heads, 1) == 1; }

    const RepeatHeads* retired() {
        const RepeatHeads* heads = nullptr;
        return retired_.read(&heads, 1) == 1 ? heads : nullptr;
    }

    // --- Neither (the transport closes: no callback runs, the builder's thread has stopped) -------------------------

    /** Forgets the orders and every object on its way: the builder that made them frees them itself. */
    void clear() {
        orders_.write(RepeatOrders{});
        delivered_.reset();
        retired_.reset();
    }

private:
    TripleBuffer<RepeatOrders> orders_;
    SpscFifo<const RepeatHeads*> delivered_;
    SpscFifo<const RepeatHeads*> retired_;
};

/**
 * Builds heads: for each need of an order, a decoder of its own on the source's audio (and, at another speed than 1, a
 * stretcher of its own), a seek to the need's frame and the order's length of frames, read in the calls a prime makes,
 * so a stretched entry is sample for sample what a prime at that frame puts into the fifo. The decoders are kept from
 * one build to the next. An order of the callback's is built a few sources at a pass, so the streamer goes on
 * refilling between them. Every call under the streamer's work mutex.
 */
class RepeatHeadBuilder {
public:
    /** Sources decoded in one pass of service(): the streamer refills every fifo between two passes. */
    static constexpr uint32_t kNeedsPerPass = 4;

    RepeatHeadBuilder();
    ~RepeatHeadBuilder();

    RepeatHeadBuilder(const RepeatHeadBuilder&) = delete;
    RepeatHeadBuilder& operator=(const RepeatHeadBuilder&) = delete;

    /**
     * Frees what the callback gave back and goes on with the orders it has not built yet, for sources among [served].
     * True when it built anything: the caller comes back without sleeping.
     */
    bool service(RepeatExchange& exchange, const std::vector<ClipSource*>& served);

    /** Builds [order] now and hands it over (tembra_transport_play). False when it could not be handed over. */
    bool build(RepeatExchange& exchange, const RepeatOrder& order, const std::vector<ClipSource*>& served);

    /** Drops the decoders of sources that are no longer served. */
    void keepOnly(const std::vector<ClipSource*>& served);

    /** Tests: while held back, service() builds nothing (it still frees). */
    void setHold(bool hold) { hold_ = hold; }

    /** Objects built and not yet freed. */
    size_t alive() const { return alive_.size(); }

    /** Frees what the callback gave back; true when anything was. */
    bool collect(RepeatExchange& exchange);

private:
    struct Reader {
        std::unique_ptr<Decoder> decoder;
        std::unique_ptr<StretchReader> stretch;
    };
    /** An order of the callback's on its way to an object. */
    struct Work {
        RepeatOrder order;
        std::unique_ptr<RepeatHeads> heads;
        uint32_t next = 0;  // the first need not decoded yet
        bool active = false;
    };

    std::unique_ptr<RepeatHeads> begin(const RepeatOrder& order) const;
    void decode(RepeatHeads& heads, const RepeatNeed& need, const std::vector<ClipSource*>& served);
    bool finish(RepeatExchange& exchange, std::unique_ptr<RepeatHeads> heads);
    bool built(uint32_t id) const { return id == builtRule_ || id == builtPending_; }
    Reader* readerFor(const ClipSource& source);

    std::unordered_map<uint64_t, Reader> readers_;  // by the source's serial
    std::vector<std::unique_ptr<RepeatHeads>> alive_;
    std::vector<float> staging_;
    Work work_;
    RepeatOrder playOrder_;      // what tembra_transport_play built last
    bool playFresh_ = false;     // and the callback has not ordered anything since
    uint32_t builtRule_ = 0;     // the ids of the orders built last, one for each of the callback's two
    uint32_t builtPending_ = 0;
    bool hold_ = false;
};

/**
 * tembra_transport_play's part of rule 15: the order for the span of [rule] that [position] lies in, with the needs
 * the callback will compute in its first block. False when the rule has no span there. Control thread (it allocates).
 */
bool repeatOrderAt(const RepeatRule& rule, const ArrangementSnapshot& arrangement, const TempoMap& tempo, int64_t position, RepeatOrder& order);

}  // namespace tembra

#endif  // TEMBRA_TRANSPORT_REPEAT_HEADS_H
