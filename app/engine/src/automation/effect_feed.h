// An effect's feed (feature 015; contracts/engine-c-abi-v13.md, renderer rules 2, 6, 9 to 13): for each of an
// effect's 24 settings the entry that feeds it, or none, with its cursor and whether a way is left. One lives in every slot
// of the effect pool, beside the effect, and is the callback's alone. The renderer fills it when it takes a table;
// the rack gives it each stretch its effect is about to process; the effect asks it at its control ticks.
//
//  - At rest (the curve has one value over the stretch, or the transport stands): the setting's value is the curve's
//    stored number, laid over the effect's plain settings and handed to apply() the way a setter's value is, and only
//    when it differs from the last one given (rule 6).
//  - Moving: at each control tick the effect asks tickOf(). The answer is the exact value at the end of the tick's
//    period, and whether it continues what the setting was given last; the setting's smoother follows it (rule 10,
//    SettingSmoother::follow). A delay's time and a reverb's pre-delay ask targetAt(): the exact value alone, which
//    their 60 ms glide goes to; a compressor's attack and release take the same as a setter's value.
//  - Whatever is not continuous with what the smoother holds (another entry, a sudden change, a place that jumped, a
//    curve that begins to move while the setting is still on its way) starts a way to the curve: what the smoother
//    holds less the curve's value there, which the smoother loses as it loses the way to a hand's value, a part of
//    it each period (rule 9: a sudden change by a curve steps no harder than the same change by hand, SC-005). The
//    way is the smoother's, in the quantity it runs along; the feed keeps only that one is left. It does not ask how
//    the setting came to hold what it holds: the smoother measures its own value at the tick, so an effect that
//    sounded before its first entry came is taken up without a step and an effect that starts from reset() (it was
//    given the exact value, and took it at once) has no way to go.
//  - An effect its rack passed over is asleep, is given nothing, and starts from the exact value (rule 11).
//  - Rule 13: wherever the feed gives a value it has read from a curve, it looks whether a sudden change lies between
//    the stretch it gave last and this one, and counts the ones whose place is more than 48 frames behind the frame the
//    value is given at (lateChanges). A tick's period reaches 32 frames ahead, so the count is zero unless a tick did
//    not ask; a new entry, a jump of the place and a sleep begin the count again.
//
// Rest or move is asked over the stretch widened by one control period on each side: a tick's period reaches up to 32
// frames beyond its stretch, and asked so, an effect is given the same values at the same frames whatever the block
// size. A way that is still left when its curve comes to rest is finished at the ticks, for the same reason. A feed
// belongs to the effect whose handle it was given last; the rack uses it only while that handle is the slot's own, so
// a slot that was reused never follows its old effect's curves (rule 2). The 24 entries are written before they are
// read and are not initialised when a slot is made.
//
// Header-only and callback-only: no allocation, lock or trace; per stretch a bounded look at each fed curve
// (curve_eval.h), per tick and moving setting one evaluation.
#ifndef TEMBRA_AUTOMATION_EFFECT_FEED_H
#define TEMBRA_AUTOMATION_EFFECT_FEED_H

#include <cmath>
#include <cstdint>
#include <cstring>
#include <limits>

#include "automation/automation_curve.h"
#include "automation/curve_eval.h"
#include "automation/span.h"
#include "effects/effect_kinds.h"

namespace tembra::automation {

/** What a setting a curve moves is given at a control tick (rules 9 and 10), in the setting's own unit and range. */
struct FedTick {
    float exact = 0.0f;    // the curve's value at the end of the tick's period
    float against = 0.0f;  // where [anew]: the curve's value where the smoother's own stands, which the way is measured from
    bool anew = false;     // [exact] does not continue what the setting was given last: a way to the curve starts
};

class EffectFeed {
public:
    static constexpr uint32_t kParams = fx::kMaxParams;

    EffectFeed() {}  // the entries and the plain settings are left as they are: see the file comment

    EffectFeed(const EffectFeed&) = delete;
    EffectFeed& operator=(const EffectFeed&) = delete;

    // --- The block prologue: a table is taken -------------------------------------------------------------------------

