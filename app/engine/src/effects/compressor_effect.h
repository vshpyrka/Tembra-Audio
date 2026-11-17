// The compressor (feature 013; contracts/effect-dsp.md "Compressor"). A skeleton that passes the sound unchanged until
// T049 gives it its body; the class, its file and its kind are fixed so that the pool's factory names it from the start.
#ifndef TEMBRA_EFFECTS_COMPRESSOR_EFFECT_H
#define TEMBRA_EFFECTS_COMPRESSOR_EFFECT_H

#include <cstdint>

#include "effects/effect.h"
#include "effects/effect_kinds.h"

namespace tembra::fx {

class CompressorEffect final : public Effect {
public:
    uint32_t kind() const override { return TEMBRA_EFFECT_COMPRESSOR; }
    void prepare(double rate) override;
    void reset() override;
    void apply(const float* values) override;
    void process(float* stereo, uint32_t frames) override;
    double ringSeconds() const override;

private:
    double rate_ = 48000.0;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_COMPRESSOR_EFFECT_H
