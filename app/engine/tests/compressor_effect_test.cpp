// The compressor (feature 013, T016; contracts/effect-dsp.md "Compressor"; SC-003): the steady level against the oracle,
// attack and release times, the stereo link, ratio 1 as the identity, the readings.
//
// The steady tone of these tests is a square wave. The contract's detector reads the level of every frame,
// 20·log10(max(|L|, |R|)), and a square wave is the tone whose frames all have its level, so the reduction comes to
// rest on the gain computer's curve and can be held to the oracle's figures. A sine's frames lie under its peak for
// most of each cycle and the reduction rests between the cycle's levels, shallower than the curve at the peak: the
// last case measures by how much (1.0 dB at a new compressor's settings; 0.1 to 2.7 dB over the fixtures, most where
// the attack is long beside the release) so that the figure is on record. It is the contract's detector, not an
// error of this implementation, and it means SC-003's 0.5 dB holds for a level that is steady frame by frame.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

#include "effects/compressor_effect.h"
#include "effects/effect_kinds.h"
#include "fixtures/effect_fixtures.h"

using tembra::fx::CompressorEffect;
using tembra::fx::kMaxParams;
namespace fixtures = tembra::fixtures;
namespace compressor = tembra::fx::compressor;

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kRate = fixtures::kEffectSampleRate;

using Settings = std::array<float, kMaxParams>;

Settings settings(float thresholdDb = -18.0f, float ratio = 4.0f, float attackMs = 10.0f, float releaseMs = 150.0f,
                  float kneeDb = 6.0f, float makeupDb = 0.0f) {
    Settings values{};
    values[compressor::kThresholdDb] = thresholdDb;
    values[compressor::kRatio] = ratio;
    values[compressor::kAttackMs] = attackMs;
    values[compressor::kReleaseMs] = releaseMs;
    values[compressor::kKneeDb] = kneeDb;
    values[compressor::kMakeupDb] = makeupDb;
    return values;
}

Settings fromFixture(const std::array<float, 6>& fixture) {
    Settings values{};
    std::copy(fixture.begin(), fixture.end(), values.begin());
    return values;
}

double linear(double db) { return std::pow(10.0, db / 20.0); }
double decibels(double amplitude) { return 20.0 * std::log10(std::max(amplitude, 1e-12)); }

/** A 1 kHz square wave at [db]: every frame has the tone's level. Both sides alike. */
void fillSquare(float* stereo, size_t frames, double db, size_t phase = 0) {
    const float amplitude = static_cast<float>(linear(db));
    for (size_t i = 0; i < frames; ++i) {
        const float sample = ((phase + i) / 24) % 2 == 0 ? amplitude : -amplitude;
        stereo[2 * i] = sample;
        stereo[2 * i + 1] = sample;
    }
}

void render(CompressorEffect& effect, std::vector<float>& stereo, uint32_t block, size_t fromFrame = 0) {
    const size_t frames = stereo.size() / 2;
    for (size_t at = fromFrame; at < frames;) {
        const uint32_t n = static_cast<uint32_t>(std::min<size_t>(block, frames - at));
        effect.process(stereo.data() + 2 * at, n);
        at += n;
    }
}

/** The level that leaves after [seconds] of a steady square tone at [inDb], in dB. */
double steadyOutDb(CompressorEffect& effect, double inDb, double seconds = 2.0) {
    const size_t frames = static_cast<size_t>(seconds * kRate);
    std::vector<float> sound(2 * frames);
    fillSquare(sound.data(), frames, inDb);
    render(effect, sound, 512);
    double peak = 0.0;
    for (size_t i = frames - 480; i < frames; ++i) peak = std::max(peak, std::fabs(static_cast<double>(sound[2 * i])));
    return decibels(peak);
}

/** The gain of every frame of [out] against [in] on [side], in dB (the input is never zero in these tests). */
std::vector<double> gainDb(const std::vector<float>& in, const std::vector<float>& out, int side = 0) {
    std::vector<double> gain(in.size() / 2);
    for (size_t i = 0; i < gain.size(); ++i) {
        gain[i] = decibels(std::fabs(static_cast<double>(out[2 * i + side])) / std::fabs(static_cast<double>(in[2 * i + side])));
    }
    return gain;
}

