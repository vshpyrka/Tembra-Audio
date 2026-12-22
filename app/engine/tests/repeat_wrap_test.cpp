// The repeat's wrap (feature 014; contracts/engine-c-abi-v12.md "Renderer rules" 13 and 14; contracts/
// drum-sounds-and-timing.md §6; spec FR-054 to FR-056): at a span's end the clock goes back to its start inside the
// block. Held here: the first hit of every pass begins exactly one span after the one before, over 500 passes and at
// three block sizes; plain clips on other tracks are sample for sample the unwrapped render on every pass, outside the
// fades; a clip that follows the tempo is on every pass after the first the render that starts at the span's start; a
// clip that begins inside the span sounds on every pass; drum voices and a rack's tail ring across; the click keeps to
// the bars; a hit at the span's end never sounds; a span shorter than a block wraps several times in it; one shorter
// than 480 frames never does.
#include <catch2/catch_approx.hpp>
#include <catch2/catch_test_macros.hpp>

#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

#include "drum_fixtures.h"
#include "drum_harness.h"
#include "drums/drum_voices.h"
#include "effects/effect_pool.h"
#include "metronome/metronome_renderer.h"
#include "renderer_harness.h"
#include "tembra_engine.h"
#include "test_effects.h"
#include "timeline/clip_source.h"
#include "transport/repeat_span.h"

using namespace tembra::drumfx;
using Catch::Approx;
using tembra::harness::ClipSpec;
using tembra::harness::kBlocks;
using tembra::harness::kLongSource;
using tembra::harness::kRate;
using tembra::harness::offsetRamp;
using tembra::harness::tempoOf;

namespace {

constexpr int64_t kFade = tembra::kRepeatFadeFrames;

tembra_repeat_rule ruleOf(double start, double end, double period, double offset = 0.0) {
    tembra_repeat_rule rule{};
    rule.clip_start_beats = start;
    rule.clip_end_beats = end;
    rule.period_beats = period;
    rule.offset_beats = offset;
    return rule;
}

/** One bar in 4/4 on [track] from beat 0 for 64 beats, with [sound] on [step]. */
std::unique_ptr<tembra_drum_table> oneBar(uint32_t track, uint32_t sound, uint32_t step, uint32_t version = 1) {
    auto table = makeTable(kFourFour, version);
    drumTrack(*table, track);
    tembra_pattern_clip& clip = addClip(*table, track, 0.0, 64.0);
    setStep(clip, 0, step, sound);
    return table;
}

/** The frames at which the left channel steps up by more than [rise]: where a test sound begins. */
std::vector<size_t> onsets(const std::vector<float>& left, float rise) {
    std::vector<size_t> found;
    float before = 0.0f;
    for (size_t i = 0; i < left.size(); ++i) {
        if (left[i] - before > rise) found.push_back(i);
        before = left[i];
    }
    return found;
}

/** A source between 0.05 and 0.15 whose sample names its frame within a thousand: a second clip beside the ramp. */
tembra::FakeDecoder::Sample saw() {
    return [](int64_t frame, uint32_t) { return 0.05f + static_cast<float>(frame % 1000) * 1e-4f; };
}

/** A mono triangle of [period] frames within +-[peak], from whole-number arithmetic: what a stretched clip plays. */
tembra::FakeDecoder::Sample triangle(int64_t period, float peak) {
    return [period, peak](int64_t frame, uint32_t) {
        const int64_t phase = frame % period;
        const int64_t half = period / 2;
        const int64_t rise = phase < half ? phase : period - phase;
        return peak * (static_cast<float>(rise * 2 - half) / static_cast<float>(half));
    };
}

/** Moves the stopped playhead of [d] to [frame] and starts playing there, as the session does before a repeat. */
void playFrom(DrumHarness& d, int64_t frame, const tembra::TempoMap& tempo) {
    d.h.seek(frame);
    d.render(256);
    REQUIRE(d.renderer().record().frame == frame);
    d.h.play(tempo);
}

/**
 * The scene of the other tracks' tests at 120 BPM: a drum track with a Kick on every bar's first step, a plain clip
 * that lies under the whole span, and one that begins a beat into the span, later than a head reaches, and ends
 * before the span does.
 */
struct Scene {
    DrumHarness d{3, 120.0};
    std::unique_ptr<tembra_drum_table> table = oneBar(0, kKick, 0);
    tembra::ClipSource* under = nullptr;
    tembra::ClipSource* inside = nullptr;

