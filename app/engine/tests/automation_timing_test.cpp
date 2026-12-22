// The renderer beside automation (feature 015; contracts/engine-c-abi-v13.md "Renderer rules"), driven through the
// harness of transport_renderer_test. The first case is the guard every engine change of this feature is held to
// (T007; rule 15): a project without automation renders bit for bit as revision 12 did. Its checksums
// (fixtures/revision12_checksums.h) were recorded from the untouched renderer on 2026-12-22, before any automation
// code existed, and must never be re-recorded to make a change of the renderer pass. The cases of rules 3 and 11 to
// 13 arrive with T021.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <vector>

#include "drum_fixtures.h"
#include "drums/drum_table.h"
#include "effects/effect_pool.h"
#include "fixtures/revision12_checksums.h"
#include "real_effects.h"
#include "renderer_harness.h"
#include "test_effects.h"

using namespace tembra::harness;

namespace {

using tembra::fx::EffectPool;
using tembra::testfx::EchoEffect;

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

/** A mono triangle of [period] frames within +-[peak], from whole-number arithmetic: what the stretched clip plays. */
tembra::FakeDecoder::Sample triangle(int64_t period, float peak) {
    return [period, peak](int64_t frame, uint32_t) {
        const int64_t phase = frame % period;
        const int64_t half = period / 2;
        const int64_t rise = phase < half ? phase : period - phase;
        return peak * (static_cast<float>(rise * 2 - half) / static_cast<float>(half));
    };
}

/** Which of the two recorded renders: the one whose arithmetic is the renderer's own, or the one with the stretcher and the engine's effects in it. */
enum class Reference { Plain, StretchedAndEffects };

/**
 * The drum track's table: one pattern clip of two bars from the start of the project, swung, with soft, normal and
 * accented steps of five sounds, on track [track] of the kit 0 of the test kits, its sounds at different levels and
 * one of them muted.
 */
std::unique_ptr<tembra_drum_table> drumTable(uint32_t track) {
    using namespace tembra::drumfx;
    std::unique_ptr<tembra_drum_table> table = makeTable();
    tembra_drum_track& drums = drumTrack(*table, track, 1, 0, 30);
    drums.gains[kSnare] = 0.8f;
    drums.gains[kClosedHat] = 0.5f;
    drums.gains[kCrash] = 1.4f;
    drums.audible_mask = 0xffu & ~(1u << kLowTom);
    tembra_pattern_clip& clip = addClip(*table, track, 0.0, 16.0, 0.0, 2);
    for (uint32_t bar = 0; bar < 2; ++bar) {
        for (uint32_t step = 0; step < 16; step += 4) setStep(clip, bar, step, kKick, step == 0 ? TEMBRA_DRUM_ACCENT : TEMBRA_DRUM_NORMAL);
        setStep(clip, bar, 4, kSnare, TEMBRA_DRUM_NORMAL);
        setStep(clip, bar, 12, kSnare, TEMBRA_DRUM_ACCENT);
        for (uint32_t step = 0; step < 16; ++step) setStep(clip, bar, step, kClosedHat, step % 2 == 0 ? TEMBRA_DRUM_NORMAL : TEMBRA_DRUM_SOFT);
        setStep(clip, bar, 14, kOpenHat, TEMBRA_DRUM_NORMAL);
        setStep(clip, bar, 6, kLowTom, TEMBRA_DRUM_ACCENT);  // muted: it must stay silent
    }
    setStep(clip, 0, 0, kCrash, TEMBRA_DRUM_ACCENT);
    setStep(clip, 1, 15, kHighTom, TEMBRA_DRUM_SOFT);
    return table;
}

/**
 * Two seconds of feature 014's guard arrangement with a drum track and its pattern added, and without automation,
 * touching everything automation's rules will sit beside: three audio tracks (a mono one left of centre through a
 * rack, a stereo one right of centre, a mono one hard right) at different gains, a drum track right of centre, a
 * master gain, clips that start and end inside blocks, the click, one pause with its release and a resume, and one
 * seek during playback. The second render adds a track whose clip follows the tempo from another one (the stretcher)
 * and puts the engine's reference chain on the master, whose control steps automation's feed will join: its bits also
 * depend on the standard library's mathematics, which is why it is recorded apart. Without [withDrums] the drum track
 * stays in the arrangement and its table is not sent: what the guard's drums add is the difference.
 */
std::vector<float> renderReference(uint32_t block, Reference reference, bool withDrums = true) {
    const bool rich = reference == Reference::StretchedAndEffects;
    const uint32_t drumTrackIndex = rich ? 4 : 3;
    const uint32_t tracks = drumTrackIndex + 1;
    const tembra::ClickSet clicks = impulseSet();
    tembra::MetronomeRenderer metronome(kRate);
    metronome.setGrid(fourFour(124.0));
    metronome.setSet(&clicks);
    const tembra::drumfx::TestKits kits;  // before the harness: the renderer reads the kits until it is gone
    const std::unique_ptr<tembra_drum_table> table = drumTable(drumTrackIndex);
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    std::vector<float> out;
    {
        Harness h;
        h.renderer().setEffects(pool.get());
        h.renderer().setMetronome(&metronome);
        h.renderer().setMetronomeEnabled(true);
        h.renderer().setDrumKits(kits.set);
        tembra::ClipSource* guitar = h.addSource(kLongSource, offsetRamp(0.05f));
        tembra::ClipSource* keys = h.addSource(kLongSource, stereoSaw(), 2);
        tembra::ClipSource* voice = h.addSource(kLongSource, offsetRamp(0.1f));
        std::vector<ClipSpec> clips{{0, guitar, 0.0, 0, 96000}, {1, keys, 0.5, 4410, 60000}, {2, voice, 1.25, 0, 48000}};
        if (rich) {
            // The clip's own tempo is 100: at the project's 124 it plays 1.24 times as fast, through the stretcher.
            tembra::ClipSource* pad = h.addSource(kLongSource, triangle(218, 0.2f));
            clips.push_back({3, pad, 0.25, 2400, 144000, 100});
        }
        h.arrange(clips, tracks);
        REQUIRE(tembra::validateDrumTable(*table) == TEMBRA_OK);
        if (withDrums) h.renderer().setDrums(table.get(), false);
        REQUIRE(h.renderer().mixParams().setTrack(0, 0.8f, -0.6f, true));
        REQUIRE(h.renderer().mixParams().setTrack(1, 1.2f, 0.35f, true));
        REQUIRE(h.renderer().mixParams().setTrack(2, 0.5f, 1.0f, true));
        if (rich) REQUIRE(h.renderer().mixParams().setTrack(3, 0.6f, -0.2f, true));
        REQUIRE(h.renderer().mixParams().setTrack(drumTrackIndex, 0.9f, 0.25f, true));
        h.renderer().setMaster(0.7f);

        // One rack on the first track: an echo of 331 frames at half level, whole-number arithmetic and one multiply.
        uint32_t echo = 0;
        REQUIRE(pool->adoptForTest(std::make_unique<EchoEffect>(331, 0.5f), nullptr, 0, echo) == TEMBRA_OK);
        REQUIRE(pool->setRack(0, &echo, 1) == TEMBRA_OK);
        if (rich) {
            uint32_t chain[5] = {};
            for (uint32_t i = 0; i < 5; ++i) {
                const std::vector<float> values = tembra::testfx::presetOf(tembra::testfx::kReferenceChain[i].kind, tembra::testfx::kReferenceChain[i].preset);
                REQUIRE(values.size() == tembra::fx::paramCount(tembra::testfx::kReferenceChain[i].kind));
                REQUIRE(pool->create(tembra::testfx::kReferenceChain[i].kind, values.data(), static_cast<uint32_t>(values.size()), chain[i]) == TEMBRA_OK);
            }
            REQUIRE(pool->setRack(TEMBRA_RACK_MASTER_INDEX, chain, 5) == TEMBRA_OK);
        }

        const auto append = [&out](const std::vector<float>& part) { out.insert(out.end(), part.begin(), part.end()); };
        append(h.renderStereo(2048, block));  // stopped: the racks' fades settle, the stopped path is part of the guard
        h.play();
        append(h.renderStereo(30000, block));
        h.renderer().pause();
        append(h.renderStereo(9600, block));
        h.play();
        append(h.renderStereo(24000, block));
        h.seek(12345);
        append(h.renderStereo(32400, block));
        h.renderer().silence();  // the racks drop their effects before the pool frees them, as when a transport closes
        h.renderer().setMetronome(nullptr);
    }
    pool->close();
    return out;
}

void requireRevision12(Reference reference, const std::array<tembra::fixtures::Revision12Checksum, 4>& recorded) {
    for (const tembra::fixtures::Revision12Checksum& row : recorded) {
        INFO("block " << row.block);
        const std::vector<float> out = renderReference(row.block, reference);
        REQUIRE(out.size() == (2048u + 96000u) * 2);
        // The render is not silence and not one flat value: the checksum stands for real sound.
        float low = 0.0f;
        float high = 0.0f;
        for (const float sample : out) {
            low = std::min(low, sample);
            high = std::max(high, sample);
        }
        REQUIRE(high > 0.2f);
        REQUIRE(low < -0.05f);
        // The same render twice gives the same bits: nothing in it depends on the run.
        REQUIRE(checksum(renderReference(row.block, reference)) == checksum(out));
        CAPTURE(checksum(out));
        CHECK(checksum(out) == row.checksum);  // CHECK: a change that moves one block size names the others too
    }
}

}  // namespace

