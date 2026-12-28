// A strip that follows its curves (feature 015; contracts/engine-c-abi-v13.md, renderer rules 5 to 9;
// contracts/automation-sound-and-timing.md §4): at rest it is given its value as a setter gives one, and only when the
// value differs; moving, it is rendered in steps on the transport's 32-frame grid, exact at every step's end, with a
// sudden change on its own sample and every discontinuity taken up by a correction that falls to zero over 10 ms.
// What a strip writes does not depend on how its frames are cut into segments. The master is a strip with one side.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <initializer_list>
#include <string>
#include <vector>

#include "automation/automation_curve.h"
#include "automation/correction.h"
#include "automation/curve_eval.h"
#include "automation/strip_automation.h"
#include "automation_harness.h"
#include "fixtures/automation_fixtures.h"
#include "mixer/gain_ramp.h"
#include "mixer/master_bus.h"
#include "mixer/pan_law.h"
#include "mixer/track_strip.h"
#include "tembra_engine.h"

using namespace tembra::automation;
using namespace tembra::autofx;

namespace {

/** 32 frames are 1/32 of a beat: the fixtures' probes lie on the ends of the steps. */
constexpr double kFpb = 1024.0;
constexpr uint32_t kCorrection = 480;  // 10 ms at 48 kHz

AutomationCurve curveOf(const tembra_automation_curve& header, const std::vector<tembra_automation_point>& points) {
    tembra_automation_curve sized = header;
    sized.point_count = static_cast<uint32_t>(points.size());
    return AutomationCurve(sized, points.data());
}

/** A volume curve on a plain scale from 0 to 1, where a point's value is its travel: the numbers are easy to read. */
AutomationCurve plainVolume(const std::vector<tembra_automation_point>& points) {
    return curveOf(curve(0, TEMBRA_AUTOMATION_VOLUME, 0), points);
}

/** One strip and its follower over an input of ones, so that what comes out is the two side gains. */
struct StripRig {
    tembra::TrackStrip strip{48000};
    StripAutomation follower;
    uint64_t clock = 0;
    int64_t frame = 0;
    double framesPerBeat = kFpb;
    bool still = false;
    uint32_t channels = 1;
    std::vector<float> left;
    std::vector<float> right;

    StripRig() {
        follower.setRate(48000);
        strip.snap(1.0f, 0.0f, true, false);
        follower.setPlain(1.0f, 0.0f, true);
    }

    /** One segment of [frames], as renderSegment hands one to a strip. */
    void segment(uint32_t frames) {
        const std::vector<float> in(static_cast<size_t>(frames) * channels, 1.0f);
        std::vector<float> out(static_cast<size_t>(frames) * 2);
        const Span span{frame, framesPerBeat, clock, still};
        strip.process(in.data(), channels, out.data(), frames, follower, span);
        for (uint32_t i = 0; i < frames; ++i) {
            left.push_back(out[2 * i]);
            right.push_back(out[2 * i + 1]);
        }
        clock += frames;
        if (!still) frame += frames;
    }

    void run(uint32_t frames, uint32_t block) {
        for (uint32_t done = 0; done < frames;) {
            const uint32_t n = std::min(block, frames - done);
            segment(n);
            done += n;
        }
    }

    /** Segments of the lengths in [pattern], over and over. */
    void runIn(uint32_t frames, std::initializer_list<uint32_t> pattern) {
        for (uint32_t done = 0; done < frames;) {
            for (const uint32_t length : pattern) {
                if (done == frames) break;
                const uint32_t n = std::min(length, frames - done);
                segment(n);
                done += n;
            }
        }
    }

