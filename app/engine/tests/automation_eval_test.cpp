// A curve's value at a place (feature 015; contracts/engine-c-abi-v13.md, renderer rule 4;
// contracts/automation-sound-and-timing.md §1 and §2): curve_eval.h and travel_laws.h against the numbers the oracle
// wrote into fixtures/automation_fixtures.h, for the four laws, the eleven bends, a sudden change, the two ends and a
// stretch between equal values. A value at rest is the stored number, bit for bit; the fader's law answers a linear
// gain; the cursor walks forward with the place and is found again by a binary search of at most 12 steps; and
// movesIn and nextJump tell a follower whether a stretch of places holds one value and where a step must end.
#include <catch2/catch_test_macros.hpp>

#include <cmath>
#include <cstdint>
#include <cstring>
#include <limits>
#include <string>
#include <vector>

#include "automation/automation_curve.h"
#include "automation/curve_eval.h"
#include "automation/travel_laws.h"
#include "automation_harness.h"
#include "fixtures/automation_fixtures.h"
#include "tembra_engine.h"

using namespace tembra::automation;
using tembra::autofx::point;
using tembra::fixtures::AutomationCurveCase;
using tembra::fixtures::AutomationProbeRow;

namespace {

uint32_t bitsOf(float value) {
    uint32_t bits = 0;
    std::memcpy(&bits, &value, sizeof(bits));
    return bits;
}

/** A fixture's curve as the engine holds it: every point's value in the engine's unit. */
AutomationCurve curveOf(const AutomationCurveCase& row) {
    std::vector<tembra_automation_point> points;
    for (std::size_t i = 0; i < row.pointCount; ++i) {
        points.push_back(point(row.points[i].beats, row.points[i].engine, row.points[i].travel, row.points[i].bendX, row.points[i].bendY));
    }
    tembra_automation_curve header{};
    header.kind = TEMBRA_AUTOMATION_EFFECT;
    header.law = row.law;
    header.low = row.low;
    header.high = row.high;
    header.point_count = static_cast<uint32_t>(points.size());
    return AutomationCurve(header, points.data());
}

/**
 * The point whose stored number answers at [beats] where the value rests, by §1 read plainly: the first point before
 * it, the last point at or before the place otherwise (the later of two at one place; with [before] the earlier).
 */
std::size_t restingPoint(const AutomationCurveCase& row, double beats, bool before) {
    if (beats < row.points[0].beats) return 0;
    std::size_t i = 0;
    for (std::size_t k = 0; k < row.pointCount; ++k) {
        if (row.points[k].beats <= beats) i = k;
    }
    if (before && i > 0 && row.points[i].beats == beats && row.points[i - 1].beats == beats) return i - 1;
    return i;
}

/** A curve of [count] points a quarter of a beat apart on a linear scale, whose values alternate. */
AutomationCurve longCurve(uint32_t count) {
    std::vector<tembra_automation_point> points;
    for (uint32_t i = 0; i < count; ++i) points.push_back(tembra::autofx::linearPoint(static_cast<double>(i) * 0.25, i % 2 == 0 ? 0.25f : 0.75f));
    return AutomationCurve(tembra::autofx::masterVolume(count), points.data());
}

/** Before the first point, a ramp, a stretch between equal values, a sudden change, another flat stretch, a ramp. */
AutomationCurve shape() {
    const std::vector<tembra_automation_point> points{
        tembra::autofx::linearPoint(1.0, 0.2f), tembra::autofx::linearPoint(2.0, 0.6f), tembra::autofx::linearPoint(3.0, 0.6f),
        tembra::autofx::linearPoint(3.0, 0.3f), tembra::autofx::linearPoint(4.0, 0.3f), tembra::autofx::linearPoint(5.0, 0.9f),
    };
    return AutomationCurve(tembra::autofx::masterVolume(static_cast<uint32_t>(points.size())), points.data());
}

}  // namespace

