// One rack on the callback (feature 013, T025; contracts/engine-c-abi-v9.md, renderer rules 5 and 6): the order of
// processing, a new table's fades, effects that keep their place, a rack that is off or empty, idle, settings once per
// block. The effects are the tests' own (test_effects.h): their sound is known exactly. The last case runs the
// engine's five under the allocation hook.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <functional>
#include <memory>
#include <vector>

#include "alloc_hook.h"
#include "effects/effect_params.h"
#include "effects/effect_pool.h"
#include "effects/effect_rack.h"
#include "real_effects.h"
#include "tembra_engine.h"
#include "test_effects.h"

using namespace tembra::testfx;
using tembra::fx::EffectParams;
using tembra::fx::EffectPool;
using tembra::fx::EffectRack;
using tembra::fx::EffectSlot;

namespace {

constexpr uint32_t kRampFrames = 480;  // 10 ms at 48 kHz

/** The largest step of [signal] over [frames] frames from [from]. */
float ownStep(const std::function<float(uint64_t)>& signal, uint64_t from, uint32_t frames) {
    float step = 0.0f;
    for (uint32_t i = 1; i < frames; ++i) step = std::max(step, std::fabs(signal(from + i) - signal(from + i - 1)));
    return step;
}

float constantHalf(uint64_t) { return 0.5f; }

bool allEqual(const std::vector<float>& samples, float value) {
    return std::all_of(samples.begin(), samples.end(), [value](float sample) { return sample == value; });
}

}  // namespace

TEST_CASE("the effects of a rack process in the table's order", "[effects][rack]") {
    RackBench bench;
    Probe twiceProbe;
    Probe squareProbe;
    const uint32_t twice = bench.add(std::make_unique<ShapeEffect>(doubled, &twiceProbe));
    const uint32_t square = bench.add(std::make_unique<ShapeEffect>(squared, &squareProbe));
    REQUIRE(twice != 0);
    REQUIRE(square != 0);
    REQUIRE(bench.chain({twice, square}) == TEMBRA_OK);
    bench.run(2 * kRampFrames, 96, constantHalf);  // both fade in
    CHECK(allEqual(bench.run(256, 96, constantHalf), 1.0f));  // (2 x 0.5) squared
    CHECK(allEqual(bench.right, 1.0f));
    CHECK(bench.rack.order().count == 2);
    CHECK(bench.slot(twice).owner == 1);  // target 0 runs it

    REQUIRE(bench.chain({square, twice}) == TEMBRA_OK);
    bench.run(4 * kRampFrames, 96, constantHalf);
    CHECK(allEqual(bench.run(256, 96, constantHalf), 0.5f));  // 2 x (0.5 squared)
    CHECK(twiceProbe.processCalls > 0);
    CHECK(squareProbe.processCalls > 0);
}

TEST_CASE("a new table fades the leaving effect out, adopts the order and fades the entering one in within 20 ms", "[effects][rack]") {
    const auto tone = sine(220.0);
    for (const uint32_t blockFrames : {1u, 64u, 96u, 256u, 1024u, 4096u}) {
        INFO("block " << blockFrames);
        RackBench bench;
        Probe leavingProbe;
        Probe enteringProbe;
        const uint32_t half = bench.add(std::make_unique<GainEffect>(&leavingProbe), {0.5f});
        const uint32_t quarter = bench.add(std::make_unique<GainEffect>(&enteringProbe), {0.25f});
        REQUIRE(bench.chain({half}) == TEMBRA_OK);
        const std::vector<float> before = bench.run(8192, blockFrames, tone);
        REQUIRE(before.back() == 0.5f * tone(8191));
        CHECK(enteringProbe.processCalls == 0);  // in no rack: never run

        REQUIRE(bench.chain({quarter}) == TEMBRA_OK);
        const uint64_t at = bench.position;
        std::vector<float> out = bench.run(4096, blockFrames, tone);

        // Half way the leaving effect is out and the entering one has not begun: the sound is the tone itself.
        CHECK(out[kRampFrames - 1] == tone(at + kRampFrames - 1));
        // 20 ms after the block that took the table the new order is all there is, whatever the block size.
        bool arrived = true;
        for (uint32_t i = 2 * kRampFrames; i < out.size(); ++i) arrived = arrived && out[i] == 0.25f * tone(at + i);
        CHECK(arrived);
        CHECK(out[2 * kRampFrames - 2] != 0.25f * tone(at + 2 * kRampFrames - 2));  // and not sooner: a fade, not a switch

        // No step above the tone's own largest.
        out.insert(out.begin(), before.back());
        CHECK(largestStep(out) <= ownStep(tone, 0, 48000) + 1e-3f);

        CHECK(bench.rack.order().count == 1);
        CHECK(bench.rack.order().slot[0] == EffectPool::slotOf(quarter));
        CHECK_FALSE(bench.rack.changing());
        CHECK(bench.slot(half).owner == EffectSlot::kNoOwner);
        CHECK(bench.slot(quarter).owner == 1);
        CHECK(leavingProbe.resets >= 1);  // it left clean
        const int calls = leavingProbe.processCalls;
        bench.run(4096, blockFrames, tone);
        CHECK(leavingProbe.processCalls == calls);  // gone: not a call more
    }
}

