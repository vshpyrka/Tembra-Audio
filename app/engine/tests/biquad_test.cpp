// The effects' biquad (feature 013, T014; contracts/effect-dsp.md "Parametric EQ"): the cookbook coefficients of the six band
// types against the oracle's fixtures, the magnitude at 31 third-octave frequencies, stability along a linear path
// between two stable filters, and interpolateTo landing on its target.
//
// A magnitude is taken here by evaluating the transfer function on the unit circle with complex arithmetic, not by
// the contract's closed formula for |H|²: that formula's terms cancel where a narrow band sits at the bottom of the
// range (the oracle measured 0.14 dB lost for a Bell of Q 12 at 20 Hz), and the complex sum keeps nine digits there.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <complex>
#include <cstdint>
#include <string>
#include <vector>

#include "effects/biquad.h"
#include "effects/effect_kinds.h"
#include "fixtures/effect_fixtures.h"

using tembra::fx::bandSections;
using tembra::fx::Biquad;
using tembra::fx::BiquadCoefficients;
namespace fixtures = tembra::fixtures;
namespace eq = tembra::fx::eq;

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kRate = fixtures::kEffectSampleRate;

/** The level of [count] sections in series at [hz], in dB, never below the fixtures' floor. */
double levelDb(const BiquadCoefficients* sections, uint32_t count, double hz) {
    const std::complex<double> z1 = std::polar(1.0, -2.0 * kPi * hz / kRate);
    const std::complex<double> z2 = z1 * z1;
    double power = 1.0;
    for (uint32_t i = 0; i < count; ++i) {
        const BiquadCoefficients& c = sections[i];
        power *= std::norm((c.b0 + c.b1 * z1 + c.b2 * z2) / (1.0 + c.a1 * z1 + c.a2 * z2));
    }
    return 10.0 * std::log10(std::max(power, std::pow(10.0, fixtures::kEffectLevelFloorDb / 10.0)));
}

std::array<double, 5> asArray(const BiquadCoefficients& c) { return {c.b0, c.b1, c.b2, c.a1, c.a2}; }

/** Deterministic noise in -1..1. */
struct Noise {
    uint32_t state;
    double next() {
        state = state * 1664525u + 1013904223u;
        return static_cast<double>(state >> 8) / static_cast<double>(1u << 23) - 1.0;
    }
};

/** The extremes of the settings: narrow and wide, low and high, boosted and cut, one of each type. */
std::vector<BiquadCoefficients> extremes() {
    return {
        BiquadCoefficients::peaking(20.0, 18.0, 12.0, kRate),
        BiquadCoefficients::peaking(20000.0, -18.0, 0.3, kRate),
        BiquadCoefficients::peaking(1000.0, 18.0, 0.3, kRate),
        BiquadCoefficients::notch(20.0, 12.0, kRate),
        BiquadCoefficients::notch(20000.0, 0.3, kRate),
        BiquadCoefficients::lowShelf(20.0, 18.0, kRate),
        BiquadCoefficients::lowShelf(20000.0, -18.0, kRate),
        BiquadCoefficients::highShelf(20.0, -18.0, kRate),
        BiquadCoefficients::highShelf(20000.0, 18.0, kRate),
        BiquadCoefficients::highPass(20.0, 1.3066, kRate),
        BiquadCoefficients::highPass(20000.0, 0.5412, kRate),
        BiquadCoefficients::lowPass(20.0, 0.7071, kRate),
        BiquadCoefficients::lowPass(20000.0, 1.3066, kRate),
    };
}

}  // namespace

TEST_CASE("the cookbook coefficients of every band type equal the oracle's within 1e-9", "[effects][biquad]") {
    for (const fixtures::BiquadCase& expected : fixtures::kBiquadCases) {
        INFO(std::string(expected.name));
        BiquadCoefficients sections[2];
        const uint32_t count = bandSections(static_cast<uint32_t>(expected.type), expected.frequency, expected.gainDb,
                                            expected.q, static_cast<uint32_t>(expected.slope), kRate, sections);
        REQUIRE(count == static_cast<uint32_t>(expected.sectionCount));
        for (uint32_t s = 0; s < count; ++s) {
            const std::array<double, 5> actual = asArray(sections[s]);
            for (size_t i = 0; i < actual.size(); ++i) {
                INFO("section " << s << " coefficient " << i << ": " << actual[i] << " against " << expected.sections[s][i]);
                REQUIRE(std::fabs(actual[i] - expected.sections[s][i]) <= 1e-9);
            }
        }
    }
}

