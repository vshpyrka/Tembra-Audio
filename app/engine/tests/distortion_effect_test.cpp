// The distortion (feature 013, T017; contracts/effect-dsp.md "Distortion"; FR-023, SC-003, SC-006): the transfer curve
// against the oracle for the three characters, the level held at -12 dB, drive 0 and mix 0 as a delay of L frames, no DC.
// The oversampler it stands on (T047) is tested here too: its round trip is a delay of exactly L frames.
//
// Two places where this file reads the task's wording with care:
//  - T017 asks that a -12 dB sine "keeps its positive peak within 0.5 dB". Tube's curve is lopsided (its upper ceiling
//    is 30 % lower than its lower one), so its positive peak cannot stay; the contract as amended on 2026-11-15 says
//    the tone keeps its PEAK-TO-PEAK, and that is what is asserted for every character, with the level inside
//    -0.6...+2.6 dB. Tape and Clip are even, so their positive peak is asserted as well.
//  - Tube has a DC blocker (a 20 Hz high-pass on what the shaper adds), and a ramp slow enough to read a curve from
//    is slow enough for the blocker to take most of it away: no slow ramp can show Tube's curve as it is. The ramp
//    test therefore undoes the blocker in the measurement, with the inverse of a first-order 20 Hz high-pass run over
//    the 0.11 s the ramp lasts, and compares what the shaper made. Tape and Clip are compared as they come out.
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
#include "effects/distortion_effect.h"
#include "effects/effect_kinds.h"
#include "effects/oversampler.h"
#include "fixtures/effect_fixtures.h"

using tembra::fx::DistortionEffect;
using tembra::fx::kMaxParams;
using tembra::fx::Oversampler;
namespace fixtures = tembra::fixtures;
namespace distortion = tembra::fx::distortion;

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kRate = fixtures::kEffectSampleRate;
constexpr uint32_t kL = Oversampler::kLatencyFrames;

using Settings = std::array<float, kMaxParams>;

Settings settings(uint32_t character, float drive, float toneHz = 20000.0f, float mix = 1.0f, float outputDb = 0.0f) {
    Settings values{};
    values[distortion::kCharacter] = static_cast<float>(character);
    values[distortion::kDrive] = drive;
    values[distortion::kToneHz] = toneHz;
    values[distortion::kMix] = mix;
    values[distortion::kOutputDb] = outputDb;
    return values;
}

Settings fromFixture(const std::array<float, 5>& fixture) {
    Settings values{};
    std::copy(fixture.begin(), fixture.end(), values.begin());
    return values;
}

const fixtures::DistortionCase& fixtureNamed(const std::string& name) {
    for (const fixtures::DistortionCase& candidate : fixtures::kDistortionCases) {
        if (candidate.name == name) return candidate;
    }
    FAIL("no distortion fixture named " << name);
    return fixtures::kDistortionCases[0];
}

const char* nameOf(uint32_t character) {
    return character == distortion::kTube ? "Tube" : character == distortion::kTape ? "Tape" : "Clip";
}

/** Deterministic noise in -1..1. */
struct Noise {
    uint32_t state;
    float next() {
        state = state * 1664525u + 1013904223u;
        return static_cast<float>(static_cast<double>(state >> 8) / static_cast<double>(1u << 23) - 1.0);
    }
};

std::vector<float> stereoNoise(size_t frames, uint32_t seed, float scale) {
    Noise noise{seed};
    std::vector<float> out(2 * frames);
    for (float& sample : out) sample = scale * noise.next();
    return out;
}

/** [amplitude]·sin on both sides. */
std::vector<float> stereoSine(size_t frames, double hz, double amplitude, double rate = kRate) {
    std::vector<float> out(2 * frames);
    for (size_t i = 0; i < frames; ++i) {
        const float sample = static_cast<float>(amplitude * std::sin(2.0 * kPi * hz * static_cast<double>(i) / rate));
        out[2 * i] = sample;
        out[2 * i + 1] = sample;
    }
    return out;
}

void render(DistortionEffect& effect, std::vector<float>& stereo, uint32_t block, size_t fromFrame = 0) {
    const size_t frames = stereo.size() / 2;
    for (size_t at = fromFrame; at < frames;) {
        const uint32_t n = static_cast<uint32_t>(std::min<size_t>(block, frames - at));
        effect.process(stereo.data() + 2 * at, n);
        at += n;
    }
}

/** True when [out] is [in] delayed by [delay] frames, bit for bit, with silence before it. */
bool isDelayed(const std::vector<float>& in, const std::vector<float>& out, uint32_t delay, size_t fromFrame = 0) {
    const size_t frames = in.size() / 2;
    for (size_t i = fromFrame; i < frames; ++i) {
        for (int side = 0; side < 2; ++side) {
            const float expected = i < delay ? 0.0f : in[2 * (i - delay) + side];
            if (std::memcmp(&out[2 * i + side], &expected, sizeof(float)) != 0) return false;
        }
    }
    return true;
}

double largestStep(const std::vector<float>& stereo, size_t from, size_t to) {
    double largest = 0.0;
    for (size_t i = std::max<size_t>(from, 1); i < to; ++i) {
        largest = std::max(largest, std::fabs(static_cast<double>(stereo[2 * i]) - static_cast<double>(stereo[2 * (i - 1)])));
    }
    return largest;
}

/** The amplitude of [hz] in the left side of [stereo] over [frames] frames from [from] (whole cycles: [hz] is whole and [frames] is a second). */
double amplitudeAt(const std::vector<float>& stereo, size_t from, size_t frames, double hz, double rate = kRate) {
    double inPhase = 0.0, quadrature = 0.0;
    for (size_t i = 0; i < frames; ++i) {
        const double phase = 2.0 * kPi * hz * static_cast<double>(i) / rate;
        inPhase += static_cast<double>(stereo[2 * (from + i)]) * std::sin(phase);
        quadrature += static_cast<double>(stereo[2 * (from + i)]) * std::cos(phase);
    }
    return 2.0 / static_cast<double>(frames) * std::hypot(inPhase, quadrature);
}

