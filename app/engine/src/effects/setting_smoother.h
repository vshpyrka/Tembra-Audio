// One continuous setting on its way to a new value (feature 013; contracts/effect-dsp.md "Settings"; FR-050): a
// one-pole toward the target with a time constant of 5 ms, stepped once per control period (ControlClock, 32 frames),
// so a knob is heard within 20 ms and never as a step or as zipper noise. Close to the target the value lands on it
// exactly, which is what lets an equaliser at 0 dB be skipped and pass its input bit for bit. Callback-only.
//
// Since feature 015 (contracts/engine-c-abi-v13.md, renderer rules 9 and 10) a setting can follow an automation curve:
// at each control period it is given the curve's value for the period's end (follow) in place of a step. A value that
// continues the last one is taken at once. One that does not (a sudden change, another curve, a place that jumped)
// is reached on the way a step toward a target takes, a part of what is left each period, while the curve goes on
// under it. A sudden change by a curve is therefore the sound of the same change by hand, and steps no harder.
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
        behind_ = 0.0f;
    }

    /** Lands on the target at once (reset() keeps the settings). */
    void finish() {
        value_ = target_;
        behind_ = 0.0f;
    }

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

    /**
     * A curve's value at a control period (feature 015): [exact] is the curve's value at the period's end and continues
     * what the smoother was given last. The smoother is there at once, less what is left of a way it is on (the other
     * follow()), which loses the part a step toward a target covers and lands as a step does. The target is the
     * curve's value, as a hand's would be. True while a way is left.
     */
    bool follow(float exact) {
        if (behind_ != 0.0f) {
            const float scale = std::fabs(exact) > 1.0f ? std::fabs(exact) : 1.0f;
            if (std::fabs(behind_) <= kSnap * scale) {
                behind_ = 0.0f;
            } else {
                behind_ -= behind_ * coefficient_;
            }
        }
        value_ = exact + behind_;
        target_ = exact;
        return behind_ != 0.0f;
    }

    /**
     * The same where [exact] does not continue what the smoother was given last: the way to the curve starts anew from
     * where the value is, which stands at [against] on the curve (the curve's value at this period's start; [exact]
     * itself where the curve has a sudden change inside the period).
     */
    bool follow(float exact, float against) {
        behind_ = value_ - against;
        return follow(exact);
    }

    /**
     * Holds the value at [bound] for this period, where the curve under a way that is still left took it beyond the
     * setting's range. The way and the target stay as they are.
     */
    void pin(float bound) { value_ = bound; }

    float value() const { return value_; }
    float target() const { return target_; }
    bool settled() const { return value_ == target_; }

private:
    /** The distance, relative to the larger of 1 and the target, under which the value lands (-100 dB). */
    static constexpr float kSnap = 1e-5f;

    float value_ = 0.0f;
    float target_ = 0.0f;
    float coefficient_ = 0.125f;
    float behind_ = 0.0f;  // following a curve: the value less the curve's own, what is left of the way to it
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_SETTING_SMOOTHER_H
