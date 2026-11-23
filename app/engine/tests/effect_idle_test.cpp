// The idle gate (feature 013, T021; contracts/effect-dsp.md "Idle gate"; FR-055, SC-008): exact zeros after the ring time
// plus half a second and the 20 ms fade, and no process() call until sound returns.
//
// The gate itself is proven with the tests' own effects in effect_rack_test ("a rack is idle only when every effect in
// it is idle"). Here each of the engine's five effects stands in a rack behind a counting wrapper (real_effects.h), and
// what is proven is theirs: that ringSeconds() is honest (the sound has died away by then, so the fade cuts nothing a
// listener would miss, and a ring or an echo is not cut before), that the output is then exactly 0.0f on both sides,
// that the effect is not called again until sound returns, and that it then sounds as a new one does.
//
// The settings are chosen for short rings: a delay rings for its echo time times 1 + 3 / -log10(feedback), which at
// 2 s and 95 % is four and a half minutes. That is right, and its figure is checked without being rendered; one case
// renders a long ring to its end, 34 s of a delay at 95 %, in large blocks.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

#include "effects/effect_kinds.h"
#include "effects/effect_pool.h"
#include "effects/idle_gate.h"
#include "real_effects.h"
#include "tembra_engine.h"
#include "test_effects.h"

using namespace tembra::testfx;
using tembra::fx::EffectPool;

namespace {

constexpr uint32_t kRate = 48000;
constexpr uint32_t kBlock = 256;
constexpr uint32_t kRampFrames = 480;   // an effect's 10 ms on its way into a rack
constexpr uint32_t kFadeFrames = 960;   // the gate's 20 ms
constexpr float kNoisePeak = 0.2f;      // pink noise at -14 dBFS peak, -26 dBFS rms

struct Ring {
    uint32_t kind;
    std::vector<float> values;
    bool rings;  // its sound goes on after the input stops (a reverb's ring, a delay's echoes)
};

/** Each kind at settings that are heard and whose ring is short. */
std::vector<Ring> shortRings() {
    using namespace tembra::fx;
    std::vector<Ring> all;
    all.push_back({TEMBRA_EFFECT_DISTORTION, defaultsOf(TEMBRA_EFFECT_DISTORTION), false});  // Tube: the blocker's 55 ms

    std::vector<float> eqValues = defaultsOf(TEMBRA_EFFECT_EQ);
    eqValues[eq::kType] = static_cast<float>(eq::kLowCut);  // 120 Hz at 24 dB/oct: two sections
    eqValues[eq::kFrequencyHz] = 120.0f;
    eqValues[eq::kSlope] = static_cast<float>(eq::kDb24);
    eqValues[eq::kPerBand + eq::kFrequencyHz] = 1000.0f;  // a bell of +6 dB, Q 2
    eqValues[eq::kPerBand + eq::kGainDb] = 6.0f;
    eqValues[eq::kPerBand + eq::kWidth] = 2.0f;
    eqValues[3 * eq::kPerBand + eq::kGainDb] = 3.0f;  // the high shelf
    all.push_back({TEMBRA_EFFECT_EQ, eqValues, false});

    std::vector<float> compressorValues = defaultsOf(TEMBRA_EFFECT_COMPRESSOR);
    compressorValues[compressor::kThresholdDb] = -40.0f;
    compressorValues[compressor::kReleaseMs] = 50.0f;  // four releases: 0.2 s
    all.push_back({TEMBRA_EFFECT_COMPRESSOR, compressorValues, false});

    std::vector<float> reverbValues = defaultsOf(TEMBRA_EFFECT_REVERB);
    reverbValues[reverb::kDecaySeconds] = 0.3f;
    reverbValues[reverb::kPreDelayMs] = 10.0f;
    reverbValues[reverb::kMix] = 0.5f;
    all.push_back({TEMBRA_EFFECT_REVERB, reverbValues, true});

    std::vector<float> delayValues = defaultsOf(TEMBRA_EFFECT_DELAY);
    delayValues[delay::kSync] = 0.0f;
    delayValues[delay::kTimeMs] = 60.0f;  // eleven echoes down to -60 dB: 0.66 s
    delayValues[delay::kFeedback] = 0.5f;
    delayValues[delay::kMix] = 0.5f;
    all.push_back({TEMBRA_EFFECT_DELAY, delayValues, true});
    return all;
}

uint32_t addReal(RackBench& bench, uint32_t kind, const std::vector<float>& values, Probe* probe) {
    uint32_t handle = 0;
    REQUIRE(bench.pool->adoptForTest(std::make_unique<WatchedEffect>(kind, probe), values.data(), static_cast<uint32_t>(values.size()), handle) == TEMBRA_OK);
    return handle;
}

bool allEqual(const std::vector<float>& samples, float value) {
    return std::all_of(samples.begin(), samples.end(), [value](float sample) { return sample == value; });
}

/** [frames] rounded up to whole blocks of [block]. */
uint32_t wholeBlocks(uint32_t frames, uint32_t block) { return (frames + block - 1) / block * block; }

}  // namespace

