// The drum table (feature 014; contracts/engine-c-abi-v12.md "Structs added", tembra_transport_set_drums and renderer
// rule 1): the four structs' sizes and offsets, every argument the function refuses with nothing published, a NULL
// table, the state error, a table sent with its arrangement that is never applied before it whatever the order of the
// two publishes and the blocks, and a track's token, whose change releases the voices of the track that was there.
#include <catch2/catch_approx.hpp>
#include <catch2/catch_test_macros.hpp>

#include <cmath>
#include <cstddef>
#include <cstdint>
#include <functional>
#include <limits>
#include <memory>
#include <vector>

#include "drum_fixtures.h"
#include "drum_harness.h"
#include "drums/drum_table.h"
#include "drums/drum_voices.h"
#include "tembra_engine.h"

using namespace tembra::drumfx;
using Catch::Approx;

namespace {

/** One bar in 4/4 on track 0: a kick on every beat. */
std::unique_ptr<tembra_drum_table> fourOnTheFloor(uint32_t version, uint32_t track = 0, uint32_t token = 1) {
    auto table = makeTable(kFourFour, version);
    drumTrack(*table, track, token);
    tembra_pattern_clip& clip = addClip(*table, track, 0.0, 64.0);
    for (uint32_t step = 0; step < 16; step += 4) setStep(clip, 0, step, kKick, TEMBRA_DRUM_ACCENT);
    return table;
}

}  // namespace

TEST_CASE("the drum structs have the sizes and offsets of revision 12", "[drums][table][abi]") {
    static_assert(TEMBRA_DRUM_SOUNDS == 8 && TEMBRA_DRUM_KITS == 4 && TEMBRA_DRUM_MAX_CLIPS == 256, "the kits and the clips");
    static_assert(TEMBRA_DRUM_MAX_BARS == 4 && TEMBRA_DRUM_MAX_STEPS == 20, "the pattern's bounds");
    static_assert(TEMBRA_DRUM_SOFT == 1 && TEMBRA_DRUM_NORMAL == 2 && TEMBRA_DRUM_ACCENT == 3, "the levels; 0 is an empty step");

    static_assert(sizeof(tembra_drum_track) == 52, "five words and eight gains");
    static_assert(offsetof(tembra_drum_track, is_drum) == 0, "is_drum");
    static_assert(offsetof(tembra_drum_track, token) == 4, "token");
    static_assert(offsetof(tembra_drum_track, kit) == 8, "kit");
    static_assert(offsetof(tembra_drum_track, swing) == 12, "swing");
    static_assert(offsetof(tembra_drum_track, audible_mask) == 16, "audible_mask");
    static_assert(offsetof(tembra_drum_track, gains) == 20, "gains");

    static_assert(sizeof(tembra_pattern_clip) == 192, "three doubles, two words, 4 x 20 step words");
    static_assert(offsetof(tembra_pattern_clip, start_beats) == 0, "start_beats");
    static_assert(offsetof(tembra_pattern_clip, length_beats) == 8, "length_beats");
    static_assert(offsetof(tembra_pattern_clip, offset_beats) == 16, "offset_beats");
    static_assert(offsetof(tembra_pattern_clip, track) == 24, "track");
    static_assert(offsetof(tembra_pattern_clip, bars) == 28, "bars");
    static_assert(offsetof(tembra_pattern_clip, steps) == 32, "steps");
    static_assert(sizeof(static_cast<tembra_pattern_clip*>(nullptr)->steps) == 160, "[4][20] of 16 bits");

    static_assert(sizeof(tembra_drum_table) == 52504, "24 + 64 x 52 + 256 x 192");
    static_assert(offsetof(tembra_drum_table, version) == 0, "version");
    static_assert(offsetof(tembra_drum_table, clip_count) == 4, "clip_count");
    static_assert(offsetof(tembra_drum_table, steps_per_bar) == 8, "steps_per_bar");
    static_assert(offsetof(tembra_drum_table, _reserved) == 12, "_reserved");
    static_assert(offsetof(tembra_drum_table, beats_per_step) == 16, "beats_per_step");
    static_assert(offsetof(tembra_drum_table, tracks) == 24, "tracks");
    static_assert(offsetof(tembra_drum_table, clips) == 3352, "clips");

    static_assert(sizeof(tembra_drum_state) == 32, "four words and two doubles");
    static_assert(offsetof(tembra_drum_state, table_version) == 0, "table_version");
    static_assert(offsetof(tembra_drum_state, triggers_served) == 4, "triggers_served");
    static_assert(offsetof(tembra_drum_state, repeat_armed) == 8, "repeat_armed");
    static_assert(offsetof(tembra_drum_state, passes) == 12, "passes");
    static_assert(offsetof(tembra_drum_state, span_start_beats) == 16, "span_start_beats");
    static_assert(offsetof(tembra_drum_state, span_end_beats) == 24, "span_end_beats");

    // The engine's own table is the ABI's with the arrangement's serial in the reserved word.
    static_assert(sizeof(tembra::DrumTable) == sizeof(tembra_drum_table), "one copy, no conversion");
    auto raw = fourOnTheFloor(41, 3, 9);
    raw->_reserved = 77;  // whatever the host left there
    auto table = std::make_unique<tembra::DrumTable>();
    table->fill(*raw, 5);
    CHECK(table->version == 41);
    CHECK(table->serial == 5);
    CHECK(table->clipCount == 1);
    CHECK(table->stepsPerBar == 16);
    CHECK(table->beatsPerStep == 0.25);
    CHECK(table->isDrum(3));
    CHECK_FALSE(table->isDrum(0));
    CHECK_FALSE(table->isDrum(64));
    CHECK(table->tracks[3].token == 9);
    CHECK(tembra::DrumTable::levelOf(table->clips[0], 0, 4, kKick) == TEMBRA_DRUM_ACCENT);
    CHECK(tembra::DrumTable::levelOf(table->clips[0], 0, 4, kSnare) == 0);
    table->clear(6);
    CHECK(table->version == 0);
    CHECK(table->serial == 6);
    CHECK(table->clipCount == 0);
    CHECK_FALSE(table->isDrum(3));
}

