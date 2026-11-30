#include "mixer/monitor_strip.h"

#include <algorithm>
#include <cmath>

namespace tembra {

void MonitorStrip::setRate(uint32_t rate) {
    const uint32_t fadeFrames = std::max<uint32_t>(1, static_cast<uint32_t>(std::llround(kFadeSeconds * rate)));
    fadeStep_ = 1.0f / static_cast<float>(fadeFrames);
}

void MonitorStrip::mix(const float* in, uint32_t channels, float* stereo, uint32_t frames) {
    const float target = enabled_ ? 1.0f : 0.0f;
    const uint32_t right = channels > 1 ? 1u : 0u;  // a mono input is its own right side
    for (uint32_t i = 0; i < frames; ++i) {
        if (fade_ < target) fade_ = std::min(target, fade_ + fadeStep_);
        else if (fade_ > target) fade_ = std::max(target, fade_ - fadeStep_);
        stereo[2 * i] += in[i * channels] * fade_;
        stereo[2 * i + 1] += in[i * channels + right] * fade_;
    }
}

void MonitorStrip::advance(uint32_t frames) {
    const float target = enabled_ ? 1.0f : 0.0f;
    const float delta = fadeStep_ * static_cast<float>(frames);
    if (fade_ < target) fade_ = std::min(target, fade_ + delta);
    else if (fade_ > target) fade_ = std::max(target, fade_ - delta);
}

}  // namespace tembra
