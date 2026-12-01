// The compressor (feature 013, T016 and T173; contracts/effect-dsp.md "Compressor"; SC-003, FR-051): the steady level
// against the oracle, attack and release times, the primed start, the stereo link, ratio 1 as the identity, the
// readings.
//
// The steady tone of SC-003 is a sine (the owner's reading of 2026-11-24, T173). The detector follows the PEAKS of
// the reduction before the attack smooths them: the reduction a frame asks for is taken at once when it is deeper
// than the one held and let go with the follower's time constant when it is shallower, and what is held is smoothed
// with the attack. A tone's peaks come round long before the follower has let go of the last one, so the reduction
// rests on the gain computer's curve at the tone's PEAK level whatever its waveform, and a sine can be held to the
// oracle's figures as a square wave can. What is left is the little the follower lets go between two peaks.
// Measured for a 1 kHz sine: 0.021 dB at the worst fixture with a release of 60 ms or more, 0.12 dB at the 10 ms
// release; for a 41 Hz sine up to 0.41 dB (the last case puts the figures of five pitches on record and holds them
// to their bound).
//
// What "attack" and "release" measure in this arrangement (the cases say it again where they measure):
//  - Attack: a level that steps up is taken by the peak follower at once, and the smoothing covers 63 % of the way to
//    the new reduction in the Attack time. As before.
//  - Release: the GAIN's way back after the sound falls, which is the follower's letting go seen through the same
//    smoothing: two one-poles in series. The follower's time constant is therefore Release less the Attack, and
//    never under half of Release, so that the gain is back by 63 % in the Release time: within 15 % for every
//    preset and every pair of the grid whose attack is no longer than half its release (6.7 % at the worst, an
//    attack of 100 ms with a release of 250 ms). Where the attack is longer than that the way back is the two
//    one-poles' time of Release / 2 and Attack, which is the Attack time where the attack is several times the
//    release: held against that formula.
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

/**
 * A sine of [hz] whose PEAK is at [db], both sides alike, from [phase] (radians) on. At 1 kHz and 48 kHz the frames
 * fall on the wave's peaks and on its zeros exactly.
 */
