// The repeat's heads and its rules (feature 014; contracts/engine-c-abi-v12.md "Renderer rules" 15 and 16; spec
// FR-055 to FR-057): a rule is armed once the audio every source needs after the wrap has been decoded and handed
// over, and a rule that replaces an armed one waits beside it until its own heads are there. Held here: what an
// entry holds and when it is taken; arming by tembra_transport_play and while playing; a span that ends before its
// rule is armed; a replacing rule in place and by the jump; pause; a seek, a new tempo and a moved clip close to a
// span's end; the count of inexact passages; Loop off close to the end; and that every head is given back.
#include <catch2/catch_approx.hpp>
#include <catch2/catch_test_macros.hpp>

#include <chrono>
#include <cmath>
#include <cstdint>
#include <memory>
#include <thread>
#include <vector>

#include "core/engine_core.h"
#include "drum_fixtures.h"
#include "drum_harness.h"
#include "fake_decoder.h"
#include "renderer_harness.h"
#include "tembra_engine.h"
#include "timeline/clip_source.h"
#include "transport/repeat_heads.h"
#include "transport/repeat_span.h"

using namespace tembra::drumfx;
using Catch::Approx;
using tembra::harness::constant;
using tembra::harness::frameOf;
using tembra::harness::kLongSource;
using tembra::harness::kRate;
using tembra::harness::offsetRamp;
using tembra::harness::tempoOf;

namespace {

constexpr int64_t kBeat = 24000;  // 120 BPM at 48 kHz
constexpr int64_t kFade = tembra::kRepeatFadeFrames;
constexpr float kBase = 0.1f;     // the ramp under the span: left = kBase + frame / 1e6

tembra_repeat_rule ruleOf(double start, double end, double period, double offset = 0.0) {
    tembra_repeat_rule rule{};
    rule.clip_start_beats = start;
    rule.clip_end_beats = end;
    rule.period_beats = period;
    rule.offset_beats = offset;
    return rule;
}

/** The frames at which the left channel steps up by more than [rise]: where a test sound begins. The first sample is no step. */
std::vector<size_t> onsets(const std::vector<float>& left, float rise) {
    std::vector<size_t> found;
    float before = left.empty() ? 0.0f : left[0];
    for (size_t i = 1; i < left.size(); ++i) {
        if (left[i] - before > rise) found.push_back(i);
        before = left[i];
    }
    return found;
}

/**
 * 120 BPM in 4/4: a drum track with a Kick on every bar's first step (it rings 2 400 frames) and, on track 1, a plain
 * clip from beat 0 whose samples name their frame. Without [drums] the ramp is all there is, so every sample outside
 * a fade names the frame it was read from.
 */
struct Stage {
    DrumHarness d{2, 120.0};
    tembra::TempoMap tempo = tempoOf(120.0);
    std::unique_ptr<tembra_drum_table> table;
    tembra::ClipSource* under = nullptr;

    explicit Stage(bool drums = true) {
        under = d.h.addSource(kLongSource, offsetRamp(kBase));
        d.h.arrange({{1, under, 0.0, 0, kLongSource}}, 2);
        if (drums) {
            table = makeTable(kFourFour);
            drumTrack(*table, 0);
            setStep(addClip(*table, 0, 0.0, 64.0), 0, 0, kKick);
            d.publish(*table);
        }
    }

    void set(const tembra_repeat_rule& rule, bool atSpanEnd = false) { d.h.setRepeat(&rule, atSpanEnd); }

    /** Moves the stopped playhead to [frame] and plays from there. */
    void playFrom(int64_t frame) {
        d.h.seek(frame);
        d.render(256);
        REQUIRE(d.renderer().record().frame == frame);
        d.h.play(tempo);
    }

    std::vector<float> render(int64_t frames, uint32_t block = 96) { return d.render(static_cast<uint32_t>(frames), block); }
    tembra_drum_state state() { return d.renderer().drumState(); }
    size_t alive() { return d.h.streamer().repeatHeadsAlive(); }
    void hold(bool on) { d.h.streamer().setRepeatHold(on); }
};

/** The frame of the ramp that sample [index] of [out] was read from, or -1. */
int64_t frameAt(const std::vector<float>& out, size_t index) { return frameOf(out[index], kBase); }

tembra::RepeatOrder orderOf(double startBeats, int64_t start, uint32_t length, std::vector<tembra::RepeatNeed> needs, uint32_t id = 1) {
    tembra::RepeatOrder order;
    order.id = id;
    order.startBeats = startBeats;
    order.start = start;
    order.length = length;
    order.count = static_cast<uint32_t>(needs.size());
    for (size_t i = 0; i < needs.size(); ++i) order.needs[i] = needs[i];
    return order;
}

tembra::RepeatNeed needOf(tembra::ClipSource* source, int64_t frame, double speed = 1.0) {
    tembra::RepeatNeed need;
    need.source = source;
    need.serial = source->serial();
    need.frame = frame;
    need.speed = speed;
    return need;
}

/** A mono triangle within +-[peak]: what a stretched clip plays. */
tembra::FakeDecoder::Sample triangle(int64_t period, float peak) {
    return [period, peak](int64_t frame, uint32_t) {
        const int64_t phase = frame % period;
        const int64_t half = period / 2;
        const int64_t rise = phase < half ? phase : period - phase;
        return peak * (static_cast<float>(rise * 2 - half) / static_cast<float>(half));
    };
}

}  // namespace

// --- The heads themselves ----------------------------------------------------------------------------------------------