TEST_CASE("valueAt answers every probe of the oracle's fixtures within its bound", "[automation][eval]") {
    REQUIRE(tembra::fixtures::kAutomationCurves.size() == 57);
    uint32_t probes = 0;
    uint32_t resting = 0;
    for (const AutomationCurveCase& row : tembra::fixtures::kAutomationCurves) {
        const AutomationCurve curve = curveOf(row);
        CurveCursor forward;
        for (std::size_t k = 0; k < row.probeCount; ++k) {
            const AutomationProbeRow& probe = row.probes[k];
            INFO(std::string(row.name) << " at " << probe.beats);
            // Three ways to the same place: the cursor walking on from the probe before, one that starts at the
            // curve's first stretch, and one that was last at the curve's end.
            CurveCursor fresh;
            CurveCursor back;
            (void)valueAt(curve, back, std::numeric_limits<double>::infinity());
            const float walked = valueAt(curve, forward, probe.beats);
            const float found = valueAt(curve, fresh, probe.beats);
            const float returned = valueAt(curve, back, probe.beats);
            CHECK(bitsOf(found) == bitsOf(walked));
            CHECK(bitsOf(returned) == bitsOf(walked));
            CHECK(std::fabs(static_cast<double>(walked) - probe.engine) <= probe.within);
            CurveCursor beforeCursor;
            const float before = valueBefore(curve, beforeCursor, probe.beats);
            CHECK(std::fabs(static_cast<double>(before) - probe.engineBefore) <= probe.within);
            if (probe.rest) {
                // At rest the answer is a point's stored number and never one that went through the travel and back.
                CHECK(bitsOf(walked) == bitsOf(row.points[restingPoint(row, probe.beats, false)].engine));
                CHECK(bitsOf(before) == bitsOf(row.points[restingPoint(row, probe.beats, true)].engine));
                ++resting;
            }
            ++probes;
        }
    }
    CHECK(probes > 57u * 33u);
    CHECK(resting > 57u * 2u);
}

TEST_CASE("the four laws take a travel to a value, and the fader's answers a linear gain", "[automation][eval][laws]") {
    CHECK(valueAt(TEMBRA_LAW_LINEAR, 0.25, -1.0f, 1.0f) == -0.5f);
    CHECK(valueAt(TEMBRA_LAW_LINEAR, 0.0, 0.2f, 10.0f) == 0.2f);
    CHECK(valueAt(TEMBRA_LAW_LINEAR, 1.0, 0.2f, 10.0f) == 10.0f);
    CHECK(std::fabs(valueAt(TEMBRA_LAW_LOGARITHMIC, 0.5, 20.0f, 20000.0f) - 632.455532f) < 1e-3f);  // the geometric middle
    CHECK(valueAt(TEMBRA_LAW_LOGARITHMIC, 0.0, 20.0f, 20000.0f) == 20.0f);
    CHECK(std::fabs(valueAt(TEMBRA_LAW_LOGARITHMIC, 1.0, 20.0f, 20000.0f) - 20000.0f) < 1e-2f);
    CHECK(std::fabs(valueAt(TEMBRA_LAW_RATIO_CUBIC, 0.5, 1.0f, 20.0f) - 3.375f) < 1e-6f);  // 1 + 0.125 * 19
    CHECK(valueAt(TEMBRA_LAW_RATIO_CUBIC, 1.0, 1.0f, 20.0f) == 20.0f);
    // The fader's knots as linear gains: +6 dB, 0, -12, -40 and -60 dB, and silence below the last one.
    CHECK(std::fabs(valueAt(TEMBRA_LAW_FADER, 1.0, 0.0f, 0.0f) - 1.99526231f) < 1e-6f);
    CHECK(valueAt(TEMBRA_LAW_FADER, 0.7, 0.0f, 0.0f) == 1.0f);
    CHECK(std::fabs(valueAt(TEMBRA_LAW_FADER, 0.5, 0.0f, 0.0f) - 0.251188643f) < 1e-7f);
    CHECK(std::fabs(valueAt(TEMBRA_LAW_FADER, 0.2, 0.0f, 0.0f) - 0.01f) < 1e-8f);
    CHECK(std::fabs(valueAt(TEMBRA_LAW_FADER, 0.02, 0.0f, 0.0f) - 0.001f) < 1e-9f);
    CHECK(valueAt(TEMBRA_LAW_FADER, 0.0199, 0.0f, 0.0f) == 0.0f);
    CHECK(valueAt(TEMBRA_LAW_FADER, 0.0, 0.0f, 0.0f) == 0.0f);
    // Between two knots the level is a straight line in dB: halfway from 0 dB to +6 dB is +3 dB.
    CHECK(std::fabs(valueAt(TEMBRA_LAW_FADER, 0.85, 0.0f, 0.0f) - 1.41253754f) < 1e-6f);
    // A travel outside 0 to 1 is held at the nearer end.
    CHECK(valueAt(TEMBRA_LAW_LINEAR, 1.5, 0.0f, 1.0f) == 1.0f);
    CHECK(valueAt(TEMBRA_LAW_LINEAR, -0.5, 0.0f, 1.0f) == 0.0f);
    CHECK(std::fabs(valueAt(TEMBRA_LAW_FADER, 2.0, 0.0f, 0.0f) - 1.99526231f) < 1e-6f);
}

