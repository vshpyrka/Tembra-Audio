// The drum scheduler (feature 014; contracts/engine-c-abi-v12.md rules 3 and 4; contracts/drum-sounds-and-timing.md
// §5): a hit's frame is the tempo map's rounding of a closed form of its beat, in every signature, tempo and swing and
// whatever the block size; nothing is yielded twice or skipped where two segments meet, nothing accumulates over ten
// minutes, a tempo change is followed from its block, and a track's list holds 32 hits a segment. This file and the
// scheduler are compiled with -ffp-contract=off: the expected beats below are the contract's formula, term by term.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cstdint>
#include <memory>
#include <tuple>
#include <vector>

#include "drum_fixtures.h"
#include "drums/drum_scheduler.h"
#include "drums/drum_table.h"
#include "transport/tempo_map.h"

using namespace tembra::drumfx;

namespace {

constexpr uint32_t kRate = 48000;

struct Hit {
    int64_t frame;
    uint32_t sound;
    uint32_t level;
    bool operator==(const Hit& other) const { return frame == other.frame && sound == other.sound && level == other.level; }
    bool operator<(const Hit& other) const { return std::tie(frame, sound) < std::tie(other.frame, other.sound); }
};

tembra::TempoMap tempoOf(double bpm, const Signature& signature) {
    tembra::TempoMap tempo;
    tempo.bpm = bpm;
    tempo.beatsPerBar = signature.beatsPerBar;
    tempo.rate = kRate;
    return tempo;
}

std::unique_ptr<tembra::DrumTable> applied(const tembra_drum_table& raw) {
    REQUIRE(tembra::validateDrumTable(raw) == TEMBRA_OK);
    auto table = std::make_unique<tembra::DrumTable>();
    table->fill(raw, 0);
    return table;
}

/** contracts/drum-sounds-and-timing.md §5, as written there. */
double closedFormBeat(const tembra_pattern_clip& clip, const Signature& signature, uint32_t swing, int64_t r, uint32_t bar, uint32_t step) {
    const double beatsPerBar = static_cast<double>(signature.beatsPerBar);
    const double offsetBars = clip.offset_beats / beatsPerBar;
    const double swingDelay = (step % 2 == 1) ? static_cast<double>(swing) / 100.0 * signature.beatsPerStep / 3.0 : 0.0;
    return clip.start_beats - offsetBars * beatsPerBar + static_cast<double>(r) * clip.bars * beatsPerBar + static_cast<double>(bar) * beatsPerBar +
           static_cast<double>(step) * signature.beatsPerStep + swingDelay;
}

/** Every hit of [clip] by the closed form, ordered by frame and then by sound. */
std::vector<Hit> expectedHits(const tembra_pattern_clip& clip, const Signature& signature, uint32_t swing, const tembra::TempoMap& tempo) {
    std::vector<Hit> hits;
    const double period = static_cast<double>(clip.bars) * signature.beatsPerBar;
    const auto repetitions = static_cast<int64_t>((clip.offset_beats + clip.length_beats) / period) + 2;
    for (int64_t r = 0; r < repetitions; ++r) {
        for (uint32_t bar = 0; bar < clip.bars; ++bar) {
            for (uint32_t step = 0; step < signature.stepsPerBar; ++step) {
                const double beat = closedFormBeat(clip, signature, swing, r, bar, step);
                if (!(beat >= clip.start_beats && beat < clip.start_beats + clip.length_beats)) continue;
                for (uint32_t sound = 0; sound < TEMBRA_DRUM_SOUNDS; ++sound) {
                    const uint32_t level = (static_cast<uint32_t>(clip.steps[bar][step]) >> (2u * sound)) & 3u;
                    if (level != 0) hits.push_back(Hit{tempo.beatsToFrame(beat), sound, level});
                }
            }
        }
    }
    std::sort(hits.begin(), hits.end());
    return hits;
}

/** What the scheduler yields for [track] over [from, to) in segments of [block] frames, in the order it yields it. */
std::vector<Hit> collectHits(tembra::DrumScheduler& scheduler, const tembra::DrumTable& table, const tembra::TempoMap& tempo, uint32_t track, int64_t from, int64_t to, uint32_t block) {
    std::vector<Hit> hits;
    for (int64_t a = from; a < to; a += block) {
        const int64_t b = std::min<int64_t>(a + block, to);
        scheduler.collect(table, tempo, a, b);
        const tembra::DrumEvent* events = scheduler.events(track);
        for (uint32_t i = 0; i < scheduler.count(track); ++i) {
            REQUIRE(events[i].offset < static_cast<uint32_t>(b - a));
            if (i > 0) REQUIRE(events[i - 1].offset <= events[i].offset);
            hits.push_back(Hit{a + events[i].offset, events[i].sound, events[i].level});
        }
        REQUIRE(scheduler.dropped() == 0);
    }
    return hits;
}

/** A pattern that touches every step somewhere, every sound and every level, from whole-number arithmetic. */
void fillPattern(tembra_pattern_clip& clip, uint32_t stepsPerBar) {
    for (uint32_t bar = 0; bar < clip.bars; ++bar) {
        for (uint32_t step = 0; step < stepsPerBar; ++step) {
            const uint32_t seed = bar * 31u + step * 7u;
            setStep(clip, bar, step, seed % TEMBRA_DRUM_SOUNDS, 1u + seed % 3u);
            if (seed % 3u == 0) setStep(clip, bar, step, (seed + 3u) % TEMBRA_DRUM_SOUNDS, 1u + (seed / 3u) % 3u);
        }
    }
}

}  // namespace