TEST_CASE("a cut has one section at 12 dB/oct and two at 24 dB/oct, with the contract's Q", "[effects][biquad]") {
    REQUIRE(tembra::fx::kCutQ12dB == fixtures::kCutSectionQ12dB[0]);
    REQUIRE(tembra::fx::kCutQ24dB[0] == fixtures::kCutSectionQ24dB[0]);
    REQUIRE(tembra::fx::kCutQ24dB[1] == fixtures::kCutSectionQ24dB[1]);

    BiquadCoefficients sections[2];
    for (const uint32_t type : {static_cast<uint32_t>(eq::kLowCut), static_cast<uint32_t>(eq::kHighCut)}) {
        REQUIRE(bandSections(type, 1000.0, 0.0, 1.0, eq::kDb12, kRate, sections) == 1);
        REQUIRE(bandSections(type, 1000.0, 0.0, 1.0, eq::kDb24, kRate, sections) == 2);
    }
    // The two sections are the Butterworth pair: 3 dB down at the corner together, 24 dB down an octave into the cut.
    REQUIRE(bandSections(eq::kLowCut, 1000.0, 0.0, 1.0, eq::kDb24, kRate, sections) == 2);
    const std::array<double, 5> first = asArray(BiquadCoefficients::highPass(1000.0, 0.5412, kRate));
    const std::array<double, 5> second = asArray(BiquadCoefficients::highPass(1000.0, 1.3066, kRate));
    REQUIRE(asArray(sections[0]) == first);
    REQUIRE(asArray(sections[1]) == second);
    REQUIRE(std::fabs(levelDb(sections, 2, 1000.0) - -3.01) < 0.02);
    REQUIRE(std::fabs(levelDb(sections, 2, 500.0) - -24.1) < 0.3);
    // Every other type is one section, whatever its slope setting says.
    for (const uint32_t type : {static_cast<uint32_t>(eq::kLowShelf), static_cast<uint32_t>(eq::kBell),
                                static_cast<uint32_t>(eq::kNotch), static_cast<uint32_t>(eq::kHighShelf)}) {
        REQUIRE(bandSections(type, 1000.0, 6.0, 1.0, eq::kDb24, kRate, sections) == 1);
    }
}

TEST_CASE("the magnitude at the 31 third-octave frequencies is within 0.01 dB of the oracle", "[effects][biquad]") {
    double worst = 0.0;
    for (const fixtures::BiquadCase& expected : fixtures::kBiquadCases) {
        INFO(std::string(expected.name));
        BiquadCoefficients sections[2];
        const uint32_t count = bandSections(static_cast<uint32_t>(expected.type), expected.frequency, expected.gainDb,
                                            expected.q, static_cast<uint32_t>(expected.slope), kRate, sections);
        for (size_t f = 0; f < fixtures::kThirdOctaveHz.size(); ++f) {
            const double actual = levelDb(sections, count, fixtures::kThirdOctaveHz[f]);
            INFO(fixtures::kThirdOctaveHz[f] << " Hz: " << actual << " dB against " << expected.levelDb[f]);
            const double error = std::fabs(actual - expected.levelDb[f]);
            worst = std::max(worst, error);
            REQUIRE(error <= 0.01);
        }
    }
    WARN("biquad magnitude against the oracle, worst of 41 bands x 31 frequencies: " << worst << " dB");
}

TEST_CASE("a filter realises its difference equation, on both sides alike", "[effects][biquad]") {
    const BiquadCoefficients c = BiquadCoefficients::peaking(1000.0, 6.0, 1.0, kRate);
    Biquad filter;
    filter.set(c);
    Noise noise{7};
    double x1 = 0.0, x2 = 0.0, y1 = 0.0, y2 = 0.0;
    for (int n = 0; n < 2000; ++n) {
        const double x = noise.next();
        const double expected = c.b0 * x + c.b1 * x1 + c.b2 * x2 - c.a1 * y1 - c.a2 * y2;
        x2 = x1;
        x1 = x;
        y2 = y1;
        y1 = expected;
        double stereo[2] = {x, -0.5 * x};
        filter.process(stereo, 1);
        REQUIRE(std::fabs(stereo[0] - expected) < 1e-12);
        REQUIRE(std::fabs(stereo[1] - -0.5 * expected) < 1e-12);
    }
    // reset() forgets the sound and keeps the coefficients: silence in, exact silence out.
    filter.reset();
    double silent[2] = {0.0, 0.0};
    filter.process(silent, 1);
    REQUIRE(silent[0] == 0.0);
    REQUIRE(silent[1] == 0.0);
    REQUIRE(asArray(filter.coefficients()) == asArray(c));
}

TEST_CASE("a pass-through filter changes nothing", "[effects][biquad]") {
    Biquad filter;  // default: b0 = 1, the rest 0
    Noise noise{11};
    for (int n = 0; n < 64; ++n) {
        const double left = noise.next();
        const double right = noise.next();
        double stereo[2] = {left, right};
        filter.process(stereo, 1);
        REQUIRE(stereo[0] == left);
        REQUIRE(stereo[1] == right);
    }
}