    Scene() {
        under = d.h.addSource(kLongSource, offsetRamp(0.1f));
        inside = d.h.addSource(kLongSource, saw());
        d.h.arrange({{1, under, 0.0, 0, kLongSource}, {2, inside, 5.0, 1000, 30000}}, 3);
        d.publish(*table);
    }
};

}  // namespace

TEST_CASE("over 500 passes the first hit of a pass begins exactly one span after the one before", "[drums][repeat][wrap]") {
    // 2/4 at 240 BPM: a bar of 24 000 frames, a Kick on its first step.
    const tembra::TempoMap tempo = tempoOf(240.0, 2);
    const int64_t span = 24000;
    for (const uint32_t block : kBlocks) {
        INFO("block " << block);
        DrumHarness d(1, 240.0);
        d.renderer().setTempo(tempo);
        auto table = makeTable(kSignatures[3]);
        drumTrack(*table, 0);
        setStep(addClip(*table, 0, 0.0, 64.0), 0, 0, kKick);
        d.publish(*table);
        const tembra_repeat_rule rule = ruleOf(0.0, 64.0, 2.0);
        d.h.setRepeat(&rule);
        const int64_t start = tempo.beatsToFrame(4.0);
        playFrom(d, start, tempo);
        const std::vector<float> out = d.render(static_cast<uint32_t>(500 * span + 2400), block);
        const std::vector<size_t> hits = onsets(out, 0.01f);
        REQUIRE(hits.size() == 501);
        for (size_t pass = 0; pass < hits.size(); ++pass) {
            if (hits[pass] != pass * static_cast<size_t>(span)) FAIL("pass " << pass << " begins at " << hits[pass]);
        }
        const tembra_drum_state state = d.renderer().drumState();
        CHECK(state.passes == 500);
        CHECK(state.repeat_armed == 1);
        CHECK(state.span_start_beats == 4.0);
        CHECK(state.span_end_beats == 6.0);
        CHECK(d.renderer().inexactPassages() == 0);
        CHECK(d.renderer().lateHits() == 0);
        // The clock never left the span.
        const tembra::TransportRecord record = d.renderer().record();
        CHECK(record.frame >= start);
        CHECK(record.frame < start + span);
    }
}

TEST_CASE("plain clips on the other tracks are the unwrapped render on every pass, outside the fades", "[drums][repeat][wrap]") {
    const tembra::TempoMap tempo = tempoOf(120.0);
    const int64_t start = tempo.beatsToFrame(4.0);
    const int64_t span = tempo.beatsToFrame(8.0) - start;  // 96 000 frames
    const uint32_t passes = 12;
    for (const uint32_t block : kBlocks) {
        INFO("block " << block);
        // The unwrapped render: the same project without a rule, played once through the span.
        Scene linear;
        playFrom(linear.d, start, tempo);
        const std::vector<float> reference = linear.d.render(static_cast<uint32_t>(span), block);

        Scene looped;
        const tembra_repeat_rule rule = ruleOf(0.0, 64.0, 4.0);
        looped.d.h.setRepeat(&rule);
        playFrom(looped.d, start, tempo);
        std::vector<std::unique_ptr<tembra_drum_table>> edits;
        std::vector<float> out;
        for (uint32_t pass = 0; pass <= passes; ++pass) {
            // A table on every pass, as an edit to the pattern publishes one: nothing of the other tracks is prepared again.
            edits.push_back(oneBar(0, kKick, 0, pass + 2));
            looped.d.publish(*edits.back());
            const std::vector<float> part = looped.d.render(static_cast<uint32_t>(span), block);
            out.insert(out.end(), part.begin(), part.end());
        }
        // The first pass came in from the same place: the unwrapped render up to the fade before the span's end.
        for (int64_t j = 0; j < span - kFade; ++j) {
            if (out[static_cast<size_t>(j)] != reference[static_cast<size_t>(j)]) FAIL("the first pass differs at " << j);
        }
        for (uint32_t pass = 1; pass <= passes; ++pass) {
            const size_t at = static_cast<size_t>(pass) * static_cast<size_t>(span);
            for (int64_t j = kFade; j < span - kFade; ++j) {
                if (out[at + static_cast<size_t>(j)] != reference[static_cast<size_t>(j)]) FAIL("pass " << pass << " differs at " << j);
            }
            // Inside the fades the clip is quieter and never louder; at the wrap itself only the Kick sounds.
            const float clipAtStart = 0.1f + static_cast<float>(start % tembra::harness::kRampPeriod) * 1e-6f;
            CHECK(out[at] == Approx(reference[0] - clipAtStart).margin(1e-5));
            CHECK(out[at + 120] < reference[120]);
            CHECK(out[at + 120] > reference[120] - clipAtStart);
            CHECK(out[at - 1] < reference[static_cast<size_t>(span) - 1] - 0.05f);  // the last frame before the wrap: all but faded out
            CHECK(out[at - 120] < reference[static_cast<size_t>(span) - 120]);
        }
        // The clip that begins inside the span sounded on every pass (the comparison above covers its frames), nothing
        // was missed and nothing counted.
        CHECK(reference[static_cast<size_t>(tempo.beatsToFrame(5.0) - start) + 10] > reference[static_cast<size_t>(tempo.beatsToFrame(5.0) - start) - 10] + 0.04f);
        CHECK(looped.d.renderer().inexactPassages() == 0);
        CHECK(looped.d.renderer().starvation() == 0);
        CHECK(linear.d.renderer().starvation() == 0);
        CHECK(looped.d.renderer().drumState().passes == passes + 1);
        CHECK(looped.d.renderer().drumState().table_version == passes + 2);
    }
}