TEST_CASE("heads hold an entry per source: its serial, its first frame, its speed and a fifo's length of its audio", "[drums][repeat][heads]") {
    tembra::harness::Harness h;
    tembra::ClipSource* a = h.addSource(kLongSource, offsetRamp(0.1f));
    tembra::ClipSource* b = h.addSource(kLongSource, offsetRamp(0.3f), 2);
    tembra::ClipSource* shortOne = h.addSource(5000, offsetRamp(0.2f));
    const std::vector<tembra::ClipSource*> served{a, b, shortOne};
    tembra::RepeatExchange exchange;
    tembra::RepeatHeadBuilder builder;
    const uint32_t length = static_cast<uint32_t>(tembra::ClipSource::kFifoFrames);

    REQUIRE(builder.build(exchange, orderOf(4.0, 96000, length, {needOf(a, 96000), needOf(b, 1234), needOf(shortOne, 4000)}), served));
    CHECK(builder.alive() == 1);
    const tembra::RepeatHeads* heads = exchange.take();
    REQUIRE(heads != nullptr);
    CHECK(exchange.take() == nullptr);
    CHECK(heads->startBeats == 4.0);
    CHECK(heads->start == 96000);
    CHECK(heads->length == length);
    REQUIRE(heads->entryCount() == 3);

    const tembra::RepeatHeads::Entry* mono = heads->find(a->serial(), 96000, 1.0);
    REQUIRE(mono != nullptr);
    CHECK(mono->channels == 1);
    CHECK(mono->frames == length);
    CHECK(frameOf(heads->data(*mono)[0], 0.1f) == 96000);
    CHECK(frameOf(heads->data(*mono)[length - 1], 0.1f) == 96000 + length - 1);

    const tembra::RepeatHeads::Entry* stereo = heads->find(b->serial(), 1234, 1.0);
    REQUIRE(stereo != nullptr);
    CHECK(stereo->channels == 2);
    CHECK(stereo->frames == length);
    CHECK(frameOf(heads->data(*stereo)[2 * 100], 0.3f) == 1334);
    CHECK(frameOf(heads->data(*stereo)[2 * 100 + 1], 0.3f) == 1334);

    // A source that ends inside the head: the entry holds what there is.
    const tembra::RepeatHeads::Entry* cut = heads->find(shortOne->serial(), 4000, 1.0);
    REQUIRE(cut != nullptr);
    CHECK(cut->frames == 1000);

    SECTION("an entry is found only by the same serial, frame and speed") {
        CHECK(heads->find(a->serial(), 96001, 1.0) == nullptr);
        CHECK(heads->find(a->serial(), 95999, 1.0) == nullptr);
        CHECK(heads->find(a->serial(), 96000, 1.25) == nullptr);
        CHECK(heads->find(b->serial(), 96000, 1.0) == nullptr);
        // A handle that was closed and opened again is another source: it never takes the old one's entry.
        tembra::ClipSource reopened(std::make_unique<tembra::FakeDecoder>(kLongSource, 1, kRate, offsetRamp(0.1f)), tembra::fakeInfo(kLongSource, 1, kRate), "fake");
        CHECK(reopened.serial() != a->serial());
        CHECK(reopened.serial() != b->serial());
        CHECK(heads->find(reopened.serial(), 96000, 1.0) == nullptr);
    }
    SECTION("a need for a source that is no longer served gets no entry") {
        REQUIRE(builder.build(exchange, orderOf(4.0, 96000, length, {needOf(a, 96000), needOf(b, 1234)}, 2), {b}));
        const tembra::RepeatHeads* second = exchange.take();
        REQUIRE(second != nullptr);
        CHECK(second->entryCount() == 1);
        CHECK(second->find(a->serial(), 96000, 1.0) == nullptr);
        CHECK(second->find(b->serial(), 1234, 1.0) != nullptr);
        exchange.retire(second);
    }
    SECTION("a span shorter than a head asks for its own length") {
        REQUIRE(builder.build(exchange, orderOf(8.0, 192000, 1200, {needOf(a, 192000)}, 3), served));
        const tembra::RepeatHeads* brief = exchange.take();
        REQUIRE(brief != nullptr);
        CHECK(brief->length == 1200);
        const tembra::RepeatHeads::Entry* entry = brief->find(a->serial(), 192000, 1.0);
        REQUIRE(entry != nullptr);
        CHECK(entry->frames == 1200);
        CHECK(frameOf(brief->data(*entry)[1199], 0.1f) == 193199);
        exchange.retire(brief);
    }
    // What the callback gives back is freed by the builder's next pass, held back or not.
    exchange.retire(heads);
    builder.setHold(true);
    builder.service(exchange, served);
    CHECK(builder.alive() == 0);
}

TEST_CASE("the builder builds what the callback orders, once, and nothing while it is held back", "[drums][repeat][heads]") {
    tembra::harness::Harness h;
    tembra::ClipSource* a = h.addSource(kLongSource, offsetRamp(0.1f));
    const std::vector<tembra::ClipSource*> served{a};
    tembra::RepeatExchange exchange;
    tembra::RepeatHeadBuilder builder;
    const uint32_t length = static_cast<uint32_t>(tembra::ClipSource::kFifoFrames);

    CHECK_FALSE(builder.service(exchange, served));  // no order: nothing to do
    tembra::RepeatOrders orders;
    orders.rule = orderOf(4.0, 96000, length, {needOf(a, 96000)}, 7);
    exchange.order(orders);
    builder.setHold(true);
    builder.service(exchange, served);
    CHECK(exchange.take() == nullptr);
    builder.setHold(false);
    while (builder.service(exchange, served)) {}
    const tembra::RepeatHeads* first = exchange.take();
    REQUIRE(first != nullptr);
    CHECK(first->orderId == 7);
    CHECK(first->serves(orders.rule));
    CHECK(exchange.take() == nullptr);
    // The same order is not built twice.
    CHECK_FALSE(builder.service(exchange, served));
    CHECK(exchange.take() == nullptr);
    // A pending order beside it is: its own object.
    orders.pending = orderOf(0.0, 0, length, {needOf(a, 0)}, 8);
    exchange.order(orders);
    while (builder.service(exchange, served)) {}
    const tembra::RepeatHeads* second = exchange.take();
    REQUIRE(second != nullptr);
    CHECK(second->orderId == 8);
    CHECK(second->startBeats == 0.0);
    CHECK(frameOf(second->data(*second->find(a->serial(), 0, 1.0))[10], 0.1f) == 10);
    CHECK(builder.alive() == 2);
    exchange.retire(first);
    exchange.retire(second);
    builder.service(exchange, served);
    CHECK(builder.alive() == 0);
}

