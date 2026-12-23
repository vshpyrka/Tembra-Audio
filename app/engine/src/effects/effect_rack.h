// One rack as the audio callback runs it (feature 013; contracts/engine-c-abi-v9.md, renderer rules 5 and 6;
// contracts/effect-dsp.md "Presence", "Rack switch", "Idle gate"): the order it processes now, the order the newest
// table asks for, each effect's presence, idle gate and settings, and the ramp of the rack's own switch. The renderer
// holds 65 of them over one EffectPool. Callback-only (but bind() and clear()); no allocation, no lock, no trace.
//
// Once per render block, before any sound of the block:
//
//     const RackTable& table = pool.beginBlock();
//     rack.setOrder(table.racks[target]);   // only when the table's version changed
//     rack.prepare(framesPerBeat);          // the switches, the tempo, one version compare per slot, apply() on a change
//
// and then, for every stretch of the block (the renderer cuts blocks at clip edges), exactly one of
//
//     rack.process(stereo, frames);         // the rack is in the sound: runs the effects in place
//     rack.advance(frames);                 // it is not: the ramps and a change of order move on without sound
//
// A new order (rule 6): the effects that leave, and those that change their place among the ones that stay, fade out
// over 10 ms while the old order keeps running; on the frame they reach zero the new order is adopted and the entering
// and moved effects fade in, 20 ms in all whatever the block size. The effects that keep their place (the longest
// common run of the two orders) never notice. An effect whose presence reaches zero is reset there, so it starts clean
// when it comes back; so is every effect of a rack whose own ramp reaches zero. A rack lets go of the effects that leave
// it for good as soon as they are out, before it adopts: the new order may name an effect another rack still holds,
// and racks that exchange their effects would otherwise wait for each other.
//
// Coming in (FR-051): an effect whose lines hold the sound (Effect::holdsSound: the delay, the reverb) and that starts
// from reset() while sound passes is given that sound faded in with its presence for the 10 ms of its way in, and its
// output divided by the same (EffectSlot::reached, and reached_ for the rack's switch). Its lines then never hold a
// sound that begins in the middle of a wave, which would come back as a click at full presence one echo later. Every
// other effect, and these once they have been wholly in, hear the sound as it is.
//
// The spectrum (revision 10, rule 10): in process(), while some watch slot names an equaliser (EffectPool::tapping),
// the rack offers the pool what is about to enter each of its effects, whatever that effect's switch or presence; the
// pool keeps the mono sum for the watched equalisers (effect_spectrum.h). advance() offers nothing: a rack that is not
// in the sound shows none.
//
// Automation (feature 015; contracts/engine-c-abi-v13.md, renderer rules 6, 10 and 11): a rack whose target has entries
// is given the stretch with process(). An effect whose slot's feed holds entries for it then follows them: before each
// call of its process() the feed learns the place of the call's first frame and says whether the effect must be given
// its settings again (the resting values laid over the plain ones); the effect asks the feed at its control ticks. An
// effect the rack passes over is given nothing. Without a stretch, or for a slot without entries, nothing here differs
// from feature 013.
#ifndef TEMBRA_EFFECTS_EFFECT_RACK_H
#define TEMBRA_EFFECTS_EFFECT_RACK_H

#include <cstdint>

#include "automation/span.h"
#include "effects/effect_pool.h"
#include "effects/presence.h"
#include "effects/rack_table.h"

namespace tembra::fx {

class EffectRack {
public:
    EffectRack() = default;

    EffectRack(const EffectRack&) = delete;
    EffectRack& operator=(const EffectRack&) = delete;

    /**
     * Host, before the callback can see the rack: the pool whose slots it runs (null unbinds), the target it is and the
     * stream's rate. The rack then holds nothing.
     */
    void bind(EffectPool* pool, uint32_t target, uint32_t rate);

    // --- Once per render block ---------------------------------------------------------------------------------------

    /** The order the newest table gives this rack. The order it already heads for changes nothing. */
    void setOrder(const RackOrder& order);

