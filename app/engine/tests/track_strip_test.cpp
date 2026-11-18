// The track strip (feature 009, research R6): a 10 ms linear gain ramp toward gain x audibility, mono duplicated to
// both outputs at unity, stereo passed through; driven at 96, 256 and 1024 frames like the other renderers. Since
// feature 012 (research R5; contracts/engine-c-abi-v8.md "Renderer rules") the strip carries one ramp per side whose
// targets are fader gain × pan-law side gain × audibility, so pan moves are smoothed like gain moves and a centred
// mono track renders exactly as revision 7 did.
#include <catch2/catch_test_macros.hpp>
#include <catch2/matchers/catch_matchers_floating_point.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <vector>

#include "mixer/gain_ramp.h"
#include "mixer/pan_law.h"
#include "mixer/track_strip.h"

using Catch::Matchers::WithinAbs;

namespace {

constexpr uint32_t kRate = 48000;
constexpr std::array<uint32_t, 3> kBlocks{96, 256, 1024};
constexpr uint32_t kRampFrames = 480;  // 10 ms at 48 kHz

/** Runs a constant mono 1.0 through [strip] in [block]-frame blocks for [frames] frames; returns the left channel. */
std::vector<float> runConstant(tembra::TrackStrip& strip, uint32_t block, uint32_t frames) {
    std::vector<float> in(block, 1.0f);
    std::vector<float> out(block * 2);
    std::vector<float> left;
    for (uint32_t done = 0; done < frames; done += block) {
        strip.process(in.data(), 1, out.data(), block);
        for (uint32_t i = 0; i < block; ++i) left.push_back(out[2 * i]);
    }
    return left;
}

float maxStep(const std::vector<float>& samples) {
    float worst = 0.0f;
    for (size_t i = 1; i < samples.size(); ++i) worst = std::max(worst, std::abs(samples[i] - samples[i - 1]));
    return worst;
}

}  // namespace

TEST_CASE("the gain ramp is linear over 10 ms and lands exactly on its target", "[mixer][ramp]") {
    tembra::GainRamp ramp(kRate, 1.0f);
    REQUIRE(ramp.current() == 1.0f);
    REQUIRE(ramp.settled());
    ramp.setTarget(0.5f);
    REQUIRE_FALSE(ramp.settled());
    std::vector<float> values;
    for (uint32_t i = 0; i < kRampFrames + 10; ++i) values.push_back(ramp.next());
    CHECK(std::abs(values[kRampFrames / 2 - 1] - 0.75f) < 0.01f);
    CHECK(values[kRampFrames - 1] == 0.5f);
    CHECK(values[kRampFrames] == 0.5f);
    CHECK(values.back() == 0.5f);
    CHECK(ramp.settled());
    CHECK(maxStep(values) < 0.01f);
    // A new target mid-ramp starts from the current value, never from the old target.
    ramp.setTarget(1.0f);
    for (uint32_t i = 0; i < kRampFrames / 2; ++i) ramp.next();
    const float midway = ramp.current();
    ramp.setTarget(0.0f);
    CHECK(std::abs(ramp.next() - midway) < 0.01f);
    // advance() moves the ramp without producing samples.
    ramp.advance(kRampFrames);
    CHECK(ramp.current() == 0.0f);
    CHECK(ramp.settled());
}

TEST_CASE("a gain step from 1.0 to 0.5 ramps over 10 ms within one block without a discontinuity", "[mixer][strip]") {
    for (uint32_t block : kBlocks) {
        INFO("block " << block);
        tembra::TrackStrip strip(kRate);
        strip.setTarget(1.0f, true);
        runConstant(strip, block, 4096);  // settles at unity
        strip.setTarget(0.5f, true);
        const auto left = runConstant(strip, block, 4096);
        CHECK(left[0] > 0.98f);
        CHECK(std::abs(left[kRampFrames / 2] - 0.75f) < 0.01f);
        // Settled by 10 ms plus one block at the latest; still ramping one block before 10 ms.
        const uint32_t settledBy = kRampFrames + block;
        for (uint32_t i = settledBy; i < left.size(); ++i) REQUIRE(left[i] == 0.5f);
        if (block < kRampFrames) CHECK(left[kRampFrames - block] > 0.5f);
        CHECK(maxStep(left) < 0.01f);
    }
}