    /** The track renders nothing for [frames]: its strip is asleep (rule 11). */
    void idle(uint32_t frames) {
        strip.advance(frames);
        clock += frames;
        if (!still) frame += frames;
    }
};

float largestStep(const std::vector<float>& samples, size_t from = 1) {
    float most = 0.0f;
    for (size_t i = std::max<size_t>(from, 1); i < samples.size(); ++i) most = std::max(most, std::fabs(samples[i] - samples[i - 1]));
    return most;
}

bool same(const std::vector<float>& a, const std::vector<float>& b) {
    return a.size() == b.size() && std::memcmp(a.data(), b.data(), a.size() * sizeof(float)) == 0;
}

/** A sudden change from 0.25 to 0.75 at frame 1000, off the grid, between two stretches at rest. */
std::vector<tembra_automation_point> suddenAt1000() {
    const double place = 1000.0 / kFpb;
    return {linearPoint(0.0, 0.25f), linearPoint(place, 0.25f), linearPoint(place, 0.75f), linearPoint(20.0, 0.75f)};
}

// --- The moves across a whole range (SC-005): by a curve, and by a hand through the setter -------------------------

/** 120 BPM: a beat is half a second, and a ramp of two beats lasts the second SC-005 names. */
constexpr double kBeatFrames = 24000.0;
/** A hand moves a control as often as the display reads the finger: sixty times a second, every 800 frames. */
constexpr uint32_t kHandFrames = 800;
/** The fader's top, +6 dB, as a linear gain. */
constexpr float kFaderTop = 1.99526231f;
/** What a 32-bit sum of a step's 32 samples loses before the step lands, allowed on top of every bound. */
constexpr float kRounding = 1e-6f;

/** A value of a curve with the travel of its control there. */
struct End {
    float value;
    float travel;
};

/** One second in a straight line from [from] at beat 1 to [to] at beat 3, at rest before and after. */
std::vector<tembra_automation_point> secondFrom(End from, End to) { return {point(1.0, from.value, from.travel), point(3.0, to.value, to.travel)}; }

/** A sudden change from [from] to [to] at beat 1, frame 24 000, at rest before and after. */
std::vector<tembra_automation_point> suddenFrom(End from, End to) {
    return {point(0.0, from.value, from.travel), point(1.0, from.value, from.travel), point(1.0, to.value, to.travel), point(4.0, to.value, to.travel)};
}

/** What a strip wrote on its two sides. */
struct Written {
    std::vector<float> left;
    std::vector<float> right;
    float largest() const { return std::max(largestStep(left), largestStep(right)); }
};

/** A strip over an input of ones under [volume] and [pan] (null: unity, the centre) for [frames], in blocks of 256. */
Written byCurve(const AutomationCurve* volume, const AutomationCurve* pan, uint32_t frames) {
    StripRig rig;
    rig.framesPerBeat = kBeatFrames;
    if (volume != nullptr) rig.follower.setVolume(volume);
    if (pan != nullptr) rig.follower.setPan(pan);
    rig.run(frames, 256);
    return Written{rig.left, rig.right};
}

/**
 * The same move by hand: a strip over an input of ones whose setter is given, every kHandFrames, the values the
 * curves have at that frame. A sudden change is one call on its frame. The first values are taken at once, as the
 * followed strip takes its own. [frames] is a whole number of the hand's stretches.
 */
Written byHand(const AutomationCurve* volume, const AutomationCurve* pan, uint32_t frames) {
    tembra::TrackStrip hand(48000);
    CurveCursor volumeCursor;
    CurveCursor panCursor;
    const auto gainAt = [&](uint32_t frame) { return volume != nullptr ? valueAtFrame(*volume, volumeCursor, frame, kBeatFrames) : 1.0f; };
    const auto panAt = [&](uint32_t frame) { return pan != nullptr ? valueAtFrame(*pan, panCursor, frame, kBeatFrames) : 0.0f; };
    hand.snap(gainAt(0), panAt(0), true, false);
    const std::vector<float> ones(kHandFrames, 1.0f);
    std::vector<float> out(static_cast<size_t>(kHandFrames) * 2);
    Written written;
    for (uint32_t done = 0; done < frames; done += kHandFrames) {
        hand.setTarget(gainAt(done), panAt(done), true);
        hand.process(ones.data(), 1, out.data(), kHandFrames);
        for (uint32_t i = 0; i < kHandFrames; ++i) {
            written.left.push_back(out[2 * i]);
            written.right.push_back(out[2 * i + 1]);
        }
    }
    return written;
}

/** The master's bus over an input of ones under [volume] for [frames], in blocks of 256: what it writes on the left. */
std::vector<float> masterByCurve(const AutomationCurve& volume, uint32_t frames) {
    tembra::MasterBus bus(48000);
    StripAutomation follower;
    follower.setRate(48000);
    follower.setVolume(&volume);
    const std::vector<float> ones(512, 1.0f);
    std::vector<float> out(512);
    std::vector<float> left;
    uint64_t clock = 0;
    for (uint32_t done = 0; done < frames;) {
        const uint32_t n = std::min<uint32_t>(256, frames - done);
        bus.begin(n);
        bus.add(ones.data(), n);
        bus.finish(out.data(), n, follower, Span{static_cast<int64_t>(clock), kBeatFrames, clock, false});
        for (uint32_t i = 0; i < n; ++i) left.push_back(out[2 * i]);
        clock += n;
        done += n;
    }
    return left;
}

/**
 * The master by hand, as byHand: a bus whose setter is given the curve's value every kHandFrames. A bus has no first
 * value to take at once, so it goes to the curve's first value in a stretch that is not kept.
 */
std::vector<float> masterByHand(const AutomationCurve& volume, uint32_t frames) {
    tembra::MasterBus bus(48000);
    CurveCursor cursor;
    const std::vector<float> ones(static_cast<size_t>(kHandFrames) * 2, 1.0f);
    std::vector<float> out(static_cast<size_t>(kHandFrames) * 2);
    const auto stretch = [&](float gain) {
        bus.setMaster(gain);
        bus.begin(kHandFrames);
        bus.add(ones.data(), kHandFrames);
        bus.finish(out.data(), kHandFrames);
    };
    stretch(valueAtFrame(volume, cursor, 0, kBeatFrames));
    std::vector<float> left;
    for (uint32_t done = 0; done < frames; done += kHandFrames) {
        stretch(valueAtFrame(volume, cursor, done, kBeatFrames));
        for (uint32_t i = 0; i < kHandFrames; ++i) left.push_back(out[2 * i]);
    }
    return left;
}

/**
 * The steepest that either side of a strip under [volume] and [pan] goes in one 32-frame step of [frames]: a step
 * runs in a straight line between the exact side gains of its two ends, so this is the move's own slope, sample by
 * sample, and what a strip may step by and no more.
 */
float steepestStep(const AutomationCurve* volume, const AutomationCurve* pan, uint32_t frames) {
    CurveCursor volumeCursor;
    CurveCursor panCursor;
    const auto sidesAt = [&](uint32_t frame, float& left, float& right) {
        const float gain = volume != nullptr ? valueAtFrame(*volume, volumeCursor, frame, kBeatFrames) : 1.0f;
        const float position = pan != nullptr ? valueAtFrame(*pan, panCursor, frame, kBeatFrames) : 0.0f;
        tembra::PanLaw::gains(position, false, left, right);
        left *= gain;
        right *= gain;
    };
    float left = 0.0f;
    float right = 0.0f;
    sidesAt(0, left, right);
    float steepest = 0.0f;
    for (uint32_t end = 32; end <= frames; end += 32) {
        float nextLeft = 0.0f;
        float nextRight = 0.0f;
        sidesAt(end, nextLeft, nextRight);
        steepest = std::max({steepest, std::fabs(nextLeft - left) / 32.0f, std::fabs(nextRight - right) / 32.0f});
        left = nextLeft;
        right = nextRight;
    }
    return steepest;
}

}  // namespace

