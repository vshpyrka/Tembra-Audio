// The cost of a rack (feature 013, T022; contracts/perf-instrumentation.md "Engine timing"): one 256-frame block through the
// five effects at their defaults inside the engine.rackProcess trace scope, and each effect alone.
//
// What is timed is what the audio callback does for one rack in one render block: the pool's table read, the rack's
// prepare() (one version compare per effect), its process() over 256 frames and the pool's endBlock(), with
// flush-to-zero set as EngineCore::onRender sets it. The noise is made outside the timed stretch.
//
// How the worst block is taken. The bound is on the code, and this test runs on a machine that does other things: a
// block during which the scheduler took the thread away measures the scheduler. So the 2 000 blocks are run again, up
// to three times in all, with the same noise through a new rack each time (the same work, block for block), and each
// block counts at its quickest. A block that is slow because of what it computes is slow every time; one that was
// interrupted is not. A pass whose worst block is already inside the bound ends the measurement.
//
// The default equaliser is flat: it passes its input untouched and costs next to nothing. So that the bound is not
// kept by an effect that does no work, it is also held for the reference chain's presets, where all five work
// (Vocal Presence has four bands sounding).
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <memory>
#include <string>
#include <vector>

#include "effects/effect_kinds.h"
#include "effects/effect_pool.h"
#include "effects/flush_denormals.h"
#include "real_effects.h"
#include "tembra_engine.h"
#include "tembra_trace.h"
#include "tembra_trace_names.h"
#include "test_effects.h"

using namespace tembra::testfx;

namespace {

constexpr uint32_t kRate = 48000;
constexpr uint32_t kBlockFrames = 256;
constexpr uint32_t kBlocks = 2000;
constexpr uint32_t kPasses = 3;
constexpr double kBlockMicros = 1e6 * kBlockFrames / kRate;  // 5 333 us
constexpr float kNoisePeak = 0.5f;                            // pink noise at -6 dBFS peak, -18 dBFS rms

struct Link {
    uint32_t kind;
    std::vector<float> values;
};

struct Timing {
    double medianMicros = 0.0;
    double worstMicros = 0.0;
    double medianShare() const { return medianMicros / kBlockMicros; }
    double worstShare() const { return worstMicros / kBlockMicros; }
};

/** The two bounds as shares of a block: four times wider on a hosted runner, as the mixer's timing test widens. */
double widened(double share) { return std::getenv("GITHUB_ACTIONS") != nullptr ? 4.0 * share : share; }
double medianBound() { return widened(0.10); }
double worstBound() { return widened(0.50); }

/** One pass: a new rack of [chain], forty blocks to settle, then [micros][i] takes block i's time where it is the quickest so far. */
void timePass(const std::vector<Link>& chain, std::vector<double>& micros) {
    RackBench bench;
    std::vector<uint32_t> handles;
    for (const Link& link : chain) {
        uint32_t handle = 0;
        REQUIRE(bench.pool->create(link.kind, link.values.data(), static_cast<uint32_t>(link.values.size()), handle) == TEMBRA_OK);
        handles.push_back(handle);
    }
    REQUIRE(bench.pool->setRack(0, handles.data(), static_cast<uint32_t>(handles.size())) == TEMBRA_OK);

    PinkNoise noise(0x71e, kNoisePeak);
    std::vector<float> stereo(static_cast<size_t>(kBlockFrames) * 2);
    const tembra::fx::FlushDenormals flush;  // as the callback runs (research R13)
    for (uint32_t i = 0; i < 40; ++i) {
        noise.fill(stereo.data(), kBlockFrames);
        bench.block(stereo.data(), kBlockFrames);
    }
    for (uint32_t i = 0; i < kBlocks; ++i) {
        noise.fill(stereo.data(), kBlockFrames);
        double elapsed = 0.0;
        {
            TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_RACK_PROCESS);
            const auto start = std::chrono::steady_clock::now();
            bench.block(stereo.data(), kBlockFrames);
            elapsed = std::chrono::duration<double, std::micro>(std::chrono::steady_clock::now() - start).count();
        }
        micros[i] = std::min(micros[i], elapsed);
    }
    REQUIRE(allFinite(stereo));
    REQUIRE(peakOf(stereo) > 0.0f);  // sound went through: the rack worked
}

