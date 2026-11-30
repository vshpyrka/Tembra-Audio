// The distortion (feature 013, T050; contracts/effect-dsp.md "Distortion"; research R10; FR-021 to FR-023, FR-052).
//
// The shaper is the contract's: with s = min(1, drive / 0.25) and g = 10^(30·drive / 20), a saturator S made per side
// of a line, a parabola across the knee and a flat ceiling (Tube rounded and lopsided, Tape rounded and even, Clip
// sharp), and the level factor k = 0.25·(1 − 0.05·s) / ((S(0.25·g) − S(−0.25·g)) / 2) that keeps a −12 dB tone's
// peak-to-peak. The shaped sample is k·S(g·x), made at four times the rate (oversampler.h).
//
// The path, per side, is the contract's:
//
//     in ──┬── up x4 ── k·S(g·u) ── down x4 ── DC blocker (Tube) ── Tone ── wet ──┐
//          │                                                                     (mix)── Output ── out
//          └── delay L ─────────────────────────────────────────────────── dry ──┘
//
// The DC blocker is a first-order one at 20 Hz, and it is given one thing to do: to take away the offset the
// lopsided curve ADDS. It follows the 20 Hz low-pass of the shaped sound less the delayed input and subtracts that,
// instead of high-passing the shaped sound whole. The two differ by the input's own content under 20 Hz, which the
// dry side carries anyway; what is gained is that the sound's low notes are not turned in phase against the dry side
// of Mix, and that a square-topped low tone does not sag between its edges. Modelled for a −12 dB tone over the whole
// Drive range: a high-pass over the shaped sound moves its peak-to-peak by up to +1.4 dB at 110 Hz and +2.6 dB at
// 55 Hz; this blocker by +0.05 dB and +0.45 dB, inside the 0.5 dB the contract's level formula promises.
//
// What moves and how:
//  - Drive, Tone, Mix and Output are smoothed (5 ms, one step per control period of 32 frames; Tone along its
//    logarithm); the curve's numbers, the mix and the output gain cross each period in a straight line, frame by
//    frame, and the Tone filter's coefficients walk to each new target (biquad.h).
//  - The character is a choice: the old and the new curve are both evaluated on the oversampled sound and cross-faded
//    over 10 ms, the blocker's share with them. A change during a cross-fade waits for its end.
//  - Where the contract says a stage is the identity it is not run: the shaper at Drive 0, Tone at 20 kHz, the whole
//    wet side at Mix 0. Each comes and goes with a 10 ms fade (or with Mix itself), so nothing steps, and once it is
//    out the output is the input delayed by exactly L frames, bit for bit when Output is 0 dB. A stage that comes in
//    while sound passes runs unheard for one control period first, until its filters hold the sound.
//
// readings() gives the louder side's peak of what ENTERED the effect in the frames processed since it was last asked,
// and no reduction: the card lights the part of its curve the wave reaches (FR-075; T175, 2026-11-24).
//
// latencyFrames() is L = 11 at any rate (0.23 ms at 48 kHz, 0.25 ms at 44.1 kHz). Real-time code but for prepare(), which allocates the two
// delay lines: no allocation, no lock, no I/O, no trace anywhere else.
#ifndef TEMBRA_EFFECTS_DISTORTION_EFFECT_H
#define TEMBRA_EFFECTS_DISTORTION_EFFECT_H

#include <cstdint>

#include "effects/biquad.h"
#include "effects/control_clock.h"
#include "effects/delay_line.h"
#include "effects/effect.h"
#include "effects/effect_kinds.h"
#include "effects/log_smoother.h"
#include "effects/oversampler.h"
#include "effects/setting_smoother.h"

namespace tembra::fx {

class DistortionEffect final : public Effect {
public:
    /** The time a change of character takes, and a stage's coming and going (contracts/effect-dsp.md "Settings"). */
    static constexpr double kChoiceFadeSeconds = 0.010;
    /** Tone at the top of its range removes nothing: the filter is out of the path. */
    static constexpr float kToneOpenHz = 20000.0f;
    /**
     * The corner of Tube's DC blocker. With d the shaped sound less the delayed input: dc += a·(d − dc), and dc is
     * taken from the shaped sound; a = 1 − e^(−2π·20/rate).
     */
    static constexpr double kDcBlockHz = 20.0;
    /** The contract's "−12 dB" sample, whose peak-to-peak the level factor keeps. */
    static constexpr double kFixedPoint = 0.25;

    /** A new distortion's settings, until settings arrive. */
    DistortionEffect();