double decibels(double ratio) { return 20.0 * std::log10(std::max(ratio, 1e-12)); }

/**
 * The slow ramp of the 41 inputs: 10 ms from rest down to -1, then -1 to +1 in 100 ms (120 frames for each step of
 * 0.05, 0.0004 of full scale per frame), then 10 ms held. rampFrame(j) is the frame at which the input is the j-th of
 * the fixtures' inputs.
 */
constexpr size_t kRampLead = 480;
constexpr size_t kRampStep = 120;
constexpr size_t kRampFrames = kRampLead + 40 * kRampStep + 480;
size_t rampFrame(size_t j) { return kRampLead + kRampStep * j; }

std::vector<float> slowRamp() {
    std::vector<float> ramp(2 * kRampFrames);
    for (size_t i = 0; i < kRampFrames; ++i) {
        double sample;
        if (i < kRampLead) {
            sample = -static_cast<double>(i) / static_cast<double>(kRampLead);
        } else if (i <= rampFrame(40)) {
            sample = -1.0 + 0.05 * static_cast<double>(i - kRampLead) / static_cast<double>(kRampStep);
        } else {
            sample = 1.0;
        }
        ramp[2 * i] = static_cast<float>(sample);
        ramp[2 * i + 1] = static_cast<float>(sample);
    }
    return ramp;
}

/**
 * What the shaper made of the ramp at the 41 inputs: the output L frames after each input. For Tube the blocker is
 * undone first (see the file comment): the output less the delayed input is what the blocker let through of the
 * shaper's addition, and the inverse of a first-order high-pass at 20 Hz, y = (1 − a)·(d − dc), dc += a·(d − dc), run
 * from the effect's rest gives the addition d back.
 */
std::array<double, 41> readRamp(const std::vector<float>& in, const std::vector<float>& out, bool undoBlocker, double mix = 1.0,
                                double outputGain = 1.0) {
    std::vector<double> restored(kRampFrames);
    const double a = 1.0 - std::exp(-2.0 * kPi * 20.0 / kRate);
    double dc = 0.0;
    for (size_t i = 0; i < kRampFrames; ++i) {
        const double dry = i < kL ? 0.0 : static_cast<double>(in[2 * (i - kL)]);
        const double sample = static_cast<double>(out[2 * i]) / outputGain;
        if (!undoBlocker) {
            restored[i] = sample;
            continue;
        }
        const double passed = (sample - dry) / mix;  // what came through the blocker
        const double added = passed / (1.0 - a) + dc;
        dc += a * passed / (1.0 - a);
        restored[i] = dry + mix * added;
    }
    std::array<double, 41> read{};
    for (size_t j = 0; j < 41; ++j) read[j] = restored[rampFrame(j) + kL];
    return read;
}

}  // namespace

// --- The oversampler (T047) ------------------------------------------------------------------------------------------

TEST_CASE("the oversampler's round trip is late by a whole number of frames, at most 12", "[effects][distortion][oversampler]") {
    REQUIRE(Oversampler::kLatencyFrames <= 12);
    REQUIRE(Oversampler::kFactor == 4);
    // FR-052's quarter of a millisecond, at 48 kHz and at 44.1 kHz.
    REQUIRE(static_cast<double>(Oversampler::kLatencyFrames) / 48000.0 <= 0.00025);
    REQUIRE(static_cast<double>(Oversampler::kLatencyFrames) / 44100.0 <= 0.00025);

    // One frame at 1 among silence, up and straight down again: the answer is even about frame L (linear phase), adds
    // up to 1 (a slow signal comes back as it went in) and is largest at L.
    Oversampler oversampler;
    std::vector<double> answer(64);
    for (size_t i = 0; i < answer.size(); ++i) {
        double high[Oversampler::kFactor];
        oversampler.up(i == 0 ? 1.0 : 0.0, high);
        answer[i] = oversampler.down(high);
    }
    double sum = 0.0;
    size_t largest = 0;
    for (size_t i = 0; i < answer.size(); ++i) {
        sum += answer[i];
        if (std::fabs(answer[i]) > std::fabs(answer[largest])) largest = i;
    }
    REQUIRE(largest == kL);
    REQUIRE(std::fabs(sum - 1.0) < 1e-12);
    for (size_t offset = 1; offset <= kL; ++offset) {
        INFO("offset " << offset);
        REQUIRE(std::fabs(answer[kL - offset] - answer[kL + offset]) < 1e-12);
    }
    for (size_t i = 2 * kL + 1; i < answer.size(); ++i) REQUIRE(answer[i] == 0.0);
}

TEST_CASE("a steady value goes up as four of itself and comes down as itself", "[effects][distortion][oversampler]") {
    Oversampler oversampler;
    double high[Oversampler::kFactor];
    double low = 0.0;
    for (int i = 0; i < 64; ++i) {
        oversampler.up(0.37, high);
        low = oversampler.down(high);
    }
    for (const double sample : high) REQUIRE(std::fabs(sample - 0.37) < 1e-12);
    REQUIRE(std::fabs(low - 0.37) < 1e-12);

    oversampler.reset();
    for (int i = 0; i < 64; ++i) {
        oversampler.up(0.0, high);
        for (const double sample : high) REQUIRE(sample == 0.0);
        REQUIRE(oversampler.down(high) == 0.0);
    }
}

