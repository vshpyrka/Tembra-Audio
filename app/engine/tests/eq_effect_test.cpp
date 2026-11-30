// The parametric equaliser (feature 013, T015; contracts/effect-dsp.md "Parametric EQ"; SC-003): the swept-sine response
// of every fixture case, the bit-exact flat equaliser, band switches and type changes without a step, the two sections
// of a 24 dB/oct cut.
//
// The sweep is stepped: one steady sine per third-octave frequency, rendered through the effect in blocks, measured
// after the filters have settled by correlating whole cycles of the output with the sine and its cosine. Expected
// levels are the oracle's (fixtures/effect_fixtures.h); where a test needs a level the fixtures do not hold it
// evaluates the transfer function with complex arithmetic (biquad_test says why).
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <complex>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

#include "effects/biquad.h"
#include "effects/effect_kinds.h"
#include "effects/eq_effect.h"
#include "fixtures/effect_fixtures.h"

using tembra::fx::BiquadCoefficients;
using tembra::fx::EqEffect;
using tembra::fx::kMaxParams;
namespace fixtures = tembra::fixtures;
namespace eq = tembra::fx::eq;

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kRate = fixtures::kEffectSampleRate;

using Settings = std::array<float, kMaxParams>;

/** A new equaliser's settings: flat, every band on (FR-024). */
Settings defaults() {
    Settings values{};
    for (uint32_t i = 0; i < kMaxParams; ++i) values[i] = tembra::fx::paramRange(TEMBRA_EFFECT_EQ, i).fallback;
    return values;
}

/** [values] with band [band] (0..3) set whole. */
Settings withBand(Settings values, uint32_t band, bool on, uint32_t type, float hz, float gainDb = 0.0f, float width = 1.0f,
                  uint32_t slope = eq::kDb12) {
    float* at = values.data() + eq::kPerBand * band;
    at[eq::kOn] = on ? 1.0f : 0.0f;
    at[eq::kType] = static_cast<float>(type);
    at[eq::kFrequencyHz] = hz;
    at[eq::kGainDb] = gainDb;
    at[eq::kWidth] = width;
    at[eq::kSlope] = static_cast<float>(slope);
    return values;
}

Settings fromFixture(const std::array<float, 24>& fixture) {
    Settings values{};
    std::copy(fixture.begin(), fixture.end(), values.begin());
    return values;
}

/** Deterministic noise in -1..1. */
struct Noise {
    uint32_t state;
    float next() {
        state = state * 1664525u + 1013904223u;
        return static_cast<float>(static_cast<double>(state >> 8) / static_cast<double>(1u << 23) - 1.0);
    }
};

std::vector<float> stereoNoise(size_t frames, uint32_t seed, float scale = 0.5f) {
    Noise noise{seed};
    std::vector<float> out(2 * frames);
    for (float& sample : out) sample = scale * noise.next();
    return out;
}

/** [amplitude]·sin on the left and half of it, turned over, on the right. */
std::vector<float> stereoSine(size_t frames, double hz, double amplitude, double rate = kRate) {
    std::vector<float> out(2 * frames);
    for (size_t i = 0; i < frames; ++i) {
        const double sample = amplitude * std::sin(2.0 * kPi * hz * static_cast<double>(i) / rate);
        out[2 * i] = static_cast<float>(sample);
        out[2 * i + 1] = static_cast<float>(-0.5 * sample);
    }
    return out;
}

/** Processes [stereo] in place in blocks of [block] frames. */
void render(EqEffect& effect, std::vector<float>& stereo, uint32_t block, size_t fromFrame = 0) {
    const size_t frames = stereo.size() / 2;
    for (size_t at = fromFrame; at < frames;) {
        const uint32_t n = static_cast<uint32_t>(std::min<size_t>(block, frames - at));
        effect.process(stereo.data() + 2 * at, n);
        at += n;
    }
}