TEST_CASE("tembra_transport_set_drums refuses a bad table with nothing published", "[drums][table][abi]") {
    DrumSession session(2);
    const auto good = fourOnTheFloor(7);
    REQUIRE(tembra_transport_set_drums(good.get(), 0) == TEMBRA_OK);
    session.pull(256);
    REQUIRE(session.state().table_version == 7);

    const float nan = std::numeric_limits<float>::quiet_NaN();
    const float inf = std::numeric_limits<float>::infinity();
    struct Row {
        const char* what;
        std::function<void(tembra_drum_table&)> spoil;
    };
    const std::vector<Row> rows{
        {"clip_count above 256", [](tembra_drum_table& t) { t.clip_count = 257; }},
        {"a clip's track at 64", [](tembra_drum_table& t) { t.clips[0].track = 64; }},
        {"a clip on a track that is not a drum track", [](tembra_drum_table& t) { t.clips[0].track = 1; }},
        {"bars 0", [](tembra_drum_table& t) { t.clips[0].bars = 0; }},
        {"bars 3", [](tembra_drum_table& t) { t.clips[0].bars = 3; }},
        {"bars 5", [](tembra_drum_table& t) { t.clips[0].bars = 5; }},
        {"bars 8", [](tembra_drum_table& t) { t.clips[0].bars = 8; }},
        {"steps_per_bar 0", [](tembra_drum_table& t) { t.steps_per_bar = 0; }},
        {"steps_per_bar 21", [](tembra_drum_table& t) { t.steps_per_bar = 21; }},
        {"beats_per_step 0", [](tembra_drum_table& t) { t.beats_per_step = 0.0; }},
        {"beats_per_step below 0", [](tembra_drum_table& t) { t.beats_per_step = -0.25; }},
        {"beats_per_step not a number", [](tembra_drum_table& t) { t.beats_per_step = std::numeric_limits<double>::quiet_NaN(); }},
        {"a kit at 4", [](tembra_drum_table& t) { t.tracks[0].kit = 4; }},
        {"a swing above 100", [](tembra_drum_table& t) { t.tracks[0].swing = 101; }},
        {"a gain that is not a number", [nan](tembra_drum_table& t) { t.tracks[0].gains[3] = nan; }},
        {"a gain below 0", [](tembra_drum_table& t) { t.tracks[0].gains[0] = -0.01f; }},
        {"a gain above 2", [](tembra_drum_table& t) { t.tracks[0].gains[7] = 2.01f; }},
        {"an infinite gain", [inf](tembra_drum_table& t) { t.tracks[0].gains[5] = inf; }},
    };
    for (const Row& row : rows) {
        INFO(row.what);
        auto bad = fourOnTheFloor(99);
        row.spoil(*bad);
        CHECK(tembra::validateDrumTable(*bad) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_transport_set_drums(bad.get(), 0) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_transport_set_drums(bad.get(), 1) == TEMBRA_ERR_ARGUMENT);
        session.pull(256);
        CHECK(session.state().table_version == 7);  // nothing was published: the callback still renders with the good one
    }

    // The bounds themselves are good tables.
    const std::vector<Row> bounds{
        {"256 clips", [](tembra_drum_table& t) {
             for (uint32_t i = 1; i < 256; ++i) addClip(t, 0, 4.0 * i, 4.0);
         }},
        {"one step a bar", [](tembra_drum_table& t) { t.steps_per_bar = 1; }},
        {"twenty steps a bar", [](tembra_drum_table& t) { t.steps_per_bar = 20; }},
        {"two bars", [](tembra_drum_table& t) { t.clips[0].bars = 2; }},
        {"four bars", [](tembra_drum_table& t) { t.clips[0].bars = 4; }},
        {"kit 3, swing 100, gains 0 and 2", [](tembra_drum_table& t) {
             t.tracks[0].kit = 3;
             t.tracks[0].swing = 100;
             t.tracks[0].gains[0] = 0.0f;
             t.tracks[0].gains[1] = 2.0f;
         }},
        {"a clip on track 63", [](tembra_drum_table& t) {
             drumTrack(t, 63, 2);
             t.clips[0].track = 63;
         }},
        {"what a track that is no drum track holds is not looked at", [nan](tembra_drum_table& t) {
             t.tracks[1].kit = 9;
             t.tracks[1].swing = 400;
             t.tracks[1].gains[0] = nan;
         }},
    };
    uint32_t version = 100;
    for (const Row& row : bounds) {
        INFO(row.what);
        auto table = fourOnTheFloor(++version);
        row.spoil(*table);
        CHECK(tembra_transport_set_drums(table.get(), 0) == TEMBRA_OK);
        session.pull(256);
        CHECK(session.state().table_version == version);
    }
}

