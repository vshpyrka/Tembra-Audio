// Audio-thread health counters (feature 007, contracts/engine-audio-health.md): the ABI getter, the callback timing
// written with relaxed atomics from a monotonic clock, the budget rule and the struct layout.
#include <catch2/catch_test_macros.hpp>

#include <cstddef>
#include <memory>
#include <vector>

#include "core/audio_health.h"
#include "core/engine_core.h"
#include "fake_audio_device.h"
#include "tembra_engine.h"

namespace {

tembra::FakeAudioDevice* installFake() {
    auto fake = std::make_unique<tembra::FakeAudioDevice>();
    tembra::FakeAudioDevice* view = fake.get();
    tembra::EngineCore::instance().setDevice(std::move(fake));
    return view;
}

}  // namespace

TEST_CASE("the health struct has the documented layout", "[health][abi]") {
    // uint64 + 4 x uint32 + uint8 + 3 reserved = 28 bytes of revision-5 fields, then the three revision-6 uint32
    // (feature 009: avg_us, starvation, clips_active) = 40 bytes, then the three revision-7 uint32 (feature 010:
    // input_overruns, record_backlog, input_xruns) = 52 bytes, then revision 8's master_clips (feature 012) fills the
    // four bytes revision 7 left as padding (56 bytes), then revision 9's broken_output and a reserved word (feature
    // 013): 64 bytes; revision 12 (feature 014) names that word late_hits and appends inexact_passages and
    // drum_voices_max: 72 bytes; revision 13 (feature 015) appends automation_late and automation_curves_max: 80
    // bytes. The readers go through JNI arrays and cinterop fields, never through the raw layout.
    static_assert(sizeof(tembra_audio_health) == 80, "revision 12's 72 bytes + automation_late + automation_curves_max");
    static_assert(offsetof(tembra_audio_health, callbacks) == 0, "callbacks first");
    static_assert(offsetof(tembra_audio_health, last_us) == 8, "last_us after callbacks");
    static_assert(offsetof(tembra_audio_health, xruns) == 20, "xruns is the fourth uint32");
    static_assert(offsetof(tembra_audio_health, realtime) == 24, "realtime after the four uint32 fields");
    static_assert(offsetof(tembra_audio_health, _reserved) == 25, "three reserved bytes follow realtime");
    static_assert(offsetof(tembra_audio_health, avg_us) == 28, "avg_us is the first revision-6 field");
    static_assert(offsetof(tembra_audio_health, starvation) == 32, "starvation follows avg_us");
    static_assert(offsetof(tembra_audio_health, clips_active) == 36, "clips_active is the last revision-6 field");
    static_assert(offsetof(tembra_audio_health, input_overruns) == 40, "input_overruns is the first revision-7 field");
    static_assert(offsetof(tembra_audio_health, record_backlog) == 44, "record_backlog follows input_overruns");
    static_assert(offsetof(tembra_audio_health, input_xruns) == 48, "input_xruns is the last revision-7 field");
    static_assert(offsetof(tembra_audio_health, master_clips) == 52, "master_clips is revision 8's field, in revision 7's padding");
    static_assert(offsetof(tembra_audio_health, broken_output) == 56, "broken_output is revision 9's field");
    static_assert(offsetof(tembra_audio_health, late_hits) == 60, "late_hits takes the word revision 9 kept free");
    static_assert(offsetof(tembra_audio_health, inexact_passages) == 64, "inexact_passages is revision 12's second field");
    static_assert(offsetof(tembra_audio_health, drum_voices_max) == 68, "drum_voices_max is revision 12's last field");
    static_assert(offsetof(tembra_audio_health, automation_late) == 72, "automation_late is revision 13's first field");
    static_assert(offsetof(tembra_audio_health, automation_curves_max) == 76, "automation_curves_max closes the struct");
    REQUIRE(TEMBRA_ENGINE_ABI_VERSION == 13u);
    REQUIRE(tembra_engine_abi_version() == 13u);
}

TEST_CASE("the revision-8 field carries the master clamp count and starts at zero with every stream", "[health]") {
    tembra::AudioHealth health;
    health.streamOpened(true);
    tembra_audio_health out{};
    REQUIRE(health.read(out));
    CHECK(out.master_clips == 0);
    health.setMixCounters(7);
    REQUIRE(health.read(out));
    CHECK(out.master_clips == 7);
    health.streamOpened(true);
    REQUIRE(health.read(out));
    CHECK(out.master_clips == 0);
}

TEST_CASE("the revision-9 field carries the broken-output count and starts at zero with every stream", "[health][effects]") {
    tembra::AudioHealth health;
    health.streamOpened(true);
    tembra_audio_health out{};
    out.broken_output = 99;
    REQUIRE(health.read(out));
    CHECK(out.broken_output == 0);
    health.setMixCounters(7, 3);
    REQUIRE(health.read(out));
    CHECK(out.master_clips == 7);
    CHECK(out.broken_output == 3);
    health.streamOpened(true);
    REQUIRE(health.read(out));
    CHECK(out.broken_output == 0);
}