    /**
     * The rack's switch, and for every effect it holds: the tempo (before the settings, so an effect in time with the
     * project knows the beat when it first reads them), the settings when a whole new set stands in the block (one
     * version compare; apply() on a change), and its switch. [framesPerBeat] is the transport's.
     */
    void prepare(double framesPerBeat);

    // --- Per stretch of a block: one or the other ---------------------------------------------------------------------

    /** Runs the effects over [frames] interleaved stereo frames (1..kMaxBlockFrames) in place. */
    void process(float* stereo, uint32_t frames);
    /**
     * The same for a rack whose target has automation entries (feature 015; contracts/engine-c-abi-v13.md, renderer
     * rules 6, 10 and 11): [span] is the stretch these frames are. Before each call of an effect's process() its feed
     * is given the place of the call's first frame; an effect whose entries went is given its plain settings again.
     */
    void process(float* stereo, uint32_t frames, const automation::Span& span) {
        span_ = &span;
        spanOffset_ = 0;
        process(stereo, frames);
        span_ = nullptr;
    }

    /**
     * Rule 13: the sudden changes the feeds of this rack's effects first gave more than 48 frames after their place
     * since the last call. The renderer adds them to automation_late after each stretch it gave with a span.
     */
    uint32_t takeLate() {
        const uint32_t late = late_;
        late_ = 0;
        return late;
    }

    /** [frames] pass without the rack in the sound: ramps settle, an effect that reaches zero is reset, a change of order completes. */
    void advance(uint32_t frames);

    // --- State --------------------------------------------------------------------------------------------------------

    /** No effect and none on its way: nothing to prepare. */
    bool vacant() const { return current_.count == 0 && !pending_; }

    /** True when process() would touch the sound: an effect is present and the rack's own ramp is above zero. */
    bool sounds() const { return present_ && !presence_.atZero(); }

    /** True when silence in gives silence out and nothing rings: every effect is skipped or its idle gate is closed. */
    bool idle() const;

    /** A fade, a change of order or the rack's ramp is in progress. */
    bool moving() const { return moving_; }

    /** Forgets the sound of every effect it holds (rule 7, the guard of rule 8); the order, the switches and the ramps stay. */
    void reset();

    /** Host, while no callback can run (TransportRenderer::silence): reset(), then the rack holds nothing. */
    void clear();

    /** The order process() runs now. */
    const RackOrder& order() const { return current_; }
    /** True while a newer order waits for the leaving effects' fades. */
    bool changing() const { return pending_; }

private:
    void setPending(bool pending);
    void markLeaving();
    bool tryAdopt();
    void letGo();
    void adopt();
    uint32_t framesUntilOut() const;
    void sync(uint32_t poolSlot, double framesPerBeat);
    void renderChunk(float* stereo, uint32_t frames);
    void follow(uint32_t poolSlot, EffectSlot& slot, uint32_t frames);
    bool feeds(uint32_t poolSlot, const EffectSlot& slot) const;
    void advanceChunk(uint32_t frames);
    void resetSound();
    void refresh();

    EffectPool* pool_ = nullptr;
    uint32_t target_ = 0;
    RackOrder current_;                 // what process() runs, first to last
    RackOrder wanted_;                  // the newest table's order
    bool pending_ = false;              // wanted_ differs from current_
    bool leaving_[kRackEffects] = {};   // per position of current_: fading out for the change
    Presence presence_{48000.0, 1.0f};  // the rack's switch
    float reached_ = 1.0f;              // the highest presence_ since the rack last came on: EffectSlot::reached for the whole rack
    bool moving_ = false;
    bool present_ = false;              // some effect of current_ is in the sound or on its way in
    const automation::Span* span_ = nullptr;  // feature 015: the stretch process() is given, while it runs
    uint32_t spanOffset_ = 0;                 // the frames of it that are done
    uint32_t late_ = 0;                       // rule 13: taken from the feeds since takeLate()
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_EFFECT_RACK_H
