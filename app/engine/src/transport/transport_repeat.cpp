// The repeat on the callback (feature 014; contracts/engine-c-abi-v12.md "Renderer rules" 13 to 17; research R11):
// the part of TransportRenderer that keeps the rule, decides in every block's prologue whether the span at the playhead
// will wrap, orders the heads that make a wrap exact, and makes the wrap inside a block. Real-time code like the rest
// of the renderer: no allocation, lock, I/O or tracing.
//
// How the pieces fit:
//  - span_ is the rule's span at the playhead. The rule is armed for it once heads_ holds the heads named by its start
//    beat; those come from the builder on the streamer thread, which works from the orders published here.
//  - A wrap is decided in a prologue, never in the middle of a block: committed_ says that the playhead will go back at
//    wrapEnd_, and from 240 frames before that frame the clips' audio is faded out. A span whose last 240 frames have
//    begun without that decision is played straight through (rule 15: it ended before its rule was armed), unless the
//    playhead was just put there, by a seek, a new tempo or play, which interrupts the clips' audio by itself.
//  - A decision that is taken back while the fade runs (Loop off, another rule in place with another end) brings the
//    clips up again from the level the fade had reached, so playback runs straight on without a step.
//  - At the wrap every source the arrangement needs within a fifo's length of the target takes its entry of the heads
//    and is read from it; its stream is asked for what follows the entry. The sources' views of the heads are good
//    for one epoch, which ends with the next wrap or when the transport stops reading.
#include <algorithm>
#include <cstring>

#include "transport/transport_renderer.h"

