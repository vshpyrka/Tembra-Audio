// The control rate of the effects (feature 013; contracts/effect-dsp.md "Settings", "Segments"): smoothers step and
// filter coefficients are recomputed once every 32 frames, counted across process() calls, so a block cut at a clip's
// edge changes no sample. An effect's process() loop asks how many frames remain until the next tick, renders that
// many (or fewer, when the block ends first) and advances the clock. Callback-only.
//
//     while (frames > 0) {
//         if (clock_.atTick()) stepControls();
//         const uint32_t n = std::min(frames, clock_.untilTick());
//         renderChunk(stereo, n);
//         clock_.advance(n);
//         stereo += 2 * n;
//         frames -= n;
//     }
#ifndef TEMBRA_EFFECTS_CONTROL_CLOCK_H
#define TEMBRA_EFFECTS_CONTROL_CLOCK_H

#include <cstdint>

namespace tembra::fx {

class ControlClock {
public:
    static constexpr uint32_t kStride = 32;

    /** True on the first frame of a control period: the controls are stepped before it is rendered. */
    bool atTick() const { return phase_ == 0; }

    /** Frames from here to the next tick, 1..kStride. */
    uint32_t untilTick() const { return kStride - phase_; }

    void advance(uint32_t frames) { phase_ = (phase_ + frames) % kStride; }

    /** The next frame is a tick again (reset()). */
    void restart() { phase_ = 0; }

private:
    uint32_t phase_ = 0;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_CONTROL_CLOCK_H
