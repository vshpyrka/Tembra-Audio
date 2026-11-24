// The reverb (feature 013, T051; contracts/effect-dsp.md "Reverb"; research R11; FR-031 to FR-033): the two sides are
// summed to mono, held back by the pre-delay, smeared by four all-pass diffusers in series and fed to a feedback delay
// network of eight lines whose returns are mixed by a Householder matrix. Left and right are taken from alternate
// lines, so a sound in the middle rings on both sides differently; the diffusers' own output is part of the wet
// sound, so the ring begins at the pre-delay and not one line length later.
//
// Absorption (T174, 2026-11-24). Each line carries one absorption filter, a gain and a second-order high shelf, with
// its state in double. One pass of a line of d frames costs
//     low  = -60 * d / (rate * decay)      dB at low and middle pitches, and
//     high = -60 * d / (rate * decayHigh)  dB at 6 kHz, decayHigh = decay * (1 - 0.85 * damping), never under 0.1 s,
// so that a sound which has spent `decay` seconds in the network is 60 dB quieter whatever the lines' lengths, and its
// highs after decayHigh. The filter is the gain 10^(low / 20) times the cookbook's high shelf (biquad.h) with its
// midpoint at 3 kHz, an octave under the highs' pitch. With A = 10^(gain / 40) and w a pitch over the midpoint as the
// cookbook's prototype sees it (w = tan(pi * f / rate) / tan(pi * 3 kHz / rate)), a shelf of slope S has the power
//     (1 + A*b*w^2 + A^2*w^4) / (1 + (b/A)*w^2 + w^4/A^2),  b = (A + 1/A) * (1/S - 1).
// Two things are asked of it, and each fixes one of its two numbers:
//  - 1 kHz at the low pitches' level, for EVERY gain. The two sides of the fraction are equal where
//    w^2 = -b / (A + 1/A) = 1 - 1/S, so with m = w^2 at 1 kHz the slope is S = 1 / (1 - m): 1.122 at 48 kHz.
//  - 6 kHz at high - low. With that slope, v = w^2 at 6 kHz and P = 10^((high - low) / 10), the shelf's energy
//    gain x = A^2 is the positive root of  v (v - m) x^2 + (1 - m v) (1 - P) x - P v (v - m) = 0.
// So a pass costs exactly `low` at 0 Hz and at 1 kHz and exactly `high` at 6 kHz, at every Decay, every Damping and
// every rate: Damping shortens the high pitches only (SC-003). Why the midpoint is at 3 kHz and not at 6: there the
// shelf is all but through by 6 kHz, so the pitches around and above 6 kHz share the highs' decay (a sixth of an
// octave under it a pass costs at most 5.4 % less, anywhere above it at most 13 % more), where a midpoint at 6 kHz
// would need a shelf twice as deep as the cut and leave 6 kHz on its steepest part (up to 21 % less a sixth of an
// octave under, 81 % more at 12 kHz).
//
// What a slope above 1 costs is a shoulder: somewhere under 1 kHz (about 700 Hz) a pass costs a little LESS than
// `low`. Over Decay 0.2 to 10 s, Damping 0 to 1 and the eight lines that is at most 9.7 % of `low` at 48 kHz (0.5 dB of
// 5.15, the longest line at Decay 0.65 s and Damping 1, where the cut at 6 kHz is its deepest, 28.1 dB a pass, and
// the shelf 31.3 dB) and 10.7 % at 96 kHz. The filter stays under unity at every pitch (by 0.17 dB at the least), so
// with a mixing matrix that keeps the energy the ring falls at every pitch; reverb_effect_test checks all of this on
// that grid at three rates. The one-pole low-pass each line carried before held the same two levels at 0 Hz and
// 6 kHz and took 1 kHz with it: the 1 kHz octave band fell 28 % sooner than Decay at Damping 1 and 6.8 % sooner
// for "Small Room".
//
// The fourth diffuser exists once per side, with the same length and a mirrored coefficient: both sides keep the level
// of every pitch and differ in phase. A short ring is little more than the diffusers' output, and with one fourth
// diffuser for both sides it would sit in the middle (FR-031 asks for the spread at every setting).
//
// Levels. The ring starts at one height whatever Decay is (the plot draws it so), which makes a longer ring a louder
// one: the lines' output gain is set so that steady noise through a reverb of kUnitySeconds leaves at the level it
// came in. The diffusers' share is the energy the network has not delivered yet during each line's first pass, so the
// ring's energy falls along one line from the pre-delay on.
//
// Changes. Damping and Mix are smoothed as every setting (5 ms, stepped at the control rate); Decay glides as its
// reciprocal and Pre-delay with the delay's 60 ms (see fall_ and kPreDelayGlideSeconds). What they give - the lines'
// absorption, the read position of the pre-delay, the blend - moves linearly from sample to sample between two control
// ticks, so nothing steps: the absorption's five numbers are recomputed once per control period while Decay or Damping
// moves and walked there in a straight line (stable all the way, biquad.h; the section is in transposed direct form
// II, which keeps its output continuous while they move). At a Mix that rests on 0 the samples are left untouched: the
// dry signal bit for bit.
//
// Real-time code (Principle I): prepare() allocates and zero-fills on a host thread; everything else allocates
// nothing, takes no lock and is bounded. reset() clears fourteen lines by their watermarks and sixteen filter states.
#ifndef TEMBRA_EFFECTS_REVERB_EFFECT_H
#define TEMBRA_EFFECTS_REVERB_EFFECT_H

