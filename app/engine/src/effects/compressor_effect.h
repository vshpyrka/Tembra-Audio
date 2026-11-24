// The compressor (feature 013, T049 and T173; contracts/effect-dsp.md "Compressor"; research R9): feed-forward in the
// log domain, no look-ahead, no latency.
//
//  - Detector, per frame: x = 20·log10(max(|L|, |R|, 1e-6)), the louder side's level.
//  - Gain computer (T threshold, R ratio, W knee, all in dB): the reduction out(x) − x is 0 up to T − W/2,
//    (1/R − 1)·(x − T + W/2)² / (2W) across the knee and (1/R − 1)·(x − T) above it.
//  - Ballistics, in two steps (the decoupled smooth peak detector of Giannoulis, Massberg and Reiss, "Digital Dynamic
//    Range Compressor Design", JAES 2012; T173, 2026-11-24). First the PEAKS of that reduction are followed: a frame
//    that asks for more is taken at once, and what is held is let go toward a frame that asks for less with the
//    follower's coefficient. Then what is held is smoothed with the attack coefficient. α = exp(−1 / (τ·rate)), both
//    states in double precision. A tone's peaks come round before the follower has let go of the last one, so a
//    steady tone rests on the curve at its peak level whatever its waveform (SC-003). The arrangement before it
//    smoothed the reduction of every frame, attack down and release up, and a sine rested 0.1 to 2.7 dB shallower
//    than the curve.
//  - What Release is. The gain's way back after a sound is the follower's letting go seen through the attack's
//    smoothing, two one-poles in series, about the sum of their time constants to its 63 % point. Release is that
//    whole way, so the follower's own time constant is Release less the Attack and never under half of Release:
//    max(Release / 2, Release − Attack). Where the attack is no longer than half the release the gain is back by
//    63 % within 7.3 % of the Release time (the most at exactly half; under 1 % where it is under a tenth). A
//    follower shorter than half the release would let go of a tone's peaks between them, so where the attack is
//    longer than that the follower stays at Release / 2 and the way back is the two one-poles' time of Release / 2
//    and Attack: 1.07 times Release at half, 1.59 times where they are equal, and where the attack is several times
//    the release the Attack time itself, which no follower could shorten: the smoothing moves the gain no faster
//    either way. The attack is the Attack time, as before.
//  - The primed start (FR-051). For kPrimeSeconds after reset() the reduction is what the peak follower holds,
//    unsmoothed: a compressor that starts in the middle of a sound (switched on, added, moved, the transport started
//    inside a clip) is at the reduction that sound asks for by its first peak, and its make-up gain is never heard
//    alone for the length of its attack. 10 ms: the time the rack takes to fade a starting effect in, and long
//    enough to hold the peak of every pitch above 50 Hz (and all but 0.4 dB of a bass's low E at 41 Hz). The price:
//    reset() cannot tell the middle of a sound from its beginning, so a note that begins inside those 10 ms (the
//    one that wakes a compressor the rack's idle gate had reset, or the first of a clip the transport starts on) is
//    met by its reduction at once as well and does not get the attack's overshoot on its first 10 ms.
//  - Both sides are multiplied by the same gain, 10^((reduction + make-up) / 20), so the image does not move (FR-028).
//
// Threshold, knee and make-up, and the ratio as the slope 1/R − 1 the reduction is linear in, are smoothed
// (SettingSmoother, 5 ms, one step per control period of 32 frames) and cross each period in a straight line, frame
// by frame. Attack and release are time constants: a new one is used from the next frame, which moves no sample by
// itself. At ratio 1 and make-up 0 no sample is touched.
//
// readings() gives the deepest reduction and the louder side's peak of the frames processed since it was last asked:
// what the card's meter and the marker on its curve draw (FR-030).
//
// Real-time code but for prepare(): no allocation (the effect holds no buffer), no lock, no I/O, no trace.
#ifndef TEMBRA_EFFECTS_COMPRESSOR_EFFECT_H
#define TEMBRA_EFFECTS_COMPRESSOR_EFFECT_H