TEST_CASE("the oversampler passes the audible band and keeps what would fold into it out", "[effects][distortion][oversampler]") {
    // The round trip of a sine: level at the pitch itself, delayed by exactly L frames.
    for (const double hz : {100.0, 1000.0, 5000.0, 10000.0, 16000.0}) {
        INFO(hz << " Hz");
        Oversampler oversampler;
        const size_t frames = 48000 + 4800;
        std::vector<float> out(2 * frames);
        std::vector<float> in(2 * frames);
        for (size_t i = 0; i < frames; ++i) {
            const double sample = 0.5 * std::sin(2.0 * kPi * hz * static_cast<double>(i) / kRate);
            double high[Oversampler::kFactor];
            oversampler.up(sample, high);
            in[2 * i] = static_cast<float>(sample);
            out[2 * i] = static_cast<float>(oversampler.down(high));
        }
        REQUIRE(std::fabs(decibels(amplitudeAt(out, 4800, 48000, hz) / 0.5)) < 0.25);
        // Against the input L frames earlier nothing but the passband's ripple is left.
        double difference = 0.0;
        for (size_t i = 4800; i < frames; ++i) {
            difference = std::max(difference, std::fabs(static_cast<double>(out[2 * i]) - static_cast<double>(in[2 * (i - kL)])));
        }
        REQUIRE(difference < 0.5 * 0.03);
    }

    // Coming down: a tone above the audible band at the high rate, where the shaper's harmonics land, must not come
    // out as a tone inside it. 192 kHz carries up to 96 kHz; everything from 32 kHz up is at least 45 dB down.
    for (const double hz : {33000.0, 36000.0, 44000.0, 60000.0, 76000.0, 80000.0, 90000.0, 95000.0}) {
        INFO(hz << " Hz at the high rate");
        Oversampler oversampler;
        double peak = 0.0;
        for (size_t i = 0; i < 4800; ++i) {
            double high[Oversampler::kFactor];
            for (uint32_t j = 0; j < Oversampler::kFactor; ++j) {
                high[j] = std::sin(2.0 * kPi * hz * static_cast<double>(4 * i + j) / (4.0 * kRate));
            }
            const double low = oversampler.down(high);
            if (i > 100) peak = std::max(peak, std::fabs(low));
        }
        REQUIRE(decibels(peak) < -45.0);
    }

    // Going up: the copies of an audible tone around the low rate's multiples are at least 30 dB down.
    for (const double hz : {1000.0, 5000.0, 12000.0, 16000.0}) {
        INFO(hz << " Hz going up");
        Oversampler oversampler;
        const size_t frames = 12000;  // a quarter of a second: whole cycles of every pitch here and of its copies
        std::vector<double> high(4 * frames * 2);
        for (size_t i = 0; i < 2 * frames; ++i) {
            double four[Oversampler::kFactor];
            oversampler.up(std::sin(2.0 * kPi * hz * static_cast<double>(i) / kRate), four);
            if (i >= frames) std::copy(four, four + 4, high.begin() + 4 * (i - frames));
        }
        const auto amplitude = [&](double at) {
            double inPhase = 0.0, quadrature = 0.0;
            for (size_t n = 0; n < 4 * frames; ++n) {
                const double phase = 2.0 * kPi * at * static_cast<double>(n) / (4.0 * kRate);
                inPhase += high[n] * std::sin(phase);
                quadrature += high[n] * std::cos(phase);
            }
            return 2.0 / static_cast<double>(4 * frames) * std::hypot(inPhase, quadrature);
        };
        REQUIRE(std::fabs(decibels(amplitude(hz))) < 0.25);
        for (const double copy : {48000.0 - hz, 48000.0 + hz, 96000.0 - hz}) {
            INFO("copy at " << copy << " Hz");
            REQUIRE(decibels(amplitude(copy)) < -30.0);
        }
    }
}

// --- The effect (T050) -----------------------------------------------------------------------------------------------

TEST_CASE("a distortion is the distortion kind and is late by L frames, at most 12", "[effects][distortion]") {
    DistortionEffect effect;
    REQUIRE(effect.kind() == TEMBRA_EFFECT_DISTORTION);
    effect.prepare(kRate);
    REQUIRE(effect.latencyFrames() == kL);
    REQUIRE(effect.latencyFrames() <= 12);
}

TEST_CASE("a distortion's readings give the input's peak since the last call and no reduction", "[effects][distortion]") {
    // T175 (FR-075): the card lights the part of its curve the wave reaches, so what is read is what ENTERS the
    // effect, the louder side's largest sample, whatever Drive, Mix and Output make of it.
    DistortionEffect effect;
    effect.prepare(kRate);
    effect.apply(settings(distortion::kTube, 0.6f, 4000.0f, 0.8f, -6.0f).data());
    float reduction = 1.0f, input = 1.0f;

    // Nothing has passed yet.
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(reduction == 0.0f);
    REQUIRE(input == -120.0f);

    // A -12 dB tone: its peak, not what the shaper and the output gain made of it, and never a reduction.
    std::vector<float> tone = stereoSine(4800, 1000.0, 0.25);
    render(effect, tone, 256);
    reduction = 1.0f;
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(reduction == 0.0f);
    REQUIRE(std::fabs(input - static_cast<float>(decibels(0.25))) < 0.01f);

    // The call started a new measurement: with no frames since, there is nothing to report.
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(reduction == 0.0f);
    REQUIRE(input == -120.0f);

    // The louder side's, and the largest of several blocks, at the frame it entered (not L frames later).
    std::vector<float> block(2 * 256, 0.0f);
    for (size_t i = 0; i < 256; ++i) {
        block[2 * i] = 0.01f;
        block[2 * i + 1] = i == 255 ? -0.5f : 0.02f;
    }
    effect.process(block.data(), 256);
    std::vector<float> quiet(2 * 64, 0.001f);
    effect.process(quiet.data(), 64);
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(reduction == 0.0f);
    REQUIRE(std::fabs(input - static_cast<float>(decibels(0.5))) < 0.01f);

    // Silence reads the floor, and so does the first call after reset().
    std::vector<float> silence(2 * 256, 0.0f);
    effect.process(silence.data(), 256);
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(input == -120.0f);
    std::vector<float> again = stereoSine(256, 1000.0, 0.25);
    effect.process(again.data(), 256);
    effect.reset();
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(reduction == 0.0f);
    REQUIRE(input == -120.0f);

    // With every stage out of the path (Drive 0, Mix 0) the input is read all the same.
    for (const Settings& values : {settings(distortion::kClip, 0.0f), settings(distortion::kTape, 0.7f, 20000.0f, 0.0f)}) {
        DistortionEffect plain;
        plain.prepare(kRate);
        plain.apply(values.data());
        std::vector<float> loud = stereoSine(960, 1000.0, 1.0);
        render(plain, loud, 96);
        REQUIRE(plain.readings(reduction, input));
        REQUIRE(reduction == 0.0f);
        REQUIRE(std::fabs(input - 0.0f) < 0.01f);
    }
}