TEST_CASE("an effect that changes its place fades out and in; the ones that keep theirs never notice", "[effects][rack]") {
    // half, then squared, then four fifths: 0.8 (0.5 x)^2. Moving `half` behind `squared` gives 0.8 x 0.5 x^2.
    const auto tone = sine(220.0, 0.5f);
    for (const uint32_t blockFrames : {64u, 256u, 4096u}) {
        INFO("block " << blockFrames);
        RackBench bench;
        Probe halfProbe;
        Probe squareProbe;
        Probe fifthsProbe;
        const uint32_t half = bench.add(std::make_unique<GainEffect>(&halfProbe), {0.5f});
        const uint32_t square = bench.add(std::make_unique<ShapeEffect>(squared, &squareProbe));
        const uint32_t fifths = bench.add(std::make_unique<GainEffect>(&fifthsProbe), {0.8f});
        REQUIRE(bench.chain({half, square, fifths}) == TEMBRA_OK);
        const std::vector<float> before = bench.run(8192, blockFrames, tone);
        const auto oldOrder = [&tone](uint64_t n) { return 0.8f * squared(0.5f * tone(n)); };
        const auto withoutHalf = [&tone](uint64_t n) { return 0.8f * squared(tone(n)); };
        const auto newOrder = [&tone](uint64_t n) { return 0.8f * (0.5f * squared(tone(n))); };
        REQUIRE(before.back() == oldOrder(8191));
        const int halfResets = halfProbe.resets;
        const int squareResets = squareProbe.resets;
        const int fifthsResets = fifthsProbe.resets;

        REQUIRE(bench.chain({square, half, fifths}) == TEMBRA_OK);
        const uint64_t at = bench.position;
        std::vector<float> out;
        bool keptWhole = true;
        for (uint32_t done = 0; done < 4096; done += blockFrames) {
            const std::vector<float> part = bench.run(blockFrames, blockFrames, tone);
            out.insert(out.end(), part.begin(), part.end());
            keptWhole = keptWhole && bench.slot(square).presence.atOne() && bench.slot(fifths).presence.atOne();
        }
        CHECK(keptWhole);
        CHECK(squareProbe.resets == squareResets);
        CHECK(fifthsProbe.resets == fifthsResets);
        CHECK(halfProbe.resets > halfResets);  // the moved one came back from nothing
        CHECK(out[kRampFrames - 1] == withoutHalf(at + kRampFrames - 1));
        bool arrived = true;
        for (uint32_t i = 2 * kRampFrames; i < out.size(); ++i) arrived = arrived && out[i] == newOrder(at + i);
        CHECK(arrived);
        // The sound passes from the old order through "without it" to the new one: no step above the largest of theirs.
        const float own = std::max({ownStep(oldOrder, 0, 48000), ownStep(withoutHalf, 0, 48000), ownStep(newOrder, 0, 48000)});
        out.insert(out.begin(), before.back());
        CHECK(largestStep(out) <= own + 1e-3f);
        CHECK(bench.rack.order().slot[0] == EffectPool::slotOf(square));
        CHECK(bench.rack.order().slot[1] == EffectPool::slotOf(half));
        CHECK(bench.rack.order().slot[2] == EffectPool::slotOf(fifths));
    }
}