TEST_CASE("a stretched entry is the stretcher's run from a prime at its frame, and what follows continues that run", "[drums][repeat][heads][stretch]") {
    const int64_t frames = 48000 * 30;
    const double speed = 1.2;
    const int64_t at = 57600;
    const auto make = [&] {
        return std::make_unique<tembra::ClipSource>(std::make_unique<tembra::FakeDecoder>(frames, 1, kRate, triangle(4000, 0.2f)), tembra::fakeInfo(frames, 1, kRate), "fake");
    };
    const auto factoryFor = [&](tembra::ClipSource& source) {
        source.setHeadDecoderFactory([&] { return std::make_unique<tembra::FakeDecoder>(frames, 1, kRate, triangle(4000, 0.2f)); });
    };
    const size_t head = tembra::ClipSource::kFifoFrames;

    // The reference: one source primed at the frame and read on for a head and 8 000 frames more.
    auto linear = make();
    REQUIRE(linear->prime(at, speed));
    std::vector<float> reference(head + 8000);
    for (size_t done = 0; done < reference.size();) {
        const uint32_t n = static_cast<uint32_t>(std::min<size_t>(256, reference.size() - done));
        REQUIRE(linear->pop(at + static_cast<int64_t>(done), n, reference.data() + done, speed));
        while (linear->refill() > 0) {}
        done += n;
    }

    // The head: built by the builder's own decoder and stretcher.
    auto source = make();
    factoryFor(*source);
    tembra::RepeatExchange exchange;
    tembra::RepeatHeadBuilder builder;
    REQUIRE(builder.build(exchange, orderOf(4.0, 96000, static_cast<uint32_t>(head), {needOf(source.get(), at, speed)}), {source.get()}));
    const tembra::RepeatHeads* heads = exchange.take();
    REQUIRE(heads != nullptr);
    const tembra::RepeatHeads::Entry* entry = heads->find(source->serial(), at, speed);
    REQUIRE(entry != nullptr);
    REQUIRE(entry->frames == head);
    for (size_t i = 0; i < head; ++i) {
        if (heads->data(*entry)[i] != reference[i]) FAIL("the entry differs from the prime's run at " << i);
    }

    // What follows: primed at the entry's first frame with the entry's length dropped.
    REQUIRE(source->prime(at, speed, static_cast<int64_t>(head)));
    CHECK(source->primedFrom() == at + static_cast<int64_t>(head));
    std::vector<float> after(8000);
    for (size_t done = 0; done < after.size();) {
        const uint32_t n = static_cast<uint32_t>(std::min<size_t>(256, after.size() - done));
        REQUIRE(source->pop(at + static_cast<int64_t>(head + done), n, after.data() + done, speed));
        while (source->refill() > 0) {}
        done += n;
    }
    for (size_t i = 0; i < after.size(); ++i) {
        if (after[i] != reference[head + i]) FAIL("what follows the head differs from the run at " << i);
    }
    // A prime at the frame after the entry would be another run of the stretcher: this is what the request avoids.
    auto restarted = make();
    REQUIRE(restarted->prime(at + static_cast<int64_t>(head), speed));
    std::vector<float> other(256);
    REQUIRE(restarted->pop(at + static_cast<int64_t>(head), 256, other.data(), speed));
    bool same = true;
    for (size_t i = 0; i < other.size(); ++i) same = same && other[i] == reference[head + i];
    CHECK_FALSE(same);
    exchange.retire(heads);
    builder.service(exchange, {source.get()});
    CHECK(builder.alive() == 0);
}

TEST_CASE("a source reads its head and then its stream, and a head taken under another epoch is not read", "[drums][repeat][heads]") {
    const int64_t frames = 200000;
    tembra::ClipSource source(std::make_unique<tembra::FakeDecoder>(frames, 1, kRate, offsetRamp(0.1f)), tembra::fakeInfo(frames, 1, kRate), "fake");
    std::vector<float> head(1000);
    for (size_t i = 0; i < head.size(); ++i) head[i] = 0.9f;  // not the source's own samples: the test sees where a frame came from
    REQUIRE(source.prime(51000));
    source.takeHead(head.data(), 50000, 1000, 1.0, 3);
    std::vector<float> out(512);
    // Inside the head.
    REQUIRE(source.pop(50000, 512, out.data(), 1.0, 3));
    CHECK(out[0] == 0.9f);
    CHECK(out[511] == 0.9f);
    // Across its end: the stream goes on at the frame after it.
    REQUIRE(source.pop(50512, 512, out.data(), 1.0, 3));
    CHECK(out[487] == 0.9f);
    CHECK(frameOf(out[488], 0.1f) == 51000);
    CHECK(frameOf(out[511], 0.1f) == 51023);
    // holds() knows the head too.
    CHECK(source.holds(50010, 1.0, 3));
    CHECK_FALSE(source.holds(50010, 1.0, 4));
    CHECK_FALSE(source.holds(50010, 1.25, 3));
    // Another epoch: the head is gone, the stream alone answers (and does not hold that frame any more).
    CHECK_FALSE(source.pop(50000, 512, out.data(), 1.0, 4));
}

// --- Arming -------------------------------------------------------------------------------------------------------------

TEST_CASE("tembra_transport_play arms the rule before the clock starts", "[drums][repeat][heads][arming]") {
    Stage s;
    const tembra_repeat_rule rule = ruleOf(0.0, 64.0, 4.0);
    s.set(rule);
    s.d.render(512);
    CHECK(s.alive() == 0);  // stopped: nothing is built
    CHECK(s.state().repeat_armed == 0);
    s.playFrom(4 * kBeat);
    CHECK(s.alive() == 1);  // built by play, before any block
    s.render(96);
    CHECK(s.state().repeat_armed == 1);
    CHECK(s.state().passes == 0);
    CHECK(s.state().span_start_beats == 4.0);
    CHECK(s.state().span_end_beats == 8.0);
    // The first passage is exact: the ramp is read from the head, the Kick begins at the wrap.
    const std::vector<float> out = s.render(2 * 4 * kBeat - 4800 - 96);
    const size_t wrap = static_cast<size_t>(4 * kBeat - 96);
    CHECK(s.state().passes == 1);
    CHECK(frameAt(out, wrap - kFade - 1) == 8 * kBeat - kFade - 1);
    CHECK(frameAt(out, wrap + 3000) == 4 * kBeat + 3000);
    CHECK(frameAt(out, wrap + 20000) == 4 * kBeat + 20000);  // past the head: the stream that follows it
    const std::vector<size_t> hits = onsets(out, 0.01f);
    CAPTURE(hits);
    REQUIRE(hits.size() == 1);
    CHECK(hits[0] == wrap);
    CHECK(s.d.renderer().inexactPassages() == 0);
    CHECK(s.d.renderer().starvation() == 0);
}

TEST_CASE("behind the ABI play arms the rule in its first block, also when the position is already primed", "[drums][repeat][heads][arming][abi]") {
    DrumSession session(1);
    const tembra_repeat_rule rule = ruleOf(0.0, 16.0, 4.0);
    REQUIRE(tembra_transport_set_repeat(&rule, 0) == TEMBRA_OK);
    session.pull(512);
    CHECK(session.state().repeat_armed == 0);
    REQUIRE(tembra_transport_play() == TEMBRA_OK);
    session.pull(96, 96);
    CHECK(session.state().repeat_armed == 1);
    CHECK(session.state().span_start_beats == 0.0);
    CHECK(session.state().span_end_beats == 4.0);
    // Pause disarms.
    REQUIRE(tembra_transport_pause() == TEMBRA_OK);
    session.pull(1024);
    CHECK(session.state().repeat_armed == 0);
    // A seek while stopped primes the new position on the streamer's thread; play then skips its own prime.
    REQUIRE(tembra_transport_seek_beats(4.0) == TEMBRA_OK);
    session.pull(256);
    std::this_thread::sleep_for(std::chrono::milliseconds(60));
    REQUIRE(tembra_transport_play() == TEMBRA_OK);
    session.pull(96, 96);
    CHECK(session.state().repeat_armed == 1);
    CHECK(session.state().span_start_beats == 4.0);
    CHECK(session.state().span_end_beats == 8.0);
    // And the span repeats.
    session.pull(static_cast<uint32_t>(4 * kBeat), 256);
    CHECK(session.state().passes == 1);
    CHECK(session.health().inexact_passages == 0);
}