TEST_CASE("a slow ramp of 41 inputs is within 2 % of full scale of the fixtures", "[effects][distortion]") {
    const std::vector<float> ramp = slowRamp();
    // The inputs of the ramp are the fixtures' inputs.
    for (size_t j = 0; j < 41; ++j) REQUIRE(std::fabs(ramp[2 * rampFrame(j)] - fixtures::kDistortionRampIn[j]) < 1e-6);

    double worst = 0.0;
    std::string worstCase;
    int compared = 0;
    for (const fixtures::DistortionCase& expected : fixtures::kDistortionCases) {
        // The cases a rendered ramp is compared with: Tone at 20 kHz and Output at 0 dB (the fixtures' output is the
        // plot's curve, which holds neither). Tube, Tape and Clip at drive 0, 0.1, 0.25, 0.5 and 1.
        if (expected.values[distortion::kToneHz] != 20000.0f || expected.values[distortion::kOutputDb] != 0.0f) continue;
        ++compared;
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(fromFixture(expected.values).data());
        std::vector<float> out = ramp;
        render(effect, out, 256);
        const bool tube = expected.values[distortion::kCharacter] == 0.0f && expected.values[distortion::kDrive] > 0.0f;
        const std::array<double, 41> read = readRamp(ramp, out, tube);
        for (size_t j = 0; j < 41; ++j) {
            INFO(std::string(expected.name) << ", in " << fixtures::kDistortionRampIn[j] << ": " << read[j] << " against " << expected.output[j]);
            const double error = std::fabs(read[j] - expected.output[j]);
            if (error > worst) {
                worst = error;
                worstCase = std::string(expected.name);
            }
            REQUIRE(error <= 0.02);
        }
    }
    REQUIRE(compared >= 15);
    for (const char* name : {"Tube, drive 0.25", "Tube, drive 0.5", "Tube, drive 1", "Tape, drive 0.25", "Tape, drive 0.5",
                             "Tape, drive 1", "Clip, drive 0.25", "Clip, drive 0.5", "Clip, drive 1"}) {
        const fixtures::DistortionCase& needed = fixtureNamed(name);
        REQUIRE(needed.values[distortion::kToneHz] == 20000.0f);
        REQUIRE(needed.values[distortion::kOutputDb] == 0.0f);
    }
    WARN("distortion ramp against the oracle, worst of " << compared << " cases x 41 inputs: " << worst * 100.0
                                                           << " % of full scale (" << worstCase << ")");
}

TEST_CASE("mix blends the delayed input with the shaped sound, and output scales it", "[effects][distortion]") {
    const std::vector<float> ramp = slowRamp();
    const fixtures::DistortionCase& tape = fixtureNamed("Tape, drive 0.5");
    const fixtures::DistortionCase& tube = fixtureNamed("Tube, drive 0.5");

    SECTION("mix 0.4 of Tape") {
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kTape, 0.5f, 20000.0f, 0.4f).data());
        std::vector<float> out = ramp;
        render(effect, out, 256);
        const std::array<double, 41> read = readRamp(ramp, out, false);
        for (size_t j = 0; j < 41; ++j) {
            const double expected = 0.6 * fixtures::kDistortionRampIn[j] + 0.4 * tape.output[j];
            REQUIRE(std::fabs(read[j] - expected) <= 0.02);
        }
    }
    SECTION("mix 0.4 of Tube") {
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kTube, 0.5f, 20000.0f, 0.4f).data());
        std::vector<float> out = ramp;
        render(effect, out, 256);
        const std::array<double, 41> read = readRamp(ramp, out, true, 0.4);
        for (size_t j = 0; j < 41; ++j) {
            const double expected = 0.6 * fixtures::kDistortionRampIn[j] + 0.4 * tube.output[j];
            REQUIRE(std::fabs(read[j] - expected) <= 0.02);
        }
    }
    SECTION("the fixture at mix 0.5 with its Tone opened") {
        const fixtures::DistortionCase& half = fixtureNamed("Mix 0.5");
        Settings values = fromFixture(half.values);
        values[distortion::kToneHz] = 20000.0f;
        const bool tubeCase = half.values[distortion::kCharacter] == 0.0f;
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(values.data());
        std::vector<float> out = ramp;
        render(effect, out, 256);
        const std::array<double, 41> read = readRamp(ramp, out, tubeCase, 0.5);
        for (size_t j = 0; j < 41; ++j) REQUIRE(std::fabs(read[j] - half.output[j]) <= 0.02);
    }
    SECTION("output -6 dB and +12 dB") {
        for (const float outputDb : {-6.0f, 12.0f, -24.0f}) {
            INFO("output " << outputDb << " dB");
            const double gain = std::pow(10.0, static_cast<double>(outputDb) / 20.0);
            DistortionEffect effect;
            effect.prepare(kRate);
            effect.apply(settings(distortion::kTape, 0.5f, 20000.0f, 1.0f, outputDb).data());
            std::vector<float> out = ramp;
            render(effect, out, 256);
            const std::array<double, 41> read = readRamp(ramp, out, false, 1.0, gain);
            for (size_t j = 0; j < 41; ++j) REQUIRE(std::fabs(read[j] - tape.output[j]) <= 0.02);
        }
    }
}

