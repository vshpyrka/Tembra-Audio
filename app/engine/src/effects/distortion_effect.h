// The distortion (feature 013; contracts/effect-dsp.md "Distortion"). A skeleton that passes the sound unchanged until
// T050 gives it its body; the class, its file and its kind are fixed so that the pool's factory names it from the start.
#ifndef TEMBRA_EFFECTS_DISTORTION_EFFECT_H
#define TEMBRA_EFFECTS_DISTORTION_EFFECT_H

#include <cstdint>

#include "effects/effect.h"
#include "effects/effect_kinds.h"

namespace tembra::fx {

class DistortionEffect final : public Effect {
public:
    uint32_t kind() const override { return TEMBRA_EFFECT_DISTORTION; }
    void prepare(double rate) override;
    void reset() override;
    void apply(const float* values) override;
    void process(float* stereo, uint32_t frames) override;
    double ringSeconds() const override;

private:
    double rate_ = 48000.0;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_DISTORTION_EFFECT_H