TEST_CASE("the cursor walks forward with the place and is found again in at most 12 steps", "[automation][eval][cursor]") {
    static_assert(sizeof(CurveCursor) == 16, "the stretch, the last value written and the search's count");
    const AutomationCurve curve = longCurve(TEMBRA_AUTOMATION_MAX_POINTS);
    CurveCursor cursor;
    // Forward by a third of a stretch at a time, as playback moves: never a search.
    uint32_t searched = 0;
    for (uint32_t k = 0; k < 3 * 400; ++k) {
        const double beats = static_cast<double>(k) / 12.0;
        (void)valueAt(curve, cursor, beats);
        searched += cursor.steps;
        REQUIRE(cursor.stretch == static_cast<uint32_t>(std::floor(beats / 0.25)));
    }
    CHECK(searched == 0);
    // Jumps to any place, forwards and backwards: found by halving, and the answer is the place's own.
    uint32_t most = 0;
    uint32_t state = 12345;
    for (uint32_t k = 0; k < 2000; ++k) {
        state = state * 1664525u + 1013904223u;
        const double beats = static_cast<double>(state >> 8) / static_cast<double>(1u << 24) * 1000.0;  // 0 to 1 000 beats: the curve ends at 999.75
        const float got = valueAt(curve, cursor, beats);
        most = std::max(most, cursor.steps);
        const uint32_t expected = std::min<uint32_t>(TEMBRA_AUTOMATION_MAX_POINTS - 1, static_cast<uint32_t>(std::floor(beats / 0.25)));
        REQUIRE(cursor.stretch == expected);
        CurveCursor fresh;
        REQUIRE(bitsOf(got) == bitsOf(valueAt(curve, fresh, beats)));
    }
    CHECK(most <= 12);
    CHECK(most >= 10);  // the search was really made
    // Before the first point and after the last the first and the last stored numbers answer.
    CHECK(valueAt(curve, cursor, -4.0) == 0.25f);
    CHECK(valueAt(curve, cursor, -std::numeric_limits<double>::infinity()) == 0.25f);
    CHECK(valueAt(curve, cursor, 5000.0) == 0.75f);
}

TEST_CASE("movesIn tells a stretch of places that holds one value from one that does not", "[automation][eval][moves]") {
    const AutomationCurve curve = shape();
    CurveCursor cursor;
    // Before the first point, up to the point itself.
    CHECK_FALSE(movesIn(curve, cursor, 0.0, 0.9));
    CHECK_FALSE(movesIn(curve, cursor, -std::numeric_limits<double>::infinity(), 0.5));
    CHECK_FALSE(movesIn(curve, cursor, 0.5, 1.0));
    CHECK(movesIn(curve, cursor, 0.5, 1.01));
    // On a ramp, however short the way.
    CHECK(movesIn(curve, cursor, 1.2, 1.3));
    CHECK(movesIn(curve, cursor, 1.0, 1.0001));
    CHECK(movesIn(curve, cursor, 1.9, 2.5));
    // Between equal values, until the sudden change at its end is reached.
    CHECK_FALSE(movesIn(curve, cursor, 2.0, 2.9));
    CHECK_FALSE(movesIn(curve, cursor, 2.4, 2.999));
    CHECK(movesIn(curve, cursor, 2.4, 3.0));
    CHECK(movesIn(curve, cursor, 2.5, 3.5));
    // After the sudden change the later point's value holds.
    CHECK_FALSE(movesIn(curve, cursor, 3.0, 3.9));
    CHECK_FALSE(movesIn(curve, cursor, 3.0, 4.0));
    CHECK(movesIn(curve, cursor, 3.5, 4.2));
    // After the last point, and from the last ramp into it.
    CHECK(movesIn(curve, cursor, 4.5, 5.0));
    CHECK_FALSE(movesIn(curve, cursor, 5.0, 9.0));
    CHECK_FALSE(movesIn(curve, cursor, 7.0, 9.0));
    // A place that does not move holds one value wherever it is.
    CHECK_FALSE(movesIn(curve, cursor, 1.5, 1.5));
    CHECK_FALSE(movesIn(curve, cursor, 3.0, 3.0));
    // A curve of equal values rests across its points.
    const std::vector<tembra_automation_point> flat{tembra::autofx::linearPoint(1.0, 0.4f), tembra::autofx::linearPoint(2.0, 0.4f), tembra::autofx::linearPoint(3.0, 0.4f)};
    const AutomationCurve level(tembra::autofx::masterVolume(3), flat.data());
    CurveCursor levelCursor;
    CHECK_FALSE(movesIn(level, levelCursor, 0.0, 10.0));
    CHECK_FALSE(movesIn(level, levelCursor, 1.5, 2.5));
    // One point is one value everywhere.
    const tembra_automation_point one = tembra::autofx::linearPoint(2.0, 0.4f);
    const AutomationCurve single(tembra::autofx::masterVolume(1), &one);
    CurveCursor singleCursor;
    CHECK_FALSE(movesIn(single, singleCursor, 0.0, 10.0));
}

