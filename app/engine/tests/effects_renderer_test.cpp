// The renderer's effect rules (feature 013; contracts/engine-c-abi-v9.md "Renderer rules"), driven through the
// harness of transport_renderer_test. The first case is the guard every later change to the renderer is held to: a
// project without effects renders bit for bit as revision 8 did (T008). Its checksums were recorded from the
// untouched renderer on 2026-11-17, before any effect code existed, and must never be re-recorded to make a change
// pass.
//
// The cases after it (T026, T128) prove the nine rules with the tests' own effects (test_effects.h), whose sound is
// known exactly, put into an EffectPool the renderer is given as the engine core gives it one. The last section runs
// the engine's own five effects through the same rules and holds the reference chain's level, REFERENCE_CHAIN_RMS_DB.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <functional>
#include <initializer_list>
#include <limits>
#include <memory>
#include <vector>

#include "effects/effect_pool.h"
#include "mixer/mix_record.h"
#include "real_effects.h"
#include "renderer_harness.h"
#include "test_effects.h"

using namespace tembra::harness;

namespace {

/** FNV-1a over the bytes of the rendered floats: any changed bit of any sample changes it. */
uint64_t checksum(const std::vector<float>& samples) {
    uint64_t hash = 1469598103934665603ull;
    for (const float sample : samples) {
        uint32_t bits = 0;
        std::memcpy(&bits, &sample, sizeof(bits));
        for (int shift = 0; shift < 32; shift += 8) {
            hash ^= (bits >> shift) & 0xffu;
            hash *= 1099511628211ull;
        }
    }
    return hash;
}

/** A stereo source whose two sides differ: a sawtooth per channel within +-0.25, from whole-number arithmetic. */
tembra::FakeDecoder::Sample stereoSaw() {
    return [](int64_t frame, uint32_t channel) {
        const int64_t period = 2001;
        const int64_t phase = (frame * static_cast<int64_t>(channel + 3)) % period;
        return static_cast<float>(phase - 1000) * 2.5e-4f;
    };
}

/**
 * Two seconds of an arrangement without effects that touches everything the effects' rules will sit beside: three
 * tracks (a mono one left of centre, a stereo one right of centre, a mono one hard right) at different gains, a master
 * gain, clips that start and end inside blocks, one pause with its release and a resume, and one seek during playback.
 */
std::vector<float> renderReference(uint32_t block) {
    Harness h;
    tembra::ClipSource* guitar = h.addSource(kLongSource, offsetRamp(0.05f));
    tembra::ClipSource* keys = h.addSource(kLongSource, stereoSaw(), 2);
    tembra::ClipSource* voice = h.addSource(kLongSource, offsetRamp(0.1f));
    h.arrange({{0, guitar, 0.0, 0, 96000}, {1, keys, 0.5, 4410, 60000}, {2, voice, 1.25, 0, 48000}}, 3);
    REQUIRE(h.renderer().mixParams().setTrack(0, 0.8f, -0.6f, true));
    REQUIRE(h.renderer().mixParams().setTrack(1, 1.2f, 0.35f, true));
    REQUIRE(h.renderer().mixParams().setTrack(2, 0.5f, 1.0f, true));
    h.renderer().setMaster(0.7f);

    std::vector<float> out;
    const auto append = [&out](const std::vector<float>& part) { out.insert(out.end(), part.begin(), part.end()); };
    h.play();
    append(h.renderStereo(30000, block));
    h.renderer().pause();
    append(h.renderStereo(9600, block));
    h.play();
    append(h.renderStereo(24000, block));
    h.seek(12345);
    append(h.renderStereo(32400, block));
    return out;
}

struct Recorded {
    uint32_t block;
    uint64_t checksum;
};

// Recorded from the renderer of revision 8 (commit 73ccf122, before feature 013 touched it).
constexpr std::array<Recorded, 3> kRevision8{{{96, 0x165295e82f305d37ull}, {256, 0x81e6acae4c9f81a1ull}, {1024, 0x049a027a0b3b39b7ull}}};

}  // namespace

TEST_CASE("a project without effects is bit-exact to revision 8", "[effects][renderer][bitexact]") {
    for (const Recorded& recorded : kRevision8) {
        INFO("block " << recorded.block);
        const std::vector<float> out = renderReference(recorded.block);
        REQUIRE(out.size() == 96000u * 2);
        // The render is not silence and not one flat value: the checksum stands for real sound.
        float low = 0.0f;
        float high = 0.0f;
        for (const float sample : out) {
            low = std::min(low, sample);
            high = std::max(high, sample);
        }
        REQUIRE(high > 0.2f);
        REQUIRE(low < -0.05f);
        CAPTURE(checksum(out));
        REQUIRE(checksum(out) == recorded.checksum);
    }
}

// --- The nine renderer rules with the tests' own effects (T026) -------------------------------------------------------

namespace {

using tembra::fx::EffectPool;
using tembra::fx::EffectSlot;
using tembra::testfx::BrokenEffect;
using tembra::testfx::EchoEffect;
using tembra::testfx::GainEffect;
using tembra::testfx::LateEffect;
using tembra::testfx::MeteredEffect;
using tembra::testfx::Probe;
using tembra::testfx::ProbedEffect;
using tembra::testfx::RingEffect;
using tembra::testfx::ShapeEffect;

constexpr uint32_t kRampFrames = 480;     // the 10 ms of a presence or a strip ramp
constexpr uint32_t kReleaseFrames = 240;  // the 5 ms of the pause release and of the monitor's fade
constexpr float kRoot2 = 1.41421356f;

/** The harness with an effect pool, given to the renderer as the engine core gives it one. */
struct Rig {
    std::unique_ptr<EffectPool> pool = std::make_unique<EffectPool>();
    Harness h;
    uint64_t inputFed = 0;

    Rig() {
        pool->open(kRate);
        h.renderer().setEffects(pool.get());
    }
    ~Rig() {
        h.renderer().silence();  // the racks drop their effects before the pool frees them, as when a transport closes
        pool->close();
    }

    uint32_t add(std::unique_ptr<tembra::fx::Effect> effect, std::initializer_list<float> params = {}) {
        uint32_t handle = 0;
        REQUIRE(pool->adoptForTest(std::move(effect), params.size() > 0 ? params.begin() : nullptr, static_cast<uint32_t>(params.size()), handle) == TEMBRA_OK);
        return handle;
    }

    void rack(uint32_t target, std::initializer_list<uint32_t> handles) {
        REQUIRE(pool->setRack(target, handles.size() > 0 ? handles.begin() : nullptr, static_cast<uint32_t>(handles.size())) == TEMBRA_OK);
    }

    EffectSlot& slot(uint32_t handle) { return pool->slot(EffectPool::slotOf(handle)); }

    /** Stopped blocks: the fades of new racks settle without a sound (no rack is processed while stopped). */
    void settle() { h.render(2048, 256); }

    /**
     * Like Harness::renderStereo with the device's input beside each block: [input](frame of the input stream) on each
     * of [channels]. Interleaved stereo.
     */
    std::vector<float> renderInput(uint32_t frames, uint32_t block, const std::function<float(uint64_t)>& input, uint32_t channels = 1) {
        std::vector<float> out;
        out.reserve(static_cast<size_t>(frames) * 2);
        std::vector<float> stereo(static_cast<size_t>(block) * 2);
        std::vector<float> in(static_cast<size_t>(block) * channels);
        for (uint32_t done = 0; done < frames;) {
            const uint32_t n = std::min(block, frames - done);
            for (uint32_t i = 0; i < n; ++i) {
                const float value = input(inputFed + i);
                for (uint32_t c = 0; c < channels; ++c) in[i * channels + c] = value;
            }
            tembra::InputBlock device;
            device.interleaved = in.data();
            device.channels = channels;
            device.frames = n;
            h.renderer().render(stereo.data(), n, device);
            inputFed += n;
            out.insert(out.end(), stereo.begin(), stereo.begin() + static_cast<ptrdiff_t>(n) * 2);
            h.streamer().serviceOnce();
            done += n;
        }
        return out;
    }
};

/** One side of an interleaved stereo render. */
std::vector<float> side(const std::vector<float>& stereo, size_t which) {
    std::vector<float> out;
    out.reserve(stereo.size() / 2);
    for (size_t i = which; i < stereo.size(); i += 2) out.push_back(stereo[i]);
    return out;
}

bool allZero(const std::vector<float>& samples, size_t from = 0) {
    for (size_t i = from; i < samples.size(); ++i) {
        if (samples[i] != 0.0f) return false;
    }
    return true;
}

float largestDifference(const std::vector<float>& a, const std::vector<float>& b) {
    REQUIRE(a.size() == b.size());
    float worst = 0.0f;
    for (size_t i = 0; i < a.size(); ++i) worst = std::max(worst, std::fabs(a[i] - b[i]));
    return worst;
}

float quietInput(uint64_t) { return 0.0f; }

/** A 220 Hz tone at a quarter of full scale as the device's input. */
float toneInput(uint64_t frame) { return 0.25f * static_cast<float>(std::sin(2.0 * 3.14159265358979323846 * 220.0 * static_cast<double>(frame) / 48000.0)); }

/** A source that is silent but for one sample of 1.0 at [frame]. */
tembra::FakeDecoder::Sample clickAt(int64_t frame) {
    return [frame](int64_t at, uint32_t) { return at == frame ? 1.0f : 0.0f; };
}

/** The reference arrangement of the bit-exact case, with whatever [prepare] does to the rig before it plays. */
std::vector<float> renderReferenceWith(uint32_t block, const std::function<void(Rig&)>& prepare) {
    Rig rig;
    Harness& h = rig.h;
    tembra::ClipSource* guitar = h.addSource(kLongSource, offsetRamp(0.05f));
    tembra::ClipSource* keys = h.addSource(kLongSource, stereoSaw(), 2);
    tembra::ClipSource* voice = h.addSource(kLongSource, offsetRamp(0.1f));
    h.arrange({{0, guitar, 0.0, 0, 96000}, {1, keys, 0.5, 4410, 60000}, {2, voice, 1.25, 0, 48000}}, 3);
    REQUIRE(h.renderer().mixParams().setTrack(0, 0.8f, -0.6f, true));
    REQUIRE(h.renderer().mixParams().setTrack(1, 1.2f, 0.35f, true));
    REQUIRE(h.renderer().mixParams().setTrack(2, 0.5f, 1.0f, true));
    h.renderer().setMaster(0.7f);
    prepare(rig);

    std::vector<float> out;
    const auto append = [&out](const std::vector<float>& part) { out.insert(out.end(), part.begin(), part.end()); };
    h.play();
    append(h.renderStereo(30000, block));
    h.renderer().pause();
    append(h.renderStereo(9600, block));
    h.play();
    append(h.renderStereo(24000, block));
    h.seek(12345);
    append(h.renderStereo(32400, block));
    return out;
}

}  // namespace