/** kBlocks blocks through a rack of [chain]: the median block and the worst, each block at its quickest of up to kPasses passes. */
Timing timeRack(const std::vector<Link>& chain) {
    std::vector<double> micros(kBlocks, std::numeric_limits<double>::infinity());
    Timing timing;
    for (uint32_t pass = 0; pass < kPasses; ++pass) {
        timePass(chain, micros);
        timing.worstMicros = *std::max_element(micros.begin(), micros.end());
        if (timing.worstShare() <= worstBound()) break;
    }
    std::vector<double> sorted = micros;
    std::sort(sorted.begin(), sorted.end());
    timing.medianMicros = 0.5 * (sorted[kBlocks / 2 - 1] + sorted[kBlocks / 2]);
    return timing;
}

std::vector<Link> fiveAtDefaults() {
    std::vector<Link> chain;
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) chain.push_back({kind, defaultsOf(kind)});
    return chain;
}

std::vector<Link> referenceChain() {
    std::vector<Link> chain;
    for (const ChainLink& link : kReferenceChain) {
        chain.push_back({link.kind, presetOf(link.kind, link.preset)});
        REQUIRE(chain.back().values.size() == tembra::fx::paramCount(link.kind));  // the fixtures hold the preset
    }
    return chain;
}

void printRow(const std::string& what, const Timing& timing) {
    std::printf("| %s | %.1f | %.2f %% | %.1f | %.2f %% |\n", what.c_str(), timing.medianMicros, 100.0 * timing.medianShare(), timing.worstMicros,
                100.0 * timing.worstShare());
}

}  // namespace

TEST_CASE("one 256-frame block through a rack of the five effects: the median under 10 % of the block's duration and no block over 50 %", "[effects][timing]") {
    const Timing defaults = timeRack(fiveAtDefaults());
    CAPTURE(defaults.medianMicros, defaults.worstMicros, kBlockMicros);
    CHECK(defaults.medianShare() < medianBound());  // 0.53 ms of the block's 5.33 ms
    CHECK(defaults.worstShare() <= worstBound());

    // And with all five at work (the default equaliser is flat): the reference chain's presets.
    const Timing presets = timeRack(referenceChain());
    CAPTURE(presets.medianMicros, presets.worstMicros);
    CHECK(presets.medianShare() < medianBound());
    CHECK(presets.worstShare() <= worstBound());
}

TEST_CASE("each effect alone, and the rack of five: the table of one 256-frame block's cost", "[effects][timing]") {
    // Printed for specs/013-track-effects/evidence/engine-timing.md (T074): microseconds and the share of the block's
    // 5 333 us, over 2 000 blocks of pink noise at -18 dBFS rms.
    std::printf("\n| One 256-frame block through | median, us | median, of the block | worst, us | worst, of the block |\n");
    std::printf("|---|---|---|---|---|\n");
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
        INFO(nameOf(kind));
        const Timing alone = timeRack({{kind, defaultsOf(kind)}});
        printRow(std::string(nameOf(kind)) + ", defaults", alone);
        // One effect is at most the rack's bound: a rack may hold eight.
        CHECK(alone.medianShare() < medianBound());
        CHECK(alone.worstShare() <= worstBound());
    }
    const Timing eq = timeRack({{TEMBRA_EFFECT_EQ, presetOf(TEMBRA_EFFECT_EQ, "Vocal Presence")}});
    printRow("Parametric EQ, four bands sounding (Vocal Presence)", eq);
    CHECK(eq.medianShare() < medianBound());
    printRow("The rack of five, defaults", timeRack(fiveAtDefaults()));
    printRow("The rack of five, the reference chain's presets", timeRack(referenceChain()));
    std::printf("\n");
    std::fflush(stdout);
}
