// The pattern render's cost (feature 014, T132; contracts/perf-instrumentation.md "Engine timing"): 256-frame blocks of
// one drum track whose four-bar pattern has every step filled with all eight sounds, at 240 BPM and swing 100, each
// inside the engine.patternRender trace scope. That scope is written here and nowhere else: the renderer, the scheduler
// and the voices never trace (Principle I; trace_poison_test holds them to it), so this test is the section's one
// emitter.
//
// What is timed is what the audio callback does for the drums in one block: the scheduler's walk of the table, the
// voices it starts and every voice it mixes, through the renderer's whole block (the master bus included, a constant
// beside the drums). 240 BPM puts a step every 3 000 frames, so most blocks hold one step's eight hits and every block
// mixes the eight voices still sounding.
//
// How a block is taken: as effect_timing_test does, the blocks are run again, up to three passes, from the same start
// through a new renderer, and each block counts at its quickest; a block the scheduler took the thread away from is
// quick in another pass, one that is slow for what it computes is slow in every pass. A pass whose mean is already
// inside the bound ends the measurement.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <memory>
#include <numeric>
#include <vector>

#include "drum_fixtures.h"
#include "drum_harness.h"
#include "tembra_trace.h"
#include "tembra_trace_names.h"

using namespace tembra::drumfx;
using tembra::harness::tempoOf;

namespace {

constexpr uint32_t kRate = 48000;
constexpr uint32_t kBlockFrames = 256;
constexpr uint32_t kBlocks = 2000;  // 10.7 s: 42 beats, more than ten passes of the four bars
constexpr uint32_t kPasses = 3;
constexpr double kBpm = 240.0;
constexpr uint32_t kSwing = 100;
constexpr double kBlockMicros = 1e6 * kBlockFrames / kRate;  // 5 333 us

/** The bound on the mean block, as a share of its period: four times wider on a hosted runner, as the other timing tests widen. */
double meanBound() { return std::getenv("GITHUB_ACTIONS") != nullptr ? 4.0 * 0.05 : 0.05; }

struct Timing {
    double meanMicros = 0.0;
    double largestMicros = 0.0;
    uint64_t lateHits = 0;
    double meanShare() const { return meanMicros / kBlockMicros; }
    double largestShare() const { return largestMicros / kBlockMicros; }
};

/** [tracks] drum tracks, each with one clip of a four-bar pattern whose every step holds all eight sounds, swing 100. */
std::unique_ptr<tembra_drum_table> fullTable(uint32_t tracks) {
    auto table = makeTable(kFourFour, 1);
    for (uint32_t track = 0; track < tracks; ++track) {
        drumTrack(*table, track, track + 1, track % 2, kSwing);
        tembra_pattern_clip& clip = addClip(*table, track, 0.0, 1024.0, 0.0, 4);
        for (uint32_t bar = 0; bar < 4; ++bar) {
            for (uint32_t step = 0; step < 16; ++step) {
                for (uint32_t sound = 0; sound < TEMBRA_DRUM_SOUNDS; ++sound) setStep(clip, bar, step, sound, 1u + (bar + step + sound) % 3u);
            }
        }
    }
    return table;
}

/** One pass: a new renderer playing [tracks] full tracks from the start; block i's time goes into [micros][i] where it is the quickest so far. */
uint64_t timePass(uint32_t tracks, std::vector<double>& micros) {
    DrumHarness d(tracks, kBpm);
    const auto table = fullTable(tracks);
    d.publish(*table);
    d.h.play(tempoOf(kBpm));
    std::vector<float> stereo(static_cast<size_t>(kBlockFrames) * 2);
    bool sounded = false;
    for (uint32_t i = 0; i < kBlocks; ++i) {
        double elapsed = 0.0;
        {
            TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_PATTERN_RENDER);
            const auto start = std::chrono::steady_clock::now();
            d.renderer().render(stereo.data(), kBlockFrames);
            elapsed = std::chrono::duration<double, std::micro>(std::chrono::steady_clock::now() - start).count();
        }
        micros[i] = std::min(micros[i], elapsed);
        for (const float sample : stereo) sounded = sounded || sample != 0.0f;
    }
    REQUIRE(sounded);  // the drums played: the time is theirs
    REQUIRE(d.renderer().drumState().table_version == 1);
    return d.renderer().lateHits();
}

Timing timeTracks(uint32_t tracks) {
    std::vector<double> micros(kBlocks, std::numeric_limits<double>::infinity());
    Timing timing;
    for (uint32_t pass = 0; pass < kPasses; ++pass) {
        timing.lateHits = std::max(timing.lateHits, timePass(tracks, micros));
        timing.meanMicros = std::accumulate(micros.begin(), micros.end(), 0.0) / kBlocks;
        if (timing.meanShare() <= meanBound()) break;
    }
    timing.largestMicros = *std::max_element(micros.begin(), micros.end());
    return timing;
}

void printRow(uint32_t tracks, const Timing& timing) {
    std::printf("| %u | %.1f | %.2f %% | %.1f | %.2f %% |\n", tracks, timing.meanMicros, 100.0 * timing.meanShare(), timing.largestMicros,
                100.0 * timing.largestShare());
}

}  // namespace

TEST_CASE("one drum track with every step of four bars filled at 240 BPM and swing 100: the mean 256-frame block under 5 % of its period", "[drums][timing]") {
    const Timing one = timeTracks(1);
    CAPTURE(one.meanMicros, one.largestMicros, kBlockMicros);
    CHECK(one.meanShare() <= meanBound());  // 0.27 ms of the block's 5.33 ms
    CHECK(one.lateHits == 0);
}

TEST_CASE("one and four such tracks: the table of a 256-frame block's cost", "[drums][timing]") {
    // Printed for specs/014-drum-sequencer/evidence/pattern-render.md (T137): microseconds and the share of the
    // block's 5 333 us, over 2 000 blocks, each at its quickest of up to three passes.
    const Timing one = timeTracks(1);
    const Timing four = timeTracks(4);
    std::printf("\n| Drum tracks | mean, us | mean, of the block | largest, us | largest, of the block |\n");
    std::printf("|---|---|---|---|---|\n");
    printRow(1, one);
    printRow(4, four);
    std::printf("\n");
    std::fflush(stdout);
    CHECK(one.meanShare() <= meanBound());
    CHECK(four.lateHits == 0);
}