TEST_CASE("with a pool and no effect, and with racks that are off, the render is still revision 8 bit for bit", "[effects][renderer][bitexact]") {
    // Rule 1's second sentence, and the first half of FR-056: a rack that is empty, off, or whose effects are all off
    // leaves its track on revision 8's path. The checksums are the first case's.
    struct Setup {
        const char* name;
        std::function<void(Rig&)> prepare;
    };
    Probe probes[8];
    const Setup setups[] = {
        {"a pool, no effect", [](Rig&) {}},
        {"every rack switched off", [&probes](Rig& rig) {
             for (uint32_t target : {0u, 1u, 2u, TEMBRA_RACK_MASTER_INDEX}) REQUIRE(rig.pool->setRackEnabled(target, false) == TEMBRA_OK);
             rig.rack(0, {rig.add(std::make_unique<GainEffect>(&probes[0]), {0.5f}), rig.add(std::make_unique<RingEffect>(&probes[1], 1.0))});
             rig.rack(1, {rig.add(std::make_unique<GainEffect>(&probes[2]), {0.5f})});
             rig.rack(2, {rig.add(std::make_unique<ShapeEffect>(tembra::testfx::squared, &probes[3]))});
             rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<GainEffect>(&probes[4]), {0.25f})});
         }},
        {"every effect switched off", [&probes](Rig& rig) {
             const uint32_t a = rig.add(std::make_unique<GainEffect>(&probes[5]), {0.5f});
             const uint32_t b = rig.add(std::make_unique<RingEffect>(&probes[6], 1.0));
             const uint32_t m = rig.add(std::make_unique<GainEffect>(&probes[7]), {0.25f});
             for (uint32_t handle : {a, b, m}) REQUIRE(rig.pool->setEnabled(handle, false) == TEMBRA_OK);
             rig.rack(0, {a});
             rig.rack(1, {b});
             rig.rack(TEMBRA_RACK_MASTER_INDEX, {m});
         }},
    };
    for (const Setup& setup : setups) {
        for (const Recorded& recorded : kRevision8) {
            INFO(setup.name << ", block " << recorded.block);
            const std::vector<float> out = renderReferenceWith(recorded.block, setup.prepare);
            REQUIRE(out.size() == 96000u * 2);
            CHECK(checksum(out) == recorded.checksum);
        }
    }
    for (const Probe& probe : probes) CHECK(probe.processCalls == 0);  // and not one of those effects ever ran
}

TEST_CASE("a ring sounds past its clip's end, and the track is no longer processed once its rack is idle", "[effects][renderer]") {
    for (const uint32_t block : kBlocks) {
        INFO("block " << block);
        Rig rig;
        Probe probe;
        tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.5f));
        rig.h.arrange({{0, source, 0.0, 0, 24000}});  // half a second
        rig.rack(0, {rig.add(std::make_unique<RingEffect>(&probe, 0.15))});
        rig.settle();
        CHECK(probe.processCalls == 0);  // stopped: nothing ran
        rig.h.play();
        const std::vector<float> during = rig.h.render(24000, block);
        CHECK(std::fabs(during.back() - 0.5f) < 1e-3f);
        const int callsAtEnd = probe.processCalls;

        // Rule 2: past the clip's end the track is processed with zeros and its ring dies away instead of being cut.
        const std::vector<float> ring = rig.h.render(9600, block);
        CHECK(ring[0] > 0.49f);
        CHECK(ring[100] > 0.4f);
        bool falling = true;
        for (size_t i = 1; i < ring.size(); ++i) falling = falling && ring[i] <= ring[i - 1];
        CHECK(falling);
        CHECK(ring[7200] > 0.0f);
        CHECK(ring[7200] < 0.5f * 1.2e-3f);  // 60 dB down after its 0.15 s
        CHECK(probe.processCalls > callsAtEnd);

        // The idle gate closes 0.15 s + 0.5 s + 20 ms after the end: exact silence, and the track costs nothing.
        rig.h.render(24000, block);
        const int callsIdle = probe.processCalls;
        CHECK(allZero(rig.h.render(48000, block)));
        CHECK(probe.processCalls == callsIdle);
        // Processed: the clip, then zeros for the ring, the half second and the fade, to the edge of a block or two.
        CHECK(probe.frames >= 24000u + 32160u - 2 * block);
        CHECK(probe.frames <= 24000u + 32160u + 2 * block);
        CHECK(rig.h.renderer().record().playing == 1);  // playback went on all the while
    }
}

TEST_CASE("a mono track through a rack keeps its source's pan law: as loud at every pan position as without the rack", "[effects][renderer]") {
    for (const float pan : {-1.0f, -0.6f, 0.0f, 0.5f, 1.0f}) {
        INFO("pan " << pan);
        Rig plain;
        Rig racked;
        Probe probe;
        for (Rig* rig : {&plain, &racked}) {
            tembra::ClipSource* source = rig->h.addSource(kLongSource, offsetRamp(0.05f));
            rig->h.arrange({{0, source, 0.0, 0, kLongSource}});
            REQUIRE(rig->h.renderer().mixParams().setTrack(0, 0.8f, pan, true));
        }
        racked.rack(0, {racked.add(std::make_unique<ProbedEffect>(&probe))});
        plain.settle();
        racked.settle();
        plain.h.play();
        racked.h.play();
        const std::vector<float> without = plain.h.renderStereo(8192, 256);
        const std::vector<float> with = racked.h.renderStereo(8192, 256);
        REQUIRE(probe.frames == 8192);  // the rack was in the sound for every frame
        CHECK(largestDifference(with, without) <= 1e-6f);
        if (pan == -1.0f) {
            // Hard left: the square root of two on the left (the constant-power law of a mono source), nothing on the right.
            CHECK(allZero(side(with, 1)));
            CHECK(std::fabs(with[2 * 8000] - 0.8f * kRoot2 * (0.05f + 8000.0f * 1e-6f)) < 1e-5f);
        }
    }
    // A stereo source keeps the balance law the same way.
    Rig plain;
    Rig racked;
    Probe probe;
    for (Rig* rig : {&plain, &racked}) {
        tembra::ClipSource* source = rig->h.addSource(kLongSource, stereoSaw(), 2);
        rig->h.arrange({{0, source, 0.0, 0, kLongSource}});
        REQUIRE(rig->h.renderer().mixParams().setTrack(0, 1.2f, -0.5f, true));
    }
    racked.rack(0, {racked.add(std::make_unique<ProbedEffect>(&probe))});
    plain.settle();
    racked.settle();
    plain.h.play();
    racked.h.play();
    CHECK(largestDifference(racked.h.renderStereo(8192, 256), plain.h.renderStereo(8192, 256)) <= 1e-6f);
    CHECK(probe.frames == 8192);
}

TEST_CASE("a rack that enters and leaves while its track plays fades in and out, and its effect is freed afterwards", "[effects][renderer]") {
    Rig rig;
    Probe probe;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.h.play();
    std::vector<float> out = rig.h.render(4096, 256);
    CHECK(out.back() == 0.5f);

    // Added while the clip sounds (rule 6): 10 ms from the track's own sound to the effect's.
    const uint32_t half = rig.add(std::make_unique<GainEffect>(&probe), {0.5f});
    rig.rack(0, {half});
    out = rig.h.render(4096, 256);
    CHECK(out[0] < 0.5f);
    CHECK(out[0] > 0.49f);
    CHECK(out[kRampFrames - 2] > 0.25f);
    CHECK(out[kRampFrames] == 0.25f);
    CHECK(tembra::testfx::largestStep(out) <= 0.25f / kRampFrames + 1e-6f);

    // Removed and destroyed at once: it fades out, then the callback lets it go and a later host call frees it.
    rig.rack(0, {});
    REQUIRE(rig.pool->destroy(half) == TEMBRA_OK);
    out = rig.h.render(256, 256);
    rig.pool->sweep();
    CHECK_FALSE(probe.destroyed);  // still fading
    CHECK(out[0] > 0.25f);
    out = rig.h.render(4096, 256);
    CHECK(out[kRampFrames - 256] == 0.5f);
    CHECK(out.back() == 0.5f);
    rig.pool->sweep();
    CHECK(probe.destroyed);
    CHECK(rig.pool->retiredEffects() == 0);
}

TEST_CASE("the master's rack is before the master gain", "[effects][renderer]") {
    // Squaring is not linear, so the order shows: 0.5 x (0.5 squared) with the rack first, (0.5 x 0.5) squared otherwise.
    Rig rig;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<ShapeEffect>(tembra::testfx::squared))});
    rig.h.renderer().setMaster(0.5f);
    rig.settle();
    rig.h.play();
    const std::vector<float> out = rig.h.renderStereo(4096, 256);
    CHECK(std::fabs(out[2 * 4000] - 0.125f) < 1e-6f);
    CHECK(std::fabs(out[2 * 4000 + 1] - 0.125f) < 1e-6f);

    // What the rack is given does not depend on the master gain: an effect that measures its input reads the same.
    for (const float master : {1.0f, 0.25f}) {
        INFO("master " << master);
        Rig measured;
        Probe probe;
        tembra::ClipSource* tone = measured.h.addSource(kLongSource, constant(0.5f));
        measured.h.arrange({{0, tone, 0.0, 0, kLongSource}});
        const uint32_t meter = measured.add(std::make_unique<MeteredEffect>(&probe), {0.0f});
        measured.rack(TEMBRA_RACK_MASTER_INDEX, {meter});
        REQUIRE(measured.pool->watch(0, meter) == TEMBRA_OK);
        measured.h.renderer().setMaster(master);
        measured.settle();
        measured.h.play();
        measured.h.render(4096, 256);
        tembra_effect_levels levels{};
        measured.pool->readLevels(levels);
        CHECK(std::fabs(levels.input_db[0] - (-6.0206f)) < 1e-3f);  // the sum of the tracks, whatever the master volume
    }
}

