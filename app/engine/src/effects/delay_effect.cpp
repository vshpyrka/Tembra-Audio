#include "effects/delay_effect.h"

namespace tembra::fx {

void DelayEffect::prepare(double rate) { rate_ = rate; }

void DelayEffect::reset() {}

void DelayEffect::apply(const float* values) { (void)values; }

void DelayEffect::process(float* stereo, uint32_t frames) {
    (void)stereo;
    (void)frames;
}

double DelayEffect::ringSeconds() const { return 0.0; }

}  // namespace tembra::fx
