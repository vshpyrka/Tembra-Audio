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
#include <cstdlib>

namespace tembra::fx {

class Presence {
public:
    static constexpr double kRampSeconds = 0.010;

    explicit Presence(double rate = 48000.0, float initial = 0.0f) {
        prepare(rate);
        snap(initial);
    }

    /** Host, before the callback uses the ramp. The value it holds stays. */
    void prepare(double rate) {
        frames_ = static_cast<int32_t>(std::max(1.0, std::round(kRampSeconds * rate)));
        position_ = positionOf(value_);
        targetPosition_ = positionOf(target_);
    }

    /** Where the next frames ramp to: 0 (out of the sound) or 1 (in it). */
    void setTarget(float target) {
        target_ = target;
        targetPosition_ = positionOf(target);
        if (position_ == targetPosition_) value_ = target_;
    }

    /** Takes [value] at once (an effect that has not sounded yet, a reset). */
    void snap(float value) {
        value_ = value;
        target_ = value;
        position_ = positionOf(value);
        targetPosition_ = position_;
    }

    /** The presence of the next frame. */
    float next() {
        if (position_ == targetPosition_) return value_;
        position_ += position_ < targetPosition_ ? 1 : -1;
        place();
        return value_;
    }

    /** Moves the ramp by [frames] without producing them. */
    void advance(uint32_t frames) {
        if (position_ == targetPosition_) return;
        const int32_t distance = targetPosition_ - position_;
        const int32_t reach = static_cast<int32_t>(std::min<uint32_t>(frames, static_cast<uint32_t>(std::abs(distance))));
        position_ += distance > 0 ? reach : -reach;
        place();
    }

    float value() const { return value_; }
    float target() const { return target_; }
    bool settled() const { return position_ == targetPosition_; }
    /** How many calls of next() land on the target: 0 when settled, the whole ramp (480 at 48 kHz) from the other end. */
    uint32_t framesToTarget() const { return static_cast<uint32_t>(std::abs(targetPosition_ - position_)); }
    /** Out of the sound and staying out: the effect may be skipped. */
    bool atZero() const { return value_ == 0.0f && target_ == 0.0f; }
    /** Wholly in the sound and staying in: the blend is the effect's output alone. */
    bool atOne() const { return value_ == 1.0f && target_ == 1.0f; }

private:
    // The ramp is counted in whole frames, so it takes exactly its length whatever the rounding of a float step would
    // do, lands exactly on its target, and a rack can cut a block on the frame a fade ends.
    int32_t positionOf(float value) const { return static_cast<int32_t>(std::lround(static_cast<double>(value) * frames_)); }

    void place() { value_ = position_ == targetPosition_ ? target_ : static_cast<float>(position_) / static_cast<float>(frames_); }

    float value_ = 0.0f;
    float target_ = 0.0f;
    int32_t frames_ = 480;
    int32_t position_ = 0;
    int32_t targetPosition_ = 0;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_PRESENCE_H
