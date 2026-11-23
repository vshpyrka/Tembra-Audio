// The presence ramp (feature 013, T020; contracts/effect-dsp.md "Presence", "Rack switch"): off, on and the 10 ms ramp of
// each of the five effects add no step, an effect at presence 0 is not processed, and one switched on again starts
// from reset().
//
// The slot-level and rack-level cases use the tests' own effects (test_effects.h), whose sound is known exactly. The
// last two run the engine's own five effects.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

#include "effects/effect_pool.h"
#include "effects/effect_rack.h"
#include "effects/presence.h"
#include "real_effects.h"
#include "tembra_engine.h"
#include "test_effects.h"

using namespace tembra::testfx;
using tembra::fx::EffectPool;
using tembra::fx::Presence;

namespace {

constexpr uint32_t kRampFrames = 480;  // 10 ms at 48 kHz

/** The largest step of a sine of [hz] at [amplitude]: its slope at the zero crossing. */
float sineStep(double hz, float amplitude) { return amplitude * 2.0f * static_cast<float>(std::sin(3.14159265358979323846 * hz / 48000.0)); }

bool allEqual(const std::vector<float>& samples, float value) {
    return std::all_of(samples.begin(), samples.end(), [value](float sample) { return sample == value; });
}

}  // namespace

TEST_CASE("the presence ramp crosses in 10 ms, turns around without a jump and counts its own frames", "[effects][presence]") {
    Presence presence(48000.0, 0.0f);
    CHECK(presence.atZero());
    CHECK(presence.framesToTarget() == 0);
    presence.setTarget(1.0f);
    CHECK_FALSE(presence.atZero());  // on its way in: no longer skipped
    const uint32_t frames = presence.framesToTarget();
    CHECK(frames == kRampFrames);  // counted in whole frames: exactly 10 ms, whatever a float step would round to
    float last = 0.0f;
    for (uint32_t i = 0; i + 1 < frames; ++i) {
        const float value = presence.next();
        REQUIRE(value > last);
        REQUIRE(value < 1.0f);
        last = value;
    }
    CHECK(presence.next() == 1.0f);  // the frame the count named
    CHECK(presence.atOne());

    // Turned around a quarter of the way down, it comes back in a quarter of the time.
    presence.setTarget(0.0f);
    for (uint32_t i = 0; i < kRampFrames / 4; ++i) presence.next();
    const float turning = presence.value();
    presence.setTarget(1.0f);
    CHECK(std::fabs(presence.next() - turning) <= 1.0f / kRampFrames + 1e-6f);
    CHECK(presence.framesToTarget() <= kRampFrames / 4 + 1);

    // advance() moves the same distance without producing the frames.
    presence.snap(1.0f);
    presence.setTarget(0.0f);
    presence.advance(kRampFrames / 2);
    CHECK(std::fabs(presence.value() - 0.5f) < 1e-3f);
    presence.advance(4096);
    CHECK(presence.atZero());
}

TEST_CASE("an effect's switch fades it out and in over 10 ms without a step", "[effects][presence]") {
    const float amplitude = 1.0f;
    const auto tone = sine(220.0, amplitude);
    for (const uint32_t blockFrames : {64u, 256u, 4096u}) {
        INFO("block " << blockFrames);
        RackBench bench;
        const uint32_t quarter = bench.add(std::make_unique<GainEffect>(), {0.25f});
        REQUIRE(bench.chain({quarter}) == TEMBRA_OK);
        const std::vector<float> on = bench.run(8192, blockFrames, tone);
        REQUIRE(on.back() == 0.25f * tone(8191));

        REQUIRE(bench.pool->setEnabled(quarter, false) == TEMBRA_OK);
        uint64_t at = bench.position;
        std::vector<float> out = bench.run(8192, blockFrames, tone);
        bool dry = true;
        for (uint32_t i = kRampFrames; i < out.size(); ++i) dry = dry && out[i] == tone(at + i);
        CHECK(dry);                                       // off: the sound passes unchanged, bit for bit
        CHECK(out[kRampFrames / 2] != tone(at + kRampFrames / 2));  // after a fade, not a switch
        CHECK(std::fabs(out[kRampFrames / 2] - 0.625f * tone(at + kRampFrames / 2)) < 2e-3f);  // half way between 0.25 and 1
        out.insert(out.begin(), on.back());
        CHECK(largestStep(out) <= sineStep(220.0, amplitude) + 1e-3f);

        REQUIRE(bench.pool->setEnabled(quarter, true) == TEMBRA_OK);
        const float lastDry = out.back();
        at = bench.position;
        out = bench.run(8192, blockFrames, tone);
        bool wet = true;
        for (uint32_t i = kRampFrames; i < out.size(); ++i) wet = wet && out[i] == 0.25f * tone(at + i);
        CHECK(wet);
        out.insert(out.begin(), lastDry);
        CHECK(largestStep(out) <= sineStep(220.0, amplitude) + 1e-3f);
    }
}