TEST_CASE("effects that keep their place among the others are not ramped: a ring continues through a change", "[effects][rack]") {
    // Two benches hear the same burst. In one the rack changes around the ring while it dies away: an effect that
    // passes the sound is removed behind it, then another is put in front of it. The ring's sound is the same bit for bit.
    const auto burst = [](uint64_t n) { return n < 24000 ? 0.5f * static_cast<float>(std::sin(0.03 * static_cast<double>(n))) : 0.0f; };
    for (const uint32_t blockFrames : {96u, 1024u}) {
        INFO("block " << blockFrames);
        RackBench reference;
        const uint32_t referenceRing = reference.add(std::make_unique<RingEffect>(nullptr, 0.4));
        const uint32_t referencePass = reference.add(std::make_unique<GainEffect>(), {1.0f});
        REQUIRE(reference.chain({referenceRing, referencePass}) == TEMBRA_OK);

        RackBench bench;
        Probe ringProbe;
        const uint32_t ring = bench.add(std::make_unique<RingEffect>(&ringProbe, 0.4));
        const uint32_t pass = bench.add(std::make_unique<GainEffect>(), {1.0f});
        const uint32_t front = bench.add(std::make_unique<GainEffect>(), {1.0f});
        REQUIRE(bench.chain({ring, pass}) == TEMBRA_OK);

        const uint32_t lead = 24576;  // six blocks of 4096: the burst and the start of its ring
        REQUIRE(reference.run(lead, blockFrames, burst) == bench.run(lead, blockFrames, burst));
        const int resets = ringProbe.resets;

        REQUIRE(bench.chain({ring}) == TEMBRA_OK);
        bool whole = true;
        std::vector<float> changed;
        std::vector<float> plain;
        for (uint32_t done = 0; done < 4096; done += blockFrames) {
            const std::vector<float> a = bench.run(blockFrames, blockFrames, burst);
            const std::vector<float> b = reference.run(blockFrames, blockFrames, burst);
            changed.insert(changed.end(), a.begin(), a.end());
            plain.insert(plain.end(), b.begin(), b.end());
            whole = whole && bench.slot(ring).presence.atOne();
        }
        REQUIRE(bench.chain({front, ring}) == TEMBRA_OK);
        for (uint32_t done = 0; done < 4096; done += blockFrames) {
            const std::vector<float> a = bench.run(blockFrames, blockFrames, burst);
            const std::vector<float> b = reference.run(blockFrames, blockFrames, burst);
            changed.insert(changed.end(), a.begin(), a.end());
            plain.insert(plain.end(), b.begin(), b.end());
            whole = whole && bench.slot(ring).presence.atOne();
        }
        CHECK(whole);
        CHECK(ringProbe.resets == resets);
        CHECK(changed == plain);
        CHECK(std::fabs(changed.front()) > 1e-3f);  // the ring is still sounding: the comparison is of sound
        CHECK(bench.rack.order().count == 2);
        CHECK(bench.rack.order().slot[1] == EffectPool::slotOf(ring));
    }
}

TEST_CASE("an empty rack and a rack that is off make no process call and leave the sound as it is", "[effects][rack]") {
    const auto tone = sine(220.0);

    SECTION("empty") {
        RackBench bench;
        bench.alwaysProcess = true;
        const std::vector<float> out = bench.run(1024, 256, tone);
        bool same = true;
        for (uint32_t i = 0; i < out.size(); ++i) same = same && out[i] == tone(i);
        CHECK(same);
        CHECK(bench.rack.vacant());
        CHECK_FALSE(bench.rack.sounds());
        CHECK(bench.rack.idle());
    }

    SECTION("switched off") {
        RackBench bench;
        Probe probe;
        const uint32_t half = bench.add(std::make_unique<GainEffect>(&probe), {0.5f});
        REQUIRE(bench.chain({half}) == TEMBRA_OK);
        bench.run(2 * kRampFrames, 96, tone);
        REQUIRE(probe.processCalls > 0);
        CHECK(bench.rack.sounds());
        REQUIRE(bench.pool->setRackEnabled(0, false) == TEMBRA_OK);
        bench.run(kRampFrames, 96, tone);  // the rack's own 10 ms
        CHECK_FALSE(bench.rack.sounds());
        CHECK(bench.rack.idle());
        const int calls = probe.processCalls;
        const uint64_t at = bench.position;
        bench.alwaysProcess = true;  // even asked to process, an off rack runs nothing
        const std::vector<float> out = bench.run(4800, 96, tone);
        CHECK(probe.processCalls == calls);
        bool same = true;
        for (uint32_t i = 0; i < out.size(); ++i) same = same && out[i] == tone(at + i);
        CHECK(same);
        CHECK(bench.slot(half).presence.atOne());  // the effect's own switch is untouched
    }

    SECTION("every effect switched off") {
        RackBench bench;
        Probe probe;
        const uint32_t half = bench.add(std::make_unique<GainEffect>(&probe), {0.5f});
        REQUIRE(bench.chain({half}) == TEMBRA_OK);
        bench.run(2 * kRampFrames, 96, tone);
        REQUIRE(bench.pool->setEnabled(half, false) == TEMBRA_OK);
        bench.run(kRampFrames, 96, tone);
        CHECK_FALSE(bench.rack.sounds());
        const int calls = probe.processCalls;
        bench.alwaysProcess = true;
        const uint64_t at = bench.position;
        const std::vector<float> out = bench.run(4800, 96, tone);
        CHECK(probe.processCalls == calls);
        CHECK(out.front() == tone(at));
    }
}

