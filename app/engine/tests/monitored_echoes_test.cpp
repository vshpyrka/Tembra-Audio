// The host's twin of the device and simulator case of T129 (feature 013; spec FR-054; contracts/engine-c-abi-v9.md,
// renderer rules 3 and 7): the steps of `NativeAudioEngineEffectsTest.theMonitoredInputComesBackAsEchoesThroughThe
// ArmedTracksDelay` in :shared:engine, through the same C ABI calls and with the same delay, against an input the
// test scripts. On a device the input is the room, which may be digital silence (on 2026-11-24 the Pixel 7 Pro's
// input meter read exact zero over a whole listening window, and the case was skipped there); here it is noise as
// quiet as a microphone's own, so what the device case asserts is held on every run of the host lane.
// effects_renderer_test proves the same rule on the renderer by itself (T128).
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cstdint>
#include <memory>
#include <vector>

#include "core/engine_core.h"
#include "fake_audio_device.h"
#include "real_effects.h"
#include "tembra_engine.h"

namespace {

constexpr uint32_t kBlock = 192;  // 4 ms at 48 kHz
constexpr uint32_t kRate = 48000;

/** The loudest peaks of a stretch: the armed track's meter (after its rack and strip) and the input's own. */
struct Heard {
    float track = 0.0f;
    float input = 0.0f;
};

uint32_t blocksOf(uint32_t millis) { return millis * kRate / 1000 / kBlock; }

}  // namespace

TEST_CASE("the monitored input comes back as echoes through the armed track's delay after it has stopped, as the meters show", "[effects][abi][monitor]") {
    tembra_transport_close();
    tembra_tuner_stop();
    tembra_tone_stop();
    tembra_metronome_stop();
    auto owned = std::make_unique<tembra::FakeAudioDevice>();
    tembra::FakeAudioDevice* fake = owned.get();
    tembra::EngineCore::instance().setDevice(std::move(owned));

    tembra_transport_config config{};
    REQUIRE(tembra_transport_open(&config) == TEMBRA_OK);
    tembra_arrangement arrangement{};
    arrangement.track_count = 1;
    arrangement.tracks[0].gain_linear = 1.0f;
    arrangement.tracks[0].audible = 1;
    REQUIRE(tembra_transport_set_arrangement(&arrangement) == TEMBRA_OK);
    REQUIRE(tembra_mixer_set_metering(1) == TEMBRA_OK);
    tembra_capture_config capture{};
    capture.max_channels = 1;
    REQUIRE(tembra_transport_arm(&capture) == TEMBRA_OK);

    // The room: noise at -80 dB, a quiet microphone's own. The transport stays stopped throughout.
    tembra::testfx::PinkNoise room(0x129, 1e-4f);
    std::vector<float> input(kBlock);
    std::vector<float> stereo(2 * kBlock);
    const auto listen = [&](uint32_t millis, bool sound = true) {
        Heard heard;
        for (uint32_t block = 0; block < blocksOf(millis); ++block) {
            for (float& sample : input) sample = sound ? room.next() : 0.0f;
            fake->feedInputWhileRendering(input.data(), 1, kBlock);
            fake->pullOutput(stereo.data(), kBlock);
            tembra_mix_snapshot mix{};
            tembra_mixer_read(&mix);
            tembra_capture_snapshot captured{};
            tembra_capture_read(&captured);
            heard.track = std::max({heard.track, mix.peak[0][0], mix.peak[0][1]});
            heard.input = std::max({heard.input, captured.peak[0], captured.peak[1]});
        }
        return heard;
    };

    // No effect on the track: it sounds while the input is monitored and is silent once the input has stopped.
    REQUIRE(tembra_transport_set_monitor(1, 0) == TEMBRA_OK);
    const Heard plain = listen(800);
    REQUIRE(tembra_transport_set_monitor(0, 0) == TEMBRA_OK);
    CHECK(plain.input > 0.0f);
    CHECK(plain.track > 0.0f);
    listen(300);  // past the input's 5 ms fade and the meter's 64 ms window
    const Heard stopped = listen(600);
    CHECK(stopped.input > 0.0f);  // the room goes on; it is the monitoring that stopped
    CHECK(stopped.track == 0.0f);

    // The same with the device case's delay: free, 250 ms, feedback 80 %, no damping, ping-pong off, mix 50 %.
    const float echoes[7] = {0.0f, 250.0f, 1.0f, 0.8f, 0.0f, 0.0f, 0.5f};
    uint32_t delay = 0;
    REQUIRE(tembra_effect_create(TEMBRA_EFFECT_DELAY, echoes, 7, &delay) == TEMBRA_OK);
    REQUIRE(tembra_rack_set(0, &delay, 1) == TEMBRA_OK);
    REQUIRE(tembra_transport_set_monitor(1, 0) == TEMBRA_OK);
    const Heard through = listen(1200);
    REQUIRE(tembra_transport_set_monitor(0, 0) == TEMBRA_OK);
    listen(300);
    const Heard after = listen(1000);
    INFO("without an effect: track " << plain.track << ", input " << plain.input << "; through the delay: track " << through.track << "; after the input stopped: track "
                                     << after.track);
    CHECK(through.track > 0.0f);
    CHECK(after.track > 0.0f);              // the echoes, 300 ms and more after the input stopped
    CHECK(after.track < through.track);     // and they are dying away
    tembra_audio_health health{};
    REQUIRE(tembra_engine_audio_health(&health) == 0);
    CHECK(health.broken_output == 0);

    // An input that is digital silence while the delay listens leaves the track's meter at exact zero, with the delay
    // in the rack as without it: nothing to echo is not a fault, which is why the device case skips there.
    REQUIRE(tembra_rack_set(0, nullptr, 0) == TEMBRA_OK);
    REQUIRE(tembra_effect_destroy(delay) == TEMBRA_OK);
    listen(500, false);  // the delay that held the echoes has left the rack
    uint32_t again = 0;
    REQUIRE(tembra_effect_create(TEMBRA_EFFECT_DELAY, echoes, 7, &again) == TEMBRA_OK);
    REQUIRE(tembra_rack_set(0, &again, 1) == TEMBRA_OK);
    REQUIRE(tembra_transport_set_monitor(1, 0) == TEMBRA_OK);
    const Heard mute = listen(1200, false);
    CHECK(mute.input == 0.0f);
    CHECK(mute.track == 0.0f);
    tembra_transport_close();
}
