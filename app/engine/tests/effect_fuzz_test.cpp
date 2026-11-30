// Ten thousand random setting changes (feature 013, T021; FR-055, SC-008): every sample finite and bounded, and no
// allocation inside process() (contracts/skills-and-audit.md "The callback").
//
// The bound and the level. T021 asks for every sample within +-4.0 on pink noise. On noise at full scale that cannot
// hold for correct effects: the settings' ranges allow more gain than 12 dB. A compressor's Make-up goes to +24 dB
// (x 15.8), a delay at its highest Feedback adds its echoes up to twenty times the input's peak when they fall in step
// (1 / (1 - 0.95)), and an equaliser's four bands at +18 dB add up to +72 dB (x 3981). So each effect is fuzzed alone,
// on noise at a level where +-4.0 is a bound a correct effect keeps and a broken one does not:
//
//   Distortion, Compressor, Reverb, Delay: peak 0.2 (-14 dBFS; rms 0.05, -26 dBFS). +-4.0 is then twenty times the
//     noise's peak: exactly the most a delay at 95 % can add up to, 2 dB over the compressor's highest make-up
//     (0.2 x 15.8 = 3.17), and far from a distortion (its curve ends under 1, its Output at x 4) or a reverb (its
//     network loses energy on every pass). Loud enough for the distortion's curve to bend and the compressor to work.
//   Parametric EQ: peak 0.0005 (-66 dBFS). An equaliser is linear, so the level only says what +-4.0 means: a gain of
//     78 dB, 6 dB over the 72 dB its four bands can add up to.
//
// What grows without end passes any of these within a second. That the device's OUTPUT never exceeds full scale,
// whatever the level (SC-008's own words), is the renderer's clamp: the last case drives whole racks through the
// renderer on noise up to eight times full scale.
//
// The allocation hook (alloc_hook.h) is armed around every call that belongs to the audio callback, here and in
// effect_rack_test: the rack's prepare() (the effects' apply() and setFramesPerBeat()), its process() (their process()
// and reset()) and the pool's endBlock() (their readings()).
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <limits>
#include <memory>
#include <thread>
#include <vector>

#include "alloc_hook.h"
#include "effects/effect_kinds.h"
#include "effects/effect_pool.h"
#include "real_effects.h"
#include "renderer_harness.h"
#include "tembra_engine.h"
#include "test_effects.h"

using namespace tembra::testfx;
using tembra::fx::EffectPool;

namespace {

constexpr uint32_t kRate = 48000;
constexpr float kBound = 4.0f;
constexpr float kNoisePeak = 0.2f;      // -14 dBFS
constexpr float kEqNoisePeak = 0.0005f; // -66 dBFS

float noisePeakFor(uint32_t kind) { return kind == TEMBRA_EFFECT_EQ ? kEqNoisePeak : kNoisePeak; }

/** True for a setting that is a choice: it travels as a whole number. */
bool isChoice(uint32_t kind, uint32_t index) {
    using namespace tembra::fx;
    switch (kind) {
        case TEMBRA_EFFECT_DISTORTION: return index == distortion::kCharacter;
        case TEMBRA_EFFECT_EQ: {
            const uint32_t n = index % eq::kPerBand;
            return n == eq::kOn || n == eq::kType || n == eq::kSlope;
        }
        case TEMBRA_EFFECT_DELAY: return index == delay::kSync || index == delay::kPingPong;
        default: return false;
    }
}

/**
 * A random value for setting [index] of [kind]: a choice anywhere in its list; a continuous setting anywhere from a
 * tenth of its travel under its range to a tenth over it, so that one value in six lies outside and is clamped to an
 * end (the ends are where the sound is loudest and the filters nearest their limits). A range of more than a decade
 * (hertz, milliseconds) is covered evenly along its logarithm.
 */
float randomValue(uint32_t kind, uint32_t index, Dice& dice) {
    const tembra::fx::ParamRange range = tembra::fx::paramRange(kind, index);
    if (isChoice(kind, index)) return static_cast<float>(dice.below(static_cast<uint32_t>(range.max) + 1));
    const float travel = dice.between(-0.1f, 1.1f);
    if (range.min > 0.0f && range.max / range.min >= 10.0f) return range.min * std::pow(range.max / range.min, travel);
    return range.min + travel * (range.max - range.min);
}

/** The largest absolute sample of [stereo]; infinity when one of them is not finite. */
float largestOf(const float* stereo, uint32_t frames) {
    float largest = 0.0f;
    for (uint32_t i = 0; i < frames * 2; ++i) {
        if (!std::isfinite(stereo[i])) return std::numeric_limits<float>::infinity();
        largest = std::max(largest, std::fabs(stereo[i]));
    }
    return largest;
}

}  // namespace

