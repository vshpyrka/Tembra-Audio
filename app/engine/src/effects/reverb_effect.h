// The reverb (feature 013, T051; contracts/effect-dsp.md "Reverb"; research R11; FR-031 to FR-033): the two sides are
// summed to mono, held back by the pre-delay, smeared by four all-pass diffusers in series and fed to a feedback delay
// network of eight lines whose returns are mixed by a Householder matrix. Each line carries one absorption filter, a
// one-pole low-pass: its gain at 0 Hz makes a sound that has spent `decay` seconds in the network 60 dB quieter
// whatever the line's length, and its gain at 6 kHz does the same for the highs' decay, decay * (1 - 0.85 * damping)
// and never under 0.1 s. Left and right are taken from alternate lines, so a sound in the middle rings on both sides
// differently; the diffusers' own output is part of the wet sound, so the ring begins at the pre-delay and not one line
// length later.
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
// ticks, so nothing steps. At a Mix that rests on 0 the samples are left untouched: the dry signal bit for bit.
//
// Real-time code (Principle I): prepare() allocates and zero-fills on a host thread; everything else allocates
// nothing, takes no lock and is bounded. reset() clears fourteen lines by their watermarks and eight filter states.
#ifndef TEMBRA_EFFECTS_REVERB_EFFECT_H
#define TEMBRA_EFFECTS_REVERB_EFFECT_H

#include <array>
#include <cstdint>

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

private:
    /** What Decay and Damping make of the network: per line the absorption filter, and the diffusers' share. */
    struct Design {
        std::array<float, kLines> gain{};  // the filter's input coefficient: its gain at 0 Hz times (1 - pole)
        std::array<float, kLines> pole{};
        float direct = 0.0f;
    };

    Design designFor(double fall, double damping) const;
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
    /** The absorption filters' states (contract "Numbers": filter state in double). */
    std::array<double, kLines> low_{};
    /** The output gain of the left lines and of the right lines. */
    std::array<float, 2> outGain_{};
    /** 1 - cos of kHighsHz at the prepared rate. */
    double highsTerm_ = 0.0;

    // The ramps: `now` is this frame's value, `end` the value the current control period arrives at, `step` the move
    // per frame. A new period starts from the last one's end exactly.
    Design now_;
    Design end_;
    Design step_;
    double preNow_ = 0.0;  // the pre-delay in frames
    double preEnd_ = 0.0;
    double preStep_ = 0.0;
    float mixNow_ = 0.0f;
    float mixEnd_ = 0.0f;
    float mixStep_ = 0.0f;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_REVERB_EFFECT_H