TEST_CASE("a clip that follows the tempo is on every pass after the first the render that starts at the span's start", "[drums][repeat][wrap][stretch]") {
    const tembra::TempoMap tempo = tempoOf(120.0);
    const int64_t start = tempo.beatsToFrame(4.0);
    const int64_t span = tempo.beatsToFrame(8.0) - start;
    const uint32_t passes = 4;
    const auto build = [](DrumHarness& d) {
        // The clip's own tempo is 100: at the project's 120 it plays 1.2 times as fast, through the stretcher.
        tembra::ClipSource* pad = d.h.addSource(kLongSource, triangle(218, 0.2f));
        d.h.arrange({{1, pad, 0.0, 0, kLongSource, 100}}, 2);
    };
    for (const uint32_t block : {256u, 1024u}) {
        INFO("block " << block);
        DrumHarness linear(2, 120.0);
        build(linear);
        playFrom(linear, start, tempo);
        const std::vector<float> reference = linear.render(static_cast<uint32_t>(span), block);

        DrumHarness looped(2, 120.0);
        build(looped);
        // The pattern clip begins at beat 4: a beat before it there is no span, and nothing wraps on the way in.
        const tembra_repeat_rule rule = ruleOf(4.0, 64.0, 4.0);
        looped.h.setRepeat(&rule);
        // The first pass comes in from a beat before the span: its stretcher's run began there, not at the span's start.
        const int64_t lead = start - tempo.beatsToFrame(3.0);
        playFrom(looped, tempo.beatsToFrame(3.0), tempo);
        looped.render(static_cast<uint32_t>(lead), block);
        const std::vector<float> out = looped.render(static_cast<uint32_t>(span * (passes + 1)), block);
        float loudest = 0.0f;
        for (uint32_t pass = 1; pass <= passes; ++pass) {
            const size_t at = static_cast<size_t>(pass) * static_cast<size_t>(span);
            for (int64_t j = kFade; j < span - kFade; ++j) {
                if (out[at + static_cast<size_t>(j)] != reference[static_cast<size_t>(j)]) FAIL("pass " << pass << " differs at " << j);
                loudest = std::max(loudest, std::fabs(out[at + static_cast<size_t>(j)]));
            }
        }
        CHECK(loudest > 0.1f);  // the clip sounds: the comparison is of audio, not of silence
        // Where a head ends (16 384 frames after the span's start) the stream goes on without a step: the two sides of
        // that frame differ no more than the triangle's own slope allows.
        const float slope = 0.2f * 4.0f / 218.0f * 1.5f;
        for (uint32_t pass = 1; pass <= passes; ++pass) {
            const size_t edge = static_cast<size_t>(pass) * static_cast<size_t>(span) + tembra::ClipSource::kFifoFrames;
            CHECK(std::fabs(out[edge] - out[edge - 1]) < slope);
        }
        CHECK(looped.renderer().inexactPassages() == 0);
        CHECK(looped.renderer().starvation() == 0);
        CHECK(looped.renderer().drumState().passes == passes + 1);
    }
}