TEST_CASE("a -12 dB sine keeps its peak-to-peak within 0.5 dB and its level within -0.6...+2.6 dB at every drive", "[effects][distortion]") {
    // 0.25 is the contract's "-12 dB" sample. A pitch that shares no cycle with the rate, so that the frames scan the wave.
    const double hz = 233.08;
    const size_t frames = 36000;
    const size_t settle = 12000;
    const std::vector<float> in = stereoSine(frames, hz, 0.25);
    double lowestPeakToPeak = 0.0, highestPeakToPeak = 0.0, lowestLevel = 0.0, highestLevel = 0.0;
    for (const uint32_t character : {static_cast<uint32_t>(distortion::kTube), static_cast<uint32_t>(distortion::kTape),
                                     static_cast<uint32_t>(distortion::kClip)}) {
        for (int step = 0; step <= 20; ++step) {
            const float drive = static_cast<float>(step) * 0.05f;
            INFO(nameOf(character) << ", drive " << drive);
            DistortionEffect effect;
            effect.prepare(kRate);
            effect.apply(settings(character, drive).data());
            std::vector<float> out = in;
            render(effect, out, 512);
            double high = -1.0, low = 1.0, sum = 0.0;
            for (size_t i = settle; i < frames; ++i) {
                const double sample = out[2 * i];
                high = std::max(high, sample);
                low = std::min(low, sample);
                sum += sample;
            }
            const double mean = sum / static_cast<double>(frames - settle);
            double squares = 0.0;
            for (size_t i = settle; i < frames; ++i) squares += (out[2 * i] - mean) * (out[2 * i] - mean);
            const double peakToPeak = decibels((high - low) / 0.5);
            const double level = decibels(std::sqrt(squares / static_cast<double>(frames - settle)) / (0.25 / std::sqrt(2.0)));
            INFO("peak-to-peak " << peakToPeak << " dB, level " << level << " dB, positive peak " << decibels(high / 0.25) << " dB");
            REQUIRE(std::fabs(peakToPeak) <= 0.5);
            REQUIRE(level >= -0.6);
            REQUIRE(level <= 2.6);
            // The even characters keep each peak, as T017 words it; Tube's upper peak falls and its lower one rises.
            if (character != distortion::kTube) {
                REQUIRE(std::fabs(decibels(high / 0.25)) <= 0.5);
                REQUIRE(std::fabs(decibels(-low / 0.25)) <= 0.5);
            }
            lowestPeakToPeak = std::min(lowestPeakToPeak, peakToPeak);
            highestPeakToPeak = std::max(highestPeakToPeak, peakToPeak);
            lowestLevel = std::min(lowestLevel, level);
            highestLevel = std::max(highestLevel, level);
        }
    }
    WARN("distortion, a -12 dB sine over 3 characters x 21 drives: peak-to-peak " << lowestPeakToPeak << " to " << highestPeakToPeak
                                                                                 << " dB, level " << lowestLevel << " to " << highestLevel << " dB");
}

TEST_CASE("at drive 0 the output is the input delayed by exactly L frames, bit for bit", "[effects][distortion]") {
    const std::vector<float> in = stereoNoise(9000, 41, 1.0f);
    for (const uint32_t character : {static_cast<uint32_t>(distortion::kTube), static_cast<uint32_t>(distortion::kTape),
                                     static_cast<uint32_t>(distortion::kClip)}) {
        for (const float mix : {1.0f, 0.5f}) {
            INFO(nameOf(character) << ", mix " << mix);
            DistortionEffect effect;
            effect.prepare(kRate);
            effect.apply(settings(character, 0.0f, 20000.0f, mix).data());
            std::vector<float> out = in;
            render(effect, out, 100);
            REQUIRE(isDelayed(in, out, kL));
        }
    }
    SECTION("above full scale too: nothing is clipped where nothing is shaped") {
        const std::vector<float> hot = stereoNoise(4000, 43, 3.0f);
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kClip, 0.0f).data());
        std::vector<float> out = hot;
        render(effect, out, 64);
        REQUIRE(isDelayed(hot, out, kL));
    }
    SECTION("and again once Drive has been turned down to 0 while it sounded") {
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kTube, 0.8f).data());
        std::vector<float> out = in;
        effect.process(out.data(), 2400);
        REQUIRE_FALSE(isDelayed(in, out, kL));
        effect.apply(settings(distortion::kTube, 0.0f).data());
        render(effect, out, 128, 2400);
        // 100 ms later the smoother has landed and the shaper's fade has ended.
        REQUIRE(isDelayed(in, out, kL, 2400 + 4800));
    }
    SECTION("with Tone below 20 kHz the delayed input passes the Tone filter alone") {
        const std::vector<float> sine = stereoSine(48000 + 4800, 1000.0, 0.5);
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kTape, 0.0f, 1000.0f).data());
        std::vector<float> out = sine;
        render(effect, out, 256);
        // A second-order Butterworth low-pass: 3 dB down at its corner.
        REQUIRE(std::fabs(decibels(amplitudeAt(out, 4800, 48000, 1000.0) / 0.5) - -3.01) < 0.1);
    }
}