    /** The entry of setting [param] of the effect [handle] is [curve]. Another effect's entries are forgotten first. */
    void set(uint32_t handle, uint32_t param, const AutomationCurve* curve) {
        if (param >= kParams || curve == nullptr) return;
        if (handle != handle_ || fed_ == 0) adopt(handle);
        const uint32_t bit = 1u << param;
        Entry& entry = entries_[param];
        if ((fed_ & bit) != 0 && entry.curve == curve) return;
        if ((fed_ & bit) == 0) {
            entry.onItsWay = false;
            entry.given = kNothing;
            valued_ &= ~bit;  // nothing was given for it yet: until then the effect keeps its plain value
        }
        entry.curve = curve;
        entry.cursor = CurveCursor{};  // found again by the search (rule 4)
        fed_ |= bit;
        check_ |= bit;                 // another object: what it says next may not be what the setting holds (rule 9)
    }

    /** The entry of [param] went, if it still was [curve]: the pointer is compared and never followed. */
    void clear(uint32_t param, const AutomationCurve* curve) {
        if (param >= kParams) return;
        const uint32_t bit = 1u << param;
        if ((fed_ & bit) == 0 || entries_[param].curve != curve) return;
        entries_[param].curve = nullptr;
        fed_ &= ~bit;
        moving_ &= ~bit;
        check_ &= ~bit;
        valued_ &= ~bit;
        returned_ = true;  // the setting is its plain value again, and the effect is told
    }

    /** A session ends: no entry, no effect. */
    void release() {
        handle_ = 0;
        fed_ = 0;
        moving_ = 0;
        check_ = 0;
        valued_ = 0;
        returned_ = false;
        attached_ = false;
        heard_ = UINT64_MAX;
        late_ = 0;
#ifdef TEMBRA_BUILD_TESTS
        heldBack_ = 0;
#endif
    }

    // --- The rack --------------------------------------------------------------------------------------------------------

    /** The effect these entries belong to (0: none). */
    uint32_t handle() const { return handle_; }
    bool fed() const { return fed_ != 0; }
    /** The rack has given the effect this feed, and takes it away again when the entries go. */
    bool attached() const { return attached_; }
    void attach() { attached_ = true; }
    void detach() {
        attached_ = false;
        returned_ = false;
        heard_ = UINT64_MAX;
    }

    /** The effect's plain settings as the rack last took them, clamped, and its kind (for the ranges). */
    void keepPlain(const float* values, uint32_t kind) {
        std::memcpy(plain_, values, sizeof(plain_));
        kind_ = kind;
    }
    const float* plain() const { return plain_; }

    /**
     * Rules 5, 6, 9, 11 and 12 for the [frames] of [span], which the effect is about to process. True when the effect
     * must be given its settings again (overlay(), then apply()): a resting value differs from the last one given, a
     * setting began or stopped moving, an entry went, or the effect slept.
     */
    bool begin(const Span& span, uint32_t frames) {
        const bool woke = heard_ != span.clock;  // rule 11: it processed nothing in the frames before these
        const bool jumped = span.frame != nextFrame_ || span.framesPerBeat != framesPerBeat_ || span.still != still_;
        heard_ = span.clock + frames;
        nextFrame_ = span.still ? span.frame : span.frame + static_cast<int64_t>(frames);
        framesPerBeat_ = span.framesPerBeat;
        still_ = span.still;
        frame_ = span.frame;
        bool apply = returned_ || woke;
        returned_ = false;
        if (woke || jumped) {
            // Rule 13: what lies behind an effect that slept, or whose place jumped, was never its feed's to give.
            for (uint32_t bits = fed_; bits != 0; bits &= bits - 1) entries_[lowest(bits)].cursor.seen = kUnseen;
        }
        uint32_t moving = 0;
        const double from = edgeOf(span.frame - kStride, span.framesPerBeat);
        const double to = edgeOf(span.frame + static_cast<int64_t>(frames) + kStride, span.framesPerBeat);
        for (uint32_t bits = fed_; bits != 0; bits &= bits - 1) {
            const uint32_t param = lowest(bits);
            const uint32_t bit = 1u << param;
            Entry& entry = entries_[param];
            const bool moved = (moving_ & bit) != 0 && !woke;
            bool moves = !span.still && movesIn(*entry.curve, entry.cursor, from, to);
            // A way that is still left when the curve comes to rest is finished at the ticks: the same values at
            // every block size, where a setter's value would be stepped to from the middle of it.
            if (!moves && !span.still && moved && !jumped && (check_ & bit) == 0 && entry.onItsWay) moves = true;
            if (moves) {
                moving |= bit;
                if (!moved || jumped) check_ |= bit;
                if (woke || (valued_ & bit) == 0) {
                    // What the effect is given before its first tick: the exact value of its first frame. An effect
                    // that starts from reset() takes it at once, and the tick then finds nothing to correct; one that
                    // sounds takes it as a setter's value, and the tick takes it up from wherever it has come to.
                    if (woke) entry.onItsWay = false;
                    entry.cursor.written = clamped(param, valueAtFrame(*entry.curve, entry.cursor, span.frame, span.framesPerBeat));
                    wrote(entry, span.frame);
                    valued_ |= bit;
                }
                continue;
            }
            // Rule 6: at rest, the stored number of the point the cursor stands at; stopped, the value of the place.
            const float value = clamped(param, span.still ? valueAtFrame(*entry.curve, entry.cursor, span.frame, span.framesPerBeat) : entry.curve->points()[entry.cursor.stretch].value);
            entry.onItsWay = false;
            entry.cursor.written = value;
            valued_ |= bit;
            if (!(value == entry.given) || woke) {
                entry.given = value;
                apply = true;
                wrote(entry, span.frame);  // the value of the stretch the cursor stands in, given from this frame on
            }
        }
        check_ &= moving;
        if (moving != moving_) apply = true;
        moving_ = moving;
        return apply;
    }

