// The renderer beside automation (feature 015; contracts/engine-c-abi-v13.md "Renderer rules"), driven through the
// harness of transport_renderer_test. The first case is the guard every engine change of this feature is held to
// (T007; rule 15): a project without automation renders bit for bit as revision 12 did. Its checksums
// (fixtures/revision12_checksums.h) were recorded from the untouched renderer on 2026-12-22, before any automation
// code existed, and must never be re-recorded to make a change of the renderer pass. The cases after it are rules 3
// and 11 to 13 with curves in the project (T021): the block sizes, a start inside a ramp, a seek and the repeat's wrap,
// the stopped playhead, a pause's tail, a count-in, a tempo change, a point beyond the last clip, and the late counter:
// that it stays at zero, and, with a follower held back through the tests' seam, that it counts (rule 13).
// Where a source would starve after a jump (the harness's streamer needs a few blocks), the cases read the gains the
// strips and the master hold after each block of 32 frames, the transport's own grid, through the renderer's test seams.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <vector>

#include "automation/automation_curve.h"
#include "automation/curve_eval.h"
#include "automation_harness.h"
#include "drum_fixtures.h"
#include "drums/drum_table.h"
#include "effects/effect_kinds.h"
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

// --- With curves (T021; contracts/engine-c-abi-v13.md, renderer rules 3 and 11 to 13) -------------------------------------

namespace {

using tembra::autofx::AutomationRig;
using tembra::autofx::curve;
using tembra::autofx::linearPoint;
using tembra::autofx::masterVolume;
using tembra::autofx::pan;
using tembra::autofx::point;
using tembra::autofx::volume;

/** A beat at the rig's 120 BPM. */
constexpr double kBeat = AutomationRig::kFramesPerBeat;
constexpr uint32_t kStep = 32;         // the transport's grid
constexpr uint32_t kCorrection = 480;  // 10 ms: a strip's and the master's correction (rule 9)
constexpr uint32_t kSettled = 960;     // 20 ms: an effect's setting is within 2 % of a sudden change by then (FR-047)
/** The part of what is left that an effect's setting covers in one control period (SettingSmoother: 5 ms at 48 kHz). */
const double kSmootherPart = 1.0 - std::exp(-32.0 / (0.005 * 48000.0));

/** A curve as the test sent it, to ask the engine's own definition (curve_eval.h, held to the fixtures by its own test) for the value at a place. */
struct Told {
    tembra_automation_curve header;
    std::vector<tembra_automation_point> points;
    tembra::automation::AutomationCurve curve;

    Told(tembra_automation_curve h, std::vector<tembra_automation_point> p) : header(sized(h, p.size())), points(std::move(p)), curve(header, points.data()) {}

    static tembra_automation_curve sized(tembra_automation_curve h, size_t count) {
        h.point_count = static_cast<uint32_t>(count);
        return h;
    }

    float at(double beats) const {
        tembra::automation::CurveCursor cursor;
        return tembra::automation::valueAt(curve, cursor, beats);
    }
    float atFrame(int64_t frame, double framesPerBeat = kBeat) const { return at(static_cast<double>(frame) / framesPerBeat); }

    void sendTo(AutomationRig& rig) const { rig.set(header, points); }
};

/** A volume on a plain scale from 0 to 1, where a point's value is its travel: the numbers are easy to read. */
tembra_automation_curve plainVolume(uint32_t target) { return curve(target, TEMBRA_AUTOMATION_VOLUME, 0); }

/** The fader's law with a bent stretch, a sudden change, a silence and the top of the scale (the fixtures' "a shape"). */
std::vector<tembra_automation_point> faderShape() {
    return {point(1.0, 0.0f, 0.0f),
            point(2.0, 0.25118864f, 0.5f, 0.25f, 1.0f),
            point(3.5, 1.0f, 0.7f),
            point(3.5, 0.031622775f, 0.30714285f, 1.0f, 0.0f),
            point(4.5, 0.031622775f, 0.30714285f),
            point(6.0, 1.9952623f, 1.0f)};
}

/** [blocks] blocks of the transport's grid, and after each what [read] says. */
template <typename Read>
std::vector<float> traced(AutomationRig& rig, uint32_t blocks, Read read) {
    std::vector<float> values;
    for (uint32_t k = 0; k < blocks; ++k) {
        (void)rig.render(kStep, kStep);
        values.push_back(read());
    }
    return values;
}

/**
 * Harness::renderStereo with the streamer served until it has nothing to do after each block, as its own thread
 * serves it: one pass decodes 2 048 frames a source, which a block of 4 096 outruns.
 */
std::vector<float> renderServed(AutomationRig& rig, uint32_t frames, uint32_t block) {
    std::vector<float> out;
    out.reserve(static_cast<size_t>(frames) * 2);
    std::vector<float> stereo(static_cast<size_t>(block) * 2);
    for (uint32_t done = 0; done < frames;) {
        const uint32_t n = std::min(block, frames - done);
        rig.renderer().render(stereo.data(), n);
        out.insert(out.end(), stereo.begin(), stereo.begin() + static_cast<ptrdiff_t>(n) * 2);
        for (uint32_t pass = 0; pass < 16 && rig.h.streamer().serviceOnce(); ++pass) {}
        done += n;
    }
    return out;
}

/** The left side of [frames] rendered with a steady [level] at the device's input beside every block. */
std::vector<float> withInput(AutomationRig& rig, uint32_t frames, uint32_t block, float level) {
    std::vector<float> left;
    std::vector<float> stereo(static_cast<size_t>(block) * 2);
    const std::vector<float> in(block, level);
    for (uint32_t done = 0; done < frames;) {
        const uint32_t n = std::min(block, frames - done);
        tembra::InputBlock device;
        device.interleaved = in.data();
        device.channels = 1;
        device.frames = n;
        rig.renderer().render(stereo.data(), n, device);
        for (uint32_t i = 0; i < n; ++i) left.push_back(stereo[2 * i]);
        rig.h.streamer().serviceOnce();
        done += n;
    }
    return left;
}

}  // namespace

