#include "effects/reverb_effect.h"

namespace tembra::fx {

void ReverbEffect::prepare(double rate) { rate_ = rate; }

void ReverbEffect::reset() {}

void ReverbEffect::apply(const float* values) { (void)values; }

void ReverbEffect::process(float* stereo, uint32_t frames) {
    (void)stereo;
    (void)frames;
}

double ReverbEffect::ringSeconds() const { return 0.0; }

}  // namespace tembra::fx