TEST_CASE("a rack is idle only when every effect in it is idle, and then costs nothing until sound returns", "[effects][rack][idle]") {
    RackBench bench;
    Probe shortProbe;
    Probe longProbe;
    const uint32_t shortRing = bench.add(std::make_unique<RingEffect>(&shortProbe, 0.15));
    const uint32_t longRing = bench.add(std::make_unique<RingEffect>(&longProbe, 0.40));
    REQUIRE(bench.chain({shortRing, longRing}) == TEMBRA_OK);
    // Fresh effects hold nothing: the rack is idle before any sound, and silence does not wake it.
    bench.run(2 * kRampFrames, 96, silence);
    CHECK(bench.rack.sounds());
    CHECK(bench.rack.idle());
    CHECK(shortProbe.processCalls == 0);

    const auto tone = sine(220.0, 0.5f);
    bench.run(9600, 96, tone);
    CHECK_FALSE(bench.rack.idle());
    CHECK(shortProbe.processCalls > 0);

    // Silence: the first effect's gate closes after its ring, half a second and the 20 ms fade; the second hears the
    // first one's ring until then and closes its own ring time, half a second and 20 ms later. Until both have, the
    // rack is not idle.
    const auto quiet = [&](double seconds) { return bench.run(static_cast<uint32_t>(seconds * 48000.0), 96, silence); };
    quiet(0.60);
    CHECK_FALSE(bench.slot(shortRing).gate.idle());
    quiet(0.10);  // 0.70 s
    CHECK(bench.slot(shortRing).gate.idle());
    CHECK_FALSE(bench.slot(longRing).gate.idle());
    CHECK_FALSE(bench.rack.idle());
    quiet(0.80);  // 1.50 s: the second gate closes at 0.67 + 0.92 = 1.59 s
    CHECK_FALSE(bench.rack.idle());
    quiet(0.15);  // 1.65 s
    CHECK(bench.slot(longRing).gate.idle());
    CHECK(bench.rack.idle());

    // Idle: exact zeros and not a process call.
    const int shortCalls = shortProbe.processCalls;
    const int longCalls = longProbe.processCalls;
    bench.alwaysProcess = true;
    CHECK(allEqual(quiet(0.5), 0.0f));
    CHECK(shortProbe.processCalls == shortCalls);
    CHECK(longProbe.processCalls == longCalls);
    // Each went idle through a reset, so sound that returns meets nothing of before and plays at once.
    CHECK(shortProbe.resets >= 1);
    CHECK(longProbe.resets >= 1);
    const std::vector<float> back = bench.run(960, 96, tone);
    CHECK_FALSE(bench.rack.idle());
    CHECK(shortProbe.processCalls > shortCalls);
    CHECK(std::fabs(back.back()) > 1e-4f);
}

TEST_CASE("settings are applied once per render block, from a whole set only, and the latest value wins", "[effects][rack]") {
    RackBench bench;
    Probe probe;
    const uint32_t gain = bench.add(std::make_unique<GainEffect>(&probe), {0.5f});
    const uint32_t slot = EffectPool::slotOf(gain);
    REQUIRE(bench.chain({gain}) == TEMBRA_OK);
    CHECK(probe.applies == 0);  // the host applies nothing: the callback does, at its next block
    bench.run(96, 96, constantHalf);
    CHECK(probe.applies == 1);
    CHECK(probe.values[0] == 0.5f);
    bench.run(960, 96, constantHalf);
    CHECK(probe.applies == 1);  // nothing changed: one version compare per block and no call

    // Three stores between two blocks are one apply of the last value.
    REQUIRE(bench.pool->setParam(gain, 0, 0.1f) == TEMBRA_OK);
    REQUIRE(bench.pool->setParam(gain, 0, 0.2f) == TEMBRA_OK);
    REQUIRE(bench.pool->setParam(gain, 0, 0.3f) == TEMBRA_OK);
    bench.run(96, 96, constantHalf);
    CHECK(probe.applies == 2);
    CHECK(probe.values[0] == 0.3f);

    // A block cut into stretches is still one block: a store that lands inside it waits for the next.
    std::vector<float> stereo(2 * 256, 0.5f);
    const tembra::fx::RackTable& table = bench.pool->beginBlock();
    bench.rack.setOrder(table.racks[0]);
    bench.rack.prepare(bench.framesPerBeat);
    bench.rack.process(stereo.data(), 100);
    REQUIRE(bench.pool->setParam(gain, 0, 0.4f) == TEMBRA_OK);
    bench.rack.process(stereo.data() + 200, 1);
    bench.rack.process(stereo.data() + 202, 155);
    bench.pool->endBlock(0);
    CHECK(probe.applies == 2);
    CHECK(stereo[2 * 255] == 0.5f * 0.3f);
    bench.run(96, 96, constantHalf);
    CHECK(probe.applies == 3);
    CHECK(probe.values[0] == 0.4f);

    // A set that is being written (an odd version) is left alone and read whole at a later block.
    EffectParams& params = const_cast<EffectParams&>(bench.pool->params(slot));
    params.version.fetch_add(1);
    params.value[0].store(0.9f);
    bench.run(3 * 96, 96, constantHalf);
    CHECK(probe.applies == 3);
    params.version.fetch_add(1);
    const std::vector<float> out = bench.run(96, 96, constantHalf);
    CHECK(probe.applies == 4);
    CHECK(probe.values[0] == 0.9f);
    CHECK(out.back() == 0.5f * 0.9f);
}