/**
 * The number of frames, counted from the first frame of a change at [start], after which [gain] has covered 63.2 % of
 * the way from [from] to [to] dB; between two frames the crossing is taken on the straight line.
 */
double framesTo63(const std::vector<double>& gain, size_t start, double from, double to) {
    const double mark = from + (1.0 - std::exp(-1.0)) * (to - from);
    const bool falling = to < from;
    for (size_t i = start; i < gain.size(); ++i) {
        const bool crossed = falling ? gain[i] <= mark : gain[i] >= mark;
        if (!crossed) continue;
        const double previous = i == start ? from : gain[i - 1];
        const double fraction = (mark - previous) / (gain[i] - previous);
        // Frame start + k is the (k + 1)-th frame of the change.
        return static_cast<double>(i - start) + fraction;
    }
    return -1.0;
}

/** Deterministic noise in -1..1. */
struct Noise {
    uint32_t state;
    float next() {
        state = state * 1664525u + 1013904223u;
        return static_cast<float>(static_cast<double>(state >> 8) / static_cast<double>(1u << 23) - 1.0);
    }
};

}  // namespace

TEST_CASE("a compressor is the compressor kind and adds no latency", "[effects][compressor]") {
    CompressorEffect effect;
    REQUIRE(effect.kind() == TEMBRA_EFFECT_COMPRESSOR);
    REQUIRE(effect.latencyFrames() == 0);
}

TEST_CASE("a steady tone after 2 s is within 0.5 dB of every compressor fixture", "[effects][compressor]") {
    double worst = 0.0;
    std::string worstCase;
    for (const fixtures::CompressorCase& expected : fixtures::kCompressorCases) {
        for (size_t level = 0; level < fixtures::kCompressorInputDb.size(); ++level) {
            const double inDb = fixtures::kCompressorInputDb[level];
            CompressorEffect effect;
            effect.prepare(kRate);
            effect.apply(fromFixture(expected.values).data());
            const double outDb = steadyOutDb(effect, inDb);
            INFO(std::string(expected.name) << ", " << inDb << " dB in: " << outDb << " dB out against " << expected.outputDb[level]);
            const double error = std::fabs(outDb - expected.outputDb[level]);
            if (error > worst) {
                worst = error;
                worstCase = std::string(expected.name) + " at " + std::to_string(static_cast<int>(inDb)) + " dB";
            }
            REQUIRE(error <= 0.5);
        }
    }
    WARN("compressor steady level against the oracle, worst of 16 cases x 11 levels: " << worst << " dB (" << worstCase << ")");
}