void fillSine(float* stereo, size_t frames, double db, double hz = 1000.0, double phase = 0.0) {
    const double amplitude = linear(db);
    for (size_t i = 0; i < frames; ++i) {
        const float sample = static_cast<float>(amplitude * std::sin(phase + 2.0 * kPi * hz * static_cast<double>(i) / kRate));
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

enum class Wave { Sine, Square };

/**
 * The level that leaves after [seconds] of a steady tone whose peak is at [inDb], in dB: the largest sample of the
 * last [window] seconds (ten cycles of the 1 kHz the fixtures are measured with).
 */
double steadyOutDb(CompressorEffect& effect, double inDb, Wave wave, double hz = 1000.0, double seconds = 2.0, double window = 0.010) {
    const size_t frames = static_cast<size_t>(seconds * kRate);
    std::vector<float> sound(2 * frames);
    if (wave == Wave::Sine) {
        fillSine(sound.data(), frames, inDb, hz);
    } else {
        fillSquare(sound.data(), frames, inDb);
    }
    render(effect, sound, 512);
    double peak = 0.0;
    for (size_t i = frames - static_cast<size_t>(window * kRate); i < frames; ++i) {
        peak = std::max(peak, std::fabs(static_cast<double>(sound[2 * i])));
    }
    return decibels(peak);
}

/**
 * The peak follower's time constant for an Attack and a Release, in seconds, as the contract has it: Release less the
 * Attack, and never under half of Release.
 */
double followerSeconds(double attackMs, double releaseMs) { return std::max(0.5 * releaseMs, releaseMs - attackMs) / 1000.0; }

/**
 * The time at which two one-poles in series, of time constants [first] and [second], have covered 63.2 % of the way
 * after a step: where (first·e^(−t/first) − second·e^(−t/second)) / (first − second) = 1/e. By bisection.
 */
double twoPole63(double first, double second) {
    const auto left = [&](double t) {
        if (std::fabs(first - second) < 1e-12 * first) return (1.0 + t / first) * std::exp(-t / first);
        return (first * std::exp(-t / first) - second * std::exp(-t / second)) / (first - second);
    };
    double low = 0.0;
    double high = 10.0 * (first + second);
    for (int i = 0; i < 200; ++i) {
        const double middle = 0.5 * (low + high);
        (left(middle) > std::exp(-1.0) ? low : high) = middle;
    }
    return 0.5 * (low + high);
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

TEST_CASE("a steady sine after 2 s is within 0.5 dB of every compressor fixture", "[effects][compressor]") {
    // SC-003 as the owner read it on 2026-11-24 (T173): the tone is a 1 kHz sine whose PEAK is at the input level, and
    // the level out is its largest sample once it is steady. A square wave, whose every frame has the tone's level,
    // is the second check: the detector must not have traded one waveform for the other.
    for (const Wave wave : {Wave::Sine, Wave::Square}) {
        const char* const name = wave == Wave::Sine ? "sine" : "square";
        double worst = 0.0;
        std::string worstCase;
        for (const fixtures::CompressorCase& expected : fixtures::kCompressorCases) {
            for (size_t level = 0; level < fixtures::kCompressorInputDb.size(); ++level) {
                const double inDb = fixtures::kCompressorInputDb[level];
                CompressorEffect effect;
                effect.prepare(kRate);
                effect.apply(fromFixture(expected.values).data());
                const double outDb = steadyOutDb(effect, inDb, wave);
                INFO(name << ", " << std::string(expected.name) << ", " << inDb << " dB in: " << outDb << " dB out against "
                          << expected.outputDb[level]);
                const double error = std::fabs(outDb - expected.outputDb[level]);
                if (error > worst) {
                    worst = error;
                    worstCase = std::string(expected.name) + " at " + std::to_string(static_cast<int>(inDb)) + " dB";
                }
                REQUIRE(error <= 0.5);
            }
        }
        WARN("compressor steady level against the oracle, a 1 kHz " << name << ", worst of 16 cases x 11 levels: " << worst << " dB ("
                                                                    << worstCase << ")");
    }
}

TEST_CASE("attack and release reach 63 % within 15 % of their times", "[effects][compressor]") {
    // Threshold -18 dB, 4:1, knee 6 dB: a tone at -40 dB is left alone, one at -6 dB is taken down by 9 dB.
    const double quietDb = -40.0;
    const double loudDb = -6.0;
    const double reduction = -9.0;
    const size_t lead = 4800;  // 100 ms: the primed start (10 ms) is long over when the level steps

    // What is measured is the GAIN, frame by frame, on a square tone whose level steps. Attack: the peak follower
    // takes the louder level at once, so the gain's 63 % point is the smoothing's alone, the Attack time.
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
    // Release: what the user hears as the release is the GAIN's way back after the sound falls, and that is the peak
    // follower's letting go seen through the attack's smoothing: two one-poles in series. The follower's own time
    // constant is therefore made shorter than Release by the Attack, max(Release / 2, Release - Attack), so that the
    // two together bring the gain back by 63 % in the Release time. Held for every preset and for a grid of attacks
    // against releases, wherever the attack is no longer than half the release.
    const auto wayBack = [&](float attackMs, float releaseMs) {
        CompressorEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(-18.0f, 4.0f, attackMs, releaseMs).data());
        const size_t loud = std::max(lead, static_cast<size_t>(kRate * 12.0 * attackMs / 1000.0));
        const size_t frames = loud + static_cast<size_t>(kRate * (0.05 + 4.0 * (attackMs + releaseMs) / 1000.0));
        std::vector<float> in(2 * frames);
        fillSquare(in.data(), loud, loudDb);
        fillSquare(in.data() + 2 * loud, frames - loud, quietDb, loud);
        std::vector<float> out = in;
        render(effect, out, 256);
        const std::vector<double> gain = gainDb(in, out);
        REQUIRE(std::fabs(gain[loud - 1] - reduction) < 0.05);  // on the curve when the sound falls
        return framesTo63(gain, loud, reduction, 0.0) / kRate;
    };
    struct Times {
        std::string name;
        float attackMs;
        float releaseMs;
    };
    SECTION("release") {
        std::vector<Times> cases;
        for (const auto& preset : fixtures::kCompressorPresets) {
            cases.push_back({std::string(preset.name), preset.values[compressor::kAttackMs], preset.values[compressor::kReleaseMs]});
        }
        REQUIRE(cases.size() == 5);
        for (const float attackMs : {0.1f, 1.0f, 10.0f, 30.0f, 100.0f}) {
            for (const float releaseMs : {10.0f, 50.0f, 85.0f, 250.0f, 1000.0f}) {
                if (attackMs <= 0.5f * releaseMs) cases.push_back({"grid", attackMs, releaseMs});
            }
        }
        REQUIRE(cases.size() == 5 + 19);
        double worst = 0.0;
        std::string worstCase;
        for (const Times& times : cases) {
            INFO(times.name << ": attack " << times.attackMs << " ms, release " << times.releaseMs << " ms");
            REQUIRE(times.attackMs <= 0.5f * times.releaseMs);  // the presets too
            const double seconds = wayBack(times.attackMs, times.releaseMs);
            const double release = static_cast<double>(times.releaseMs) / 1000.0;
            INFO("the gain is back by 63 % after " << seconds * 1000.0 << " ms");
            REQUIRE(std::fabs(seconds - release) <= 0.15 * release);
            if (std::fabs(seconds / release - 1.0) > std::fabs(worst)) {
                worst = seconds / release - 1.0;
                worstCase = times.name + ", attack " + std::to_string(times.attackMs) + " ms, release " + std::to_string(times.releaseMs) + " ms";
            }
        }
        WARN("compressor, the gain's 63 % point after the sound falls, 5 presets and 19 pairs of attack and release: at worst "
             << worst * 100.0 << " % from Release (" << worstCase << "); bound 15 %");
    }
    // Where the attack is longer than half the release the follower is not made shorter than half the release (it
    // would let go of a tone's peaks between them), and the smoothing cannot bring the gain back faster than the
    // attack moves it: the way back is then the two one-poles' time of Release / 2 and Attack, never less than the
    // Attack time and, where the attack is several times the release, the Attack time itself. Stated in the contract
    // and held here: 1.07 times Release at an attack of half the release, 1.59 times at an attack equal to it, 205 ms
    // at the slowest attack with the fastest release (200 ms, 10 ms).
    SECTION("where the attack is longer than half the release, the way back is the attack's") {
        for (const Times& times : {Times{"half", 25.0f, 50.0f}, Times{"over half", 30.0f, 50.0f}, Times{"equal", 50.0f, 50.0f},
                                   Times{"longer", 100.0f, 85.0f}, Times{"ten times", 100.0f, 10.0f}, Times{"the extreme", 200.0f, 10.0f}}) {
            INFO(times.name << ": attack " << times.attackMs << " ms, release " << times.releaseMs << " ms");
            const double seconds = wayBack(times.attackMs, times.releaseMs);
            const double attack = static_cast<double>(times.attackMs) / 1000.0;
            const double release = static_cast<double>(times.releaseMs) / 1000.0;
            const double expected = twoPole63(0.5 * release, attack);
            INFO("the gain is back by 63 % after " << seconds * 1000.0 << " ms; two one-poles of Release / 2 and Attack: " << expected * 1000.0 << " ms");
            REQUIRE(std::fabs(seconds - expected) <= 0.02 * expected);
            REQUIRE(seconds >= attack);                             // never faster than the attack moves the gain
            REQUIRE(seconds <= 1.08 * (attack + 0.5 * release));    // and no slower than the two together, to 8 %
            if (times.attackMs >= 4.0f * times.releaseMs) REQUIRE(std::fabs(seconds - attack) <= 0.15 * attack);  // the attack's time
        }
        REQUIRE(std::fabs(twoPole63(0.025, 0.025) / 0.050 - 1.073) < 0.001);
        REQUIRE(std::fabs(twoPole63(0.025, 0.050) / 0.050 - 1.585) < 0.001);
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
    // Nothing of before is held: a quiet tone passes untouched from its first frame, although the release of 2 s
    // would have kept most of the 9 dB for it.
    std::vector<float> quiet(2 * 480);
    fillSquare(quiet.data(), 480, -40.0);
    const std::vector<float> quietIn = quiet;
    render(effect, quiet, 256);
    REQUIRE(std::memcmp(quiet.data(), quietIn.data(), quiet.size() * sizeof(float)) == 0);

    // The same loud tone after a reset: its first frames prime the detector (the next case), so the reduction it
    // asks for is there from the first frame, and it ends on the same curve.
    effect.reset();
    std::vector<float> again = in;
    render(effect, again, 256);
    const std::vector<double> gain = gainDb(in, again);
    REQUIRE(std::fabs(gain[0] - -9.0) < 0.05);
    REQUIRE(std::fabs(gain[23999] - -9.0) < 0.05);
    // First settings after a reset are taken at once: 12 dB of make-up from the first frame.
    effect.reset();
    effect.apply(settings(0.0f, 1.0f, 10.0f, 150.0f, 0.0f, 12.0f).data());
    std::vector<float> lifted = in;
    render(effect, lifted, 256);
    REQUIRE(std::fabs(gainDb(in, lifted)[0] - 12.0) < 0.01);
}

TEST_CASE("a compressor that starts in the middle of a tone starts at the reduction the tone asks for", "[effects][compressor]") {
    // FR-051 as decided on 2026-11-24 (T173). Threshold -18 dB, 4:1, knee 6 dB, Make-up +24 dB: a tone whose peak is
    // at -6 dB asks for 9 dB of reduction and settles with its peak at +9 dB. A detector that started from nothing
    // would pass the tone at its make-up gain alone, +18 dB, until the attack had come round: a burst of 9 dB, for
    // as long as the attack is. The first 10 ms after reset() (CompressorEffect::kPrimeSeconds) prime the detector
    // instead: what the peak follower holds is the reduction, unsmoothed.
    const double settledDb = -6.0 - 9.0 + 24.0;
    const double ceiling = linear(settledDb + 1.0);
    const size_t frames = 72000;  // 1.5 s: seven times the slowest attack

    double highest = 0.0;
    std::string highestCase;
    // From the low E of a bass up: a 10 ms window sees the peak of every pitch above 50 Hz and all but 0.4 dB of this one.
    for (const double hz : {41.2, 82.4, 110.0, 440.0, 1000.0, 5000.0}) {
        for (const float attackMs : {0.1f, 10.0f, 200.0f}) {
            for (int step = 0; step < 16; ++step) {
                const double phase = 2.0 * kPi * static_cast<double>(step) / 16.0;
                INFO(hz << " Hz, attack " << attackMs << " ms, starting at " << step << "/16 of a cycle");
                CompressorEffect effect;
                effect.prepare(kRate);
                effect.apply(settings(-18.0f, 4.0f, attackMs, 150.0f, 6.0f, 24.0f).data());
                // It has sounded before, was switched off (the rack resets it at zero presence) and comes back while the tone passes.
                std::vector<float> before(2 * 4800);
                fillSine(before.data(), 4800, -6.0, hz);
                render(effect, before, 256);
                effect.reset();

                std::vector<float> sound(2 * frames);
                fillSine(sound.data(), frames, -6.0, hz, phase);
                render(effect, sound, 64);
                double peak = 0.0;
                for (const float sample : sound) peak = std::max(peak, std::fabs(static_cast<double>(sample)));
                if (peak > highest) {
                    highest = peak;
                    highestCase = std::to_string(hz) + " Hz, attack " + std::to_string(attackMs) + " ms, phase " + std::to_string(step) + "/16";
                }
                INFO("highest sample " << decibels(peak) << " dB, the settled level is " << settledDb << " dB");
                REQUIRE(peak <= ceiling);
                // And it is the compressor it would have been: the same steady level in the end.
                double late = 0.0;
                for (size_t i = frames - 2400; i < frames; ++i) late = std::max(late, std::fabs(static_cast<double>(sound[2 * i])));
                REQUIRE(std::fabs(decibels(late) - settledDb) <= 0.5);
            }
        }
    }
    WARN("compressor started in the middle of a -6 dB tone at Make-up +24 dB: the highest sample of 6 pitches x 3 attacks x 16 phases is "
         << decibels(highest) - settledDb << " dB above the settled level (" << highestCase << "); unprimed it would be 9 dB");
}

TEST_CASE("the compressor's primed start is its first 10 ms and no more", "[effects][compressor]") {
    // A level that steps up inside them is taken at once, one that steps up after them is met by the attack.
    SECTION("a step inside the first 10 ms is taken at once") {
        CompressorEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(-18.0f, 4.0f, 50.0f, 150.0f).data());
        const size_t lead = 240;
        std::vector<float> in(2 * 4800);
        fillSquare(in.data(), lead, -40.0);
        fillSquare(in.data() + 2 * lead, 4800 - lead, -6.0, lead);
        std::vector<float> out = in;
        render(effect, out, 64);
        const std::vector<double> gain = gainDb(in, out);
        REQUIRE(std::fabs(gain[lead - 1]) < 0.01);
        REQUIRE(std::fabs(gain[lead] - -9.0) < 0.05);
    }
    SECTION("a step after them is met by the attack") {
        REQUIRE(static_cast<size_t>(std::llround(CompressorEffect::kPrimeSeconds * kRate)) == 480);
        for (const double rate : {kRate, 44100.0}) {
            INFO("rate " << rate);
            CompressorEffect effect;
            effect.prepare(rate);
            effect.apply(settings(-18.0f, 4.0f, 50.0f, 150.0f).data());
            const size_t lead = static_cast<size_t>(std::llround(CompressorEffect::kPrimeSeconds * rate));
            const size_t total = lead + static_cast<size_t>(0.5 * rate);
            std::vector<float> in(2 * total);
            fillSquare(in.data(), lead, -40.0);
            fillSquare(in.data() + 2 * lead, total - lead, -6.0, lead);
            std::vector<float> out = in;
            render(effect, out, 64);
            const std::vector<double> gain = gainDb(in, out);
            REQUIRE(gain[lead] > -0.1);  // one frame of a 50 ms attack
            const double seconds = framesTo63(gain, lead, 0.0, -9.0) / rate;
            REQUIRE(seconds > 0.85 * 0.050);
            REQUIRE(seconds < 1.15 * 0.050);
        }
    }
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

TEST_CASE("a compressor's ring is its release and its attack, and the reduction has gone within it", "[effects][compressor]") {
    // The gain comes back as the release seen through the attack (the attack and release case), so the ring is a few
    // times their sum: with a short attack a few release times, as before.
    struct Times {
        float attackMs;
        float releaseMs;
    };
    for (const Times times : {Times{1.0f, 10.0f}, Times{1.0f, 150.0f}, Times{1.0f, 2000.0f}, Times{30.0f, 80.0f}, Times{200.0f, 10.0f},
                              Times{200.0f, 250.0f}, Times{200.0f, 2000.0f}}) {
        const float releaseMs = times.releaseMs;
        INFO("attack " << times.attackMs << " ms, release " << releaseMs << " ms");
        CompressorEffect effect;
        effect.prepare(kRate);
        effect.apply(settings(-60.0f, 20.0f, times.attackMs, releaseMs, 0.0f).data());
        const double ring = effect.ringSeconds();
        // Four times the two time constants the gain comes back through, the follower's and the attack's: four times
        // Release where the attack is no longer than half of it. Not the half second a reverb needs, not nothing.
        const double wayBack = followerSeconds(times.attackMs, releaseMs) + static_cast<double>(times.attackMs) / 1000.0;
        REQUIRE(std::fabs(ring - 4.0 * wayBack) <= 1e-9 * wayBack);
        if (times.attackMs <= 0.5f * releaseMs) REQUIRE(std::fabs(ring - 4.0 * releaseMs / 1000.0) <= 1e-6 * releaseMs);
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

TEST_CASE("a sine of any pitch rests on the curve but for what the release lets go between two peaks", "[effects][compressor]") {
    // On record (see the file comment): a sine whose peak is at 0 dB, at five pitches, through every fixture. Between
    // two peaks, half a cycle apart, the peak follower lets go of at most the part 1 - e^(-half cycle / follower) of
    // the reduction it holds (follower: its time constant, Release less the Attack and never under half of
    // Release), and the smoothing rests inside that: so the level out is never under the curve and above it by no
    // more than that part of the reduction. Where the release is long beside the cycle that is nothing; a release
    // of 10 ms under a 41 Hz tone follows the wave itself, as any compressor set so does.
    for (const double hz : {41.2, 110.0, 440.0, 1000.0, 4000.0}) {
        double largest = 0.0;
        std::string largestCase;
        double largestAtDefaultRelease = 0.0;
        for (const fixtures::CompressorCase& expected : fixtures::kCompressorCases) {
            CompressorEffect effect;
            effect.prepare(kRate);
            effect.apply(fromFixture(expected.values).data());
            const double outDb = steadyOutDb(effect, 0.0, Wave::Sine, hz, 2.0, 0.050);
            const double above = outDb - expected.outputDb[10];  // the fixture's level out for 0 dB in
            const double reduction = expected.outputDb[10] - static_cast<double>(expected.values[compressor::kMakeupDb]);  // <= 0
            const double follower = followerSeconds(expected.values[compressor::kAttackMs], expected.values[compressor::kReleaseMs]);
            const double letGo = -reduction * (1.0 - std::exp(-0.5 / (hz * follower)));
            INFO(hz << " Hz, " << std::string(expected.name) << ": " << above << " dB above the curve, at most " << letGo << " dB let go");
            REQUIRE(above > -0.05);  // never deeper than the curve
            REQUIRE(above <= letGo + 0.05);
            if (above > largest) {
                largest = above;
                largestCase = std::string(expected.name);
            }
            if (expected.values[compressor::kReleaseMs] >= 60.0f) largestAtDefaultRelease = std::max(largestAtDefaultRelease, above);
        }
        WARN("compressor, a 0 dB sine of " << hz << " Hz against the curve at its peak, 16 fixtures: up to " << largest << " dB shallower ("
                                            << largestCase << "); with a release of 60 ms or more up to " << largestAtDefaultRelease << " dB");
    }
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