TEST_CASE("the click is after everything: a rack on the master and the master gain do not touch it", "[effects][renderer][metronome]") {
    const tembra::ClickSet set = impulseSet();
    const tembra::TempoMap tempo = tempoOf(124.0);
    std::vector<std::vector<float>> renders;
    for (const bool withRack : {false, true}) {
        INFO("rack on the master: " << withRack);
        Rig rig;
        tembra::MetronomeRenderer metronome(kRate);
        metronome.setGrid(fourFour(124.0));
        metronome.setSet(&set);
        rig.h.renderer().setMetronome(&metronome);
        rig.h.renderer().setMetronomeEnabled(true);
        tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.25f));
        rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
        rig.h.renderer().setMaster(0.5f);
        Probe probe;
        if (withRack) rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<LateEffect>(7, &probe))});
        rig.settle();
        rig.h.play();
        const std::vector<float> left = rig.h.render(static_cast<uint32_t>(tempo.beatsToFrame(4.0)) + 4096, 256);
        if (withRack) CHECK(probe.frames == left.size());  // the delay worked on every frame of the bus
        // Beats 1 to 3: a click of 0.3 on the bus's steady 0.125, on the beat's own frame and at its own level.
        for (int beat = 1; beat <= 3; ++beat) {
            const int64_t frame = tempo.beatsToFrame(static_cast<double>(beat));
            int64_t found = -1;
            for (int64_t i = frame - 2; i <= frame + 2; ++i) {
                if (left[static_cast<size_t>(i)] > 0.2f) found = i;
            }
            REQUIRE(found >= 0);
            CHECK(std::llabs(found - frame) <= 1);
            CHECK(left[static_cast<size_t>(found)] == 0.125f + 0.3f);  // not delayed by the rack, not halved by the master
            CHECK(left[static_cast<size_t>(found) + 7] == 0.125f);     // and no second click seven frames later
        }
        renders.push_back(left);
        rig.h.renderer().setMetronome(nullptr);
    }
    // Past the first frames (the master ramp, the delay filling up) the two renders are the same bit for bit.
    bool same = true;
    for (size_t i = 1024; i < renders[0].size(); ++i) same = same && renders[0][i] == renders[1][i];
    CHECK(same);
}

TEST_CASE("no rack is processed while stopped, and play continues a ring where it stood", "[effects][renderer]") {
    Rig rig;
    Probe probe;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.rack(0, {rig.add(std::make_unique<RingEffect>(&probe, 5.0))});
    rig.settle();
    rig.h.play();
    const std::vector<float> before = rig.h.render(24000, 256);
    const float last = before.back();
    CHECK(last > 0.2f);  // a slow ring, half way to its level

    // Pause: silent within 10 ms, rings and echoes included (FR-053), and the rack stands still.
    rig.h.renderer().pause();
    const std::vector<float> release = rig.h.render(512, 256);
    CHECK(allZero(release, kReleaseFrames));
    const int calls = probe.processCalls;
    const int resets = probe.resets;
    CHECK(allZero(rig.h.render(48000, 256)));
    CHECK(probe.processCalls == calls);
    CHECK(probe.resets == resets);

    // Play from the same position: the ring goes on as if there had been no pause.
    rig.h.play();
    const std::vector<float> resumed = rig.h.render(4096, 256);
    CHECK(std::fabs(resumed[0] - last) < 5e-3f);  // where it stood (the 5 ms of the release moved it a little)
    CHECK(resumed.back() > last);
    CHECK(probe.resets == resets);
}

TEST_CASE("a seek while stopped resets every rack at the next play; a seek while playing resets none", "[effects][renderer]") {
    Rig rig;
    Probe trackProbe;
    Probe otherProbe;
    Probe masterProbe;
    tembra::ClipSource* a = rig.h.addSource(kLongSource, constant(0.5f));
    tembra::ClipSource* b = rig.h.addSource(kLongSource, constant(0.25f));
    rig.h.arrange({{0, a, 0.0, 0, kLongSource}, {1, b, 0.0, 0, kLongSource}});
    rig.rack(0, {rig.add(std::make_unique<RingEffect>(&trackProbe, 5.0))});
    rig.rack(1, {rig.add(std::make_unique<RingEffect>(&otherProbe, 5.0))});
    rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<RingEffect>(&masterProbe, 5.0))});
    rig.settle();
    rig.h.play();
    std::vector<float> out = rig.h.render(24000, 256);
    const float level = out.back();
    CHECK(level > 0.05f);

    // A seek during playback: the rings die away over the new position, nothing is reset.
    int trackResets = trackProbe.resets;
    int otherResets = otherProbe.resets;
    int masterResets = masterProbe.resets;
    rig.h.seek(96000);
    out = rig.h.render(9600, 256);
    CHECK(trackProbe.resets == trackResets);
    CHECK(otherProbe.resets == otherResets);
    CHECK(masterProbe.resets == masterResets);
    CHECK(out[0] > 0.5f * level);  // the ring is still there on the first frame after the jump
    CHECK(rig.h.renderer().record().frame >= 96000);

    // Paused, the playhead moved, play: nothing of the earlier position is left in any rack.
    rig.h.renderer().pause();
    rig.h.render(1024, 256);
    rig.h.seek(48000);
    rig.h.render(1024, 256);
    CHECK(trackProbe.resets == trackResets);  // not yet: at the next play
    rig.h.play();
    out = rig.h.render(256, 256);
    CHECK(trackProbe.resets == trackResets + 1);
    CHECK(otherProbe.resets == otherResets + 1);
    CHECK(masterProbe.resets == masterResets + 1);
    CHECK(out[0] < 1e-3f);  // the rings start again from nothing
    CHECK(out[0] >= 0.0f);

    // And once only: the next pause and play continue.
    trackResets = trackProbe.resets;
    rig.h.render(24000, 256);
    rig.h.renderer().pause();
    rig.h.render(1024, 256);
    rig.h.play();
    rig.h.render(256, 256);
    CHECK(trackProbe.resets == trackResets);
}

TEST_CASE("silence() resets every rack and leaves it to take the table again", "[effects][renderer]") {
    Rig rig;
    Probe probe;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    const uint32_t ring = rig.add(std::make_unique<RingEffect>(&probe, 5.0));
    rig.rack(0, {ring});
    rig.settle();
    rig.h.play();
    rig.h.render(24000, 256);
    rig.h.renderer().pause();
    rig.h.render(1024, 256);
    const int resets = probe.resets;
    rig.h.renderer().silence();
    CHECK(probe.resets > resets);
    CHECK(rig.slot(ring).owner == EffectSlot::kNoOwner);
    CHECK(rig.h.renderer().brokenOutput() == 0);
    // The pool still names the effect in the rack: the next blocks take the table again and the effect is back.
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.settle();
    CHECK(rig.slot(ring).owner == 1);
    rig.h.play();
    const std::vector<float> out = rig.h.render(256, 256);
    CHECK(out[0] < 1e-3f);  // from a clean ring
    CHECK(probe.processCalls > 0);
}

TEST_CASE("a block that holds a value that is not a number leaves as silence, every rack is reset and it is counted", "[effects][renderer][guard]") {
    for (const uint32_t target : {0u, static_cast<uint32_t>(TEMBRA_RACK_MASTER_INDEX)}) {
        INFO("the broken effect is on target " << target);
        Rig rig;
        Probe ringProbe;
        tembra::ClipSource* a = rig.h.addSource(kLongSource, constant(0.5f));
        tembra::ClipSource* b = rig.h.addSource(kLongSource, constant(0.25f));
        // Track 0's clip starts inside a block (frame 300 at 124 BPM is not a block edge): the block is cut there.
        rig.h.arrange({{0, a, 300.0 / tempoOf(124.0).framesPerBeat(), 0, kLongSource}, {1, b, 0.0, 0, kLongSource}});
        const uint32_t broken = rig.add(std::make_unique<BrokenEffect>(), {0.0f});
        rig.rack(target, {broken});
        rig.rack(1, {rig.add(std::make_unique<RingEffect>(&ringProbe, 5.0))});
        rig.h.renderer().mixParams().setMetering(true);
        rig.settle();
        rig.h.play();
        std::vector<float> out = rig.h.render(4096, 256);
        CHECK(out.back() > 0.5f);  // both tracks sound (track 1 through its slow ring)
        CHECK(rig.h.renderer().brokenOutput() == 0);
        const int resets = ringProbe.resets;

        REQUIRE(rig.pool->setParam(broken, 0, 1.0f) == TEMBRA_OK);
        out = rig.h.render(1024, 256);
        CHECK(allZero(out));  // FR-055: never a value that is not a number at the device
        CHECK(rig.h.renderer().brokenOutput() == 4);  // one per block
        CHECK(ringProbe.resets == resets + 4);        // every rack, the healthy ones too
        const tembra::MixRecord record = rig.h.renderer().mixRecord();
        CHECK(std::isfinite(record.masterPeak[0]));
        CHECK(std::isfinite(record.rms[1][0]));

        REQUIRE(rig.pool->setParam(broken, 0, 0.0f) == TEMBRA_OK);
        out = rig.h.render(4096, 256);
        CHECK(out[0] > 0.4f);  // the sound is back with the next block (track 1's ring starts again from nothing)
        bool finite = true;
        for (const float sample : out) finite = finite && std::isfinite(sample);
        CHECK(finite);
        CHECK(rig.h.renderer().brokenOutput() == 4);
        const tembra::MixRecord after = rig.h.renderer().mixRecord();
        CHECK(std::isfinite(after.masterRms[0]));
        CHECK(after.masterPeak[0] > 0.4f);
    }
}

TEST_CASE("a broken block is silence from its first frame, the stretch before the cut included", "[effects][renderer][guard]") {
    Rig rig;
    tembra::ClipSource* a = rig.h.addSource(kLongSource, constant(0.5f));
    tembra::ClipSource* b = rig.h.addSource(kLongSource, constant(0.25f));
    const int64_t start = 4096 + 100;  // track 0's clip begins 100 frames into the block that starts at 4096
    rig.h.arrange({{0, a, static_cast<double>(start) / tempoOf(124.0).framesPerBeat(), 0, kLongSource}, {1, b, 0.0, 0, kLongSource}});
    rig.rack(0, {rig.add(std::make_unique<BrokenEffect>(), {1.0f})});  // broken as soon as it has something to process
    rig.settle();
    rig.h.play();
    const std::vector<float> before = rig.h.render(4096, 4096);
    CHECK(before.back() == 0.25f);  // track 1 alone: the broken effect's track is silent and its rack idle
    CHECK(rig.h.renderer().brokenOutput() == 0);
    const std::vector<float> cut = rig.h.render(4096, 4096);
    CHECK(allZero(cut));  // the first 100 frames held track 1's sound and nothing broken: they go with the block
    CHECK(rig.h.renderer().brokenOutput() == 1);
}