TEST_CASE("a value outside its range that reached a block is clamped again before apply", "[effects][rack]") {
    // What a store through a handle that went stale between a setter's check and its store could leave behind.
    RackBench bench;
    Probe probe;
    const uint32_t handle = bench.add(std::make_unique<ProbedEffect>(&probe, 0.0, TEMBRA_EFFECT_COMPRESSOR));
    REQUIRE(bench.chain({handle}) == TEMBRA_OK);
    bench.run(96, 96, constantHalf);
    CHECK(probe.values[tembra::fx::compressor::kThresholdDb] == -18.0f);  // the kind's default
    EffectParams& params = const_cast<EffectParams&>(bench.pool->params(EffectPool::slotOf(handle)));
    params.set(tembra::fx::compressor::kThresholdDb, 55.0f);
    params.set(tembra::fx::compressor::kRatio, -3.0f);
    bench.run(96, 96, constantHalf);
    CHECK(probe.values[tembra::fx::compressor::kThresholdDb] == 0.0f);
    CHECK(probe.values[tembra::fx::compressor::kRatio] == 1.0f);
}

TEST_CASE("the tempo reaches each effect before its first settings and again only when it changes", "[effects][rack]") {
    RackBench bench;
    Probe probe;
    const uint32_t handle = bench.add(std::make_unique<ProbedEffect>(&probe));
    bench.framesPerBeat = 24000.0;
    REQUIRE(bench.chain({handle}) == TEMBRA_OK);
    bench.run(5 * 96, 96, constantHalf);
    CHECK(probe.tempoCalls == 1);
    CHECK(probe.framesPerBeat == 24000.0);
    CHECK(probe.tempoCallsAtFirstApply == 1);
    bench.framesPerBeat = 18000.0;  // the project's tempo changed: no call from the host is needed
    bench.run(96, 96, constantHalf);
    CHECK(probe.tempoCalls == 2);
    CHECK(probe.framesPerBeat == 18000.0);
    bench.run(5 * 96, 96, constantHalf);
    CHECK(probe.tempoCalls == 2);
}

TEST_CASE("cutting the blocks anywhere changes no sample of a rack's sound, a change of order included", "[effects][rack]") {
    // The change is published on a frame every block size reaches: 21 x 4096 = 86016 = 12288 x 7 = 896 x 96.
    const auto tone = sine(220.0, 0.5f);
    const uint32_t lead = 86016;
    std::vector<float> first;
    for (const uint32_t blockFrames : {4096u, 96u, 7u, 1u}) {
        INFO("block " << blockFrames);
        RackBench bench;
        Probe probe;
        const uint32_t ring = bench.add(std::make_unique<RingEffect>(&probe, 0.2));
        const uint32_t half = bench.add(std::make_unique<GainEffect>(), {0.5f});
        const uint32_t square = bench.add(std::make_unique<ShapeEffect>(squared));
        REQUIRE(bench.chain({ring, half}) == TEMBRA_OK);
        std::vector<float> out = bench.run(lead, blockFrames, tone);
        REQUIRE(bench.chain({square, ring}) == TEMBRA_OK);
        const std::vector<float> tail = bench.run(4096, blockFrames, tone);
        out.insert(out.end(), tail.begin(), tail.end());
        CHECK(probe.largestCall <= blockFrames);
        if (first.empty()) {
            first = out;
            CHECK(probe.largestCall == 4096);  // a whole block of the largest size in one call
        } else {
            CHECK(out == first);
        }
    }
}