TEST_CASE("the allocation hook counts what the armed thread allocates and frees, and nothing else", "[effects][alloc]") {
    const AllocationCount before = AllocationCount::now();
    auto unarmed = std::make_unique<std::vector<float>>(1024);
    CHECK(AllocationCount::now() == before);  // not armed: Catch2 and the tests allocate as they like

    // Another thread allocates while this one is armed: that is not this thread's.
    std::atomic<bool> go{false};
    std::atomic<bool> done{false};
    std::thread other([&go, &done] {
        while (!go.load()) std::this_thread::yield();
        auto theirs = std::make_unique<std::vector<float>>(4096);
        (*theirs)[0] = 1.0f;
        theirs.reset();
        done.store(true);
    });
    int* raw = nullptr;
    {
        const NoAllocation armed;
        go.store(true);
        while (!done.load()) std::this_thread::yield();
        raw = new int(7);
        {
            const NoAllocation nested;
            delete raw;
        }
    }
    other.join();
    const AllocationCount after = AllocationCount::now();
    CHECK(after.allocations == before.allocations + 1);
    CHECK(after.frees == before.frees + 1);
    unarmed.reset();
    CHECK(AllocationCount::now() == after);
}

TEST_CASE("each of the five effects allocates nothing in apply, setFramesPerBeat, process, reset and readings", "[effects][alloc]") {
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
        INFO(nameOf(kind));
        std::unique_ptr<tembra::fx::Effect> effect = makeReal(kind);
        effect->prepare(kRate);  // the one place an effect allocates: on a host thread

        // The settings at their defaults, at the low end of every range and at the high end.
        std::array<std::array<float, tembra::fx::kMaxParams>, 3> sets{};
        for (uint32_t i = 0; i < tembra::fx::paramCount(kind); ++i) {
            const tembra::fx::ParamRange range = tembra::fx::paramRange(kind, i);
            sets[0][i] = range.fallback;
            sets[1][i] = range.min;
            sets[2][i] = range.max;
        }
        PinkNoise noise(0xa110c + kind, kNoisePeak);
        std::vector<float> stereo(static_cast<size_t>(tembra::fx::kMaxBlockFrames) * 2);
        noise.fill(stereo.data(), tembra::fx::kMaxBlockFrames);
        float reduction = 0.0f;
        float input = 0.0f;
        double ring = 0.0;

        const AllocationCount before = AllocationCount::now();
        {
            const NoAllocation armed;
            for (const auto& values : sets) {
                effect->apply(values.data());
                effect->setFramesPerBeat(24000.0);
                // Every size of block a renderer may cut: one frame, around a control period, a device's, the largest.
                for (const uint32_t frames : {1u, 31u, 32u, 33u, 256u, 1000u, tembra::fx::kMaxBlockFrames}) effect->process(stereo.data(), frames);
                effect->setFramesPerBeat(72000.0);  // 40 BPM
                effect->process(stereo.data(), 512);
                effect->readings(reduction, input);
                ring += effect->ringSeconds();
                effect->reset();
                effect->process(stereo.data(), 512);
            }
        }
        const AllocationCount after = AllocationCount::now();
        CHECK(after.allocations == before.allocations);
        CHECK(after.frees == before.frees);
        CHECK(ring > 0.0);
        CHECK(allFinite(stereo));
    }
}

