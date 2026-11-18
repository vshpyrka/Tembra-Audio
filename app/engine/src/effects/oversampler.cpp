#include "effects/oversampler.h"

#include <cmath>

namespace tembra::fx {

namespace {

constexpr double kPi = 3.14159265358979323846;

// The Kaiser windows' beta per stage: a wider window (a higher beta) trades a slower fall at the band's edge for a
// deeper floor beyond it. The first stages have little room between 20 kHz and the 28 kHz that folds onto it; the
// second ones have a whole octave.
constexpr double kBetaUpFirst = 5.0;
constexpr double kBetaDownFirst = 5.0;
constexpr double kBetaUpSecond = 3.0;
constexpr double kBetaDownSecond = 4.5;

/** The modified Bessel function of the first kind and order zero, by its series (25 terms: exact to a double for x <= 10). */
double besselI0(double x) {
    double sum = 1.0;
    double term = 1.0;
    for (int n = 1; n <= 25; ++n) {
        term *= (x / 2.0) / static_cast<double>(n);
        sum += term * term;
    }
    return sum;
}

}  // namespace

void Oversampler::HalfBand::design(uint32_t order, double beta) {
    k = order;
    // The filter has 4k + 3 taps about its centre m = 2k + 1; the wing taps sit at the odd offsets j from it, and
    // wing[q] is the one at j = 2q - m (the outermost first). The ideal half-band low-pass there is sin(pi j / 2) / (pi j).
    const int m = 2 * static_cast<int>(order) + 1;
    double sum = 0.0;
    for (uint32_t q = 0; q <= order; ++q) {
        const int j = 2 * static_cast<int>(q) - m;
        const double position = static_cast<double>(j) / static_cast<double>(m + 1);
        const double window = besselI0(beta * std::sqrt(1.0 - position * position)) / besselI0(beta);
        wing[q] = std::sin(kPi * static_cast<double>(j) / 2.0) / (kPi * static_cast<double>(j)) * window;
        sum += wing[q];
    }
    // Both wings together add up to 1/2, as the centre tap does: a steady value passes at exactly 1 on either phase.
    for (uint32_t q = 0; q <= order; ++q) wing[q] *= 0.25 / sum;
}

void Oversampler::Up::reset() {
    for (double& sample : history) sample = 0.0;
    at = 0;
}

void Oversampler::Down::reset() {
    for (double& sample : even) sample = 0.0;
    for (double& sample : odd) sample = 0.0;
    at = 0;
}

Oversampler::Oversampler() {
    upFirst_.taps.design(kUpFirst, kBetaUpFirst);
    downFirst_.taps.design(kDownFirst, kBetaDownFirst);
    upSecond_.taps.design(kUpSecond, kBetaUpSecond);
    downSecond_.taps.design(kDownSecond, kBetaDownSecond);
}

void Oversampler::reset() {
    upFirst_.reset();
    upSecond_.reset();
    downSecond_.reset();
    downFirst_.reset();
}

}  // namespace tembra::fx