TEST_CASE("the watched effects' readings are published once per render block, whatever the block is cut into", "[effects][renderer][levels]") {
    Rig rig;
    Probe probe;
    tembra::ClipSource* a = rig.h.addSource(kLongSource, constant(0.5f));
    tembra::ClipSource* b = rig.h.addSource(kLongSource, constant(0.1f));
    // Track 1 holds short clips whose edges cut every block of 1024 into stretches.
    std::vector<ClipSpec> clips{{0, a, 0.0, 0, kLongSource}};
    const double framesPerBeat = tempoOf(124.0).framesPerBeat();
    for (int i = 0; i < 40; ++i) clips.push_back({1, b, (300.0 + 700.0 * i) / framesPerBeat, 0, 350});
    rig.h.arrange(clips);
    const uint32_t metered = rig.add(std::make_unique<MeteredEffect>(&probe), {-3.0f});
    rig.rack(0, {metered});
    REQUIRE(rig.pool->watch(2, metered) == TEMBRA_OK);
    rig.settle();
    tembra_effect_levels levels{};
    rig.pool->readLevels(levels);
    CHECK(levels.block == rig.h.renderer().blocksRendered());  // published while stopped too: the slot is watched
    CHECK(levels.active_mask == 0);                            // but the effect did not sound
    CHECK(levels.input_db[2] == -120.0f);
    CHECK(probe.readingsCalls == 0);

    rig.h.play();
    for (int block = 1; block <= 12; ++block) {
        rig.h.render(1024, 1024);
        rig.pool->readLevels(levels);
        REQUIRE(levels.block == rig.h.renderer().blocksRendered());
        REQUIRE(probe.readingsCalls == block);  // once per render block, not once per stretch
        REQUIRE(levels.active_mask == (1u << 2));
        REQUIRE(levels.reduction_db[2] == -3.0f);
        REQUIRE(std::fabs(levels.input_db[2] - (-6.0206f)) < 1e-3f);  // the block's input peak: the clip's 0.5
        REQUIRE(levels.input_db[0] == 0.0f);                          // an empty slot
    }
    CHECK(probe.processCalls > 12);  // the blocks really were cut

    REQUIRE(rig.pool->watch(2, 0) == TEMBRA_OK);
    rig.h.render(1024, 1024);
    rig.pool->readLevels(levels);
    CHECK(levels.block == rig.h.renderer().blocksRendered());  // the one empty record
    CHECK(levels.active_mask == 0);
    const uint64_t lastPublished = levels.block;
    rig.h.render(2048, 1024);
    rig.pool->readLevels(levels);
    CHECK(levels.block == lastPublished);  // nothing watched: nothing published
    CHECK(probe.readingsCalls == 12);
}

TEST_CASE("the tempo's frames per beat reach the effects each block and follow a tempo change without a call", "[effects][renderer]") {
    Rig rig;
    Probe trackProbe;
    Probe masterProbe;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.rack(0, {rig.add(std::make_unique<ProbedEffect>(&trackProbe))});
    rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<ProbedEffect>(&masterProbe))});
    rig.settle();
    CHECK(trackProbe.framesPerBeat == tempoOf(124.0).framesPerBeat());
    CHECK(trackProbe.tempoCalls == 1);
    CHECK(trackProbe.tempoCallsAtFirstApply == 1);  // before its first settings
    rig.h.play();
    rig.h.render(2048, 256);
    CHECK(trackProbe.tempoCalls == 1);

    rig.h.renderer().setTempo(tempoOf(90.0));  // the project's tempo changes while it plays
    rig.h.render(256, 256);
    CHECK(trackProbe.framesPerBeat == tempoOf(90.0).framesPerBeat());
    CHECK(masterProbe.framesPerBeat == tempoOf(90.0).framesPerBeat());
    CHECK(trackProbe.framesPerBeat > 31999.0);
    CHECK(trackProbe.tempoCalls == 2);
    rig.h.render(2048, 256);
    CHECK(trackProbe.tempoCalls == 2);
}

TEST_CASE("the meters read the level after the racks: a track's after its rack and fader, the master's after its rack and volume", "[effects][renderer][meter]") {
    Rig rig;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.h.renderer().mixParams().setMetering(true);
    rig.settle();
    rig.h.play();
    rig.h.render(8192, 256);
    tembra::MixRecord record = rig.h.renderer().mixRecord();
    CHECK(std::fabs(record.peak[0][0] - 0.5f) < 1e-6f);
    CHECK(std::fabs(record.masterPeak[0] - 0.5f) < 1e-6f);

    // Half on the track: both meters follow (FR-010).
    rig.rack(0, {rig.add(std::make_unique<GainEffect>(), {0.5f})});
    rig.h.render(8192, 256);
    record = rig.h.renderer().mixRecord();
    CHECK(std::fabs(record.peak[0][0] - 0.25f) < 1e-6f);
    CHECK(std::fabs(record.peak[0][1] - 0.25f) < 1e-6f);
    CHECK(std::fabs(record.masterPeak[0] - 0.25f) < 1e-6f);

    // Half again on the master: the track's meter stays, the master's follows its own rack.
    rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<GainEffect>(), {0.5f})});
    rig.h.render(8192, 256);
    record = rig.h.renderer().mixRecord();
    CHECK(std::fabs(record.peak[0][0] - 0.25f) < 1e-6f);
    CHECK(std::fabs(record.masterPeak[0] - 0.125f) < 1e-6f);
    CHECK(std::fabs(record.masterPeak[1] - 0.125f) < 1e-6f);
}

TEST_CASE("a click through a rack arrives exactly its effects' latency after the same click on a plain track (SC-006)", "[effects][renderer][latency]") {
    const int64_t clickFrame = 12000;
    Rig plain;
    tembra::ClipSource* plainSource = plain.h.addSource(kLongSource, clickAt(clickFrame));
    plain.h.arrange({{0, plainSource, 0.0, 0, kLongSource}});
    plain.settle();
    plain.h.play();
    const std::vector<float> reference = plain.h.render(24000, 256);
    REQUIRE(reference[static_cast<size_t>(clickFrame)] == 1.0f);

    // Five effects that pass the sound, one of them late by five frames: what the rack reports is what is heard.
    Rig rig;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, clickAt(clickFrame));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    const uint32_t late = rig.add(std::make_unique<LateEffect>(5));
    const uint32_t chain[5] = {rig.add(std::make_unique<ProbedEffect>()), late, rig.add(std::make_unique<GainEffect>(), {1.0f}),
                               rig.add(std::make_unique<ProbedEffect>()), rig.add(std::make_unique<ProbedEffect>())};
    REQUIRE(rig.pool->setRack(0, chain, 5) == TEMBRA_OK);
    uint32_t latency = 0;
    for (const uint32_t handle : chain) latency += rig.slot(handle).effect->latencyFrames();
    REQUIRE(latency == 5);
    CHECK(latency <= 12);  // FR-052's bound for one of each: under 1 ms at 48 kHz
    rig.settle();
    rig.h.play();
    std::vector<float> out = rig.h.render(24000, 256);
    for (int64_t i = 0; i < 24000; ++i) {
        const float expected = i == clickFrame + latency ? 1.0f : 0.0f;
        if (out[static_cast<size_t>(i)] != expected) FAIL("frame " << i << " holds " << out[static_cast<size_t>(i)]);
    }

    // With the late effect switched off the click is on the plain track's frame.
    REQUIRE(rig.pool->setEnabled(late, false) == TEMBRA_OK);
    rig.h.renderer().pause();
    rig.h.render(2048, 256);
    rig.h.seek(0);
    rig.h.render(256, 256);
    rig.h.play();
    out = rig.h.render(24000, 256);
    CHECK(out == reference);
}

// --- The monitored input: rule 3 and rule 7's exceptions (User Story 6, T128) -------------------------------------------

namespace {

float steadyInput(uint64_t) { return 0.4f; }

}  // namespace

TEST_CASE("the monitored input joins the armed track before its rack: an echo on the track answers it, stopped or playing", "[effects][renderer][monitor]") {
    for (const bool playing : {false, true}) {
        INFO("playing: " << playing);
        Rig rig;
        Probe probe;
        tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.0f));
        rig.h.arrange({{1, source, 0.0, 0, kLongSource}});
        rig.rack(1, {rig.add(std::make_unique<EchoEffect>(4800, 0.5f, &probe))});
        rig.h.arm(1, 0);
        rig.h.renderer().setArmedTrack(1);
        rig.h.renderer().setMonitor(true);
        rig.settle();
        if (playing) rig.h.play();
        // A twentieth of a second of tone at the device's input, then a silent input.
        const auto burst = [](uint64_t frame) { return frame < 2400 ? toneInput(frame) : 0.0f; };
        const std::vector<float> out = rig.renderInput(9600, 256, burst);
        const std::vector<float> left = side(out, 0);
        bool direct = true;
        for (size_t i = 0; i < 2400; ++i) direct = direct && left[i] == burst(i);
        CHECK(direct);
        bool gap = true;
        for (size_t i = 2400; i < 4800; ++i) gap = gap && left[i] == 0.0f;
        CHECK(gap);
        bool echo = true;
        for (size_t i = 4800; i < 7200; ++i) echo = echo && left[i] == 0.5f * burst(i - 4800);
        CHECK(echo);  // the input came back through the track's effect a tenth of a second later
        CHECK(std::fabs(left[4800 + 55]) > 0.05f);
        CHECK(allZero(left, 7200));
        CHECK(side(out, 1) == left);  // a mono input at the centre
        CHECK(probe.processCalls > 0);
        CHECK(rig.h.renderer().record().playing == (playing ? 1u : 0u));
    }
}