TEST_CASE("at presence 0 an effect's process is not called", "[effects][presence]") {
    RackBench bench;
    Probe probe;
    const uint32_t counted = bench.add(std::make_unique<ProbedEffect>(&probe));
    REQUIRE(bench.chain({counted}) == TEMBRA_OK);
    const auto tone = sine(220.0);
    bench.run(2 * kRampFrames, 96, tone);
    REQUIRE(probe.processCalls > 0);
    const uint64_t framesOn = probe.frames;
    CHECK(framesOn == 2 * kRampFrames);  // every frame went through it while it was on

    REQUIRE(bench.pool->setEnabled(counted, false) == TEMBRA_OK);
    bench.run(kRampFrames, 96, tone);  // the fade: still processed, blended away
    CHECK(probe.frames == framesOn + kRampFrames);
    CHECK(bench.slot(counted).presence.atZero());
    const int calls = probe.processCalls;
    bench.alwaysProcess = true;
    bench.run(48000, 96, tone);
    CHECK(probe.processCalls == calls);  // a second of sound and not one call
    CHECK(probe.frames == framesOn + kRampFrames);

    REQUIRE(bench.pool->setEnabled(counted, true) == TEMBRA_OK);
    bench.run(96, 96, tone);
    CHECK(probe.processCalls == calls + 1);
}

TEST_CASE("an effect switched on after being off starts from reset with nothing from before", "[effects][presence]") {
    // A ring of five seconds would carry its memory across the pause if it were only skipped.
    const auto tone = sine(220.0, 0.5f);
    RackBench bench;
    Probe probe;
    const uint32_t ring = bench.add(std::make_unique<RingEffect>(&probe, 5.0));
    REQUIRE(bench.chain({ring}) == TEMBRA_OK);
    bench.run(24000, 96, tone);
    const int resetsWhileOn = probe.resets;

    REQUIRE(bench.pool->setEnabled(ring, false) == TEMBRA_OK);
    bench.run(kRampFrames, 96, tone);
    CHECK(probe.resets == resetsWhileOn + 1);  // reset on the frame its presence reached zero
    bench.run(4800, 96, tone);
    CHECK(probe.resets == resetsWhileOn + 1);  // once: a skipped effect stays clean

    // Switched on into silence: not a sample of the old ring.
    REQUIRE(bench.pool->setEnabled(ring, true) == TEMBRA_OK);
    CHECK(allEqual(bench.run(2 * kRampFrames, 96, silence), 0.0f));

    // And what it then does with new sound is what an effect that never sounded before does with it.
    RackBench fresh;
    const uint32_t freshRing = fresh.add(std::make_unique<RingEffect>(nullptr, 5.0));
    REQUIRE(fresh.chain({freshRing}) == TEMBRA_OK);
    fresh.run(2 * kRampFrames, 96, silence);
    const auto late = [&tone](uint64_t n) { return tone(n % 4800); };
    bench.position = 0;
    fresh.position = 0;
    CHECK(bench.run(9600, 96, late) == fresh.run(9600, 96, late));
}

