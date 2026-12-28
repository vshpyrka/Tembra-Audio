// The curves' render cost (feature 015; contracts/perf-instrumentation.md "Engine timing"; FR-052): 256-frame blocks
// of one track whose volume, pan and eight settings of four effects each follow a curve that moves for the whole run,
// each block inside the engine.automationRender trace scope. That scope is written here and nowhere else: the
// renderer, the strips' followers and the effects' feeds never trace (Principle I; trace_poison_test holds them to
// it), so this test is the section's one emitter.
//
// What is timed is what the audio callback does for that track in one block: the take of the table, the strip stepped
// on the 32-frame grid with the pan law run at every step, the rack's four effects asked at each of their control
// ticks and working out again what the moved settings feed (the distortion's curve, a band's coefficients, the
// compressor's knee, the reverb's absorption), and the master bus, through the renderer's whole block with
// flush-to-zero set as EngineCore::onRender sets it. The clip's samples are streamed between the blocks, outside the
// timed stretch.
//
// The same track is timed twice more: with each of the ten curves flat, and with no curve at all and the flat curves'
// values as the plain settings. A curve whose setting does not change costs what the plain setting costs (FR-052): a
// flat curve steps no strip and feeds no effect, which is asserted, and the three rows are printed for the evidence.
//
// How a block is taken: as drum_timing_test does, the blocks are run again, up to three passes, from the same start
// through a new renderer, and each block counts at its quickest; a block the scheduler took the thread away from is
// quick in another pass, one that is slow for what it computes is slow in every pass. A pass whose mean is already
// inside the bound ends the measurement.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <numeric>
#include <vector>

#include "automation_harness.h"
#include "effects/effect_kinds.h"
#include "effects/effect_pool.h"
#include "effects/flush_denormals.h"
#include "renderer_harness.h"
#include "tembra_engine.h"
#include "tembra_trace.h"
#include "tembra_trace_names.h"

using namespace tembra::autofx;
using tembra::fx::EffectPool;
using tembra::harness::kLongSource;