TEST_CASE("a removed effect is held until it has faded out and freed two blocks after the rack let it go", "[effects][rack][pool]") {
    RackBench bench;
    Probe probe;
    const uint32_t handle = bench.add(std::make_unique<GainEffect>(&probe), {0.5f});
    REQUIRE(bench.chain({handle}) == TEMBRA_OK);
    const auto tone = sine(220.0);
    bench.run(2 * kRampFrames, 96, tone);

    // Removed and destroyed in one go: the callback has not even seen the new table yet.
    const uint64_t settledWithIt = bench.pool->settledVersion();
    REQUIRE(bench.chain({}) == TEMBRA_OK);
    REQUIRE(bench.pool->destroy(handle) == TEMBRA_OK);
    int blocksHeld = 0;
    int blocksAfter = -1;
    for (int i = 0; i < 12 && !probe.destroyed; ++i) {
        const bool heldBefore = bench.rack.order().count == 1;
        bench.run(96, 96, tone);
        bench.pool->sweep();  // a host call after every block: the earliest moment it could be freed
        if (bench.rack.order().count == 1) {
            ++blocksHeld;
            REQUIRE_FALSE(probe.destroyed);
            // The rack is between two orders: the callback does not call the new table settled.
            REQUIRE(bench.pool->settledVersion() == settledWithIt);
        } else if (heldBefore) {
            // The block in which the fade ended and the rack let go: the callback says so at that block's end, and
            // there are still two blocks to wait from its start.
            blocksAfter = 0;
            REQUIRE_FALSE(probe.destroyed);
            REQUIRE(bench.pool->settledVersion() > settledWithIt);
        } else {
            ++blocksAfter;
        }
    }
    CHECK(blocksHeld == 4);   // 480 frames of fade end inside the fifth block of 96
    CHECK(blocksAfter == 1);  // freed after one whole block that ran without it
    CHECK(probe.destroyed);
}

TEST_CASE("an effect that goes from one rack to another runs in one of them at a time", "[effects][rack]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(48000);
    EffectRack first;
    EffectRack second;
    first.bind(pool.get(), 0, 48000);
    second.bind(pool.get(), 1, 48000);
    Probe probe;
    uint32_t handle = 0;
    const float half = 0.5f;
    REQUIRE(pool->adoptForTest(std::make_unique<GainEffect>(&probe), &half, 1, handle) == TEMBRA_OK);
    const uint32_t slot = EffectPool::slotOf(handle);
    REQUIRE(pool->setRack(0, &handle, 1) == TEMBRA_OK);

    std::vector<float> a(2 * 96);
    std::vector<float> b(2 * 96);
    uint64_t applied = UINT64_MAX;
    int mostCallsInABlock = 0;
    const auto block = [&] {
        const tembra::fx::RackTable& table = pool->beginBlock();
        if (table.version != applied) {
            first.setOrder(table.racks[0]);
            second.setOrder(table.racks[1]);
            applied = table.version;
        }
        first.prepare(24000.0);
        second.prepare(24000.0);
        std::fill(a.begin(), a.end(), 0.5f);
        std::fill(b.begin(), b.end(), 0.5f);
        const int before = probe.processCalls;
        // The second rack is processed first: it must not take the effect while the first still fades it out.
        if (second.sounds()) second.process(b.data(), 96); else second.advance(96);
        if (first.sounds()) first.process(a.data(), 96); else first.advance(96);
        mostCallsInABlock = std::max(mostCallsInABlock, probe.processCalls - before);
        pool->endBlock(0);
    };
    for (int i = 0; i < 10; ++i) block();
    CHECK(a[0] == 0.25f);
    CHECK(b[0] == 0.5f);
    CHECK(pool->slot(slot).owner == 1);

    REQUIRE(pool->setRack(0, nullptr, 0) == TEMBRA_OK);
    REQUIRE(pool->setRack(1, &handle, 1) == TEMBRA_OK);
    for (int i = 0; i < 20; ++i) block();
    CHECK(mostCallsInABlock == 1);
    CHECK(pool->slot(slot).owner == 2);
    CHECK(first.vacant());
    CHECK(a[0] == 0.5f);
    CHECK(b[0] == 0.25f);
    second.clear();
    pool->close();
}

