// The repeat's span (feature 014; contracts/engine-c-abi-v12.md "Renderer rules" 13, spec FR-054, FR-055): the
// repetition of the pattern the playhead is in, cut by the clip, as frames the callback and the heads' builder agree
// on; no span outside the clip, under 480 frames, or while a count-in or a take runs; the rule's size, and the argument
// and state errors of tembra_transport_set_repeat.
#include <catch2/catch_test_macros.hpp>

#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <limits>
#include <string>
#include <vector>

#include "drum_harness.h"
#include "renderer_harness.h"
#include "tembra_engine.h"
#include "timeline/clip_source.h"
#include "transport/repeat_rule.h"
#include "transport/repeat_span.h"
#include "wav_fixtures.h"

using tembra::RepeatRule;
using tembra::RepeatSpan;
using tembra::TempoMap;
using tembra::harness::constant;
using tembra::harness::kLongSource;
using tembra::harness::tempoOf;

namespace {

tembra_repeat_rule abiRule(double start, double end, double period, double offset = 0.0) {
    tembra_repeat_rule rule{};
    rule.clip_start_beats = start;
    rule.clip_end_beats = end;
    rule.period_beats = period;
    rule.offset_beats = offset;
    return rule;
}

RepeatRule ruleOf(double start, double end, double period, double offset = 0.0) {
    return RepeatRule::of(abiRule(start, end, period, offset), false, 1);
}

RepeatSpan spanAtBeat(const RepeatRule& rule, const TempoMap& tempo, double beat) {
    return tembra::repeatSpanAt(rule, tempo, tempo.beatsToFrame(beat));
}

/** The span is the repetition from [startBeats] to [endBeats], at the frames the tempo map gives those beats. */
void checkSpan(const RepeatSpan& span, const TempoMap& tempo, double startBeats, double endBeats) {
    REQUIRE(span.exists());
    CHECK(span.startBeats == startBeats);
    CHECK(span.endBeats == endBeats);
    CHECK(span.start == tempo.beatsToFrame(startBeats));
    CHECK(span.end == tempo.beatsToFrame(endBeats));
}

}  // namespace

TEST_CASE("the span is the repetition the playhead is in, cut by the clip", "[drums][repeat][span]") {
    const TempoMap tempo = tempoOf(120.0);  // 24 000 frames a beat
    const RepeatRule rule = ruleOf(8.0, 24.0, 4.0);
    // The first, a middle and the last repetition.
    checkSpan(spanAtBeat(rule, tempo, 8.0), tempo, 8.0, 12.0);
    checkSpan(spanAtBeat(rule, tempo, 17.3), tempo, 16.0, 20.0);
    checkSpan(spanAtBeat(rule, tempo, 23.99), tempo, 20.0, 24.0);
    CHECK(spanAtBeat(rule, tempo, 8.0).start == 192000);
    CHECK(spanAtBeat(rule, tempo, 8.0).end == 288000);
    // The clip's first frame and its last one.
    checkSpan(tembra::repeatSpanAt(rule, tempo, 192000), tempo, 8.0, 12.0);
    checkSpan(tembra::repeatSpanAt(rule, tempo, 575999), tempo, 20.0, 24.0);
    // A clip that ends inside a repetition cuts it.
    const RepeatRule cut = ruleOf(8.0, 22.0, 4.0);
    checkSpan(spanAtBeat(cut, tempo, 21.0), tempo, 20.0, 22.0);
    checkSpan(spanAtBeat(cut, tempo, 19.0), tempo, 16.0, 20.0);
}

TEST_CASE("outside the clip there is no span", "[drums][repeat][span]") {
    const TempoMap tempo = tempoOf(120.0);
    const RepeatRule rule = ruleOf(8.0, 24.0, 4.0);
    CHECK_FALSE(tembra::repeatSpanAt(rule, tempo, 191999).exists());  // the frame before the clip
    CHECK_FALSE(tembra::repeatSpanAt(rule, tempo, 576000).exists());  // the clip's end is not in it
    CHECK_FALSE(tembra::repeatSpanAt(rule, tempo, 0).exists());
    CHECK_FALSE(tembra::repeatSpanAt(rule, tempo, -48000).exists());  // a count-in runs before frame 0
    CHECK_FALSE(tembra::repeatSpanAt(rule, tempo, 48000LL * 3600).exists());
    // No rule: no span anywhere.
    const RepeatRule none{};
    CHECK_FALSE(none.present());
    CHECK_FALSE(tembra::repeatSpanAt(none, tempo, 0).exists());
    CHECK_FALSE(tembra::repeatSpanAt(none, tempo, 240000).exists());
    const RepeatSpan empty = tembra::repeatSpanAt(none, tempo, 240000);
    CHECK(empty.startBeats == 0.0);
    CHECK(empty.endBeats == 0.0);
}