TEST_CASE("the rack's switch behaves as an effect's: a 10 ms fade without a step, no call while off, a clean start", "[effects][presence][rack]") {
    const float amplitude = 1.0f;
    const auto tone = sine(220.0, amplitude);
    for (const uint32_t blockFrames : {64u, 256u, 4096u}) {
        INFO("block " << blockFrames);
        RackBench bench;
        Probe gainProbe;
        Probe ringProbe;
        const uint32_t quarter = bench.add(std::make_unique<GainEffect>(&gainProbe), {0.25f});
        const uint32_t ring = bench.add(std::make_unique<RingEffect>(&ringProbe, 5.0));
        REQUIRE(bench.chain({quarter, ring}) == TEMBRA_OK);
        const std::vector<float> on = bench.run(16384, blockFrames, tone);
        const int ringResets = ringProbe.resets;

        REQUIRE(bench.pool->setRackEnabled(0, false) == TEMBRA_OK);
        uint64_t at = bench.position;
        std::vector<float> out = bench.run(8192, blockFrames, tone);
        bool dry = true;
        for (uint32_t i = kRampFrames; i < out.size(); ++i) dry = dry && out[i] == tone(at + i);
        CHECK(dry);
        out.insert(out.begin(), on.back());
        CHECK(largestStep(out) <= sineStep(220.0, amplitude) + 1e-3f);
        CHECK(ringProbe.resets == ringResets + 1);  // every effect of the rack was reset when the rack reached zero
        CHECK(bench.slot(quarter).presence.atOne());  // and none of their own switches was touched
        CHECK(bench.pool->params(EffectPool::slotOf(quarter)).isEnabled());

        // Off: no call, whatever passes.
        const int gainCalls = gainProbe.processCalls;
        const int ringCalls = ringProbe.processCalls;
        bench.alwaysProcess = true;
        bench.run(8192, blockFrames, tone);
        CHECK(gainProbe.processCalls == gainCalls);
        CHECK(ringProbe.processCalls == ringCalls);
        bench.alwaysProcess = false;

        // On again into silence: nothing of the five-second ring; then the fade back without a step.
        REQUIRE(bench.pool->setRackEnabled(0, true) == TEMBRA_OK);
        CHECK(allEqual(bench.run(8192, blockFrames, silence), 0.0f));
        REQUIRE(bench.pool->setRackEnabled(0, false) == TEMBRA_OK);
        bench.run(8192, blockFrames, tone);
        const float lastDry = tone(bench.position - 1);
        REQUIRE(bench.pool->setRackEnabled(0, true) == TEMBRA_OK);
        out = bench.run(8192, blockFrames, tone);
        out.insert(out.begin(), lastDry);
        CHECK(largestStep(out) <= sineStep(220.0, amplitude) + 1e-3f);
        CHECK(gainProbe.processCalls > gainCalls);
    }
}

// --- Coming in while sound passes (FR-051) ------------------------------------------------------------------------------
//
// An effect whose lines hold the sound and that starts from reset() in the middle of one must not hear it begin in
// the middle of a wave: the blend would hide what the effect makes of the jump for 10 ms, and an echo would give it
// back later at full presence. The rack therefore fades what such an effect hears while it first comes in and divides
// its output by the same (effect_rack.cpp, "Coming in"; Effect::holdsSound). The engine's own delay showed it in the
// five-effect case below: 0.07 of full scale in one sample, one echo after its switch, where the tone's own largest
// step is 0.007.

TEST_CASE("an effect that comes in while sound passes hears the sound come in with it: its first echo is a fade, not a jump", "[effects][presence]") {
    // A steady level shows it plainly. One echo, 2400 frames late at half the level: 0.75 once the echo sounds.
    const auto steady = [](uint64_t) { return 0.5f; };
    const uint32_t late = 2400;
    for (const int how : {0, 1, 2}) {
        INFO((how == 0 ? "the effect's switch" : how == 1 ? "racked while the sound passes" : "the rack's switch"));
        RackBench bench;
        const uint32_t echo = bench.add(std::make_unique<EchoEffect>(late, 0.5f));
        if (how == 1) {
            bench.run(4800, 96, steady);  // the sound passes an empty rack
            REQUIRE(bench.chain({echo}) == TEMBRA_OK);
        } else {
            REQUIRE(bench.chain({echo}) == TEMBRA_OK);
            CHECK(bench.run(9600, 96, steady).back() == 0.75f);
            if (how == 0) {
                REQUIRE(bench.pool->setEnabled(echo, false) == TEMBRA_OK);
            } else {
                REQUIRE(bench.pool->setRackEnabled(0, false) == TEMBRA_OK);
            }
            CHECK(bench.run(4800, 96, steady).back() == 0.5f);
            if (how == 0) {
                REQUIRE(bench.pool->setEnabled(echo, true) == TEMBRA_OK);
            } else {
                REQUIRE(bench.pool->setRackEnabled(0, true) == TEMBRA_OK);
            }
        }
        std::vector<float> out = bench.run(9600, 96, steady);
        // The 10 ms of the blend: the plain sound goes as the effect's sound of the incoming one arrives. Nothing moves.
        for (uint32_t i = 0; i < late; ++i) {
            if (std::fabs(out[i] - 0.5f) > 1e-6f) FAIL("frame " << i << " holds " << out[i]);
        }
        // One echo later: what the effect heard in those 10 ms comes back as it went in, a fade of 480 frames.
        CHECK(std::fabs(out[late + kRampFrames / 2 - 1] - 0.625f) < 1e-6f);
        CHECK(out[late + kRampFrames - 1] == 0.75f);
        CHECK(out.back() == 0.75f);
        out.insert(out.begin(), 0.5f);
        CHECK(largestStep(out) <= 0.25f / kRampFrames + 1e-6f);
    }
}