TEST_CASE("racks that exchange their effects in one table each let go of their own and take the other's", "[effects][rack]") {
    // What the session sends after two tracks with effects change places (EffectsEngineSync.pushRacks): both racks
    // emptied, then each given the other's effect, all before the callback's next block, which sees only the last
    // table. Each rack wants an effect the other still holds: neither may wait for the other to adopt first.
    auto pool = std::make_unique<EffectPool>();
    pool->open(48000);
    EffectRack racks[3];
    for (uint32_t target = 0; target < 3; ++target) racks[target].bind(pool.get(), target, 48000);
    Probe probes[3];
    uint32_t handles[3] = {};
    const float gains[3] = {0.5f, 0.25f, 0.125f};
    for (uint32_t i = 0; i < 3; ++i) {
        REQUIRE(pool->adoptForTest(std::make_unique<GainEffect>(&probes[i]), &gains[i], 1, handles[i]) == TEMBRA_OK);
        REQUIRE(pool->setRack(i, &handles[i], 1) == TEMBRA_OK);
    }

    std::vector<float> sound[3] = {std::vector<float>(2 * 96), std::vector<float>(2 * 96), std::vector<float>(2 * 96)};
    uint64_t applied = UINT64_MAX;
    const auto block = [&] {
        const tembra::fx::RackTable& table = pool->beginBlock();
        if (table.version != applied) {
            for (uint32_t target = 0; target < 3; ++target) racks[target].setOrder(table.racks[target]);
            applied = table.version;
        }
        for (EffectRack& rack : racks) rack.prepare(24000.0);
        for (uint32_t target = 0; target < 3; ++target) {
            std::fill(sound[target].begin(), sound[target].end(), 1.0f);
            if (racks[target].sounds()) racks[target].process(sound[target].data(), 96); else racks[target].advance(96);
        }
        pool->endBlock(0);
    };
    const auto chains = [&](std::initializer_list<uint32_t> effectOfTarget) {
        for (uint32_t target = 0; target < 3; ++target) REQUIRE(pool->setRack(target, nullptr, 0) == TEMBRA_OK);
        uint32_t target = 0;
        for (uint32_t effect : effectOfTarget) REQUIRE(pool->setRack(target++, &handles[effect], 1) == TEMBRA_OK);
    };
    for (int i = 0; i < 10; ++i) block();
    REQUIRE(sound[0][0] == 0.5f);
    REQUIRE(sound[1][0] == 0.25f);
    REQUIRE(sound[2][0] == 0.125f);

    SECTION("two racks change places") {
        chains({1, 0, 2});
        for (int i = 0; i < 20; ++i) block();  // 40 ms: twice the 20 ms a change of order takes
        CHECK_FALSE(racks[0].changing());
        CHECK_FALSE(racks[1].changing());
        CHECK(pool->slot(EffectPool::slotOf(handles[1])).owner == 1);
        CHECK(pool->slot(EffectPool::slotOf(handles[0])).owner == 2);
        CHECK(sound[0][0] == 0.25f);
        CHECK(sound[1][0] == 0.5f);
        CHECK(sound[2][0] == 0.125f);
    }
    SECTION("three racks pass their effects round") {
        chains({1, 2, 0});
        for (int i = 0; i < 20; ++i) block();
        for (const EffectRack& rack : racks) CHECK_FALSE(rack.changing());
        CHECK(sound[0][0] == 0.25f);
        CHECK(sound[1][0] == 0.125f);
        CHECK(sound[2][0] == 0.5f);
    }
    // The callback calls the last table settled: nothing it dropped is held any more (EffectPool::sweep waits for this).
    CHECK(pool->settledVersion() == applied);
    for (EffectRack& rack : racks) rack.clear();
    pool->close();
}

TEST_CASE("reset forgets the sound and keeps the rack; clear leaves it holding nothing", "[effects][rack]") {
    RackBench bench;
    Probe probe;
    const uint32_t ring = bench.add(std::make_unique<RingEffect>(&probe, 5.0));
    REQUIRE(bench.chain({ring}) == TEMBRA_OK);
    const auto tone = sine(220.0, 0.5f);
    bench.run(9600, 96, tone);
    CHECK_FALSE(bench.rack.idle());

    bench.rack.reset();  // renderer rules 7 and 8
    CHECK(probe.resets >= 1);
    CHECK(bench.rack.idle());
    CHECK(bench.rack.order().count == 1);
    CHECK(bench.slot(ring).presence.atOne());  // the ramps stand: it is still in the sound
    bench.alwaysProcess = true;
    const int calls = probe.processCalls;
    CHECK(allEqual(bench.run(960, 96, silence), 0.0f));  // nothing of the five-second ring is left
    CHECK(probe.processCalls == calls);
    bench.alwaysProcess = false;

    bench.run(960, 96, tone);
    bench.silenceRack();  // TransportRenderer::silence
    CHECK(bench.rack.vacant());
    CHECK(bench.slot(ring).owner == EffectSlot::kNoOwner);
    // The table still names the effect: the next block takes it again and it fades in from nothing.
    const std::vector<float> again = bench.run(2 * kRampFrames, 96, silence);
    CHECK(allEqual(again, 0.0f));
    CHECK(bench.rack.order().count == 1);
    CHECK(bench.slot(ring).presence.atOne());
}