TEST_CASE("each of the five effects: exact zeros after its ring, half a second and the 20 ms fade, and no call until sound returns", "[effects][idle]") {
    for (const Ring& ringCase : shortRings()) {
        INFO(nameOf(ringCase.kind));
        RackBench bench;
        Probe probe;
        const uint32_t handle = addReal(bench, ringCase.kind, ringCase.values, &probe);
        REQUIRE(bench.chain({handle}) == TEMBRA_OK);

        // A new effect holds nothing: silence does not wake it.
        CHECK(allEqual(bench.run(2 * kRampFrames, kBlock, silence), 0.0f));
        CHECK(probe.processCalls == 0);
        CHECK(bench.rack.idle());

        // Half a second of pink noise.
        PinkNoise noise(0x1d1e + ringCase.kind, kNoisePeak);
        const auto sound = [&noise](uint64_t) { return noise.next(); };
        const std::vector<float> during = bench.run(24000, kBlock, sound);
        const float loud = peakOf(during);
        REQUIRE(loud > 0.01f);
        CHECK_FALSE(bench.rack.idle());
        CHECK(probe.frames == 24000);

        const double ring = bench.slot(handle).effect->ringSeconds();
        CAPTURE(ring);
        REQUIRE(ring > 0.0);
        REQUIRE(ring < 1.0);
        const uint32_t ringFrames = static_cast<uint32_t>(std::ceil(ring * kRate));
        const uint32_t holdFrames = static_cast<uint32_t>(std::ceil((ring + tembra::fx::IdleGate::kHoldSeconds) * kRate));

        // Silence. The gate lets the ring and the half second pass, then fades over 20 ms.
        const uint64_t framesAtSilence = probe.frames;
        const uint32_t untilZero = holdFrames + kFadeFrames;
        const std::vector<float> after = bench.run(wholeBlocks(untilZero, kBlock) + kBlock, kBlock, silence);
        const std::vector<float> afterRight = bench.right;
        if (ringCase.rings) {
            // The ring is not cut: it sounds on after the input has stopped.
            CHECK(peakOf(after, 0, ringFrames / 2) > 0.02f * loud);
        }
        // ringSeconds() is honest: by then the sound has died away, 50 dB under what it was (the reverb's fall is
        // allowed 15 % around its Decay, SC-003), so what the gate fades half a second later is nothing one hears.
        CHECK(peakOf(after, ringFrames, holdFrames - kBlock) <= 3.2e-3f * loud);
        CHECK(peakOf(afterRight, ringFrames, holdFrames - kBlock) <= 3.2e-3f * loud);
        // Exact silence from the end of the fade on, on both sides.
        bool zeros = true;
        for (size_t i = untilZero; i < after.size(); ++i) zeros = zeros && after[i] == 0.0f && afterRight[i] == 0.0f;
        CHECK(zeros);
        CHECK(bench.slot(handle).gate.idle());
        CHECK(bench.rack.idle());
        // It was processed for the ring, the half second and the fade, to the edge of a block, and reset when it went idle.
        const uint64_t processed = probe.frames - framesAtSilence;
        CHECK(processed >= holdFrames + kFadeFrames - kBlock);
        CHECK(processed <= wholeBlocks(holdFrames + kFadeFrames, kBlock));
        CHECK(probe.resets >= 1);

        // Idle: a second of silence is exact zeros and not one call, even when the rack is asked to process it.
        const int calls = probe.processCalls;
        bench.alwaysProcess = true;
        CHECK(allEqual(bench.run(kRate, kBlock, silence), 0.0f));
        CHECK(allEqual(bench.right, 0.0f));
        CHECK(probe.processCalls == calls);

        // Sound returns: it plays through the effect at once, and what comes out is, bit for bit, what a new effect
        // makes of the same sound (it went idle through reset(), so nothing of before is in it).
        RackBench fresh;
        Probe freshProbe;
        const uint32_t freshHandle = addReal(fresh, ringCase.kind, ringCase.values, &freshProbe);
        REQUIRE(fresh.chain({freshHandle}) == TEMBRA_OK);
        fresh.run(2 * kRampFrames, kBlock, silence);
        PinkNoise again(0xbac + ringCase.kind, kNoisePeak);
        PinkNoise againForFresh(0xbac + ringCase.kind, kNoisePeak);
        const std::vector<float> back = bench.run(9600, kBlock, [&again](uint64_t) { return again.next(); });
        const std::vector<float> backRight = bench.right;
        const std::vector<float> first = fresh.run(9600, kBlock, [&againForFresh](uint64_t) { return againForFresh.next(); });
        CHECK(probe.processCalls > calls);
        CHECK_FALSE(bench.rack.idle());
        CHECK(peakOf(back) > 0.01f);
        CHECK(back == first);
        CHECK(backRight == fresh.right);
    }
}

