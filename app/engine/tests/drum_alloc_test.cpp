// The drums' render path allocates nothing (feature 014; contracts/skills-and-audit.md §C "The callback";
// contracts/engine-c-abi-v12.md "Catch2 tests"): with the allocation hook armed around every render call, a full table
// of four drum tracks with every step of four bars filled, a new table and taps between every two blocks, a pause, a
// seek and a stopped stretch with ringing taps allocate and free nothing; and so do a hundred wraps of the repeat
// (renderer rules 14 to 16), with the rule replaced on the way.
#include <catch2/catch_test_macros.hpp>

#include <cstdint>
#include <memory>
#include <vector>

#include "alloc_hook.h"
#include "drum_fixtures.h"
#include "drum_harness.h"

using namespace tembra::drumfx;
using tembra::harness::kLongSource;
using tembra::harness::offsetRamp;
using tembra::harness::tempoOf;
using tembra::testfx::AllocationCount;
using tembra::testfx::NoAllocation;

namespace {

/** Four drum tracks, each with one clip of four bars whose every step holds all eight sounds at Accent. */
std::unique_ptr<tembra_drum_table> fullTable(uint32_t version) {
    auto table = makeTable(kFourFour, version);
    for (uint32_t track = 0; track < 4; ++track) {
        drumTrack(*table, track, track + 1, track % 2, track * 25);
        tembra_pattern_clip& clip = addClip(*table, track, 0.0, 1024.0, 0.0, 4);
        for (uint32_t bar = 0; bar < 4; ++bar) {
            for (uint32_t step = 0; step < 16; ++step) clip.steps[bar][step] = 0xffffu;
        }
    }
    return table;
}

}  // namespace

TEST_CASE("the drums' render path allocates nothing", "[drums][alloc]") {
    DrumHarness d(4, 240.0);
    for (uint32_t track = 0; track < 4; ++track) REQUIRE(d.renderer().mixParams().setTrack(track, 0.1f, 0.0f, true));  // 128 voices under the clamp
    std::vector<std::unique_ptr<tembra_drum_table>> tables;
    for (uint32_t version = 1; version <= 4; ++version) tables.push_back(fullTable(version));
    std::vector<float> stereo(4096 * 2);
    d.publish(*tables[0]);
    d.h.play(tempoOf(240.0));

    bool sounded = false;
    const AllocationCount before = AllocationCount::now();
    uint32_t blocks = 0;
    for (const uint32_t block : {96u, 256u, 1024u, 4096u}) {
        for (uint32_t i = 0; i < 200; ++i, ++blocks) {
            {
                const NoAllocation armed;  // no assertion macro in here: Catch2 allocates
                // A table and taps between every two blocks, as a finger painting steps while tapping pads sends them.
                d.renderer().setDrums(tables[blocks % 4].get(), false);
                for (uint32_t tap = 0; tap < 6; ++tap) d.renderer().triggerDrum(tap % 4, (blocks + tap) % 8, 1 + (blocks + tap) % 3);
                if (blocks % 97 == 40) d.renderer().pause();
                if (blocks % 97 == 60) d.renderer().seek(static_cast<int64_t>(blocks) * 1000);
                if (blocks % 97 == 80) d.renderer().play();
                d.renderer().render(stereo.data(), block);
            }
            for (uint32_t k = 0; k < block * 2; ++k) sounded = sounded || stereo[k] != 0.0f;
        }
    }
    CHECK(AllocationCount::now() == before);
    CHECK(sounded);
    CHECK(d.renderer().drumVoicesMax() >= 32);  // eight sounds on each of the four tracks at once, and what re-hits release
    CHECK(d.renderer().drumVoicesMax() <= 64);
    CHECK(d.renderer().lateHits() == 0);  // three step times in the longest block: 24 hits a track, under the list's 32
    CHECK(d.renderer().drumState().triggers_served > 0);
    CHECK(d.renderer().drumState().table_version >= 1);
}

TEST_CASE("a hundred wraps of the repeat allocate nothing on the callback", "[drums][alloc][repeat]") {
    // 240 BPM: a beat is 12 000 frames. A drum track with every step filled, under it a plain clip and one that follows
    // the tempo (its heads come from a stretcher), and a rule that is replaced every few beats, in place and for the
    // span's end, so the pending rule, both takeovers, the heads' hand-over and their return all run. The streamer,
    // which builds the heads and does allocate, is serviced between the blocks outside the armed scope: on a device
    // that is its own thread.
    DrumHarness d(3, 240.0);
    tembra::ClipSource* plain = d.h.addSource(kLongSource, offsetRamp(0.1f));
    tembra::ClipSource* following = d.h.addSource(kLongSource, offsetRamp(0.2f));
    d.h.arrange({{1, plain, 0.0, 0, kLongSource}, {2, following, 0.0, 0, kLongSource, 200}}, 3);
    auto table = makeTable(kFourFour, 1);
    drumTrack(*table, 0);
    tembra_pattern_clip& clip = addClip(*table, 0, 0.0, 64.0);
    for (uint32_t step = 0; step < 16; ++step) clip.steps[0][step] = 0xffffu;
    d.publish(*table);

    std::vector<tembra_repeat_rule> rules(4);
    rules[0] = tembra_repeat_rule{0.0, 64.0, 1.0, 0.0};
    rules[1] = tembra_repeat_rule{0.0, 64.0, 2.0, 0.0};
    rules[2] = tembra_repeat_rule{0.0, 64.0, 2.0, 1.0};
    rules[3] = tembra_repeat_rule{4.0, 64.0, 1.0, 0.0};
    d.h.setRepeat(&rules[0]);
    d.h.play(tempoOf(240.0));

    std::vector<float> stereo(256 * 2);
    bool sounded = false;
    uint32_t wraps = 0;
    uint32_t replaced = 0;
    const AllocationCount before = AllocationCount::now();
    for (uint32_t block = 0; block < 40000 && wraps < 100; ++block) {
        bool wrapped = false;
        {
            const NoAllocation armed;  // no assertion macro in here: Catch2 allocates
            if (block % 211 == 100) {
                d.renderer().setRepeat(&rules[(block / 211) % 4], (block / 211) % 3 == 1);
                ++replaced;
            }
            d.renderer().render(stereo.data(), 256);
            const tembra::TransportRecord record = d.renderer().record();
            wrapped = record.wrapped != 0 && record.wrapOffset >= 0;  // the wrap lay in this block
        }
        if (wrapped) ++wraps;
        for (uint32_t k = 0; k < 256 * 2; ++k) sounded = sounded || stereo[k] != 0.0f;
        d.h.streamer().serviceOnce();
    }
    CHECK(AllocationCount::now() == before);
    CHECK(wraps == 100);
    CHECK(replaced >= 8);
    CHECK(sounded);
}
