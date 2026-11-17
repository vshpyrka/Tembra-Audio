// One continuous setting on its way to a new value (feature 013; contracts/effect-dsp.md "Settings"; FR-050): a
// one-pole toward the target with a time constant of 5 ms, stepped once per control period (ControlClock, 32 frames),
// so a knob is heard within 20 ms and never as a step or as zipper noise. Close to the target the value lands on it
// exactly, which is what lets an equaliser at 0 dB be skipped and pass its input bit for bit. Callback-only.
#ifndef TEMBRA_EFFECTS_SETTING_SMOOTHER_H
#define TEMBRA_EFFECTS_SETTING_SMOOTHER_H

#include <cmath>
#include <cstdint>

#include "effects/control_clock.h"

namespace tembra::fx {

class SettingSmoother {
public:
    static constexpr double kSeconds = 0.005;

    /** Host, in the effect's prepare(): the coefficient of one control period at [rate]; [seconds] is the time constant. */
    void prepare(double rate, double seconds = kSeconds) {
        coefficient_ = static_cast<float>(1.0 - std::exp(-static_cast<double>(ControlClock::kStride) / (seconds * rate)));
    }

    void setTarget(float target) { target_ = target; }

    /** Takes [value] at once: the first settings an effect receives, and reset(). */
    void snap(float value) {
        value_ = value;
        target_ = value;
    }

    /** Lands on the target at once (reset() keeps the settings). */
    void finish() { value_ = target_; }

    /** One control period toward the target. True when the value moved, false once it rests on the target. */
    bool step() {
        if (value_ == target_) return false;
        const float distance = target_ - value_;
        const float scale = std::fabs(target_) > 1.0f ? std::fabs(target_) : 1.0f;
        if (std::fabs(distance) <= kSnap * scale) {
            value_ = target_;
        } else {
            value_ += distance * coefficient_;
        }
        return true;
    }

    float value() const { return value_; }
    float target() const { return target_; }
    bool settled() const { return value_ == target_; }

private:
    /** The distance, relative to the larger of 1 and the target, under which the value lands (-100 dB). */
    static constexpr float kSnap = 1e-5f;

    float value_ = 0.0f;
    float target_ = 0.0f;
    float coefficient_ = 0.125f;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_SETTING_SMOOTHER_H
