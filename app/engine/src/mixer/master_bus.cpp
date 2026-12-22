#include "mixer/master_bus.h"

#include <algorithm>

namespace tembra {

void MasterBus::begin(uint32_t frames) {
    const size_t samples = std::min<size_t>(static_cast<size_t>(frames), kMaxFrames) * 2;
    for (size_t i = 0; i < samples; ++i) accumulator_[i] = 0.0f;
    clampEngaged_ = false;
}

void MasterBus::add(const float* stereo, uint32_t frames) {
    const size_t samples = std::min<size_t>(static_cast<size_t>(frames), kMaxFrames) * 2;
    for (size_t i = 0; i < samples; ++i) accumulator_[i] += stereo[i];
}

bool MasterBus::apply(float* out, size_t from, size_t count) {
    bool clamped = false;
    for (size_t i = from; i < from + count; ++i) {
        const float gain = master_.next();
        const float left = accumulator_[2 * i] * gain;
        const float right = accumulator_[2 * i + 1] * gain;
        if (left > 1.0f || left < -1.0f || right > 1.0f || right < -1.0f) clamped = true;
        out[2 * i] = std::clamp(left, -1.0f, 1.0f);
        out[2 * i + 1] = std::clamp(right, -1.0f, 1.0f);
    }
    return clamped;
}

void MasterBus::finish(float* out, uint32_t frames) {
    const size_t count = std::min<size_t>(static_cast<size_t>(frames), kMaxFrames);
    clampEngaged_ = apply(out, 0, count);
}

void MasterBus::finish(float* out, uint32_t frames, automation::StripAutomation& follower, const automation::Span& span) {
    using Give = automation::StripAutomation::Give;
    const uint32_t count = static_cast<uint32_t>(std::min<size_t>(static_cast<size_t>(frames), kMaxFrames));
    // The master is a strip with one side: no pan, no audibility, the gain alone.
    const automation::StripAutomation::Plan plan = follower.begin(span, count, false, master_, nullptr);
    if (plan.give != Give::Steps) {
        if (plan.give == Give::Target) master_.setTarget(plan.gain);
        if (plan.give == Give::Snap) master_.snap(plan.gain);
        clampEngaged_ = apply(out, 0, count);
        return;
    }
    bool clamped = false;
    for (uint32_t done = 0; done < count;) {
        const uint32_t run = follower.step(count - done, master_, nullptr);
        clamped = apply(out, done, run) || clamped;
        done += run;
    }
    clampEngaged_ = clamped;
}

}  // namespace tembra