TEST_CASE("attack and release reach 63 % within 15 % of their times", "[effects][compressor]") {
    // Threshold -18 dB, 4:1, knee 6 dB: a tone at -40 dB is left alone, one at -6 dB is taken down by 9 dB.
    const double quietDb = -40.0;
    const double loudDb = -6.0;
    const double reduction = -9.0;
    const size_t lead = 4800;

    SECTION("attack") {
        for (const float attackMs : {0.1f, 1.0f, 10.0f, 50.0f, 200.0f}) {
            INFO("attack " << attackMs << " ms");
            CompressorEffect effect;
            effect.prepare(kRate);
            effect.apply(settings(-18.0f, 4.0f, attackMs, 150.0f).data());
            const size_t frames = lead + static_cast<size_t>(kRate * (0.05 + 6.0 * attackMs / 1000.0));
            std::vector<float> in(2 * frames);
            fillSquare(in.data(), lead, quietDb);
            fillSquare(in.data() + 2 * lead, frames - lead, loudDb, lead);
            std::vector<float> out = in;
            render(effect, out, 256);
            const std::vector<double> gain = gainDb(in, out);
            REQUIRE(std::fabs(gain[lead - 1]) < 0.01);                 // untouched before the step
            REQUIRE(std::fabs(gain[frames - 1] - reduction) < 0.05);  // on the curve in the end
            const double seconds = framesTo63(gain, lead, 0.0, reduction) / kRate;
            INFO("measured " << seconds * 1000.0 << " ms");
            REQUIRE(seconds > 0.85 * attackMs / 1000.0);
            REQUIRE(seconds < 1.15 * attackMs / 1000.0);
        }
    }
    SECTION("release") {
        for (const float releaseMs : {10.0f, 60.0f, 150.0f, 2000.0f}) {
            INFO("release " << releaseMs << " ms");
            CompressorEffect effect;
            effect.prepare(kRate);
            effect.apply(settings(-18.0f, 4.0f, 1.0f, releaseMs).data());
            const size_t frames = lead + static_cast<size_t>(kRate * (0.05 + 3.0 * releaseMs / 1000.0));
            std::vector<float> in(2 * frames);
            fillSquare(in.data(), lead, loudDb);
            fillSquare(in.data() + 2 * lead, frames - lead, quietDb, lead);
            std::vector<float> out = in;
            render(effect, out, 256);
            const std::vector<double> gain = gainDb(in, out);
            REQUIRE(std::fabs(gain[lead - 1] - reduction) < 0.05);  // 100 ms at 1 ms attack: on the curve
            const double seconds = framesTo63(gain, lead, reduction, 0.0) / kRate;
            INFO("measured " << seconds * 1000.0 << " ms");
            REQUIRE(seconds > 0.85 * releaseMs / 1000.0);
            REQUIRE(seconds < 1.15 * releaseMs / 1000.0);
        }
    }
    SECTION("the times follow the transport's rate") {
        const double rate = 44100.0;
        CompressorEffect effect;
        effect.prepare(rate);
        effect.apply(settings(-18.0f, 4.0f, 10.0f, 150.0f).data());
        const size_t frames = lead + 8820;
        std::vector<float> in(2 * frames);
        fillSquare(in.data(), lead, quietDb);
        fillSquare(in.data() + 2 * lead, frames - lead, loudDb, lead);
        std::vector<float> out = in;
        render(effect, out, 256);
        const double seconds = framesTo63(gainDb(in, out), lead, 0.0, reduction) / rate;
        REQUIRE(seconds > 0.0085);
        REQUIRE(seconds < 0.0115);
    }
}

TEST_CASE("a loud left and a quiet right get the same gain", "[effects][compressor]") {
    const size_t frames = 48000;
    for (const bool loudLeft : {true, false}) {
        INFO((loudLeft ? "loud left" : "loud right"));
        std::vector<float> in(2 * frames);
        for (size_t i = 0; i < frames; ++i) {
            // A -6 dB square on one side, a -30 dB 440 Hz sine riding on a small offset (never zero) on the other.
            const float loud = static_cast<float>(linear(-6.0)) * ((i / 24) % 2 == 0 ? 1.0f : -1.0f);
            const float quiet = static_cast<float>(linear(-30.0) * (1.5 + std::sin(2.0 * kPi * 440.0 * static_cast<double>(i) / kRate)) / 2.5);
            in[2 * i] = loudLeft ? loud : quiet;
            in[2 * i + 1] = loudLeft ? quiet : loud;
        }
        CompressorEffect effect;
        effect.prepare(kRate);
        effect.apply(settings().data());
        std::vector<float> out = in;
        render(effect, out, 128);
        const std::vector<double> left = gainDb(in, out, 0);
        const std::vector<double> right = gainDb(in, out, 1);
        for (size_t i = 0; i < frames; ++i) REQUIRE(std::fabs(left[i] - right[i]) < 1e-4);
        // The loud side sets it: 9 dB down, although the quiet side alone would be left as it is.
        REQUIRE(std::fabs(left[frames - 1] - -9.0) < 0.05);
        REQUIRE(std::fabs(right[frames - 1] - -9.0) < 0.05);
    }
}