TEST_CASE("a correction falls from its offset to zero in a straight line", "[automation][strip][correction]") {
    Correction correction;
    CHECK_FALSE(correction.running());
    CHECK(correction.after(10) == 0.0f);
    correction.start(-0.5f, kCorrection);
    CHECK(correction.running());
    CHECK(std::fabs(correction.value + 0.5f) < 1e-7f);
    CHECK(std::fabs(correction.after(240) + 0.25f) < 1e-7f);
    CHECK(correction.after(480) == 0.0f);
    CHECK(correction.after(5000) == 0.0f);
    correction.advance(120);
    CHECK(correction.left == 360);
    CHECK(std::fabs(correction.value + 0.375f) < 1e-7f);
    // However it is advanced, it is at the same offset after the same frames.
    Correction other;
    other.start(-0.5f, kCorrection);
    for (uint32_t i = 0; i < 120; ++i) other.advance(1);
    CHECK(other.value == correction.value);
    correction.advance(360);
    CHECK_FALSE(correction.running());
    CHECK(correction.value == 0.0f);
    correction.start(0.0f, kCorrection);  // nothing to take up
    CHECK_FALSE(correction.running());
    CHECK(correctionFrames(48000) == 480);
    CHECK(correctionFrames(44100) == 441);
}

TEST_CASE("rampTo goes to its target in a straight line over the frames it is given", "[automation][strip][ramp]") {
    tembra::GainRamp ramp(48000, 0.25f);
    ramp.rampTo(0.75f, 32);
    float last = 0.25f;
    for (uint32_t i = 0; i < 32; ++i) {
        const float value = ramp.next();
        CHECK(std::fabs((value - last) - 0.5f / 32.0f) < 1e-6f);
        last = value;
    }
    CHECK(last == 0.75f);  // landed exactly
    CHECK(ramp.settled());
    ramp.rampTo(0.75f, 32);  // already there: nothing moves
    CHECK(ramp.settled());
    ramp.rampTo(0.5f, 1);
    CHECK(ramp.next() == 0.5f);
    ramp.setTarget(1.0f);  // a setter's ramp is the 10 ms it always was
    for (uint32_t i = 0; i < 479; ++i) (void)ramp.next();
    CHECK_FALSE(ramp.settled());
    CHECK(ramp.next() == 1.0f);
}

TEST_CASE("a follower at rest is given its value as a target, and only when it differs from the last one given", "[automation][strip]") {
    StripRig rig;
    const AutomationCurve half = plainVolume({linearPoint(0.0, 0.5f)});
    rig.follower.setVolume(&half);
    rig.run(1024, 96);
    // The strip had not sounded: it starts on the curve's value (rule 11).
    CHECK(std::all_of(rig.left.begin(), rig.left.end(), [](float gain) { return gain == 0.5f; }));
    CHECK(std::all_of(rig.right.begin(), rig.right.end(), [](float gain) { return gain == 0.5f; }));
    CHECK(rig.follower.given() == 1);
    CHECK(rig.follower.steps() == 0);
    // Another curve at rest, on another value: given once, and reached as a setter's value is, in 10 ms.
    const AutomationCurve quarter = plainVolume({linearPoint(0.0, 0.25f)});
    rig.follower.setVolume(&quarter);
    rig.run(960, 96);
    CHECK(rig.follower.given() == 2);
    for (uint32_t k = 0; k < kCorrection; ++k) REQUIRE(std::fabs(rig.left[1024 + k] - (0.5f - 0.25f * static_cast<float>(k + 1) / 480.0f)) < 5e-6f);
    CHECK(rig.left[1024 + 479] == 0.25f);
    CHECK(rig.left.back() == 0.25f);
    // A curve of several points with that same value: across its points it rests, and nothing is given.
    const AutomationCurve level = plainVolume({linearPoint(2.5, 0.25f), linearPoint(3.0, 0.25f), linearPoint(4.0, 0.25f)});
    rig.follower.setVolume(&level);
    rig.run(4096, 96);
    CHECK(rig.follower.given() == 2);
    CHECK(rig.follower.steps() == 0);
    CHECK(rig.left.back() == 0.25f);
    // The plain fader behind the curve is stored and not given; the plain pan beside it is a setter's value.
    rig.follower.setPlain(0.9f, 0.0f, true);
    rig.run(960, 96);
    CHECK(rig.follower.given() == 2);
    rig.follower.setPlain(0.9f, -1.0f, true);
    rig.run(960, 96);
    CHECK(rig.follower.given() == 3);
    CHECK(rig.right.back() == 0.0f);
    CHECK(std::fabs(rig.left.back() - 0.25f * 1.41421356f) < 1e-6f);
    CHECK(rig.follower.steps() == 0);
}

TEST_CASE("a ramp's gain at every 32-frame step boundary equals the fixture's", "[automation][strip][fixtures]") {
    uint32_t checked = 0;
    uint32_t curves = 0;
    for (const tembra::fixtures::AutomationCurveCase& row : tembra::fixtures::kAutomationCurves) {
        if (row.law != TEMBRA_LAW_FADER) continue;
        std::vector<tembra_automation_point> points;
        for (std::size_t i = 0; i < row.pointCount; ++i) points.push_back(point(row.points[i].beats, row.points[i].engine, row.points[i].travel, row.points[i].bendX, row.points[i].bendY));
        const AutomationCurve fader = curveOf(volume(0, 0), points);
        const uint32_t frames = static_cast<uint32_t>((points.back().beats + 1.0) * kFpb);
        StripRig rig;
        rig.follower.setVolume(&fader);
        rig.run(frames, 256);
        StripRig small;
        small.follower.setVolume(&fader);
        small.run(frames, 96);
        INFO(std::string(row.name));
        REQUIRE(same(rig.left, small.left));
        // The frames of the curve's sudden changes: for 10 ms after one a correction lies over the exact value.
        std::vector<int64_t> sudden;
        for (std::size_t i = 0; i + 1 < row.pointCount; ++i) {
            if (row.points[i].beats == row.points[i + 1].beats && row.points[i].engine != row.points[i + 1].engine) sudden.push_back(static_cast<int64_t>(row.points[i].beats * kFpb));
        }
        for (std::size_t k = 0; k < row.probeCount; ++k) {
            const tembra::fixtures::AutomationProbeRow& probe = row.probes[k];
            const double at = probe.beats * kFpb;
            const int64_t end = static_cast<int64_t>(at);
            if (static_cast<double>(end) != at || end < 32 || end % 32 != 0 || end > static_cast<int64_t>(frames)) continue;
            bool corrected = false;
            for (const int64_t jump : sudden) corrected = corrected || (end > jump && end <= jump + kCorrection);
            if (corrected) continue;
            // The step that ends at this frame lands on the curve's value there, on its last sample; at a sudden change
            // that is the value before it.
            INFO("at " << probe.beats);
            CHECK(std::fabs(static_cast<double>(rig.left[static_cast<size_t>(end - 1)]) - probe.engineBefore) <= probe.within + 1e-7);
            ++checked;
        }
        ++curves;
    }
    CHECK(curves == 15);
    CHECK(checked > 15u * 25u);
}

