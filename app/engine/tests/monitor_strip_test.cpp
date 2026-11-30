// The monitor's fade (feature 010, research R12; reduced by feature 013, contracts/engine-c-abi-v9.md renderer rule 3):
// the monitored input no longer has a strip of its own. It joins the armed track before that track's rack, and what
// is left here is the 5 ms fade that follows the monitoring flag, applied to the input as it is added to the track's
// stereo block: mono duplicated, stereo through. The track's fader, pan, mute and solo are the track strip's.
#include <catch2/catch_test_macros.hpp>

#include <cmath>
#include <vector>

#include "mixer/monitor_strip.h"

namespace {

constexpr uint32_t kRate = 48000;
constexpr uint32_t kFadeFrames = 240;  // 5 ms

std::vector<float> mono(uint32_t frames, float value) { return std::vector<float>(frames, value); }

std::vector<float> stereo(uint32_t frames, float left, float right) {
    std::vector<float> out(frames * 2);
    for (uint32_t i = 0; i < frames; ++i) {
        out[2 * i] = left;
        out[2 * i + 1] = right;
    }
    return out;
}

}  // namespace

TEST_CASE("the monitored input is added to the track's block: mono duplicated, stereo through", "[mixer][monitor]") {
    tembra::MonitorStrip strip(kRate);
    strip.setEnabled(true);
    std::vector<float> block(2 * 480, 0.0f);
    strip.mix(mono(480, 0.8f).data(), 1, block.data(), 480);  // the fade settles inside 240 frames
    CHECK(block[2 * 479] == 0.8f);
    CHECK(block[2 * 479 + 1] == 0.8f);

    // Added to what the track's clip already put there, at unity: no gain of its own any more.
    block = stereo(480, 0.1f, -0.2f);
    strip.mix(mono(480, 0.5f).data(), 1, block.data(), 480);
    CHECK(block[0] == 0.1f + 0.5f);
    CHECK(block[1] == -0.2f + 0.5f);
    CHECK(block[2 * 479] == 0.1f + 0.5f);

    block.assign(2 * 480, 0.0f);
    strip.mix(stereo(480, 0.2f, -0.6f).data(), 2, block.data(), 480);
    CHECK(block[0] == 0.2f);
    CHECK(block[1] == -0.6f);
}

TEST_CASE("the 5 ms fade when monitoring starts and stops has no discontinuity", "[mixer][monitor]") {
    tembra::MonitorStrip strip(kRate);
    CHECK_FALSE(strip.active());
    strip.setEnabled(true);
    CHECK(strip.active());
    std::vector<float> block(2 * 480, 0.0f);
    strip.mix(mono(480, 0.5f).data(), 1, block.data(), 480);
    CHECK(block[0] < 0.01f);  // from nothing
    CHECK(block[2 * (kFadeFrames - 2)] < 0.5f);
    CHECK(std::abs(block[2 * kFadeFrames] - 0.5f) < 1e-6f);
    for (uint32_t i = 1; i < 480; ++i) {
        REQUIRE(block[2 * i] >= block[2 * (i - 1)] - 1e-6f);
        REQUIRE(std::abs(block[2 * i] - block[2 * (i - 1)]) <= 0.01f);
    }

    strip.setEnabled(false);
    CHECK(strip.active());  // still sounding while it fades
    block.assign(2 * 480, 0.0f);
    strip.mix(mono(480, 0.5f).data(), 1, block.data(), 480);
    CHECK(std::abs(block[0] - 0.5f) < 0.01f);
    CHECK(block[2 * (kFadeFrames - 2)] > 0.0f);
    CHECK(block[2 * kFadeFrames] == 0.0f);
    CHECK(block[2 * 479] == 0.0f);
    for (uint32_t i = 1; i < 480; ++i) {
        REQUIRE(block[2 * i] <= block[2 * (i - 1)] + 1e-6f);
        REQUIRE(std::abs(block[2 * i] - block[2 * (i - 1)]) <= 0.01f);
    }
    CHECK_FALSE(strip.active());

    // Faded out, it adds nothing at all.
    block = stereo(480, 0.3f, 0.3f);
    strip.mix(mono(480, 0.9f).data(), 1, block.data(), 480);
    CHECK(block[0] == 0.3f);
    CHECK(block[2 * 479 + 1] == 0.3f);
}

TEST_CASE("advance moves the fade on while no input is added", "[mixer][monitor]") {
    tembra::MonitorStrip strip(kRate);
    strip.setEnabled(true);
    strip.advance(kFadeFrames / 2);
    std::vector<float> block(2 * 4, 0.0f);
    strip.mix(mono(4, 1.0f).data(), 1, block.data(), 4);
    CHECK(std::abs(block[0] - 0.5f) < 0.01f);  // half way
    strip.advance(kRate);
    block.assign(2 * 4, 0.0f);
    strip.mix(mono(4, 1.0f).data(), 1, block.data(), 4);
    CHECK(block[0] == 1.0f);
    strip.setEnabled(false);
    strip.advance(kRate);
    CHECK_FALSE(strip.active());
}

TEST_CASE("the fade's length follows the stream's rate", "[mixer][monitor]") {
    tembra::MonitorStrip strip(96000);
    strip.setEnabled(true);
    std::vector<float> block(2 * 960, 0.0f);
    strip.mix(mono(960, 1.0f).data(), 1, block.data(), 960);
    CHECK(block[2 * 400] < 1.0f);  // 5 ms are 480 frames at 96 kHz
    CHECK(block[2 * 480] == 1.0f);
}