TEST_CASE("audible = 0 ramps to silence and back", "[mixer][strip]") {
    tembra::TrackStrip strip(kRate);
    strip.setTarget(0.8f, true);
    runConstant(strip, 256, 2048);
    strip.setTarget(0.8f, false);
    const auto left = runConstant(strip, 256, 2048);
    CHECK(left[0] > 0.7f);
    CHECK(left[kRampFrames + 256] == 0.0f);
    CHECK(left.back() == 0.0f);
    CHECK(maxStep(left) < 0.01f);
    strip.setTarget(0.8f, true);
    const auto back = runConstant(strip, 256, 2048);
    CHECK(std::abs(back.back() - 0.8f) < 1e-6f);
}

TEST_CASE("mono input is duplicated to both channels at unity and stereo passes through", "[mixer][strip]") {
    tembra::TrackStrip strip(kRate);
    strip.setTarget(1.0f, true);
    std::vector<float> mono(64);
    for (uint32_t i = 0; i < 64; ++i) mono[i] = static_cast<float>(i) * 0.01f - 0.3f;
    std::vector<float> out(128);
    strip.process(mono.data(), 1, out.data(), 64);
    for (uint32_t i = 0; i < 64; ++i) {
        REQUIRE(out[2 * i] == mono[i]);
        REQUIRE(out[2 * i + 1] == mono[i]);
    }
    std::vector<float> stereo(128);
    for (uint32_t i = 0; i < 128; ++i) stereo[i] = static_cast<float>(i) * 0.005f - 0.3f;
    strip.process(stereo.data(), 2, out.data(), 64);
    for (uint32_t i = 0; i < 128; ++i) REQUIRE(out[i] == stereo[i]);
    // More channels than two: the first pair is taken.
    std::vector<float> quad(256);
    for (uint32_t i = 0; i < 256; ++i) quad[i] = static_cast<float>(i);
    strip.process(quad.data(), 4, out.data(), 64);
    REQUIRE(out[0] == 0.0f);
    REQUIRE(out[1] == 1.0f);
    REQUIRE(out[2] == 4.0f);
    REQUIRE(out[3] == 5.0f);
}

TEST_CASE("the rendered gain matches the target within 0.1 dB after the ramp (SC-006)", "[mixer][strip]") {
    for (float target : {0.25f, 0.5f, 1.0f, 1.5f, 2.0f}) {
        tembra::TrackStrip strip(kRate);
        strip.setTarget(target, true);
        const auto left = runConstant(strip, 256, 1024);
        const double db = 20.0 * std::log10(static_cast<double>(left.back()) / static_cast<double>(target));
        INFO("target " << target);
        CHECK(std::abs(db) < 0.1);
    }
}

TEST_CASE("advance keeps the ramp moving while no clip plays on the track", "[mixer][strip]") {
    tembra::TrackStrip strip(kRate);
    strip.setTarget(1.0f, true);
    runConstant(strip, 256, 1024);
    strip.setTarget(0.0f, true);
    strip.advance(kRampFrames);
    CHECK(strip.currentGain() == 0.0f);
    const auto left = runConstant(strip, 256, 256);
    CHECK(left[0] == 0.0f);
}

// --- Feature 012: pan through two ramps (research R5; T013) --------------------------------------------------------

namespace {

/** Runs a constant mono 1.0 through [strip] in [block]-frame blocks for [frames] frames; returns both channels. */
std::pair<std::vector<float>, std::vector<float>> runConstantStereo(tembra::TrackStrip& strip, uint32_t block, uint32_t frames) {
    std::vector<float> in(block, 1.0f);
    std::vector<float> out(block * 2);
    std::vector<float> left;
    std::vector<float> right;
    for (uint32_t done = 0; done < frames; done += block) {
        strip.process(in.data(), 1, out.data(), block);
        for (uint32_t i = 0; i < block; ++i) {
            left.push_back(out[2 * i]);
            right.push_back(out[2 * i + 1]);
        }
    }
    return {left, right};
}

constexpr float kRoot2 = 1.41421356f;

}  // namespace

TEST_CASE("a pan step moves both sides on their own 10 ms ramps and lands on the law's gains", "[mixer][strip][pan]") {
    for (uint32_t block : kBlocks) {
        INFO("block " << block);
        tembra::TrackStrip strip(kRate);
        strip.setTarget(1.0f, 0.0f, true, false);
        runConstantStereo(strip, block, 4096);  // settled at the centre: 1/1
        strip.setTarget(1.0f, -1.0f, true, false);  // hard left
        const auto [left, right] = runConstantStereo(strip, block, 4096);
        CHECK(left[0] > 0.99f);
        CHECK(right[0] < 1.01f);
        const uint32_t settledBy = kRampFrames + block;
        for (uint32_t i = settledBy; i < left.size(); ++i) {
            REQUIRE_THAT(left[i], WithinAbs(kRoot2, 1e-6));
            REQUIRE(right[i] == 0.0f);
        }
        if (block < kRampFrames) {
            CHECK(left[kRampFrames - block] < kRoot2);
            CHECK(right[kRampFrames - block] > 0.0f);
        }
    }
}