TEST_CASE("a step ends at the next multiple of 32 or at a sudden change, and goes on across a segment's end", "[automation][strip]") {
    // A bent ramp between two points that lie off the grid.
    const AutomationCurve ramp = plainVolume({point(0.1, 0.2f, 0.2f, 0.0f, 1.0f), linearPoint(3.0, 0.9f)});
    StripRig whole;
    whole.follower.setVolume(&ramp);
    whole.segment(4096);
    CHECK(whole.follower.steps() == 128);  // one each 32 frames, whatever the curve does inside them
    // Straight inside every step, from the value the step before landed on to its own (to what a 32-bit sum of 32
    // steps keeps); the slope changes at multiples of 32 alone.
    uint32_t kinks = 0;
    float rise = 0.0f;
    for (size_t start = 32; start + 32 <= whole.left.size(); start += 32) {
        const float from = whole.left[start - 1];
        const float to = whole.left[start + 31];
        for (size_t k = 0; k < 32; ++k) REQUIRE(std::fabs(whole.left[start + k] - (from + (to - from) * static_cast<float>(k + 1) / 32.0f)) < 1e-6f);
        if (std::fabs((to - from) - rise) > 2e-5f) ++kinks;
        rise = to - from;
    }
    CHECK(kinks > 60);
    // Exact at every step's end, bit for bit: the ramp lands on the curve.
    CurveCursor cursor;
    for (int64_t end = 32; end <= 4096; end += 32) REQUIRE(whole.left[static_cast<size_t>(end - 1)] == valueAt(ramp, cursor, static_cast<double>(end) / kFpb));
    // Cut into segments any other way, the same samples: a segment's end ends no ramp.
    for (const std::initializer_list<uint32_t> pattern : {std::initializer_list<uint32_t>{96}, {256}, {1024}, {7, 100, 33, 1, 250}, {31}, {33}}) {
        StripRig cut;
        cut.follower.setVolume(&ramp);
        cut.runIn(4096, pattern);
        REQUIRE(same(cut.left, whole.left));
        REQUIRE(same(cut.right, whole.right));
    }
}

TEST_CASE("a sudden change begins on its frame at any block size, and its correction falls to zero in a straight line over 480 frames", "[automation][strip][jump]") {
    const AutomationCurve stepped = plainVolume(suddenAt1000());
    std::vector<float> reference;
    for (const std::initializer_list<uint32_t> pattern : {std::initializer_list<uint32_t>{4096}, {96}, {256}, {1024}, {7, 100, 33, 1, 250}, {1000, 3096}, {999, 2, 3095}}) {
        StripRig rig;
        rig.follower.setVolume(&stepped);
        rig.runIn(4096, pattern);
        if (reference.empty()) reference = rig.left;
        REQUIRE(same(rig.left, reference));
    }
    // Up to its frame the value before it, bit for bit; from its frame on the way to the value after it.
    for (size_t i = 0; i < 1000; ++i) REQUIRE(reference[i] == 0.25f);
    CHECK(reference[1000] > 0.25f);
    for (uint32_t k = 0; k < kCorrection; ++k) REQUIRE(std::fabs(reference[1000 + k] - (0.25f + 0.5f * static_cast<float>(k + 1) / 480.0f)) < 3e-6f);
    for (size_t i = 1000 + 479; i < reference.size(); ++i) REQUIRE(reference[i] == 0.75f);
    CHECK(largestStep(reference) < 0.5f / 480.0f * 1.01f);
    // A sudden change on a point of the grid, and at the first frame of a segment, is on its sample too.
    const double onGrid = 1024.0 / kFpb;
    const AutomationCurve aligned = plainVolume({linearPoint(0.0, 0.25f), linearPoint(onGrid, 0.25f), linearPoint(onGrid, 0.75f)});
    StripRig rig;
    rig.follower.setVolume(&aligned);
    rig.run(4096, 1024);
    CHECK(rig.left[1023] == 0.25f);
    CHECK(std::fabs(rig.left[1024] - (0.25f + 0.5f / 480.0f)) < 3e-6f);
    CHECK(rig.left[1024 + 479] == 0.75f);
}

