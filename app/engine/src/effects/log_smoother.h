// A setting with a logarithmic law on its way to a new value (feature 013; contracts/effect-dsp.md "Settings": the
// equaliser's frequency and width, the distortion's Tone): SettingSmoother along the value's logarithm, so that a move
// covers equal ratios in equal times. A filter's corner smoothed in hertz would cross most of its octaves in the first
// control period of a move upwards, and the filter would be heard catching up with the sound; along the logarithm the
// move is spread over the smoother's whole time. Resting on its target the value is the target itself, with no
// exponential of a logarithm in between, so a filter's coefficients are those of the setting to the last digit.
// Callback-only; one logarithm per new target and one exponential per control period while it moves.
#ifndef TEMBRA_EFFECTS_LOG_SMOOTHER_H
#define TEMBRA_EFFECTS_LOG_SMOOTHER_H

#include <cmath>

#include "effects/setting_smoother.h"

namespace tembra::fx {

class LogSmoother {
public:
    /** Host, in the effect's prepare(). */
    void prepare(double rate) { smoother_.prepare(rate); }

    /** [target] is above zero (every setting with this law is). */
    void setTarget(float target) {
        target_ = target;
        smoother_.setTarget(std::log(target));
    }

    /** Takes [value] at once. */
    void snap(float value) {
        target_ = value;
        smoother_.snap(std::log(value));
    }

    /** Lands on the target at once. */
    void finish() { smoother_.finish(); }

    /** One control period toward the target. True when the value moved. */
    bool step() { return smoother_.step(); }

    /** A curve's value at a control period (feature 015; SettingSmoother::follow), along the logarithm as a step is. */
    bool follow(float exact) {
        target_ = exact;
        return smoother_.follow(std::log(exact));
    }

    /** The same where [exact] does not continue the last value given: the way starts anew, against [against]. */
    bool follow(float exact, float against) {
        target_ = exact;
        return smoother_.follow(std::log(exact), std::log(against));
    }

    /** Holds the value at [bound] for this period (SettingSmoother::pin). */
    void pin(float bound) { smoother_.pin(std::log(bound)); }

    float value() const { return smoother_.settled() ? target_ : std::exp(smoother_.value()); }
    float target() const { return target_; }
    bool settled() const { return smoother_.settled(); }

private:
    SettingSmoother smoother_;
    float target_ = 1.0f;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_LOG_SMOOTHER_H