/** The largest difference between one sample and the next on the left side, from frame [from] to frame [to]. */
double largestStep(const std::vector<float>& stereo, size_t from, size_t to) {
    double largest = 0.0;
    for (size_t i = std::max<size_t>(from, 1); i < to; ++i) {
        largest = std::max(largest, std::fabs(static_cast<double>(stereo[2 * i]) - static_cast<double>(stereo[2 * (i - 1)])));
    }
    return largest;
}

struct Level {
    double leftDb;
    double rightDb;
};

/**
 * One step of the sweep: a sine of [hz] through [effect] (which keeps whatever rang before, as a sweep does), 0.75 s
 * for the filters to settle and then whole cycles (one second, two where the frequency has a half) correlated with the
 * sine and its cosine. The level is the output's amplitude at [hz] against the input's, per side.
 */
Level measure(EqEffect& effect, double hz, double rate = kRate) {
    const double amplitude = 0.1;
    const size_t settle = static_cast<size_t>(0.75 * rate);
    const size_t window = static_cast<size_t>((hz == std::floor(hz) ? 1.0 : 2.0) * rate);
    const double w = 2.0 * kPi * hz / rate;
    const double stepCos = std::cos(w);
    const double stepSin = std::sin(w);
    double c = 1.0, s = 0.0;  // cos and sin of the running phase, turned one step per frame
    double inPhase[2] = {0.0, 0.0};
    double quadrature[2] = {0.0, 0.0};
    constexpr uint32_t kBlock = 512;
    float block[2 * kBlock];
    double sines[kBlock];
    double cosines[kBlock];
    for (size_t at = 0; at < settle + window;) {
        const uint32_t n = static_cast<uint32_t>(std::min<size_t>(kBlock, settle + window - at));
        for (uint32_t i = 0; i < n; ++i) {
            sines[i] = s;
            cosines[i] = c;
            block[2 * i] = static_cast<float>(amplitude * s);
            block[2 * i + 1] = static_cast<float>(-0.5 * amplitude * s);
            const double nextC = c * stepCos - s * stepSin;
            s = s * stepCos + c * stepSin;
            c = nextC;
        }
        effect.process(block, n);
        for (uint32_t i = 0; i < n; ++i) {
            if (at + i < settle) continue;
            for (int side = 0; side < 2; ++side) {
                inPhase[side] += static_cast<double>(block[2 * i + side]) * sines[i];
                quadrature[side] += static_cast<double>(block[2 * i + side]) * cosines[i];
            }
        }
        at += n;
    }
    const double scale = 2.0 / static_cast<double>(window);
    const double left = scale * std::hypot(inPhase[0], quadrature[0]);
    const double right = scale * std::hypot(inPhase[1], quadrature[1]);
    return {20.0 * std::log10(std::max(left / amplitude, 1e-9)), 20.0 * std::log10(std::max(right / (0.5 * amplitude), 1e-9))};
}

/** The level of [count] sections in series at [hz] for [rate], from the transfer function itself. */
double levelDb(const BiquadCoefficients* sections, uint32_t count, double hz, double rate) {
    const std::complex<double> z1 = std::polar(1.0, -2.0 * kPi * hz / rate);
    const std::complex<double> z2 = z1 * z1;
    double power = 1.0;
    for (uint32_t i = 0; i < count; ++i) {
        const BiquadCoefficients& c = sections[i];
        power *= std::norm((c.b0 + c.b1 * z1 + c.b2 * z2) / (1.0 + c.a1 * z1 + c.a2 * z2));
    }
    return 10.0 * std::log10(std::max(power, 1e-12));
}

bool sameBits(const std::vector<float>& a, const std::vector<float>& b, size_t fromFrame = 0) {
    return a.size() == b.size() &&
           std::memcmp(a.data() + 2 * fromFrame, b.data() + 2 * fromFrame, (a.size() - 2 * fromFrame) * sizeof(float)) == 0;
}

}  // namespace

TEST_CASE("an equaliser is the equaliser kind and adds no latency", "[effects][eq]") {
    EqEffect effect;
    REQUIRE(effect.kind() == TEMBRA_EFFECT_EQ);
    REQUIRE(effect.latencyFrames() == 0);
    float reduction = 1.0f, input = 1.0f;
    REQUIRE_FALSE(effect.readings(reduction, input));
}