TEST_CASE("the monitored input follows the armed track's fader, mute, solo and pan and the master's rack and volume", "[effects][renderer][monitor]") {
    for (const bool playing : {false, true}) {
        INFO("playing: " << playing);
        Rig rig;
        tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.0f));
        rig.h.arrange({{1, source, 0.0, 0, kLongSource}});
        rig.h.arm(1, 0);
        rig.h.renderer().setArmedTrack(1);
        rig.h.renderer().setMonitor(true);
        rig.settle();
        if (playing) rig.h.play();
        const auto heard = [&rig](uint32_t channels = 1) {
            const std::vector<float> out = rig.renderInput(2048, 256, steadyInput, channels);
            return std::array<float, 2>{out[2 * 2000], out[2 * 2000 + 1]};
        };
        tembra::MixParams& mix = rig.h.renderer().mixParams();

        std::array<float, 2> level = heard();
        CHECK(level[0] == 0.4f);
        CHECK(level[1] == 0.4f);

        REQUIRE(mix.setTrack(1, 0.5f, 0.0f, true));  // the fader
        level = heard();
        CHECK(std::fabs(level[0] - 0.2f) < 1e-6f);
        CHECK(std::fabs(level[1] - 0.2f) < 1e-6f);

        REQUIRE(mix.setTrack(1, 0.5f, 0.0f, false));  // muted, or another track soloed
        level = heard();
        CHECK(level[0] == 0.0f);
        CHECK(level[1] == 0.0f);

        REQUIRE(mix.setTrack(1, 1.0f, -1.0f, true));  // hard left: a mono input takes the constant-power law
        level = heard();
        CHECK(std::fabs(level[0] - 0.4f * kRoot2) < 1e-6f);
        CHECK(level[1] == 0.0f);  // the right is silent

        REQUIRE(mix.setTrack(1, 1.0f, 1.0f, true));  // hard right
        level = heard();
        CHECK(level[0] == 0.0f);
        CHECK(std::fabs(level[1] - 0.4f * kRoot2) < 1e-6f);

        // A stereo input: while the track plays a clip the input takes that clip's law (here a mono clip's); alone it
        // takes its own, and a stereo input is balanced: nothing is boosted, the other side goes.
        level = heard(2);
        CHECK(level[0] == 0.0f);
        CHECK(std::fabs(level[1] - (playing ? 0.4f * kRoot2 : 0.4f)) < 1e-6f);
        REQUIRE(mix.setTrack(1, 1.0f, 0.0f, true));
        level = heard();
        CHECK(std::fabs(level[0] - 0.4f) < 1e-6f);

        // The master's rack, then the master volume.
        rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<ShapeEffect>(tembra::testfx::squared))});
        level = heard();
        CHECK(std::fabs(level[0] - 0.16f) < 1e-6f);
        rig.h.renderer().setMaster(0.5f);
        level = heard();
        CHECK(std::fabs(level[0] - 0.08f) < 1e-6f);  // 0.5 x (0.4 squared): the rack before the volume
        CHECK(std::fabs(level[1] - 0.08f) < 1e-6f);
    }
}

TEST_CASE("the take holds the device's input bit for bit, whatever the armed track's and the master's racks do to what is heard", "[effects][renderer][monitor][capture]") {
    Rig rig;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.0f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.rack(0, {rig.add(std::make_unique<EchoEffect>(480, 0.5f)), rig.add(std::make_unique<GainEffect>(), {0.3f})});
    rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<ShapeEffect>(tembra::testfx::negated))});
    tembra::CaptureSource& capture = rig.h.arm(1, 0);
    rig.h.renderer().setArmedTrack(0);
    rig.h.renderer().setMonitor(true);
    rig.settle();
    capture.beginTake();
    rig.h.renderer().requestRecordStart(0, 0);
    const std::vector<float> out = rig.renderInput(4096, 256, toneInput);
    REQUIRE(rig.h.renderer().record().recording == 1);
    const std::vector<float> kept = rig.h.drainCapture();
    REQUIRE(kept.size() == 4096);
    bool plain = true;
    for (size_t i = 0; i < kept.size(); ++i) plain = plain && kept[i] == toneInput(i);
    CHECK(plain);  // FR-054: the input alone, without any effect
    // While what is heard went through both racks: the gain, the inversion and, half a block later, the echo.
    const std::vector<float> left = side(out, 0);
    CHECK(left[100] == -(0.3f * toneInput(100)));
    CHECK(left[1000] == -(0.3f * (toneInput(1000) + 0.5f * toneInput(520))));
}

TEST_CASE("while stopped only the racks working on the monitored input are processed, and each starts from a reset", "[effects][renderer][monitor]") {
    Rig rig;
    Probe otherProbe;
    Probe armedProbe;
    Probe masterProbe;
    tembra::ClipSource* a = rig.h.addSource(kLongSource, constant(0.5f));
    tembra::ClipSource* b = rig.h.addSource(kLongSource, constant(0.25f));
    rig.h.arrange({{0, a, 0.0, 0, kLongSource}, {1, b, 0.0, 0, kLongSource}});
    rig.rack(0, {rig.add(std::make_unique<RingEffect>(&otherProbe, 5.0))});
    rig.rack(1, {rig.add(std::make_unique<RingEffect>(&armedProbe, 5.0))});
    rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<ProbedEffect>(&masterProbe))});
    rig.h.arm(1, 0);
    rig.h.renderer().setArmedTrack(1);
    rig.settle();
    CHECK(otherProbe.processCalls + armedProbe.processCalls + masterProbe.processCalls == 0);

    // Playing without monitoring: every rack works on its clips; the rings are slow and hold their sound.
    rig.h.play();
    rig.renderInput(24000, 256, quietInput);
    CHECK(otherProbe.processCalls > 0);
    CHECK(armedProbe.processCalls > 0);
    CHECK(masterProbe.processCalls > 0);

    // Pause with monitoring on and nothing at the input: the armed track's rack and the master's start working on the
    // input, from a reset, so the clips' rings are silent with everything else (FR-053) and never meet the input.
    rig.h.renderer().setMonitor(true);
    rig.h.renderer().pause();
    const int otherResets = otherProbe.resets;
    const int armedResets = armedProbe.resets;
    const int masterResets = masterProbe.resets;
    std::vector<float> out = rig.renderInput(2048, 256, quietInput);
    CHECK(allZero(side(out, 0), kReleaseFrames));
    CHECK(armedProbe.resets == armedResets + 1);
    CHECK(masterProbe.resets == masterResets + 1);
    CHECK(otherProbe.resets == otherResets);  // the others stand still: play would continue their rings

    // The input sounds: through the armed track's rack and the master's, and through no other.
    const int otherCalls = otherProbe.processCalls;
    const int armedCalls = armedProbe.processCalls;
    const int masterCalls = masterProbe.processCalls;
    out = rig.renderInput(9600, 256, steadyInput);
    CHECK(otherProbe.processCalls == otherCalls);
    CHECK(armedProbe.processCalls > armedCalls);
    CHECK(masterProbe.processCalls > masterCalls);
    const float heard = out[out.size() - 2];
    CHECK(heard > 0.05f);  // the slow ring rising toward the input's 0.4
    CHECK(rig.h.renderer().record().playing == 0);

    // The playhead moves while stopped, then play: every rack is reset but those working on the input, whose ring
    // goes on (they hold nothing from before the jump).
    rig.h.seek(96000);
    out = rig.renderInput(512, 256, steadyInput);
    const float before = out[out.size() - 2];
    const int otherResetsAtPlay = otherProbe.resets;
    const int armedResetsAtPlay = armedProbe.resets;
    const int masterResetsAtPlay = masterProbe.resets;
    rig.h.play();
    out = rig.renderInput(256, 256, steadyInput);
    CHECK(otherProbe.resets == otherResetsAtPlay + 1);
    CHECK(armedProbe.resets == armedResetsAtPlay);
    CHECK(masterProbe.resets == masterResetsAtPlay);
    CHECK(out[0] > 0.99f * before);  // the input's ring was not cleared at play
    CHECK(otherProbe.processCalls > otherCalls);  // and now every track plays again
}

TEST_CASE("when monitoring stops while stopped the racks ring out on silence and then stand still, the master's as long as the track's", "[effects][renderer][monitor]") {
    Rig rig;
    Probe trackProbe;
    Probe masterProbe;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.0f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.rack(0, {rig.add(std::make_unique<RingEffect>(&trackProbe, 0.15))});
    rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<ProbedEffect>(&masterProbe))});
    rig.h.arm(1, 0);
    rig.h.renderer().setArmedTrack(0);
    rig.h.renderer().setMonitor(true);
    rig.settle();
    std::vector<float> out = rig.renderInput(9600, 256, steadyInput);
    CHECK(std::fabs(out[out.size() - 2] - 0.4f) < 1e-3f);
    const int resets = trackProbe.resets;

    // Monitoring off (the device still delivers its input): the input fades in 5 ms and the ring is not cut.
    rig.h.renderer().setMonitor(false);
    out = rig.renderInput(4800, 256, steadyInput);
    std::vector<float> left = side(out, 0);
    CHECK(left[kReleaseFrames + 100] > 0.2f);
    left.insert(left.begin(), 0.4f);
    CHECK(tembra::testfx::largestStep(left) <= 0.4f / kReleaseFrames + 1e-4f);  // no step: it dies away
    CHECK(left.back() > 0.0f);
    CHECK(trackProbe.resets == resets);
    const int trackCallsRinging = trackProbe.processCalls;
    const int masterCallsRinging = masterProbe.processCalls;
    rig.renderInput(9600, 256, steadyInput);  // 0.3 s after: still ringing out on silence
    CHECK(trackProbe.processCalls > trackCallsRinging);
    CHECK(masterProbe.processCalls > masterCallsRinging);  // the master's works as long as the track's does

    // The track's gate closes 0.67 s after the input went, the master's half a second and 20 ms after that. Then both
    // stand still: silence, and not a call.
    rig.renderInput(48000, 256, steadyInput);  // 1.3 s after
    const int trackCalls = trackProbe.processCalls;
    const int masterCalls = masterProbe.processCalls;
    CHECK(allZero(rig.renderInput(9600, 256, steadyInput)));
    CHECK(trackProbe.processCalls == trackCalls);
    CHECK(masterProbe.processCalls == masterCalls);

    // Monitoring on again: the racks start working from a reset and the input fades in.
    rig.h.renderer().setMonitor(true);
    out = rig.renderInput(4800, 256, steadyInput);
    CHECK(trackProbe.resets > resets);
    CHECK(out[0] < 0.01f);
    CHECK(out[out.size() - 2] > 0.35f);
}

TEST_CASE("the 5 ms monitor fade is applied to the input before the track's rack", "[effects][renderer][monitor]") {
    Rig rig;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.0f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.rack(0, {rig.add(std::make_unique<ShapeEffect>(tembra::testfx::squared))});  // not linear: it shows where the fade is
    rig.h.arm(1, 0);
    rig.h.renderer().setArmedTrack(0);
    rig.settle();
    rig.h.renderer().setMonitor(true);
    std::vector<float> left = side(rig.renderInput(1024, 256, steadyInput), 0);
    // Half way through the fade the input is at half its level and its square at a quarter: the fade came first.
    CHECK(std::fabs(left[kReleaseFrames / 2 - 1] - 0.04f) < 2e-3f);
    CHECK(std::fabs(left[kReleaseFrames] - 0.16f) < 1e-6f);
    CHECK(left[0] < 1e-4f);
    CHECK(tembra::testfx::largestStep(left) <= 0.01f);
    CHECK(rig.h.renderer().monitoring());

    rig.h.renderer().setMonitor(false);
    left = side(rig.renderInput(1024, 256, steadyInput), 0);
    CHECK(left[0] > 0.15f);
    CHECK(std::fabs(left[kReleaseFrames / 2 - 1] - 0.04f) < 2e-3f);
    CHECK(allZero(left, kReleaseFrames + 1));
    CHECK(tembra::testfx::largestStep(left) <= 0.01f);
    CHECK_FALSE(rig.h.renderer().monitoring());
}