TEST_CASE("ten thousand random setting changes across the five effects on pink noise: every sample finite and within 4.0, and not one allocation", "[effects][fuzz]") {
    // Each effect in a rack of its own, so that the bound is the effect's and the calls are the callback's.
    struct Unit {
        std::unique_ptr<RackBench> bench;
        std::unique_ptr<PinkNoise> noise;
        uint32_t handle = 0;
        bool on = true;
        float largest = 0.0f;
        uint32_t changes = 0;
    };
    std::array<Unit, 5> units;
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
        Unit& unit = units[kind - 1];
        unit.bench = std::make_unique<RackBench>();
        unit.noise = std::make_unique<PinkNoise>(0xf022 + kind, noisePeakFor(kind));
        REQUIRE(unit.bench->pool->create(kind, nullptr, 0, unit.handle) == TEMBRA_OK);
        REQUIRE(unit.bench->chain({unit.handle}) == TEMBRA_OK);
        REQUIRE(unit.bench->pool->watch(0, unit.handle) == TEMBRA_OK);  // readings() once per block
    }

    Dice dice(0x5c008);
    std::vector<float> stereo(2 * 256);
    uint64_t frames = 0;
    uint32_t refused = 0;
    const AllocationCount before = AllocationCount::now();
    for (uint32_t change = 0; change < 10000; ++change) {
        const uint32_t kind = TEMBRA_EFFECT_DISTORTION + dice.below(5);
        Unit& unit = units[kind - 1];
        EffectPool& pool = *unit.bench->pool;
        const uint32_t count = tembra::fx::paramCount(kind);
        const uint32_t what = dice.below(100);
        int32_t result = TEMBRA_OK;
        if (what < 85) {
            // One setting, as a knob or a chip sends it.
            const uint32_t index = dice.below(count);
            result = pool.setParam(unit.handle, index, randomValue(kind, index, dice));
        } else if (what < 96) {
            // A whole set, as a preset sends it.
            float values[tembra::fx::kMaxParams];
            for (uint32_t i = 0; i < count; ++i) values[i] = randomValue(kind, i, dice);
            result = pool.setParams(unit.handle, values, count);
        } else if (what < 98) {
            // The effect's switch: its 10 ms out, a reset, and its 10 ms in.
            unit.on = !unit.on;
            result = pool.setEnabled(unit.handle, unit.on);
        } else {
            // The tempo, which a delay in time follows: 40 to 240 BPM.
            unit.bench->framesPerBeat = static_cast<double>(kRate) * 60.0 / static_cast<double>(dice.between(40.0f, 240.0f));
        }
        if (result != TEMBRA_OK) ++refused;
        ++unit.changes;

        // Then some sound through every one of them, in a block of any length from one frame to a device's 256.
        const uint32_t n = 1 + dice.below(256);
        for (Unit& each : units) {
            each.noise->fill(stereo.data(), n);
            {
                const NoAllocation armed;
                each.bench->block(stereo.data(), n);
            }
            each.largest = std::max(each.largest, largestOf(stereo.data(), n));
        }
        frames += n;
    }
    const AllocationCount after = AllocationCount::now();

    CHECK(refused == 0);  // every value was a number: clamped, never refused
    CHECK(after.allocations == before.allocations);
    CHECK(after.frees == before.frees);
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
        const Unit& unit = units[kind - 1];
        INFO(nameOf(kind) << ": " << unit.changes << " changes, noise peak " << noisePeakFor(kind) << ", largest sample " << unit.largest);
        CHECK(std::isfinite(unit.largest));
        CHECK(unit.largest <= kBound);
        CHECK(unit.largest > 0.0f);
        CHECK(unit.changes > 1500);
    }
    WARN("fuzz, 10000 changes over " << static_cast<double>(frames) / kRate << " s of pink noise per effect; the largest sample (bound 4.0): Distortion "
         << units[0].largest << ", Parametric EQ " << units[1].largest << " (noise at " << kEqNoisePeak << "), Compressor " << units[2].largest
         << ", Reverb " << units[3].largest << ", Delay " << units[4].largest << " (noise at " << kNoisePeak << ")");
}

