#include "effects/effect_rack.h"

#include <algorithm>
#include <cstring>

namespace tembra::fx {

namespace {

/** [out] = [dry] + p * ([out] - [dry]) per frame, p from [presence]; exact at both ends of the ramp. */
void blend(float* out, const float* dry, uint32_t frames, Presence& presence) {
    for (uint32_t i = 0; i < frames; ++i) {
        const float p = presence.next();
        if (p >= 1.0f) continue;
        if (p <= 0.0f) {
            out[2 * i] = dry[2 * i];
            out[2 * i + 1] = dry[2 * i + 1];
            continue;
        }
        out[2 * i] = dry[2 * i] + p * (out[2 * i] - dry[2 * i]);
        out[2 * i + 1] = dry[2 * i + 1] + p * (out[2 * i + 1] - dry[2 * i + 1]);
    }
}

/**
 * Coming in (FR-051). An effect that starts from reset() while sound passes hears that sound begin in the middle of a
 * wave. The blend hides what the effect makes of the jump for its 10 ms; but an effect whose lines hold the sound
 * (Effect::holdsSound: the delay, the reverb) gives the jump back later, one echo on or at its pre-delay, at full
 * presence: a click. So while such an effect comes in from nothing, or its rack does, what it hears comes in with it.
 * `reached` is the highest presence since the last start from reset(), the effect's own times the rack's: the effect
 * is given the input times that, and its output is divided by it again, so what goes on to the blend is what the
 * effect would have made of the whole sound, but for what its lines hold: a sound that fades in. Once both have been
 * wholly in, the effect hears the sound as it is, whatever its presence does afterwards.
 *
 * The two ramps are copies: the blends that follow walk the same frames. [undo] false scales the input before
 * process(), true divides the output after it.
 */
void fadeSend(float* stereo, uint32_t frames, Presence own, float ownReached, Presence rack, float rackReached, bool undo) {
    for (uint32_t i = 0; i < frames; ++i) {
        ownReached = std::max(ownReached, own.next());
        rackReached = std::max(rackReached, rack.next());
        const float heard = ownReached * rackReached;
        if (heard >= 1.0f) return;  // wholly in: the rest of the stretch is heard as it is
        const float gain = !undo ? heard : heard > 0.0f ? 1.0f / heard : 0.0f;
        stereo[2 * i] *= gain;
        stereo[2 * i + 1] *= gain;
    }
}

}  // namespace

void EffectRack::setPending(bool pending) {
    // The pool counts the racks that are between two orders: while there is one, the callback does not report the
    // table as settled and the host frees nothing that table dropped (EffectPool::sweep).
    if (pending == pending_) return;
    pending_ = pending;
    if (pool_ != nullptr) pool_->rackChanging(pending ? 1 : -1);
}

void EffectRack::bind(EffectPool* pool, uint32_t target, uint32_t rate) {
    setPending(false);
    pool_ = pool;
    target_ = target;
    current_ = RackOrder{};
    wanted_ = RackOrder{};
    for (bool& leaving : leaving_) leaving = false;
    presence_.prepare(static_cast<double>(rate == 0 ? 48000 : rate));
    presence_.snap(1.0f);
    reached_ = 1.0f;
    moving_ = false;
    present_ = false;
}

// --- Once per render block ---------------------------------------------------------------------------------------------

void EffectRack::setOrder(const RackOrder& order) {
    if (pool_ == nullptr || order == wanted_) return;
    wanted_ = order;
    if (wanted_ == current_) {
        // Back to what runs: whatever was fading out for the change fades back in.
        setPending(false);
        for (bool& leaving : leaving_) leaving = false;
    } else {
        setPending(true);
        markLeaving();
    }
    moving_ = true;
}

void EffectRack::markLeaving() {
    // The effects that keep their place among the others are a longest common subsequence of the two orders (at most
    // eight by eight); every other effect of the current order leaves or moves, and fades out first.
    uint8_t length[kRackEffects + 1][kRackEffects + 1] = {};
    for (int32_t i = static_cast<int32_t>(current_.count) - 1; i >= 0; --i) {
        for (int32_t j = static_cast<int32_t>(wanted_.count) - 1; j >= 0; --j) {
            length[i][j] = current_.slot[i] == wanted_.slot[j] ? static_cast<uint8_t>(length[i + 1][j + 1] + 1)
                                                               : std::max(length[i + 1][j], length[i][j + 1]);
        }
    }
    uint32_t i = 0;
    uint32_t j = 0;
    while (i < current_.count) {
        if (j < wanted_.count && current_.slot[i] == wanted_.slot[j]) {
            leaving_[i] = false;
            ++i;
            ++j;
        } else if (j >= wanted_.count || length[i + 1][j] >= length[i][j + 1]) {
            leaving_[i] = true;
            ++i;
        } else {
            ++j;
        }
    }
}

void EffectRack::sync(uint32_t poolSlot, double framesPerBeat) {
    EffectSlot& slot = pool_->slot(poolSlot);
    if (slot.framesPerBeat != framesPerBeat) {
        slot.framesPerBeat = framesPerBeat;
        slot.effect->setFramesPerBeat(framesPerBeat);
    }
    float values[kMaxParams];
    if (pool_->params(poolSlot).take(values, slot.seenVersion)) {
        // Clamped again here: a store through a handle that went stale between a setter's check and its store may have
        // landed in the block of the effect that reuses the slot, and apply() is promised values inside its ranges.
        const uint32_t kind = pool_->kindOf(poolSlot);
        for (uint32_t i = 0; i < kMaxParams; ++i) values[i] = EffectPool::clampFor(kind, i, values[i]);
        // Feature 015, rule 2: the plain settings go on being stored behind the curves. The feed keeps them, and an
        // effect that follows curves is given them with its curves' values laid over.
        slot.feed.keepPlain(values, kind);
        if (slot.feed.attached() && feeds(poolSlot, slot)) slot.feed.overlay(values);
        slot.effect->apply(values);
    }
}

bool EffectRack::feeds(uint32_t poolSlot, const EffectSlot& slot) const {
    // The feed's entries are this effect's while the handle they came with is the slot's own (rule 2: a stale handle
    // is passed over).
    return slot.feed.fed() && pool_->resolve(slot.feed.handle()) == static_cast<int32_t>(poolSlot);
}

void EffectRack::follow(uint32_t poolSlot, EffectSlot& slot, uint32_t frames) {
    automation::EffectFeed& feed = slot.feed;
    Effect& effect = *slot.effect;
    if (span_ == nullptr || !feeds(poolSlot, slot)) {
        if (feed.attached()) {
            // Rule 2: its entries went. The effect is its plain settings again, reached as a setter's values are.
            feed.detach();
            effect.feedFrom(nullptr);
            effect.apply(feed.plain());
        }
        return;
    }
    feed.attach();
    effect.feedFrom(&feed);
    // Rule 10: the place of the call's first frame. Rule 6: the settings again when a resting value differs from the
    // last one given, a setting began or stopped moving, or the effect slept (rule 11).
    automation::Span span = *span_;
    span.clock += spanOffset_;
    if (!span.still) span.frame += static_cast<int64_t>(spanOffset_);
    if (feed.begin(span, frames)) {
        float values[kMaxParams];
        feed.overlay(values);
        effect.apply(values);
    }
}

void EffectRack::prepare(double framesPerBeat) {
    if (pool_ == nullptr || vacant()) return;
    if (pending_ && current_.count == 0) tryAdopt();  // nothing has to fade out first
    presence_.setTarget(pool_->rackEnabled(target_) ? 1.0f : 0.0f);
    const uint64_t block = pool_->block();
    for (uint32_t i = 0; i < current_.count; ++i) {
        const uint32_t poolSlot = current_.slot[i];
        EffectSlot& slot = pool_->slot(poolSlot);
        sync(poolSlot, framesPerBeat);
        slot.sounded.store(false, std::memory_order_relaxed);
        const bool in = !leaving_[i] && pool_->params(poolSlot).isEnabled();
        slot.presence.setTarget(in ? 1.0f : 0.0f);
        // Held although the newest table dropped it: the host may have destroyed it and must not free it yet.
        if (leaving_[i]) slot.lastHeld.store(block, std::memory_order_release);
    }
    if (pending_) {
        // The effects about to enter have their settings before the order is adopted, which may be inside this block.
        for (uint32_t j = 0; j < wanted_.count; ++j) {
            const uint32_t poolSlot = wanted_.slot[j];
            if (current_.holds(poolSlot)) continue;
            if (pool_->slot(poolSlot).owner == EffectSlot::kNoOwner) sync(poolSlot, framesPerBeat);
        }
    }
    refresh();
}

// --- The change of order -------------------------------------------------------------------------------------------------

uint32_t EffectRack::framesUntilOut() const {
    uint32_t frames = 0;
    for (uint32_t i = 0; i < current_.count; ++i) {
        if (!leaving_[i]) continue;
        const Presence& presence = pool_->slot(current_.slot[i]).presence;
        if (presence.target() != 0.0f) return 1;  // not told yet: the next block's prepare() starts its fade
        frames = std::max(frames, presence.framesToTarget());
    }
    return frames;
}

bool EffectRack::tryAdopt() {
    if (!pending_) return true;
    for (uint32_t i = 0; i < current_.count; ++i) {
        if (leaving_[i] && !pool_->slot(current_.slot[i]).presence.atZero()) return false;
    }
    letGo();
    // An effect another rack is still fading out cannot run in two racks at once: wait for that rack to let it go.
    for (uint32_t j = 0; j < wanted_.count; ++j) {
        const uint8_t owner = pool_->slot(wanted_.slot[j]).owner;
        if (owner != EffectSlot::kNoOwner && owner != target_ + 1) return false;
    }
    adopt();
    return true;
}

void EffectRack::letGo() {
    // The effects that leave for good are out of the sound and were reset when they got there. The rack drops them
    // here and not at the adoption, which may have to wait for an effect another rack still holds: two racks that
    // exchange their effects in one table (two tracks that change places) would otherwise each wait for the other to
    // adopt first, for ever. The ones that only change their place stay, at zero, until the adoption.
    RackOrder kept;
    bool keptLeaving[kRackEffects] = {};
    for (uint32_t i = 0; i < current_.count; ++i) {
        const uint32_t poolSlot = current_.slot[i];
        if (leaving_[i] && !wanted_.holds(poolSlot)) {
            EffectSlot& gone = pool_->slot(poolSlot);
            gone.owner = EffectSlot::kNoOwner;
            gone.sounded.store(false, std::memory_order_relaxed);
            continue;
        }
        keptLeaving[kept.count] = leaving_[i];
        kept.slot[kept.count++] = static_cast<uint16_t>(poolSlot);
    }
    if (kept.count == current_.count) return;
    current_ = kept;
    for (uint32_t i = 0; i < kRackEffects; ++i) leaving_[i] = keptLeaving[i];
}

void EffectRack::adopt() {
    const RackOrder old = current_;
    for (uint32_t i = 0; i < old.count; ++i) {
        if (wanted_.holds(old.slot[i])) continue;
        EffectSlot& gone = pool_->slot(old.slot[i]);  // at zero, and reset when it got there
        gone.owner = EffectSlot::kNoOwner;
        gone.sounded.store(false, std::memory_order_relaxed);
    }
    current_ = wanted_;
    for (uint32_t j = 0; j < current_.count; ++j) {
        const uint32_t poolSlot = current_.slot[j];
        EffectSlot& slot = pool_->slot(poolSlot);
        const int32_t before = old.indexOf(poolSlot);
        const bool stays = before >= 0 && !leaving_[before];
        if (!stays) {
            // Entering or moved: it holds nothing (a new effect is as reset() leaves it, a moved one was reset at zero)
            // and comes in from nothing.
            slot.gate.rest();
            slot.presence.snap(0.0f);
            slot.reached = 0.0f;
            slot.presence.setTarget(pool_->params(poolSlot).isEnabled() ? 1.0f : 0.0f);
        }
        slot.owner = static_cast<uint8_t>(target_ + 1);
    }
    for (bool& leaving : leaving_) leaving = false;
    setPending(false);
    // A rack that held nothing had nothing to fade: its own ramp stands where its switch is.
    if (old.count == 0) {
        presence_.snap(pool_->rackEnabled(target_) ? 1.0f : 0.0f);
        reached_ = presence_.value();
    }
}

// --- Sound ---------------------------------------------------------------------------------------------------------------

void EffectRack::process(float* stereo, uint32_t frames) {
    if (pool_ == nullptr) return;
    while (frames > 0) {
        uint32_t n = frames;
        if (pending_ && !tryAdopt()) {
            // The old order runs until the leaving effects are out, and not a frame longer.
            const uint32_t left = framesUntilOut();
            if (left > 0 && left < n) n = left;
        }
        if (presence_.atZero()) {
            // The rack is off and the sound passes it as it is: that sound is what enters each of its effects.
            if (pool_->tapping()) {
                for (uint32_t i = 0; i < current_.count; ++i) pool_->tapInput(current_.slot[i], stereo, n);
            }
            advanceChunk(n);
        } else {
            renderChunk(stereo, n);
        }
        spanOffset_ += n;
        stereo += static_cast<size_t>(n) * 2;
        frames -= n;
    }
    if (pending_) tryAdopt();
    refresh();
}

void EffectRack::renderChunk(float* stereo, uint32_t frames) {
    const size_t bytes = static_cast<size_t>(frames) * 2 * sizeof(float);
    const bool rackFades = !presence_.atOne();
    if (rackFades) std::memcpy(pool_->rackDry(), stereo, bytes);
    // The spectrum's tap (revision 10, renderer rule 10): while a watch slot names an equaliser, each effect's input
    // is offered to the pool before the effect touches it, whatever the effect's switch or presence; the pool keeps
    // the mono sum of what enters a watched equaliser and nothing of any other effect.
    const bool tapping = pool_->tapping();
    for (uint32_t i = 0; i < current_.count; ++i) {
        EffectSlot& slot = pool_->slot(current_.slot[i]);
        if (tapping) pool_->tapInput(current_.slot[i], stereo, frames);
        if (slot.presence.atZero()) continue;  // off, or gone: not a call
        const bool fades = !slot.presence.atOne();
        if (fades) std::memcpy(pool_->effectDry(), stereo, bytes);
        Effect& effect = *slot.effect;
        // Coming in from nothing, or its rack is: an effect whose lines hold the sound hears it fade in (fadeSend).
        const bool comingIn = (slot.reached < 1.0f || reached_ < 1.0f) && effect.holdsSound();
        if (comingIn) fadeSend(stereo, frames, slot.presence, slot.reached, presence_, reached_, false);
        if (slot.gate.admit(stereo, frames, effect.ringSeconds())) {
            follow(current_.slot[i], slot, frames);  // feature 015: the effect's curves, for the frames it is about to process
            effect.process(stereo, frames);
            if (slot.feed.attached()) late_ += slot.feed.takeLate();  // rule 13: what the stretch and its ticks counted
            slot.sounded.store(true, std::memory_order_relaxed);
            if (comingIn) fadeSend(stereo, frames, slot.presence, slot.reached, presence_, reached_, true);
            if (slot.gate.finish(stereo, frames)) effect.reset();
        }
        if (fades) {
            blend(stereo, pool_->effectDry(), frames, slot.presence);
            if (slot.presence.atZero()) {
                effect.reset();  // out of the sound: it starts clean when it returns
                slot.gate.rest();
                slot.reached = 0.0f;
            } else {
                slot.reached = std::max(slot.reached, slot.presence.value());  // a ramp moves one way within a stretch
            }
        }
    }
    if (rackFades) {
        blend(stereo, pool_->rackDry(), frames, presence_);
        if (presence_.atZero()) {
            resetSound();
            reached_ = 0.0f;
        } else {
            reached_ = std::max(reached_, presence_.value());
        }
    }
}

void EffectRack::advanceChunk(uint32_t frames) {
    // No sound passes: whatever comes in has nothing to hear, and is wholly in once its ramp is.
    for (uint32_t i = 0; i < current_.count; ++i) {
        EffectSlot& slot = pool_->slot(current_.slot[i]);
        if (slot.presence.settled()) continue;
        slot.presence.advance(frames);
        if (slot.presence.atZero()) {
            slot.effect->reset();
            slot.gate.rest();
            slot.reached = 0.0f;
        } else {
            slot.reached = std::max(slot.reached, slot.presence.value());
        }
    }
    if (!presence_.settled()) {
        presence_.advance(frames);
        if (presence_.atZero()) {
            resetSound();
            reached_ = 0.0f;
        } else {
            reached_ = std::max(reached_, presence_.value());
        }
    }
}

void EffectRack::advance(uint32_t frames) {
    if (pool_ == nullptr || !moving_) return;
    advanceChunk(frames);
    if (pending_) tryAdopt();
    refresh();
}

void EffectRack::resetSound() {
    for (uint32_t i = 0; i < current_.count; ++i) {
        EffectSlot& slot = pool_->slot(current_.slot[i]);
        slot.effect->reset();
        slot.gate.rest();
    }
}

void EffectRack::reset() {
    if (pool_ == nullptr) return;
    resetSound();
}

void EffectRack::clear() {
    if (pool_ != nullptr) {
        resetSound();
        for (uint32_t i = 0; i < current_.count; ++i) {
            EffectSlot& slot = pool_->slot(current_.slot[i]);
            slot.owner = EffectSlot::kNoOwner;
            slot.sounded.store(false, std::memory_order_relaxed);
            slot.presence.snap(0.0f);
            slot.reached = 0.0f;
        }
    }
    current_ = RackOrder{};
    wanted_ = RackOrder{};
    setPending(false);
    for (bool& leaving : leaving_) leaving = false;
    presence_.snap(1.0f);
    reached_ = 1.0f;
    moving_ = false;
    present_ = false;
}

// --- State ---------------------------------------------------------------------------------------------------------------

void EffectRack::refresh() {
    bool moving = pending_ || !presence_.settled();
    bool present = false;
    for (uint32_t i = 0; i < current_.count; ++i) {
        const Presence& presence = pool_->slot(current_.slot[i]).presence;
        if (!presence.settled()) moving = true;
        if (!presence.atZero()) present = true;
    }
    moving_ = moving;
    present_ = present;
}

bool EffectRack::idle() const {
    if (pool_ == nullptr || !sounds()) return true;
    for (uint32_t i = 0; i < current_.count; ++i) {
        const EffectSlot& slot = pool_->slot(current_.slot[i]);
        if (!slot.presence.atZero() && !slot.gate.idle()) return false;
    }
    return true;
}

}  // namespace tembra::fx