    uint32_t kind() const override { return TEMBRA_EFFECT_DISTORTION; }
    void prepare(double rate) override;
    void reset() override;
    void apply(const float* values) override;
    void process(float* stereo, uint32_t frames) override;
    /** The delay and the oversampling filters' length, the Tone filter's settling, Tube's blocker: under 70 ms. */
    double ringSeconds() const override { return ring_; }
    uint32_t latencyFrames() const override { return Oversampler::kLatencyFrames; }
    /**
     * The input's peak (dB, -120 at silence) over the frames processed since the last call, at the frame it entered
     * and before any stage; the reduction is 0, a distortion has none. Always true.
     */
    bool readings(float& reductionDb, float& inputDb) override;

    /**
     * One character's curve at one Drive, as the numbers the inner loop needs: g, k, and per side where the knee
     * begins and where it ends (c·(1 − w) and c·(1 + w); the ceiling is half way between them).
     */
    struct Curve {
        double gain = 1.0;
        double level = 1.0;
        double upKnee = 1.0;
        double upTop = 1.0;
        double downKnee = 1.0;
        double downTop = 1.0;

        /** The contract's table and formulas for [character] (distortion::Character) at [drive] (0..1). */
        static Curve of(uint32_t character, double drive);
        /** S(v): the saturator alone. */
        double saturate(double v) const {
            if (v >= 0.0) return side(v, upKnee, upTop);
            return -side(-v, downKnee, downTop);
        }
        /** k·S(g·x): the shaped sample. */
        double shape(double x) const { return level * saturate(gain * x); }

    private:
        static double side(double v, double knee, double top) {
            if (v <= knee) return v;
            if (v >= top) return 0.5 * (knee + top);
            const double into = v - knee;
            return v - into * into / (2.0 * (top - knee));
        }
    };

private:
    /** A value inside one control period: a straight line from where it stood to where it is wanted. */
    struct Ramp {
        float value = 0.0f;
        float target = 0.0f;
        float step = 0.0f;
        void aim(float next) {
            value = target;
            target = next;
            step = (next - value) / static_cast<float>(ControlClock::kStride);
        }
        void snap(float to) {
            value = to;
            target = to;
            step = 0.0f;
        }
    };

    /** A curve inside one control period, each of its numbers on a straight line. */
    struct CurveRamp {
        Curve value;
        Curve target;
        Curve step;
        CurveRamp() { snap(Curve{}); }  // at rest: the steps are zeros, not a curve
        void aim(const Curve& next);
        void snap(const Curve& to);
        void advance();
    };

    /** A fade between 0 and 1 at a fixed slope: 10 ms the whole way. */
    struct Fade {
        float value = 0.0f;
        float target = 0.0f;
        void snap(float to) {
            value = to;
            target = to;
        }
        bool resting() const { return value == target; }
    };

    void snapControls();
    void stepControls();
    void startShaper();
    void startTone();
    BiquadCoefficients toneCoefficients() const;
    void findRing();
    void renderDry(float* stereo, uint32_t frames);
    void renderWet(float* stereo, uint32_t frames);

    // The settings.
    SettingSmoother drive_;
    LogSmoother toneHz_;  // along its logarithm: the corner moves by equal intervals in equal times
    SettingSmoother mix_;
    SettingSmoother outputDb_;
    uint32_t wantedCharacter_ = distortion::kTube;

    // The dry side and the output.
    DelayLine delay_[2];
    Ramp mixRamp_;
    Ramp gainRamp_;
    float gainDb_ = 0.0f;  // the level gainRamp_ aims at, to take its power only when it moved

    // The wet side: whether it runs this control period, and its stages.
    bool wet_ = false;
    bool shaperOn_ = false;
    bool toneOn_ = false;
    Fade shaper_;     // how much of the shaper's addition is in the wet sound
    Fade tone_;       // how much of the Tone filter
    Fade character_;  // how far the live character has come in; 1: it shapes alone
    uint32_t liveCharacter_ = distortion::kTube;
    uint32_t oldCharacter_ = distortion::kTube;
    CurveRamp liveCurve_;
    CurveRamp oldCurve_;
    Oversampler oversampler_[2];
    double dc_[2] = {0.0, 0.0};
    double dcCoefficient_ = 0.0;
    Biquad toneFilter_;

    float peak_ = 0.0f;  // the readings: the highest input sample since the last call

    ControlClock clock_;
    double rate_ = 48000.0;
    float fadeStep_ = 1.0f / 480.0f;
    double ring_ = 0.0;
    bool fresh_ = true;  // nothing has sounded since prepare() or reset(): settings are taken at once
    bool atOnce_ = true;  // the next control period is the first after them: a stage it starts is simply there
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_DISTORTION_EFFECT_H