TEST_CASE("a pan step's largest per-sample step is the ramp's, never a jump", "[mixer][strip][pan]") {
    tembra::TrackStrip strip(kRate);
    strip.setTarget(1.0f, 0.0f, true, false);
    runConstantStereo(strip, 256, 2048);
    strip.setTarget(1.0f, 1.0f, true, false);  // centre to hard right in one step
    const auto [left, right] = runConstantStereo(strip, 256, 2048);
    // The ramp divides the change over 480 samples: (√2 − 1) / 480 on the right, 1 / 480 on the left.
    CHECK(maxStep(right) <= (kRoot2 - 1.0f) / static_cast<float>(kRampFrames) + 1e-6f);
    CHECK(maxStep(left) <= 1.0f / static_cast<float>(kRampFrames) + 1e-6f);
    CHECK(maxStep(left) > 0.0f);
}

TEST_CASE("a centred mono track renders bit-exact to revision 7's single ramp", "[mixer][strip][pan]") {
    for (float target : {0.25f, 0.8f, 1.0f, 1.5f, 2.0f}) {
        INFO("gain " << target);
        tembra::GainRamp reference(kRate, 1.0f);
        tembra::TrackStrip strip(kRate);
        strip.setTarget(target, true);  // the revision-7 call: centre, mono
        reference.setTarget(target);
        std::vector<float> mono(64);
        for (uint32_t i = 0; i < 64; ++i) mono[i] = static_cast<float>(i) * 0.01f - 0.3f;
        std::vector<float> out(128);
        for (int block = 0; block < 12; ++block) {
            strip.process(mono.data(), 1, out.data(), 64);
            for (uint32_t i = 0; i < 64; ++i) {
                const float expected = mono[i] * reference.next();
                REQUIRE(out[2 * i] == expected);
                REQUIRE(out[2 * i + 1] == expected);
            }
        }
    }
}

TEST_CASE("a stereo source panned +50 % attenuates the left and never boosts the right", "[mixer][strip][pan]") {
    tembra::TrackStrip strip(kRate);
    strip.snap(1.0f, 0.5f, true, true);
    std::vector<float> stereo(128);
    for (uint32_t i = 0; i < 64; ++i) {
        stereo[2 * i] = 0.5f;
        stereo[2 * i + 1] = 0.5f;
    }
    std::vector<float> out(128);
    strip.process(stereo.data(), 2, out.data(), 64);
    float leftGain = 0.0f;
    float rightGain = 0.0f;
    tembra::PanLaw::gains(0.5f, true, leftGain, rightGain);
    REQUIRE(rightGain == 1.0f);
    for (uint32_t i = 0; i < 64; ++i) {
        REQUIRE_THAT(out[2 * i], WithinAbs(0.5f * leftGain, 1e-6));
        REQUIRE(out[2 * i + 1] == 0.5f);
    }
    // The same strip fed a mono block re-targets to the mono law (ramped), so a clip change never jumps.
    std::vector<float> mono(64, 0.5f);
    strip.process(mono.data(), 1, out.data(), 64);
    CHECK(out[1] <= 0.5f * kRoot2);
    CHECK(out[1] >= 0.5f);
    CHECK(out[0] <= 0.5f * leftGain + 1e-6f);
}

TEST_CASE("audible = 0 silences both sides whatever the pan, and the gain scales both", "[mixer][strip][pan]") {
    tembra::TrackStrip strip(kRate);
    strip.snap(0.5f, -0.5f, true, false);
    auto [left, right] = runConstantStereo(strip, 256, 256);
    float leftGain = 0.0f;
    float rightGain = 0.0f;
    tembra::PanLaw::gains(-0.5f, false, leftGain, rightGain);
    REQUIRE_THAT(left.back(), WithinAbs(0.5f * leftGain, 1e-6));
    REQUIRE_THAT(right.back(), WithinAbs(0.5f * rightGain, 1e-6));
    strip.setTarget(0.5f, -0.5f, false, false);
    std::tie(left, right) = runConstantStereo(strip, 256, 2048);
    CHECK(left.back() == 0.0f);
    CHECK(right.back() == 0.0f);
    CHECK(maxStep(left) < 0.01f);
    CHECK(maxStep(right) < 0.01f);
}

// --- Feature 013: the strip after a stereo rack (research R5; contracts/engine-c-abi-v9.md, renderer rule 1; T055) ---