TEST_CASE("a hit's frame is beatsToFrame of the closed form in six signatures, four tempos and four swings at three block sizes", "[drums][scheduler]") {
    auto scheduler = std::make_unique<tembra::DrumScheduler>();
    for (const Signature& signature : kSignatures) {
        for (const double bpm : {40.0, 97.3, 120.0, 240.0}) {
            for (const uint32_t swing : {0u, 33u, 50u, 100u}) {
                // A two-bar pattern from the project's second bar, three bars long: it plays once and a half.
                auto raw = makeTable(signature);
                drumTrack(*raw, 2, 7, 0, swing);
                tembra_pattern_clip& clip = addClip(*raw, 2, signature.beatsPerBar, 3.0 * signature.beatsPerBar, 0.0, 2);
                fillPattern(clip, signature.stepsPerBar);
                const auto table = applied(*raw);
                const tembra::TempoMap tempo = tempoOf(bpm, signature);
                const std::vector<Hit> expected = expectedHits(clip, signature, swing, tempo);
                REQUIRE(expected.size() > 3u * signature.stepsPerBar);
                const int64_t end = tempo.beatsToFrame(5.0 * signature.beatsPerBar);
                for (const uint32_t block : {96u, 256u, 1024u}) {
                    INFO(signature.name << " at " << bpm << " BPM, swing " << swing << ", block " << block);
                    const std::vector<Hit> yielded = collectHits(*scheduler, *table, tempo, 2, 0, end, block);
                    REQUIRE(yielded.size() == expected.size());
                    REQUIRE(yielded == expected);
                }
            }
        }
    }
}

TEST_CASE("the swing delays the odd steps by swing / 100 of a third of a step", "[drums][scheduler]") {
    // contracts/drum-sounds-and-timing.md §5: at 4/4 and 120 BPM a step is 125 ms; the second step lies at 125.0 ms
    // without swing, 145.8 ms at 50 % and 166.7 ms at 100 %, two thirds of the way from the first step to the third.
    auto scheduler = std::make_unique<tembra::DrumScheduler>();
    const tembra::TempoMap tempo = tempoOf(120.0, kFourFour);
    const std::vector<std::pair<uint32_t, int64_t>> rows{{0u, 6000}, {50u, 7000}, {100u, 8000}};
    for (const auto& [swing, second] : rows) {
        auto raw = makeTable();
        drumTrack(*raw, 0, 1, 0, swing);
        tembra_pattern_clip& clip = addClip(*raw, 0, 0.0, 4.0);
        for (uint32_t step = 0; step < 4; ++step) setStep(clip, 0, step, kClosedHat);
        const auto table = applied(*raw);
        const std::vector<Hit> hits = collectHits(*scheduler, *table, tempo, 0, 0, 24000, 256);
        REQUIRE(hits.size() == 4);
        CHECK(hits[0].frame == 0);
        CHECK(hits[1].frame == second);
        CHECK(hits[2].frame == 12000);  // an even step never moves
        CHECK(hits[3].frame == 12000 + second);
        CHECK(tembra::DrumScheduler::hitBeat(clip, 16, 0.25, swing, 0, 0, 1) == closedFormBeat(clip, kFourFour, swing, 0, 0, 1));
    }
}