// --- The callback allocates nothing (contracts/skills-and-audit.md "The callback") --------------------------------------

TEST_CASE("a rack of the engine's five effects under the allocation hook: sound, settings, a new order, the switches and a reset allocate nothing", "[effects][rack][alloc]") {
    // The hook (alloc_hook.h) is armed around everything the callback does for a rack in one render block: the table
    // read, prepare() (apply() and setFramesPerBeat() on the effects), process() (their process() and reset()) and
    // endBlock() (readings()). The host's calls in between allocate as they like. effect_fuzz_test arms the same hook
    // around ten thousand setting changes.
    RackBench bench;
    uint32_t handles[5] = {};
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
        REQUIRE(bench.pool->create(kind, nullptr, 0, handles[kind - 1]) == TEMBRA_OK);
    }
    const uint32_t distortion = handles[0];
    const uint32_t equaliser = handles[1];
    const uint32_t compressor = handles[2];
    const uint32_t reverb = handles[3];
    const uint32_t delay = handles[4];
    REQUIRE(bench.pool->watch(0, compressor) == TEMBRA_OK);

    PinkNoise noise(0xa11, 0.2f);
    std::vector<float> stereo(2 * 256);
    bool finite = true;
    // Forty blocks of every length up to 256 frames, each inside the armed scope.
    const auto sound = [&](uint32_t blocks) {
        for (uint32_t i = 0; i < blocks; ++i) {
            const uint32_t frames = 1 + (i * 37) % 256;
            noise.fill(stereo.data(), frames);
            {
                const NoAllocation armed;
                bench.block(stereo.data(), frames);
            }
            for (uint32_t s = 0; s < frames * 2; ++s) finite = finite && std::isfinite(stereo[s]);
        }
    };

    const AllocationCount before = AllocationCount::now();
    REQUIRE(bench.chain({distortion, equaliser, compressor, reverb, delay}) == TEMBRA_OK);
    sound(40);
    // Settings: one knob, and a whole set (a preset).
    REQUIRE(bench.pool->setParam(equaliser, tembra::fx::eq::kPerBand + tembra::fx::eq::kGainDb, 6.0f) == TEMBRA_OK);
    const float smallRoom[4] = {0.5f, 5.0f, 0.55f, 0.18f};
    REQUIRE(bench.pool->setParams(reverb, smallRoom, 4) == TEMBRA_OK);
    sound(40);
    // A new order: the delay moves to the front, the equaliser leaves.
    REQUIRE(bench.chain({delay, distortion, compressor, reverb}) == TEMBRA_OK);
    sound(40);
    CHECK(bench.rack.order().count == 4);
    CHECK_FALSE(bench.rack.changing());
    // Back in, an effect's switch, the rack's switch, the tempo.
    REQUIRE(bench.chain({delay, distortion, equaliser, compressor, reverb}) == TEMBRA_OK);
    REQUIRE(bench.pool->setEnabled(delay, false) == TEMBRA_OK);
    sound(40);
    REQUIRE(bench.pool->setEnabled(delay, true) == TEMBRA_OK);
    REQUIRE(bench.pool->setRackEnabled(0, false) == TEMBRA_OK);
    sound(40);
    REQUIRE(bench.pool->setRackEnabled(0, true) == TEMBRA_OK);
    bench.framesPerBeat = 32000.0;
    sound(40);
    // The renderer's reset (rules 7 and 8) is the callback's too.
    {
        const NoAllocation armed;
        bench.rack.reset();
    }
    sound(40);
    const AllocationCount after = AllocationCount::now();

    CHECK(after.allocations == before.allocations);
    CHECK(after.frees == before.frees);
    CHECK(finite);
    CHECK(bench.rack.order().count == 5);
    tembra_effect_levels levels{};
    bench.pool->readLevels(levels);
    CHECK((levels.active_mask & 1u) == 1u);  // the watched compressor sounded and was read
}