TEST_CASE("the swept-sine response of every equaliser fixture is within 0.5 dB at the 31 frequencies", "[effects][eq]") {
    double worst = 0.0;
    std::string worstCase;
    for (const fixtures::EqCase& expected : fixtures::kEqCases) {
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(fromFixture(expected.values).data());
        for (size_t f = 0; f < fixtures::kThirdOctaveHz.size(); ++f) {
            const double hz = fixtures::kThirdOctaveHz[f];
            const Level actual = measure(effect, hz);
            INFO(std::string(expected.name) << " at " << hz << " Hz: " << actual.leftDb << " dB against " << expected.levelDb[f]);
            const double error = std::fabs(actual.leftDb - expected.levelDb[f]);
            if (error > worst) {
                worst = error;
                worstCase = std::string(expected.name) + " at " + std::to_string(static_cast<int>(hz)) + " Hz";
            }
            REQUIRE(error <= 0.5);
            // Both sides pass the same filters.
            REQUIRE(std::fabs(actual.rightDb - actual.leftDb) <= 0.01);
        }
    }
    WARN("equaliser sweep against the oracle, worst of 19 cases x 31 frequencies: " << worst << " dB (" << worstCase << ")");
}

TEST_CASE("the response follows the transport's rate", "[effects][eq]") {
    // The fixtures are for 48 kHz; at 44.1 kHz the same settings must give the cookbook's filters for 44.1 kHz.
    const double rate = 44100.0;
    const Settings values = withBand(withBand(defaults(), 1, true, eq::kBell, 1000.0f, 9.0f, 2.0f), 3, true, eq::kHighCut,
                                     8000.0f, 0.0f, 1.0f, eq::kDb24);
    EqEffect effect;
    effect.prepare(rate);
    effect.apply(values.data());
    BiquadCoefficients sections[3];
    sections[0] = BiquadCoefficients::peaking(1000.0, 9.0, 2.0, rate);
    sections[1] = BiquadCoefficients::lowPass(8000.0, tembra::fx::kCutQ24dB[0], rate);
    sections[2] = BiquadCoefficients::lowPass(8000.0, tembra::fx::kCutQ24dB[1], rate);
    for (const double hz : {100.0, 1000.0, 4000.0, 8000.0, 12000.0}) {
        INFO(hz << " Hz");
        REQUIRE(std::fabs(measure(effect, hz, rate).leftDb - levelDb(sections, 3, hz, rate)) <= 0.1);
    }
}

TEST_CASE("a flat equaliser passes its input bit for bit", "[effects][eq]") {
    const std::vector<float> input = stereoNoise(20000, 3);

    SECTION("before any settings arrive") {
        EqEffect effect;
        effect.prepare(kRate);
        std::vector<float> output = input;
        render(effect, output, 97);
        REQUIRE(sameBits(output, input));
        REQUIRE(effect.ringSeconds() == 0.0);
    }
    SECTION("at a new equaliser's settings: every band on at 0 dB") {
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(defaults().data());
        std::vector<float> output = input;
        render(effect, output, 256);
        REQUIRE(sameBits(output, input));
        REQUIRE(effect.ringSeconds() == 0.0);
    }
    SECTION("with every band off, whatever its gain") {
        for (const fixtures::EqCase& fixture : fixtures::kEqCases) {
            if (fixture.name != "Every band off") continue;
            EqEffect effect;
            effect.prepare(kRate);
            effect.apply(fromFixture(fixture.values).data());
            std::vector<float> output = input;
            render(effect, output, 1);
            REQUIRE(sameBits(output, input));
        }
    }
    SECTION("with a band at 0 dB beside a band that is off") {
        Settings values = withBand(defaults(), 0, false, eq::kLowCut, 200.0f, 0.0f, 1.0f, eq::kDb24);
        values = withBand(values, 2, false, eq::kNotch, 1000.0f, 0.0f, 12.0f);
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(values.data());
        std::vector<float> output = input;
        render(effect, output, 4096);
        REQUIRE(sameBits(output, input));
    }
    SECTION("again once it has been made flat while it sounded") {
        // Boosted, cut and notched, then flat: 100 ms later (the smoothers landed, the fades ended) nothing is touched.
        Settings shaped = withBand(defaults(), 0, true, eq::kLowShelf, 120.0f, 9.0f);
        shaped = withBand(shaped, 1, true, eq::kBell, 700.0f, -8.0f, 4.0f);
        shaped = withBand(shaped, 2, true, eq::kNotch, 3000.0f, 0.0f, 2.0f);
        shaped = withBand(shaped, 3, true, eq::kHighCut, 9000.0f, 0.0f, 1.0f, eq::kDb24);
        Settings flat = withBand(defaults(), 2, false, eq::kNotch, 3000.0f, 0.0f, 2.0f);
        flat = withBand(flat, 3, false, eq::kHighCut, 9000.0f, 0.0f, 1.0f, eq::kDb24);
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(shaped.data());
        std::vector<float> output = input;
        const size_t change = 9600;
        effect.process(output.data(), static_cast<uint32_t>(change));
        REQUIRE_FALSE(sameBits(output, input));
        effect.apply(flat.data());
        render(effect, output, 128, change);
        REQUIRE(sameBits(output, input, change + 4800));
        REQUIRE(effect.ringSeconds() == 0.0);
    }
}