TEST_CASE("a delay at 95 % feedback rings for its hundred and thirty-five echoes, is not cut, and is then exact silence", "[effects][idle][long]") {
    using namespace tembra::fx;
    // The figure for the longest ring there is, without rendering it: 2 s between echoes at 95 %.
    {
        DelayEffect longest;
        longest.prepare(kRate);
        std::vector<float> values = defaultsOf(TEMBRA_EFFECT_DELAY);
        values.resize(kMaxParams, 0.0f);
        values[delay::kSync] = 0.0f;
        values[delay::kTimeMs] = 2000.0f;
        values[delay::kFeedback] = 0.95f;
        longest.apply(values.data());
        const double expected = 2.0 * (1.0 + 3.0 / -std::log10(0.95));  // 271 s
        CHECK(std::fabs(longest.ringSeconds() - expected) < 0.01);
        CHECK(longest.ringSeconds() > 270.0);
    }

    // Rendered to its end: a quarter of a second between echoes at 95 %, no damping.
    const uint32_t block = 4096;
    RackBench bench;
    Probe probe;
    std::vector<float> values = defaultsOf(TEMBRA_EFFECT_DELAY);
    values[delay::kSync] = 0.0f;
    values[delay::kTimeMs] = 250.0f;
    values[delay::kFeedback] = 0.95f;
    values[delay::kDamping] = 0.0f;
    values[delay::kMix] = 0.5f;
    const uint32_t handle = addReal(bench, TEMBRA_EFFECT_DELAY, values, &probe);
    REQUIRE(bench.chain({handle}) == TEMBRA_OK);
    bench.run(block, block, silence);  // racked and wholly in before the sound

    // A burst of a tenth of a second.
    PinkNoise noise(0x10f6, kNoisePeak);
    const std::vector<float> burst = bench.run(4800, block, [&noise](uint64_t) { return noise.next(); });
    const float loud = peakOf(burst);
    REQUIRE(loud > 0.05f);
    const double ring = bench.slot(handle).effect->ringSeconds();
    CAPTURE(ring);
    CHECK(std::fabs(ring - 0.25 * (1.0 + 3.0 / -std::log10(0.95))) < 0.01);  // 33.9 s
    const uint32_t holdFrames = static_cast<uint32_t>(std::ceil((ring + IdleGate::kHoldSeconds) * kRate));

    // Thirty seconds on, the hundred and twentieth echo sounds at 0.95 to the 119th of the first. (At Mix 50 % the
    // burst left at half its level and so does each echo: the first echo is as loud as the burst was heard.)
    const uint32_t thirty = 30 * kRate;
    std::vector<float> after = bench.run(thirty, block, silence);
    CHECK_FALSE(bench.rack.idle());
    const float lateEcho = peakOf(after, thirty - 12000, thirty);  // the last quarter second holds that one echo whole
    const float expectedEcho = loud * static_cast<float>(std::pow(0.95, 119.0));
    CAPTURE(lateEcho, expectedEcho);
    CHECK(lateEcho > 0.0f);
    CHECK(std::fabs(lateEcho / expectedEcho - 1.0f) < 0.01f);

    // To the ring's end, the half second and the fade: exact silence, idle, and not a call more.
    const uint32_t untilZero = holdFrames + kFadeFrames;
    REQUIRE(untilZero > thirty);
    const std::vector<float> rest = bench.run(wholeBlocks(untilZero - thirty, block) + block, block, silence);
    after.insert(after.end(), rest.begin(), rest.end());
    bool zeros = true;
    for (size_t i = untilZero; i < after.size(); ++i) zeros = zeros && after[i] == 0.0f;
    CHECK(zeros);
    // What the fade took away had died away: the echoes of the half second before it are 60 dB under the first.
    CHECK(peakOf(after, holdFrames - 24000, holdFrames - block) <= 1.1e-3f * loud);
    CHECK(peakOf(after, holdFrames - 24000, holdFrames - block) > 0.0f);  // and they were still there: not cut early
    CHECK(bench.rack.idle());
    const int calls = probe.processCalls;
    bench.alwaysProcess = true;
    CHECK(allEqual(bench.run(kRate, block, silence), 0.0f));
    CHECK(probe.processCalls == calls);
}
