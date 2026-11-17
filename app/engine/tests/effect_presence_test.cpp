// The presence ramp (feature 013, T020; contracts/effect-dsp.md "Presence", "Rack switch"): off, on and the 10 ms ramp of
// each of the five effects add no step, an effect at presence 0 is not processed, and one switched on again starts
// from reset().
//
// The slot-level and rack-level cases use the tests' own effects (test_effects.h), whose sound is known exactly. The
// last case runs the five kinds of the engine through the pool's factory.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

#include "effects/effect_pool.h"
#include "effects/effect_rack.h"
#include "effects/presence.h"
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

// --- The five effects of the engine -------------------------------------------------------------------------------------
//
// T020's "for each of the five effects" case. It runs each kind at its defaults through the pool's factory, so it
// is trivially true while the five classes are the pass-through skeletons of the base commit and becomes the real
// check once the effects are merged (T048-T052): nothing here names an effect's internals.

TEST_CASE("each of the five effects: off, on and the 10 ms presence ramp add no step to a 220 Hz sine", "[effects][presence][five]") {
    const float amplitude = 0.25f;  // -12 dB
    const auto tone = sine(220.0, amplitude);
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
        INFO("kind " << kind);
        RackBench bench;
        uint32_t handle = 0;
        REQUIRE(bench.pool->create(kind, nullptr, 0, handle) == TEMBRA_OK);
        REQUIRE(bench.chain({handle}) == TEMBRA_OK);
        // Racked: the fade in. Then two seconds of the effect's own sound, whose largest step is the measure.
        std::vector<float> out = bench.run(960, 256, tone);
        CHECK(largestStep(out) <= sineStep(220.0, amplitude) + 1e-3f);
        const std::vector<float> steady = bench.run(96000, 256, tone);
        const float own = std::max(largestStep(steady), sineStep(220.0, amplitude));

        float last = steady.back();
        for (const bool enabled : {false, true, false, true}) {
            INFO("switched " << (enabled ? "on" : "off"));
            REQUIRE(bench.pool->setEnabled(handle, enabled) == TEMBRA_OK);
            const uint64_t at = bench.position;
            out = bench.run(24000, 256, tone);
            if (!enabled) {
                // Off: after the 10 ms the sound passes unchanged.
                bool dry = true;
                for (uint32_t i = kRampFrames; i < out.size(); ++i) dry = dry && out[i] == tone(at + i);
                CHECK(dry);
            }
            out.insert(out.begin(), last);
            CHECK(largestStep(out) <= own + 1e-3f);
            last = out.back();
            bool finite = true;
            for (const float sample : out) finite = finite && std::isfinite(sample);
            CHECK(finite);
        }
    }
}
