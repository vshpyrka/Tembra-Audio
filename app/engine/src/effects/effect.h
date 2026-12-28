// One effect of a rack (feature 013; contracts/engine-c-abi-v9.md "Engine structures", contracts/effect-dsp.md "Rules
// common to every effect"). The five kinds subclass it. An effect is made and prepared on a host thread (EffectPool)
// and from then on belongs to the audio callback, which calls everything below except prepare(): no allocation, no
// lock, no I/O and no trace in any of them (every file of this directory but effects_abi.cpp and effect_pool.cpp is in
// TEMBRA_RT_SOURCES and runs under the allocation hook of the tests).
//
// The contract a subclass keeps:
//  - Format: interleaved stereo float, in place, any frame count from 1 to kMaxBlockFrames. Work done at control rate
//    counts frames across calls (ControlClock), so cutting a block at any frame changes no sample.
//  - process() writes the effect's whole output, its own Mix included. The rack around it blends that with the
//    untouched input by the effect's presence (out = in + p * (fx(in) - in)), which is how the switch, a move and a
//    removal fade; an effect therefore never sees its own switch.
//  - apply() gives the 24 values of the kind's settings block in the DSP contract's parameter order, already clamped
//    to their ranges and free of values that are not numbers. Continuous settings are targets to be smoothed toward
//    (SettingSmoother, 5 ms); choices cross-fade over 10 ms inside the effect. The first apply() after prepare() or
//    reset() is taken at once: nothing has sounded yet.
//  - reset() forgets the sound (lines, filter states, detectors, fades in progress) in bounded time and keeps the
//    settings; the smoothers land on their targets. The delay's lines are cleared by a watermark, not a fill.
//  - With silence coming in, the output falls to nothing within ringSeconds(); the rack's IdleGate then fades to exact
//    zeros, calls reset() and skips the effect until sound returns.
//  - Since feature 015 (contracts/engine-c-abi-v13.md, renderer rule 10) a setting can follow an automation curve. The
//    rack gives the effect a feed (feedFrom) while one of its settings has an entry. At each control tick a setting the
//    feed moves is given the curve's value for the period's end in place of a step toward its target (stepSetting):
//    its smoother is there at once where the value continues the last one, and goes to it as it goes to a hand's
//    value where it does not (SettingSmoother::follow). A setting with a way of its own to a new value takes the
//    answer as that way's target (fedTarget). What the effect does inside a control period does not change, and
//    without a feed nothing here does: the helpers then are the smoother's own step. process() tells the feed how far
//    it has come (rendered()).
#ifndef TEMBRA_EFFECTS_EFFECT_H
#define TEMBRA_EFFECTS_EFFECT_H

#include <cstddef>
#include <cstdint>

#include "automation/effect_feed.h"

namespace tembra::fx {

/** The largest block process() is given (TransportRenderer::kMaxBlockFrames). */
constexpr uint32_t kMaxBlockFrames = 4096;

class Effect {
public:
    virtual ~Effect() = default;

    Effect() = default;
    Effect(const Effect&) = delete;
    Effect& operator=(const Effect&) = delete;

    /** The ABI's kind (TEMBRA_EFFECT_DISTORTION .. TEMBRA_EFFECT_DELAY). */
    virtual uint32_t kind() const = 0;

    /**
     * Host thread, once, before the callback can see the effect: allocates every buffer for [rate] (the transport's;
     * every time of the DSP contract is converted with it here), fills them with zeros so that each page is touched,
     * and leaves the effect as reset() does.
     */
    virtual void prepare(double rate) = 0;

    /** Callback. See the file comment. */
    virtual void reset() = 0;

    /** Callback, once per render block and only when the settings block changed: [values] holds kMaxParams floats. */
    virtual void apply(const float* values) = 0;

    /**
     * Callback, once per render block before process(): the tempo as frames per beat (the project's beat, the unit the
     * delay's setting 2 is sent in). Only an effect in time with the project reads it.
     */
    virtual void setFramesPerBeat(double framesPerBeat) { (void)framesPerBeat; }

    /** Callback. [stereo] holds [frames] interleaved frames (1..kMaxBlockFrames), processed in place. */
    virtual void process(float* stereo, uint32_t frames) = 0;

    /**
     * The time, at the current settings, after which the output has died away once the input is silent (the reverb's
     * decay, the delay's echoes down to -60 dB, a filter's or a detector's settling). The rack's idle gate adds 0.5 s.
     */
    virtual double ringSeconds() const = 0;