TEST_CASE("a running correction that is replaced never lets the written value jump", "[automation][strip][jump]") {
    // Two sudden changes 100 frames apart: the second arrives while the first one's correction runs.
    const double first = 1000.0 / kFpb;
    const double second = 1100.0 / kFpb;
    const AutomationCurve twice = plainVolume({linearPoint(0.0, 0.25f), linearPoint(first, 0.25f), linearPoint(first, 0.75f), linearPoint(second, 0.75f), linearPoint(second, 0.1f)});
    std::vector<float> reference;
    for (const uint32_t block : {4096u, 96u, 250u}) {
        StripRig rig;
        rig.follower.setVolume(&twice);
        rig.run(4096, block);
        if (reference.empty()) reference = rig.left;
        REQUIRE(same(rig.left, reference));
    }
    CHECK(largestStep(reference) < 0.5f / 480.0f * 1.01f);
    const float reached = reference[1099];
    CHECK(std::fabs(reached - (0.25f + 0.5f * 100.0f / 480.0f)) < 1e-5f);
    // From where it was it goes to the new value in a straight line of 480 frames.
    for (uint32_t k = 0; k < kCorrection; ++k) REQUIRE(std::fabs(reference[1100 + k] - (reached + (0.1f - reached) * static_cast<float>(k + 1) / 480.0f)) < 3e-6f);
    for (size_t i = 1100 + 479; i < reference.size(); ++i) REQUIRE(reference[i] == 0.1f);

    // The same when the entry itself is replaced in the middle of a ramp and of a correction.
    const AutomationCurve up = plainVolume({linearPoint(0.0, 0.1f), linearPoint(4.0, 0.9f)});
    const AutomationCurve down = plainVolume({linearPoint(0.0, 0.8f), linearPoint(4.0, 0.2f)});
    StripRig rig;
    rig.follower.setVolume(&up);
    rig.run(1000, 250);
    rig.follower.setVolume(&down);
    rig.run(250, 250);
    rig.follower.setVolume(&up);
    rig.run(2846, 250);
    const float slope = 0.8f / 4096.0f;
    CHECK(largestStep(rig.left) < 0.7f / 480.0f + 2.0f * slope);
    // 10 ms after the last change the strip is on its curve again, exact at the steps' ends.
    CurveCursor cursor;
    for (int64_t end = 1760; end <= 4096; end += 32) REQUIRE(rig.left[static_cast<size_t>(end - 1)] == valueAt(up, cursor, static_cast<double>(end) / kFpb));
}

TEST_CASE("pan and volume move together, the pan law runs only in steps where the pan moves, and the track stays as loud", "[automation][strip][pan]") {
    // The fader rises from -12 dB to 0 dB over four beats; the pan crosses from left to right between beats 1 and 3.
    const AutomationCurve fade = curveOf(volume(0, 0), {point(0.0, 0.251188643f, 0.5f), point(4.0, 1.0f, 0.7f)});
    const AutomationCurve sweep = curveOf(pan(0, 0), {point(1.0, -0.5f, 0.25f), point(3.0, 0.5f, 0.75f)});
    StripRig rig;
    rig.follower.setVolume(&fade);
    rig.follower.setPan(&sweep);
    rig.run(4096 + 512, 256);
    CurveCursor volumeCursor;
    CurveCursor panCursor;
    for (int64_t end = 32; end <= 4096; end += 32) {
        const double place = static_cast<double>(end) / kFpb;
        const double gain = static_cast<double>(valueAt(fade, volumeCursor, place));
        const double position = static_cast<double>(valueAt(sweep, panCursor, place));
        const double l = static_cast<double>(rig.left[static_cast<size_t>(end - 1)]);
        const double r = static_cast<double>(rig.right[static_cast<size_t>(end - 1)]);
        // The constant-power law of feature 012: as loud at every place of the way, and at the pan the curve has there.
        REQUIRE(std::fabs((l * l + r * r) - 2.0 * gain * gain) < 2e-6);
        const double theta = (position + 1.0) * 0.78539816339744830962;
        REQUIRE(std::fabs(l - gain * 1.41421356237 * std::cos(theta)) < 1e-6);
        REQUIRE(std::fabs(r - gain * 1.41421356237 * std::sin(theta)) < 1e-6);
    }
    // One run of the law for the strip's first value, and one for each of the 64 steps that end inside the pan's ramp.
    CHECK(rig.follower.lawRuns() == 65);
    CHECK(rig.follower.steps() == 128);
    CHECK(rig.left.back() == 1.0f * static_cast<float>(1.41421356237 * std::cos(1.5 * 0.78539816339744830962)));
    // A stereo source takes the balance law, through a correction when the source changes beside a moving curve.
    StripRig stereo;
    stereo.channels = 2;
    stereo.follower.setVolume(&fade);
    stereo.follower.setPan(&sweep);
    stereo.run(2048, 256);
    CHECK(stereo.left[1023] == valueAt(fade, volumeCursor, 1.0));  // left of the centre the left side is whole
    CHECK(stereo.right[1023] < stereo.left[1023]);
    stereo.channels = 1;
    stereo.run(2048, 256);
    CHECK(largestStep(stereo.left) < 0.002f);
    CHECK(largestStep(stereo.right) < 0.002f);
}

TEST_CASE("audibility changed beside a moving curve is taken up by a correction", "[automation][strip]") {
    const AutomationCurve fade = curveOf(volume(0, 0), {point(0.0, 0.251188643f, 0.5f), point(4.0, 1.0f, 0.7f)});
    StripRig rig;
    rig.follower.setVolume(&fade);
    rig.run(1024, 256);
    rig.follower.setPlain(1.0f, 0.0f, false);  // muted, or silenced by another track's solo
    rig.run(1024, 256);
    const float before = rig.left[1023];
    CHECK(before > 0.3f);
    CHECK(rig.left[1024] < before);
    CHECK(largestStep(rig.left) < before / 480.0f * 1.05f);
    for (size_t i = 1024 + 479; i < 2048; ++i) REQUIRE(rig.left[i] == 0.0f);
    rig.follower.setPlain(1.0f, 0.0f, true);
    rig.run(2048, 256);
    CHECK(rig.left[2048] > 0.0f);
    CHECK(largestStep(rig.left) < 1.0f / 480.0f * 1.05f);
    CurveCursor cursor;
    for (int64_t end = 2048 + 512; end <= 4096; end += 32) REQUIRE(rig.left[static_cast<size_t>(end - 1)] == valueAt(fade, cursor, static_cast<double>(end) / kFpb));
}