TEST_CASE("each effect held at the loudest end of its settings stays within 4.0 on pink noise", "[effects][fuzz]") {
    // The random walk above rarely rests on an extreme for long. Here each effect is given its loudest settings and
    // twelve seconds to build up to them (a reverb of 10 s needs them).
    using namespace tembra::fx;
    struct Loud {
        uint32_t kind;
        const char* what;
        std::vector<float> values;
        /** False for the one case that is held to leaving QUIETER than it came in (the compressor's, below). */
        bool louder = true;
    };
    std::vector<Loud> cases;
    for (const uint32_t character : {distortion::kTube, distortion::kTape, distortion::kClip}) {
        for (const float drive : {0.05f, 0.25f, 1.0f}) {
            cases.push_back({TEMBRA_EFFECT_DISTORTION, "all wet, Tone open, Output +12 dB", {static_cast<float>(character), drive, 20000.0f, 1.0f, 12.0f}});
        }
    }
    // Four bands on one place, each +18 dB: low shelves over the whole range, wide bells, the narrowest bells.
    const auto fourBands = [](uint32_t type, float hz, float width) {
        std::vector<float> values;
        for (uint32_t band = 0; band < eq::kBands; ++band) {
            const float one[eq::kPerBand] = {1.0f, static_cast<float>(type), hz, 18.0f, width, 0.0f};
            values.insert(values.end(), one, one + eq::kPerBand);
        }
        return values;
    };
    cases.push_back({TEMBRA_EFFECT_EQ, "four low shelves at 20 kHz, +18 dB each", fourBands(eq::kLowShelf, 20000.0f, 1.0f)});
    cases.push_back({TEMBRA_EFFECT_EQ, "four high shelves at 20 Hz, +18 dB each", fourBands(eq::kHighShelf, 20.0f, 1.0f)});
    cases.push_back({TEMBRA_EFFECT_EQ, "four bells at 1 kHz, Q 0.3, +18 dB each", fourBands(eq::kBell, 1000.0f, 0.3f)});
    cases.push_back({TEMBRA_EFFECT_EQ, "four bells at 100 Hz, Q 12, +18 dB each", fourBands(eq::kBell, 100.0f, 12.0f)});
    cases.push_back({TEMBRA_EFFECT_COMPRESSOR, "never reducing, Make-up +24 dB", {0.0f, 1.0f, 10.0f, 150.0f, 0.0f, 24.0f}});
    // Until T173 (2026-11-24) this was a loud case: the detector smoothed every frame's reduction, and with the slowest
    // attack beside the fastest release it never came near the curve, so the noise left at most of its make-up gain.
    // The detector now follows the peaks before the attack smooths them: the reduction is there whatever the attack,
    // and the noise leaves quieter than it came in. Kept, and held to that.
    cases.push_back({TEMBRA_EFFECT_COMPRESSOR, "the slowest attack over the deepest reduction, Make-up +24 dB", {-60.0f, 20.0f, 200.0f, 10.0f, 0.0f, 24.0f}, false});
    cases.push_back({TEMBRA_EFFECT_REVERB, "Decay 10 s, no damping, all wet", {10.0f, 0.0f, 0.0f, 1.0f}});
    cases.push_back({TEMBRA_EFFECT_REVERB, "Decay 10 s, Pre-delay 200 ms, all wet", {10.0f, 200.0f, 0.0f, 1.0f}});
    cases.push_back({TEMBRA_EFFECT_DELAY, "1 ms at 95 %, no damping, all wet", {0.0f, 1.0f, 1.0f, 0.95f, 0.0f, 0.0f, 1.0f}});
    cases.push_back({TEMBRA_EFFECT_DELAY, "110 ms at 95 %, no damping, all wet", {0.0f, 110.0f, 1.0f, 0.95f, 0.0f, 0.0f, 1.0f}});
    cases.push_back({TEMBRA_EFFECT_DELAY, "110 ms at 95 %, ping-pong, all wet", {0.0f, 110.0f, 1.0f, 0.95f, 0.0f, 1.0f, 1.0f}});

    float largestPerKind[6] = {};
    const char* loudest[6] = {};
    std::vector<float> stereo(2 * 4096);
    for (const Loud& loud : cases) {
        INFO(nameOf(loud.kind) << ": " << loud.what);
        RackBench bench;
        uint32_t handle = 0;
        REQUIRE(bench.pool->create(loud.kind, loud.values.data(), static_cast<uint32_t>(loud.values.size()), handle) == TEMBRA_OK);
        REQUIRE(bench.chain({handle}) == TEMBRA_OK);
        PinkNoise noise(0x10ad + loud.kind, noisePeakFor(loud.kind));
        float largest = 0.0f;
        for (uint32_t done = 0; done < 12 * kRate; done += 4096) {
            noise.fill(stereo.data(), 4096);
            bench.block(stereo.data(), 4096);
            largest = std::max(largest, largestOf(stereo.data(), 4096));
        }
        CAPTURE(largest);
        CHECK(std::isfinite(largest));
        CHECK(largest <= kBound);
        if (loud.louder) {
            CHECK(largest > noisePeakFor(loud.kind));  // and it is loud: more than what went in
        } else {
            CHECK(largest > 0.0f);
            CHECK(largest < noisePeakFor(loud.kind));
        }
        if (largest > largestPerKind[loud.kind]) {
            largestPerKind[loud.kind] = largest;
            loudest[loud.kind] = loud.what;
        }
    }
    WARN("the loudest settings held for 12 s of pink noise, the largest sample (bound 4.0): Distortion " << largestPerKind[1] << " (" << loudest[1]
         << "); Parametric EQ " << largestPerKind[2] << " (" << loudest[2] << ", noise at " << kEqNoisePeak << "); Compressor " << largestPerKind[3] << " ("
         << loudest[3] << "); Reverb " << largestPerKind[4] << " (" << loudest[4] << "); Delay " << largestPerKind[5] << " (" << loudest[5] << ")");
}