TEST_CASE("a project with curves renders the same samples at block sizes 96, 256, 1 024 and 4 096", "[automation][renderer][blocks]") {
    // Three tracks (a mono one whose fader and pan both follow curves, a stereo one whose clip starts inside a block
    // and whose volume has two sudden changes, a mono one without a curve) under a master that follows a curve too.
    const auto run = [](uint32_t block) {
        AutomationRig rig;
        tembra::ClipSource* guitar = rig.h.addSource(kLongSource, constant(0.25f));
        tembra::ClipSource* keys = rig.h.addSource(kLongSource, stereoSaw(), 2);
        tembra::ClipSource* voice = rig.h.addSource(kLongSource, constant(0.1f));
        rig.h.arrange({{0, guitar, 0.0, 0, 960000}, {1, keys, 0.26, 4410, 400000}, {2, voice, 1.1, 0, 48000}}, 3);
        REQUIRE(rig.renderer().mixParams().setTrack(0, 0.9f, -0.3f, true));
        REQUIRE(rig.renderer().mixParams().setTrack(1, 0.7f, 0.4f, true));
        REQUIRE(rig.renderer().mixParams().setTrack(2, 0.5f, 1.0f, true));
        rig.renderer().setMaster(0.8f);
        rig.set(volume(0, 0), faderShape());
        rig.set(pan(0, 0), {linearPoint(0.25, -0.3f, -1.0f, 1.0f), linearPoint(5.5, 0.8f, -1.0f, 1.0f)});
        rig.set(pan(1, 0), {linearPoint(0.5, -1.0f, -1.0f, 1.0f), linearPoint(2.75, 0.6f, -1.0f, 1.0f), linearPoint(5.0, -0.2f, -1.0f, 1.0f)});
        rig.set(plainVolume(1), {linearPoint(1.0, 0.3f), linearPoint(1.0, 0.9f), linearPoint(3.0, 0.9f), linearPoint(3.0, 0.4f)});
        rig.set(masterVolume(0), {linearPoint(0.0, 0.5f), linearPoint(3.0, 1.0f), linearPoint(7.0, 0.25f)});
        (void)renderServed(rig, 2048, block);  // stopped
        rig.play();
        std::vector<float> out = renderServed(rig, 8 * 24000, block);
        CHECK(rig.renderer().starvation() == 0);
        CHECK(rig.renderer().automationLate() == 0);
        CHECK(rig.renderer().automationCurvesMax() == 5);
        return out;
    };
    const std::vector<float> reference = run(4096);
    REQUIRE(reference.size() == 8u * 24000u * 2u);
    // It is the curves' sound: the left side moves from silence through the fader's range.
    float loudest = 0.0f;
    for (size_t i = 0; i < reference.size(); i += 2) loudest = std::max(loudest, std::fabs(reference[i]));
    CHECK(loudest > 0.2f);
    for (const uint32_t block : {96u, 256u, 1024u}) {
        INFO("block " << block);
        const std::vector<float> out = run(block);
        REQUIRE(out.size() == reference.size());
        size_t first = out.size();
        for (size_t i = 0; i < out.size() && first == out.size(); ++i) {
            if (out[i] != reference[i]) first = i;
        }
        CAPTURE(first / 2);
        CHECK(first == out.size());  // sample for sample: a strip's output does not depend on the block size at all
    }
}

TEST_CASE("an effect's curve is heard within one control period of its place at every block size", "[automation][renderer][blocks][effects]") {
    // A distortion with nothing of its wet side in the sound is its output level alone: what comes out over what goes
    // in is the level the curve moves. A ramp from -12 dB to +6 dB, then a sudden change to -6 dB at beat 3.01.
    using namespace tembra::fx;
    const ParamRange range = paramRange(TEMBRA_EFFECT_DISTORTION, distortion::kOutputDb);
    const auto db = [&range](double beats, float value) { return linearPoint(beats, value, range.min, range.max); };
    const int64_t place = static_cast<int64_t>(3.01 * kBeat);
    const auto gainOf = [](float levelDb) { return std::pow(10.0, static_cast<double>(levelDb) / 20.0); };
    for (const uint32_t block : {96u, 256u, 1024u, 4096u}) {
        INFO("block " << block);
        AutomationRig rig;
        tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.25f));
        rig.h.arrange({{0, tone, 0.0, 0, 960000}}, 2);
        std::vector<float> values(paramCount(TEMBRA_EFFECT_DISTORTION));
        for (uint32_t i = 0; i < values.size(); ++i) values[i] = paramRange(TEMBRA_EFFECT_DISTORTION, i).fallback;
        values[distortion::kDrive] = 0.0f;
        values[distortion::kToneHz] = 20000.0f;
        values[distortion::kMix] = 0.0f;
        uint32_t handle = 0;
        REQUIRE(rig.pool->create(TEMBRA_EFFECT_DISTORTION, values.data(), static_cast<uint32_t>(values.size()), handle) == TEMBRA_OK);
        REQUIRE(rig.pool->setRack(0, &handle, 1) == TEMBRA_OK);
        const Told level(curve(0, TEMBRA_AUTOMATION_EFFECT, 0, handle, distortion::kOutputDb, TEMBRA_LAW_LINEAR, range.min, range.max),
                         {db(0.5, -12.0f), db(2.5, 6.0f), db(3.01, 6.0f), db(3.01, -6.0f)});
        level.sendTo(rig);
        rig.play();
        const std::vector<float> stereo = renderServed(rig, 4 * 24000, block);
        std::vector<float> out(stereo.size() / 2);
        for (size_t i = 0; i < out.size(); ++i) out[i] = stereo[2 * i];
        REQUIRE(rig.renderer().starvation() == 0);
        // The ramp: every sample's gain lies between the curve's values one control period before and after it. (From
        // 50 ms on: the effect comes into the sound over its first 10 ms.)
        bool within = true;
        for (int64_t i = 2400; i < place - 2 * kStep; ++i) {
            const double gain = static_cast<double>(out[static_cast<size_t>(i)]) / 0.25;
            const double early = gainOf(level.atFrame(i - kStep));
            const double late = gainOf(level.atFrame(i + kStep + 1));
            within = within && gain >= std::min(early, late) * 0.9995 && gain <= std::max(early, late) * 1.0005;
        }
        CHECK(within);
        // The sudden change: untouched until one control period before its place, begun one period after it at the
        // latest, reached as a hand's change of the setting is (rule 9: the smoother's part of what is left in each
        // control period, so within 2 % of the 12 dB after 20 ms and on the curve in the end), and never a step on
        // the way: no sample carries more than its share of the first period's part.
        const double before = gainOf(6.0f);
        const double after = gainOf(-6.0f);
        CHECK(std::fabs(out[static_cast<size_t>(place - kStep - 1)] / 0.25 / before - 1.0) < 1e-3);
        CHECK(out[static_cast<size_t>(place + kStep)] / 0.25 < before * 0.999);
        CHECK(std::fabs(20.0 * std::log10(out[static_cast<size_t>(place + kStep + kSettled)] / 0.25 / after)) < 0.02 * 12.0);
        CHECK(std::fabs(out[static_cast<size_t>(place + 4000)] / 0.25 / after - 1.0) < 1e-3);
        float largest = 0.0f;
        for (int64_t i = place - kStep; i < place + 4000; ++i) largest = std::max(largest, std::fabs(out[static_cast<size_t>(i)] - out[static_cast<size_t>(i - 1)]));
        const double firstPart = before * (1.0 - gainOf(static_cast<float>(-12.0 * kSmootherPart)));
        CHECK(largest < 0.25f * static_cast<float>(firstPart) * 1.02f / static_cast<float>(kStep));
        CHECK(rig.renderer().automationLate() == 0);
    }
}