TEST_CASE("a scripted callback within its period updates the counters without an over-budget mark", "[health]") {
    tembra::AudioHealth health;
    health.streamOpened(true);
    // 128 frames at 48 kHz is a 2.67 ms period; a 1.5 ms callback is within budget.
    health.record(1'000'000, 1'001'500, 128, 48000);
    tembra_audio_health out{};
    REQUIRE(health.read(out));
    CHECK(out.callbacks == 1);
    CHECK(out.last_us == 1500);
    CHECK(out.max_us == 1500);
    CHECK(out.over_budget == 0);
    CHECK(out.realtime == 1);
    health.record(2'000'000, 2'000'900, 128, 48000);
    REQUIRE(health.read(out));
    CHECK(out.callbacks == 2);
    CHECK(out.last_us == 900);
    CHECK(out.max_us == 1500);
}

TEST_CASE("a callback longer than its period counts as over budget", "[health]") {
    tembra::AudioHealth health;
    health.streamOpened(false);
    health.record(0, 3000, 128, 48000);
    tembra_audio_health out{};
    REQUIRE(health.read(out));
    CHECK(out.over_budget == 1);
    CHECK(out.max_us == 3000);
    CHECK(out.realtime == 0);
    health.addXruns(2);
    REQUIRE(health.read(out));
    CHECK(out.xruns == 2);
}

TEST_CASE("the revision-6 fields carry the running mean and the transport's counters", "[health]") {
    tembra::AudioHealth health;
    health.streamOpened(true);
    health.record(0, 1000, 128, 48000);
    health.record(0, 3000, 128, 48000);
    tembra_audio_health out{};
    REQUIRE(health.read(out));
    CHECK(out.avg_us == 2000);
    CHECK(out.starvation == 0);
    CHECK(out.clips_active == 0);
    health.setTransportCounters(3, 2);
    REQUIRE(health.read(out));
    CHECK(out.starvation == 3);
    CHECK(out.clips_active == 2);
    health.streamOpened(true);  // a new stream starts the counters over
    REQUIRE(health.read(out));
    CHECK(out.avg_us == 0);
    CHECK(out.starvation == 0);
}

TEST_CASE("the revision-7 fields carry the capture counters and start at zero with every stream", "[health]") {
    tembra::AudioHealth health;
    health.streamOpened(true);
    tembra_audio_health out{};
    REQUIRE(health.read(out));
    CHECK(out.input_overruns == 0);
    CHECK(out.record_backlog == 0);
    CHECK(out.input_xruns == 0);
    health.setCaptureCounters(2, 4096, 1);
    REQUIRE(health.read(out));
    CHECK(out.input_overruns == 2);
    CHECK(out.record_backlog == 4096);
    CHECK(out.input_xruns == 1);
    health.streamOpened(true);
    REQUIRE(health.read(out));
    CHECK(out.input_overruns == 0);
    CHECK(out.record_backlog == 0);
    CHECK(out.input_xruns == 0);
}

TEST_CASE("the ABI getter reports -1 without a stream and 0 with one", "[health][abi]") {
    tembra::FakeAudioDevice* fake = installFake();
    tembra_audio_health out{};
    REQUIRE(tembra_engine_audio_health(nullptr) == TEMBRA_ERR_ARGUMENT);
    REQUIRE(tembra_engine_audio_health(&out) == -1);
    REQUIRE(tembra_tone_start(440.0, 0) == TEMBRA_OK);
    std::vector<float> block(2u * 256u);
    fake->pullOutput(block.data(), 256);
    fake->pullOutput(block.data(), 256);
    REQUIRE(tembra_engine_audio_health(&out) == 0);
    CHECK(out.callbacks == 2);
    CHECK(out.realtime == 0);  // the fake device holds no real-time status
    tembra_tone_stop();
    REQUIRE(tembra_engine_audio_health(&out) == -1);
}

TEST_CASE("the revision-12 fields carry the drums' counters and start at zero with every stream", "[health][drums]") {
    tembra::AudioHealth health;
    health.streamOpened(true);
    tembra_audio_health out{};
    out.late_hits = 99;
    out.inexact_passages = 99;
    out.drum_voices_max = 99;
    REQUIRE(health.read(out));
    CHECK(out.late_hits == 0);
    CHECK(out.inexact_passages == 0);
    CHECK(out.drum_voices_max == 0);
    health.setMixCounters(7, 3);
    health.setDrumCounters(4, 1, 9);
    REQUIRE(health.read(out));
    CHECK(out.late_hits == 4);
    CHECK(out.inexact_passages == 1);
    CHECK(out.drum_voices_max == 9);
    CHECK(out.master_clips == 7);   // the first 60 bytes are what they were
    CHECK(out.broken_output == 3);
    health.streamOpened(true);
    REQUIRE(health.read(out));
    CHECK(out.late_hits == 0);
    CHECK(out.inexact_passages == 0);
    CHECK(out.drum_voices_max == 0);
}