TEST_CASE("the first settings after prepare and after reset are taken at once", "[effects][eq]") {
    const Settings values = withBand(withBand(defaults(), 1, true, eq::kBell, 500.0f, 12.0f, 3.0f), 0, true, eq::kLowCut,
                                     150.0f, 0.0f, 1.0f, eq::kDb24);
    // The same filters, run here: the Low cut's two sections, then the Bell.
    const auto reference = [](const std::vector<float>& input) {
        tembra::fx::Biquad chain[3];
        chain[0].set(BiquadCoefficients::highPass(150.0, tembra::fx::kCutQ24dB[0], kRate));
        chain[1].set(BiquadCoefficients::highPass(150.0, tembra::fx::kCutQ24dB[1], kRate));
        chain[2].set(BiquadCoefficients::peaking(500.0, 12.0, 3.0, kRate));
        std::vector<float> out(input.size());
        for (size_t i = 0; i < input.size() / 2; ++i) {
            double frame[2] = {input[2 * i], input[2 * i + 1]};
            for (tembra::fx::Biquad& section : chain) section.process(frame, 1);
            out[2 * i] = static_cast<float>(frame[0]);
            out[2 * i + 1] = static_cast<float>(frame[1]);
        }
        return out;
    };
    const std::vector<float> input = stereoNoise(2000, 5);
    const std::vector<float> expected = reference(input);

    EqEffect effect;
    effect.prepare(kRate);
    effect.apply(values.data());
    std::vector<float> output = input;
    render(effect, output, 100);
    for (size_t i = 0; i < output.size(); ++i) REQUIRE(std::fabs(output[i] - expected[i]) < 1e-6);

    // reset() forgets the sound and keeps the settings: silence gives exact silence, and the same sound the same output.
    effect.reset();
    std::vector<float> silent(512, 0.0f);
    render(effect, silent, 64);
    for (const float sample : silent) REQUIRE(sample == 0.0f);
    effect.reset();
    output = input;
    render(effect, output, 100);
    for (size_t i = 0; i < output.size(); ++i) REQUIRE(std::fabs(output[i] - expected[i]) < 1e-6);

    // And settings that arrive first after a reset are not faded in either.
    effect.reset();
    effect.apply(defaults().data());
    output = input;
    render(effect, output, 100);
    REQUIRE(sameBits(output, input));
}