TEST_CASE("play from a stopped playhead inside a ramp has the curves' values from the first sample", "[automation][renderer][chase]") {
    // FR-048: no glide from the plain fader, the place before or anything else. The strip's curve and the master's
    // both move at the place playback starts from.
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.25f));
    rig.h.arrange({{0, tone, 0.0, 0, 960000}}, 2);
    const Told fader(plainVolume(0), {linearPoint(0.0, 0.2f), linearPoint(4.0, 1.0f)});
    const Told master(masterVolume(0), {linearPoint(1.0, 1.0f), linearPoint(3.0, 0.5f)});
    fader.sendTo(rig);
    master.sendTo(rig);
    (void)rig.render(2048);  // stopped at the start
    const int64_t start = 2 * 24000;
    rig.h.seek(start);
    (void)rig.render(512);
    rig.play();
    const std::vector<float> out = rig.render(4800);
    REQUIRE(rig.renderer().starvation() == 0);
    // A step's samples go in a straight line to the value of the step's end, which its last sample holds: sample i has
    // the value of the place one frame on. Within 0.5 dB in the first 10 ms is the requirement; it is exact.
    for (int64_t i = 0; i < 4800; ++i) {
        const float expected = 0.25f * fader.atFrame(start + i + 1) * master.atFrame(start + i + 1);
        const float heard = out[static_cast<size_t>(i)];
        if (i < kCorrection) REQUIRE(std::fabs(20.0f * std::log10(heard / expected)) < 0.5f);
        REQUIRE(std::fabs(heard - expected) < 2e-6f);
    }
    CHECK(std::fabs(out[0] - 0.25f * 0.6f * 0.75f) < 1e-4f);  // the middle of both ramps
}

TEST_CASE("a seek while playing gives a sounding follower a correction and a sleeping one the exact value", "[automation][renderer][chase]") {
    // Track 0 sounds before and after the seek, track 1's clip begins at beat 40: its strip sleeps until the seek puts
    // the playhead inside it. The master sounds throughout.
    AutomationRig rig;
    tembra::ClipSource* first = rig.h.addSource(kLongSource, constant(0.25f));
    tembra::ClipSource* second = rig.h.addSource(kLongSource, constant(0.25f));
    rig.h.arrange({{0, first, 0.0, 0, kLongSource}, {1, second, 40.0, 0, kLongSource}}, 2);
    const Told fader(plainVolume(0), {linearPoint(0.0, 0.1f), linearPoint(80.0, 0.9f)});
    const Told sleeper(plainVolume(1), {linearPoint(0.0, 0.9f), linearPoint(80.0, 0.1f)});
    const Told master(masterVolume(0), {linearPoint(0.0, 1.0f), linearPoint(80.0, 0.5f)});
    fader.sendTo(rig);
    sleeper.sendTo(rig);
    master.sendTo(rig);
    rig.play();
    (void)traced(rig, 750, [] { return 0.0f; });  // one beat
    const float faderBefore = rig.renderer().stripGainForTest(0);
    const float masterBefore = rig.renderer().masterGainForTest();
    CHECK(faderBefore == fader.atFrame(24000));
    CHECK(masterBefore == master.atFrame(24000));

    const int64_t target = 41 * 24000;
    rig.h.seek(target);
    std::vector<float> faderTrace;
    std::vector<float> sleeperTrace;
    std::vector<float> masterTrace;
    for (uint32_t k = 0; k < 30; ++k) {
        (void)rig.render(kStep, kStep);
        faderTrace.push_back(rig.renderer().stripGainForTest(0));
        sleeperTrace.push_back(rig.renderer().stripGainForTest(1));
        masterTrace.push_back(rig.renderer().masterGainForTest());
    }
    // Sounding: what was written last minus the exact value at the new place, to zero in a straight line over 10 ms.
    const float faderOffset = faderBefore - fader.atFrame(target);
    const float masterOffset = masterBefore - master.atFrame(target);
    CHECK(faderOffset < -0.3f);
    for (uint32_t k = 0; k < 30; ++k) {
        const int64_t end = target + static_cast<int64_t>(k + 1) * kStep;
        const float left = k + 1 < 15 ? 1.0f - static_cast<float>(k + 1) / 15.0f : 0.0f;
        REQUIRE(std::fabs(faderTrace[k] - (fader.atFrame(end) + faderOffset * left)) < 2e-6f);
        REQUIRE(std::fabs(masterTrace[k] - (master.atFrame(end) + masterOffset * left)) < 2e-6f);
        // Asleep before: the exact value from its first step, with no correction (its plain fader is 1).
        REQUIRE(sleeperTrace[k] == sleeper.atFrame(end));
    }
    CHECK(faderTrace[14] == fader.atFrame(target + kCorrection));
    CHECK(rig.renderer().automationLate() == 0);
}