TEST_CASE("the input takes the law of what its track plays and returns to its own when the clip ends", "[effects][renderer][monitor]") {
    // Rule 3's last sentence: a mono input off-centre on a track whose stereo clip starts or ends changes level by at
    // most 3 dB over the strip's 10 ms ramp.
    Rig rig;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.0f), 2);  // a silent stereo clip
    rig.h.arrange({{0, source, 0.0, 0, 24000}});
    REQUIRE(rig.h.renderer().mixParams().setTrack(0, 1.0f, -1.0f, true));  // hard left
    rig.h.arm(1, 0);
    rig.h.renderer().setArmedTrack(0);
    rig.h.renderer().setMonitor(true);
    rig.settle();
    rig.h.play();
    std::vector<float> left = side(rig.renderInput(24000, 256, steadyInput), 0);
    CHECK(std::fabs(left[20000] - 0.4f) < 1e-6f);  // under the stereo clip: balance, unity on the left
    left = side(rig.renderInput(4096, 256, steadyInput), 0);
    CHECK(std::fabs(left[2000] - 0.4f * kRoot2) < 1e-6f);  // the clip ended: the mono input's own law, 3 dB up
    left.insert(left.begin(), 0.4f);
    CHECK(tembra::testfx::largestStep(left) <= 0.4f * (kRoot2 - 1.0f) / kRampFrames + 1e-6f);  // over 10 ms, no jump
}

// --- Three more of rules 1, 2 and 7 -------------------------------------------------------------------------------------

TEST_CASE("the track of an idle rack is skipped altogether: no strip, no meter, no bus", "[effects][renderer]") {
    // The meter counts its measurements: two a block while the track is worked on (its strip and the master), one
    // once the rack is idle and the track is only advanced.
    Rig rig;
    Probe probe;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, source, 0.0, 0, 4800}});
    rig.rack(0, {rig.add(std::make_unique<RingEffect>(&probe, 0.05))});
    rig.h.renderer().mixParams().setMetering(true);
    rig.settle();
    rig.h.play();
    rig.h.render(4800 + 2400, 240);  // the clip and the start of its ring
    uint64_t measured = rig.h.renderer().meterMeasureCalls();
    rig.h.render(2400, 240);
    CHECK(rig.h.renderer().meterMeasureCalls() - measured == 20);  // ringing out: still a track in the mix
    rig.h.render(33600, 240);  // 0.8 s past the clip's end; the gate closed at 0.05 + 0.5 + 0.02 s
    measured = rig.h.renderer().meterMeasureCalls();
    const int calls = probe.processCalls;
    rig.h.render(2400, 240);
    CHECK(rig.h.renderer().meterMeasureCalls() - measured == 10);  // the master alone
    CHECK(probe.processCalls == calls);
}

TEST_CASE("a track that rings out keeps the law of the clip that ended", "[effects][renderer]") {
    // A mono clip hard left: its ring stays at the constant-power law's level on the left for its whole decay. Were the
    // law forgotten with the clip, the ring would drop by 3 dB over the strip's ramp.
    std::vector<std::vector<float>> lefts;
    std::vector<std::vector<float>> rights;
    for (const float pan : {0.0f, -1.0f}) {
        Rig rig;
        tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.5f));
        rig.h.arrange({{0, source, 0.0, 0, 24000}});
        REQUIRE(rig.h.renderer().mixParams().setTrack(0, 1.0f, pan, true));
        rig.rack(0, {rig.add(std::make_unique<RingEffect>(nullptr, 0.15))});
        rig.settle();
        rig.h.play();
        rig.h.renderStereo(24000, 256);
        const std::vector<float> ring = rig.h.renderStereo(4096, 256);
        lefts.push_back(side(ring, 0));
        rights.push_back(side(ring, 1));
    }
    for (const size_t i : {size_t{0}, size_t{600}, size_t{2000}, size_t{4000}}) {
        INFO("frame " << i << " of the ring");
        CHECK(lefts[0][i] > 0.0f);
        CHECK(std::fabs(lefts[1][i] - kRoot2 * lefts[0][i]) <= 1e-6f);
    }
    CHECK(allZero(rights[1]));
    CHECK(rights[0] == lefts[0]);
}

TEST_CASE("a count-in starts before the playhead: the racks start clean, as after a jump", "[effects][renderer][capture]") {
    Rig rig;
    Probe probe;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.rack(0, {rig.add(std::make_unique<RingEffect>(&probe, 5.0))});
    tembra::CaptureSource& capture = rig.h.arm(1, 0);
    rig.h.renderer().setArmedTrack(1);
    rig.settle();
    rig.h.play();
    rig.renderInput(24000, 256, quietInput);  // the slow ring holds the clip's sound
    rig.h.renderer().pause();
    rig.renderInput(1024, 256, quietInput);
    const int resets = probe.resets;
    const int64_t position = rig.h.renderer().record().frame;

    capture.beginTake();
    rig.h.renderer().requestRecordStart(position, 9600);
    const std::vector<float> countIn = rig.renderInput(4800, 256, quietInput);
    REQUIRE(rig.h.renderer().record().preRoll == 1);
    CHECK(probe.resets == resets + 1);
    CHECK(allZero(countIn));  // nothing of the paused ring sounds under the count-in
}

// --- The rules with the engine's own five effects (T026, the real-DSP cases) ---------------------------------------------
//
// The cases above prove the renderer's rules with effects whose sound is known exactly. These run the engine's own
// effects through the same renderer: made by the pool's factory as the ABI makes them, or behind a counting wrapper
// (real_effects.h) where a case counts calls.

namespace {

using tembra::testfx::allFinite;
using tembra::testfx::defaultsOf;
using tembra::testfx::kReferenceChain;
using tembra::testfx::peakOf;
using tembra::testfx::presetOf;
using tembra::testfx::WatchedEffect;

constexpr double kPi = 3.14159265358979323846;

/** One of the engine's effects of [kind] at [values], made as tembra_effect_create makes it; the handle. */
uint32_t createReal(Rig& rig, uint32_t kind, const std::vector<float>& values) {
    uint32_t handle = 0;
    REQUIRE(rig.pool->create(kind, values.empty() ? nullptr : values.data(), static_cast<uint32_t>(values.size()), handle) == TEMBRA_OK);
    return handle;
}

/** The same behind a wrapper that counts the rack's calls into [probe]. */
uint32_t watchReal(Rig& rig, uint32_t kind, const std::vector<float>& values, Probe* probe) {
    uint32_t handle = 0;
    REQUIRE(rig.pool->adoptForTest(std::make_unique<WatchedEffect>(kind, probe), values.data(), static_cast<uint32_t>(values.size()), handle) == TEMBRA_OK);
    return handle;
}

/** A mono source: a sine of [hz] at peak [amplitude]. */
tembra::FakeDecoder::Sample toneSource(float amplitude, double hz = 220.0) {
    return [amplitude, hz](int64_t frame, uint32_t) {
        return static_cast<float>(static_cast<double>(amplitude) * std::sin(2.0 * kPi * hz * static_cast<double>(frame) / static_cast<double>(kRate)));
    };
}

float toDb(float linear) { return 20.0f * std::log10(linear); }

/** An equaliser whose second band is a bell of [gainDb] at [hz], Q 1; the other three at their defaults (0 dB). */
std::vector<float> bellAt(float hz, float gainDb) {
    using namespace tembra::fx;
    std::vector<float> values = defaultsOf(TEMBRA_EFFECT_EQ);
    values[eq::kPerBand + eq::kFrequencyHz] = hz;
    values[eq::kPerBand + eq::kGainDb] = gainDb;
    return values;
}

}  // namespace

TEST_CASE("a clip's reverb rings past the clip's end, and its track is no longer processed once the rack is idle", "[effects][renderer][real]") {
    for (const uint32_t block : kBlocks) {
        INFO("block " << block);
        Rig rig;
        Probe probe;
        tembra::ClipSource* source = rig.h.addSource(kLongSource, toneSource(0.25f));
        rig.h.arrange({{0, source, 0.0, 0, 24000}});  // half a second
        // Decay 0.4 s, Pre-delay 10 ms, Damping 40 %, Mix 50 %.
        const uint32_t reverb = watchReal(rig, TEMBRA_EFFECT_REVERB, {0.4f, 10.0f, 0.4f, 0.5f}, &probe);
        rig.rack(0, {reverb});
        rig.settle();
        CHECK(probe.processCalls == 0);  // stopped: nothing ran
        rig.h.play();
        const std::vector<float> during = rig.h.renderStereo(24000, block);
        const float loud = peakOf(during);
        REQUIRE(loud > 0.1f);
        CHECK(probe.frames == 24000);
        const double ring = rig.slot(reverb).effect->ringSeconds();
        CHECK(std::fabs(ring - 0.41) < 1e-6);
        const uint32_t ringFrames = static_cast<uint32_t>(ring * kRate);
        const uint32_t holdFrames = ringFrames + 24000;  // the gate's half second

        // Rule 2: past the clip's end the track is processed with zeros and the ring dies away at its own pace.
        const uint32_t untilZero = holdFrames + 960;
        const std::vector<float> tail = rig.h.renderStereo(untilZero + 2 * block, block);
        const std::vector<float> left = side(tail, 0);
        const std::vector<float> right = side(tail, 1);
        CHECK(peakOf(left, 0, 2400) > 0.05f * loud);                // it sounds on: the first twentieth of a second after the end
        CHECK(peakOf(left, 4800, 7200) < peakOf(left, 0, 2400));    // falling
        CHECK(peakOf(left, 4800, 7200) > 0.0f);
        CHECK(peakOf(left, ringFrames, holdFrames - block) <= 3.2e-3f * loud);  // gone by Decay (within SC-003's 15 %)
        CHECK(largestDifference(left, right) > 1e-4f);              // a sound in the middle rings differently on the two sides
        // Then exact silence on both sides, and the track costs nothing.
        bool zeros = true;
        for (size_t i = untilZero; i < left.size(); ++i) zeros = zeros && left[i] == 0.0f && right[i] == 0.0f;
        CHECK(zeros);
        const int calls = probe.processCalls;
        CHECK(allZero(rig.h.renderStereo(48000, block)));
        CHECK(probe.processCalls == calls);
        // Processed: the clip, then zeros for the ring, the half second and the 20 ms fade, to the edge of a block or two.
        CHECK(probe.frames >= 24000u + untilZero - 2 * block);
        CHECK(probe.frames <= 24000u + untilZero + 2 * block);
        CHECK(rig.h.renderer().record().playing == 1);  // playback went on all the while
    }
}