#include <array>
#include <cstdint>

#include "effects/biquad.h"
#include "effects/control_clock.h"
#include "effects/delay_line.h"
#include "effects/effect.h"
#include "effects/effect_kinds.h"
#include "effects/setting_smoother.h"

namespace tembra::fx {

class ReverbEffect final : public Effect {
public:
    /** The lines of the feedback delay network. */
    static constexpr uint32_t kLines = 8;
    /** The all-pass diffusers in series in front of it (the last of them once per side). */
    static constexpr uint32_t kDiffusers = 4;
    /** The lines' lengths lie between these, in seconds, and share no factor. */
    static constexpr double kShortestLineSeconds = 0.029;
    static constexpr double kLongestLineSeconds = 0.056;
    /** Where the absorption filters hold the highs' decay. */
    static constexpr double kHighsHz = 6000.0;
    /** kHighsHz over this is where they hold Decay's own rate: 1 kHz, the band SC-003 measures. */
    static constexpr double kMidsBelowHighs = 6.0;
    /** kHighsHz over this is the midpoint of their shelf: 3 kHz. */
    static constexpr double kShelfBelowHighs = 2.0;
    /**
     * The deepest shelf an absorption filter is given, in dB. The settings' ranges ask for 31.8 dB at the most (the
     * longest line at Decay 0.65 s and Damping 1, at 96 kHz); the shelf slope in use is defined down to 50 dB at any
     * rate, and this keeps it well inside whatever the ranges become.
     */
    static constexpr double kDeepestShelfDb = 40.0;
    /**
     * The time constant of the pre-delay's glide, the delay's (contract "Delay"): a read position that covered 180 ms in
     * the 5 ms of the other settings would play the line thirty times too fast, a chirp instead of a slide.
     */
    static constexpr double kPreDelayGlideSeconds = 0.060;
    /** Steady noise through a reverb of this Decay leaves at the level it came in (the file comment). */
    static constexpr double kUnitySeconds = 3.0;

    ReverbEffect();

    uint32_t kind() const override { return TEMBRA_EFFECT_REVERB; }
    void prepare(double rate) override;
    void reset() override;
    void apply(const float* values) override;
    void process(float* stereo, uint32_t frames) override;
    /** The pre-delay plus Decay: where the plot's ring ends. */
    double ringSeconds() const override;
    /** The pre-delay and the network give back what they heard, from the pre-delay on. */
    bool holdsSound() const override { return true; }