// --- Through the renderer: the output (SC-008's own words) ---------------------------------------------------------------

TEST_CASE("through the renderer no output sample exceeds full scale or is not a number, whatever the settings and the level", "[effects][fuzz][renderer]") {
    using tembra::harness::Harness;
    using tembra::harness::kLongSource;
    // A table of noise the sources read by frame (a source is asked for any frame, in any order).
    std::vector<float> table(1 << 16);
    {
        PinkNoise noise(0x7ab1e, 1.0f);
        for (float& sample : table) sample = noise.next();
    }
    // Noise far under full scale, at full scale and at eight times full scale (a float file may hold that).
    for (const float level : {0.05f, 1.0f, 8.0f}) {
        INFO("source level " << level);
        auto pool = std::make_unique<EffectPool>();
        pool->open(kRate);
        {
            Harness h;
            h.renderer().setEffects(pool.get());
            const auto source = [&table, level](int64_t frame, uint32_t channel) {
                return level * table[static_cast<size_t>(frame + 7919 * channel) & (table.size() - 1)];
            };
            tembra::ClipSource* mono = h.addSource(kLongSource, source);
            tembra::ClipSource* stereoSource = h.addSource(kLongSource, source, 2);
            h.arrange({{0, mono, 0.0, 0, kLongSource}, {1, stereoSource, 0.0, 0, kLongSource}});
            REQUIRE(h.renderer().mixParams().setTrack(0, 1.0f, -0.4f, true));
            REQUIRE(h.renderer().mixParams().setTrack(1, 1.0f, 0.4f, true));

            // One of each effect on both tracks and on the master: fifteen, three racks deep.
            std::vector<uint32_t> handles;
            std::vector<uint32_t> kinds;
            for (const uint32_t target : {0u, 1u, static_cast<uint32_t>(TEMBRA_RACK_MASTER_INDEX)}) {
                uint32_t chain[5];
                for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
                    REQUIRE(pool->create(kind, nullptr, 0, chain[kind - 1]) == TEMBRA_OK);
                    handles.push_back(chain[kind - 1]);
                    kinds.push_back(kind);
                }
                REQUIRE(pool->setRack(target, chain, 5) == TEMBRA_OK);
            }
            h.render(2048, 256);
            h.play();

            Dice dice(0x0c1a + static_cast<uint64_t>(level * 100.0f));
            float largest = 0.0f;
            bool finite = true;
            for (uint32_t change = 0; change < 700; ++change) {
                const uint32_t which = dice.below(static_cast<uint32_t>(handles.size()));
                const uint32_t kind = kinds[which];
                if (dice.below(10) == 0) {
                    float values[tembra::fx::kMaxParams];
                    for (uint32_t i = 0; i < tembra::fx::paramCount(kind); ++i) values[i] = randomValue(kind, i, dice);
                    REQUIRE(pool->setParams(handles[which], values, tembra::fx::paramCount(kind)) == TEMBRA_OK);
                } else {
                    const uint32_t index = dice.below(tembra::fx::paramCount(kind));
                    REQUIRE(pool->setParam(handles[which], index, randomValue(kind, index, dice)) == TEMBRA_OK);
                }
                const uint32_t frames = 64 + dice.below(449);
                const uint32_t block = 64 + dice.below(449);
                const std::vector<float> out = h.renderStereo(frames, block);
                for (const float sample : out) {
                    finite = finite && std::isfinite(sample);
                    largest = std::max(largest, std::fabs(sample));
                }
            }
            CAPTURE(largest);
            CHECK(finite);
            CHECK(largest <= 1.0f);  // full scale, exactly: the master's clamp is after every rack
            CHECK(largest > 0.0f);

            // So that the bound is not an idle one, the loudest the master's rack can be, on the plain tracks: its
            // distortion at Output +12 dB, its compressor at Make-up +24 dB and never reducing, the rest passing. What
            // the rack hands on is far over full scale at every source level; what leaves is full scale.
            const uint32_t clipsBefore = h.renderer().masterClips();
            REQUIRE(pool->setRackEnabled(0, false) == TEMBRA_OK);
            REQUIRE(pool->setRackEnabled(1, false) == TEMBRA_OK);
            const uint32_t* master = &handles[10];  // distortion, equaliser, compressor, reverb, delay
            const float loudDistortion[5] = {0.0f, 0.35f, 20000.0f, 1.0f, 12.0f};
            const float loudCompressor[6] = {0.0f, 1.0f, 10.0f, 150.0f, 0.0f, 24.0f};
            const std::vector<float> flat = defaultsOf(TEMBRA_EFFECT_EQ);
            REQUIRE(pool->setParams(master[0], loudDistortion, 5) == TEMBRA_OK);
            REQUIRE(pool->setParams(master[1], flat.data(), static_cast<uint32_t>(flat.size())) == TEMBRA_OK);
            REQUIRE(pool->setParams(master[2], loudCompressor, 6) == TEMBRA_OK);
            REQUIRE(pool->setParam(master[3], tembra::fx::reverb::kMix, 0.0f) == TEMBRA_OK);
            REQUIRE(pool->setParam(master[4], tembra::fx::delay::kMix, 0.0f) == TEMBRA_OK);
            const std::vector<float> loudest = h.renderStereo(24000, 256);
            CHECK(allFinite(loudest));
            CHECK(peakOf(loudest) == 1.0f);
            CHECK(h.renderer().masterClips() > clipsBefore);

            // Nothing inside went to a value that is not a number: the guard never had to replace a block.
            CHECK(h.renderer().brokenOutput() == 0);
            h.renderer().silence();
        }
        pool->close();
    }
}