namespace {

/** A mono signal with a shape of its own per frame, so a wrong sample shows. */
float monoAt(uint32_t frame) { return 0.6f * std::sin(0.05f * static_cast<float>(frame)) + 0.001f * static_cast<float>(frame % 97); }

}  // namespace

TEST_CASE("processStereo with the mono law renders a duplicated mono source bit for bit as process renders the source", "[mixer][strip][effects]") {
    // What keeps a mono track with effects as loud at every pan position as without them: the rack hands the strip a
    // stereo block, and the strip still applies the constant-power law of the mono source to both sides.
    for (const float pan : {-1.0f, -0.6f, 0.0f, 0.35f, 1.0f}) {
        INFO("pan " << pan);
        tembra::TrackStrip plain(kRate);
        tembra::TrackStrip afterRack(kRate);
        plain.snap(0.8f, 0.0f, true, false);
        afterRack.snap(0.8f, 0.0f, true, false);
        std::vector<float> mono(256);
        std::vector<float> duplicated(512);
        std::vector<float> expected(512);
        std::vector<float> out(512);
        bool same = true;
        for (uint32_t block = 0; block < 8; ++block) {
            if (block == 1) {  // a pan and gain move: both ramps run through the comparison
                plain.setTarget(1.3f, pan, true);
                afterRack.setTarget(1.3f, pan, true);
            }
            for (uint32_t i = 0; i < 256; ++i) {
                mono[i] = monoAt(block * 256 + i);
                duplicated[2 * i] = duplicated[2 * i + 1] = mono[i];
            }
            plain.process(mono.data(), 1, expected.data(), 256);
            afterRack.processStereo(duplicated.data(), false, out.data(), 256);
            same = same && out == expected;
        }
        CHECK(same);
        CHECK_FALSE(afterRack.stereo());
        // Hard left with the mono law: the left side carries the square root of two, the right nothing.
        if (pan == -1.0f) {
            CHECK_THAT(out[2 * 255], WithinAbs(1.3f * kRoot2 * mono[255], 1e-6));
            CHECK(out[2 * 255 + 1] == 0.0f);
        }
    }
}

TEST_CASE("processStereo with the balance law renders a stereo source bit for bit as process does", "[mixer][strip][effects]") {
    for (const float pan : {-1.0f, -0.5f, 0.0f, 0.5f, 1.0f}) {
        INFO("pan " << pan);
        tembra::TrackStrip plain(kRate);
        tembra::TrackStrip afterRack(kRate);
        plain.snap(1.0f, 0.0f, true, true);
        afterRack.snap(1.0f, 0.0f, true, true);
        plain.setTarget(0.9f, pan, true);
        afterRack.setTarget(0.9f, pan, true);
        std::vector<float> stereo(1024);
        for (uint32_t i = 0; i < 512; ++i) {
            stereo[2 * i] = monoAt(i);
            stereo[2 * i + 1] = -0.5f * monoAt(i + 31);
        }
        std::vector<float> expected(1024);
        std::vector<float> out(1024);
        plain.process(stereo.data(), 2, expected.data(), 512);
        afterRack.processStereo(stereo.data(), true, out.data(), 512);
        CHECK(out == expected);
        CHECK(afterRack.stereo());
    }
}

TEST_CASE("processStereo may write over its input, and a change of law ramps like a change of source", "[mixer][strip][effects]") {
    tembra::TrackStrip strip(kRate);
    strip.snap(1.0f, -0.5f, true, false);  // a mono source left of centre: boosted on the left by the constant-power law
    std::vector<float> block(2 * 1024, 1.0f);
    strip.processStereo(block.data(), false, block.data(), 1024);  // in place
    float left = 1.0f;
    float right = 1.0f;
    tembra::PanLaw::gains(-0.5f, false, left, right);
    CHECK_THAT(block[0], WithinAbs(left, 1e-6));
    CHECK_THAT(block[1], WithinAbs(right, 1e-6));
    CHECK(left > 1.0f);

    // The same track now plays a stereo clip: the balance law caps the left at 1, reached over the strip's 10 ms.
    std::fill(block.begin(), block.end(), 1.0f);
    strip.processStereo(block.data(), true, block.data(), 1024);
    std::vector<float> leftSide;
    for (uint32_t i = 0; i < 1024; ++i) leftSide.push_back(block[2 * i]);
    CHECK(leftSide.front() > 1.0f);
    CHECK(leftSide[kRampFrames] == 1.0f);
    CHECK(maxStep(leftSide) <= (left - 1.0f) / kRampFrames + 1e-6f);
    CHECK(strip.stereo());
}