TEST_CASE("an effect without lines hears the whole sound while it comes in: the contract's blend and nothing else", "[effects][presence]") {
    // Only an effect whose lines hold the sound is given it faded in. Squaring is not linear in the level, so it
    // would show a faded input at once: half way in, (0.5 x 0.5) squared is not 0.5 squared. What leaves is the
    // contract's line between the plain sound and the effect's, out = in + p x (fx(in) - in), also when the switch is
    // turned around on its way.
    const auto steady = [](uint64_t) { return 0.5f; };
    RackBench bench;
    const uint32_t square = bench.add(std::make_unique<ShapeEffect>(squared));
    REQUIRE(bench.chain({square}) == TEMBRA_OK);
    CHECK(bench.run(4800, 96, steady).back() == 0.25f);
    REQUIRE(bench.pool->setEnabled(square, false) == TEMBRA_OK);
    std::vector<float> all = bench.run(4800, 96, steady);
    CHECK(all.back() == 0.5f);
    const auto append = [&all](const std::vector<float>& part) { all.insert(all.end(), part.begin(), part.end()); };

    REQUIRE(bench.pool->setEnabled(square, true) == TEMBRA_OK);
    append(bench.run(192, 96, steady));  // 4 ms in: p = 0.4
    CHECK(std::fabs(all.back() - (0.5f - 0.4f * 0.25f)) < 1e-6f);
    REQUIRE(bench.pool->setEnabled(square, false) == TEMBRA_OK);
    append(bench.run(96, 96, steady));  // 2 ms back out: p = 0.2
    CHECK(std::fabs(all.back() - (0.5f - 0.2f * 0.25f)) < 1e-6f);
    REQUIRE(bench.pool->setEnabled(square, true) == TEMBRA_OK);
    append(bench.run(960, 96, steady));  // and in again, all the way
    CHECK(all.back() == 0.25f);
    CHECK(largestStep(all) <= 0.25f / kRampFrames + 1e-6f);
}

TEST_CASE("a switch turned around on its way in never jumps for an effect with lines, now or one echo later", "[effects][presence]") {
    // The echo's line holds what it was given: the sound up to four tenths, held there while the switch went back,
    // and on to the whole. Its output is divided by the same, so nothing jumps while the ramps turn, and the echo of
    // those milliseconds comes back 2 400 frames later as it went in.
    const auto steady = [](uint64_t) { return 0.5f; };
    const uint32_t late = 2400;
    RackBench bench;
    const uint32_t echo = bench.add(std::make_unique<EchoEffect>(late, 0.5f));
    bench.run(4800, 96, steady);
    REQUIRE(bench.chain({echo}) == TEMBRA_OK);
    std::vector<float> all = bench.run(192, 96, steady);  // 4 ms in: p = 0.4
    const auto append = [&all](const std::vector<float>& part) { all.insert(all.end(), part.begin(), part.end()); };
    REQUIRE(bench.pool->setEnabled(echo, false) == TEMBRA_OK);
    append(bench.run(96, 96, steady));  // 2 ms back out: p = 0.2
    REQUIRE(bench.pool->setEnabled(echo, true) == TEMBRA_OK);
    append(bench.run(9600, 96, steady));  // in again, all the way, and past the echo of all of it
    // Until the first echo the effect's sound is the plain sound: nothing moves at all.
    for (uint32_t i = 0; i < late; ++i) {
        if (std::fabs(all[i] - 0.5f) > 1e-6f) FAIL("frame " << i << " holds " << all[i]);
    }
    // The echo of the way in: up to four tenths in 192 frames, held for 192 more (the way back and up again to where
    // it had been), then on to the whole.
    CHECK(std::fabs(all[late + 191] - (0.5f + 0.25f * 0.4f)) < 1e-6f);
    CHECK(std::fabs(all[late + 300] - (0.5f + 0.25f * 0.4f)) < 1e-6f);
    CHECK(std::fabs(all[late + 383] - (0.5f + 0.25f * 0.4f)) < 1e-6f);
    CHECK(all[late + 96 + 96 + 96 + 96 + 288 - 1] == 0.75f);
    CHECK(all.back() == 0.75f);
    all.insert(all.begin(), 0.5f);
    CHECK(largestStep(all) <= 0.25f / kRampFrames + 1e-6f);
}