TEST_CASE("at mix 0 the output is the input delayed by exactly L frames, bit for bit", "[effects][distortion]") {
    const std::vector<float> in = stereoNoise(9000, 47, 1.0f);
    for (const uint32_t character : {static_cast<uint32_t>(distortion::kTube), static_cast<uint32_t>(distortion::kTape),
                                     static_cast<uint32_t>(distortion::kClip)}) {
        for (const float toneHz : {20000.0f, 3000.0f}) {
            INFO(nameOf(character) << ", tone " << toneHz);
            DistortionEffect effect;
            effect.prepare(kRate);
            effect.apply(settings(character, 0.7f, toneHz, 0.0f).data());
            std::vector<float> out = in;
            render(effect, out, 77);
            REQUIRE(isDelayed(in, out, kL));
        }
    }
    SECTION("the fixture at mix 0") {
        const fixtures::DistortionCase& dry = fixtureNamed("Mix 0");
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(fromFixture(dry.values).data());
        std::vector<float> out = in;
        render(effect, out, 512);
        REQUIRE(isDelayed(in, out, kL));
    }
    SECTION("and again once Mix has been turned down to 0 while it sounded") {
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kClip, 0.6f, 4000.0f, 1.0f).data());
        std::vector<float> out = in;
        effect.process(out.data(), 2400);
        effect.apply(settings(distortion::kClip, 0.6f, 4000.0f, 0.0f).data());
        render(effect, out, 128, 2400);
        REQUIRE(isDelayed(in, out, kL, 2400 + 4800));
    }
    SECTION("with Output away from 0 dB the delayed input is scaled") {
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kTube, 0.0f, 20000.0f, 1.0f, -6.0f).data());
        std::vector<float> out = in;
        render(effect, out, 256);
        const float gain = static_cast<float>(std::pow(10.0, -6.0 / 20.0));
        for (size_t i = kL; i < in.size() / 2; ++i) REQUIRE(std::fabs(out[2 * i] - gain * in[2 * (i - kL)]) < 1e-6f);
    }
}

TEST_CASE("Tube leaves no DC", "[effects][distortion]") {
    // A loud 100 Hz sine through the lopsided curve: the shaper alone would leave an offset of several hundredths.
    const size_t frames = 2 * 48000;
    for (const float drive : {0.25f, 0.6f, 1.0f}) {
        INFO("drive " << drive);
        const std::vector<float> in = stereoSine(frames, 100.0, 0.5);
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kTube, drive).data());
        std::vector<float> out = in;
        render(effect, out, 256);
        // Over the first cycle the offset is still there (the blocker, 8 ms slow, is only meeting it): over a thousandth...
        double early = 0.0;
        for (size_t i = kL; i < kL + 480; ++i) early += out[2 * i];
        REQUIRE(std::fabs(early / 480.0) > 1e-3);
        // ...after one second the mean of whole cycles is under 1e-4.
        double sum = 0.0;
        for (size_t i = 48000; i < frames; ++i) sum += out[2 * i];
        REQUIRE(std::fabs(sum / 48000.0) < 1e-4);
    }
}

TEST_CASE("Tone is a second-order Butterworth low-pass and nothing at 20 kHz", "[effects][distortion]") {
    const float toneHz = 2000.0f;
    const tembra::fx::BiquadCoefficients expected = tembra::fx::BiquadCoefficients::lowPass(2000.0, std::sqrt(0.5), kRate);
    for (const double hz : {500.0, 2000.0, 4000.0, 8000.0}) {
        INFO(hz << " Hz");
        const std::vector<float> sine = stereoSine(48000 + 4800, hz, 0.25);
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kTape, 0.0f, toneHz).data());
        std::vector<float> out = sine;
        render(effect, out, 256);
        const std::complex<double> z1 = std::polar(1.0, -2.0 * kPi * hz / kRate);
        const double level = decibels(std::abs((expected.b0 + expected.b1 * z1 + expected.b2 * z1 * z1) /
                                               (1.0 + expected.a1 * z1 + expected.a2 * z1 * z1)));
        REQUIRE(std::fabs(decibels(amplitudeAt(out, 4800, 48000, hz) / 0.25) - level) < 0.1);
    }
    // 3 dB down at the corner, 12 dB per octave above it.
    const std::vector<float> corner = stereoSine(48000 + 4800, 2000.0, 0.25);
    DistortionEffect effect;
    effect.prepare(kRate);
    effect.apply(settings(distortion::kTape, 0.0f, toneHz).data());
    std::vector<float> out = corner;
    render(effect, out, 256);
    REQUIRE(std::fabs(decibels(amplitudeAt(out, 4800, 48000, 2000.0) / 0.25) - -3.01) < 0.1);
}

TEST_CASE("the shaper runs four times oversampled: little folds back", "[effects][distortion]") {
    // A 5 kHz sine through Clip at drive 0.5. Its harmonics lie on multiples of 5 kHz; whatever folds back from above
    // the high rate's half lands on the other multiples of 1 kHz. Without oversampling those stand 20 dB under the tone.
    const size_t frames = 48000 + 4800;
    const std::vector<float> in = stereoSine(frames, 5000.0, 0.5);
    DistortionEffect effect;
    effect.prepare(kRate);
    effect.apply(settings(distortion::kClip, 0.5f).data());
    std::vector<float> out = in;
    render(effect, out, 256);
    const double tone = amplitudeAt(out, 4800, 48000, 5000.0);
    double folded = 0.0;
    for (int k = 1; k < 20; ++k) {
        if (k % 5 == 0) continue;
        folded = std::max(folded, amplitudeAt(out, 4800, 48000, 1000.0 * k));
    }
    INFO("folded " << decibels(folded / tone) << " dB under the tone");
    REQUIRE(decibels(folded / tone) < -45.0);
    // And the harmonics are there: it is a clipper.
    REQUIRE(decibels(amplitudeAt(out, 4800, 48000, 15000.0) / tone) > -20.0);
}