TEST_CASE("a clip's offset starts the pattern at a later bar and its length cuts the last repetition", "[drums][scheduler]") {
    auto scheduler = std::make_unique<tembra::DrumScheduler>();
    const tembra::TempoMap tempo = tempoOf(120.0, kFourFour);
    auto raw = makeTable();
    drumTrack(*raw, 0);
    // A two-bar pattern: a kick on the first bar's downbeat, a snare on the second's, a clap on the second bar's last
    // step. The clip begins one bar into it at beat 8 and is six and a half beats long.
    tembra_pattern_clip& clip = addClip(*raw, 0, 8.0, 6.5, 4.0, 2);
    setStep(clip, 0, 0, kKick, TEMBRA_DRUM_ACCENT);
    setStep(clip, 1, 0, kSnare, TEMBRA_DRUM_SOFT);
    setStep(clip, 1, 15, kClap);
    const auto table = applied(*raw);
    const std::vector<Hit> hits = collectHits(*scheduler, *table, tempo, 0, 0, tempo.beatsToFrame(24.0), 1024);
    // origin = 8 - 4 = 4: the snare of bar 1 at beat 8, the clap at 11.75, the kick of the next repetition at 12, and
    // the snare at 16 is beyond the clip's end at 14.5.
    const std::vector<Hit> expected{{8 * 24000, kSnare, TEMBRA_DRUM_SOFT}, {282000, kClap, TEMBRA_DRUM_NORMAL}, {12 * 24000, kKick, TEMBRA_DRUM_ACCENT}};
    REQUIRE(hits == expected);

    SECTION("a hit at the clip's end does not begin: the end is open") {
        auto cut = makeTable();
        drumTrack(*cut, 0);
        tembra_pattern_clip& short1 = addClip(*cut, 0, 0.0, 4.0, 0.0, 1);  // one bar of a one-bar pattern
        setStep(short1, 0, 0, kKick);
        setStep(short1, 0, 15, kClosedHat);
        const auto cutTable = applied(*cut);
        const std::vector<Hit> cutHits = collectHits(*scheduler, *cutTable, tempo, 0, 0, tempo.beatsToFrame(12.0), 256);
        const std::vector<Hit> cutExpected{{0, kKick, TEMBRA_DRUM_NORMAL}, {90000, kClosedHat, TEMBRA_DRUM_NORMAL}};
        REQUIRE(cutHits == cutExpected);  // the kick of the next repetition would lie at beat 4, the clip's end
    }
    SECTION("a clip cut inside a step keeps the hits before the cut") {
        auto cut = makeTable();
        drumTrack(*cut, 0);
        tembra_pattern_clip& partial = addClip(*cut, 0, 0.0, 0.6, 0.0, 1);
        for (uint32_t step = 0; step < 16; ++step) setStep(partial, 0, step, kClosedHat);
        const auto cutTable = applied(*cut);
        const std::vector<Hit> cutHits = collectHits(*scheduler, *cutTable, tempo, 0, 0, 96000, 96);
        const std::vector<Hit> cutExpected{{0, kClosedHat, TEMBRA_DRUM_NORMAL}, {6000, kClosedHat, TEMBRA_DRUM_NORMAL}, {12000, kClosedHat, TEMBRA_DRUM_NORMAL}};
        REQUIRE(cutHits == cutExpected);
    }
}

TEST_CASE("a step at or beyond steps_per_bar and a bar beyond the pattern's are silent", "[drums][scheduler]") {
    auto scheduler = std::make_unique<tembra::DrumScheduler>();
    const Signature& threeFour = kSignatures[1];
    const tembra::TempoMap tempo = tempoOf(120.0, threeFour);
    auto raw = makeTable(threeFour);
    drumTrack(*raw, 0);
    tembra_pattern_clip& clip = addClip(*raw, 0, 0.0, 12.0, 0.0, 2);
    setStep(clip, 0, 11, kKick);
    // What a 4/4 pattern left behind when the signature became 3/4, and what a four-bar one left when it became two:
    for (uint32_t step = 12; step < TEMBRA_DRUM_MAX_STEPS; ++step) setStep(clip, 0, step, kSnare, TEMBRA_DRUM_ACCENT);
    for (uint32_t step = 0; step < TEMBRA_DRUM_MAX_STEPS; ++step) setStep(clip, 2, step, kCrash, TEMBRA_DRUM_ACCENT);
    for (uint32_t step = 0; step < TEMBRA_DRUM_MAX_STEPS; ++step) setStep(clip, 3, step, kCrash, TEMBRA_DRUM_ACCENT);
    const auto table = applied(*raw);
    const std::vector<Hit> hits = collectHits(*scheduler, *table, tempo, 0, 0, tempo.beatsToFrame(12.0), 256);
    const std::vector<Hit> expected{{66000, kKick, TEMBRA_DRUM_NORMAL}, {66000 + 144000, kKick, TEMBRA_DRUM_NORMAL}};
    REQUIRE(hits == expected);
}

