#include "effects/compressor_effect.h"

namespace tembra::fx {

void CompressorEffect::prepare(double rate) { rate_ = rate; }

void CompressorEffect::reset() {}

void CompressorEffect::apply(const float* values) { (void)values; }

void CompressorEffect::process(float* stereo, uint32_t frames) {
    (void)stereo;
    (void)frames;
}

double CompressorEffect::ringSeconds() const { return 0.0; }

}  // namespace tembra::fx