namespace {

constexpr uint32_t kRate = 48000;
constexpr uint32_t kBlockFrames = 256;
constexpr uint32_t kBlocks = 2000;  // 10.7 s: 21 beats at the rig's 120 BPM
constexpr uint32_t kPasses = 3;
constexpr double kBlockMicros = 1e6 * kBlockFrames / kRate;  // 5 333 us
/** The curves reach this far: beyond the last block's beat. */
constexpr uint32_t kBeats = 24;

/** The bound on the mean block, as a share of its period: four times wider on a hosted runner, as the other timing tests widen. */
double meanBound() { return std::getenv("GITHUB_ACTIONS") != nullptr ? 4.0 * 0.05 : 0.05; }

/** What the track's curves do in a run. */
enum class Curves {
    Moving,  // each goes between its two values and back every four beats
    Flat,    // each rests on its first value
    None,    // no curve: the flat curves' values are the plain settings
};

/** The track's rack. */
constexpr uint32_t kRack[4] = {TEMBRA_EFFECT_DISTORTION, TEMBRA_EFFECT_EQ, TEMBRA_EFFECT_COMPRESSOR, TEMBRA_EFFECT_REVERB};

/** One setting of the rack under a curve: where it rests and where it reaches, by the law the app gives its control. */
struct Knob {
    uint32_t place;  // of its effect in the rack
    uint32_t param;
    uint32_t law;
    float rest;
    float reach;
};

const Knob kKnobs[8] = {
    {0, tembra::fx::distortion::kDrive, TEMBRA_LAW_LINEAR, 0.2f, 0.8f},
    {0, tembra::fx::distortion::kOutputDb, TEMBRA_LAW_LINEAR, -12.0f, -3.0f},
    {1, tembra::fx::eq::kPerBand * 1 + tembra::fx::eq::kFrequencyHz, TEMBRA_LAW_LOGARITHMIC, 200.0f, 3200.0f},
    {1, tembra::fx::eq::kPerBand * 1 + tembra::fx::eq::kGainDb, TEMBRA_LAW_LINEAR, -9.0f, 6.0f},
    {2, tembra::fx::compressor::kThresholdDb, TEMBRA_LAW_LINEAR, -30.0f, -12.0f},
    {2, tembra::fx::compressor::kMakeupDb, TEMBRA_LAW_LINEAR, 2.0f, 8.0f},
    {3, tembra::fx::reverb::kDecaySeconds, TEMBRA_LAW_LOGARITHMIC, 0.8f, 3.0f},
    {3, tembra::fx::reverb::kMix, TEMBRA_LAW_LINEAR, 0.1f, 0.5f},
};

/** A value of a curve with the travel of its control there. */
struct End {
    float value;
    float travel;
};

/** The fader at -6 dB and at +2 dB, on either side of the taper's knot at 0 dB. */
constexpr End kVolumeRest{0.501187234f, 0.6f};
constexpr End kVolumeReach{1.25892541f, 0.8f};
/** The pan a little right of the centre, and far left. */
constexpr End kPanRest{0.3f, 0.65f};
constexpr End kPanReach{-0.8f, 0.1f};

/** The travel at which a control with [law] over [range] has [value]. */
float travelOf(uint32_t law, float value, const tembra::fx::ParamRange& range) {
    if (law == TEMBRA_LAW_LOGARITHMIC) {
        return static_cast<float>(std::log(static_cast<double>(value) / static_cast<double>(range.min)) / std::log(static_cast<double>(range.max) / static_cast<double>(range.min)));
    }
    return (value - range.min) / (range.max - range.min);
}

/** A curve's points: at [rest] for the whole run, or from [rest] to [reach] and back, a point every two beats. */
std::vector<tembra_automation_point> pointsOf(Curves curves, End rest, End reach) {
    std::vector<tembra_automation_point> points;
    for (uint32_t beat = 0; beat <= kBeats; beat += 2) {
        const End& end = curves == Curves::Moving && beat % 4 == 2 ? reach : rest;
        points.push_back(point(static_cast<double>(beat), end.value, end.travel));
    }
    return points;
}

/** The track's clip: a 220 Hz tone at -12 dBFS for the four effects to work on. */
float toneAt(int64_t frame, uint32_t) {
    const double turn = static_cast<double>(frame % static_cast<int64_t>(kRate)) / kRate;
    return 0.25f * static_cast<float>(std::sin(2.0 * 3.14159265358979323846 * 220.0 * turn));
}

/** What a pass saw beside its times. */
struct Seen {
    uint32_t curves = 0;  // the entries of the table the callback applied
    uint32_t steps = 0;   // the strip's steps on the 32-frame grid
    uint32_t fed = 0;     // the effects whose feed was moving a setting in the last block
    uint32_t late = 0;    // sudden changes written late: there is none to write
};

struct Timing {
    double meanMicros = 0.0;
    double largestMicros = 0.0;
    Seen seen;
    double meanShare() const { return meanMicros / kBlockMicros; }
    double largestShare() const { return largestMicros / kBlockMicros; }
};

/** One pass: a new renderer playing the track from the start; block i's time goes into [micros][i] where it is the quickest so far. */
Seen timePass(Curves curves, std::vector<double>& micros) {
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, toneAt);
    rig.h.arrange({{0, tone, 0.0, 0, kLongSource}}, 1);

    // The four effects, each with the resting values of its two settings as its plain ones: the three runs differ by
    // their curves alone.
    uint32_t rack[4] = {};
    for (uint32_t place = 0; place < 4; ++place) {
        const uint32_t kind = kRack[place];
        std::vector<float> values(tembra::fx::paramCount(kind));
        for (uint32_t i = 0; i < values.size(); ++i) values[i] = tembra::fx::paramRange(kind, i).fallback;
        for (const Knob& knob : kKnobs) {
            if (knob.place == place) values[knob.param] = knob.rest;
        }
        REQUIRE(rig.pool->create(kind, values.data(), static_cast<uint32_t>(values.size()), rack[place]) == TEMBRA_OK);
    }
    REQUIRE(rig.pool->setRack(0, rack, 4) == TEMBRA_OK);

    if (curves == Curves::None) {
        REQUIRE(rig.renderer().mixParams().setTrack(0, kVolumeRest.value, kPanRest.value, true));
    } else {
        rig.set(volume(0, 0), pointsOf(curves, kVolumeRest, kVolumeReach));
        rig.set(pan(0, 0), pointsOf(curves, kPanRest, kPanReach));
        for (const Knob& knob : kKnobs) {
            const tembra::fx::ParamRange range = tembra::fx::paramRange(kRack[knob.place], knob.param);
            const End rest{knob.rest, travelOf(knob.law, knob.rest, range)};
            const End reach{knob.reach, travelOf(knob.law, knob.reach, range)};
            rig.set(curve(0, TEMBRA_AUTOMATION_EFFECT, 0, rack[knob.place], knob.param, knob.law, range.min, range.max), pointsOf(curves, rest, reach));
        }
    }
    rig.play();