TEST_CASE("a curve's sweep makes no step larger than a hand's on the same sweep", "[automation][strip]") {
    // Half a second from 0.1 to 0.9 at 120 BPM, once by a curve and once by a hand that sets the fader every block.
    const double framesPerBeat = 24000.0;
    const AutomationCurve sweep = plainVolume({linearPoint(0.5, 0.1f), linearPoint(1.5, 0.9f)});
    StripRig rig;
    rig.framesPerBeat = framesPerBeat;
    rig.follower.setVolume(&sweep);
    rig.run(48000, 256);
    tembra::TrackStrip hand(48000);
    hand.snap(0.1f, 0.0f, true, false);
    std::vector<float> handLeft;
    CurveCursor cursor;
    const std::vector<float> ones(256, 1.0f);
    std::vector<float> out(512);
    for (int64_t frame = 0; frame < 48000; frame += 256) {
        hand.setTarget(valueAt(sweep, cursor, static_cast<double>(frame + 256) / framesPerBeat), 0.0f, true);
        hand.process(ones.data(), 1, out.data(), 256);
        for (uint32_t i = 0; i < 256; ++i) handLeft.push_back(out[2 * i]);
    }
    const float slope = 0.8f / 24000.0f;
    // The curve's own slope and nothing on top of it, to what a 32-bit sum of 32 steps loses before it lands.
    const float rounding = 1e-6f;
    CHECK(largestStep(rig.left) <= slope * 1.01f + rounding);
    CHECK(largestStep(rig.left) <= largestStep(handLeft) * 1.01f + rounding);
    CHECK(rig.left[11999] == 0.1f);
    CHECK(rig.left[36000 - 1] == 0.9f);
    CHECK(rig.left.back() == 0.9f);
}

TEST_CASE("a one-second ramp across the whole range of a volume, a pan and the master's volume steps no harder than its own slope, nor than a hand on the same move", "[automation][strip][smooth]") {
    // SC-005 on what a strip writes: half a second at rest, the ramp from beat 1 to beat 3, half a second at rest.
    // Two bounds. The move's own slope, which a ramp cannot be gentler than: nothing is added to it, so no zipper. And
    // the hand that pushes the control the same way in the same second, whose setter is called at the display's rate
    // and reaches each value by the strip's 10 ms ramp.
    const uint32_t frames = 96000;
    const End silent{0.0f, 0.0f};
    const End top{kFaderTop, 1.0f};
    const End hardLeft{-1.0f, 0.0f};
    const End hardRight{1.0f, 1.0f};
    const End nothing{0.0f, 0.0f};
    const End full{1.0f, 1.0f};
    const auto held = [](float curveStep, float handStep, float steepest) {
        CAPTURE(curveStep, handStep, steepest);
        CHECK(curveStep <= steepest * 1.01f + kRounding);
        CHECK(curveStep <= handStep * 1.01f + kRounding);
        CHECK(curveStep >= steepest * 0.9f);  // and it did move: the bounds would hold for a strip that stood still
    };

    SECTION("a track's volume, from silence to +6 dB and back") {
        for (const bool up : {true, false}) {
            INFO((up ? "up" : "down"));
            const AutomationCurve fade = curveOf(volume(0, 0), up ? secondFrom(silent, top) : secondFrom(top, silent));
            const Written strip = byCurve(&fade, nullptr, frames);
            held(strip.largest(), byHand(&fade, nullptr, frames).largest(), steepestStep(&fade, nullptr, frames));
            CHECK(strip.left.front() == (up ? 0.0f : kFaderTop));
            CHECK(strip.left.back() == (up ? kFaderTop : 0.0f));
        }
    }
    SECTION("a track's pan, from hard left to hard right and back") {
        for (const bool rightwards : {true, false}) {
            INFO((rightwards ? "to the right" : "to the left"));
            const AutomationCurve sweep = curveOf(pan(0, 0), rightwards ? secondFrom(hardLeft, hardRight) : secondFrom(hardRight, hardLeft));
            const Written strip = byCurve(nullptr, &sweep, frames);
            held(strip.largest(), byHand(nullptr, &sweep, frames).largest(), steepestStep(nullptr, &sweep, frames));
            // One side from the mono law's root of two to nothing, the other from nothing to it.
            CHECK(strip.left.front() == (rightwards ? tembra::PanLaw::kRoot2 : 0.0f));
            CHECK(strip.right.front() == (rightwards ? 0.0f : tembra::PanLaw::kRoot2));
            CHECK(strip.left.back() == (rightwards ? 0.0f : tembra::PanLaw::kRoot2));
            CHECK(strip.right.back() == (rightwards ? tembra::PanLaw::kRoot2 : 0.0f));
        }
    }
    SECTION("the master's volume, from nothing to full and back") {
        for (const bool up : {true, false}) {
            INFO((up ? "up" : "down"));
            const AutomationCurve fade = curveOf(masterVolume(0), up ? secondFrom(nothing, full) : secondFrom(full, nothing));
            const std::vector<float> bus = masterByCurve(fade, frames);
            held(largestStep(bus), largestStep(masterByHand(fade, frames)), steepestStep(&fade, nullptr, frames));
            CHECK(bus.front() == (up ? 0.0f : 1.0f));
            CHECK(bus.back() == (up ? 1.0f : 0.0f));
        }
    }
}

