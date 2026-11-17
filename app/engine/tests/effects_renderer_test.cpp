// The renderer's effect rules (feature 013; contracts/engine-c-abi-v9.md "Renderer rules"), driven through the
// harness of transport_renderer_test. The first case is the guard every later change to the renderer is held to: a
// project without effects renders bit for bit as revision 8 did (T008). Its checksums were recorded from the
// untouched renderer on 2026-11-17, before any effect code existed, and must never be re-recorded to make a change
// pass.
#include <catch2/catch_test_macros.hpp>

#include <array>
#include <cstdint>
#include <cstring>
#include <vector>

#include "renderer_harness.h"

using namespace tembra::harness;

namespace {

/** FNV-1a over the bytes of the rendered floats: any changed bit of any sample changes it. */
uint64_t checksum(const std::vector<float>& samples) {
    uint64_t hash = 1469598103934665603ull;
    for (const float sample : samples) {
        uint32_t bits = 0;
        std::memcpy(&bits, &sample, sizeof(bits));
        for (int shift = 0; shift < 32; shift += 8) {
            hash ^= (bits >> shift) & 0xffu;
            hash *= 1099511628211ull;
        }
    }
    return hash;
}

/** A stereo source whose two sides differ: a sawtooth per channel within +-0.25, from whole-number arithmetic. */
tembra::FakeDecoder::Sample stereoSaw() {
    return [](int64_t frame, uint32_t channel) {
        const int64_t period = 2001;
        const int64_t phase = (frame * static_cast<int64_t>(channel + 3)) % period;
        return static_cast<float>(phase - 1000) * 2.5e-4f;
    };
}

/**
 * Two seconds of an arrangement without effects that touches everything the effects' rules will sit beside: three
 * tracks (a mono one left of centre, a stereo one right of centre, a mono one hard right) at different gains, a master
 * gain, clips that start and end inside blocks, one pause with its release and a resume, and one seek during playback.
 */
std::vector<float> renderReference(uint32_t block) {
    Harness h;
    tembra::ClipSource* guitar = h.addSource(kLongSource, offsetRamp(0.05f));
    tembra::ClipSource* keys = h.addSource(kLongSource, stereoSaw(), 2);
    tembra::ClipSource* voice = h.addSource(kLongSource, offsetRamp(0.1f));
    h.arrange({{0, guitar, 0.0, 0, 96000}, {1, keys, 0.5, 4410, 60000}, {2, voice, 1.25, 0, 48000}}, 3);
    REQUIRE(h.renderer().mixParams().setTrack(0, 0.8f, -0.6f, true));
    REQUIRE(h.renderer().mixParams().setTrack(1, 1.2f, 0.35f, true));
    REQUIRE(h.renderer().mixParams().setTrack(2, 0.5f, 1.0f, true));
    h.renderer().setMaster(0.7f);

    std::vector<float> out;
    const auto append = [&out](const std::vector<float>& part) { out.insert(out.end(), part.begin(), part.end()); };
    h.play();
    append(h.renderStereo(30000, block));
    h.renderer().pause();
    append(h.renderStereo(9600, block));
    h.play();
    append(h.renderStereo(24000, block));
    h.seek(12345);
    append(h.renderStereo(32400, block));
    return out;
}

struct Recorded {
    uint32_t block;
    uint64_t checksum;
};

// Recorded from the renderer of revision 8 (commit 73ccf122, before feature 013 touched it).
constexpr std::array<Recorded, 3> kRevision8{{{96, 0x165295e82f305d37ull}, {256, 0x81e6acae4c9f81a1ull}, {1024, 0x049a027a0b3b39b7ull}}};

}  // namespace

TEST_CASE("a project without effects is bit-exact to revision 8", "[effects][renderer][bitexact]") {
    for (const Recorded& recorded : kRevision8) {
        INFO("block " << recorded.block);
        const std::vector<float> out = renderReference(recorded.block);
        REQUIRE(out.size() == 96000u * 2);
        // The render is not silence and not one flat value: the checksum stands for real sound.
        float low = 0.0f;
        float high = 0.0f;
        for (const float sample : out) {
            low = std::min(low, sample);
            high = std::max(high, sample);
        }
        REQUIRE(high > 0.2f);
        REQUIRE(low < -0.05f);
        CAPTURE(checksum(out));
        REQUIRE(checksum(out) == recorded.checksum);
    }
}