// --- The five effects of the engine -------------------------------------------------------------------------------------
//
// T020's "for each of the five effects" cases, on the engine's own effects behind a counting wrapper
// (real_effects.h). Each kind runs at settings that are plainly heard on the tone: the defaults would leave the
// equaliser flat (it passes its input bit for bit, so its switch would prove nothing) and the delay's echoes half a
// second apart and in phase with the tone.
//
// The bound. The task's first wording, "no sample step above the sine's own largest step plus 1e-3", cannot hold for a
// correct effect: an effect changes the sound, and its own steady output steps further than the plain tone does (the
// distortion's zero crossing is 1.16 times as steep at the default Drive, an equaliser's bell of +9 dB makes it 2.8
// times as steep). What FR-051 asks is that the switch itself adds nothing: no step beyond what the two sounds it
// passes between already contain, the effect's own steady output and the plain input, plus 1e-3 (the blend's own
// slope: a difference of half of full scale crossed in 480 frames).

namespace {

/** [kind] at settings whose sound differs plainly from a 220 Hz tone at -12 dB. */
std::vector<float> heard(uint32_t kind) {
    using namespace tembra::fx;
    std::vector<float> values = defaultsOf(kind);
    switch (kind) {
        case TEMBRA_EFFECT_EQ:
            // A low cut under the tone and a bell of +9 dB on it.
            values[eq::kType] = static_cast<float>(eq::kLowCut);
            values[eq::kFrequencyHz] = 120.0f;
            values[eq::kPerBand + eq::kFrequencyHz] = 220.0f;
            values[eq::kPerBand + eq::kGainDb] = 9.0f;
            break;
        case TEMBRA_EFFECT_COMPRESSOR:
            // 18 dB under the tone's peak: 13.5 dB of reduction. No make-up: a compressor that starts from reset()
            // passes its attack time at its make-up gain, louder than both sounds the switch passes between. That is
            // its attack on a sound it has just met, not a step of the ramp, and it would only widen the bound here.
            values[compressor::kThresholdDb] = -30.0f;
            break;
        case TEMBRA_EFFECT_REVERB:
            values[reverb::kDecaySeconds] = 0.6f;
            values[reverb::kMix] = 0.5f;
            break;
        case TEMBRA_EFFECT_DELAY:
            // Free, 113 ms: the echoes come back out of phase with the tone, the first one inside every run below.
            values[delay::kSync] = 0.0f;
            values[delay::kTimeMs] = 113.0f;
            values[delay::kFeedback] = 0.5f;
            values[delay::kMix] = 0.5f;
            break;
        default: break;  // the distortion's defaults: Tube at Drive 35 %
    }
    return values;
}

/** One of the engine's effects of [kind] at [values] in [bench]'s pool, counted by [probe]; the handle. */
uint32_t addReal(RackBench& bench, uint32_t kind, const std::vector<float>& values, Probe* probe) {
    uint32_t handle = 0;
    REQUIRE(bench.pool->adoptForTest(std::make_unique<WatchedEffect>(kind, probe), values.data(), static_cast<uint32_t>(values.size()), handle) == TEMBRA_OK);
    return handle;
}

}  // namespace