TEST_CASE("cutting the blocks anywhere changes no sample", "[effects][eq]") {
    const std::vector<float> input = stereoNoise(12000, 9);
    Settings first = withBand(defaults(), 1, true, eq::kBell, 800.0f, 9.0f, 2.0f);
    Settings second = withBand(first, 1, true, eq::kNotch, 2400.0f, 0.0f, 5.0f);
    second = withBand(second, 3, true, eq::kHighShelf, 6000.0f, -10.0f);
    Settings third = withBand(second, 0, true, eq::kLowCut, 90.0f, 0.0f, 1.0f, eq::kDb24);
    third = withBand(third, 3, false, eq::kHighShelf, 6000.0f, -10.0f);
    const auto renderWith = [&](uint32_t block) {
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(first.data());
        std::vector<float> output = input;
        // The settings change at frames 4096 and 8192: every block size below divides both.
        for (size_t at = 0; at < input.size() / 2;) {
            if (at == 4096) effect.apply(second.data());
            if (at == 8192) effect.apply(third.data());
            const size_t until = at < 4096 ? 4096 : at < 8192 ? 8192 : input.size() / 2;
            const uint32_t n = static_cast<uint32_t>(std::min<size_t>(block, until - at));
            effect.process(output.data() + 2 * at, n);
            at += n;
        }
        return output;
    };
    const std::vector<float> whole = renderWith(4096);
    for (const uint32_t block : {1u, 7u, 32u, 33u, 480u, 1000u}) {
        INFO("blocks of " << block);
        REQUIRE(sameBits(renderWith(block), whole));
    }
}

TEST_CASE("a band switch and a type change add no step above the input's own", "[effects][eq]") {
    // A 1 kHz sine at half scale, and bands that only take level away, so that the output's own steps stay under the
    // input's and anything above them is the change's doing. Changes land at every phase of the wave.
    const size_t frames = 48000;
    const std::vector<float> input = stereoSine(frames, 1000.0, 0.5);
    const double inputStep = largestStep(input, 0, frames);

    struct Change {
        const char* name;
        Settings from;
        Settings to;
    };
    const Settings flat = defaults();
    const Settings bell = withBand(flat, 1, true, eq::kBell, 1000.0f, -12.0f, 1.0f);
    const std::vector<Change> changes{
        {"a Bell switched on and off", withBand(flat, 1, false, eq::kBell, 1000.0f, -12.0f, 1.0f), bell},
        {"a Bell to a Notch", bell, withBand(flat, 1, true, eq::kNotch, 1000.0f, 0.0f, 1.0f)},
        {"a Bell to a High cut", bell, withBand(flat, 1, true, eq::kHighCut, 700.0f, 0.0f, 1.0f, eq::kDb12)},
        {"a High shelf to a Low cut", withBand(flat, 3, true, eq::kHighShelf, 400.0f, -9.0f),
         withBand(flat, 3, true, eq::kLowCut, 2000.0f, 0.0f, 1.0f, eq::kDb12)},
        {"a Low cut from 12 to 24 dB/oct", withBand(flat, 0, true, eq::kLowCut, 2000.0f, 0.0f, 1.0f, eq::kDb12),
         withBand(flat, 0, true, eq::kLowCut, 2000.0f, 0.0f, 1.0f, eq::kDb24)},
        {"a Bell at -12 dB set to 0 dB and back", bell, withBand(flat, 1, true, eq::kBell, 1000.0f, 0.0f, 1.0f)},
    };
    double worst = -1.0;
    for (const Change& change : changes) {
        INFO(change.name);
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(change.from.data());
        std::vector<float> output = input;
        // Back and forth every 1 237 frames (25.8 ms: each fade has ended; the period shares no factor with the wave's
        // 48 frames, so the changes scan its phases).
        bool atTo = false;
        size_t nextChange = 2400;
        for (size_t at = 0; at < frames;) {
            if (at >= nextChange) {
                atTo = !atTo;
                effect.apply((atTo ? change.to : change.from).data());
                nextChange += 1237;
            }
            const uint32_t n = static_cast<uint32_t>(std::min<size_t>(61, frames - at));
            effect.process(output.data() + 2 * at, n);
            at += n;
        }
        // The change is heard (the test would pass for an effect that ignored it).
        REQUIRE_FALSE(sameBits(output, input));
        const double step = largestStep(output, 0, frames);
        worst = std::max(worst, step - inputStep);
        REQUIRE(step <= inputStep + 1e-3);
    }
    WARN("equaliser switch and type changes: the output's largest step less the input's own (" << inputStep << "), worst of "
         << changes.size() << ": " << worst << " (bound +1e-3)");

    SECTION("changes that arrive faster than a fade are still without a step") {
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(changes[0].from.data());
        std::vector<float> output = input;
        const Settings notch = withBand(flat, 1, true, eq::kNotch, 1000.0f, 0.0f, 1.0f);
        const Settings* cycle[4] = {&bell, &notch, &changes[0].from, &changes[2].to};
        size_t turn = 0;
        for (size_t at = 0; at < frames;) {
            if (at % 150 == 0) effect.apply(cycle[turn++ % 4]->data());  // every 3.1 ms
            const uint32_t n = static_cast<uint32_t>(std::min<size_t>(50, frames - at));
            effect.process(output.data() + 2 * at, n);
            at += n;
        }
        REQUIRE(largestStep(output, 0, frames) <= inputStep + 1e-3);
    }
}