TEST_CASE("nextJump gives the place where a step must end", "[automation][eval][jump]") {
    const AutomationCurve curve = shape();
    CurveCursor cursor;
    CHECK(nextJump(curve, cursor, 2.5, 3.5) == 3.0);
    CHECK(nextJump(curve, cursor, 2.5, 3.0) == 3.0);       // at the end of the way: it belongs to it
    CHECK(nextJump(curve, cursor, 2.5, 2.9) == kNoJump);
    CHECK(nextJump(curve, cursor, 3.0, 3.9) == kNoJump);   // at the start of the way: it is behind
    CHECK(nextJump(curve, cursor, 0.0, 0.5) == kNoJump);   // before the first point
    CHECK(nextJump(curve, cursor, 1.5, 2.5) == kNoJump);   // a point that is no sudden change
    CHECK(nextJump(curve, cursor, 5.0, 50.0) == kNoJump);  // after the last
    CHECK(nextJump(curve, cursor, 1.5, 9.0) == 3.0);
    // Two points at one place with one value change nothing: no step ends there.
    const std::vector<tembra_automation_point> same{tembra::autofx::linearPoint(1.0, 0.4f), tembra::autofx::linearPoint(1.0, 0.4f), tembra::autofx::linearPoint(2.0, 0.8f)};
    const AutomationCurve quiet(tembra::autofx::masterVolume(3), same.data());
    CurveCursor quietCursor;
    CHECK(nextJump(quiet, quietCursor, 0.0, 1.5) == kNoJump);
    // The look ahead is bounded: where more points lie on the way than it reads, the step ends at the last one read,
    // and the next step looks on from there. No loop on the callback is as long as a curve.
    const AutomationCurve dense = longCurve(64);
    CurveCursor denseCursor;
    const double first = nextJump(dense, denseCursor, 0.1, 10.0);
    CHECK(first > 0.1);
    CHECK(first <= 0.25 * kLookAhead);
    CHECK(nextJump(dense, denseCursor, first, 10.0) > first);
}

TEST_CASE("valueBefore is the earlier point's value at a sudden change and valueAt everywhere else", "[automation][eval][jump]") {
    const AutomationCurve curve = shape();
    CurveCursor cursor;
    CHECK(valueAt(curve, cursor, 3.0) == 0.3f);
    CHECK(valueBefore(curve, cursor, 3.0) == 0.6f);
    CHECK(valueBefore(curve, cursor, 2.0) == 0.6f);
    CHECK(valueBefore(curve, cursor, 1.0) == 0.2f);
    CHECK(bitsOf(valueBefore(curve, cursor, 1.5)) == bitsOf(valueAt(curve, cursor, 1.5)));
    CHECK(bitsOf(valueBefore(curve, cursor, 4.5)) == bitsOf(valueAt(curve, cursor, 4.5)));
    CHECK(std::fabs(valueAt(curve, cursor, 1.5) - 0.4f) < 1e-6f);
    CHECK(std::fabs(valueAt(curve, cursor, 4.5) - 0.6f) < 1e-6f);
}
