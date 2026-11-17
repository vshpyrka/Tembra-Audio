// The monitor's fade (feature 010, research R12; reduced by feature 013, contracts/engine-c-abi-v9.md renderer rule 3):
// the monitored input joins the armed track before that track's rack, so the track's own strip gives it the fader, the
// pan, mute and solo, and its rack and the master's give it their effects. What stays here is the 5 ms fade that
// follows the monitoring flag, applied to the input as it is added to the track's stereo block (mono duplicated,
// stereo through). Callback-only; no allocation, every loop bounded by the block (the file is in TEMBRA_RT_SOURCES).
#ifndef TEMBRA_MIXER_MONITOR_STRIP_H
#define TEMBRA_MIXER_MONITOR_STRIP_H

#include <cstdint>

namespace tembra {

class MonitorStrip {
public:
    static constexpr double kFadeSeconds = 0.005;

    explicit MonitorStrip(uint32_t rate = 48000) { setRate(rate); }

    void setRate(uint32_t rate);

    /** Starts the 5 ms fade in or out. */
    void setEnabled(bool enabled) { enabled_ = enabled; }

    /** True while monitoring sounds (enabled, or fading out). */
    bool active() const { return enabled_ || fade_ > 0.0f; }
    bool enabled() const { return enabled_; }

    /**
     * Adds [frames] frames of [in] ([channels] interleaved; mono goes to both sides, wider inputs give their first
     * pair) times the fade to the interleaved stereo block [stereo].
     */
    void mix(const float* in, uint32_t channels, float* stereo, uint32_t frames);

    /** Moves the fade on while no input is added. */
    void advance(uint32_t frames);

private:
    bool enabled_ = false;
    float fade_ = 0.0f;
    float fadeStep_ = 1.0f / 240.0f;
};

}  // namespace tembra

#endif  // TEMBRA_MIXER_MONITOR_STRIP_H