    /**
     * The frames by which the effect's output is late (the distortion's oversampling filters, at most 12 at 48 kHz);
     * every other kind adds none (FR-052).
     */
    virtual uint32_t latencyFrames() const { return 0; }

    /**
     * True for an effect whose lines keep the sound it hears and give it back later (a delay's echoes, a reverb's
     * ring). While such an effect, or its rack, comes into a passing sound from reset(), the rack fades what it hears
     * in with its presence and divides its output by the same (EffectRack, "Coming in"; FR-051), so that its lines
     * never hold a sound that begins in the middle of a wave. Its output must therefore follow its input's level:
     * twice the input, twice the output.
     */
    virtual bool holdsSound() const { return false; }

    /**
     * Callback, once per render block for a watched effect: the deepest gain reduction (<= 0 dB) and the input peak
     * (dB, -120 at silence) over the frames processed since the last call, which starts a new measurement. A
     * compressor gives both; a distortion gives its input peak and a reduction of 0 (T175, 2026-11-24); the default,
     * for the kinds without readings, answers false and leaves 0 and -120.
     */
    virtual bool readings(float& reductionDb, float& inputDb) {
        reductionDb = 0.0f;
        inputDb = -120.0f;
        return false;
    }

    /**
     * Callback, before apply() and process(): the feed of the curves that move this effect's settings, or null for
     * none (feature 015, rule 10). The rack that runs the effect sets it and takes it away.
     */
    void feedFrom(automation::EffectFeed* feed) { feed_ = feed; }

protected:
    /** True while a curve moves setting [index] in the stretch being processed. */
    bool feedMoves(uint32_t index) const { return feed_ != nullptr && feed_->moves(index); }
    /** True while a curve moves any setting. */
    bool feedMoving() const { return feed_ != nullptr && feed_->moving(); }

    /**
     * A control tick of a setting a curve moves: true and what the feed gives it, the curve's value at the end of the
     * tick's period and whether it continues the last one (rules 9 and 10); false when the setting steps as before.
     * A smoother that runs along another quantity than the setting's own (the compressor's ratio, the reverb's decay)
     * turns the values into it, follows, and tells the feed with fedTook().
     */
    bool fedTick(uint32_t index, automation::FedTick& tick) {
        if (feed_ == nullptr || !feed_->moves(index)) return false;
        tick = feed_->tickOf(index);
        return true;
    }

    /** The smoother of setting [index] took its tick; [onItsWay] while a way is left to the curve. */
    void fedTook(uint32_t index, bool onItsWay) { feed_->took(index, onItsWay); }

    /** [value], in the setting's own unit, kept within the setting's range (called for a fed setting only). */
    float fedWithin(uint32_t index, float value) const { return feed_->within(index, value); }

    /** The same for a setting that glides to a target or is taken as it comes: the exact value, with no way to it. */
    bool fedTarget(uint32_t index, float& value) {
        if (feed_ == nullptr || !feed_->moves(index)) return false;
        value = feed_->targetAt(index);
        return true;
    }

    /**
     * One control period of setting [index]: the curve's value followed when a curve moves the setting (rule 10), a
     * step toward the target otherwise. True when the value moved.
     */
    template <typename Smoother>
    bool stepSetting(uint32_t index, Smoother& smoother) {
        automation::FedTick tick;
        if (!fedTick(index, tick)) return smoother.step();
        const float before = smoother.value();
        const bool onItsWay = tick.anew ? smoother.follow(tick.exact, tick.against) : smoother.follow(tick.exact);
        if (onItsWay) {
            // The curve goes on under a way that is still left, and may take the value past the end of the range.
            const float value = smoother.value();
            const float within = fedWithin(index, value);
            if (within != value) smoother.pin(within);
        }
        fedTook(index, onItsWay);
        return smoother.value() != before;
    }

    /**
     * The same where the setting is not in the sound and its smoother would land on its target at once: the curve's
     * value when a curve moves it, with no way to it, so that the setting is where the curve is when it comes into
     * the sound.
     */
    template <typename Smoother>
    void landSetting(uint32_t index, Smoother& smoother) {
        automation::FedTick tick;
        if (fedTick(index, tick)) {
            smoother.snap(tick.exact);
            fedTook(index, false);
        } else {
            smoother.finish();
        }
    }

    /** process() rendered [frames] since it began or since the last call: the feed's next tick is that much later. */
    void rendered(uint32_t frames) {
        if (feed_ != nullptr) feed_->advance(frames);
    }

private:
    automation::EffectFeed* feed_ = nullptr;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_EFFECT_H
