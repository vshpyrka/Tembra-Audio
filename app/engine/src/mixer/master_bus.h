// The master bus (feature 009, research R6): sums the track strips in float, applies the smoothed master gain and
// clamps to ±1.0 before the device. The accumulator is allocated once for the largest block the engine renders.
// Since feature 012 the bus reports whether the clamp engaged in the block it finished, so the renderer counts clamped
// blocks (master_clips) and the meter lights the master's latch; peak metering itself is the meter's (mix_meter.h).
// Since feature 015 the master's gain can follow a curve: the master is a strip with one side (renderer rule 7).
#ifndef TEMBRA_MIXER_MASTER_BUS_H
#define TEMBRA_MIXER_MASTER_BUS_H

#include <cstddef>
#include <cstdint>
#include <vector>

#include "automation/strip_automation.h"
#include "mixer/gain_ramp.h"

namespace tembra {

class MasterBus {
public:
    static constexpr size_t kMaxFrames = 4096;

    explicit MasterBus(uint32_t rate = 48000) : master_(rate, 1.0f), accumulator_(kMaxFrames * 2, 0.0f) {}

    void setRate(uint32_t rate) { master_.setRate(rate); }

    /** The master target (0..1), reached over 10 ms. */
    void setMaster(float gain) { master_.setTarget(gain); }

    /** Clears the accumulator for a block of [frames] (≤ kMaxFrames) and forgets the last block's clamp. */
    void begin(uint32_t frames);

    /** Adds [frames] stereo frames of one strip. */
    void add(const float* stereo, uint32_t frames);

    /**
     * The summed block of the frames given to begin(), interleaved stereo, before the master gain and the clamp
     * (feature 013; contracts/engine-c-abi-v9.md, renderer rule 4): the master's rack processes it in place between
     * the last add() and finish(), so its effects sit before the master volume.
     */
    float* mix() { return accumulator_.data(); }

    /** Writes the summed block times the master gain, clamped to ±1.0, into [outStereo]; notes whether the clamp engaged. */
    void finish(float* outStereo, uint32_t frames);

    /**
     * finish() for a master whose gain follows automation (feature 015; contracts/engine-c-abi-v13.md, renderer rules
     * 6 and 7): [span] is the stretch these frames are. At rest [follower] gives the gain as setMaster would; moving,
     * it aims the ramp from step to step. The clamp and its note are finish()'s.
     */
    void finish(float* outStereo, uint32_t frames, automation::StripAutomation& follower, const automation::Span& span);

    /** True when the last finish() clamped at least one sample (a value beyond ±1.0); cleared by begin(). */
    bool clampEngaged() const { return clampEngaged_; }

    float currentMaster() const { return master_.current(); }

private:
    bool apply(float* outStereo, size_t from, size_t count);

    GainRamp master_;
    std::vector<float> accumulator_;
    bool clampEngaged_ = false;
};

}  // namespace tembra

#endif  // TEMBRA_MIXER_MASTER_BUS_H