TEST_CASE("a rule set while the transport plays is armed once its heads are built; a span that ends before that does not wrap", "[drums][repeat][heads][arming]") {
    Stage s;
    s.playFrom(4 * kBeat);
    s.render(4 * kBeat - 4800);  // 100 ms before the bar's end
    s.hold(true);
    s.set(ruleOf(0.0, 64.0, 4.0));
    const std::vector<float> through = s.render(9600);
    CHECK(s.state().passes == 0);
    CHECK(s.state().repeat_armed == 0);
    CHECK(s.state().span_start_beats == 8.0);  // the playhead ran straight on into the next repetition
    CHECK(s.state().span_end_beats == 12.0);
    CHECK(frameAt(through, 4799) == 8 * kBeat - 1);  // no fade before the end that did not wrap
    CHECK(frameAt(through, 4800 + 3000) == 8 * kBeat + 3000);
    s.hold(false);
    s.render(96);  // the streamer builds after this block
    s.render(96);  // and this one takes the heads
    CHECK(s.state().repeat_armed == 1);
    CHECK(s.alive() == 1);
    const std::vector<float> out = s.render(4 * kBeat);
    const size_t wrap = static_cast<size_t>(4 * kBeat - 4800 - 192);
    CHECK(s.state().passes == 1);
    CHECK(frameAt(out, wrap + 3000) == 8 * kBeat + 3000);
    CHECK(s.d.renderer().inexactPassages() == 0);
    CHECK(s.d.renderer().starvation() == 0);
}

// --- A replacing rule ---------------------------------------------------------------------------------------------------

TEST_CASE("a replacing rule whose span starts where the armed one's does is the rule in the next block", "[drums][repeat][heads][replace]") {
    Stage s;
    s.set(ruleOf(0.0, 64.0, 4.0));
    s.playFrom(8 * kBeat);
    s.render(kBeat);
    REQUIRE(s.state().repeat_armed == 1);
    REQUIRE(s.state().span_end_beats == 12.0);
    s.hold(true);  // nothing new can be built: the armed heads serve the longer pattern from the same bar
    s.set(ruleOf(0.0, 64.0, 8.0));
    s.render(96);
    CHECK(s.state().span_start_beats == 8.0);
    CHECK(s.state().span_end_beats == 16.0);
    CHECK(s.state().repeat_armed == 1);
    CHECK(s.state().passes == 0);
    const std::vector<float> out = s.render(7 * kBeat + 4800 - 96);
    const size_t wrap = static_cast<size_t>(7 * kBeat - 96);
    CHECK(frameAt(out, static_cast<size_t>(3 * kBeat - 96 + 3000)) == 12 * kBeat + 3000);  // straight through the old end
    CHECK(frameAt(out, wrap + 3000) == 8 * kBeat + 3000);
    CHECK(s.state().passes == 1);
    CHECK(s.d.renderer().inexactPassages() == 0);
    CHECK(s.d.renderer().starvation() == 0);
}

TEST_CASE("one with another span start takes over in place when its heads are there, and the armed rule wraps meanwhile", "[drums][repeat][heads][replace]") {
    Stage s;
    s.set(ruleOf(0.0, 64.0, 4.0));
    s.playFrom(4 * kBeat);
    s.render(kBeat);
    REQUIRE(s.state().repeat_armed == 1);
    s.hold(true);
    s.set(ruleOf(0.0, 64.0, 4.0, 2.0));  // the same pattern two beats in: the playhead is in its span from beat 2 to 6
    const std::vector<float> meanwhile = s.render(4 * kBeat);
    CHECK(s.state().span_start_beats == 4.0);
    CHECK(s.state().span_end_beats == 8.0);
    CHECK(s.state().repeat_armed == 1);
    CHECK(s.state().passes == 1);
    CHECK(frameAt(meanwhile, static_cast<size_t>(3 * kBeat + 3000)) == 4 * kBeat + 3000);
    s.hold(false);
    s.render(96);
    s.render(96);
    CHECK(s.state().span_start_beats == 2.0);
    CHECK(s.state().span_end_beats == 6.0);
    CHECK(s.state().repeat_armed == 1);
    CHECK(s.state().passes == 1);  // nothing jumped, and the count goes on
    const std::vector<float> out = s.render(kBeat + 960);
    const size_t wrap = static_cast<size_t>(kBeat - 192);
    REQUIRE(out.size() > wrap + kFade);
    CHECK(frameAt(out, wrap - kFade - 1) == 6 * kBeat - kFade - 1);
    CHECK(frameAt(out, wrap + kFade) == 2 * kBeat + kFade);
    CHECK(s.state().passes == 2);
    CHECK(s.d.renderer().inexactPassages() == 0);
    CHECK(s.d.renderer().starvation() == 0);
}

TEST_CASE("a rule set for a span end takes over by the jump at the first span end at which its heads are there", "[drums][repeat][heads][replace]") {
    Stage s;
    s.set(ruleOf(8.0, 16.0, 4.0));
    s.playFrom(8 * kBeat);
    s.render(kBeat);
    REQUIRE(s.state().repeat_armed == 1);
    s.hold(true);
    s.set(ruleOf(0.0, 8.0, 4.0), true);  // another pattern on show
    const std::vector<float> meanwhile = s.render(4 * kBeat);
    CHECK(s.state().passes == 1);  // its heads were not there at the span's end: the armed rule wrapped, exactly
    CHECK(s.state().span_start_beats == 8.0);
    CHECK(frameAt(meanwhile, static_cast<size_t>(3 * kBeat + 3000)) == 8 * kBeat + 3000);
    s.hold(false);
    s.render(96);
    s.render(96);
    CHECK(s.state().span_start_beats == 8.0);  // it waits for the span's end
    CHECK(s.state().span_end_beats == 12.0);
    CHECK(s.state().passes == 1);
    const std::vector<float> out = s.render(3 * kBeat - 192 + 4800);
    const size_t jump = static_cast<size_t>(3 * kBeat - 192);
    CHECK(frameAt(out, jump - kFade - 1) == 12 * kBeat - kFade - 1);
    CHECK(frameAt(out, jump + 3000) == 3000);  // the clip's start, read from its own heads
    CHECK(s.state().span_start_beats == 0.0);
    CHECK(s.state().span_end_beats == 4.0);
    CHECK(s.state().repeat_armed == 1);
    CHECK(s.state().passes == 0);
    const std::vector<size_t> hits = onsets(out, 0.01f);
    CAPTURE(hits);
    REQUIRE(hits.size() == 1);
    CHECK(hits[0] == jump);  // the Kick on the first step of the bar it jumped to
    // And it repeats there.
    const std::vector<float> next = s.render(4 * kBeat);
    CHECK(s.state().passes == 1);
    CHECK(frameAt(next, static_cast<size_t>(4 * kBeat - 4800 + 3000)) == 3000);
    CHECK(s.d.renderer().inexactPassages() == 0);
    CHECK(s.d.renderer().starvation() == 0);
}

