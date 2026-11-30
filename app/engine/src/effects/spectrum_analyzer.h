// The spectrum's analysis (feature 013, T176; spec FR-073, FR-076; contracts/engine-c-abi-v9.md "Revision 10"): the
// host's half of tembra_effects_read_spectrum. One window of 4 096 mono samples (effect_spectrum.h) becomes `count`
// levels in dB on a pitch axis from 20 Hz to 20 kHz spaced by equal ratios:
//
//  - a Hann window, w[n] = 0.5 - 0.5 cos(2 pi n / 4096);
//  - a radix-2 transform of 4 096 points, written here (no library): bit reversal, then twelve passes of butterflies
//    over tables built once;
//  - band i of `count` runs from 20 * 1000^(i / count) Hz to 20 * 1000^((i + 1) / count) Hz and reads the largest of the
//    bins whose frequency k * rate / 4096 lies in it (the low edge included, the high one not); a band that holds no
//    bin, being narrower than one, reads the bin nearest its centre 20 * 1000^((i + 0.5) / count) Hz. Bin 0 (the
//    constant part) and the bins from half the rate up are never read: a band wholly above them reads the floor;
//  - the level is 20 * log10(|X[k]| * 4 / 4096), so a sine of full scale at a bin's frequency reads 0 dB (the window
//    halves a sine's line and the transform halves it again); floored at -120, which is also what silence reads.
//
// Never on the audio callback: one host thread at a time (EngineCore::spectrum_). Everything it works in is allocated
// by the constructor, so analyze() allocates nothing; it is a few thousand multiplications, measured by
// effect_spectrum_test and printed there.
#ifndef TEMBRA_EFFECTS_SPECTRUM_ANALYZER_H
#define TEMBRA_EFFECTS_SPECTRUM_ANALYZER_H

#include <cstdint>
#include <vector>

#include "effects/effect_spectrum.h"

namespace tembra::fx {

class SpectrumAnalyzer {
public:
    static constexpr uint32_t kSize = kSpectrumWindow;
    /** The bins a band may read: 1 to kBins - 1. */
    static constexpr uint32_t kBins = kSize / 2;
    static constexpr double kLowHz = 20.0;
    /** The axis spans three decades: 20 Hz to 20 kHz. */
    static constexpr double kSpan = 1000.0;

    SpectrumAnalyzer();

    SpectrumAnalyzer(const SpectrumAnalyzer&) = delete;
    SpectrumAnalyzer& operator=(const SpectrumAnalyzer&) = delete;

    /**
     * Writes the [count] band levels (1..kSpectrumMaxBands) of [samples] (kSize of them, oldest first, taken at
     * [rate] Hz) into [outDb]: -120 to about 0 dB each, never anything that is not a number.
     */
    void analyze(const float* samples, uint32_t rate, float* outDb, uint32_t count);

    /** [count] bands of silence. */
    static void fillFloor(float* outDb, uint32_t count) {
        for (uint32_t i = 0; i < count; ++i) outDb[i] = kSpectrumFloorDb;
    }

private:
    void layOut(uint32_t rate, uint32_t count);

    std::vector<float> window_;        // the Hann window
    std::vector<float> cosine_;        // cos(2 pi k / kSize), k < kSize / 2
    std::vector<float> sine_;          // -sin(2 pi k / kSize)
    std::vector<uint16_t> reversed_;   // each index with its twelve bits reversed
    std::vector<float> re_;
    std::vector<float> im_;
    // The bins of each band for the layout last asked for: [first, end); empty when the band reads the floor.
    std::vector<uint16_t> first_;
    std::vector<uint16_t> end_;
    uint32_t layoutRate_ = 0;
    uint32_t layoutCount_ = 0;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_SPECTRUM_ANALYZER_H