TEST_CASE("a mono track panned hard left with an equaliser at 0 dB equals the same track without it", "[effects][renderer][real]") {
    for (const float pan : {-1.0f, 0.35f}) {
        INFO("pan " << pan);
        Rig plain;
        Rig racked;
        Probe probe;
        for (Rig* rig : {&plain, &racked}) {
            tembra::ClipSource* source = rig->h.addSource(kLongSource, offsetRamp(0.05f));
            rig->h.arrange({{0, source, 0.0, 0, kLongSource}});
            REQUIRE(rig->h.renderer().mixParams().setTrack(0, 0.8f, pan, true));
        }
        // The equaliser of a new card: four bands, every gain at 0 dB.
        racked.rack(0, {watchReal(racked, TEMBRA_EFFECT_EQ, defaultsOf(TEMBRA_EFFECT_EQ), &probe)});
        plain.settle();
        racked.settle();
        plain.h.play();
        racked.h.play();
        const std::vector<float> without = plain.h.renderStereo(8192, 256);
        const std::vector<float> with = racked.h.renderStereo(8192, 256);
        REQUIRE(probe.frames == 8192);  // the equaliser was in the sound for every frame
        CHECK(largestDifference(with, without) <= 1e-6f);
        if (pan == -1.0f) {
            // The source's pan law, not the rack's stereo: the square root of two on the left, nothing on the right.
            CHECK(allZero(side(with, 1)));
            CHECK(std::fabs(with[2 * 8000] - 0.8f * kRoot2 * (0.05f + 8000.0f * 1e-6f)) < 1e-5f);
        }
    }
}

TEST_CASE("a compressor on the master reduces the same whatever the master gain", "[effects][renderer][real]") {
    std::vector<tembra_effect_levels> readings;
    std::vector<std::vector<float>> outs;
    for (const float master : {1.0f, 0.25f}) {
        INFO("master " << master);
        Rig rig;
        tembra::ClipSource* source = rig.h.addSource(kLongSource, toneSource(0.5f));
        rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
        // Threshold -24 dB, 4:1, attack 10 ms, release 150 ms, knee 6 dB, no make-up: 18 dB over at the tone's peak.
        const uint32_t compressor = createReal(rig, TEMBRA_EFFECT_COMPRESSOR, {-24.0f, 4.0f, 10.0f, 150.0f, 6.0f, 0.0f});
        rig.rack(TEMBRA_RACK_MASTER_INDEX, {compressor});
        REQUIRE(rig.pool->watch(0, compressor) == TEMBRA_OK);
        rig.h.renderer().setMaster(master);
        rig.settle();
        rig.h.play();
        outs.push_back(rig.h.render(48000, 256));
        tembra_effect_levels levels{};
        rig.pool->readLevels(levels);
        readings.push_back(levels);
        CHECK((levels.active_mask & 1u) == 1u);
        CHECK(levels.reduction_db[0] < -8.0f);   // it works: most of the 13.5 dB the curve gives at the peak
        CHECK(levels.reduction_db[0] > -13.6f);
        CHECK(std::fabs(levels.input_db[0] - (-6.0206f)) < 0.01f);  // the sum of the tracks, whatever the master volume
    }
    // Rule 4: the rack is before the master gain, so it is given the same sound and does the same to it, bit for bit.
    CHECK(readings[0].reduction_db[0] == readings[1].reduction_db[0]);
    CHECK(readings[0].input_db[0] == readings[1].input_db[0]);
    // And what leaves is the same sound a quarter as loud (once the master's own 10 ms ramp has run after play).
    float worst = 0.0f;
    for (size_t i = 4800; i < outs[0].size(); ++i) worst = std::max(worst, std::fabs(outs[1][i] - 0.25f * outs[0][i]));
    CHECK(worst <= 1e-6f);
    CHECK(peakOf(outs[0], 24000) < 0.5f * 0.5f);  // reduced by more than 6 dB
    CHECK(peakOf(outs[0], 24000) > 0.05f);
}

TEST_CASE("the click is the same with a delay on the master: on its frame, at its level, and without an echo", "[effects][renderer][real][metronome]") {
    const tembra::ClickSet set = impulseSet();
    const tembra::TempoMap tempo = tempoOf(124.0);
    const uint32_t frames = static_cast<uint32_t>(tempo.beatsToFrame(4.0)) + 4096;
    // Free, 110 ms, Feedback 50 %, Mix 50 %: 5 280 frames between echoes.
    const std::vector<float> echoes = {0.0f, 110.0f, 1.0f, 0.5f, 0.2f, 0.0f, 0.5f};
    const auto render = [&](bool withDelay, bool withClick) {
        Rig rig;
        tembra::MetronomeRenderer metronome(kRate);
        metronome.setGrid(fourFour(124.0));
        metronome.setSet(&set);
        rig.h.renderer().setMetronome(&metronome);
        rig.h.renderer().setMetronomeEnabled(withClick);
        tembra::ClipSource* source = rig.h.addSource(kLongSource, constant(0.25f));
        rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
        rig.h.renderer().setMaster(0.5f);
        if (withDelay) rig.rack(TEMBRA_RACK_MASTER_INDEX, {createReal(rig, TEMBRA_EFFECT_DELAY, echoes)});
        rig.settle();
        rig.h.play();
        std::vector<float> left = rig.h.render(frames, 256);
        rig.h.renderer().setMetronome(nullptr);
        return left;
    };
    const std::vector<float> plain = render(false, false);
    const std::vector<float> plainClick = render(false, true);
    const std::vector<float> delayed = render(true, false);
    const std::vector<float> delayedClick = render(true, true);

    // The delay did work on the bus: its echoes are in the sound.
    CHECK(largestDifference(delayed, plain) > 0.01f);
    // The click alone is what the metronome adds to each render. It is the same with the delay as without, on every
    // frame: not delayed, not echoed, not turned down by the master.
    float worst = 0.0f;
    for (size_t i = 0; i < plain.size(); ++i) {
        worst = std::max(worst, std::fabs((delayedClick[i] - delayed[i]) - (plainClick[i] - plain[i])));
    }
    CHECK(worst <= 1e-6f);
    for (int beat = 1; beat <= 3; ++beat) {
        INFO("beat " << beat);
        const int64_t frame = tempo.beatsToFrame(static_cast<double>(beat));
        int64_t found = -1;
        for (int64_t i = frame - 2; i <= frame + 2; ++i) {
            if (delayedClick[static_cast<size_t>(i)] - delayed[static_cast<size_t>(i)] > 0.2f) found = i;
        }
        REQUIRE(found >= 0);
        CHECK(std::llabs(found - frame) <= 1);
        const size_t at = static_cast<size_t>(found);
        CHECK(std::fabs((delayedClick[at] - delayed[at]) - 0.3f) <= 1e-6f);                // the click's own level
        CHECK(std::fabs(delayedClick[at + 5280] - delayed[at + 5280]) <= 1e-6f);           // and no echo of it 110 ms later
    }
}

TEST_CASE("a delay in time with the project follows a change of tempo without a call", "[effects][renderer][real]") {
    // A quarter of a beat, all wet, no feedback: the one echo of a click is the only sound. At 120 BPM a beat is
    // 24 000 frames and the echo 6 000 frames late; at 90 BPM 32 000 and 8 000.
    const int64_t first = 12000;
    const int64_t second = 144000;
    Rig rig;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, [first, second](int64_t at, uint32_t) { return at == first || at == second ? 1.0f : 0.0f; });
    rig.h.renderer().setTempo(tempoOf(120.0));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    const uint32_t delay = createReal(rig, TEMBRA_EFFECT_DELAY, {1.0f, 350.0f, 0.25f, 0.0f, 0.0f, 0.0f, 1.0f});
    rig.rack(0, {delay});
    rig.settle();
    rig.h.play(tempoOf(120.0));
    std::vector<float> out = rig.h.render(48000, 256);
    for (int64_t i = 0; i < 48000; ++i) {
        const float expected = i == first + 6000 ? 1.0f : 0.0f;
        if (out[static_cast<size_t>(i)] != expected) FAIL("at 120 BPM frame " << i << " holds " << out[static_cast<size_t>(i)]);
    }

    // The project's tempo changes while it plays. No effect function is called: the settings block is as it was. The
    // playhead stays on beat 2 (contracts/clip-tempo.md), frame 64 000 at 90 BPM, so this clip, which keeps its own speed,
    // goes on 16 000 frames further into its audio and the second click comes that much earlier.
    const int64_t jump = tempoOf(90.0).beatsToFrame(2.0) - tempoOf(120.0).beatsToFrame(2.0);
    const uint32_t version = rig.pool->params(EffectPool::slotOf(delay)).version.load();
    rig.h.renderer().setTempo(tempoOf(90.0));
    const std::vector<float> rest = rig.h.render(120000, 256);
    out.insert(out.end(), rest.begin(), rest.end());
    CHECK(rig.pool->params(EffectPool::slotOf(delay)).version.load() == version);
    for (int64_t i = 48000; i < 168000; ++i) {
        const float expected = i == second - jump + 8000 ? 1.0f : 0.0f;
        if (out[static_cast<size_t>(i)] != expected) FAIL("at 90 BPM frame " << i << " holds " << out[static_cast<size_t>(i)]);
    }
}