    std::vector<float> stereo(static_cast<size_t>(kBlockFrames) * 2);
    const tembra::fx::FlushDenormals flush;  // as the callback runs
    bool sounded = false;
    for (uint32_t i = 0; i < kBlocks; ++i) {
        double elapsed = 0.0;
        {
            TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_AUTOMATION_RENDER);
            const auto start = std::chrono::steady_clock::now();
            rig.renderer().render(stereo.data(), kBlockFrames);
            elapsed = std::chrono::duration<double, std::micro>(std::chrono::steady_clock::now() - start).count();
        }
        micros[i] = std::min(micros[i], elapsed);
        for (const float sample : stereo) sounded = sounded || sample != 0.0f;
        rig.h.streamer().serviceOnce();  // the clip's next samples, between two callbacks
    }
    REQUIRE(sounded);  // the track played: the time is its own
    REQUIRE(rig.renderer().starvation() == 0);

    Seen seen;
    seen.curves = rig.renderer().automationCurvesMax();
    seen.steps = rig.renderer().followerForTest(0).steps();
    for (const uint32_t handle : rack) {
        if (rig.pool->slot(EffectPool::slotOf(handle)).feed.moving()) ++seen.fed;
    }
    seen.late = rig.renderer().automationLate();
    return seen;
}

Timing timeTrack(Curves curves) {
    std::vector<double> micros(kBlocks, std::numeric_limits<double>::infinity());
    Timing timing;
    for (uint32_t pass = 0; pass < kPasses; ++pass) {
        timing.seen = timePass(curves, micros);
        timing.meanMicros = std::accumulate(micros.begin(), micros.end(), 0.0) / kBlocks;
        if (timing.meanShare() <= meanBound()) break;
    }
    timing.largestMicros = *std::max_element(micros.begin(), micros.end());
    return timing;
}

void printRow(const char* what, const Timing& timing) {
    std::printf("| %s | %.1f | %.2f %% | %.1f | %.2f %% |\n", what, timing.meanMicros, 100.0 * timing.meanShare(), timing.largestMicros,
                100.0 * timing.largestShare());
}

}  // namespace

TEST_CASE("one track with moving curves on its volume, its pan and eight settings of four effects: the mean 256-frame block under 5 % of its period", "[automation][timing]") {
    const Timing moving = timeTrack(Curves::Moving);
    CAPTURE(moving.meanMicros, moving.largestMicros, kBlockMicros);
    CHECK(moving.meanShare() <= meanBound());  // 0.27 ms of the block's 5.33 ms
    // The time is that of curves that move: all ten were applied, the strip ran in steps in every block, and each of
    // the four effects was asked at its ticks to the last block.
    CHECK(moving.seen.curves == 10);
    CHECK(moving.seen.steps >= kBlocks);
    CHECK(moving.seen.fed == 4);
    CHECK(moving.seen.late == 0);
}

TEST_CASE("moving curves, flat curves and no curve: the table of a 256-frame block's cost, and a flat curve steps and feeds nothing", "[automation][timing]") {
    // Printed for specs/015-automation/evidence/automation-render.md: microseconds and the share of the block's
    // 5 333 us, over 2 000 blocks, each at its quickest of up to three passes.
    const Timing moving = timeTrack(Curves::Moving);
    const Timing flat = timeTrack(Curves::Flat);
    const Timing none = timeTrack(Curves::None);
    std::printf("\n| One track with four effects | mean, us | mean, of the block | largest, us | largest, of the block |\n");
    std::printf("|---|---|---|---|---|\n");
    printRow("Moving curves on its volume, its pan and eight settings", moving);
    printRow("The same ten curves, flat", flat);
    printRow("No curve, the flat curves' values as plain settings", none);
    std::printf("\n");
    std::fflush(stdout);
    CHECK(moving.meanShare() <= meanBound());
    // FR-052: a flat curve is applied and costs the plain setting's work. The strip is given its values as a setter
    // gives them and is never stepped, and no effect is asked at a control tick.
    CHECK(flat.seen.curves == 10);
    CHECK(flat.seen.steps == 0);
    CHECK(flat.seen.fed == 0);
    CHECK(flat.seen.late == 0);
    CHECK(flat.meanShare() <= meanBound());
    CHECK(none.seen.curves == 0);
    CHECK(none.seen.steps == 0);
    CHECK(none.seen.fed == 0);
    CHECK(none.meanShare() <= meanBound());
}
