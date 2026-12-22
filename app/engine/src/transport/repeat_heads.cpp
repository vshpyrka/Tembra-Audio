// The builder of the repeat's heads (feature 014; contracts/engine-c-abi-v12.md "Renderer rules" 15): streamer-thread
// and control-thread code, never the callback's. It allocates and decodes; the callback's side is in the header.
#include "transport/repeat_heads.h"

#include <algorithm>
#include <cstring>

#include "timeline/clip_placement.h"
#include "transport/repeat_span.h"

namespace tembra {

RepeatHeadBuilder::RepeatHeadBuilder() : staging_(ClipSource::kRefillFrames * ClipSource::kMaxChannels) {}

RepeatHeadBuilder::~RepeatHeadBuilder() = default;

bool RepeatHeadBuilder::collect(RepeatExchange& exchange) {
    bool freed = false;
    while (const RepeatHeads* heads = exchange.retired()) {
        const auto owned = std::find_if(alive_.begin(), alive_.end(), [heads](const std::unique_ptr<RepeatHeads>& each) { return each.get() == heads; });
        if (owned != alive_.end()) {
            alive_.erase(owned);
            freed = true;
        }
    }
    return freed;
}

RepeatHeadBuilder::Reader* RepeatHeadBuilder::readerFor(const ClipSource& source) {
    const auto found = readers_.find(source.serial());
    if (found != readers_.end()) return &found->second;
    Reader reader;
    reader.decoder = source.openHeadDecoder();
    // The stream the source reads: the same channels at the same rate, or the entry would be another sound.
    if (!reader.decoder || reader.decoder->channels() != source.channels() || reader.decoder->outputRate() != source.outputRate()) return nullptr;
    return &readers_.emplace(source.serial(), std::move(reader)).first->second;
}

std::unique_ptr<RepeatHeads> RepeatHeadBuilder::begin(const RepeatOrder& order) const {
    auto heads = std::make_unique<RepeatHeads>();
    heads->startBeats = order.startBeats;
    heads->start = order.start;
    heads->length = order.length;
    heads->orderId = order.id;
    heads->entries_.reserve(order.count);
    return heads;
}

void RepeatHeadBuilder::decode(RepeatHeads& heads, const RepeatNeed& need, const std::vector<ClipSource*>& served) {
    // The need's pointer is looked at only while the streamer serves that very source: one that was closed since has
    // no entry, and neither has another one that was opened at its address.
    if (need.source == nullptr || std::find(served.begin(), served.end(), need.source) == served.end()) return;
    const ClipSource& source = *need.source;
    if (source.serial() != need.serial) return;
    Reader* reader = readerFor(source);
    if (reader == nullptr) return;
    const uint32_t channels = source.channels();
    const bool stretched = need.speed != 1.0;
    const int64_t total = stretched ? StretchReader::stretchedFrames(reader->decoder->outputFrames(), need.speed) : reader->decoder->outputFrames();
    RepeatHeads::Entry entry;
    entry.serial = need.serial;
    entry.frame = need.frame;
    entry.speed = need.speed;
    entry.channels = channels;
    entry.at = heads.samples_.size();
    if (need.frame >= 0 && need.frame < total) {
        bool positioned = false;
        if (stretched) {
            if (!reader->stretch) reader->stretch = std::make_unique<StretchReader>(channels, source.outputRate());
            positioned = reader->stretch->seek(*reader->decoder, need.frame, need.speed);
        } else {
            positioned = reader->decoder->seek(need.frame);
        }
        if (!positioned) return;  // no entry: the wrap parks this source, as after a seek
        heads.samples_.resize(entry.at + static_cast<size_t>(heads.length) * channels);
        // Whole calls of a refill's size, as a prime and every refill make them: a stretcher's output depends on how
        // it is asked, and this entry must be the run the source's own stretcher makes from the same frame.
        uint32_t done = 0;
        while (done < heads.length) {
            const size_t got = stretched ? reader->stretch->read(*reader->decoder, staging_.data(), ClipSource::kRefillFrames)
                                         : reader->decoder->read(staging_.data(), ClipSource::kRefillFrames);
            const uint32_t kept = std::min<uint32_t>(heads.length - done, static_cast<uint32_t>(got));
            std::memcpy(heads.samples_.data() + entry.at + static_cast<size_t>(done) * channels, staging_.data(), static_cast<size_t>(kept) * channels * sizeof(float));
            done += kept;
            if (got < ClipSource::kRefillFrames) break;  // the source ends inside the head
        }
        entry.frames = done;
        heads.samples_.resize(entry.at + static_cast<size_t>(done) * channels);
    }
    heads.entries_.push_back(entry);
}

bool RepeatHeadBuilder::finish(RepeatExchange& exchange, std::unique_ptr<RepeatHeads> heads) {
    const RepeatHeads* built = heads.get();
    alive_.push_back(std::move(heads));
    if (exchange.deliver(built)) return true;
    alive_.pop_back();
    return false;
}

bool RepeatHeadBuilder::build(RepeatExchange& exchange, const RepeatOrder& order, const std::vector<ClipSource*>& served) {
    collect(exchange);
    if (alive_.size() >= RepeatExchange::kMaxAlive) return false;
    std::unique_ptr<RepeatHeads> heads = begin(order);
    heads->orderId = 0;
    for (uint32_t i = 0; i < order.count; ++i) decode(*heads, order.needs[i], served);
    if (!finish(exchange, std::move(heads))) return false;
    playOrder_ = order;
    playFresh_ = true;
    return true;
}

bool RepeatHeadBuilder::service(RepeatExchange& exchange, const std::vector<ClipSource*>& served) {
    collect(exchange);
    if (hold_) return false;
    const RepeatOrders& orders = exchange.orders();
    // A pending order that became the rule's keeps its id (the pending rule took over): it is built already.
    if (orders.rule.present() && orders.rule.id == builtPending_) {
        builtRule_ = builtPending_;
        builtPending_ = 0;
    }
    // Work on an order the callback no longer keeps is dropped.
    if (work_.active && work_.order.id != orders.rule.id && work_.order.id != orders.pending.id) work_ = Work{};
    if (!work_.active) {
        const RepeatOrder* next = nullptr;
        if (orders.rule.present() && !built(orders.rule.id)) {
            next = &orders.rule;
            if (playFresh_ && next->sameWork(playOrder_)) {
                // What tembra_transport_play built is what the callback's first block asks for: nothing to do.
                builtRule_ = next->id;
                playFresh_ = false;
                return true;
            }
        } else if (orders.pending.present() && !built(orders.pending.id)) {
            next = &orders.pending;
        }
        if (next == nullptr) return false;
        playFresh_ = false;
        if (alive_.size() >= RepeatExchange::kMaxAlive) return false;  // the callback holds them all: it gives some back first
        work_.order = *next;
        work_.heads = begin(*next);
        work_.next = 0;
        work_.active = true;
    }
    for (uint32_t n = 0; n < kNeedsPerPass && work_.next < work_.order.count; ++n) {
        decode(*work_.heads, work_.order.needs[work_.next], served);
        ++work_.next;
    }
    if (work_.next >= work_.order.count) {
        const uint32_t id = work_.order.id;
        const bool pending = id == orders.pending.id;
        // An object that cannot be handed over is counted as built all the same: the next order asks again.
        finish(exchange, std::move(work_.heads));
        (pending ? builtPending_ : builtRule_) = id;
        work_ = Work{};
    }
    return true;
}

void RepeatHeadBuilder::keepOnly(const std::vector<ClipSource*>& served) {
    for (auto reader = readers_.begin(); reader != readers_.end();) {
        const bool kept = std::any_of(served.begin(), served.end(), [&reader](const ClipSource* source) { return source->serial() == reader->first; });
        reader = kept ? std::next(reader) : readers_.erase(reader);
    }
}

bool repeatOrderAt(const RepeatRule& rule, const ArrangementSnapshot& arrangement, const TempoMap& tempo, int64_t position, RepeatOrder& order) {
    const RepeatSpan span = repeatSpanAt(rule, tempo, position);
    if (!span.exists()) return false;
    std::vector<int64_t> start(TEMBRA_MAX_CLIPS);
    std::vector<int64_t> end(TEMBRA_MAX_CLIPS);
    std::vector<int64_t> offset(TEMBRA_MAX_CLIPS);
    std::vector<double> speed(TEMBRA_MAX_CLIPS);
    computeClipFrames(arrangement, tempo, start.data(), end.data(), offset.data(), speed.data());
    order.id = 0;
    order.startBeats = span.startBeats;
    order.start = span.start;
    order.length = static_cast<uint32_t>(std::min<int64_t>(static_cast<int64_t>(ClipSource::kFifoFrames), span.frames()));
    collectRepeatNeeds(arrangement, start.data(), end.data(), offset.data(), speed.data(), span.start, order);
    return true;
}

}  // namespace tembra