TEST_CASE("the wrap of the repeat is a jump of the place: a sounding follower takes a correction", "[automation][renderer][chase][repeat]") {
    // 014's repeat of the bar-long span from beat 4 to beat 8, and a fader that rises through it: at the wrap the
    // place goes back four beats and the fader comes down from the span's last value over 10 ms.
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.25f));
    rig.h.arrange({{0, tone, 0.0, 0, kLongSource}}, 2);
    const Told fader(plainVolume(0), {linearPoint(4.0, 0.2f), linearPoint(8.0, 1.0f)});
    fader.sendTo(rig);
    const tembra_repeat_rule rule{0.0, 64.0, 4.0, 0.0};
    rig.h.setRepeat(&rule);
    const int64_t start = 4 * 24000;
    const int64_t span = 4 * 24000;
    rig.h.seek(start);
    (void)rig.render(512);
    rig.play();
    const std::vector<float> pass = traced(rig, static_cast<uint32_t>(span / kStep), [&rig] { return rig.renderer().stripGainForTest(0); });
    REQUIRE(rig.renderer().drumState().passes == 1);  // the wrap lay at the last block's end
    CHECK(pass[0] == fader.atFrame(start + kStep));   // exact from the start (the strip slept while stopped)
    CHECK(pass.back() == 1.0f);
    const std::vector<float> again = traced(rig, 30, [&rig] { return rig.renderer().stripGainForTest(0); });
    const float offset = 1.0f - fader.atFrame(start);
    for (uint32_t k = 0; k < 30; ++k) {
        const float left = k + 1 < 15 ? 1.0f - static_cast<float>(k + 1) / 15.0f : 0.0f;
        REQUIRE(std::fabs(again[k] - (fader.atFrame(start + static_cast<int64_t>(k + 1) * kStep) + offset * left)) < 2e-6f);
    }
    for (size_t k = 1; k < again.size(); ++k) REQUIRE(std::fabs(again[k] - again[k - 1]) < 0.8f / 15.0f + 1e-3f);  // no step
    CHECK(rig.renderer().automationLate() == 0);
}

TEST_CASE("while the transport is stopped every follower rests at the stopped playhead's place", "[automation][renderer][stopped]") {
    // The monitored input sounds through the armed track's strip and the master while stopped (013's rule 7): with
    // the values the controls show at the playhead.
    AutomationRig rig;
    tembra::ClipSource* silent = rig.h.addSource(kLongSource, constant(0.0f));
    rig.h.arrange({{0, silent, 0.0, 0, kLongSource}}, 2);
    const Told fader(plainVolume(0), {linearPoint(0.0, 0.2f), linearPoint(4.0, 1.0f)});
    const Told master(masterVolume(0), {linearPoint(2.0, 1.0f), linearPoint(4.0, 0.5f)});
    fader.sendTo(rig);
    master.sendTo(rig);
    rig.h.arm(1, 0);
    rig.renderer().setArmedTrack(0);
    rig.renderer().setMonitor(true);
    rig.h.seek(1 * 24000);
    std::vector<float> out = withInput(rig, 4800, 256, 0.25f);  // the monitor's own fade is over
    CHECK(std::fabs(out.back() - 0.25f * 0.4f * 1.0f) < 1e-6f);
    CHECK(rig.renderer().followerForTest(0).steps() == 0);  // at rest: no stepped strip while stopped
    // The playhead is put elsewhere: the values of that place, reached as a setter's are and not at once.
    rig.h.seek(3 * 24000);
    out = withInput(rig, 2400, 256, 0.25f);
    CHECK(std::fabs(out[0] - 0.25f * 0.4f) < 0.01f);
    CHECK(out[240] > out[0] + 0.01f);
    CHECK(std::fabs(out.back() - 0.25f * 0.8f * 0.75f) < 1e-6f);
    for (size_t i = 1; i < out.size(); ++i) REQUIRE(std::fabs(out[i] - out[i - 1]) < 1e-3f);
    // Play from there is no jump: the followers already rest at that place.
    rig.play();
    out = withInput(rig, 960, 256, 0.25f);
    for (size_t i = 0; i < out.size(); ++i) {
        const int64_t frame = 3 * 24000 + static_cast<int64_t>(i) + 1;
        REQUIRE(std::fabs(out[i] - 0.25f * fader.atFrame(frame) * master.atFrame(frame)) < 2e-6f);
    }
}

TEST_CASE("the 5 ms tail of a pause is rendered with the values of its own frames", "[automation][renderer][pause]") {
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.25f));
    rig.h.arrange({{0, tone, 0.0, 0, kLongSource}}, 2);
    const Told fader(plainVolume(0), {linearPoint(0.0, 0.2f), linearPoint(1.0, 1.0f)});  // steep: 0.8 in half a second
    fader.sendTo(rig);
    rig.play();
    (void)rig.render(9600, 256);
    rig.renderer().pause();
    const std::vector<float> out = rig.render(512, 256);
    REQUIRE(rig.renderer().starvation() == 0);
    const uint32_t release = 240;  // 5 ms
    for (uint32_t i = 0; i < release; ++i) {
        // The curve goes on through the tail, under the release's own fade.
        const float fade = static_cast<float>(release - i) / static_cast<float>(release);
        REQUIRE(std::fabs(out[i] - 0.25f * fader.atFrame(9600 + static_cast<int64_t>(i) + 1) * fade) < 2e-6f);
    }
    CHECK(fader.atFrame(9600 + 240) - fader.atFrame(9600) > 0.007f);  // the tail's own frames differ from the pause's
    for (uint32_t i = release; i < 512; ++i) REQUIRE(out[i] == 0.0f);
}

