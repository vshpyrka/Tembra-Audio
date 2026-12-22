// The drums behind the C ABI (feature 014; contracts/engine-c-abi-v12.md): the state errors of the drum functions and
// their argument errors, tembra_drums_read, the health struct at 72 bytes with the drums' three counters at its end,
// a hit whose sound has no sample counted as late, and rule 12: a table that arrives with a new hit behind the
// rendered position does not sound it in this pass, one ahead sounds at its frame, and neither is counted.
#include <catch2/catch_approx.hpp>
#include <catch2/catch_test_macros.hpp>

#include <cstddef>
#include <cstdint>
#include <cstring>
#include <memory>
#include <vector>

#include "drum_fixtures.h"
#include "drum_harness.h"
#include "tembra_engine.h"

using namespace tembra::drumfx;
using Catch::Approx;

namespace {

/** One bar in 4/4 on track 0, repeated for 64 beats, with nothing on it yet. */
std::unique_ptr<tembra_drum_table> emptyBar(uint32_t version) {
    auto table = makeTable(kFourFour, version);
    drumTrack(*table, 0);
    addClip(*table, 0, 0.0, 64.0);
    return table;
}

bool allZero(const tembra_drum_state& state) {
    const tembra_drum_state zero{};
    return std::memcmp(&state, &zero, sizeof(state)) == 0;
}

}  // namespace

TEST_CASE("the drum functions need an open transport, and their arguments are checked", "[drums][abi]") {
    const auto table = emptyBar(1);
    {
        DrumSession session(1);
        tembra_transport_close();
        REQUIRE(tembra_audio_state() == TEMBRA_AUDIO_IDLE);
        CHECK(tembra_transport_set_drums(table.get(), 0) == TEMBRA_ERR_STATE);
        CHECK(tembra_transport_set_drums(nullptr, 1) == TEMBRA_ERR_STATE);
        CHECK(tembra_drum_trigger(0, kKick, TEMBRA_DRUM_NORMAL) == TEMBRA_ERR_STATE);
        tembra_drum_state state;
        std::memset(&state, 0xff, sizeof(state));
        tembra_drums_read(&state);
        CHECK(allZero(state));
        tembra_drums_read(nullptr);  // nothing to write to: nothing happens
        // A tap's arguments are refused before its state.
        CHECK(tembra_drum_trigger(TEMBRA_MAX_TRACKS, kKick, TEMBRA_DRUM_NORMAL) == TEMBRA_ERR_ARGUMENT);
        // The metronome's and the tone's states are not the transport's.
        REQUIRE(tembra_tone_start(440.0, 0) == TEMBRA_OK);
        CHECK(tembra_transport_set_drums(table.get(), 0) == TEMBRA_ERR_STATE);
        CHECK(tembra_drum_trigger(0, kKick, TEMBRA_DRUM_NORMAL) == TEMBRA_ERR_STATE);
        tembra_tone_stop();
    }
    DrumSession session(2);
    REQUIRE(tembra_transport_set_drums(table.get(), 0) == TEMBRA_OK);
    CHECK(tembra_drum_trigger(0, kKick, TEMBRA_DRUM_SOFT) == TEMBRA_OK);
    CHECK(tembra_drum_trigger(0, kCrash, TEMBRA_DRUM_ACCENT) == TEMBRA_OK);
    CHECK(tembra_drum_trigger(63, kKick, TEMBRA_DRUM_NORMAL) == TEMBRA_OK);  // no drum track there: accepted, dropped by the callback
    CHECK(tembra_drum_trigger(64, kKick, TEMBRA_DRUM_NORMAL) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_drum_trigger(0, TEMBRA_DRUM_SOUNDS, TEMBRA_DRUM_NORMAL) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_drum_trigger(0, kKick, 0) == TEMBRA_ERR_ARGUMENT);  // 0 is an empty step, not a level
    CHECK(tembra_drum_trigger(0, kKick, 4) == TEMBRA_ERR_ARGUMENT);
    session.pull(256);
    CHECK(session.state().triggers_served == 2);
}