TEST_CASE("a pending rule with no span at the playhead takes the jump too", "[drums][repeat][heads][replace]") {
    Stage s;
    s.set(ruleOf(0.0, 16.0, 4.0));
    s.playFrom(8 * kBeat);
    s.render(kBeat);
    REQUIRE(s.state().repeat_armed == 1);
    s.set(ruleOf(0.0, 8.0, 4.0));  // the clip was shortened from under the playhead; no span end was asked for
    s.render(96);
    s.render(96);
    CHECK(s.state().span_start_beats == 8.0);  // the span that sounds repeats until the jump
    CHECK(s.state().span_end_beats == 12.0);
    const std::vector<float> out = s.render(3 * kBeat - 192 + 4800);
    const size_t jump = static_cast<size_t>(3 * kBeat - 192);
    CHECK(frameAt(out, jump + 3000) == 3000);
    CHECK(s.state().span_start_beats == 0.0);
    CHECK(s.state().span_end_beats == 4.0);
    CHECK(s.state().passes == 0);
    CHECK(s.d.renderer().inexactPassages() == 0);
}

TEST_CASE("a rule that replaces one waiting for a span end waits for it too", "[drums][repeat][heads][replace]") {
    Stage s;
    s.set(ruleOf(0.0, 16.0, 4.0));
    s.playFrom(4 * kBeat);
    s.render(kBeat);
    REQUIRE(s.state().repeat_armed == 1);
    s.hold(true);
    s.set(ruleOf(0.0, 16.0, 8.0), true);
    SECTION("the callback took the first before the second came") { s.render(96); }
    SECTION("both came between two blocks") {}
    s.set(ruleOf(0.0, 16.0, 4.0, 2.0));  // it has a span at the playhead and asked for none: alone it would take over in place
    s.render(96);
    s.hold(false);
    s.render(96);
    s.render(96);
    CHECK(s.state().span_start_beats == 4.0);
    CHECK(s.state().span_end_beats == 8.0);
    const int64_t rendered = s.d.renderer().record().frame + 96 - 5 * kBeat;
    const std::vector<float> out = s.render(3 * kBeat - rendered + 4800);
    const size_t jump = static_cast<size_t>(3 * kBeat - rendered);
    CHECK(frameAt(out, jump + 3000) == 3000);  // its clip's start, not the start of its span at the playhead
    CHECK(s.state().span_start_beats == 0.0);
    CHECK(s.state().span_end_beats == 2.0);
    CHECK(s.state().passes == 0);
    CHECK(s.d.renderer().inexactPassages() == 0);
}

TEST_CASE("pause disarms, gives the heads back, and a pending rule becomes the rule", "[drums][repeat][heads][replace]") {
    Stage s;
    s.set(ruleOf(0.0, 16.0, 4.0));
    s.playFrom(4 * kBeat);
    s.render(kBeat);
    REQUIRE(s.state().repeat_armed == 1);
    REQUIRE(s.alive() == 1);
    s.hold(true);
    s.set(ruleOf(0.0, 16.0, 8.0), true);
    s.render(96);
    s.d.renderer().pause();
    s.d.render(1024);
    CHECK(s.state().repeat_armed == 0);
    CHECK(s.state().span_end_beats == 0.0);
    CHECK(s.alive() == 0);
    s.hold(false);
    s.d.h.play(s.tempo);
    CHECK(s.alive() == 1);
    s.render(96);
    CHECK(s.state().span_start_beats == 0.0);  // the rule that was pending: its span at the playhead
    CHECK(s.state().span_end_beats == 8.0);
    CHECK(s.state().repeat_armed == 1);
    CHECK(s.state().passes == 0);
}

TEST_CASE("a rule set while stopped, beside an unarmed rule or outside the rule's spans is the rule at once", "[drums][repeat][heads][replace]") {
    SECTION("stopped") {
        Stage s;
        s.set(ruleOf(0.0, 16.0, 4.0));
        s.set(ruleOf(0.0, 16.0, 8.0), true);
        s.playFrom(5 * kBeat);
        s.render(96);
        CHECK(s.state().span_start_beats == 0.0);
        CHECK(s.state().span_end_beats == 8.0);
        CHECK(s.state().repeat_armed == 1);
    }
    SECTION("beside a rule that is not armed yet") {
        Stage s;
        s.playFrom(4 * kBeat);
        s.render(kBeat);
        s.hold(true);
        s.set(ruleOf(0.0, 16.0, 4.0));
        s.render(96);
        CHECK(s.state().span_start_beats == 4.0);
        CHECK(s.state().repeat_armed == 0);
        s.set(ruleOf(0.0, 16.0, 8.0), true);
        s.render(96);
        CHECK(s.state().span_start_beats == 0.0);  // at once, though it asked for a span end: there is none to wait for
        CHECK(s.state().span_end_beats == 8.0);
        CHECK(s.state().repeat_armed == 0);
        s.hold(false);
        s.render(96);
        s.render(96);
        CHECK(s.state().repeat_armed == 1);
    }
    SECTION("with the playhead outside the rule's spans") {
        Stage s;
        s.set(ruleOf(0.0, 4.0, 4.0));
        s.playFrom(4 * kBeat);
        s.render(kBeat);
        CHECK(s.state().span_end_beats == 0.0);
        CHECK(s.state().repeat_armed == 0);
        s.set(ruleOf(0.0, 16.0, 8.0), true);
        s.render(96);
        s.render(96);
        s.render(96);
        CHECK(s.state().span_start_beats == 0.0);
        CHECK(s.state().span_end_beats == 8.0);
        CHECK(s.state().repeat_armed == 1);
        CHECK(s.state().passes == 0);
    }
}

