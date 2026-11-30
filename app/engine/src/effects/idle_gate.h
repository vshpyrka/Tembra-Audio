// The idle gate of one effect (feature 013; contracts/effect-dsp.md "Idle gate"; FR-055, SC-008; research R11): a
// recursive filter never reaches zero by itself, so the gate watches the effect's input, and once that has been silent
// for the effect's ring time plus half a second it fades the output over 20 ms to exact zeros; the rack then resets the
// effect and skips it until sound returns. That is both the "exact silence" the spec asks for and what lets a project
// of twenty-six effects cost nothing where nothing plays.
//
// Silence is exact zeros: what a track without a clip, an idle effect before this one and an empty bus give. The rack
// drives the gate around each effect's process():
//
//     if (gate.admit(stereo, frames, effect.ringSeconds())) {   // false: idle, and the input (silence) is the output
//         effect.process(stereo, frames);
//         if (gate.finish(stereo, frames)) effect.reset();      // the fade reached zero inside this block
//     }
//
// Sound that returns during the fade turns it around (no jump); sound that returns to an idle effect finds it reset
// and plays through it at once. Callback-only; no allocation.
#ifndef TEMBRA_EFFECTS_IDLE_GATE_H
#define TEMBRA_EFFECTS_IDLE_GATE_H

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>

namespace tembra::fx {

class IdleGate {
public:
    static constexpr double kHoldSeconds = 0.5;
    static constexpr double kFadeSeconds = 0.020;

    explicit IdleGate(double rate = 48000.0) { prepare(rate); }

    /** Host, before the callback uses the gate. */
    void prepare(double rate) {
        rate_ = rate;
        fadeStep_ = static_cast<float>(1.0 / std::max(1.0, std::round(kFadeSeconds * rate)));
    }

    /** Awake, with no silence counted (the effect was just reset, switched on or racked). */
    void reset() {
        silentFrames_ = 0;
        gain_ = 1.0f;
        closing_ = false;
        idle_ = false;
    }

    /**
     * Idle with nothing held (the effect was just made or reset and has not sounded since): it is skipped until sound
     * arrives, which then plays through it at once. A rack that has only such effects is idle from the start.
     */
    void rest() {
        silentFrames_ = 0;
        gain_ = 1.0f;
        closing_ = false;
        idle_ = true;
    }

    /**
     * Looks at the [frames] the effect is about to process. True when the effect is to process them; false when it is
     * idle and the input is silent, in which case the caller leaves the block as it is (zeros).
     */
    bool admit(const float* stereo, uint32_t frames, double ringSeconds) {
        bool silent = true;
        const size_t samples = static_cast<size_t>(frames) * 2;
        for (size_t i = 0; i < samples; ++i) {
            if (stereo[i] != 0.0f) {
                silent = false;
                break;
            }
        }
        if (!silent) {
            silentFrames_ = 0;
            closing_ = false;
            if (idle_) {
                idle_ = false;
                gain_ = 1.0f;  // the effect was reset when it went idle: nothing of before can jump in
            }
            return true;
        }
        if (idle_) return false;
        silentFrames_ += frames;
        const double hold = (ringSeconds + kHoldSeconds) * rate_;
        if (static_cast<double>(silentFrames_) >= hold) closing_ = true;
        return true;
    }

    /**
     * Applies the fade to the block the effect just wrote. True when the fade reached zero in it: the rest of the block
     * is zeros, the gate is idle, and the caller resets the effect.
     */
    bool finish(float* stereo, uint32_t frames) {
        if (!closing_ && gain_ == 1.0f) return false;
        for (uint32_t i = 0; i < frames; ++i) {
            if (closing_) {
                gain_ = std::max(0.0f, gain_ - fadeStep_);
            } else {
                gain_ = std::min(1.0f, gain_ + fadeStep_);
            }
            stereo[2 * i] *= gain_;
            stereo[2 * i + 1] *= gain_;
            if (closing_ && gain_ == 0.0f) {
                for (uint32_t rest = i; rest < frames; ++rest) {
                    stereo[2 * rest] = 0.0f;
                    stereo[2 * rest + 1] = 0.0f;
                }
                idle_ = true;
                closing_ = false;
                silentFrames_ = 0;
                return true;
            }
        }
        return false;
    }

    /** True while the effect is skipped: its output is exact zeros and it holds nothing. */
    bool idle() const { return idle_; }
    /** True while the 20 ms fade toward silence runs. */
    bool closing() const { return closing_; }

private:
    double rate_ = 48000.0;
    float fadeStep_ = 1.0f / 960.0f;
    uint64_t silentFrames_ = 0;
    float gain_ = 1.0f;
    bool closing_ = false;
    bool idle_ = false;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_IDLE_GATE_H