TEST_CASE("tembra_drums_read acknowledges the table a block rendered with and counts the taps served", "[drums][abi]") {
    DrumSession session(1);
    CHECK(allZero(session.state()));
    REQUIRE(tembra_transport_set_drums(emptyBar(9).get(), 0) == TEMBRA_OK);
    CHECK(session.state().table_version == 0);  // published, not yet rendered with
    session.pull(256);
    CHECK(session.state().table_version == 9);
    REQUIRE(tembra_transport_set_drums(emptyBar(10).get(), 0) == TEMBRA_OK);
    REQUIRE(tembra_transport_set_drums(emptyBar(12).get(), 0) == TEMBRA_OK);  // two between two blocks: the newest
    session.pull(256);
    CHECK(session.state().table_version == 12);
    REQUIRE(tembra_drum_trigger(0, kClap, TEMBRA_DRUM_NORMAL) == TEMBRA_OK);
    session.pull(256);
    tembra_drum_state state = session.state();
    CHECK(state.table_version == 12);
    CHECK(state.triggers_served == 1);
    // The repeat's fields read 0 until the repeat exists.
    CHECK(state.repeat_armed == 0);
    CHECK(state.passes == 0);
    CHECK(state.span_start_beats == 0.0);
    CHECK(state.span_end_beats == 0.0);
    // Closed: zeros; the next transport starts from zero and without drums.
    tembra_transport_close();
    CHECK(allZero(session.state()));
    tembra_transport_config config{};
    REQUIRE(tembra_transport_open(&config) == TEMBRA_OK);
    session.pull(256);
    CHECK(allZero(session.state()));
}

TEST_CASE("tembra_audio_health keeps the drums' three counters after its first 60 bytes", "[drums][abi][health]") {
    // Revision 12 made the struct 72 bytes; revision 13 (feature 015) appends automation's two counters: 80.
    static_assert(sizeof(tembra_audio_health) == 80, "revision 12's three words after revision 9's 60 bytes, then revision 13's two");
    static_assert(offsetof(tembra_audio_health, callbacks) == 0, "callbacks");
    static_assert(offsetof(tembra_audio_health, last_us) == 8, "last_us");
    static_assert(offsetof(tembra_audio_health, max_us) == 12, "max_us");
    static_assert(offsetof(tembra_audio_health, over_budget) == 16, "over_budget");
    static_assert(offsetof(tembra_audio_health, xruns) == 20, "xruns");
    static_assert(offsetof(tembra_audio_health, realtime) == 24, "realtime");
    static_assert(offsetof(tembra_audio_health, avg_us) == 28, "avg_us");
    static_assert(offsetof(tembra_audio_health, starvation) == 32, "starvation");
    static_assert(offsetof(tembra_audio_health, clips_active) == 36, "clips_active");
    static_assert(offsetof(tembra_audio_health, input_overruns) == 40, "input_overruns");
    static_assert(offsetof(tembra_audio_health, record_backlog) == 44, "record_backlog");
    static_assert(offsetof(tembra_audio_health, input_xruns) == 48, "input_xruns");
    static_assert(offsetof(tembra_audio_health, master_clips) == 52, "master_clips");
    static_assert(offsetof(tembra_audio_health, broken_output) == 56, "broken_output");
    static_assert(offsetof(tembra_audio_health, late_hits) == 60, "late_hits takes the word that was free");
    static_assert(offsetof(tembra_audio_health, inexact_passages) == 64, "inexact_passages");
    static_assert(offsetof(tembra_audio_health, drum_voices_max) == 68, "drum_voices_max");

    DrumSession session(1);
    tembra_audio_health health = session.health();
    CHECK(health.late_hits == 0);
    CHECK(health.inexact_passages == 0);
    CHECK(health.drum_voices_max == 0);
    REQUIRE(tembra_transport_set_drums(emptyBar(1).get(), 0) == TEMBRA_OK);
    REQUIRE(tembra_drum_trigger(0, kKick, TEMBRA_DRUM_ACCENT) == TEMBRA_OK);
    REQUIRE(tembra_drum_trigger(0, kSnare, TEMBRA_DRUM_ACCENT) == TEMBRA_OK);
    REQUIRE(tembra_drum_trigger(0, kCrash, TEMBRA_DRUM_ACCENT) == TEMBRA_OK);
    session.pull(512);
    health = session.health();
    CHECK(health.drum_voices_max == 3);
    CHECK(health.late_hits == 0);
    CHECK(health.inexact_passages == 0);
    session.pull(19200);  // every voice over: the largest count stays
    CHECK(session.health().drum_voices_max == 3);
    // The counters are the open transport's: the next one starts at zero.
    tembra_transport_close();
    tembra_transport_config config{};
    REQUIRE(tembra_transport_open(&config) == TEMBRA_OK);
    session.pull(256);
    CHECK(session.health().drum_voices_max == 0);
}