TEST_CASE("a clip's offset moves the repetitions: the first and the last one may be cut", "[drums][repeat][span]") {
    const TempoMap tempo = tempoOf(120.0);
    // A pattern of two bars whose clip begins with its second bar: the origin lies a bar before the clip.
    const RepeatRule rule = ruleOf(8.0, 24.0, 8.0, 4.0);
    checkSpan(spanAtBeat(rule, tempo, 9.0), tempo, 8.0, 12.0);
    checkSpan(spanAtBeat(rule, tempo, 12.0), tempo, 12.0, 20.0);
    checkSpan(spanAtBeat(rule, tempo, 19.9), tempo, 12.0, 20.0);
    checkSpan(spanAtBeat(rule, tempo, 20.0), tempo, 20.0, 24.0);
}

TEST_CASE("the span in three signatures, at the frames of the tempo map", "[drums][repeat][span]") {
    SECTION("3/4 at 97.3") {
        TempoMap tempo = tempoOf(97.3, 3);
        const RepeatRule rule = ruleOf(6.0, 15.0, 3.0);
        checkSpan(spanAtBeat(rule, tempo, 6.5), tempo, 6.0, 9.0);
        checkSpan(spanAtBeat(rule, tempo, 11.0), tempo, 9.0, 12.0);
        checkSpan(spanAtBeat(rule, tempo, 14.5), tempo, 12.0, 15.0);
    }
    SECTION("7/8 at 140, the tempo counting the eighth") {
        TempoMap tempo = tempoOf(140.0, 7);
        tempo.beatUnit = 8;
        const RepeatRule rule = ruleOf(7.0, 30.0, 7.0);
        checkSpan(spanAtBeat(rule, tempo, 7.0), tempo, 7.0, 14.0);
        checkSpan(spanAtBeat(rule, tempo, 20.0), tempo, 14.0, 21.0);
        checkSpan(spanAtBeat(rule, tempo, 27.9), tempo, 21.0, 28.0);
        checkSpan(spanAtBeat(rule, tempo, 29.0), tempo, 28.0, 30.0);  // the cut last repetition
    }
    SECTION("4/4 with a pattern of four bars") {
        const TempoMap tempo = tempoOf(124.0);
        const RepeatRule rule = ruleOf(16.0, 48.0, 16.0);
        checkSpan(spanAtBeat(rule, tempo, 31.99), tempo, 16.0, 32.0);
        checkSpan(spanAtBeat(rule, tempo, 32.0), tempo, 32.0, 48.0);
    }
}

TEST_CASE("the spans tile the clip frame by frame at every tempo: a span's end is the next one's start", "[drums][repeat][span]") {
    // The callback finds its span from a frame, and the frame of a beat is rounded: a span must begin at the very frame
    // the one before it ends at, also where the beats' frames are not whole numbers.
    for (const double bpm : {40.0, 97.3, 120.0, 133.7, 240.0}) {
        for (const double period : {3.0, 4.0, 7.0}) {
            const TempoMap tempo = tempoOf(bpm);
            const double clipStart = 2.0 * period;
            const double clipEnd = clipStart + 8.0 * period + 1.5;  // eight repetitions and a cut ninth
            const RepeatRule rule = ruleOf(clipStart, clipEnd, period);
            int64_t frame = tempo.beatsToFrame(clipStart);
            int count = 0;
            CHECK_FALSE(tembra::repeatSpanAt(rule, tempo, frame - 1).exists());
            for (RepeatSpan span = tembra::repeatSpanAt(rule, tempo, frame); span.exists(); span = tembra::repeatSpanAt(rule, tempo, frame)) {
                INFO("bpm " << bpm << ", period " << period << ", repetition " << count);
                REQUIRE(span.start == frame);
                REQUIRE(span.startBeats == clipStart + count * period);
                REQUIRE(span.start == tempo.beatsToFrame(span.startBeats));
                REQUIRE(span.end == tempo.beatsToFrame(span.endBeats));
                // The span's last frame is still in it.
                const RepeatSpan last = tembra::repeatSpanAt(rule, tempo, span.end - 1);
                REQUIRE(last.start == span.start);
                REQUIRE(last.end == span.end);
                frame = span.end;
                ++count;
                REQUIRE(count <= 9);
            }
            CHECK(count == 9);
            CHECK(frame == tempo.beatsToFrame(clipEnd));
        }
    }
}