TEST_CASE("the hit at the frame playback starts at is yielded, and the one at a segment's end waits for the next", "[drums][scheduler]") {
    auto scheduler = std::make_unique<tembra::DrumScheduler>();
    const tembra::TempoMap tempo = tempoOf(97.3, kFourFour);
    auto raw = makeTable();
    drumTrack(*raw, 0, 1, 0, 33);
    tembra_pattern_clip& clip = addClip(*raw, 0, 2.0, 8.0, 0.0, 1);
    for (uint32_t step = 0; step < 16; ++step) setStep(clip, 0, step, kKick);
    const auto table = applied(*raw);
    for (uint32_t step = 0; step < 16; ++step) {
        const int64_t frame = tempo.beatsToFrame(closedFormBeat(clip, kFourFour, 33, 0, 0, step));
        INFO("step " << step << " at frame " << frame);
        scheduler->collect(*table, tempo, frame, frame + 96);  // playback starts on the hit: a <= f
        REQUIRE(scheduler->count(0) == 1);
        CHECK(scheduler->events(0)[0].offset == 0);
        scheduler->collect(*table, tempo, frame - 96, frame);  // the segment that ends on it: f < b
        CHECK(scheduler->count(0) == 0);
        scheduler->collect(*table, tempo, frame - 95, frame + 1);
        REQUIRE(scheduler->count(0) == 1);
        CHECK(scheduler->events(0)[0].offset == 95);
    }
}

TEST_CASE("ten minutes at 120 BPM: every hit is counted once and the last lies on the closed form", "[drums][scheduler]") {
    auto scheduler = std::make_unique<tembra::DrumScheduler>();
    const tembra::TempoMap tempo = tempoOf(120.0, kFourFour);
    auto raw = makeTable();
    drumTrack(*raw, 0, 1, 0, 33);
    tembra_pattern_clip& clip = addClip(*raw, 0, 0.0, 1200.0, 0.0, 1);  // 300 bars
    for (uint32_t step = 0; step < 16; ++step) setStep(clip, 0, step, kClosedHat);
    const auto table = applied(*raw);
    const int64_t end = 600LL * kRate;
    REQUIRE(tempo.beatsToFrame(1200.0) == end);
    for (const uint32_t block : {96u, 1024u}) {
        INFO("block " << block);
        uint64_t count = 0;
        int64_t last = -1;
        for (int64_t a = 0; a < end; a += block) {
            scheduler->collect(*table, tempo, a, std::min<int64_t>(a + block, end));
            for (uint32_t i = 0; i < scheduler->count(0); ++i) {
                const int64_t frame = a + scheduler->events(0)[i].offset;
                REQUIRE(frame > last);
                last = frame;
                ++count;
            }
        }
        CHECK(count == 300u * 16u);
        // Step 15 of the 300th repetition, swung: beat 1199.75 + 0.33 x 0.25 / 3.
        CHECK(last == tempo.beatsToFrame(closedFormBeat(clip, kFourFour, 33, 299, 0, 15)));
        CHECK(last == 28794660);
    }
}

TEST_CASE("a tempo change is followed from the block that takes the new map", "[drums][scheduler]") {
    auto scheduler = std::make_unique<tembra::DrumScheduler>();
    auto raw = makeTable();
    drumTrack(*raw, 0);
    tembra_pattern_clip& clip = addClip(*raw, 0, 0.0, 16.0, 0.0, 1);
    for (uint32_t step = 0; step < 16; step += 4) setStep(clip, 0, step, kKick);
    const auto table = applied(*raw);
    const tembra::TempoMap before = tempoOf(120.0, kFourFour);
    const tembra::TempoMap after = tempoOf(90.0, kFourFour);
    // Six and a half beats at 120, then the renderer keeps the beat and counts on in the new map's frames.
    const int64_t change = before.beatsToFrame(6.5);
    std::vector<Hit> hits = collectHits(*scheduler, *table, before, 0, 0, change, 256);
    REQUIRE(hits.size() == 7);
    CHECK(hits.back().frame == before.beatsToFrame(6.0));
    const int64_t resumed = after.beatsToFrame(before.frameToBeats(change));
    REQUIRE(resumed == after.beatsToFrame(6.5));
    const std::vector<Hit> rest = collectHits(*scheduler, *table, after, 0, resumed, after.beatsToFrame(16.0), 256);
    REQUIRE(rest.size() == 9);
    for (size_t i = 0; i < rest.size(); ++i) CHECK(rest[i].frame == after.beatsToFrame(7.0 + static_cast<double>(i)));
    CHECK(rest.front().frame == 224000);  // beat 7 at 90 BPM: 32 000 frames a beat
}