TEST_CASE("frames before zero lie before every point", "[automation][renderer][countin]") {
    // A count-in of one bar before a take at the project's start: the clock runs from -96 000. The monitored input
    // sounds through the armed track's strip, whose curve has its first point after the start.
    AutomationRig rig;
    tembra::ClipSource* silent = rig.h.addSource(kLongSource, constant(0.0f));
    rig.h.arrange({{1, silent, 0.0, 0, kLongSource}}, 2);
    const Told fader(plainVolume(0), {linearPoint(0.5, 0.3f), linearPoint(1.5, 0.9f)});
    fader.sendTo(rig);
    tembra::CaptureSource& capture = rig.h.arm(1, 0);
    rig.renderer().setArmedTrack(0);
    rig.renderer().setMonitor(true);
    (void)withInput(rig, 4800, 256, 0.25f);
    capture.beginTake();
    const int64_t preRoll = 4 * 24000;
    rig.renderer().requestRecordStart(0, preRoll);
    const std::vector<float> countIn = withInput(rig, static_cast<uint32_t>(preRoll), 256, 0.25f);
    REQUIRE(rig.renderer().record().frame == -256);  // the last block of the count-in began there
    for (size_t i = 480; i < countIn.size(); ++i) REQUIRE(countIn[i] == 0.25f * 0.3f);  // the first point's value, at rest
    CHECK(rig.renderer().followerForTest(0).steps() == 0);
    // And on through zero into the curve.
    const std::vector<float> take = withInput(rig, 2 * 24000, 256, 0.25f);
    for (size_t i = 0; i < take.size(); ++i) REQUIRE(std::fabs(take[i] - 0.25f * fader.atFrame(static_cast<int64_t>(i) + 1)) < 2e-6f);
    CHECK(take.back() == 0.25f * 0.9f);
}

TEST_CASE("a tempo change keeps every point on its beat, and a change of the time signature moves none", "[automation][renderer][tempo]") {
    // FR-049: 124, then 160, then 90 BPM, then three beats to the bar. The fader's curve lies on beats; at every
    // block's end the strip holds the curve's value at the playhead's beat, and no change of tempo is heard as a step.
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.25f));
    rig.h.arrange({{0, tone, 0.0, 0, kLongSource}}, 2);
    const Told fader(plainVolume(0), {linearPoint(0.0, 0.1f), linearPoint(4.0, 0.9f), linearPoint(4.0, 0.3f), linearPoint(12.0, 0.8f)});
    fader.sendTo(rig);
    tembra::TempoMap tempo = tempoOf(124.0);
    rig.renderer().setTempo(tempo);
    rig.h.play(tempo);
    int64_t frame = 0;
    float last = 0.0f;
    bool first = true;
    const auto run = [&](uint32_t blocks) {
        for (uint32_t k = 0; k < blocks; ++k) {
            (void)rig.render(kStep, kStep);
            frame += kStep;
            const double beats = static_cast<double>(frame) / tempo.framesPerBeat();
            const float held = rig.renderer().stripGainForTest(0);
            // The sudden change at beat 4 is spread over 10 ms: there the strip is within the change's size of the curve.
            const bool spreading = beats >= 4.0 && beats < 4.0 + 512.0 / tempo.framesPerBeat();
            if (std::fabs(held - fader.at(beats)) > (spreading ? 0.6f : 2e-5f)) FAIL("beat " << beats << ": the strip holds " << held << ", the curve says " << fader.at(beats));
            if (!first && std::fabs(held - last) > 0.6f / 15.0f + 1e-3f) FAIL("a step of " << held - last << " at beat " << beats);
            last = held;
            first = false;
        }
    };
    const auto change = [&](const tembra::TempoMap& next) {
        // The playhead keeps its beat: its frame is the beat's frame under the new tempo, as the renderer puts it.
        const double beats = tempo.frameToBeats(frame);
        tempo = next;
        frame = tempo.beatsToFrame(beats);
        rig.renderer().setTempo(tempo);
    };
    run(1500);  // 48 000 frames at 124: a little over two beats
    CHECK(static_cast<double>(frame) / tempo.framesPerBeat() > 2.0);
    change(tempoOf(160.0));
    run(1500);  // through the sudden change at beat 4
    CHECK(static_cast<double>(frame) / tempo.framesPerBeat() > 4.5);
    change(tempoOf(90.0));
    run(1500);
    const float before = rig.renderer().stripGainForTest(0);
    change(tempoOf(90.0, 3));  // the signature: a beat is as long as it was
    (void)rig.render(kStep, kStep);
    frame += kStep;
    CHECK(std::fabs(rig.renderer().stripGainForTest(0) - fader.at(static_cast<double>(frame) / tempo.framesPerBeat())) < 2e-5f);
    CHECK(std::fabs(rig.renderer().stripGainForTest(0) - before) < 1e-3f);
    run(1500);
    CHECK(static_cast<double>(frame) / tempo.framesPerBeat() > 7.5);
    CHECK(rig.renderer().record().frame == frame - kStep);  // the test and the renderer agree on where the playhead is
    CHECK(rig.renderer().automationLate() == 0);
}

TEST_CASE("a point beyond the end of the last clip is followed by playback that runs past the end", "[automation][renderer]") {
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.25f));
    rig.h.arrange({{0, tone, 0.0, 0, 24000}}, 2);  // one beat
    const Told master(masterVolume(0), {linearPoint(2.0, 1.0f), linearPoint(3.0, 0.25f)});
    master.sendTo(rig);
    rig.play();
    const std::vector<float> trace = traced(rig, 4 * 750, [&rig] { return rig.renderer().masterGainForTest(); });
    for (uint32_t k = 0; k < trace.size(); ++k) REQUIRE(std::fabs(trace[k] - master.atFrame(static_cast<int64_t>(k + 1) * kStep)) < 2e-6f);
    CHECK(trace[750 - 1] == 1.0f);
    CHECK(std::fabs(trace[1875 - 1] - 0.625f) < 2e-6f);  // beat 2.5, a beat and a half after the clip's end
    CHECK(trace.back() == 0.25f);
    CHECK(rig.renderer().followerForTest(TEMBRA_MIXER_MASTER_INDEX).steps() >= 750);
}