TEST_CASE("ratio 1 is the identity within 0.01 dB", "[effects][compressor]") {
    const size_t frames = 48000;
    Noise noise{17};
    std::vector<float> in(2 * frames);
    for (size_t i = 0; i < frames; ++i) {
        // Noise that swells from silence to full scale and back, well across any threshold and knee.
        const float swell = static_cast<float>(0.5 - 0.5 * std::cos(2.0 * kPi * static_cast<double>(i) / 24000.0));
        in[2 * i] = swell * noise.next();
        in[2 * i + 1] = swell * noise.next();
    }
    const double tolerance = linear(0.01) - 1.0;
    for (const Settings& values : {settings(-18.0f, 1.0f), settings(-60.0f, 1.0f, 0.1f, 10.0f, 24.0f), settings(0.0f, 1.0f, 200.0f, 2000.0f, 0.0f)}) {
        CompressorEffect effect;
        effect.prepare(kRate);
        effect.apply(values.data());
        std::vector<float> out = in;
        render(effect, out, 300);
        for (size_t i = 0; i < out.size(); ++i) {
            REQUIRE(std::fabs(static_cast<double>(out[i]) - static_cast<double>(in[i])) <= tolerance * std::fabs(static_cast<double>(in[i])));
        }
    }
}

TEST_CASE("readings give the deepest reduction and the input peak since the last call", "[effects][compressor]") {
    CompressorEffect effect;
    effect.prepare(kRate);
    effect.apply(settings().data());
    float reduction = 1.0f, input = 1.0f;

    // Nothing has passed yet.
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(reduction == 0.0f);
    REQUIRE(input == -120.0f);

    // A steady -6 dB tone, long enough to rest on the curve: 9 dB down, -6 dB in.
    std::vector<float> loud(2 * 48000);
    fillSquare(loud.data(), 48000, -6.0);
    render(effect, loud, 256);
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(std::fabs(reduction - -9.0f) < 0.05f);
    REQUIRE(std::fabs(input - -6.0f) < 0.01f);

    // The call started a new measurement: with no frames since, there is nothing to report.
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(reduction == 0.0f);
    REQUIRE(input == -120.0f);

    // The input peak is the louder side's, and the largest of the block.
    std::vector<float> block(2 * 256, 0.0f);
    for (size_t i = 0; i < 256; ++i) {
        block[2 * i] = 0.01f;
        block[2 * i + 1] = i == 100 ? -0.5f : 0.02f;
    }
    effect.process(block.data(), 256);
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(std::fabs(input - static_cast<float>(decibels(0.5))) < 0.01f);
    REQUIRE(reduction <= 0.0f);

    // The deepest of several blocks, not the last: a loud block and then silence while the reduction recovers.
    std::vector<float> burst(2 * 4800);
    fillSquare(burst.data(), 4800, 0.0);
    render(effect, burst, 256);
    std::vector<float> silence(2 * 480, 0.0f);
    render(effect, silence, 256);
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(reduction < -12.0f);  // 13.5 dB at full scale, reached during the burst
    REQUIRE(std::fabs(input - 0.0f) < 0.01f);

    // Silence alone: no input, and what is left of the reduction on its way back to 0.
    render(effect, silence, 256);
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(input == -120.0f);
    REQUIRE(reduction < 0.0f);
    REQUIRE(reduction > -13.5f);
    std::vector<float> longSilence(2 * 96000, 0.0f);
    render(effect, longSilence, 256);
    REQUIRE(effect.readings(reduction, input));
    render(effect, silence, 256);
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(reduction == 0.0f);  // at rest: exactly 0, the meter's place when nothing is reduced
    REQUIRE(input == -120.0f);
    // Silence in is exact silence out.
    for (const float sample : longSilence) REQUIRE(sample == 0.0f);
}