TEST_CASE("a change of a band's gain, frequency or width is smoothed and heard within 20 ms", "[effects][eq]") {
    const size_t frames = 24000;
    const std::vector<float> input = stereoSine(frames, 1000.0, 0.5);
    const double inputStep = largestStep(input, 0, frames);
    const auto amplitude = [](const std::vector<float>& stereo, size_t from) {
        double peak = 0.0;
        for (size_t i = from; i < from + 96; ++i) peak = std::max(peak, std::fabs(static_cast<double>(stereo[2 * i])));
        return peak;
    };

    SECTION("gain: -12 dB to -3 dB at the wave's frequency") {
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(withBand(defaults(), 1, true, eq::kBell, 1000.0f, -12.0f, 1.0f).data());
        std::vector<float> output = input;
        const size_t change = 9600 + 12;  // at a peak of the wave
        effect.process(output.data(), static_cast<uint32_t>(change));
        effect.apply(withBand(defaults(), 1, true, eq::kBell, 1000.0f, -3.0f, 1.0f).data());
        render(effect, output, 64, change);
        const double before = 0.5 * std::pow(10.0, -12.0 / 20.0);
        const double after = 0.5 * std::pow(10.0, -3.0 / 20.0);
        REQUIRE(std::fabs(amplitude(output, change - 200) - before) < 0.005);
        // Not at once, and no step on the way.
        REQUIRE(amplitude(output, change) < before + 0.3 * (after - before));
        REQUIRE(largestStep(output, 0, frames) <= inputStep + 1e-3);
        // Within 20 ms most of the way, and there in the end.
        REQUIRE(amplitude(output, change + 960) > before + 0.9 * (after - before));
        REQUIRE(std::fabs(amplitude(output, change + 9600) - after) < 0.005);
    }
    SECTION("frequency and width: a narrow cut swept across the wave") {
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(withBand(defaults(), 2, true, eq::kBell, 300.0f, -15.0f, 6.0f).data());
        std::vector<float> output = input;
        for (size_t at = 0; at < frames;) {
            // A new frequency and width every 64 frames: 300 Hz to 3 kHz and back in a quarter of a second.
            const double phase = static_cast<double>(at) / 6000.0;
            const float hz = static_cast<float>(300.0 * std::pow(10.0, 0.5 - 0.5 * std::cos(kPi * phase)));
            const float width = static_cast<float>(3.0 + 2.5 * std::sin(kPi * phase));
            effect.apply(withBand(defaults(), 2, true, eq::kBell, hz, -15.0f, width).data());
            const uint32_t n = static_cast<uint32_t>(std::min<size_t>(64, frames - at));
            effect.process(output.data() + 2 * at, n);
            at += n;
        }
        for (const float sample : output) REQUIRE(std::isfinite(sample));
        REQUIRE(largestStep(output, 0, frames) <= inputStep + 1e-3);
        // The cut passed over the wave: somewhere it took most of it away.
        double quietest = 1.0;
        for (size_t from = 0; from + 96 < frames; from += 96) quietest = std::min(quietest, amplitude(output, from));
        REQUIRE(quietest < 0.5 * std::pow(10.0, -12.0 / 20.0));
    }
    SECTION("frequency: a Low cut thrown across the sound does not snap") {
        // A 100 Hz wave under a Low cut that jumps between 20 Hz and 2 kHz. The corner moves along its logarithm, an
        // equal interval in equal time, so the wave is taken away and given back over milliseconds. Moved in hertz
        // the corner would cross nearly four of its six and a half octaves in the first control period and the wave
        // would be gone within a millisecond: measured 2.4 times the input's own steepest step, against 1.13 here.
        // A moving filter turns the phase as well as the level, so the bound is one and a half times the input's own.
        const std::vector<float> low = stereoSine(frames, 100.0, 0.5);
        const double lowStep = largestStep(low, 0, frames);
        const Settings open = withBand(defaults(), 0, true, eq::kLowCut, 20.0f);
        const Settings closed = withBand(defaults(), 0, true, eq::kLowCut, 2000.0f);
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(open.data());
        std::vector<float> output = low;
        bool isClosed = false;
        size_t nextChange = 2400;
        for (size_t at = 0; at < frames;) {
            if (at >= nextChange) {
                isClosed = !isClosed;
                effect.apply((isClosed ? closed : open).data());
                nextChange += 2417;  // 50 ms: each move has ended; the changes scan the wave's phases
            }
            const uint32_t n = static_cast<uint32_t>(std::min<size_t>(61, frames - at));
            effect.process(output.data() + 2 * at, n);
            at += n;
        }
        const double step = largestStep(output, 0, frames);
        WARN("equaliser, a Low cut thrown across a 100 Hz wave: the largest step is " << step / lowStep << " times the input's own");
        REQUIRE(step <= 1.5 * lowStep);
    }
}