TEST_CASE("a span shorter than a head is a span; one shorter than 480 frames is none", "[drums][repeat][span]") {
    static_assert(tembra::kRepeatMinSpanFrames == 480, "the two fades of rule 14");
    static_assert(tembra::kRepeatFadeFrames == 240, "5 ms at 48 kHz");
    static_assert(tembra::kRepeatGraceFrames == 9600, "200 ms at 48 kHz");
    // One beat at 240 BPM: 12 000 frames, less than the 16 384 a head holds.
    const TempoMap fast = tempoOf(240.0);
    const RepeatSpan beat = spanAtBeat(ruleOf(4.0, 12.0, 1.0), fast, 6.5);
    checkSpan(beat, fast, 6.0, 7.0);
    CHECK(beat.end - beat.start == 12000);
    CHECK(static_cast<size_t>(beat.end - beat.start) < tembra::ClipSource::kFifoFrames);

    const TempoMap tempo = tempoOf(120.0);
    // The clip ends 240 frames into its second repetition: no span there, and the first is whole.
    const RepeatRule shortTail = ruleOf(0.0, 4.01, 4.0);
    checkSpan(spanAtBeat(shortTail, tempo, 3.99), tempo, 0.0, 4.0);
    CHECK_FALSE(tembra::repeatSpanAt(shortTail, tempo, 96000).exists());
    CHECK_FALSE(tembra::repeatSpanAt(shortTail, tempo, 96239).exists());
    // 480 frames are a span: not shorter than the two fades.
    const RepeatRule fades = ruleOf(0.0, 4.02, 4.0);
    const RepeatSpan tail = tembra::repeatSpanAt(fades, tempo, 96000);
    REQUIRE(tail.exists());
    CHECK(tail.end - tail.start == 480);
    // 479 are not.
    const RepeatRule under = ruleOf(0.0, 4.0 + 479.0 / 24000.0, 4.0);
    CHECK_FALSE(tembra::repeatSpanAt(under, tempo, 96000).exists());
    // A clip that is that short altogether has no span at all.
    const RepeatRule tiny = ruleOf(8.0, 8.015, 4.0);
    CHECK_FALSE(tembra::repeatSpanAt(tiny, tempo, 192000).exists());
    CHECK_FALSE(tembra::repeatSpanAt(tiny, tempo, 192300).exists());
}

TEST_CASE("the rule is 32 bytes of four doubles, and the callback's copy 40", "[drums][repeat][abi]") {
    static_assert(sizeof(tembra_repeat_rule) == 32, "four doubles");
    static_assert(offsetof(tembra_repeat_rule, clip_start_beats) == 0, "clip_start_beats");
    static_assert(offsetof(tembra_repeat_rule, clip_end_beats) == 8, "clip_end_beats");
    static_assert(offsetof(tembra_repeat_rule, period_beats) == 16, "period_beats");
    static_assert(offsetof(tembra_repeat_rule, offset_beats) == 24, "offset_beats");
    static_assert(sizeof(RepeatRule) == 40, "the rule, its sequence and its flags: what the triple buffer carries");
    const RepeatRule rule = RepeatRule::of(abiRule(8.0, 24.0, 4.0, 0.0), true, 7);
    CHECK(rule.present());
    CHECK(rule.atSpanEnd());
    CHECK(rule.sequence == 7);
    CHECK(rule.clipStartBeats == 8.0);
    CHECK(rule.clipEndBeats == 24.0);
    CHECK(rule.periodBeats == 4.0);
    CHECK(rule.offsetBeats == 0.0);
    const RepeatRule cleared = RepeatRule::none(8);
    CHECK_FALSE(cleared.present());
    CHECK_FALSE(cleared.atSpanEnd());
    CHECK(cleared.sequence == 8);
}