TEST_CASE("a change of character cross-fades, and a change of a knob is smoothed", "[effects][distortion]") {
    const size_t frames = 48000;
    const std::vector<float> in = stereoSine(frames, 220.0, 0.25);

    // The largest step of a setting held still, after its start.
    const auto steadyStep = [&](const Settings& values) {
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(values.data());
        std::vector<float> out = in;
        render(effect, out, 256);
        return largestStep(out, 4800, frames);
    };
    // Back and forth between two settings every 1 237 frames (25.8 ms, scanning the wave's phases).
    const auto alternating = [&](const Settings& a, const Settings& b) {
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(a.data());
        std::vector<float> out = in;
        bool atB = false;
        size_t nextChange = 2400;
        for (size_t at = 0; at < frames;) {
            if (at >= nextChange) {
                atB = !atB;
                effect.apply((atB ? b : a).data());
                nextChange += 1237;
            }
            const uint32_t n = static_cast<uint32_t>(std::min<size_t>(61, frames - at));
            effect.process(out.data() + 2 * at, n);
            at += n;
        }
        for (const float sample : out) REQUIRE(std::isfinite(sample));
        return largestStep(out, 4800, frames);
    };

    struct Change {
        const char* name;
        Settings a;
        Settings b;
    };
    const std::vector<Change> changes{
        {"Tube to Clip", settings(distortion::kTube, 0.6f), settings(distortion::kClip, 0.6f)},
        {"Tape to Tube", settings(distortion::kTape, 0.3f), settings(distortion::kTube, 0.3f)},
        {"Clip to Tape", settings(distortion::kClip, 1.0f), settings(distortion::kTape, 1.0f)},
        {"drive 0 to 0.5", settings(distortion::kTape, 0.0f), settings(distortion::kTape, 0.5f)},
        {"drive 0.1 to 1", settings(distortion::kTube, 0.1f), settings(distortion::kTube, 1.0f)},
        {"tone 20 kHz to 500 Hz", settings(distortion::kTape, 0.4f), settings(distortion::kTape, 0.4f, 500.0f)},
        {"tone 800 Hz to 12 kHz", settings(distortion::kClip, 0.4f, 800.0f), settings(distortion::kClip, 0.4f, 12000.0f)},
        {"mix 0 to 1", settings(distortion::kClip, 0.7f, 20000.0f, 0.0f), settings(distortion::kClip, 0.7f, 20000.0f, 1.0f)},
        {"output 0 to -24 dB", settings(distortion::kTape, 0.5f), settings(distortion::kTape, 0.5f, 20000.0f, 1.0f, -24.0f)},
        {"everything at once", settings(distortion::kTube, 0.0f, 20000.0f, 0.0f, 0.0f), settings(distortion::kClip, 0.8f, 3000.0f, 1.0f, -3.0f)},
    };
    double worst = -1.0;
    for (const Change& change : changes) {
        INFO(change.name);
        const double held = std::max(steadyStep(change.a), steadyStep(change.b));
        const double moving = alternating(change.a, change.b);
        worst = std::max(worst, moving - held);
        // Nothing steeper than the steeper of the two sounds themselves, plus a thousandth of full scale.
        REQUIRE(moving <= held + 1e-3);
    }
    WARN("distortion changes: the largest step less that of the two settings held still, worst of " << changes.size() << ": " << worst
                                                                                                    << " (bound +1e-3)");

    SECTION("a change is heard within 20 ms") {
        // Output 0 to -12 dB: after 20 ms nine tenths of the way, in decibels.
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kTape, 0.0f).data());
        std::vector<float> out = in;
        effect.process(out.data(), 9600);
        effect.apply(settings(distortion::kTape, 0.0f, 20000.0f, 1.0f, -12.0f).data());
        render(effect, out, 64, 9600);
        double peak = 0.0;
        for (size_t i = 9600 + 960; i < 9600 + 960 + 240; ++i) peak = std::max(peak, std::fabs(static_cast<double>(out[2 * i])));
        REQUIRE(decibels(peak / 0.25) < -0.9 * 12.0);
        peak = 0.0;
        for (size_t i = frames - 240; i < frames; ++i) peak = std::max(peak, std::fabs(static_cast<double>(out[2 * i])));
        REQUIRE(std::fabs(decibels(peak / 0.25) - -12.0) < 0.01);
    }
}

TEST_CASE("a shaper that starts while sound passes does not let its empty filters be heard", "[effects][distortion]") {
    // At Drive 2 % the shaped sound is the input within half a percent, so anything more that is heard as the shaper
    // comes in is its oversampling filters filling up (they start empty, L frames behind the sound the delay line
    // holds). The shaper therefore runs unheard for one control period before its fade begins.
    const size_t frames = 9600;
    const size_t change = 2400 + 7;
    const std::vector<float> in = stereoSine(frames, 220.0, 0.25);
    struct Start {
        const char* name;
        Settings from;
        Settings to;
    };
    const std::vector<Start> starts{
        {"Drive leaves 0", settings(distortion::kTape, 0.0f), settings(distortion::kTape, 0.02f)},
        {"Mix opens", settings(distortion::kTape, 0.02f, 20000.0f, 0.0f), settings(distortion::kTape, 0.02f, 20000.0f, 1.0f)},
        {"Mix opens on Tube", settings(distortion::kTube, 0.02f, 20000.0f, 0.0f), settings(distortion::kTube, 0.02f, 20000.0f, 1.0f)},
    };
    for (const Start& start : starts) {
        INFO(start.name);
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(start.from.data());
        std::vector<float> out = in;
        effect.process(out.data(), static_cast<uint32_t>(change));
        effect.apply(start.to.data());
        render(effect, out, 64, change);
        double furthest = 0.0;
        for (size_t i = kL; i < frames; ++i) {
            furthest = std::max(furthest, std::fabs(static_cast<double>(out[2 * i]) - static_cast<double>(in[2 * (i - kL)])));
        }
        INFO("furthest from the delayed input: " << furthest);
        REQUIRE(furthest <= 0.006 * 0.25);
        // And the shaper did come in: in the end the output is not the delayed input bit for bit.
        REQUIRE_FALSE(isDelayed(in, out, kL, frames - 480));
    }
}