TEST_CASE("a crash and a rack's tail ring across the wrap", "[drums][repeat][wrap]") {
    const tembra::TempoMap tempo = tempoOf(120.0);
    const int64_t start = tempo.beatsToFrame(4.0);
    const int64_t span = tempo.beatsToFrame(8.0) - start;
    auto pool = std::make_unique<tembra::fx::EffectPool>();
    pool->open(kRate);
    {
        DrumHarness d(2, 120.0);
        d.renderer().setEffects(pool.get());
        // A Crash on the bar's last step, 6 000 frames before the span's end: 3 600 of its 9 600 frames are left at the wrap.
        auto table = oneBar(0, kCrash, 15);
        d.publish(*table);
        // A blip of 2 400 frames on the last beat through an echo of 30 000 frames at half level: the echo of a blip
        // that began at beat 7 sounds 6 000 frames after the wrap.
        tembra::ClipSource* blip = d.h.addSource(kLongSource, tembra::harness::constant(0.2f));
        d.h.arrange({{1, blip, 7.0, 0, 2400}}, 2);
        uint32_t echo = 0;
        REQUIRE(pool->adoptForTest(std::make_unique<tembra::testfx::EchoEffect>(30000, 0.5f), nullptr, 0, echo) == TEMBRA_OK);
        REQUIRE(pool->setRack(1, &echo, 1) == TEMBRA_OK);
        const tembra_repeat_rule rule = ruleOf(0.0, 64.0, 4.0);
        d.h.setRepeat(&rule);
        playFrom(d, start, tempo);
        const std::vector<float> out = d.render(static_cast<uint32_t>(span * 4), 256);
        const std::vector<float>& crash = d.pcm(0, kCrash);
        const float level = tembra::DrumVoices::levelGain(TEMBRA_DRUM_NORMAL);
        // The first pass begins in silence: nothing rang before it.
        CHECK(out[1000] == 0.0f);
        CHECK(out[7000] == 0.0f);
        for (uint32_t pass = 1; pass < 4; ++pass) {
            INFO("pass " << pass);
            const size_t at = static_cast<size_t>(pass) * static_cast<size_t>(span);
            // The Crash that began before the wrap goes on through it, frame for frame.
            CHECK(out[at - 1] == Approx(level * crash[5999]).margin(1e-6));
            CHECK(out[at] == Approx(level * crash[6000]).margin(1e-6));
            CHECK(out[at + 1000] == Approx(level * crash[7000]).margin(1e-6));
            CHECK(out[at + 3700] == 0.0f);
            // The echo of the blip before the wrap sounds after it: the rack was not reset.
            CHECK(out[at + 6000 - 1] == 0.0f);
            CHECK(out[at + 7000] == Approx(0.1f).margin(1e-6));
            CHECK(out[at + 8500] == 0.0f);
        }
        CHECK(d.renderer().drumState().passes == 4);
        CHECK(d.renderer().inexactPassages() == 0);
        d.renderer().silence();  // the racks drop their effects before the pool frees them, as when a transport closes
    }
    pool->close();
}

TEST_CASE("the click is anchored again at the wrap and keeps to the bars", "[drums][repeat][wrap][click]") {
    const tembra::TempoMap tempo = tempoOf(120.0);
    const tembra::ClickSet clicks = tembra::harness::impulseSet();
    const auto impulses = [](const std::vector<float>& left, size_t from, size_t to) {
        std::vector<std::pair<size_t, float>> found;
        for (size_t i = from; i < to; ++i) {
            if (left[i] > 0.05f) found.emplace_back(i - from, left[i]);
        }
        return found;
    };
    SECTION("a span of one bar: the accent on every pass's first frame") {
        tembra::MetronomeRenderer metronome(kRate);
        metronome.setGrid(tembra::harness::fourFour(120.0));
        metronome.setSet(&clicks);
        {
            DrumHarness d(1, 120.0);
            d.renderer().setMetronome(&metronome);
            d.renderer().setMetronomeEnabled(true);
            const tembra_repeat_rule rule = ruleOf(0.0, 64.0, 4.0);
            d.h.setRepeat(&rule);
            playFrom(d, tempo.beatsToFrame(4.0), tempo);
            const std::vector<float> out = d.render(96000 * 5, 256);
            for (size_t pass = 0; pass < 5; ++pass) {
                INFO("pass " << pass);
                const auto found = impulses(out, pass * 96000, (pass + 1) * 96000);
                REQUIRE(found.size() == 4);
                for (size_t beat = 0; beat < 4; ++beat) {
                    CHECK(found[beat].first == beat * 24000);
                    CHECK(found[beat].second == Approx(beat == 0 ? 0.9f : 0.3f).margin(1e-6));
                }
            }
            d.renderer().setMetronome(nullptr);
        }
    }
    SECTION("a span that begins inside a bar: the click of its own beats, never the accent") {
        tembra::MetronomeRenderer metronome(kRate);
        metronome.setGrid(tembra::harness::fourFour(120.0));
        metronome.setSet(&clicks);
        {
            DrumHarness d(1, 120.0);
            d.renderer().setMetronome(&metronome);
            d.renderer().setMetronomeEnabled(true);
            // The clip begins with its pattern's third beat at beat 6: its first span is beats 6 and 7.
            const tembra_repeat_rule rule = ruleOf(6.0, 64.0, 4.0, 2.0);
            d.h.setRepeat(&rule);
            playFrom(d, tempo.beatsToFrame(6.0), tempo);
            const std::vector<float> out = d.render(48000 * 6, 1024);
            for (size_t pass = 0; pass < 6; ++pass) {
                INFO("pass " << pass);
                const auto found = impulses(out, pass * 48000, (pass + 1) * 48000);
                REQUIRE(found.size() == 2);
                CHECK(found[0].first == 0);
                CHECK(found[1].first == 24000);
                CHECK(found[0].second == Approx(0.3f).margin(1e-6));
                CHECK(found[1].second == Approx(0.3f).margin(1e-6));
            }
            CHECK(d.renderer().drumState().span_start_beats == 6.0);
            CHECK(d.renderer().drumState().span_end_beats == 8.0);
            d.renderer().setMetronome(nullptr);
        }
    }
}