    /**
     * The settings to hand to apply(): the plain ones with every fed setting's value laid over (rule 6), at rest the
     * resting value and moving the curve's value it was given last, which is its smoother's target. A setting whose
     * entry is new keeps its plain value until begin() has seen it.
     */
    void overlay(float* values) const {
        std::memcpy(values, plain_, sizeof(plain_));
        for (uint32_t bits = fed_ & valued_; bits != 0; bits &= bits - 1) {
            const uint32_t param = lowest(bits);
            values[param] = entries_[param].cursor.written;
        }
    }

    // --- The effect, in process() ----------------------------------------------------------------------------------------

    /** True while a curve moves setting [index] in the stretch being processed: the effect asks at its ticks. */
    bool moves(uint32_t index) const { return ((moving_ >> index) & 1u) != 0 && !heldBack(); }
    /** True while any setting moves. */
    bool moving() const { return moving_ != 0 && !heldBack(); }

    /**
     * Rules 9 and 10, at a control tick of a moving setting: the exact value at the end of the tick's period, and
     * whether the setting's smoother can take it as the continuation of what it holds. The effect follows it and
     * answers with took().
     */
    FedTick tickOf(uint32_t index) {
        Entry& entry = entries_[index];
        const uint32_t bit = 1u << index;
        const int64_t end = frame_ + kStride;
        FedTick tick;
        if ((check_ & bit) != 0) {
            // Rule 9: the setting began to move, its entry is another object or its place jumped. What its smoother
            // holds is taken up from where it is: it stands against the curve's value of this frame, and a smoother
            // that is already on the curve has no way to go.
            check_ &= ~bit;
            tick.against = clamped(index, valueAtFrame(*entry.curve, entry.cursor, frame_, framesPerBeat_));
            tick.anew = true;
            wrote(entry, frame_);  // rule 13: a setting that begins to move is given what its curve did since its rest
        }
        // A sudden change inside the period is not continuous with what was given last: the way starts at the change.
        const bool sudden = nextJump(*entry.curve, entry.cursor, edgeOf(frame_, framesPerBeat_), edgeOf(end, framesPerBeat_)) != kNoJump;
        tick.exact = clamped(index, valueAtFrame(*entry.curve, entry.cursor, end, framesPerBeat_));
        wrote(entry, frame_);
        if (sudden) {
            tick.against = tick.exact;
            tick.anew = true;
        }
        entry.cursor.written = tick.exact;
        valued_ |= bit;
        entry.given = kNothing;  // at its next rest it is given the resting value again
        return tick;
    }

    /** The smoother of setting [index] followed its tick; [onItsWay] while a way to the curve is left (rule 9). */
    void took(uint32_t index, bool onItsWay) { entries_[index].onItsWay = onItsWay; }

    /** [value] within the range of setting [index]. */
    float within(uint32_t index, float value) const { return clamped(index, value); }