TEST_CASE("a hundred replacements at random distances from a span's end cost no passage", "[drums][repeat][heads][replace]") {
    // The ramp alone: every sample outside a fade names its frame, so every break in the frames is a passage to check.
    Stage s(false);
    const std::vector<tembra_repeat_rule> rules{
        ruleOf(0.0, 16.0, 4.0), ruleOf(0.0, 16.0, 4.0, 2.0), ruleOf(0.0, 16.0, 8.0), ruleOf(0.0, 12.0, 4.0), ruleOf(4.0, 16.0, 4.0), ruleOf(0.0, 16.0, 2.0),
    };
    uint32_t seed = 20261214u;
    const auto random = [&seed](uint32_t below) {
        seed = seed * 1664525u + 1013904223u;
        return (seed >> 8) % below;
    };
    s.set(rules[0]);
    s.playFrom(0);
    std::vector<float> all;
    const auto render = [&](int64_t frames) {
        if (frames <= 0) return;
        const std::vector<float> out = s.render(frames, 96);
        all.insert(all.end(), out.begin(), out.end());
    };
    render(4800);
    uint32_t heldFor = 0;
    for (uint32_t change = 0; change < 100; ++change) {
        // Where the playhead is: the frame after the last one rendered, read from the ramp (outside a fade).
        if (frameAt(all, all.size() - 1) < 0) render(2 * kFade);
        const int64_t position = frameAt(all, all.size() - 1) + 1;
        REQUIRE(position > 0);
        REQUIRE(position < 16 * kBeat);
        const int64_t end = static_cast<int64_t>(std::llround(s.state().span_end_beats * static_cast<double>(kBeat)));
        if (end > position && random(3) != 0) {
            render(end - position - 1 - static_cast<int64_t>(random(2 * 480)));  // within 20 ms before the end, the fade included
        } else {
            render(1 + static_cast<int64_t>(random(96000)));
        }
        if (heldFor == 0 && random(4) == 0) {
            s.hold(true);
            heldFor = 1 + random(3);
        } else if (heldFor > 0 && --heldFor == 0) {
            s.hold(false);
        }
        s.set(rules[random(static_cast<uint32_t>(rules.size()))], random(5) == 0);
    }
    s.hold(false);
    render(8 * kBeat);
    CHECK(s.d.renderer().inexactPassages() == 0);
    CHECK(s.d.renderer().starvation() == 0);

    // Every stretch of the output either names consecutive frames, or is a passage: 480 frames of fade from a span's
    // end to a span's start (whole beats, here), or a fade that was taken back (the frames go straight on).
    uint32_t passages = 0;
    uint32_t takenBack = 0;
    size_t i = 1;
    while (i < all.size()) {
        const int64_t before = frameAt(all, i - 1);
        if (before >= 0 && frameAt(all, i) == before + 1) {
            ++i;
            continue;
        }
        REQUIRE(before >= 0);
        const size_t from = i;
        while (i < all.size() && !(frameAt(all, i) >= 0 && i + 1 < all.size() && frameAt(all, i + 1) == frameAt(all, i) + 1)) ++i;
        REQUIRE(i < all.size());
        const int64_t after = frameAt(all, i);
        const int64_t length = static_cast<int64_t>(i - from) + 1;  // samples from the last one in line to the first one in line again
        if (after == before + length) {
            ++takenBack;
            if (length > 2 * kFade) FAIL("a dip of " << length << " frames at sample " << from);
        } else {
            ++passages;
            const int64_t spanEnd = before + kFade;
            const int64_t spanStart = after - kFade;
            if (length != 2 * kFade || spanEnd % kBeat != 0 || spanStart % kBeat != 0 || spanStart >= spanEnd) {
                FAIL("a passage of " << length << " frames from " << spanEnd << " to " << spanStart << " at sample " << from);
            }
        }
        ++i;
    }
    // The run is not an empty one. About two changes in three come within 20 ms of a span's end, and about two in
    // three of those leave a wrap there (the same rule, a rule for the span's end, a builder held back, a span with
    // the same end); the others take over in place with another end, a quarter of them inside the fade. With this
    // seed: 50 passages and 5 fades taken back.
    INFO("passages " << passages << ", fades taken back " << takenBack);
    CHECK(passages >= 40);
    CHECK(takenBack >= 1);
    CHECK(s.alive() <= 3);
}

// --- Rule 17: the position that sounds ----------------------------------------------------------------------------------

TEST_CASE("the audible position follows the playhead's path through the wrap", "[drums][repeat][position]") {
    Stage s;
    s.set(ruleOf(0.0, 64.0, 4.0));
    s.playFrom(4 * kBeat);
    const auto nanos = [](int64_t frames) { return static_cast<int64_t>(std::llround(static_cast<double>(frames) * 1e9 / kRate)); };
    const auto secondsOf = [](int64_t frame) { return static_cast<double>(frame) / kRate; };
    const auto audible = [&](const tembra::TransportRecord& record, int64_t framesSince) {
        return tembra::EngineCore::audibleSeconds(record, nanos(framesSince));
    };
    // Up to 40 frames before the span's end, then the block of 96 that holds the wrap, 40 frames in.
    s.render(4 * kBeat - 40, 4 * kBeat - 40);
    const tembra::TransportRecord before = s.d.renderer().record();
    CHECK(before.wrapped == 0);
    CHECK(audible(before, 100) == Approx(secondsOf(before.frame + 100)).margin(1e-7));
    s.render(96, 96);
    const tembra::TransportRecord during = s.d.renderer().record();
    REQUIRE(during.frame == 8 * kBeat - 40);
    REQUIRE(during.wrapped == 1);
    CHECK(during.wrapFrom == 8 * kBeat);
    CHECK(during.wrapTo == 4 * kBeat);
    CHECK(during.wrapOffset == 40);
    // The block has not reached the listener yet: the span's last frames sound.
    CHECK(audible(during, -480) == Approx(secondsOf(8 * kBeat - 40 - 480)).margin(1e-7));
    CHECK(audible(during, 0) == Approx(secondsOf(8 * kBeat - 40)).margin(1e-7));
    CHECK(audible(during, 39) == Approx(secondsOf(8 * kBeat - 1)).margin(1e-7));
    // From the wrap's frame on: the span's first ones, not frames past its end. (A time is told in whole nanoseconds,
    // so the frame of the wrap itself is asked for a frame later.)
    CHECK(audible(during, 41) == Approx(secondsOf(4 * kBeat + 1)).margin(1e-7));
    CHECK(audible(during, 95) == Approx(secondsOf(4 * kBeat + 55)).margin(1e-7));
    CHECK(audible(during, 4800) == Approx(secondsOf(4 * kBeat + 4760)).margin(1e-7));
    // A later block, wholly after the wrap, with the output's latency longer than the time since: still the path back
    // through the wrap, to the end of the span.
    s.render(960, 96);
    const tembra::TransportRecord after = s.d.renderer().record();
    REQUIRE(after.frame == 4 * kBeat + 56 + 864);
    REQUIRE(after.wrapped == 1);
    CHECK(after.wrapOffset == -(56 + 864));
    CHECK(audible(after, 0) == Approx(secondsOf(after.frame)).margin(1e-7));
    CHECK(audible(after, -900) == Approx(secondsOf(4 * kBeat + 20)).margin(1e-7));
    CHECK(audible(after, -919) == Approx(secondsOf(4 * kBeat + 1)).margin(1e-7));
    CHECK(audible(after, -921) == Approx(secondsOf(8 * kBeat - 1)).margin(1e-7));
    CHECK(audible(after, -2000) == Approx(secondsOf(8 * kBeat - 1080)).margin(1e-7));

    SECTION("a seek forgets the wrap: the playhead was put somewhere") {
        s.d.h.seek(10 * kBeat);
        s.render(96, 96);
        const tembra::TransportRecord sought = s.d.renderer().record();
        CHECK(sought.frame == 10 * kBeat);
        CHECK(sought.wrapped == 0);
        CHECK(audible(sought, -480) == Approx(secondsOf(10 * kBeat - 480)).margin(1e-7));
    }
    SECTION("paused, the position is the playhead's") {
        s.d.renderer().pause();
        s.render(4800, 96);
        const tembra::TransportRecord paused = s.d.renderer().record();
        CHECK(paused.playing == 0);
        CHECK(paused.wrapped == 0);
        CHECK(audible(paused, 100000) == Approx(secondsOf(paused.frame)).margin(1e-7));
    }
    SECTION("a wrap long past any latency is no longer told") {
        s.d.h.setRepeat(nullptr);  // Loop off: playback runs straight on
        s.render(5 * kRate, 4096);
        CHECK(s.d.renderer().record().wrapped == 0);
    }
}