TEST_CASE("a NULL table removes the drums, and the table is the open transport's alone", "[drums][table][abi]") {
    const auto table = fourOnTheFloor(3);
    {
        DrumSession session(1);
        REQUIRE(tembra_transport_set_drums(table.get(), 0) == TEMBRA_OK);
        REQUIRE(tembra_transport_play() == TEMBRA_OK);
        std::vector<float> out = session.pull(48000);
        CHECK(session.state().table_version == 3);
        CHECK(out[0] == Approx(testSound(0, kKick)[0]).margin(1e-4));  // the downbeat's kick
        CHECK(out[24000] == Approx(testSound(0, kKick)[0]).margin(1e-4));

        REQUIRE(tembra_transport_set_drums(nullptr, 0) == TEMBRA_OK);
        out = session.pull(48000);
        CHECK(session.state().table_version == 0);
        CHECK(silent(out, 2400));  // the kick that was ringing ends within its own length; no hit begins any more
        CHECK(session.health().late_hits == 0);

        // The state error: only an open transport has drums.
        tembra_transport_pause();
        session.pull(512);
        tembra_transport_close();
        CHECK(tembra_transport_set_drums(table.get(), 0) == TEMBRA_ERR_STATE);
        CHECK(tembra_transport_set_drums(table.get(), 1) == TEMBRA_ERR_STATE);
        CHECK(tembra_transport_set_drums(nullptr, 0) == TEMBRA_ERR_STATE);
    }
    // A new transport starts without drums: the session pushes them again.
    DrumSession again(1);
    REQUIRE(tembra_transport_play() == TEMBRA_OK);
    const std::vector<float> out = again.pull(48000);
    CHECK(again.state().table_version == 0);
    CHECK(silent(out));
}

TEST_CASE("a table sent with its arrangement is never applied before it, at any interleaving of the publishes and the blocks", "[drums][table][renderer]") {
    // Track 0 hard left and track 1 hard right: the side a kick comes out of names the track that played it. The
    // first table has the drum track at index 0; the second, sent with the next arrangement, at index 1 (the user
    // moved it down). Until that arrangement is the one the callback renders, the kicks stay on the left.
    for (uint32_t blocksBetween = 0; blocksBetween < 4; ++blocksBetween) {
        for (const uint32_t block : {96u, 256u}) {
            INFO("blocks between the two publishes: " << blocksBetween << ", block " << block);
            DrumHarness d(2, 240.0);
            REQUIRE(d.renderer().mixParams().setTrack(0, 1.0f, -1.0f, true));
            REQUIRE(d.renderer().mixParams().setTrack(1, 1.0f, 1.0f, true));
            const auto first = fourOnTheFloor(1, 0, 11);
            d.publish(*first);
            d.h.play(tembra::harness::tempoOf(240.0));
            std::vector<float> out = d.renderStereo(24000, block);  // two beats: two kicks
            CHECK(d.renderer().drumState().table_version == 1);
            bool left = false;
            for (size_t i = 0; i < out.size(); i += 2) {
                left = left || out[i] != 0.0f;
                REQUIRE(out[i + 1] == 0.0f);
            }
            REQUIRE(left);

            const auto second = fourOnTheFloor(2, 1, 11);
            d.publish(*second, true);
            out = d.renderStereo(blocksBetween * block, block);
            CHECK(d.renderer().drumState().table_version == 1);  // not before its arrangement
            for (size_t i = 0; i < out.size(); i += 2) REQUIRE(out[i + 1] == 0.0f);
            d.h.arrange({}, 2);  // the arrangement it belongs to
            out = d.renderStereo(36000, block);
            CHECK(d.renderer().drumState().table_version == 2);  // in the block that took the arrangement
            // From that block on every kick is on the right, and the left is silent: the old index is no drum track any
            // more, so what rang there ended with the table.
            bool right = false;
            for (size_t i = 0; i < out.size(); i += 2) {
                right = right || out[i + 1] != 0.0f;
                REQUIRE(out[i] == 0.0f);
            }
            REQUIRE(right);
        }
    }
}