TEST_CASE("a sudden change across the whole range of a volume, a pan and the master's volume steps no harder than a hand's one move", "[automation][strip][smooth][jump]") {
    // SC-005 and FR-047: the change is at beat 1, frame 24 000. By hand it is one call of the setter on that frame, and
    // the strip's ramp takes the 10 ms. By a curve it begins on that frame and is there 10 ms later, with no sample
    // further from the one before it than the hand's.
    const uint32_t frames = 48000;
    const size_t at = 24000;
    const End silent{0.0f, 0.0f};
    const End top{kFaderTop, 1.0f};
    const End hardLeft{-1.0f, 0.0f};
    const End hardRight{1.0f, 1.0f};
    const End nothing{0.0f, 0.0f};
    const End full{1.0f, 1.0f};
    const auto held = [](float curveStep, float handStep, float range) {
        CAPTURE(curveStep, handStep, range);
        CHECK(curveStep <= handStep * 1.01f + kRounding);
        // The hand's is the whole range over its ramp's 480 samples, and the curve's is that same line and no click.
        CHECK(handStep <= range / 480.0f * 1.01f + kRounding);
        CHECK(curveStep >= range / 480.0f * 0.9f);
    };

    SECTION("a track's volume, from silence to +6 dB and back") {
        for (const bool up : {true, false}) {
            INFO((up ? "up" : "down"));
            const End from = up ? silent : top;
            const End to = up ? top : silent;
            const AutomationCurve jump = curveOf(volume(0, 0), suddenFrom(from, to));
            const Written strip = byCurve(&jump, nullptr, frames);
            held(strip.largest(), byHand(&jump, nullptr, frames).largest(), kFaderTop);
            CHECK(strip.left[at - 1] == from.value);
            CHECK(strip.left[at] != from.value);  // on its frame
            CHECK(strip.left[at + kCorrection - 1] == to.value);
            CHECK(strip.left.back() == to.value);
        }
    }
    SECTION("a track's pan, from hard left to hard right and back") {
        for (const bool rightwards : {true, false}) {
            INFO((rightwards ? "to the right" : "to the left"));
            const AutomationCurve jump = curveOf(pan(0, 0), rightwards ? suddenFrom(hardLeft, hardRight) : suddenFrom(hardRight, hardLeft));
            const Written strip = byCurve(nullptr, &jump, frames);
            held(strip.largest(), byHand(nullptr, &jump, frames).largest(), tembra::PanLaw::kRoot2);
            const std::vector<float>& leaving = rightwards ? strip.left : strip.right;
            const std::vector<float>& coming = rightwards ? strip.right : strip.left;
            CHECK(leaving[at - 1] == tembra::PanLaw::kRoot2);
            CHECK(coming[at - 1] == 0.0f);
            CHECK(coming[at] > 0.0f);
            CHECK(leaving[at + kCorrection - 1] == 0.0f);
            CHECK(coming[at + kCorrection - 1] == tembra::PanLaw::kRoot2);
        }
    }
    SECTION("the master's volume, from nothing to full and back") {
        for (const bool up : {true, false}) {
            INFO((up ? "up" : "down"));
            const End from = up ? nothing : full;
            const End to = up ? full : nothing;
            const AutomationCurve jump = curveOf(masterVolume(0), suddenFrom(from, to));
            const std::vector<float> bus = masterByCurve(jump, frames);
            held(largestStep(bus), largestStep(masterByHand(jump, frames)), 1.0f);
            CHECK(bus[at - 1] == from.value);
            CHECK(bus[at] != from.value);
            CHECK(bus[at + kCorrection - 1] == to.value);
            CHECK(bus.back() == to.value);
        }
    }
}

TEST_CASE("a strip that slept starts from the exact value, and a place that jumps while it sounds is taken up", "[automation][strip]") {
    const AutomationCurve ramp = plainVolume({linearPoint(0.0, 0.1f), linearPoint(4.0, 0.9f)});
    CurveCursor cursor;
    StripRig rig;
    rig.follower.setVolume(&ramp);
    rig.frame = 1000;  // play from inside the ramp: the first sample has the curve's value (FR-048)
    rig.run(1024, 256);
    const float first = valueAt(ramp, cursor, 1000.0 / kFpb);
    CHECK(std::fabs(rig.left[0] - first) < 0.8f / 4096.0f * 1.5f);
    CHECK(rig.left[23] == valueAt(ramp, cursor, 1024.0 / kFpb));
    // Asleep for a while (rule 11): given nothing, and exact at once when it sounds again.
    rig.idle(1000);
    rig.run(256, 256);
    CHECK(rig.frame == 3280);
    CHECK(std::fabs(rig.left[1024] - valueAt(ramp, cursor, 3024.0 / kFpb)) < 0.8f / 4096.0f * 1.5f);
    CHECK(rig.left[1024 + 15] == valueAt(ramp, cursor, 3040.0 / kFpb));
    // The place jumps while the strip sounds (a seek, the repeat's wrap): no step, and on the curve 10 ms later.
    rig.frame = 500;
    rig.run(1024, 256);
    CHECK(std::fabs(rig.left[1280] - rig.left[1279]) < 0.6f / 480.0f * 1.05f);
    CHECK(largestStep(rig.left, 1025) < 0.6f / 480.0f * 1.05f);
    CHECK(rig.left[1280 + 523] == valueAt(ramp, cursor, 1024.0 / kFpb));
    // Stopped (rule 12): the strip rests at the stopped playhead's place, also inside a ramp.
    rig.still = true;
    const size_t stoppedAt = rig.left.size();
    const float resting = valueAt(ramp, cursor, static_cast<double>(rig.frame) / kFpb);
    rig.run(1024, 256);
    CHECK(rig.left.back() == resting);
    CHECK(largestStep(rig.left, stoppedAt) < 1e-3f);
    const uint32_t given = rig.follower.given();
    rig.run(1024, 256);
    CHECK(rig.follower.given() == given);  // nothing more to give while the place stands
    // Frames before zero lie before every point (a count-in).
    StripRig early;
    const AutomationCurve late = plainVolume({linearPoint(1.0, 0.3f), linearPoint(2.0, 0.6f)});
    early.follower.setVolume(&late);
    early.frame = -2048;
    early.run(2048 + 512, 256);
    CHECK(std::all_of(early.left.begin(), early.left.end(), [](float gain) { return gain == 0.3f; }));
    CHECK(early.follower.steps() == 0);
}