// --- What the user's own actions interrupt ------------------------------------------------------------------------------

TEST_CASE("a seek to 1 ms before a span's end: the wrap is made and nothing is counted", "[drums][repeat][heads][grace]") {
    Stage s;
    s.set(ruleOf(0.0, 16.0, 4.0));
    s.playFrom(4 * kBeat);
    s.render(kBeat);
    const uint32_t starved = s.d.renderer().starvation();
    s.d.h.seek(8 * kBeat - 48);
    const std::vector<float> out = s.render(9600);
    CHECK(s.state().passes == 1);
    const std::vector<size_t> hits = onsets(out, 0.01f);
    CAPTURE(hits);
    REQUIRE(hits.size() == 1);
    CHECK(hits[0] == 48);  // the first hit of the pass, at its frame
    CHECK(s.d.renderer().starvation() > starved);  // the seek parked the clip under the playhead
    CHECK(frameAt(out, 48 + 3000) == 4 * kBeat + 3000);  // and the head brought it back with the pass
    CHECK(s.d.renderer().inexactPassages() == 0);
}

TEST_CASE("a new tempo 1 ms before a span's end: the wrap is made, the moved clip parks, nothing is counted", "[drums][repeat][heads][grace]") {
    Stage s;
    s.set(ruleOf(0.0, 16.0, 4.0));
    s.playFrom(4 * kBeat);
    s.render(4 * kBeat - 48);
    const tembra::TempoMap slower = tempoOf(100.0);
    s.d.renderer().setTempo(slower);
    // The playhead keeps its beat: where it is now, and how far the span's end is.
    const int64_t position = slower.beatsToFrame(s.tempo.frameToBeats(8 * kBeat - 48));
    const int64_t end = slower.beatsToFrame(8.0);
    const int64_t start = slower.beatsToFrame(4.0);
    REQUIRE(end - position > 0);
    REQUIRE(end - position < 96);
    const std::vector<float> out = s.render(9600);
    CHECK(s.state().passes == 1);
    const std::vector<size_t> hits = onsets(out, 0.01f);
    CAPTURE(hits);
    REQUIRE(!hits.empty());
    CHECK(hits[0] == static_cast<size_t>(end - position));
    CHECK(frameAt(out, static_cast<size_t>(end - position) + 3000) == start + 3000);  // heard again once its prime was served
    CHECK(s.d.renderer().inexactPassages() == 0);
    // The next passage is prepared for the new tempo: exact, and still nothing counted.
    const uint32_t starved = s.d.renderer().starvation();
    const std::vector<float> next = s.render(end - start);
    CHECK(s.state().passes == 2);
    // The pass began 9 600 frames minus the way to the first wrap before [next]: that much of the span is behind.
    const size_t wrapAt = static_cast<size_t>((end - start) - 9600 + (end - position));
    CHECK(frameAt(next, wrapAt - kFade - 1) == end - kFade - 1);
    CHECK(frameAt(next, wrapAt + 3000) == start + 3000);  // past the Kick's 2 400 frames: read from the new heads
    CHECK(s.d.renderer().starvation() == starved);
    CHECK(s.d.renderer().inexactPassages() == 0);
}

TEST_CASE("a wrap at which a source has no entry, long after the change that moved it, is counted once", "[drums][repeat][heads][grace]") {
    Stage s;
    s.set(ruleOf(0.0, 16.0, 4.0));
    s.playFrom(4 * kBeat);
    s.render(9600);
    s.hold(true);  // the builder does not get to build for the new tempo
    const tembra::TempoMap slower = tempoOf(100.0);
    s.d.renderer().setTempo(slower);
    const int64_t position = slower.beatsToFrame(s.tempo.frameToBeats(4 * kBeat + 9600));
    const int64_t end = slower.beatsToFrame(8.0);
    const int64_t start = slower.beatsToFrame(4.0);
    const std::vector<float> out = s.render(end - position + 4800);
    CHECK(s.state().passes == 1);
    const std::vector<size_t> hits = onsets(out, 0.01f);
    CAPTURE(hits);
    REQUIRE(!hits.empty());
    CHECK(hits.back() == static_cast<size_t>(end - position));  // the drums and the clock are exact all the same
    CHECK(s.d.renderer().inexactPassages() == 1);
    CHECK(frameAt(out, static_cast<size_t>(end - position) + 3000) == start + 3000);  // the clip came back by its prime
    s.hold(false);
    s.render(96);
    s.render(96);
    s.render(end - start);
    CHECK(s.state().passes == 2);
    CHECK(s.d.renderer().inexactPassages() == 1);
}

