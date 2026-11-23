// The delay (feature 013, T052; contracts/effect-dsp.md "Delay"; research R12; FR-034 to FR-036): two lines of 6.2 s,
// one per side, read with linear interpolation one delay time behind the write. What is read is the echo; it returns
// to the line through a one-pole low-pass (Damping) and the feedback gain, so echo n stands at feedback^(n-1) of the
// first and each is duller than the one before. With Ping-pong the two sides' sum goes to the left line alone and
// each line's return feeds the other, so the echoes alternate sides, the first on the left.
//
// The time. Free, it is setting 1 in milliseconds; in time with the project it is setting 2, a note value in the
// project's beats, times the frames per beat the rack hands in before every block, so a change of tempo needs no
// call (Principle V). Either way the time in frames is held to what the lines hold and glides toward its target with a
// one-pole of 60 ms that moves on every frame: the read position slides, the echoes are heard a little faster or
// slower for a moment, and nothing steps (FR-036). A glide stepped at the control rate would move the read position
// by tens of frames at once, which is a click.
//
// Damping is the level each echo loses at kDampingHz, kDampingDb at 100 %: at 0 the filter is the identity and the
// echoes fall by the feedback alone. Feedback, Damping and Mix are smoothed (5 ms, stepped at the control rate) and
// move linearly between two control ticks; the Ping-pong chip cross-fades over 10 ms. At a Mix that rests on 0 the
// samples are left untouched: the dry signal bit for bit.
//
// Real-time code (Principle I): prepare() allocates and zero-fills both lines on a host thread; everything else
// allocates nothing, takes no lock and is bounded. reset() clears the lines by their watermarks, never by a fill.
#ifndef TEMBRA_EFFECTS_DELAY_EFFECT_H
#define TEMBRA_EFFECTS_DELAY_EFFECT_H

#include <cstdint>

#include "effects/control_clock.h"
#include "effects/delay_line.h"
#include "effects/effect.h"
#include "effects/effect_kinds.h"
#include "effects/presence.h"
#include "effects/setting_smoother.h"

namespace tembra::fx {

class DelayEffect final : public Effect {
public:
    /** The time constant of the time's glide. */
    static constexpr double kGlideSeconds = 0.060;
    /** Where Damping is measured, and what each echo loses there at 100 %, in dB. */
    static constexpr double kDampingHz = 6000.0;
    static constexpr double kDampingDb = 12.0;

    DelayEffect();

    uint32_t kind() const override { return TEMBRA_EFFECT_DELAY; }
    void prepare(double rate) override;
    void reset() override;
    void apply(const float* values) override;
    void setFramesPerBeat(double framesPerBeat) override;
    void process(float* stereo, uint32_t frames) override;
    /**
     * The time the echoes take to fall by 60 dB at the current time and feedback: one echo time for the first, and
     * 3 / -log10(feedback) more for the ones that follow. At most 136 times the 6.2 s the lines hold.
     */
    double ringSeconds() const override;
    /** The lines give back what they heard: a sound that began in the middle of a wave would come back as a click. */
    bool holdsSound() const override { return true; }

private:
    /** The time between echoes the settings and the tempo ask for, in frames, held to what the lines hold. */
    double wantedFrames() const;
    /** The pole of the feedback path's low-pass at [damping]. */
    float poleFor(float damping) const;
    /** Every smoother, ramp and the glide on its target. */
    void settle();
    /** One control period: the smoothers step and the ramps aim at what they give. */
    void stepControls();
    void renderChunk(float* stereo, uint32_t frames);

    double rate_ = 48000.0;
    /** As the rack last gave it; 120 BPM until it has. */
    double framesPerBeat_ = 24000.0;
    /** True from prepare() or reset() until sound has passed: settings and tempo that arrive are taken at once. */
    bool fresh_ = true;
    ControlClock clock_;

    bool sync_ = true;
    float timeMs_ = 350.0f;
    float timeBeats_ = 1.0f;
    SettingSmoother feedback_;
    SettingSmoother damping_;
    SettingSmoother mix_;
    /** How far the lines are crossed: 0 each side to itself, 1 Ping-pong. A 10 ms ramp. */
    Presence pingPong_;

    /** The delay time in frames: where the lines are read now, where it glides to, and the glide's share per frame. */
    double time_ = 16800.0;
    double timeTarget_ = 16800.0;
    double glide_ = 0.0;
    double longestFrames_ = 1.0;

    DelayLine left_;
    DelayLine right_;
    /** The feedback paths' low-pass states (contract "Numbers": filter state in double). */
    double lowLeft_ = 0.0;
    double lowRight_ = 0.0;
    /** 1 - cos of kDampingHz at the prepared rate. */
    double dampingTerm_ = 0.0;

    // The ramps: `now` is this frame's value, `end` the value the current control period arrives at, `step` the move
    // per frame. A new period starts from the last one's end exactly.
    float feedbackNow_ = 0.0f;
    float feedbackEnd_ = 0.0f;
    float feedbackStep_ = 0.0f;
    float poleNow_ = 0.0f;
    float poleEnd_ = 0.0f;
    float poleStep_ = 0.0f;
    float mixNow_ = 0.0f;
    float mixEnd_ = 0.0f;
    float mixStep_ = 0.0f;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_DELAY_EFFECT_H
