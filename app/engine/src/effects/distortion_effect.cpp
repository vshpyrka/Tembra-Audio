#include "effects/distortion_effect.h"

namespace tembra::fx {

void DistortionEffect::prepare(double rate) { rate_ = rate; }

void DistortionEffect::reset() {}

void DistortionEffect::apply(const float* values) { (void)values; }

void DistortionEffect::process(float* stereo, uint32_t frames) {
    (void)stereo;
    (void)frames;
}

double DistortionEffect::ringSeconds() const { return 0.0; }

}  // namespace tembra::fx