TEST_CASE("tembra_transport_set_repeat refuses a rule that names no span", "[drums][repeat][abi]") {
    const double nan = std::numeric_limits<double>::quiet_NaN();
    const double inf = std::numeric_limits<double>::infinity();
    const std::vector<tembra_repeat_rule> bad{
        abiRule(8.0, 8.0, 4.0),         // an empty clip
        abiRule(8.0, 7.0, 4.0),         // one that ends before it begins
        abiRule(8.0, 24.0, 0.99),       // a period under a beat
        abiRule(8.0, 24.0, 0.0),
        abiRule(8.0, 24.0, -4.0),
        abiRule(8.0, 24.0, 4.0, 4.0),   // an offset of a whole period
        abiRule(8.0, 24.0, 4.0, -1.0),
        abiRule(nan, 24.0, 4.0),
        abiRule(8.0, nan, 4.0),
        abiRule(8.0, 24.0, nan),
        abiRule(8.0, 24.0, 4.0, nan),
        abiRule(8.0, inf, 4.0),
        abiRule(-inf, 24.0, 4.0),
        abiRule(8.0, 24.0, inf),
    };
    for (size_t i = 0; i < bad.size(); ++i) {
        INFO("rule " << i);
        CHECK(tembra::validateRepeatRule(bad[i]) == TEMBRA_ERR_ARGUMENT);
    }
    CHECK(tembra::validateRepeatRule(abiRule(8.0, 24.0, 4.0)) == TEMBRA_OK);
    CHECK(tembra::validateRepeatRule(abiRule(0.0, 0.5, 1.0)) == TEMBRA_OK);      // a clip shorter than its pattern
    CHECK(tembra::validateRepeatRule(abiRule(8.0, 24.0, 8.0, 4.0)) == TEMBRA_OK);
    CHECK(tembra::validateRepeatRule(abiRule(8.0, 24.0, 80.0, 79.0)) == TEMBRA_OK);

    tembra::drumfx::DrumSession session(1);
    for (size_t i = 0; i < bad.size(); ++i) {
        INFO("rule " << i);
        CHECK(tembra_transport_set_repeat(&bad[i], 0) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_transport_set_repeat(&bad[i], 1) == TEMBRA_ERR_ARGUMENT);
    }
    // A refused rule set nothing: the playhead is in no span.
    REQUIRE(tembra_transport_play() == TEMBRA_OK);
    session.pull(512);
    CHECK(session.state().span_end_beats == 0.0);
    // A good one is the rule; NULL clears it.
    const tembra_repeat_rule good = abiRule(0.0, 16.0, 4.0);
    REQUIRE(tembra_transport_set_repeat(&good, 0) == TEMBRA_OK);
    session.pull(512);
    CHECK(session.state().span_start_beats == 0.0);
    CHECK(session.state().span_end_beats == 4.0);
    REQUIRE(tembra_transport_set_repeat(nullptr, 0) == TEMBRA_OK);
    session.pull(512);
    CHECK(session.state().span_start_beats == 0.0);
    CHECK(session.state().span_end_beats == 0.0);
    CHECK(session.state().repeat_armed == 0);
    REQUIRE(tembra_transport_set_repeat(nullptr, 1) == TEMBRA_OK);  // nothing to clear: still fine
}

TEST_CASE("tembra_transport_set_repeat needs the transport, and neither a take nor a count-in", "[drums][repeat][abi]") {
    const tembra_repeat_rule good = abiRule(0.0, 16.0, 4.0);
    {
        tembra::drumfx::DrumSession session(1);
        tembra_transport_close();
        REQUIRE(tembra_audio_state() == TEMBRA_AUDIO_IDLE);
        CHECK(tembra_transport_set_repeat(&good, 0) == TEMBRA_ERR_STATE);
        CHECK(tembra_transport_set_repeat(nullptr, 0) == TEMBRA_ERR_STATE);
        REQUIRE(tembra_tone_start(440.0, 0) == TEMBRA_OK);
        CHECK(tembra_transport_set_repeat(&good, 0) == TEMBRA_ERR_STATE);
        tembra_tone_stop();
    }
    tembra::drumfx::DrumSession session(1);
    REQUIRE(tembra_transport_set_repeat(&good, 0) == TEMBRA_OK);
    tembra_capture_config capture{};
    capture.max_channels = 1;
    REQUIRE(tembra_transport_arm(&capture) == TEMBRA_OK);
    CHECK(tembra_transport_set_repeat(&good, 0) == TEMBRA_OK);  // armed alone is no take
    const std::string path = tembra::fixtures::tempPath("tembra-repeat-take.wav");
    std::remove(path.c_str());
    tembra_record_config record{};
    record.wav_path = path.c_str();
    record.track_index = 0;
    record.count_in_beats = 4;
    record.max_frames = 30LL * 60 * 48000;
    record.min_free_bytes = 0;
    const std::vector<float> input(480, 0.25f);
    const auto pullDuplex = [&](uint32_t blocks) {
        for (uint32_t block = 0; block < blocks; ++block) {
            session.fake->feedInputWhileRendering(input.data(), 1, 480);
            session.pull(480, 480);
        }
    };
    pullDuplex(1);
    REQUIRE(tembra_transport_record_start(&record) == TEMBRA_OK);
    // The count-in: four beats of 24 000 frames.
    pullDuplex(10);
    tembra_capture_snapshot snapshot{};
    tembra_capture_read(&snapshot);
    REQUIRE(snapshot.pre_roll == 1);
    CHECK(tembra_transport_set_repeat(&good, 0) == TEMBRA_ERR_STATE);
    CHECK(tembra_transport_set_repeat(nullptr, 0) == TEMBRA_ERR_STATE);
    // The take.
    pullDuplex(200);
    tembra_capture_read(&snapshot);
    REQUIRE(snapshot.recording == 1);
    CHECK(tembra_transport_set_repeat(&good, 1) == TEMBRA_ERR_STATE);
    CHECK(tembra_transport_set_repeat(nullptr, 0) == TEMBRA_ERR_STATE);
    // The rule that was set before the take wraps nothing while it runs: the take is four beats in, the span ends there.
    CHECK(session.state().repeat_armed == 0);
    CHECK(session.state().span_end_beats == 0.0);
    CHECK(session.state().passes == 0);
    tembra_take_info info{};
    REQUIRE(tembra_transport_record_stop(&info) == TEMBRA_OK);
    pullDuplex(2);
    CHECK(tembra_transport_set_repeat(&good, 0) == TEMBRA_OK);
    tembra_transport_disarm();
    std::remove(path.c_str());
}