TEST_CASE("a flat curve equals the plain setting at that value bit for bit", "[automation][strip]") {
    const AutomationCurve level = curveOf(volume(0, 0), {point(1.0, 0.5f, 0.6f), point(3.0, 0.5f, 0.6f)});
    const AutomationCurve position = curveOf(pan(0, 0), {point(2.0, -0.3f, 0.35f)});
    tembra::TrackStrip followed(48000);
    tembra::TrackStrip plain(48000);
    StripAutomation follower;
    follower.setRate(48000);
    followed.snap(1.0f, 0.0f, true, false);
    follower.setPlain(1.0f, 0.0f, true);
    follower.setVolume(&level);
    follower.setPan(&position);
    plain.snap(0.5f, -0.3f, true, false);
    uint32_t state = 7;
    uint64_t clock = 0;
    bool identical = true;
    for (uint32_t block = 0; block < 64; ++block) {
        const uint32_t channels = block < 20 || block >= 40 ? 1 : 2;  // the source changes its kind twice on the way
        std::vector<float> in(256 * channels);
        for (float& sample : in) {
            state = state * 1664525u + 1013904223u;
            sample = static_cast<float>(static_cast<int32_t>(state >> 8) - (1 << 23)) / static_cast<float>(1 << 23);
        }
        std::vector<float> a(512);
        std::vector<float> b(512);
        const Span span{static_cast<int64_t>(clock), kFpb, clock, false};
        followed.process(in.data(), channels, a.data(), 256, follower, span);
        plain.process(in.data(), channels, b.data(), 256);
        identical = identical && std::memcmp(a.data(), b.data(), a.size() * sizeof(float)) == 0;
        clock += 256;
    }
    CHECK(identical);
    CHECK(follower.steps() == 0);    // no stepped strip
    CHECK(follower.lawRuns() == 0);  // and no pan law of the follower's own
    CHECK(follower.given() == 3);    // the first value, and the two changes of the source's kind
}

TEST_CASE("the master is a strip with one side", "[automation][strip][master]") {
    // A ramp from 0.2 to 0.8 between beats 1 and 3, then a sudden change to 0.3 at frame 3600.
    const double jump = 3600.0 / kFpb;
    const AutomationCurve curve = curveOf(masterVolume(0), {linearPoint(1.0, 0.2f), linearPoint(3.0, 0.8f), linearPoint(jump, 0.8f), linearPoint(jump, 0.3f)});
    std::vector<float> reference;
    for (const uint32_t block : {4096u, 96u, 256u, 1000u}) {
        tembra::MasterBus bus(48000);
        StripAutomation follower;
        follower.setRate(48000);
        follower.setVolume(&curve);
        std::vector<float> left;
        uint64_t clock = 0;
        for (uint32_t done = 0; done < 4096 + 1024;) {
            const uint32_t n = std::min(block, 4096 + 1024 - done);
            const std::vector<float> ones(static_cast<size_t>(n) * 2, 1.0f);
            std::vector<float> out(static_cast<size_t>(n) * 2);
            bus.begin(n);
            bus.add(ones.data(), n);
            bus.finish(out.data(), n, follower, Span{static_cast<int64_t>(clock), kFpb, clock, false});
            for (uint32_t i = 0; i < n; ++i) {
                REQUIRE(out[2 * i] == out[2 * i + 1]);
                left.push_back(out[2 * i]);
            }
            REQUIRE_FALSE(bus.clampEngaged());
            clock += n;
            done += n;
        }
        if (reference.empty()) reference = left;
        REQUIRE(same(left, reference));
    }
    CurveCursor cursor;
    for (int64_t end = 32; end <= 3584; end += 32) REQUIRE(reference[static_cast<size_t>(end - 1)] == valueAt(curve, cursor, static_cast<double>(end) / kFpb));
    CHECK(reference[0] == 0.2f);
    CHECK(reference[3599] == 0.8f);
    CHECK(reference[3600] < 0.8f);
    CHECK(reference[3600 + 479] == 0.3f);
    CHECK(reference.back() == 0.3f);
    CHECK(largestStep(reference) < 0.5f / 480.0f * 1.01f);
    // The clamp is still the bus's, after the followed gain.
    tembra::MasterBus bus(48000);
    StripAutomation follower;
    follower.setRate(48000);
    const AutomationCurve loud = curveOf(masterVolume(0), {linearPoint(0.0, 0.8f)});
    follower.setVolume(&loud);
    const std::vector<float> twos(512, 2.0f);
    std::vector<float> out(512);
    bus.begin(256);
    bus.add(twos.data(), 256);
    bus.finish(out.data(), 256, follower, Span{0, kFpb, 0, false});
    CHECK(bus.clampEngaged());
    CHECK(out[0] == 1.0f);
    CHECK(bus.currentMaster() == 0.8f);
}

TEST_CASE("the metronome's click is unchanged by the master's curve", "[automation][strip][master][metronome]") {
    // The click joins the block after the bus (research R4 of feature 009): three renders of the same frames, the
    // project under a master curve without the click, the same with it, and the click alone without a curve.
    const auto run = [](bool project, bool click) {
        AutomationRig rig;
        tembra::MetronomeRenderer metronome(tembra::harness::kRate);
        const tembra::ClickSet set = tembra::harness::impulseSet();
        metronome.setGrid(tembra::harness::fourFour(120.0));
        metronome.setSet(&set);
        rig.renderer().setMetronome(&metronome);
        rig.renderer().setMetronomeEnabled(click);
        if (project) {
            tembra::ClipSource* tone = rig.h.addSource(tembra::harness::kLongSource, tembra::harness::constant(0.5f));
            rig.h.arrange({{0, tone, 0.0, 0, 960000}}, 2);
            rig.set(masterVolume(2), {linearPoint(0.0, 0.25f), linearPoint(1.0, 0.75f)});
        } else {
            rig.h.arrange({}, 2);
        }
        rig.play();
        return rig.renderStereo(48000, 256);
    };
    const std::vector<float> mix = run(true, false);
    const std::vector<float> both = run(true, true);
    const std::vector<float> click = run(false, true);
    // The curve is the master's gain. A step's samples go in a straight line to the value of the step's end, which its
    // last sample holds: the first sample of the ramp holds the value one frame on.
    CHECK(std::fabs(mix[0] - 0.5f * (0.25f + 0.5f / 24000.0f)) < 1e-6f);
    CHECK(std::fabs(mix[2 * 24000 - 2] - 0.5f * 0.75f) < 1e-6f);
    CHECK(largestStep(click) > 0.1f);  // a click did sound
    bool unchanged = true;
    for (size_t i = 0; i < mix.size(); ++i) unchanged = unchanged && both[i] == mix[i] + click[i];
    CHECK(unchanged);
}
