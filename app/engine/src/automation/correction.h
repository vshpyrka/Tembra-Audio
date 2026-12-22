// The correction (feature 015; contracts/engine-c-abi-v13.md, renderer rule 9): what a follower writes is the curve's
// exact value plus this offset. When what a follower is given is not continuous with what it wrote last (its entry
// changed, its curve has a sudden change, the place jumped while it sounds, a plain value changed beside a moving
// curve), the offset becomes the last value written minus the exact value now and falls to zero in a straight line
// over 10 ms, 480 frames at 48 kHz. One that still runs is replaced the same way, so the written value never jumps.
// Callback-owned plain state: no allocation, nothing but a multiplication.
#ifndef TEMBRA_AUTOMATION_CORRECTION_H
#define TEMBRA_AUTOMATION_CORRECTION_H

#include <algorithm>
#include <cmath>
#include <cstdint>

namespace tembra::automation {

/** The frames a correction takes: 10 ms, the mixer's own ramp (GainRamp::kRampSeconds). */
inline uint32_t correctionFrames(uint32_t rate) { return std::max<uint32_t>(1, static_cast<uint32_t>(std::llround(0.010 * static_cast<double>(rate)))); }

struct Correction {
    float value = 0.0f;  // the offset at the present frame
    float step = 0.0f;   // what it loses each frame
    uint32_t left = 0;   // the frames until it is zero

    /** From here the offset is [offset], and zero [frames] frames on. No offset is no correction. */
    void start(float offset, uint32_t frames) {
        if (offset == 0.0f || frames == 0) {
            clear();
            return;
        }
        value = offset;
        step = offset / static_cast<float>(frames);
        left = frames;
    }

    void clear() {
        value = 0.0f;
        step = 0.0f;
        left = 0;
    }

    bool running() const { return left != 0; }

    /** The offset [frames] frames from here. Taken from the frames that are left, never summed: it is the same however the frames were cut. */
    float after(uint32_t frames) const { return frames >= left ? 0.0f : step * static_cast<float>(left - frames); }

    void advance(uint32_t frames) {
        if (left == 0) return;
        left = frames >= left ? 0 : left - frames;
        value = step * static_cast<float>(left);
    }
};

}  // namespace tembra::automation

#endif  // TEMBRA_AUTOMATION_CORRECTION_H