TEST_CASE("the playhead is in no span while a count-in or a take runs, and nothing wraps", "[drums][repeat][span][renderer]") {
    const TempoMap tempo = tempoOf(120.0);
    const tembra_repeat_rule rule = abiRule(0.0, 16.0, 4.0);
    SECTION("without a take the state names the span the playhead is in") {
        tembra::harness::Harness h;
        h.renderer().setTempo(tempo);
        tembra::ClipSource* source = h.addSource(kLongSource, constant(0.25f));
        h.arrange({{0, source, 0.0, 0, kLongSource}});
        h.renderer().setRepeat(&rule, false);
        h.seek(tempo.beatsToFrame(5.0));
        h.render(256, 256);
        h.play(tempo);
        h.render(512, 256);
        const tembra_drum_state state = h.renderer().drumState();
        CHECK(state.span_start_beats == 4.0);
        CHECK(state.span_end_beats == 8.0);
        // Cleared: none.
        h.renderer().setRepeat(nullptr, false);
        h.render(256, 256);
        CHECK(h.renderer().drumState().span_start_beats == 0.0);
        CHECK(h.renderer().drumState().span_end_beats == 0.0);
    }
    SECTION("a count-in over the span and the take after it") {
        tembra::harness::Harness h;
        h.renderer().setTempo(tempo);
        tembra::ClipSource* source = h.addSource(kLongSource, constant(0.25f));
        h.arrange({{0, source, 0.0, 0, kLongSource}});
        tembra::CaptureSource& capture = h.arm(1, 0);
        h.renderer().setArmedTrack(1);
        h.renderer().setRepeat(&rule, false);
        const int64_t start = tempo.beatsToFrame(6.0);
        h.seek(start);
        h.renderDuplex(256, 256);
        REQUIRE(h.renderer().record().frame == start);
        // The count-in runs over beats 4 to 6, inside the rule's second span.
        const int64_t preRoll = tempo.beatsToFrame(2.0);
        capture.beginTake();
        h.renderer().requestRecordStart(start, preRoll);
        h.renderDuplex(static_cast<uint32_t>(preRoll / 2), 256);
        REQUIRE(h.renderer().record().preRoll == 1);
        CHECK(h.renderer().drumState().span_end_beats == 0.0);
        CHECK(h.renderer().drumState().repeat_armed == 0);
        // The take, through the span's end at beat 8 and on.
        h.renderDuplex(static_cast<uint32_t>(preRoll / 2 + tempo.beatsToFrame(3.0)), 256);
        const tembra::TransportRecord record = h.renderer().record();
        REQUIRE(record.recording == 1);
        CHECK(record.frame > tempo.beatsToFrame(8.0));  // straight through the span's end
        const tembra_drum_state state = h.renderer().drumState();
        CHECK(state.span_start_beats == 0.0);
        CHECK(state.span_end_beats == 0.0);
        CHECK(state.repeat_armed == 0);
        CHECK(state.passes == 0);
    }
}