TEST_CASE("interpolateTo lands on the target exactly, after exactly the frames it was given", "[effects][biquad]") {
    const BiquadCoefficients from = BiquadCoefficients::peaking(100.0, 18.0, 12.0, kRate);
    const BiquadCoefficients to = BiquadCoefficients::highShelf(9000.0, -7.3, kRate);
    for (const uint32_t frames : {1u, 2u, 7u, 32u, 64u, 480u}) {
        INFO(frames << " frames");
        Biquad filter;
        filter.set(from);
        filter.interpolateTo(to, frames);
        REQUIRE(filter.interpolating());
        std::vector<double> block(2 * static_cast<size_t>(frames), 0.25);
        if (frames > 1) {
            // One frame short of the end the filter is still on its way.
            filter.process(block.data(), frames - 1);
            REQUIRE(filter.interpolating());
            REQUIRE(asArray(filter.coefficients()) != asArray(to));
        }
        filter.process(block.data(), 1);
        REQUIRE_FALSE(filter.interpolating());
        REQUIRE(asArray(filter.coefficients()) == asArray(to));
        // And it stays there.
        filter.process(block.data(), frames);
        REQUIRE(asArray(filter.coefficients()) == asArray(to));
    }
    // Half way along a path of two frames the coefficients are half way.
    Biquad half;
    half.set(from);
    half.interpolateTo(to, 2);
    double stereo[2] = {0.0, 0.0};
    half.process(stereo, 1);
    REQUIRE(std::fabs(half.coefficients().a1 - 0.5 * (from.a1 + to.a1)) < 1e-12);
    REQUIRE(std::fabs(half.coefficients().b0 - 0.5 * (from.b0 + to.b0)) < 1e-12);
    // No frames is "at once".
    Biquad atOnce;
    atOnce.set(from);
    atOnce.interpolateTo(to, 0);
    REQUIRE_FALSE(atOnce.interpolating());
    REQUIRE(asArray(atOnce.coefficients()) == asArray(to));
}

TEST_CASE("a linear path of 64 steps between two stable filters keeps its poles inside the unit circle", "[effects][biquad]") {
    const std::vector<BiquadCoefficients> filters = extremes();
    for (const BiquadCoefficients& c : filters) REQUIRE(c.stable());
    double largestRadius = 0.0;
    for (size_t a = 0; a < filters.size(); ++a) {
        for (size_t b = 0; b < filters.size(); ++b) {
            if (a == b) continue;
            Biquad filter;
            filter.set(filters[a]);
            filter.interpolateTo(filters[b], 64);
            for (int step = 0; step < 64; ++step) {
                double stereo[2] = {0.0, 0.0};
                filter.process(stereo, 1);
                INFO("from " << a << " to " << b << ", step " << step);
                REQUIRE(filter.coefficients().stable());
                REQUIRE(filter.coefficients().poleRadius() < 1.0);
                largestRadius = std::max(largestRadius, filter.coefficients().poleRadius());
            }
            REQUIRE(asArray(filter.coefficients()) == asArray(filters[b]));
        }
    }
    REQUIRE(largestRadius < 1.0);
}

TEST_CASE("the pole radius is that of the denominator's roots", "[effects][biquad]") {
    BiquadCoefficients complexPair;  // poles at 0.9·e^(±j·0.5)
    complexPair.a1 = -2.0 * 0.9 * std::cos(0.5);
    complexPair.a2 = 0.81;
    REQUIRE(std::fabs(complexPair.poleRadius() - 0.9) < 1e-12);
    BiquadCoefficients realPair;  // poles at 0.5 and -0.8
    realPair.a1 = 0.3;
    realPair.a2 = -0.4;
    REQUIRE(std::fabs(realPair.poleRadius() - 0.8) < 1e-12);
    BiquadCoefficients outside;  // poles at 1.1 and 0.2
    outside.a1 = -1.3;
    outside.a2 = 0.22;
    REQUIRE_FALSE(outside.stable());
    REQUIRE(outside.poleRadius() > 1.0);
}

TEST_CASE("noise through a filter swept between the extremes stays finite and bounded", "[effects][biquad]") {
    const std::vector<BiquadCoefficients> filters = extremes();
    Biquad filter;
    filter.set(filters[0]);
    Noise noise{2026};
    double peak = 0.0;
    size_t next = 1;
    for (int period = 0; period < 4000; ++period) {
        // A new target every 32 frames, as an effect's control clock gives it, before the last path has ended or after.
        filter.interpolateTo(filters[next], (period % 3 == 0) ? 64 : 32);
        next = (next * 7 + 3) % filters.size();
        double block[64];
        for (double& sample : block) sample = noise.next();
        filter.process(block, 32);
        for (const double sample : block) {
            REQUIRE(std::isfinite(sample));
            peak = std::max(peak, std::fabs(sample));
        }
    }
    // +18 dB is a factor of 8; a sweep adds its own transients. Nothing here may run away.
    REQUIRE(peak < 400.0);
}