TEST_CASE("a hit whose sound has no sample is counted in late_hits and makes no sound", "[drums][abi][health]") {
    DrumSession session(1, 48000, false);  // no kit is loaded
    auto table = emptyBar(1);
    for (uint32_t step = 0; step < 16; step += 4) setStep(table->clips[0], 0, step, kKick, TEMBRA_DRUM_ACCENT);
    REQUIRE(tembra_transport_set_drums(table.get(), 0) == TEMBRA_OK);
    REQUIRE(tembra_transport_play() == TEMBRA_OK);
    std::vector<float> out = session.pull(47872);  // 120 BPM: the Kicks of frames 0 and 24 000
    CHECK(silent(out));
    CHECK(session.health().late_hits == 2);
    CHECK(session.health().drum_voices_max == 0);
    // A tap of a sound that is not there is late too, and is not served.
    REQUIRE(tembra_drum_trigger(0, kSnare, TEMBRA_DRUM_NORMAL) == TEMBRA_OK);
    out = session.pull(256);  // frames 47 872 to 48 127: the tap and the Kick of frame 48 000
    CHECK(silent(out));
    CHECK(session.health().late_hits == 4);
    CHECK(session.state().triggers_served == 0);

    // The sound arrives while the pattern plays: the next hit has it, and the count stands.
    const std::vector<uint8_t> kick = wavBytes(testSound(0, kKick));
    REQUIRE(tembra_drum_sound_load(0, kKick, kick.data(), static_cast<uint32_t>(kick.size())) == TEMBRA_OK);
    out = session.pull(32768);  // from frame 48 128: the Kick of frame 72 000
    CHECK(silent(out, 0, 72000 - 48128));
    CHECK(out[72000 - 48128] == Approx(testSound(0, kKick)[0]).margin(1e-4));
    CHECK(session.health().late_hits == 4);
    CHECK(session.health().drum_voices_max == 1);
}

TEST_CASE("a table that arrives with a hit behind the rendered position does not sound it in this pass; one ahead sounds at its frame", "[drums][abi]") {
    for (const uint32_t block : {96u, 256u, 1024u}) {
        INFO("block " << block);
        DrumSession session(1);
        REQUIRE(tembra_transport_set_drums(emptyBar(1).get(), 0) == TEMBRA_OK);
        REQUIRE(tembra_transport_play() == TEMBRA_OK);
        // 120 BPM in 4/4: a step is 6 000 frames. The playhead passes the second step's frame.
        const uint32_t rendered = 3 * 3072;  // 9 216 frames: whole blocks of every size
        REQUIRE(rendered % block == 0);
        std::vector<float> out = session.pull(rendered, block);
        CHECK(silent(out));

        // The edit: a Snare on the second step (frame 6 000, behind) and a Kick on the third (frame 12 000, ahead).
        auto edited = emptyBar(2);
        setStep(edited->clips[0], 0, 1, kSnare, TEMBRA_DRUM_ACCENT);
        setStep(edited->clips[0], 0, 2, kKick, TEMBRA_DRUM_ACCENT);
        REQUIRE(tembra_transport_set_drums(edited.get(), 0) == TEMBRA_OK);
        const std::vector<float> more = session.pull(104 * 1024 - rendered, block);
        out.insert(out.end(), more.begin(), more.end());
        CHECK(session.state().table_version == 2);

        const std::vector<float> kick = testSound(0, kKick);
        const std::vector<float> snare = testSound(0, kSnare);
        // Nothing of the Snare in this pass, late or at once; the Kick exactly on its frame.
        CHECK(silent(out, rendered, 12000));
        for (size_t i = 0; i < kick.size(); i += 5) REQUIRE(out[12000 + i] == Approx(kick[i]).margin(1e-4));
        CHECK(silent(out, 12000 + kick.size(), 96000 + 6000));
        // The next pass of the bar has both, each on its frame.
        for (size_t i = 0; i < snare.size(); i += 5) REQUIRE(out[102000 + i] == Approx(snare[i]).margin(1e-4));
        CHECK(session.health().late_hits == 0);  // an edit behind the playhead is not a late hit
    }
}