TEST_CASE("reset forgets the reduction and keeps the settings", "[effects][compressor]") {
    CompressorEffect effect;
    effect.prepare(kRate);
    effect.apply(settings(-18.0f, 4.0f, 10.0f, 2000.0f).data());
    std::vector<float> loud(2 * 24000);
    fillSquare(loud.data(), 24000, -6.0);
    const std::vector<float> in = loud;
    render(effect, loud, 256);
    REQUIRE(std::fabs(gainDb(in, loud)[23999] - -9.0) < 0.05);

    effect.reset();
    float reduction = 1.0f, input = 1.0f;
    REQUIRE(effect.readings(reduction, input));
    REQUIRE(reduction == 0.0f);
    REQUIRE(input == -120.0f);
    // The same tone again: the attack starts from no reduction and ends on the same curve.
    std::vector<float> again = in;
    render(effect, again, 256);
    const std::vector<double> gain = gainDb(in, again);
    REQUIRE(gain[0] > -0.1);
    REQUIRE(std::fabs(gain[23999] - -9.0) < 0.05);
    // First settings after a reset are taken at once: 12 dB of make-up from the first frame.
    effect.reset();
    effect.apply(settings(0.0f, 1.0f, 10.0f, 150.0f, 0.0f, 12.0f).data());
    std::vector<float> lifted = in;
    render(effect, lifted, 256);
    REQUIRE(std::fabs(gainDb(in, lifted)[0] - 12.0) < 0.01);
}

TEST_CASE("a change of threshold, ratio, knee or make-up is smoothed and heard within 20 ms", "[effects][compressor]") {
    const size_t frames = 24000;
    const size_t change = 9600;
    std::vector<float> in(2 * frames);
    fillSquare(in.data(), frames, -6.0);
    struct Change {
        const char* name;
        Settings from;
        Settings to;
        double fromDb;
        double toDb;
    };
    // Fast ballistics, so that the settings' own smoothing is what is measured.
    const std::vector<Change> changes{
        {"make-up 0 to 12 dB", settings(-18.0f, 4.0f, 0.1f, 10.0f, 6.0f, 0.0f), settings(-18.0f, 4.0f, 0.1f, 10.0f, 6.0f, 12.0f), -9.0, 3.0},
        {"threshold -18 to -42 dB", settings(-18.0f, 4.0f, 0.1f, 10.0f), settings(-42.0f, 4.0f, 0.1f, 10.0f), -9.0, -27.0},
        {"ratio 4 to 20", settings(-18.0f, 4.0f, 0.1f, 10.0f), settings(-18.0f, 20.0f, 0.1f, 10.0f), -9.0, -11.4},
        {"knee 0 to 24 dB", settings(-6.0f, 4.0f, 0.1f, 10.0f, 0.0f), settings(-6.0f, 4.0f, 0.1f, 10.0f, 24.0f), 0.0, -2.25},
    };
    for (const Change& item : changes) {
        INFO(item.name);
        CompressorEffect effect;
        effect.prepare(kRate);
        effect.apply(item.from.data());
        std::vector<float> out = in;
        effect.process(out.data(), static_cast<uint32_t>(change));
        effect.apply(item.to.data());
        render(effect, out, 96, change);
        const std::vector<double> gain = gainDb(in, out);
        REQUIRE(std::fabs(gain[change - 1] - item.fromDb) < 0.05);
        REQUIRE(std::fabs(gain[frames - 1] - item.toDb) < 0.05);
        // No frame's gain differs from the one before by more than a small part of the whole change...
        double largest = 0.0;
        for (size_t i = change; i < frames; ++i) largest = std::max(largest, std::fabs(gain[i] - gain[i - 1]));
        REQUIRE(largest < 0.01 * std::fabs(item.toDb - item.fromDb));
        // ...and after 20 ms nine tenths of it are done.
        REQUIRE(std::fabs(gain[change + 960] - item.fromDb) > 0.9 * std::fabs(item.toDb - item.fromDb));
    }
}