TEST_CASE("automation_late stays zero, and a table that arrives with a sudden change behind the playhead is not counted", "[automation][renderer][late]") {
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.25f));
    rig.h.arrange({{0, tone, 0.0, 0, kLongSource}}, 2);
    const Told stepped(plainVolume(0), {linearPoint(0.0, 0.25f), linearPoint(1.0, 0.25f), linearPoint(1.0, 0.75f)});
    stepped.sendTo(rig);
    rig.play();
    // The sudden change at beat 1 begins on its sample, at a block size that does not divide its frame.
    const std::vector<float> out = rig.render(2 * 24000, 250);
    REQUIRE(rig.renderer().starvation() == 0);
    CHECK(out[24000 - 1] == 0.25f * 0.25f);
    CHECK(out[24000] > 0.25f * 0.25f);
    CHECK(std::fabs(out[24000 + kCorrection - 1] - 0.25f * 0.75f) < 2e-6f);
    CHECK(rig.renderer().automationLate() == 0);
    // Another curve arrives whose sudden change, at beat 1.5, the playhead has passed: a changed entry (rule 9). The
    // strip goes to the new curve's value over 10 ms, and nothing is counted as late.
    const Told late(plainVolume(0), {linearPoint(0.0, 0.75f), linearPoint(1.5, 0.75f), linearPoint(1.5, 0.3f)});
    late.sendTo(rig);
    const std::vector<float> after = rig.render(4800, 250);
    CHECK(std::fabs(after[0] - 0.25f * 0.75f) < 0.25f * 0.45f / static_cast<float>(kCorrection) + 1e-6f);
    for (size_t i = 1; i < after.size(); ++i) REQUIRE(std::fabs(after[i] - after[i - 1]) < 0.25f * 0.45f / static_cast<float>(kCorrection) + 1e-6f);
    CHECK(std::fabs(after[kCorrection] - 0.25f * 0.3f) < 2e-6f);
    CHECK(rig.renderer().automationLate() == 0);
    CHECK(rig.state().applied == rig.state().published);
}

// --- automation_late counts (rule 13) ------------------------------------------------------------------------------------

namespace {

/** The places of [frames] at the rig's tempo as sudden changes of a plain scale: from 0.25 up, another value after each. */
std::vector<tembra_automation_point> suddenAt(std::initializer_list<int64_t> frames, float low = 0.0f, float high = 1.0f) {
    static constexpr float kShares[] = {0.25f, 0.5f, 0.75f, 0.4f, 0.9f};
    const auto value = [low, high](size_t i) { return low + (high - low) * kShares[i % 5]; };
    std::vector<tembra_automation_point> points{linearPoint(0.0, value(0), low, high)};
    size_t i = 0;
    for (const int64_t frame : frames) {
        const double beats = static_cast<double>(frame) / kBeat;
        points.push_back(linearPoint(beats, value(i), low, high));
        points.push_back(linearPoint(beats, value(i + 1), low, high));
        ++i;
    }
    return points;
}

/** A rig with one long tone of 0.25 on track 0. */
struct ToneRig : AutomationRig {
    ToneRig() {
        tembra::ClipSource* tone = h.addSource(kLongSource, constant(0.25f));
        h.arrange({{0, tone, 0.0, 0, kLongSource}}, 2);
    }
};

/**
 * Plays a tone whose fader has sudden changes at the frames [changes] up to frame 24 000, holds the strip's follower
 * back for [held] samples and plays a thousand frames on: what automation_late reads then. [heard] takes those
 * thousand frames.
 */
uint32_t lateOfStrip(std::initializer_list<int64_t> changes, uint32_t held, std::vector<float>* heard = nullptr) {
    ToneRig rig;
    rig.set(plainVolume(0), suddenAt(changes));
    rig.play();
    (void)rig.render(24000, 250);
    REQUIRE(rig.renderer().automationLate() == 0);
    if (held != 0) rig.renderer().holdFollowerBackForTest(0, held);
    const std::vector<float> out = rig.render(1000, 250);
    REQUIRE(rig.renderer().starvation() == 0);
    if (heard != nullptr) *heard = out;
    return rig.renderer().automationLate();
}

/** A distortion that is its output level alone (see the block sizes' case), first in track 0's rack. */
uint32_t levelEffect(AutomationRig& rig) {
    using namespace tembra::fx;
    std::vector<float> values(paramCount(TEMBRA_EFFECT_DISTORTION));
    for (uint32_t i = 0; i < values.size(); ++i) values[i] = paramRange(TEMBRA_EFFECT_DISTORTION, i).fallback;
    values[distortion::kDrive] = 0.0f;
    values[distortion::kToneHz] = 20000.0f;
    values[distortion::kMix] = 0.0f;
    uint32_t handle = 0;
    REQUIRE(rig.pool->create(TEMBRA_EFFECT_DISTORTION, values.data(), static_cast<uint32_t>(values.size()), handle) == TEMBRA_OK);
    REQUIRE(rig.pool->setRack(0, &handle, 1) == TEMBRA_OK);
    return handle;
}

/** The curve of that effect's output level with sudden changes at [changes]. */
void sendLevel(AutomationRig& rig, uint32_t handle, std::initializer_list<int64_t> changes) {
    using namespace tembra::fx;
    const ParamRange range = paramRange(TEMBRA_EFFECT_DISTORTION, distortion::kOutputDb);
    rig.set(curve(0, TEMBRA_AUTOMATION_EFFECT, 0, handle, distortion::kOutputDb, TEMBRA_LAW_LINEAR, range.min, range.max), suddenAt(changes, range.min, range.max));
}

}  // namespace