TEST_CASE("a table sent without the flag is applied at the next block, and one sent with it with its arrangement", "[drums][table][renderer]") {
    DrumHarness d(2);
    const auto first = fourOnTheFloor(1);
    d.publish(*first);
    d.render(256);
    CHECK(d.renderer().drumState().table_version == 1);
    const auto second = fourOnTheFloor(2);
    d.publish(*second, true);
    d.render(256);
    CHECK(d.renderer().drumState().table_version == 1);
    // The arrangement arrives and, before a block, another table for that same arrangement (an edit right after the move).
    d.h.arrange({}, 2);
    const auto third = fourOnTheFloor(3);
    d.publish(*third);
    d.render(256);
    CHECK(d.renderer().drumState().table_version == 3);
    // A paired table whose arrangement arrived in the same gap between two blocks is applied with it.
    const auto fourth = fourOnTheFloor(4);
    d.publish(*fourth, true);
    d.h.arrange({}, 2);
    d.render(256);
    CHECK(d.renderer().drumState().table_version == 4);
    // Null removes the drums the same way.
    d.renderer().setDrums(nullptr, false);
    d.render(256);
    CHECK(d.renderer().drumState().table_version == 0);
}

TEST_CASE("a track's token change releases the voices of the track that was at its index", "[drums][table][renderer]") {
    DrumHarness d(2);
    auto table = makeTable(kFourFour, 1);
    drumTrack(*table, 0, 5);
    d.publish(*table);
    d.render(256);
    const std::vector<float>& crash = d.pcm(0, kCrash);
    const uint32_t release = tembra::DrumVoices(48000).releaseFrames();

    SECTION("the same token keeps the voice ringing through every new table") {
        REQUIRE(d.renderer().triggerDrum(0, kCrash, TEMBRA_DRUM_ACCENT));
        std::vector<float> out = d.render(1024);
        table->version = 2;
        table->tracks[0].swing = 40;
        d.publish(*table);
        const std::vector<float> more = d.render(4096);
        out.insert(out.end(), more.begin(), more.end());
        for (size_t i = 0; i < out.size(); i += 13) REQUIRE(out[i] == Approx(crash[i]).margin(1e-6));
    }
    SECTION("another token at the index: another track took the place, and the ringing voice fades in 3 ms") {
        REQUIRE(d.renderer().triggerDrum(0, kCrash, TEMBRA_DRUM_ACCENT));
        d.render(1024);
        table->version = 2;
        table->tracks[0].token = 6;
        d.publish(*table);
        const std::vector<float> out = d.render(1024);
        // No cut: the raised cosine of the 3 ms release from the block's first frame.
        for (uint32_t k = 0; k + 1 < release; ++k) {
            const double gain = 0.5 * (1.0 + std::cos(3.14159265358979323846 * (k + 1) / release));
            REQUIRE(out[k] == Approx(crash[1024 + k] * gain).margin(2e-6));
        }
        CHECK(out[0] > 0.07f);
        CHECK(silent(out, release));
        CHECK(d.renderer().drumState().table_version == 2);
        // The new track's own hits sound.
        REQUIRE(d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));
        CHECK(d.render(256)[0] == Approx(d.pcm(0, kKick)[0]).margin(1e-6));
    }
    SECTION("no drum track at the index any more: its voices end with the table") {
        REQUIRE(d.renderer().triggerDrum(0, kCrash, TEMBRA_DRUM_ACCENT));
        d.render(1024);
        auto none = makeTable(kFourFour, 2);
        drumTrack(*none, 1, 5);  // the same track, one place down
        d.publish(*none);
        const std::vector<float> out = d.render(1024);
        CHECK(silent(out));
    }
}