    /**
     * The same for a setting that has a way of its own to a new value (a delay's time, a reverb's pre-delay: a glide of
     * 60 ms) or that is taken as it comes (a compressor's attack and release): the exact value, with no way to it.
     */
    float targetAt(uint32_t index) {
        Entry& entry = entries_[index];
        check_ &= ~(1u << index);
        const float value = clamped(index, valueAtFrame(*entry.curve, entry.cursor, frame_ + kStride, framesPerBeat_));
        wrote(entry, frame_);
        entry.cursor.written = value;
        valued_ |= 1u << index;
        entry.given = kNothing;
        return value;
    }

    /** The effect rendered [frames] of the stretch since begin() or the last call: its next tick is that much later. */
    void advance(uint32_t frames) {
        if (!still_) frame_ += static_cast<int64_t>(frames);
#ifdef TEMBRA_BUILD_TESTS
        heldBack_ = frames >= heldBack_ ? 0 : heldBack_ - frames;
#endif
    }

    /**
     * Rule 13: the sudden changes this feed first gave more than 48 frames after their place since the last call. The
     * rack hands them on to the renderer, which adds them to automation_late.
     */
    uint32_t takeLate() {
        const uint32_t late = late_;
        late_ = 0;
        return late;
    }

#ifdef TEMBRA_BUILD_TESTS
    /**
     * Rule 13's seam: the feed is held back for the next [frames] frames its effect renders. No setting moves for the
     * effect meanwhile (its ticks step as without a feed), so what the curves do on the way is given that much later.
     * No build but the tests' has it.
     */
    void holdBackForTest(uint32_t frames) { heldBack_ = frames; }
#endif

private:
    struct Entry {
        const AutomationCurve* curve;
        CurveCursor cursor;     // cursor.written: the curve's value the setting was given last, at rest or at a tick
        bool onItsWay;          // rule 9: its smoother has not yet lost the way it took up at a value that did not continue
        float given;            // the resting value last handed to apply(); kNothing after a tick or before the first
    };

    static constexpr float kNothing = std::numeric_limits<float>::quiet_NaN();

#ifdef TEMBRA_BUILD_TESTS
    bool heldBack() const { return heldBack_ != 0; }
#else
    static constexpr bool heldBack() { return false; }
#endif

    /** Rule 13: the value just read from [entry]'s curve at its cursor's place is given at [frame]. */
    void wrote(Entry& entry, int64_t frame) { late_ += lateChanges(*entry.curve, entry.cursor, entry.cursor.stretch, frame, framesPerBeat_); }

    static uint32_t lowest(uint32_t bits) {
        uint32_t index = 0;
        while (((bits >> index) & 1u) == 0) ++index;
        return index;
    }

    float clamped(uint32_t index, float value) const { return fx::paramCount(kind_) != 0 ? fx::clampParam(kind_, index, value) : value; }

    void adopt(uint32_t handle) {
        handle_ = handle;
        fed_ = 0;
        moving_ = 0;
        check_ = 0;
        valued_ = 0;
        returned_ = false;
        heard_ = UINT64_MAX;
#ifdef TEMBRA_BUILD_TESTS
        heldBack_ = 0;
#endif
    }

    uint32_t handle_ = 0;
    uint32_t fed_ = 0;       // bit n: setting n has an entry
    uint32_t moving_ = 0;    // bit n: its curve moves in the stretch being processed
    uint32_t check_ = 0;     // bit n: at its next tick, what the smoother holds is measured against the curve (rule 9)
    uint32_t valued_ = 0;    // bit n: its entry's cursor.written holds a value the effect was given or is about to be
    uint32_t kind_ = 0;
    uint32_t late_ = 0;      // rule 13: counted since takeLate()
#ifdef TEMBRA_BUILD_TESTS
    uint32_t heldBack_ = 0;  // the seam: frames the effect still renders without being fed
#endif
    bool returned_ = false;  // an entry went since the effect was last given its settings
    bool attached_ = false;
    bool still_ = false;
    uint64_t heard_ = UINT64_MAX;  // the clock at the end of the last stretch the effect processed with the feed
    int64_t nextFrame_ = 0;
    int64_t frame_ = 0;            // the transport frame of the effect's next sample
    double framesPerBeat_ = 0.0;
    Entry entries_[kParams];       // entry n is written when bit n of fed_ is set, and not read before
    float plain_[kParams];         // written by keepPlain (the rack's first look at the effect's settings) before anything reads it
};

}  // namespace tembra::automation

#endif  // TEMBRA_AUTOMATION_EFFECT_FEED_H