TEST_CASE("a hit at the span's start sounds on every pass and one at its end never", "[drums][repeat][wrap]") {
    const tembra::TempoMap tempo = tempoOf(120.0);
    const int64_t start = tempo.beatsToFrame(4.0);
    const int64_t span = 96000;
    // Two drum tracks: a Snare on the first step of the clip that repeats (beats 4 to 8), and on the other track a
    // clip that begins where that one ends, with a Clap on its first step: the hit at the span's end.
    const auto build = [](DrumHarness& d, std::unique_ptr<tembra_drum_table>& table) {
        table = makeTable();
        drumTrack(*table, 0, 1);
        drumTrack(*table, 1, 2);
        setStep(addClip(*table, 0, 4.0, 4.0), 0, 0, kSnare);
        setStep(addClip(*table, 1, 8.0, 4.0), 0, 0, kClap);
        d.publish(*table);
    };
    const float level = tembra::DrumVoices::levelGain(TEMBRA_DRUM_NORMAL);

    DrumHarness linear(2, 120.0);
    std::unique_ptr<tembra_drum_table> linearTable;
    build(linear, linearTable);
    playFrom(linear, start, tempo);
    const std::vector<float> straight = linear.render(static_cast<uint32_t>(span + 2400), 256);
    const float snare = level * linear.pcm(0, kSnare)[0];
    const float clap = level * linear.pcm(0, kClap)[0];
    REQUIRE(straight[0] == Approx(snare).margin(1e-6));
    REQUIRE(straight[static_cast<size_t>(span)] == Approx(clap).margin(1e-6));  // without a rule the Clap sounds at beat 8

    DrumHarness looped(2, 120.0);
    std::unique_ptr<tembra_drum_table> loopedTable;
    build(looped, loopedTable);
    const tembra_repeat_rule rule = ruleOf(4.0, 8.0, 4.0);
    looped.h.setRepeat(&rule);
    playFrom(looped, start, tempo);
    const std::vector<float> out = looped.render(static_cast<uint32_t>(span * 6), 256);
    const std::vector<size_t> hits = onsets(out, 0.01f);
    REQUIRE(hits.size() == 6);
    for (size_t pass = 0; pass < 6; ++pass) {
        CHECK(hits[pass] == pass * static_cast<size_t>(span));
        CHECK(out[pass * static_cast<size_t>(span)] == Approx(snare).margin(1e-6));  // the Snare alone: no Clap beside it
    }
    CHECK(looped.renderer().lateHits() == 0);
}