TEST_CASE("automation_late counts each sudden change a strip that is held back writes more than 48 frames after its place", "[automation][renderer][late]") {
    // The counter can count. A follower is held back for 96 samples from frame 24 000 through the tests' seam: its
    // ramps run on as they stand and its next step is aimed at frame 24 096. A sudden change it passed on the way is
    // written there for the first time, as many frames late as its place lies behind.
    SECTION("without the seam the change begins on its sample and nothing is counted") {
        std::vector<float> heard;
        CHECK(lateOfStrip({24010}, 0, &heard) == 0);
        CHECK(heard[9] == 0.25f * 0.25f);
        CHECK(heard[10] > 0.25f * 0.25f);
    }
    SECTION("one change, 86 frames late") {
        std::vector<float> heard;
        CHECK(lateOfStrip({24010}, 96, &heard) == 1);
        for (size_t i = 0; i < 96; ++i) REQUIRE(heard[i] == 0.25f * 0.25f);  // the value before, for as long as it was held
        CHECK(heard[96] > 0.25f * 0.25f);                                       // and the first value after the change
    }
    SECTION("two changes, 86 and 66 frames late, and a third within the bound") {
        CHECK(lateOfStrip({24010, 24030}, 96) == 2);
        CHECK(lateOfStrip({24010, 24030, 24070}, 96) == 2);
        CHECK(lateOfStrip({24070}, 96) == 0);
    }
    SECTION("more than 48 frames: 49 are late, 47 are not") {
        CHECK(lateOfStrip({24047}, 96) == 1);
        CHECK(lateOfStrip({24049}, 96) == 0);
    }
    SECTION("a change the held follower did not pass is written on its sample") {
        std::vector<float> heard;
        CHECK(lateOfStrip({24200}, 96, &heard) == 0);
        CHECK(heard[199] == 0.25f * 0.25f);
        CHECK(heard[200] > 0.25f * 0.25f);
    }
    SECTION("the pan's change and the fader's at one place are two") {
        ToneRig rig;
        rig.set(plainVolume(0), suddenAt({24010}));
        rig.set(pan(0, 0), suddenAt({24010}, -1.0f, 1.0f));
        rig.play();
        (void)rig.render(24000, 250);
        rig.renderer().holdFollowerBackForTest(0, 96);
        (void)rig.render(1000, 250);
        CHECK(rig.renderer().automationLate() == 2);
        (void)rig.render(24000, 250);
        CHECK(rig.renderer().automationLate() == 2);  // counted once, and kept
    }
    SECTION("the master is a strip with one side") {
        ToneRig rig;
        rig.set(masterVolume(0), suddenAt({24010, 24030}));
        rig.play();
        (void)rig.render(24000, 250);
        rig.renderer().holdFollowerBackForTest(TEMBRA_MIXER_MASTER_INDEX, 96);
        (void)rig.render(1000, 250);
        CHECK(rig.renderer().automationLate() == 2);
    }
    SECTION("a ramp passed by a held follower is no sudden change") {
        ToneRig rig;
        rig.set(plainVolume(0), {linearPoint(0.0, 0.25f), linearPoint(1.0, 0.25f), linearPoint(1.002, 0.75f)});
        rig.play();
        (void)rig.render(24000, 250);
        rig.renderer().holdFollowerBackForTest(0, 96);
        (void)rig.render(1000, 250);
        CHECK(rig.renderer().automationLate() == 0);
    }
}

TEST_CASE("automation_late counts a sudden change an effect's feed that is held back gives more than 48 frames after its place", "[automation][renderer][late][effects]") {
    // The same through the other kind of follower: the feed is not asked at the ticks of 96 frames, and the change of
    // the output level at frame 24 010 is given at the tick at 24 096. The count goes from the feed through its rack
    // to the renderer.
    const auto late = [](std::initializer_list<int64_t> changes, uint32_t held) {
        ToneRig rig;
        const uint32_t handle = levelEffect(rig);
        sendLevel(rig, handle, changes);
        rig.play();
        (void)rig.render(24000, 250);
        REQUIRE(rig.renderer().automationLate() == 0);
        if (held != 0) rig.pool->slot(EffectPool::slotOf(handle)).feed.holdBackForTest(held);
        (void)rig.render(1000, 250);
        REQUIRE(rig.renderer().starvation() == 0);
        return rig.renderer().automationLate();
    };
    CHECK(late({24010}, 0) == 0);
    CHECK(late({24010}, 96) == 1);
    CHECK(late({24010, 24030}, 96) == 2);
    CHECK(late({24090}, 96) == 0);   // six frames behind the tick that gives it
    CHECK(late({24200}, 96) == 0);   // not passed while held
}

TEST_CASE("the same lateness through a table that arrived behind the playhead, a seek or a sleep counts nothing", "[automation][renderer][late]") {
    // Rule 13 counts what a sounding follower had before it in the applied table and wrote late. In each of these the
    // first value after the change is written a hundred frames after its place, and by the rules: nothing is counted.
    SECTION("a table that arrives with the change a hundred frames behind the playhead is a changed entry") {
        ToneRig rig;
        const uint32_t handle = levelEffect(rig);
        rig.set(plainVolume(0), suddenAt({}));
        sendLevel(rig, handle, {});
        rig.play();
        (void)rig.render(24110, 250);
        rig.set(plainVolume(0), suddenAt({24010}));
        sendLevel(rig, handle, {24010});
        const float before = rig.renderer().stripGainForTest(0);
        (void)rig.render(250, 250);
        CHECK(before == 0.25f);
        CHECK(rig.renderer().stripGainForTest(0) > 0.25f);  // on its way to the value after the change
        (void)rig.render(2000, 250);
        CHECK(rig.renderer().stripGainForTest(0) == 0.5f);
        CHECK(rig.renderer().automationLate() == 0);
    }
    SECTION("so it is with the follower held back while the table arrives") {
        ToneRig rig;
        rig.set(plainVolume(0), {linearPoint(0.0, 0.25f), linearPoint(8.0, 0.75f)});  // moving: the strip is rendered in steps
        rig.play();
        (void)rig.render(24110, 250);
        rig.renderer().holdFollowerBackForTest(0, 96);
        rig.set(plainVolume(0), suddenAt({24010}));
        (void)rig.render(2000, 250);
        CHECK(rig.renderer().automationLate() == 0);
    }
    SECTION("a seek to a hundred frames after the change is a jump of the place") {
        ToneRig rig;
        const uint32_t handle = levelEffect(rig);
        rig.set(plainVolume(0), suddenAt({48010}));
        rig.set(masterVolume(0), suddenAt({48010}));
        sendLevel(rig, handle, {48010});
        rig.play();
        (void)rig.render(12000, 250);
        rig.h.seek(48110);
        (void)rig.render(250, 250);
        CHECK(rig.renderer().stripGainForTest(0) > 0.25f);  // sounding: taken up by a correction
        (void)rig.render(4000, 250);
        CHECK(rig.renderer().stripGainForTest(0) == 0.5f);
        CHECK(rig.renderer().masterGainForTest() == 0.5f);
        CHECK(rig.renderer().automationLate() == 0);
    }
    SECTION("a strip that slept through the change starts from the value after it") {
        AutomationRig rig;
        tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.25f));
        rig.h.arrange({{0, tone, 24110.0 / kBeat, 0, kLongSource}}, 2);
        rig.set(plainVolume(0), suddenAt({24010}));
        rig.play();
        const std::vector<float> out = rig.render(26000, 250);
        CHECK(out[24109] == 0.0f);
        CHECK(out[24110] == 0.25f * 0.5f);
        CHECK(rig.renderer().automationLate() == 0);
    }
}