TEST_CASE("a 24 dB/oct cut runs two sections, Q 0.5412 and 1.3066", "[effects][eq]") {
    BiquadCoefficients pair[2] = {BiquadCoefficients::highPass(1000.0, 0.5412, kRate),
                                  BiquadCoefficients::highPass(1000.0, 1.3066, kRate)};
    const BiquadCoefficients single = BiquadCoefficients::highPass(1000.0, 0.7071, kRate);

    EqEffect steep;
    steep.prepare(kRate);
    steep.apply(withBand(defaults(), 0, true, eq::kLowCut, 1000.0f, 0.0f, 1.0f, eq::kDb24).data());
    EqEffect gentle;
    gentle.prepare(kRate);
    gentle.apply(withBand(defaults(), 0, true, eq::kLowCut, 1000.0f, 0.0f, 1.0f, eq::kDb12).data());

    for (const double hz : {250.0, 500.0, 700.0, 900.0, 1000.0, 1100.0, 1400.0, 2000.0}) {
        INFO(hz << " Hz");
        REQUIRE(std::fabs(measure(steep, hz).leftDb - levelDb(pair, 2, hz, kRate)) <= 0.05);
        REQUIRE(std::fabs(measure(gentle, hz).leftDb - levelDb(&single, 1, hz, kRate)) <= 0.05);
    }
    // 3 dB down at the corner either way; an octave into the cut 24 dB against 12.
    REQUIRE(std::fabs(measure(steep, 1000.0).leftDb - -3.01) < 0.1);
    REQUIRE(std::fabs(measure(steep, 500.0).leftDb - -24.1) < 0.3);
    REQUIRE(std::fabs(measure(gentle, 500.0).leftDb - -12.3) < 0.3);

    // The same for the High cut, from the fixture that has both slopes at 5 kHz and 200 Hz.
    BiquadCoefficients high[2] = {BiquadCoefficients::lowPass(3000.0, 0.5412, kRate),
                                  BiquadCoefficients::lowPass(3000.0, 1.3066, kRate)};
    EqEffect cut;
    cut.prepare(kRate);
    cut.apply(withBand(defaults(), 3, true, eq::kHighCut, 3000.0f, 0.0f, 1.0f, eq::kDb24).data());
    for (const double hz : {1500.0, 3000.0, 6000.0}) {
        INFO(hz << " Hz");
        REQUIRE(std::fabs(measure(cut, hz).leftDb - levelDb(high, 2, hz, kRate)) <= 0.05);
    }
}