TEST_CASE("each of the five effects: off, on and the 10 ms presence ramp add no step beyond the effect's own sound and the plain tone", "[effects][presence][five]") {
    const float amplitude = 0.25f;  // -12 dB
    const auto tone = sine(220.0, amplitude);
    const float dryStep = sineStep(220.0, amplitude);
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
        INFO(nameOf(kind));
        RackBench bench;
        Probe probe;
        const uint32_t handle = addReal(bench, kind, heard(kind), &probe);
        REQUIRE(bench.chain({handle}) == TEMBRA_OK);
        // Racked as the tone begins: the fade in and three seconds for rings and echoes to reach their level, then one
        // second of the effect's own steady sound, whose largest step is the measure with the plain tone's.
        const std::vector<float> entry = bench.run(144000, 256, tone);
        const std::vector<float> steady = bench.run(48000, 256, tone);
        const float ownStep = largestStep(steady);
        const float bound = std::max(ownStep, dryStep) + 1e-3f;
        CAPTURE(ownStep, dryStep, bound);
        CHECK(largestStep(entry) <= bound);
        CHECK(peakOf(steady) > 0.0f);
        // The effect is heard: its steady sound is not the tone.
        float apart = 0.0f;
        for (uint32_t i = 0; i < steady.size(); ++i) apart = std::max(apart, std::fabs(steady[i] - tone(144000 + i)));
        CHECK(apart > 0.02f);

        // Off, on, off, on, each run of another length so that the switches fall on different places of the tone, and
        // each long enough for a first echo (113 ms) and a ring's beginning to arrive with the effect fully in.
        float last = steady.back();
        const uint32_t lengths[4] = {19219, 18137, 20011, 17431};
        uint32_t run = 0;
        for (const bool enabled : {false, true, false, true}) {
            INFO("switched " << (enabled ? "on" : "off") << ", run " << run);
            const int resets = probe.resets;
            REQUIRE(bench.pool->setEnabled(handle, enabled) == TEMBRA_OK);
            const uint64_t at = bench.position;
            std::vector<float> out = bench.run(kRampFrames, 256, tone);
            // The ramp is 10 ms, whatever the effect: then it is wholly out or wholly in.
            CHECK(bench.slot(handle).presence.atZero() == !enabled);
            CHECK(bench.slot(handle).presence.atOne() == enabled);
            const int calls = probe.processCalls;
            const std::vector<float> rest = bench.run(lengths[run++] - kRampFrames, 256, tone);
            out.insert(out.end(), rest.begin(), rest.end());
            if (!enabled) {
                // Off: after the 10 ms the tone passes bit for bit (the distortion's 11 frames of lateness gone with
                // it), the effect was reset on the frame its presence reached zero, and it is not called again.
                bool dry = true;
                for (uint32_t i = kRampFrames; i < out.size(); ++i) dry = dry && out[i] == tone(at + i);
                CHECK(dry);
                CHECK(probe.resets == resets + 1);
                CHECK(probe.processCalls == calls);
            } else {
                CHECK(probe.processCalls > calls);
                CHECK(probe.resets == resets);
            }
            CHECK(allFinite(out));
            out.insert(out.begin(), last);
            CHECK(largestStep(out) <= bound);
            last = out.back();
        }
    }
}

TEST_CASE("each of the five effects, switched on after being off, starts from reset with no ring or echo from before", "[effects][presence][five]") {
    const auto tone = sine(220.0, 0.25f);
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
        INFO(nameOf(kind));
        RackBench bench;
        Probe probe;
        const std::vector<float> values = heard(kind);
        const uint32_t handle = addReal(bench, kind, values, &probe);
        REQUIRE(bench.chain({handle}) == TEMBRA_OK);
        bench.run(48000, 96, tone);  // a second of sound: the reverb rings, the delay's lines hold four echoes
        const double ring = bench.slot(handle).effect->ringSeconds();
        REQUIRE(ring < 2.0);

        REQUIRE(bench.pool->setEnabled(handle, false) == TEMBRA_OK);
        const int resets = probe.resets;
        bench.run(kRampFrames, 96, tone);
        CHECK(probe.resets == resets + 1);
        // A quarter of a second of sound passes while it is off: it hears none of it.
        const int calls = probe.processCalls;
        bench.run(12000, 96, tone);
        CHECK(probe.processCalls == calls);
        CHECK(probe.resets == resets + 1);

        // Switched on into silence, for its whole ring and a second more: not a sample of the old ring, of the old
        // echoes, or of what passed while it was off. (An effect that holds nothing is not even called for silence.)
        REQUIRE(bench.pool->setEnabled(handle, true) == TEMBRA_OK);
        const uint32_t quiet = static_cast<uint32_t>((ring + 1.0) * 48000.0);
        CHECK(allEqual(bench.run(quiet, 96, silence), 0.0f));
        CHECK(allEqual(bench.right, 0.0f));
        CHECK(probe.processCalls == calls);

        // And what it then does with new sound is, bit for bit, what an effect that never sounded before does with it.
        RackBench fresh;
        Probe freshProbe;
        const uint32_t freshHandle = addReal(fresh, kind, values, &freshProbe);
        REQUIRE(fresh.chain({freshHandle}) == TEMBRA_OK);
        fresh.run(2 * kRampFrames, 96, silence);
        bench.position = 0;
        fresh.position = 0;
        const std::vector<float> again = bench.run(24000, 96, tone);
        const std::vector<float> againRight = bench.right;
        const std::vector<float> first = fresh.run(24000, 96, tone);
        CHECK(again == first);
        CHECK(againRight == fresh.right);
        CHECK(peakOf(again) > 0.05f);
        CHECK(probe.processCalls > calls);
    }
}