namespace tembra {

// --- Host -------------------------------------------------------------------------------------------------------

void TransportRenderer::setRepeat(const tembra_repeat_rule* rule, bool atSpanEnd) {
    const uint32_t sequence = ++repeatSequence_;
    RepeatRule next = rule != nullptr ? RepeatRule::of(*rule, atSpanEnd, sequence) : RepeatRule::none(sequence);
    // The callback gets the newest publish only. What it would have done with one it never took travels with this one:
    // a clear in between (this rule is then the rule at once), or a rule that was to wait for a span end (this one
    // waits too). Telling it twice does no harm, so a publish the callback takes right now may be counted as missed.
    if (rule != nullptr && hostRepeat_.sequence != repeatTaken_.load(std::memory_order_acquire)) {
        if (!hostRepeat_.present() || hostRepeat_.afterClear()) {
            next.flags |= RepeatRule::kAfterClear;
        } else if (hostRepeat_.atSpanEnd() || hostRepeat_.carriesSpanEnd()) {
            next.flags |= RepeatRule::kCarriesSpanEnd;
        }
    }
    hostRepeat_ = next;
    repeatSlots_.write(next);
}

// --- Audio thread -----------------------------------------------------------------------------------------------

void TransportRenderer::releaseRepeatHeads(const RepeatHeads* heads) {
    // Given back to the builder, which frees it, once nothing here names it any more.
    if (heads != nullptr && heads != heads_ && heads != pendingHeads_ && heads != reading_) repeatExchange_.retire(heads);
}

void TransportRenderer::dropHeadViews() {
    if (++headEpoch_ == 0) headEpoch_ = 1;  // every source's view ends with the epoch
    const RepeatHeads* old = reading_;
    reading_ = nullptr;
    releaseRepeatHeads(old);
}

void TransportRenderer::readersDone() {
    readersActive_.store(false, std::memory_order_release);
    dropHeadViews();
    fadeOutEnd_ = INT64_MAX;
    fadeInStart_ = INT64_MIN;
}

void TransportRenderer::takeRepeatRule(bool spans) {
    const RepeatRule& host = repeatSlots_.latest();
    if (host.sequence == repeatSeen_) return;
    repeatSeen_ = host.sequence;
    repeatTaken_.store(host.sequence, std::memory_order_release);
    if (!host.present() || host.afterClear()) {
        // Clearing drops the rule and a pending one.
        rule_ = RepeatRule{};
        pendingRule_ = RepeatRule{};
        pendingAtSpanEnd_ = false;
        passes_ = 0;
    }
    if (!host.present()) return;
    // Rule 16: beside a rule that is armed for the span at the playhead the new one waits; in every other state it is
    // the rule at once. One that replaces a rule waiting for a span end waits for it too.
    bool armed = false;
    if (spans && heads_ != nullptr) {
        const RepeatSpan now = repeatSpanAt(rule_, tempo_, clock_.frame);
        armed = now.exists() && heads_->startBeats == now.startBeats;
    }
    if (armed) {
        pendingAtSpanEnd_ = host.atSpanEnd() || host.carriesSpanEnd() || (pendingRule_.present() && pendingAtSpanEnd_);
        pendingRule_ = host;
    } else {
        rule_ = host;
        pendingRule_ = RepeatRule{};
        pendingAtSpanEnd_ = false;
        passes_ = 0;
    }
}

void TransportRenderer::fillRepeatOrder(RepeatOrder& order, double startBeats, int64_t start, int64_t length, bool changed) {
    // The needs are computed again only when the place or the clips' frames changed; an order that asks for the same
    // work keeps its id, so the builder leaves it alone.
    const uint32_t frames = static_cast<uint32_t>(std::min<int64_t>(static_cast<int64_t>(ClipSource::kFifoFrames), length));
    if (order.present() && !changed && order.startBeats == startBeats && order.start == start && order.length == frames) return;
    orderScratch_.startBeats = startBeats;
    orderScratch_.start = start;
    orderScratch_.length = frames;
    collectRepeatNeeds(*arrangement_, clipStart_.data(), clipEnd_.data(), clipOffset_.data(), clipSpeed_.data(), start, orderScratch_);
    if (order.present() && order.sameWork(orderScratch_)) return;
    if (++orderId_ == 0) orderId_ = 1;
    orderScratch_.id = orderId_;
    order = orderScratch_;
    ordersDirty_ = true;
}

void TransportRenderer::orderRepeatHeads(bool changed) {
    if (span_.exists()) {
        fillRepeatOrder(orders_.rule, span_.startBeats, span_.start, span_.frames(), changed);
    } else if (orders_.rule.present()) {
        orders_.rule = RepeatOrder{};
        ordersDirty_ = true;
    }
    // The pending rule's place: its span at the playhead when it takes over in place, its clip's start for the jump.
    // Where that is the armed span's own start the armed heads serve, and nothing more is ordered.
    bool wanted = false;
    if (pendingRule_.present()) {
        const RepeatSpan here = repeatSpanAt(pendingRule_, tempo_, clock_.frame);
        const bool inPlace = !pendingAtSpanEnd_ && here.exists();
        const double beats = inPlace ? here.startBeats : pendingRule_.clipStartBeats;
        if (!span_.exists() || beats != span_.startBeats) {
            wanted = true;
            if (inPlace) {
                fillRepeatOrder(orders_.pending, beats, here.start, here.frames(), changed);
            } else {
                const int64_t frame = tempo_.beatsToFrame(beats);
                const RepeatSpan there = repeatSpanAt(pendingRule_, tempo_, frame);
                fillRepeatOrder(orders_.pending, beats, frame, there.exists() ? there.frames() : static_cast<int64_t>(ClipSource::kFifoFrames), changed);
            }
        }
    }
    if (!wanted && orders_.pending.present()) {
        orders_.pending = RepeatOrder{};
        ordersDirty_ = true;
    }
    if (ordersDirty_) {
        repeatExchange_.order(orders_);
        ordersDirty_ = false;
    }
}

void TransportRenderer::prepareRepeat(uint32_t frames, bool moved, bool changed) {
    // The grace of rule 15 counts from the block that took a seek, a new tempo or a new arrangement.
    if (changed) {
        sinceMove_ = 0;
        moveBlock_ = frames;
    }
    if (moved) fadeInStart_ = INT64_MIN;  // the playhead was put somewhere: no wrap's fade belongs to that place
    clickWrapCount_ = 0;
    wrappedThisBlock_ = false;
    jumpReady_ = false;
    const bool taking = captureState_ == CaptureState::Recording || captureState_ == CaptureState::PreRoll;
    const bool spans = clock_.playing && !taking;  // rule 13: no span while stopped, during a count-in or a take
    const bool had = committed_;
    const int64_t oldEnd = wrapEnd_;
    takeRepeatRule(spans);

    if (!clock_.playing) {
        // Pause and stop disarm (rule 15): the heads go back, a pending rule becomes the rule, nothing is ordered. What
        // tembra_transport_play built stays where it is until the block that starts playing takes it. A pause's
        // release tail still reads the sources and keeps a fade that had begun; the views end with it (readersDone).
        if (pendingRule_.present()) {
            rule_ = pendingRule_;
            pendingRule_ = RepeatRule{};
            pendingAtSpanEnd_ = false;
            passes_ = 0;
        }
        const RepeatHeads* armed = heads_;
        const RepeatHeads* waiting = pendingHeads_;
        heads_ = nullptr;
        pendingHeads_ = nullptr;
        releaseRepeatHeads(armed);
        releaseRepeatHeads(waiting);
        span_ = RepeatSpan{};
        committed_ = false;
        wrapEnd_ = INT64_MAX;
        if (!releasing_) {
            fadeOutEnd_ = INT64_MAX;
            fadeInStart_ = INT64_MIN;
            if (reading_ != nullptr) dropHeadViews();
        }
        if (orders_.rule.present() || orders_.pending.present()) {
            orders_ = RepeatOrders{};
            repeatExchange_.order(orders_);
        }
        ordersDirty_ = false;
        return;
    }

    // The heads the builder handed over since the last block, each to the place it was built for.
    span_ = spans ? repeatSpanAt(rule_, tempo_, clock_.frame) : RepeatSpan{};
    RepeatSpan pendingSpan;
    bool inPlace = false;
    double pendingBeats = 0.0;
    if (spans && pendingRule_.present()) {
        pendingSpan = repeatSpanAt(pendingRule_, tempo_, clock_.frame);
        inPlace = !pendingAtSpanEnd_ && pendingSpan.exists();
        pendingBeats = inPlace ? pendingSpan.startBeats : pendingRule_.clipStartBeats;
    }
    while (const RepeatHeads* built = repeatExchange_.take()) {
        if (span_.exists() && built->startBeats == span_.startBeats) {
            const RepeatHeads* old = heads_;
            heads_ = built;
            releaseRepeatHeads(old);
        } else if (pendingRule_.present() && spans && built->startBeats == pendingBeats) {
            const RepeatHeads* old = pendingHeads_;
            pendingHeads_ = built;
            releaseRepeatHeads(old);
        } else {
            repeatExchange_.retire(built);
        }
    }
    if (heads_ != nullptr && (!span_.exists() || heads_->startBeats != span_.startBeats)) {
        const RepeatHeads* old = heads_;
        heads_ = nullptr;
        releaseRepeatHeads(old);
    }
    if (pendingHeads_ != nullptr && (!pendingRule_.present() || !spans || pendingHeads_->startBeats != pendingBeats)) {
        const RepeatHeads* old = pendingHeads_;
        pendingHeads_ = nullptr;
        releaseRepeatHeads(old);
    }

    // Rule 16, decided anew in every prologue: how the pending rule takes over.
    if (pendingRule_.present()) {
        const bool serves = span_.exists() && pendingBeats == span_.startBeats;  // the armed heads are its heads too
        const bool ready = spans && (serves ? repeatArmed() : pendingHeads_ != nullptr);
        if (!repeatArmed()) {
            // Nothing is armed beside it any more (the playhead left the rule's spans, a take began): it is the rule.
            rule_ = pendingRule_;
            pendingRule_ = RepeatRule{};
            pendingAtSpanEnd_ = false;
            passes_ = 0;
            span_ = spans ? repeatSpanAt(rule_, tempo_, clock_.frame) : RepeatSpan{};
            const RepeatHeads* old = heads_;
            heads_ = pendingHeads_;
            pendingHeads_ = nullptr;
            releaseRepeatHeads(old);
            if (heads_ != nullptr && (!span_.exists() || heads_->startBeats != span_.startBeats)) {
                old = heads_;
                heads_ = nullptr;
                releaseRepeatHeads(old);
            }
            if (heads_ != nullptr) {
                orders_.rule = orders_.pending;  // its heads are the rule's now: nothing is ordered twice
                orders_.pending = RepeatOrder{};
                ordersDirty_ = true;
            }
        } else if (inPlace && ready) {
            // In place: nothing jumps and the count of passes goes on.
            rule_ = pendingRule_;
            pendingRule_ = RepeatRule{};
            pendingAtSpanEnd_ = false;
            if (!serves) {
                const RepeatHeads* old = heads_;
                heads_ = pendingHeads_;
                pendingHeads_ = nullptr;
                releaseRepeatHeads(old);
                orders_.rule = orders_.pending;  // the order its heads were built from: the builder knows it as built
                orders_.pending = RepeatOrder{};
                ordersDirty_ = true;
            }
            span_ = pendingSpan;
        } else if (!inPlace) {
            // By the jump, at the armed rule's next span end at which its heads are there.
            jumpReady_ = ready;
            jumpFrame_ = tempo_.beatsToFrame(pendingRule_.clipStartBeats);
        }
    }

    // Will this span wrap? Decided before its fade begins, or right as the playhead is put into it.
    const bool armed = repeatArmed();
    const bool sameEnd = had && armed && span_.end == oldEnd;
    const bool wraps = armed && (clock_.frame <= span_.end - kRepeatFadeFrames || moved || sameEnd);
    if (had && !moved && clock_.frame > oldEnd - kRepeatFadeFrames && !(wraps && span_.end == oldEnd)) {
        // The fade towards a wrap had begun and the wrap is off: the clips come up again from the level it reached.
        fadeInStart_ = 2 * clock_.frame - oldEnd;
    }
    committed_ = wraps;
    wrapEnd_ = wraps ? span_.end : INT64_MAX;
    fadeOutEnd_ = wrapEnd_;

    orderRepeatHeads(changed);
}

void TransportRenderer::takeRepeatHeads(const RepeatHeads& heads, int64_t target, uint32_t cursor) {
    // Rule 15: for every source the arrangement needs from the target on, when it is first needed, the frame and the
    // speed, as requestSources computes them.
    const ArrangementSnapshot& arrangement = *arrangement_;
    const uint32_t count = std::min<uint32_t>(arrangement.clipCount, TEMBRA_MAX_CLIPS);
    for (uint32_t i = 0; i < count; ++i) {
        if (arrangement.clips[i].source != nullptr) arrangement.clips[i].source->rtNeededAt = INT64_MAX;
    }
    for (uint32_t i = 0; i < count; ++i) {
        const ClipState& clip = arrangement.clips[i];
        if (clip.source == nullptr || clipEnd_[i] <= target) continue;
        const int64_t neededAt = std::max(clipStart_[i], target);
        if (neededAt < clip.source->rtNeededAt) {
            clip.source->rtNeededAt = neededAt;
            clip.source->rtNeededFrame = clipOffset_[i] + (neededAt - clipStart_[i]);
            clip.source->rtNeededSpeed = clipSpeed_[i];
        }
    }
    if (++headEpoch_ == 0) headEpoch_ = 1;  // the views of the wrap before end here
    bool inexact = false;
    for (uint32_t i = 0; i < count; ++i) {
        ClipSource* source = arrangement.clips[i].source;
        if (source == nullptr || source->rtNeededAt == INT64_MAX) continue;
        const int64_t neededAt = source->rtNeededAt;
        const int64_t frame = source->rtNeededFrame;
        const double speed = source->rtNeededSpeed;
        source->rtNeededAt = INT64_MAX;  // each source once
        if (neededAt - target < static_cast<int64_t>(ClipSource::kFifoFrames)) {
            const RepeatHeads::Entry* entry = heads.find(source->serial(), frame, speed);
            if (entry != nullptr && entry->channels == source->channels()) {
                // Read from the entry; the stream is asked for what follows it (a span no longer than a head never
                // reads the stream, and then nothing is asked twice).
                source->takeHead(heads.data(*entry), entry->frame, entry->frames, entry->speed, headEpoch_);
                source->follow(entry->frame, entry->frames, entry->speed, neededAt + static_cast<int64_t>(entry->frames));
            } else if (!source->holds(frame, speed)) {
                // No entry that is this source's at this frame and speed: parked as after a seek, heard again when its
                // prime is served. The drums, the click and the clock are exact all the same.
                source->park(frame, neededAt, speed);
                inexact = true;
            }
        } else if (!source->holds(frame, speed)) {
            // First needed later (a clip that begins inside the span): the prime path has it ready before it sounds.
            source->park(frame, neededAt, speed);
        }
    }
    // Counted unless the user's own action interrupted these sources within the last 200 ms (FR-056).
    if (inexact && sinceMove_ + static_cast<int64_t>(cursor) > moveBlock_ + kRepeatGraceFrames) inexactPassages_.fetch_add(1, std::memory_order_relaxed);
    const RepeatHeads* old = reading_;
    reading_ = &heads;
    releaseRepeatHeads(old);
}

int64_t TransportRenderer::wrapRepeat(uint32_t cursor) {
    // Rule 14, and rule 16's jump: the clock goes back to the span's start, or to the clip's start of the rule that
    // waited for this span end, which then is the rule.
    const int64_t from = wrapEnd_;
    int64_t target = span_.start;
    if (jumpReady_) {
        target = jumpFrame_;
        rule_ = pendingRule_;
        pendingRule_ = RepeatRule{};
        pendingAtSpanEnd_ = false;
        jumpReady_ = false;
        if (pendingHeads_ != nullptr) {
            const RepeatHeads* old = heads_;
            heads_ = pendingHeads_;
            pendingHeads_ = nullptr;
            releaseRepeatHeads(old);
            orders_.rule = orders_.pending;
            orders_.pending = RepeatOrder{};
            ordersDirty_ = true;
        }
        passes_ = 0;
    } else {
        ++passes_;
    }
    takeRepeatHeads(*heads_, target, cursor);
    if (clickWrapCount_ < clickWraps_.size()) clickWraps_[clickWrapCount_++] = ClickWrap{cursor, tempo_.frameToBeats(target)};
    lastWrapFrom_ = from;
    lastWrapTo_ = target;
    lastWrapOffset_ = static_cast<int64_t>(cursor);
    wrappedThisBlock_ = true;
    // The pass that begins here: its span, and whether it wraps too.
    span_ = repeatSpanAt(rule_, tempo_, target);
    committed_ = repeatArmed() && target <= span_.end - kRepeatFadeFrames;
    wrapEnd_ = committed_ ? span_.end : INT64_MAX;
    fadeOutEnd_ = wrapEnd_;
    fadeInStart_ = target;
    return target;
}

void TransportRenderer::fadeClip(float* interleaved, uint32_t channels, int64_t position, uint32_t frames) const {
    // Rule 14: the clip's audio before the rack, down to nothing at a wrap and up from nothing after it. A stretch
    // lies inside one fade or outside both (renderPlaying cuts at their edges); a frame at full level is not touched.
    const bool out = fadeOutEnd_ != INT64_MAX && position + static_cast<int64_t>(frames) > fadeOutEnd_ - kRepeatFadeFrames;
    const bool in = fadeInStart_ != INT64_MIN && position < fadeInStart_ + kRepeatFadeFrames && position + static_cast<int64_t>(frames) > fadeInStart_;
    if (!out && !in) return;
    const float whole = static_cast<float>(kRepeatFadeFrames);
    for (uint32_t i = 0; i < frames; ++i) {
        const int64_t at = position + static_cast<int64_t>(i);
        float gain = 1.0f;
        if (out) gain = static_cast<float>(std::clamp<int64_t>(fadeOutEnd_ - at, 0, kRepeatFadeFrames)) / whole;
        if (in) gain *= static_cast<float>(std::clamp<int64_t>(at - fadeInStart_, 0, kRepeatFadeFrames)) / whole;
        if (gain == 1.0f) continue;
        for (uint32_t c = 0; c < channels; ++c) interleaved[static_cast<size_t>(i) * channels + c] *= gain;
    }
}

}  // namespace tembra