// --- A sudden change on a frame whose place rounds below it (rules 8 to 10) -------------------------------------------

TEST_CASE("a sudden change on a frame whose own place rounds to just before it is still taken up over 10 ms", "[automation][renderer][place]") {
    // At 130 BPM a beat is 22 153.846... frames. Beat 3.25 is frame 72 000 to the last bit, but the place of frame
    // 72 000, 72 000 / 22 153.846..., comes out one step of a double below 3.25: the frame the change is on lies
    // before the change by its own place. (So it is for a point on a quarter of a beat in every eighth bar or so at
    // 84, 124, 130, 170 and 174 BPM.) The change still belongs to that frame (rule 8): a strip's correction of 480
    // frames starts on it (rule 9), and an effect's way to the new value at the tick before it (rule 10).
    const tembra::TempoMap tempo = tempoOf(130.0);
    const int64_t place = 72000;
    REQUIRE(3.25 * tempo.framesPerBeat() == 72000.0);
    REQUIRE(72000.0 / tempo.framesPerBeat() < 3.25);

    SECTION("a strip") {
        ToneRig rig;
        rig.renderer().setTempo(tempo);
        rig.set(plainVolume(0), {linearPoint(0.0, 0.25f), linearPoint(3.25, 0.25f), linearPoint(3.25, 0.75f)});
        rig.h.play(tempo);
        const std::vector<float> out = rig.render(73000, 250);
        REQUIRE(rig.renderer().starvation() == 0);
        CHECK(out[place - 1] == 0.25f * 0.25f);
        for (uint32_t k = 0; k < kCorrection; ++k) {
            const float line = 0.25f + 0.5f * static_cast<float>(k + 1) / static_cast<float>(kCorrection);
            if (std::fabs(out[place + k] - 0.25f * line) > 2e-6f) FAIL("frame " << place + k << " holds " << out[place + k] / 0.25f << ", the correction's line " << line);
        }
        CHECK(out[place + kCorrection] == 0.25f * 0.75f);
        CHECK(rig.renderer().automationLate() == 0);
    }
    SECTION("an effect") {
        using namespace tembra::fx;
        ToneRig rig;
        rig.renderer().setTempo(tempo);
        const uint32_t handle = levelEffect(rig);
        const ParamRange range = paramRange(TEMBRA_EFFECT_DISTORTION, distortion::kOutputDb);
        const auto db = [&range](double beats, float value) { return linearPoint(beats, value, range.min, range.max); };
        rig.set(curve(0, TEMBRA_AUTOMATION_EFFECT, 0, handle, distortion::kOutputDb, TEMBRA_LAW_LINEAR, range.min, range.max), {db(0.0, -12.0f), db(3.25, -12.0f), db(3.25, -6.0f)});
        rig.h.play(tempo);
        const std::vector<float> out = rig.render(76000, 250);
        REQUIRE(rig.renderer().starvation() == 0);
        const auto levelAt = [&out](int64_t frame) { return 20.0 * std::log10(static_cast<double>(out[static_cast<size_t>(frame)]) / 0.25); };
        CHECK(std::fabs(levelAt(place - 40) + 12.0) < 0.01);
        // Frame 72 000 is a control tick (2 250 x 32). The level goes from -12 dB to -6 dB as it does under a hand,
        // from the tick before it: each control period carries the smoother's part of what is left, none more than
        // the first, and the level is on the curve in the end.
        double left = 6.0;
        for (int64_t frame = place - 32; frame < place + 960; frame += 32) {
            const double step = levelAt(frame + 32) - levelAt(frame);
            if (step > 6.0 * kSmootherPart * 1.02) FAIL("the level rose by " << step << " dB in the control period from frame " << frame);
            left -= left * kSmootherPart;
            // A period's value is reached on the period's last sample: the next one is already on its way.
            if (std::fabs(levelAt(frame + 31) + 6.0 + left) > 0.01) FAIL("the level is " << levelAt(frame + 31) << " dB at frame " << frame + 31 << ", " << left << " dB of the way are left");
        }
        CHECK(std::fabs(levelAt(place - 32 + kSettled) + 6.0) < 0.02 * 6.0);
        CHECK(std::fabs(levelAt(place + 3900) + 6.0) < 0.001);
        CHECK(rig.renderer().automationLate() == 0);
    }
    SECTION("a playhead that stands on that frame, and play from it") {
        // Rule 12: what sounds through the strip while the transport stands there (the monitored input) has the value
        // after the change, which is what the control shows at beat 3.25; and play from there begins on it (FR-048).
        AutomationRig rig;
        rig.renderer().setTempo(tempo);
        tembra::ClipSource* silent = rig.h.addSource(kLongSource, constant(0.0f));
        rig.h.arrange({{0, silent, 0.0, 0, kLongSource}}, 2);
        rig.set(plainVolume(0), {linearPoint(0.0, 0.25f), linearPoint(3.25, 0.25f), linearPoint(3.25, 0.75f)});
        rig.set(masterVolume(0), {linearPoint(0.0, 1.0f), linearPoint(3.25, 1.0f), linearPoint(3.25, 0.5f)});
        rig.h.arm(1, 0);
        rig.renderer().setArmedTrack(0);
        rig.renderer().setMonitor(true);
        rig.h.seek(place);
        std::vector<float> out = withInput(rig, 4800, 256, 0.25f);
        CHECK(out.back() == 0.25f * 0.75f * 0.5f);
        rig.h.play(tempo);
        out = withInput(rig, 960, 256, 0.25f);
        for (size_t i = 0; i < out.size(); ++i) REQUIRE(out[i] == 0.25f * 0.75f * 0.5f);
        CHECK(rig.renderer().automationLate() == 0);
    }
}