TEST_CASE("a track's list holds 32 hits a segment in the order of their offsets; more are dropped and counted", "[drums][scheduler]") {
    auto scheduler = std::make_unique<tembra::DrumScheduler>();
    const tembra::TempoMap tempo = tempoOf(240.0, kFourFour);
    auto raw = makeTable();
    drumTrack(*raw, 0);
    drumTrack(*raw, 5, 9);
    // Five clips of one track over the same bar, every sound on every step: 40 hits a step time. Track 5 has one such clip.
    for (uint32_t copy = 0; copy < 5; ++copy) {
        tembra_pattern_clip& clip = addClip(*raw, 0, 0.0, 4.0);
        for (uint32_t step = 0; step < 16; ++step) clip.steps[0][step] = 0xaaaa;
    }
    tembra_pattern_clip& other = addClip(*raw, 5, 0.0, 4.0);
    for (uint32_t step = 0; step < 16; ++step) other.steps[0][step] = 0xffff;
    const auto table = applied(*raw);

    scheduler->collect(*table, tempo, 0, 3000);  // one step time
    REQUIRE(scheduler->count(0) == tembra::DrumScheduler::kMaxEvents);
    CHECK(scheduler->dropped() == 8);
    REQUIRE(scheduler->count(5) == 8);
    for (uint32_t sound = 0; sound < 8; ++sound) {
        CHECK(scheduler->events(5)[sound].sound == sound);  // hits of one frame in the order of the sounds
        CHECK(scheduler->events(5)[sound].level == TEMBRA_DRUM_ACCENT);
        CHECK(scheduler->events(5)[sound].offset == 0);
    }
    CHECK(scheduler->count(1) == 0);

    // A segment of the largest size holds two step times at 240 BPM: 16 hits of track 5 in offset order, and the
    // next collect starts from nothing.
    scheduler->collect(*table, tempo, 0, 4096);
    REQUIRE(scheduler->count(5) == 16);
    for (uint32_t i = 0; i < 16; ++i) CHECK(scheduler->events(5)[i].offset == (i < 8 ? 0u : 3000u));
    CHECK(scheduler->count(0) == tembra::DrumScheduler::kMaxEvents);
    CHECK(scheduler->dropped() == 48);
    scheduler->collect(*table, tempo, 100, 2900);
    CHECK(scheduler->count(0) == 0);
    CHECK(scheduler->count(5) == 0);
    CHECK(scheduler->dropped() == 0);
    scheduler->collect(*table, tempo, 0, 3000);
    scheduler->clear();
    CHECK(scheduler->count(0) == 0);
    CHECK(scheduler->dropped() == 0);
}

TEST_CASE("two clips of one track are merged by offset, and a clip of a track that is no drum track yields nothing", "[drums][scheduler]") {
    auto scheduler = std::make_unique<tembra::DrumScheduler>();
    const tembra::TempoMap tempo = tempoOf(120.0, kFourFour);
    auto raw = makeTable();
    drumTrack(*raw, 1);
    tembra_pattern_clip& late = addClip(*raw, 1, 0.0, 4.0);
    setStep(late, 0, 1, kSnare);  // frame 6000
    tembra_pattern_clip& early = addClip(*raw, 1, 0.0, 4.0);
    setStep(early, 0, 0, kCrash);  // frame 0, from the later clip of the table
    const auto table = applied(*raw);
    scheduler->collect(*table, tempo, 0, 4096);
    REQUIRE(scheduler->count(1) == 1);
    CHECK(scheduler->events(1)[0].sound == kCrash);
    scheduler->collect(*table, tempo, 2000, 6096);
    REQUIRE(scheduler->count(1) == 1);
    CHECK(scheduler->events(1)[0].offset == 4000);
    CHECK(scheduler->events(1)[0].sound == kSnare);

    // The callback's own copy may name a track the table no longer calls a drum track only through a host's mistake
    // (the ABI refuses it): the scheduler still yields nothing for it.
    auto broken = std::make_unique<tembra::DrumTable>();
    broken->fill(*raw, 0);
    broken->tracks[1].is_drum = 0;
    scheduler->collect(*broken, tempo, 0, 4096);
    CHECK(scheduler->count(1) == 0);
}