    /** The length of line [line] (0..kLines-1) in frames at the prepared rate; even lines sound left, odd lines right. */
    uint32_t lineFrames(uint32_t line) const { return lineFrames_[line]; }

    /**
     * The absorption filter line [line] carries at [decaySeconds] and [damping], at the prepared rate: what one pass
     * of the line costs at every pitch. For the tests, which hold it to the contract over the whole of both ranges.
     */
    BiquadCoefficients absorption(uint32_t line, double decaySeconds, double damping) const;

private:
    /** What Decay and Damping make of the network: per line the absorption filter, and the diffusers' share. */
    struct Design {
        std::array<BiquadCoefficients, kLines> absorption{};
        float direct = 0.0f;
    };

    Design designFor(double fall, double damping) const;
    /** The absorption of a line of [seconds]: the file comment's gain and shelf, [fall] being 1 / Decay. */
    BiquadCoefficients absorptionFor(double seconds, double fall, double highsSeconds) const;
    /** Every smoother on its target and every ramp at rest there. */
    void settle();
    /** One control period: the smoothers step and the ramps aim at what they give. */
    void stepControls();
    void renderChunk(float* stereo, uint32_t frames);

    double rate_ = 48000.0;
    /** True from prepare() or reset() until sound has passed: settings that arrive are taken at once. */
    bool fresh_ = true;
    ControlClock clock_;

    /** Decay as it was set, in seconds. */
    float decaySeconds_ = 1.8f;
    /**
     * 1 / Decay, which is what glides: the lines' gains in dB are proportional to it, so the ring's fall moves steadily
     * where a glide of the seconds themselves would pass most of the way from a short ring to a long one in one step.
     */
    SettingSmoother fall_;
    /** Glides with kPreDelayGlideSeconds: it moves a read position, as the delay's time does. */
    SettingSmoother preDelayMs_;
    SettingSmoother damping_;
    SettingSmoother mix_;

    DelayLine preDelay_;
    std::array<DelayLine, kDiffusers> diffuser_;
    /** The right side's fourth diffuser; diffuser_[3] is the left side's. */
    DelayLine lastRight_;
    std::array<DelayLine, kLines> line_;
    std::array<uint32_t, kDiffusers> diffuserFrames_{};
    std::array<uint32_t, kLines> lineFrames_{};
    /** The absorption filters' two states each (contract "Numbers": filter state in double). */
    std::array<double, kLines> state1_{};
    std::array<double, kLines> state2_{};
    /** The output gain of the left lines and of the right lines. */
    std::array<float, 2> outGain_{};
    /**
     * The absorption's shelf at the prepared rate (the file comment): the highs' pitch (kHighsHz, lower where the rate
     * cannot carry it), the shelf's midpoint and slope, and the two numbers of the equation for its gain, v (v - m)
     * and 1 - m v.
     */
    double highsHz_ = kHighsHz;
    double shelfHz_ = kHighsHz / kShelfBelowHighs;
    double shelfSlope_ = 1.0;
    double shelfSquare_ = 1.0;
    double shelfLinear_ = 1.0;

    // The ramps: `now` is this frame's value, `end` the value the current control period arrives at, `step` the move
    // per frame. A new period starts from the last one's end exactly. The absorption's numbers move only while
    // gliding_ (Decay or Damping moved at the last control tick); at rest they are not touched.
    Design now_;
    Design end_;
    std::array<BiquadCoefficients, kLines> absorptionStep_{};
    float directStep_ = 0.0f;
    bool gliding_ = false;
    double preNow_ = 0.0;  // the pre-delay in frames
    double preEnd_ = 0.0;
    double preStep_ = 0.0;
    float mixNow_ = 0.0f;
    float mixEnd_ = 0.0f;
    float mixStep_ = 0.0f;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_REVERB_EFFECT_H