TEST_CASE("a click through one of each real effect set to pass arrives exactly L frames late, and on the plain track's frame once the distortion is off (SC-006)", "[effects][renderer][real][latency]") {
    const int64_t clickFrame = 12000;
    Rig plain;
    tembra::ClipSource* plainSource = plain.h.addSource(kLongSource, clickAt(clickFrame));
    plain.h.arrange({{0, plainSource, 0.0, 0, kLongSource}});
    plain.settle();
    plain.h.play();
    const std::vector<float> reference = plain.h.render(24000, 256);
    REQUIRE(reference[static_cast<size_t>(clickFrame)] == 1.0f);

    // One of each, set to pass the sound unchanged: Drive 0 with Tone open, a flat equaliser, ratio 1 without
    // make-up, and the reverb and the delay at Mix 0.
    Rig rig;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, clickAt(clickFrame));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    const uint32_t distortion = createReal(rig, TEMBRA_EFFECT_DISTORTION, {0.0f, 0.0f, 20000.0f, 1.0f, 0.0f});
    const uint32_t chain[5] = {
        distortion,
        createReal(rig, TEMBRA_EFFECT_EQ, defaultsOf(TEMBRA_EFFECT_EQ)),
        createReal(rig, TEMBRA_EFFECT_COMPRESSOR, {-18.0f, 1.0f, 10.0f, 150.0f, 6.0f, 0.0f}),
        createReal(rig, TEMBRA_EFFECT_REVERB, {1.8f, 20.0f, 0.4f, 0.0f}),
        createReal(rig, TEMBRA_EFFECT_DELAY, {1.0f, 350.0f, 1.0f, 0.35f, 0.3f, 0.0f, 0.0f}),
    };
    REQUIRE(rig.pool->setRack(0, chain, 5) == TEMBRA_OK);
    uint32_t latency = 0;
    for (const uint32_t handle : chain) latency += rig.slot(handle).effect->latencyFrames();
    CHECK(latency == rig.slot(distortion).effect->latencyFrames());  // the distortion's alone: the other four add none
    REQUIRE(latency > 0);
    CHECK(latency <= 12);  // FR-052: a quarter of a millisecond at 48 kHz, inside SC-006's 1 ms
    rig.settle();
    rig.h.play();
    std::vector<float> out = rig.h.renderStereo(24000, 256);
    for (int64_t i = 0; i < 24000; ++i) {
        const float expected = i == clickFrame + latency ? 1.0f : 0.0f;
        const float heardLeft = out[static_cast<size_t>(2 * i)];
        const float heardRight = out[static_cast<size_t>(2 * i + 1)];
        if (heardLeft != expected || heardRight != expected) FAIL("frame " << i << " holds " << heardLeft << " and " << heardRight);
    }

    // With the distortion switched off the click is on the plain track's frame.
    REQUIRE(rig.pool->setEnabled(distortion, false) == TEMBRA_OK);
    rig.h.renderer().pause();
    rig.h.render(2048, 256);
    rig.h.seek(0);
    rig.h.render(256, 256);
    rig.h.play();
    CHECK(rig.h.render(24000, 256) == reference);
}

TEST_CASE("with a bell of +6 dB on the tone a track's meter reads 6 dB higher, and the master's follows the master's rack (FR-010)", "[effects][renderer][real][meter]") {
    Rig rig;
    tembra::ClipSource* source = rig.h.addSource(kLongSource, toneSource(0.1f));
    rig.h.arrange({{0, source, 0.0, 0, kLongSource}});
    rig.h.renderer().mixParams().setMetering(true);
    rig.settle();
    rig.h.play();
    rig.h.render(96000, 256);  // two seconds: the 300 ms mean square has settled
    const tembra::MixRecord plain = rig.h.renderer().mixRecord();
    CHECK(std::fabs(toDb(plain.rms[0][0]) - (-23.01f)) < 0.05f);  // a sine at 0.1: -20 dB less 3.01
    CHECK(std::fabs(plain.masterRms[0] - plain.rms[0][0]) < 1e-6f);

    // A bell of +6 dB at the tone's 220 Hz on the track: both meters follow.
    rig.rack(0, {createReal(rig, TEMBRA_EFFECT_EQ, bellAt(220.0f, 6.0f))});
    rig.h.render(96000, 256);
    const tembra::MixRecord boosted = rig.h.renderer().mixRecord();
    CHECK(std::fabs(toDb(boosted.rms[0][0]) - toDb(plain.rms[0][0]) - 6.0f) <= 0.1f);
    CHECK(std::fabs(toDb(boosted.rms[0][1]) - toDb(plain.rms[0][1]) - 6.0f) <= 0.1f);
    CHECK(std::fabs(toDb(boosted.peak[0][0]) - toDb(plain.peak[0][0]) - 6.0f) <= 0.1f);
    CHECK(std::fabs(toDb(boosted.masterRms[0]) - toDb(plain.masterRms[0]) - 6.0f) <= 0.1f);

    // The same bell again on the master: the track's meter stays, the master's reads its own rack's 6 dB on top.
    rig.rack(TEMBRA_RACK_MASTER_INDEX, {createReal(rig, TEMBRA_EFFECT_EQ, bellAt(220.0f, 6.0f))});
    rig.h.render(96000, 256);
    const tembra::MixRecord both = rig.h.renderer().mixRecord();
    CHECK(std::fabs(toDb(both.rms[0][0]) - toDb(boosted.rms[0][0])) <= 0.01f);
    CHECK(std::fabs(toDb(both.masterRms[0]) - toDb(plain.masterRms[0]) - 12.0f) <= 0.1f);
    CHECK(std::fabs(toDb(both.masterRms[1]) - toDb(plain.masterRms[1]) - 12.0f) <= 0.1f);
    CHECK(std::fabs(toDb(both.masterPeak[0]) - toDb(plain.masterPeak[0]) - 12.0f) <= 0.1f);
}

TEST_CASE("a distortion at Output +12 dB and a compressor at Make-up +24 dB on every track and on the master: no output sample exceeds full scale (SC-008)", "[effects][renderer][real]") {
    const uint32_t tracks = 8;
    Rig rig;
    std::vector<ClipSpec> clips;
    for (uint32_t t = 0; t < tracks; ++t) {
        // A tone at full scale on every track, each at its own pitch.
        tembra::ClipSource* source = rig.h.addSource(kLongSource, toneSource(1.0f, 110.0 * (t + 1)));
        clips.push_back({t, source, 0.0, 0, kLongSource});
    }
    rig.h.arrange(clips, tracks);
    const std::vector<float> loudDistortion = {0.0f, 0.35f, 8000.0f, 1.0f, 12.0f};
    const std::vector<float> loudCompressor = {0.0f, 1.0f, 10.0f, 150.0f, 0.0f, 24.0f};  // never reducing: 24 dB of gain
    for (uint32_t t = 0; t <= tracks; ++t) {
        const uint32_t target = t < tracks ? t : static_cast<uint32_t>(TEMBRA_RACK_MASTER_INDEX);
        const uint32_t chain[2] = {createReal(rig, TEMBRA_EFFECT_DISTORTION, loudDistortion), createReal(rig, TEMBRA_EFFECT_COMPRESSOR, loudCompressor)};
        REQUIRE(rig.pool->setRack(target, chain, 2) == TEMBRA_OK);
    }
    rig.h.renderer().mixParams().setMetering(true);
    rig.settle();
    rig.h.play();
    const std::vector<float> out = rig.h.renderStereo(48000, 256);
    CHECK(allFinite(out));
    float largest = 0.0f;
    for (const float sample : out) largest = std::max(largest, std::fabs(sample));
    CHECK(largest == 1.0f);  // full scale and not a hair more: the clamp is after every rack
    // Inside the mix the sound is far over full scale, which is what the clamp is there for.
    const tembra::MixRecord record = rig.h.renderer().mixRecord();
    CHECK(record.peak[0][0] > 4.0f);
    CHECK(record.masterPeak[0] <= 1.0f);
    CHECK(record.masterPeak[1] <= 1.0f);
    CHECK(rig.h.renderer().masterClips() > 0);
    CHECK(rig.h.renderer().brokenOutput() == 0);  // loud, but every value a number
}

// The steady level of the reference chain (SC-007): the left side of track 0's 300 ms rms meter, in dBFS, five
// seconds into a 220 Hz tone at -12 dB through one of each effect at the presets Warm Tube, Vocal Presence, Punchy,
// Small Room and Slapback. The device and simulator tests (NativeAudioEngineEffectsTest in :shared:engine's
// androidDeviceTest and iosTest) build the same chain through the JNI and cinterop bindings and hold their reading to
// this figure within 0.1 dB, so it is copied there whenever it changes here. Measured: -19.1559 dBFS in blocks of 96
// frames, -19.1560 in blocks of 256 and -19.1561 in blocks of 1024, the same within 0.0002 dB from 4.5 s to 5.5 s.
// (-17.63 until T173, 2026-11-24: the compressor's detector then smoothed every frame's reduction, and "Punchy"
// rested 1.56 dB shallower than its curve on this tone; it now follows the tone's peaks and rests on the curve:
// -19.19. T174's absorption shelf in the reverb, the same day, moved it by 0.0006 dB. Then the follower's time
// constant became Release less the Attack, 50 ms for "Punchy" where it was 80, and lets go of a little more between
// two peaks of the tone: -19.16.)
constexpr float REFERENCE_CHAIN_RMS_DB = -19.16f;

TEST_CASE("the reference chain reaches a steady level after 5 s: REFERENCE_CHAIN_RMS_DB", "[effects][renderer][real][reference]") {
    const float tonePeak = 0.251188643f;  // -12 dB, as TestEffects.REFERENCE_TONE_PEAK
    std::vector<float> atFive;
    for (const uint32_t block : kBlocks) {
        INFO("block " << block);
        // As the device test builds it: the transport at 120 BPM in 4/4, one mono track at unity in the centre, the
        // tone on it from beat 0, the five effects created with their presets' values and racked on track 0 in the
        // chain's order, the meters on, and all of it settled before play.
        Rig rig;
        rig.h.renderer().setTempo(tempoOf(120.0));
        tembra::ClipSource* source = rig.h.addSource(kLongSource, toneSource(tonePeak));
        rig.h.arrange({{0, source, 0.0, 0, kLongSource}}, 1);
        uint32_t chain[5] = {};
        for (uint32_t i = 0; i < 5; ++i) {
            const std::vector<float> values = presetOf(kReferenceChain[i].kind, kReferenceChain[i].preset);
            REQUIRE(values.size() == tembra::fx::paramCount(kReferenceChain[i].kind));  // the oracle's fixtures hold the preset
            chain[i] = createReal(rig, kReferenceChain[i].kind, values);
        }
        REQUIRE(rig.pool->setRack(0, chain, 5) == TEMBRA_OK);
        rig.h.renderer().mixParams().setMetering(true);
        rig.settle();
        rig.h.play(tempoOf(120.0));

        // Half a second before, at, and half a second after the five seconds: a device reads its meter when its own
        // clock says so, and the level must not care.
        rig.h.render(216000, block);
        const float early = toDb(rig.h.renderer().mixRecord().rms[0][0]);
        rig.h.render(24000, block);
        const float level = toDb(rig.h.renderer().mixRecord().rms[0][0]);
        rig.h.render(24000, block);
        const float late = toDb(rig.h.renderer().mixRecord().rms[0][0]);
        CAPTURE(early, level, late);
        CHECK(std::fabs(early - level) <= 0.02f);
        CHECK(std::fabs(late - level) <= 0.02f);
        CHECK(std::fabs(level - REFERENCE_CHAIN_RMS_DB) <= 0.02f);
        atFive.push_back(level);
    }
    WARN("REFERENCE_CHAIN_RMS_DB: the reference chain's left rms after 5 s is " << atFive[0] << " dBFS in blocks of 96, " << atFive[1] << " in blocks of 256, "
         << atFive[2] << " in blocks of 1024; the constant holds " << REFERENCE_CHAIN_RMS_DB);
}