#include <cstdint>

#include "effects/control_clock.h"
#include "effects/effect.h"
#include "effects/effect_kinds.h"
#include "effects/setting_smoother.h"

namespace tembra::fx {

class CompressorEffect final : public Effect {
public:
    /** The detector's floor: a frame quieter than this reads as -120 dB. */
    static constexpr float kFloor = 1e-6f;
    /**
     * The ring in times of the follower's and the attack's time constants together: the reduction left by a sound
     * that stopped comes back through both (two one-poles in series), and after four times their sum under 2 % of it
     * is left whatever their ratio. Four Release times where the attack is no longer than half the release.
     */
    static constexpr double kRingReleases = 4.0;
    /** The peak follower's time constant is never under this part of Release (the file comment, "What Release is"). */
    static constexpr float kLeastFollower = 0.5f;
    /** The primed start: for this long after reset() the reduction is what the peak follower holds, unsmoothed. */
    static constexpr double kPrimeSeconds = 0.010;

    /** A new compressor's settings, until settings arrive. */
    CompressorEffect();

    uint32_t kind() const override { return TEMBRA_EFFECT_COMPRESSOR; }
    void prepare(double rate) override;
    void reset() override;
    void apply(const float* values) override;
    void process(float* stereo, uint32_t frames) override;
    /**
     * Silence in is silence out at once; what takes time is the reduction's way back, and a sound that returns before
     * it has gone must meet what is left of it. Four times the follower's and the attack's time constants together:
     * under 2 % is left.
     */
    double ringSeconds() const override { return kRingReleases * (followerSeconds_ + attackSeconds_); }
    bool readings(float& reductionDb, float& inputDb) override;

private:
    /** A smoothed setting inside one control period: a straight line from where it stood to where the smoother stands. */
    struct Ramp {
        float value = 0.0f;
        float target = 0.0f;
        float step = 0.0f;
        /** A new period: lands on the last target exactly, then sets off for [next]. */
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
        bool moving() const { return step != 0.0f; }
    };

    void stepControls();
    void snapControls();
    /** The level under which no frame of this control period is reduced, as a sample value. */
    void findQuietBelow();
    /** The two coefficients and the ring from Attack and Release: the follower's time constant is found here. */
    void findBallistics();
    void renderChunk(float* stereo, uint32_t frames);

    SettingSmoother threshold_;  // dB
    SettingSmoother slope_;      // 1/R − 1: 0 at ratio 1, −0.95 at 20
    SettingSmoother knee_;       // dB
    SettingSmoother makeup_;     // dB
    Ramp thresholdRamp_;
    Ramp slopeRamp_;
    Ramp kneeRamp_;
    Ramp makeupRamp_;
    float quietBelow_ = 0.0f;
    float quietBelowDb_ = 1.0f;  // the level quietBelow_ was computed for; 1: never

    double attack_ = 1.0;    // 1 − α of the attack's smoothing
    double follower_ = 1.0;  // 1 − α of the peak follower's letting go
    double followerSeconds_ = 0.14;  // max(Release / 2, Release − Attack)
    double attackSeconds_ = 0.01;
    float attackMs_ = 10.0f;
    float releaseMs_ = 150.0f;

    double held_ = 0.0;       // dB, <= 0: the peak follower's state, the deepest reduction asked for and not yet let go
    double reduction_ = 0.0;  // dB, <= 0: that, smoothed by the attack; the gain's
    uint32_t primeFrames_ = 480;  // kPrimeSeconds at the prepared rate
    uint32_t priming_ = 0;        // frames of the primed start still to come
    double deepest_ = 0.0;    // the readings: the lowest reduction and
    float peak_ = 0.0f;       // the highest input sample since the last call

    ControlClock clock_;
    double rate_ = 48000.0;
    bool fresh_ = true;  // nothing has sounded since prepare() or reset(): settings are taken at once
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_COMPRESSOR_EFFECT_H