TEST_CASE("an arrangement that moves one clip parks that clip alone at the wrap", "[drums][repeat][heads][grace]") {
    const float level = 0.25f;
    const auto scene = [&](DrumHarness& d, tembra::ClipSource*& under, tembra::ClipSource*& other) {
        under = d.h.addSource(kLongSource, offsetRamp(kBase));
        other = d.h.addSource(kLongSource, constant(level));
        d.h.arrange({{1, under, 0.0, 0, kLongSource}, {2, other, 0.0, 0, kLongSource - 5000}}, 3);
    };
    const tembra::TempoMap tempo = tempoOf(120.0);
    const tembra_repeat_rule rule = ruleOf(0.0, 16.0, 4.0);
    // The span's end falls 16 frames into a block of 96, so the block of the wrap shows who was parked at it.
    const int64_t from = 4 * kBeat + 80;
    const auto ramp = [](int64_t frame) { return kBase + static_cast<float>(frame) * 1e-6f; };

    SECTION("long after the edit it is counted, once") {
        DrumHarness d(3, 120.0);
        tembra::ClipSource* under = nullptr;
        tembra::ClipSource* other = nullptr;
        scene(d, under, other);
        d.h.setRepeat(&rule);
        d.h.seek(from);
        d.render(256);
        d.h.play(tempo);
        d.render(static_cast<uint32_t>(kBeat), 96);
        d.h.streamer().setRepeatHold(true);
        d.h.arrange({{1, under, 0.0, 0, kLongSource}, {2, other, 0.0, 5000, kLongSource - 5000}}, 3);
        const std::vector<float> out = d.render(static_cast<uint32_t>(3 * kBeat + 4800), 96);
        const size_t wrap = static_cast<size_t>(3 * kBeat - 80);
        CHECK(d.renderer().drumState().passes == 1);
        CHECK(d.renderer().inexactPassages() == 1);
        // The clip that stayed is read from its entry: with the moved one silent for the rest of the wrap's block, the
        // output is the ramp alone under the fade.
        for (size_t i = 1; i < 80; ++i) {
            const float expected = static_cast<float>(i) / static_cast<float>(kFade) * ramp(4 * kBeat + static_cast<int64_t>(i));
            if (out[wrap + i] != Approx(expected).margin(2e-6)) FAIL("frame " << i << " after the wrap is " << out[wrap + i] << ", not " << expected);
        }
        // Its prime was served after that block: both sound.
        for (size_t i = static_cast<size_t>(kFade); i < 2000; ++i) {
            const float expected = ramp(4 * kBeat + static_cast<int64_t>(i)) + level;
            if (out[wrap + i] != Approx(expected).margin(2e-6)) FAIL("frame " << i << " after the wrap is " << out[wrap + i] << ", not " << expected);
        }
    }
    SECTION("within 200 ms of the edit it is not") {
        DrumHarness d(3, 120.0);
        tembra::ClipSource* under = nullptr;
        tembra::ClipSource* other = nullptr;
        scene(d, under, other);
        d.h.setRepeat(&rule);
        d.h.seek(from);
        d.render(256);
        d.h.play(tempo);
        d.render(static_cast<uint32_t>(4 * kBeat - 80 - 1920), 96);  // 40 ms before the end
        d.h.streamer().setRepeatHold(true);
        d.h.arrange({{1, under, 0.0, 0, kLongSource}, {2, other, 0.0, 5000, kLongSource - 5000}}, 3);
        const std::vector<float> out = d.render(9600, 96);
        const size_t wrap = 1920;
        CHECK(d.renderer().drumState().passes == 1);
        CHECK(d.renderer().inexactPassages() == 0);
        for (size_t i = static_cast<size_t>(kFade); i < 2000; ++i) {
            const float expected = ramp(4 * kBeat + static_cast<int64_t>(i)) + level;
            if (out[wrap + i] != Approx(expected).margin(2e-6)) FAIL("frame " << i << " after the wrap is " << out[wrap + i] << ", not " << expected);
        }
    }
    SECTION("an edit that leaves every clip where it was leaves every entry good") {
        DrumHarness d(3, 120.0);
        tembra::ClipSource* under = nullptr;
        tembra::ClipSource* other = nullptr;
        scene(d, under, other);
        d.h.setRepeat(&rule);
        d.h.seek(from);
        d.render(256);
        d.h.play(tempo);
        d.render(static_cast<uint32_t>(kBeat), 96);
        d.h.streamer().setRepeatHold(true);
        d.h.arrange({{1, under, 0.0, 0, kLongSource}, {2, other, 0.0, 0, kLongSource - 5000}}, 3);  // the same clips, published again
        const uint32_t starved = d.renderer().starvation();
        const std::vector<float> out = d.render(static_cast<uint32_t>(3 * kBeat + 4800), 96);
        const size_t wrap = static_cast<size_t>(3 * kBeat - 80);
        CHECK(d.renderer().drumState().passes == 1);
        CHECK(d.renderer().inexactPassages() == 0);
        CHECK(d.renderer().starvation() == starved);
        for (size_t i = 1; i < 2000; ++i) {
            const float gain = i < static_cast<size_t>(kFade) ? static_cast<float>(i) / static_cast<float>(kFade) : 1.0f;
            const float expected = gain * (ramp(4 * kBeat + static_cast<int64_t>(i)) + level);
            if (out[wrap + i] != Approx(expected).margin(3e-6)) FAIL("frame " << i << " after the wrap is " << out[wrap + i] << ", not " << expected);
        }
    }
}

// --- Loop off -----------------------------------------------------------------------------------------------------------

TEST_CASE("Loop off close to a span's end leaves a linear stream", "[drums][repeat][heads][clear]") {
    SECTION("before the fade: nothing was changed, nothing has to be undone") {
        Stage s(false);
        s.set(ruleOf(0.0, 16.0, 4.0));
        s.playFrom(4 * kBeat);
        s.render(4 * kBeat - 4800);
        REQUIRE(s.state().repeat_armed == 1);
        s.d.h.setRepeat(nullptr);
        const std::vector<float> out = s.render(9600);
        for (size_t i = 0; i < out.size(); ++i) {
            if (frameAt(out, i) != 8 * kBeat - 4800 + static_cast<int64_t>(i)) FAIL("sample " << i << " is not the frame in line");
        }
        CHECK(s.state().passes == 0);
        CHECK(s.state().repeat_armed == 0);
        CHECK(s.state().span_end_beats == 0.0);
        CHECK(s.alive() == 0);
        CHECK(s.d.renderer().starvation() == 0);
    }
    SECTION("inside the fade: the clips come back up from where the fade left them, and play straight on") {
        Stage s(false);
        s.set(ruleOf(0.0, 16.0, 4.0));
        s.playFrom(4 * kBeat);
        const std::vector<float> before = s.render(4 * kBeat - 100);
        // 140 frames of the fade were rendered: the last one at 101 / 240.
        const int64_t last = 8 * kBeat - 101;
        CHECK(before.back() == Approx(101.0f / 240.0f * (kBase + static_cast<float>(last) * 1e-6f)).margin(2e-6));
        s.d.h.setRepeat(nullptr);
        const std::vector<float> out = s.render(4800);
        CHECK(s.state().passes == 0);
        for (size_t i = 0; i < 140; ++i) {
            const int64_t frame = 8 * kBeat - 100 + static_cast<int64_t>(i);
            const float expected = static_cast<float>(100 + i) / 240.0f * (kBase + static_cast<float>(frame) * 1e-6f);
            if (out[i] != Approx(expected).margin(2e-6)) FAIL("frame " << i << " of the way back is " << out[i] << ", not " << expected);
        }
        for (size_t i = 140; i < out.size(); ++i) {
            if (frameAt(out, i) != 8 * kBeat - 100 + static_cast<int64_t>(i)) FAIL("sample " << i << " is not the frame in line");
        }
        CHECK(s.d.renderer().starvation() == 0);
        CHECK(s.d.renderer().inexactPassages() == 0);
    }
}