TEST_CASE("cutting the blocks anywhere changes no sample of the compressor", "[effects][compressor]") {
    const size_t frames = 12000;
    Noise noise{5};
    std::vector<float> in(2 * frames);
    for (float& sample : in) sample = 0.8f * noise.next();
    const auto renderWith = [&](uint32_t block) {
        CompressorEffect effect;
        effect.prepare(kRate);
        effect.apply(settings().data());
        std::vector<float> out = in;
        for (size_t at = 0; at < frames;) {
            if (at == 4096) effect.apply(settings(-30.0f, 8.0f, 1.0f, 80.0f, 12.0f, 6.0f).data());
            const size_t until = at < 4096 ? 4096 : frames;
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

TEST_CASE("a compressor's ring is its release, and the reduction has gone within it", "[effects][compressor]") {
    for (const float releaseMs : {10.0f, 150.0f, 2000.0f}) {
        INFO("release " << releaseMs << " ms");
        CompressorEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(-60.0f, 20.0f, 1.0f, releaseMs, 0.0f).data());
        const double ring = effect.ringSeconds();
        // A few release times: not the half second a reverb needs, not nothing.
        REQUIRE(ring >= 3.0 * releaseMs / 1000.0);
        REQUIRE(ring <= 6.0 * releaseMs / 1000.0);
        // The deepest reduction these settings can make (57 dB), then silence for the ring's time: under 2 dB is left.
        std::vector<float> loud(2 * 24000);
        fillSquare(loud.data(), 24000, 0.0);
        render(effect, loud, 256);
        std::vector<float> silence(2 * static_cast<size_t>(ring * kRate), 0.0f);
        render(effect, silence, 256);
        float reduction = 0.0f, input = 0.0f;
        effect.readings(reduction, input);
        std::vector<float> tail(2 * 64, 0.0f);
        effect.process(tail.data(), 64);
        effect.readings(reduction, input);
        REQUIRE(reduction > -2.0f);
    }
}

TEST_CASE("a sine rests shallower than the curve at its peak: the detector reads every frame", "[effects][compressor]") {
    // On record, not a tolerance to aim for (see the file comment): a 1 kHz sine whose peak is at 0 dB.
    double largest = 0.0;
    for (const fixtures::CompressorCase& expected : fixtures::kCompressorCases) {
        CompressorEffect effect;
        effect.prepare(kRate);
        effect.apply(fromFixture(expected.values).data());
        const size_t frames = 96000;
        std::vector<float> sound(2 * frames);
        for (size_t i = 0; i < frames; ++i) {
            const float sample = static_cast<float>(std::sin(2.0 * kPi * 1000.0 * static_cast<double>(i) / kRate));
            sound[2 * i] = sample;
            sound[2 * i + 1] = sample;
        }
        render(effect, sound, 512);
        double peak = 0.0;
        for (size_t i = frames - 480; i < frames; ++i) peak = std::max(peak, std::fabs(static_cast<double>(sound[2 * i])));
        const double above = decibels(peak) - expected.outputDb[10];  // the fixture's level out for 0 dB in
        INFO(std::string(expected.name) << ": " << above << " dB above the curve");
        REQUIRE(above > -0.05);  // never deeper than the curve
        REQUIRE(above < 4.0);    // measured: 2.7 dB at "Punchy" (attack 30 ms, release 80 ms, 5:1)
        largest = std::max(largest, above);
    }
    WARN("compressor, a 0 dB sine against the curve at its peak: up to " << largest << " dB shallower (a square tone: exact)");
}

TEST_CASE("every compressor preset renders a finite sound, no sample above 4.0", "[effects][compressor]") {
    // The oracle's preset table (FR-061) drives one render each: a second of noise at full scale.
    Noise noise{77};
    std::vector<float> sound(2 * 48000);
    for (float& sample : sound) sample = noise.next();
    for (const auto& preset : fixtures::kCompressorPresets) {
        INFO(std::string(preset.name));
        CompressorEffect effect;
        effect.prepare(kRate);
        effect.apply(fromFixture(preset.values).data());
        std::vector<float> out = sound;
        render(effect, out, 256);
        for (const float sample : out) {
            REQUIRE(std::isfinite(sample));
            REQUIRE(std::fabs(sample) <= 4.0f);
        }
    }
    // The first of them is what a new compressor is before any settings arrive: the same sound, bit for bit.
    CompressorEffect untouched;
    untouched.prepare(kRate);
    std::vector<float> before = sound;
    render(untouched, before, 256);
    CompressorEffect given;
    given.prepare(kRate);
    given.apply(fromFixture(fixtures::kCompressorPresets[0].values).data());
    std::vector<float> after = sound;
    render(given, after, 256);
    REQUIRE(std::memcmp(before.data(), after.data(), before.size() * sizeof(float)) == 0);
    REQUIRE(std::memcmp(before.data(), sound.data(), before.size() * sizeof(float)) != 0);
}