TEST_CASE("a project without automation is bit-exact to revision 12", "[automation][renderer][bitexact]") {
    SECTION("clips, a rack, a drum track, the click, a pause, a resume and a seek") {
        requireRevision12(Reference::Plain, tembra::fixtures::kRevision12Plain);
    }
    SECTION("the same with a stretched clip and the engine's reference chain on the master") {
        requireRevision12(Reference::StretchedAndEffects, tembra::fixtures::kRevision12StretchedAndEffects);
    }
}

TEST_CASE("the guard's drum track sounds in both of its renders", "[automation][renderer][bitexact]") {
    // The checksums stand for a render with drums in it: without the table the same arrangement gives other bits, in
    // the played part and nowhere before it (the first 2 048 frames are rendered stopped).
    for (const Reference reference : {Reference::Plain, Reference::StretchedAndEffects}) {
        const std::vector<float> with = renderReference(256, reference);
        const std::vector<float> without = renderReference(256, reference, false);
        REQUIRE(with.size() == without.size());
        const size_t stopped = 2048u * 2;
        CHECK(std::equal(with.begin(), with.begin() + static_cast<ptrdiff_t>(stopped), without.begin()));
        size_t differing = 0;
        for (size_t i = stopped; i < with.size(); ++i) {
            if (with[i] != without[i]) ++differing;
        }
        CHECK(differing > 48000u);  // hits ring through most of the two seconds on both sides
    }
}
