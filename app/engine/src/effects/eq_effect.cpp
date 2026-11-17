#include "effects/eq_effect.h"

namespace tembra::fx {

void EqEffect::prepare(double rate) { rate_ = rate; }

void EqEffect::reset() {}

void EqEffect::apply(const float* values) { (void)values; }

void EqEffect::process(float* stereo, uint32_t frames) {
    (void)stereo;
    (void)frames;
}

double EqEffect::ringSeconds() const { return 0.0; }

}  // namespace tembra::fx
