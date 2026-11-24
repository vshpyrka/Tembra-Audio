// The host's half of the spectrum (spectrum_analyzer.h). Not a real-time unit: it runs on the one host thread that
// reads, never on the audio callback.
#include "effects/spectrum_analyzer.h"

#include <algorithm>
#include <cmath>

namespace tembra::fx {

namespace {

constexpr double kPi = 3.14159265358979323846;

/** The passes of a transform of SpectrumAnalyzer::kSize points: its size is 2 to this power. */
constexpr uint32_t bitsOf(uint32_t size) { return size <= 1 ? 0 : 1 + bitsOf(size / 2); }
constexpr uint32_t kBits = bitsOf(SpectrumAnalyzer::kSize);
static_assert((1u << kBits) == SpectrumAnalyzer::kSize, "the transform is radix 2");
static_assert(SpectrumAnalyzer::kSize <= 65536, "a bin's index fits sixteen bits");

/**
 * The amplitude a bin's |X| stands for: the Hann window's samples sum to half the size and a sine's line carries half
 * its amplitude, so a full-scale sine at a bin's frequency gives |X| = size / 4.
 */
constexpr double kFullScale = SpectrumAnalyzer::kSize / 4.0;

}  // namespace

SpectrumAnalyzer::SpectrumAnalyzer()
    : window_(kSize),
      cosine_(kSize / 2),
      sine_(kSize / 2),
      reversed_(kSize),
      re_(kSize, 0.0f),
      im_(kSize, 0.0f),
      first_(kSpectrumMaxBands, 0),
      end_(kSpectrumMaxBands, 0) {
    for (uint32_t n = 0; n < kSize; ++n) {
        window_[n] = static_cast<float>(0.5 - 0.5 * std::cos(2.0 * kPi * n / kSize));
        uint32_t mirrored = 0;
        for (uint32_t bit = 0; bit < kBits; ++bit) {
            if (n & (1u << bit)) mirrored |= 1u << (kBits - 1 - bit);
        }
        reversed_[n] = static_cast<uint16_t>(mirrored);
    }
    for (uint32_t k = 0; k < kSize / 2; ++k) {
        cosine_[k] = static_cast<float>(std::cos(2.0 * kPi * k / kSize));
        sine_[k] = static_cast<float>(-std::sin(2.0 * kPi * k / kSize));
    }
}

void SpectrumAnalyzer::layOut(uint32_t rate, uint32_t count) {
    if (rate == layoutRate_ && count == layoutCount_) return;
    const double binHz = static_cast<double>(rate) / kSize;
    double low = kLowHz;
    for (uint32_t i = 0; i < count; ++i) {
        const double high = kLowHz * std::pow(kSpan, static_cast<double>(i + 1) / count);
        // The bins whose frequency lies in [low, high).
        double first = std::ceil(low / binHz);
        double end = std::ceil(high / binHz);
        if (first >= end) {
            // Narrower than a bin and holding none: the bin that holds the band's centre.
            const double centre = kLowHz * std::pow(kSpan, (static_cast<double>(i) + 0.5) / count);
            first = std::floor(centre / binHz + 0.5);
            end = first + 1.0;
        }
        // Bin 0 is the constant part, never a pitch; from half the rate up there is nothing to read.
        if (first < 1.0) {
            first = 1.0;
            end = std::max(end, 2.0);
        }
        end = std::min(end, static_cast<double>(kBins));
        if (first >= end) first = end = 0.0;  // the band lies above half the rate: the floor
        first_[i] = static_cast<uint16_t>(first);
        end_[i] = static_cast<uint16_t>(end);
        low = high;
    }
    layoutRate_ = rate;
    layoutCount_ = count;
}

void SpectrumAnalyzer::analyze(const float* samples, uint32_t rate, float* outDb, uint32_t count) {
    count = std::min(count, kSpectrumMaxBands);
    // The window, into the order the passes want; silence (the window of zeros that ends a picture, a track that
    // plays nothing) is seen here and costs no transform.
    float* re = re_.data();
    float* im = im_.data();
    float loudest = 0.0f;
    for (uint32_t n = 0; n < kSize; ++n) {
        const float sample = samples[n];
        loudest = std::max(loudest, std::fabs(sample));
        re[reversed_[n]] = sample * window_[n];
    }
    // `!(x > 0)` rather than `x <= 0`: a window that holds a value that is not a number reads the floor too.
    if (!(loudest > 0.0f) || !std::isfinite(loudest) || rate == 0) {
        fillFloor(outDb, count);
        return;
    }
    std::fill(im_.begin(), im_.end(), 0.0f);

    // Twelve passes of butterflies: pairs, fours, eights ... each with the roots of unity its length needs, taken
    // from the one table by a stride.
    const float* cosine = cosine_.data();
    const float* sine = sine_.data();
    for (uint32_t length = 2, stride = kSize / 2; length <= kSize; length <<= 1, stride >>= 1) {
        const uint32_t half = length / 2;
        for (uint32_t start = 0; start < kSize; start += length) {
            for (uint32_t k = 0, turn = 0; k < half; ++k, turn += stride) {
                const uint32_t a = start + k;
                const uint32_t b = a + half;
                const float wr = cosine[turn];
                const float wi = sine[turn];
                const float xr = re[b] * wr - im[b] * wi;
                const float xi = re[b] * wi + im[b] * wr;
                re[b] = re[a] - xr;
                im[b] = im[a] - xi;
                re[a] += xr;
                im[a] += xi;
            }
        }
    }

    layOut(rate, count);
    // 20 log10(|X| / full scale) = 10 log10(|X|^2) - 20 log10(full scale).
    const double fullScaleDb = 20.0 * std::log10(kFullScale);
    for (uint32_t i = 0; i < count; ++i) {
        float power = 0.0f;
        for (uint32_t k = first_[i]; k < end_[i]; ++k) power = std::max(power, re[k] * re[k] + im[k] * im[k]);
        const double db = power > 0.0f ? 10.0 * std::log10(static_cast<double>(power)) - fullScaleDb : kSpectrumFloorDb;
        outDb[i] = db > kSpectrumFloorDb ? static_cast<float>(db) : kSpectrumFloorDb;
    }
}

}  // namespace tembra::fx
