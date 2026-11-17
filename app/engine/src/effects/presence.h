// How much of an effect, or of a whole rack, is in the sound (feature 013; contracts/effect-dsp.md "Presence", "Rack
// switch"): a linear ramp between 0 and 1 that crosses the whole way in 10 ms. The rack blends with it,
// out = in + p * (fx(in) - in), so a switch, an added, a removed and a moved effect all fade instead of clicking. At
// zero the effect is skipped; when it next turns on it starts from reset(). Unlike GainRamp the slope is fixed, so a
// ramp turned around half way comes back in half the time and never jumps. Callback-only; no allocation.
#ifndef TEMBRA_EFFECTS_PRESENCE_H
#define TEMBRA_EFFECTS_PRESENCE_H

#include <algorithm>
#include <cmath>
#include <cstdint>

namespace tembra::fx {

class Presence {
public:
    static constexpr double kRampSeconds = 0.010;

    explicit Presence(double rate = 48000.0, float initial = 0.0f) : value_(initial), target_(initial) { prepare(rate); }

    /** Host, before the callback uses the ramp. */
    void prepare(double rate) {
        const double frames = std::max(1.0, std::round(kRampSeconds * rate));
        step_ = static_cast<float>(1.0 / frames);
    }

    /** Where the next frames ramp to: 0 (out of the sound) or 1 (in it). */
    void setTarget(float target) { target_ = target; }

    /** Takes [value] at once (an effect that has not sounded yet, a reset). */
    void snap(float value) {
        value_ = value;
        target_ = value;
    }

    /** The presence of the next frame. */
    float next() {
        if (value_ < target_) {
            value_ = std::min(target_, value_ + step_);
        } else if (value_ > target_) {
            value_ = std::max(target_, value_ - step_);
        }
        return value_;
    }

    /** Moves the ramp by [frames] without producing them. */
    void advance(uint32_t frames) {
        const float travel = step_ * static_cast<float>(frames);
        if (value_ < target_) {
            value_ = std::min(target_, value_ + travel);
        } else if (value_ > target_) {
            value_ = std::max(target_, value_ - travel);
        }
    }

    float value() const { return value_; }
    float target() const { return target_; }
    bool settled() const { return value_ == target_; }
    /** The frames next() still needs to land on the target (0 when settled), within one of the true count. */
    uint32_t framesToTarget() const {
        const float distance = std::fabs(target_ - value_);
        if (distance == 0.0f) return 0;
        return static_cast<uint32_t>(std::ceil(distance / step_));
    }
    /** Out of the sound and staying out: the effect may be skipped. */
    bool atZero() const { return value_ == 0.0f && target_ == 0.0f; }
    /** Wholly in the sound and staying in: the blend is the effect's output alone. */
    bool atOne() const { return value_ == 1.0f && target_ == 1.0f; }

private:
    float value_;
    float target_;
    float step_ = 1.0f / 480.0f;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_PRESENCE_H