TEST_CASE("an equaliser's ring is its filters' own, and the sound has died away within it", "[effects][eq]") {
    const auto ringOf = [](const Settings& values) {
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(values.data());
        return effect.ringSeconds();
    };
    // A wide band rings for milliseconds, a narrow low boost for seconds; a band that is off for nothing.
    const Settings wide = withBand(defaults(), 1, true, eq::kBell, 1000.0f, 6.0f, 1.0f);
    const Settings narrow = withBand(defaults(), 1, true, eq::kBell, 100.0f, 18.0f, 12.0f);
    REQUIRE(ringOf(defaults()) == 0.0);
    REQUIRE(ringOf(wide) > 0.0);
    REQUIRE(ringOf(wide) < 0.02);
    REQUIRE(ringOf(narrow) > 0.3);
    REQUIRE(ringOf(narrow) < 2.0);
    REQUIRE(ringOf(withBand(narrow, 1, false, eq::kBell, 100.0f, 18.0f, 12.0f)) == 0.0);

    for (const Settings& values : {wide, narrow, withBand(narrow, 0, true, eq::kLowCut, 40.0f, 0.0f, 1.0f, eq::kDb24)}) {
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(values.data());
        std::vector<float> sound = stereoNoise(24000, 21);
        render(effect, sound, 256);
        double loudest = 0.0;
        for (const float sample : sound) loudest = std::max(loudest, std::fabs(static_cast<double>(sample)));
        // Silence for the ring's time, then one more block: 60 dB down.
        std::vector<float> silence(2 * (static_cast<size_t>(effect.ringSeconds() * kRate) + 1), 0.0f);
        render(effect, silence, 256);
        std::vector<float> after(2 * 256, 0.0f);
        render(effect, after, 256);
        double left = 0.0;
        for (const float sample : after) left = std::max(left, std::fabs(static_cast<double>(sample)));
        INFO("ring " << effect.ringSeconds() << " s");
        REQUIRE(left < 1e-3 * loudest);
    }
}

TEST_CASE("a band above half the rate is held under it", "[effects][eq]") {
    // 20 kHz bands on a 32 kHz transport: the filters stay stable and the sound finite.
    Settings values = withBand(defaults(), 0, true, eq::kBell, 20000.0f, 18.0f, 12.0f);
    values = withBand(values, 1, true, eq::kHighCut, 20000.0f, 0.0f, 1.0f, eq::kDb24);
    values = withBand(values, 2, true, eq::kHighShelf, 20000.0f, 18.0f);
    values = withBand(values, 3, true, eq::kNotch, 20000.0f, 0.0f, 12.0f);
    EqEffect effect;
    effect.prepare(32000.0);
    effect.apply(values.data());
    std::vector<float> sound = stereoNoise(32000, 33);
    render(effect, sound, 512);
    for (const float sample : sound) {
        REQUIRE(std::isfinite(sample));
        REQUIRE(std::fabs(sample) < 64.0f);
    }
}

TEST_CASE("every equaliser preset renders a finite sound, no sample above 4.0", "[effects][eq]") {
    // The oracle's preset table (FR-061) drives one render each: a second of noise at full scale.
    const std::vector<float> noise = stereoNoise(48000, 77, 1.0f);
    for (const auto& preset : fixtures::kEqPresets) {
        INFO(std::string(preset.name));
        EqEffect effect;
        effect.prepare(kRate);
        effect.apply(fromFixture(preset.values).data());
        std::vector<float> output = noise;
        render(effect, output, 256);
        for (const float sample : output) {
            REQUIRE(std::isfinite(sample));
            REQUIRE(std::fabs(sample) <= 4.0f);
        }
    }
    // The first of them is what a new equaliser is.
    REQUIRE(fromFixture(fixtures::kEqPresets[0].values) == defaults());
}