TEST_CASE("a span shorter than a block wraps as often as it ends inside the block", "[drums][repeat][wrap]") {
    const tembra::TempoMap tempo = tempoOf(120.0);
    // A clip of a twentieth of a beat at beat 8: a span of 1 200 frames. The drum table's own clip is the whole bar,
    // so the Kick of beat 8 is the hit at the span's start.
    const tembra_repeat_rule rule = ruleOf(8.0, 8.05, 4.0);
    const int64_t start = tempo.beatsToFrame(8.0);
    const int64_t span = 1200;
    const uint32_t passes = 60;
    for (const uint32_t block : {96u, 1024u, 4096u}) {
        INFO("block " << block);
        const auto build = [](DrumHarness& d, std::unique_ptr<tembra_drum_table>& table) {
            table = oneBar(0, kKick, 0);
            d.publish(*table);
            tembra::ClipSource* under = d.h.addSource(kLongSource, offsetRamp(0.1f));
            d.h.arrange({{1, under, 0.0, 0, kLongSource}}, 2);
        };
        DrumHarness linear(2, 120.0);
        std::unique_ptr<tembra_drum_table> linearTable;
        build(linear, linearTable);
        playFrom(linear, start, tempo);
        const std::vector<float> reference = linear.render(static_cast<uint32_t>(span), block);

        DrumHarness looped(2, 120.0);
        std::unique_ptr<tembra_drum_table> loopedTable;
        build(looped, loopedTable);
        looped.h.setRepeat(&rule);
        playFrom(looped, start, tempo);
        const std::vector<float> out = looped.render(static_cast<uint32_t>(span * passes), block);
        const std::vector<size_t> hits = onsets(out, 0.01f);
        REQUIRE(hits.size() == passes);
        for (size_t pass = 0; pass < passes; ++pass) {
            if (hits[pass] != pass * static_cast<size_t>(span)) FAIL("pass " << pass << " begins at " << hits[pass]);
        }
        // The other track on every pass: the unwrapped render between the fades (a Kick that is hit again lets the one
        // before it go inside the fade's 240 frames).
        for (uint32_t pass = 1; pass < passes; ++pass) {
            const size_t at = static_cast<size_t>(pass) * static_cast<size_t>(span);
            for (int64_t j = kFade; j < span - kFade; ++j) {
                if (out[at + static_cast<size_t>(j)] != reference[static_cast<size_t>(j)]) FAIL("pass " << pass << " differs at " << j);
            }
        }
        const tembra_drum_state state = looped.renderer().drumState();
        CHECK(state.passes == passes);
        CHECK(state.span_start_beats == 8.0);
        CHECK(state.span_end_beats == 8.05);
        CHECK(looped.renderer().inexactPassages() == 0);
        CHECK(looped.renderer().starvation() == 0);
        // The last frame rendered was the span's last and the wrap is made there: the next block begins at the span's start.
        looped.render(96, 96);
        CHECK(looped.renderer().record().frame == start);
        CHECK(looped.renderer().drumState().passes == passes);
    }
}

TEST_CASE("a rule whose spans are shorter than 480 frames never wraps: the block is the linear render", "[drums][repeat][wrap]") {
    const tembra::TempoMap tempo = tempoOf(120.0);
    const int64_t start = tempo.beatsToFrame(8.0);
    const auto render = [&](const tembra_repeat_rule* rule, uint32_t block, tembra_drum_state& state, int64_t& position) {
        Scene scene;
        if (rule != nullptr) scene.d.h.setRepeat(rule);
        playFrom(scene.d, start, tempo);
        std::vector<float> out = scene.d.render(48000, block);
        state = scene.d.renderer().drumState();
        position = scene.d.renderer().record().frame;
        return out;
    };
    // A clip of 360 frames, and one whose every repetition is 300 frames long (the ABI refuses a period under a beat,
    // so only a clip can be that short; the session's own spans are whole sixteenth notes).
    const tembra_repeat_rule tiny = ruleOf(8.0, 8.015, 4.0);
    const tembra_repeat_rule cut = ruleOf(8.0, 8.0125, 1.0);
    for (const uint32_t block : kBlocks) {
        INFO("block " << block);
        tembra_drum_state plain{};
        int64_t plainAt = 0;
        const std::vector<float> reference = render(nullptr, block, plain, plainAt);
        for (const tembra_repeat_rule* rule : {&tiny, &cut}) {
            tembra_drum_state state{};
            int64_t at = 0;
            const std::vector<float> out = render(rule, block, state, at);
            REQUIRE(out.size() == reference.size());
            for (size_t i = 0; i < out.size(); ++i) {
                if (out[i] != reference[i]) FAIL("the render differs at " << i);
            }
            CHECK(state.passes == 0);
            CHECK(state.repeat_armed == 0);
            CHECK(state.span_end_beats == 0.0);
            CHECK(at == plainAt);
        }
    }
}