TEST_CASE("cutting the blocks anywhere changes no sample of the distortion", "[effects][distortion]") {
    const std::vector<float> in = stereoNoise(12000, 53, 0.7f);
    const auto renderWith = [&](uint32_t block) {
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(distortion::kTube, 0.4f, 6000.0f, 0.8f, -2.0f).data());
        std::vector<float> out = in;
        for (size_t at = 0; at < in.size() / 2;) {
            if (at == 4096) effect.apply(settings(distortion::kClip, 0.9f, 20000.0f, 1.0f, 3.0f).data());
            if (at == 8192) effect.apply(settings(distortion::kTape, 0.0f, 900.0f, 0.3f, 0.0f).data());
            const size_t until = at < 4096 ? 4096 : at < 8192 ? 8192 : in.size() / 2;
            const uint32_t n = static_cast<uint32_t>(std::min<size_t>(block, until - at));
            effect.process(out.data() + 2 * at, n);
            at += n;
        }
        return out;
    };
    const std::vector<float> whole = renderWith(4096);
    for (const uint32_t block : {1u, 7u, 32u, 33u, 480u}) {
        INFO("blocks of " << block);
        const std::vector<float> cut = renderWith(block);
        REQUIRE(std::memcmp(cut.data(), whole.data(), whole.size() * sizeof(float)) == 0);
    }
}

TEST_CASE("reset forgets the sound and keeps the settings; first settings are taken at once", "[effects][distortion]") {
    const std::vector<float> in = stereoNoise(4000, 59, 0.8f);
    DistortionEffect effect;
    effect.prepare(kRate);
    effect.apply(settings(distortion::kTube, 0.7f, 3000.0f, 0.9f, -4.0f).data());
    std::vector<float> first = in;
    render(effect, first, 256);

    effect.reset();
    std::vector<float> silent(2 * 512, 0.0f);
    render(effect, silent, 64);
    for (const float sample : silent) REQUIRE(sample == 0.0f);

    // The same sound after a reset gives the same output from its first frame: nothing of before, the same settings.
    effect.reset();
    std::vector<float> second = in;
    render(effect, second, 256);
    REQUIRE(std::memcmp(first.data(), second.data(), first.size() * sizeof(float)) == 0);

    // Settings that arrive first after a reset are not faded in: the same as a new effect given them.
    effect.reset();
    effect.apply(settings(distortion::kClip, 0.5f, 20000.0f, 1.0f, 0.0f).data());
    std::vector<float> third = in;
    render(effect, third, 256);
    DistortionEffect fresh;
    fresh.prepare(kRate);
    fresh.apply(settings(distortion::kClip, 0.5f, 20000.0f, 1.0f, 0.0f).data());
    std::vector<float> fourth = in;
    render(fresh, fourth, 256);
    REQUIRE(std::memcmp(third.data(), fourth.data(), third.size() * sizeof(float)) == 0);
}

TEST_CASE("a distortion's ring is short, and the sound has died away within it", "[effects][distortion]") {
    for (const Settings& values : {settings(distortion::kTube, 0.8f, 500.0f), settings(distortion::kClip, 1.0f),
                                   settings(distortion::kTape, 0.0f), settings(distortion::kTube, 0.5f, 20000.0f, 0.0f)}) {
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(values.data());
        std::vector<float> sound = stereoSine(24000, 100.0, 0.7);
        render(effect, sound, 256);
        const double ring = effect.ringSeconds();
        INFO("ring " << ring << " s");
        REQUIRE(ring >= static_cast<double>(kL) / kRate);  // the delay itself
        REQUIRE(ring < 0.1);
        std::vector<float> silence(2 * (static_cast<size_t>(ring * kRate) + 1), 0.0f);
        render(effect, silence, 256);
        std::vector<float> after(2 * 256, 0.0f);
        render(effect, after, 256);
        for (const float sample : after) REQUIRE(std::fabs(sample) < 1e-3f);
    }
}

TEST_CASE("the distortion follows the transport's rate and stays finite on anything", "[effects][distortion]") {
    // 44.1 kHz: the same L frames, the same delayed input at drive 0, a finite sound with everything turned up.
    const std::vector<float> in = stereoNoise(8000, 61, 4.0f);
    DistortionEffect effect;
    effect.prepare(44100.0);
    REQUIRE(effect.latencyFrames() == kL);
    effect.apply(settings(distortion::kTube, 0.0f).data());
    std::vector<float> out = in;
    render(effect, out, 300);
    REQUIRE(isDelayed(in, out, kL));
    for (const uint32_t character : {static_cast<uint32_t>(distortion::kTube), static_cast<uint32_t>(distortion::kTape),
                                     static_cast<uint32_t>(distortion::kClip)}) {
        DistortionEffect loud;
        loud.prepare(44100.0);
        loud.apply(settings(character, 1.0f, 20000.0f, 1.0f, 12.0f).data());
        out = in;
        render(loud, out, 300);
        for (const float sample : out) {
            REQUIRE(std::isfinite(sample));
            // The shaped sound is held near 0.3 whatever comes in; +12 dB of output is a factor of 4.
            REQUIRE(std::fabs(sample) < 4.0f);
        }
    }
}

TEST_CASE("every distortion preset renders a finite sound, no sample above 4.0", "[effects][distortion]") {
    // The oracle's preset table (FR-061) drives one render each: a second of noise at full scale.
    const std::vector<float> noise = stereoNoise(48000, 77, 1.0f);
    for (const auto& preset : fixtures::kDistortionPresets) {
        INFO(std::string(preset.name));
        DistortionEffect effect;
        effect.prepare(kRate);
        effect.apply(fromFixture(preset.values).data());
        std::vector<float> out = noise;
        render(effect, out, 256);
        for (const float sample : out) {
            REQUIRE(std::isfinite(sample));
            REQUIRE(std::fabs(sample) <= 4.0f);
        }
    }
    // The first of them is what a new distortion is before any settings arrive: the same sound, bit for bit.
    DistortionEffect untouched;
    untouched.prepare(kRate);
    std::vector<float> before = noise;
    render(untouched, before, 256);
    DistortionEffect given;
    given.prepare(kRate);
    given.apply(fromFixture(fixtures::kDistortionPresets[0].values).data());
    std::vector<float> after = noise;
    render(given, after, 256);
    REQUIRE(std::memcmp(before.data(), after.data(), before.size() * sizeof(float)) == 0);
    REQUIRE_FALSE(isDelayed(noise, before, kL));
}
