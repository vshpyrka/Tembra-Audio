// The pad taps (feature 014; contracts/engine-c-abi-v12.md tembra_drum_trigger and renderer rules 9 and 10): a tap
// starts its voice at the first frame of the next block, stopped or playing; a sound that is not audible is heard when
// tapped; a tap for a track that is not a drum track is dropped; the fifo holds 64; triggers_served counts the voices
// started; while stopped a sounding voice passes its track's rack and strip and the master's rack, and without one the
// stopped path is bit for bit what it was.
#include <catch2/catch_approx.hpp>
#include <catch2/catch_test_macros.hpp>

#include <cstdint>
#include <functional>
#include <initializer_list>
#include <memory>
#include <vector>

#include "drum_fixtures.h"
#include "drum_harness.h"
#include "effects/effect_pool.h"
#include "test_effects.h"

using namespace tembra::drumfx;
using Catch::Approx;
using tembra::harness::kRate;
using tembra::harness::tempoOf;

namespace {

using tembra::fx::EffectPool;
using tembra::testfx::EchoEffect;
using tembra::testfx::GainEffect;
using tembra::testfx::Probe;

constexpr float kRoot2 = 1.41421356f;

/** A table with track 0 as a drum track and nothing to play. */
std::unique_ptr<tembra_drum_table> oneDrumTrack(uint32_t version = 1, uint32_t track = 0) {
    auto table = makeTable(kFourFour, version);
    drumTrack(*table, track);
    return table;
}

/** The drum harness with an effect pool, given to the renderer as the engine core gives it one. */
struct DrumRig {
    std::unique_ptr<EffectPool> pool = std::make_unique<EffectPool>();
    DrumHarness d;

    explicit DrumRig(uint32_t tracks = 2) : d(tracks) {
        pool->open(kRate);
        d.renderer().setEffects(pool.get());
    }
    ~DrumRig() {
        d.renderer().silence();  // the racks drop their effects before the pool frees them, as when a transport closes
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

    /** Stopped blocks: the fades of new racks settle without a sound. */
    void settle() { d.render(2048); }

    /** [frames] stereo frames with the device's input, [input](frame) on one channel, beside each block of 256. */
    std::vector<float> renderInput(uint32_t frames, const std::function<float(uint64_t)>& input) {
        std::vector<float> out;
        std::vector<float> stereo(512);
        std::vector<float> in(256);
        for (uint32_t done = 0; done < frames; done += 256) {
            for (uint32_t i = 0; i < 256; ++i) in[i] = input(fed + i);
            tembra::InputBlock device;
            device.interleaved = in.data();
            device.channels = 1;
            device.frames = 256;
            d.renderer().render(stereo.data(), 256, device);
            fed += 256;
            out.insert(out.end(), stereo.begin(), stereo.end());
        }
        return out;
    }

    uint64_t fed = 0;
};

}  // namespace

TEST_CASE("a tap starts its voice at the first frame of the next block, stopped and playing", "[drums][trigger][renderer]") {
    for (const uint32_t block : tembra::harness::kBlocks) {
        INFO("block " << block);
        DrumHarness d(2);
        d.publish(*oneDrumTrack());
        const std::vector<float>& snare = d.pcm(0, kSnare);
        CHECK(silent(d.render(4 * block, block)));
        CHECK(d.renderer().drumState().triggers_served == 0);

        // Stopped.
        REQUIRE(d.renderer().triggerDrum(0, kSnare, TEMBRA_DRUM_ACCENT));
        std::vector<float> out = d.render(4096, block);
        for (size_t i = 0; i < 4096; ++i) REQUIRE(out[i] == Approx(i < snare.size() ? snare[i] : 0.0f).margin(1e-6));
        CHECK(d.renderer().drumState().triggers_served == 1);

        // Playing, wherever the playhead is: the tap is no hit of a pattern and waits for no step.
        d.h.play(tempoOf(120.0));
        d.render(5 * block, block);
        REQUIRE(d.renderer().triggerDrum(0, kSnare, TEMBRA_DRUM_SOFT));
        out = d.render(4096, block);
        for (size_t i = 0; i < 4096; ++i) REQUIRE(out[i] == Approx(i < snare.size() ? snare[i] * 0.251f : 0.0f).margin(1e-6));
        CHECK(d.renderer().drumState().triggers_served == 2);

        // Two taps of two sounds between two blocks start on the same frame.
        REQUIRE(d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));
        REQUIRE(d.renderer().triggerDrum(0, kCrash, TEMBRA_DRUM_NORMAL));
        out = d.render(block, block);
        CHECK(out[0] == Approx(d.pcm(0, kKick)[0] + d.pcm(0, kCrash)[0] * 0.631f).margin(1e-6));
        CHECK(d.renderer().drumState().triggers_served == 4);
    }
}

TEST_CASE("a tap sent with the pause is heard in the block after the release, not lost in it", "[drums][trigger][renderer]") {
    for (const uint32_t block : {96u, 256u}) {
        INFO("block " << block);
        DrumHarness d(1);
        d.publish(*oneDrumTrack());
        d.h.play(tempoOf(120.0));
        d.render(4 * block, block);
        d.renderer().pause();
        REQUIRE(d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));
        const std::vector<float> out = d.render(4096, block);
        // The release is 240 frames: the tap waits for the first block that begins after it.
        const size_t start = block == 96 ? 288 : 256;
        const std::vector<float>& kick = d.pcm(0, kKick);
        for (size_t i = 0; i < 4096; ++i) {
            const float expected = i >= start && i - start < kick.size() ? kick[i - start] : 0.0f;
            REQUIRE(out[i] == Approx(expected).margin(1e-6));
        }
        CHECK(d.renderer().drumState().triggers_served == 1);
    }
}

TEST_CASE("a sound that is not audible is silent from the pattern and heard when tapped", "[drums][trigger][renderer]") {
    DrumHarness d(1);
    auto table = makeTable(kFourFour, 1);
    tembra_drum_track& track = drumTrack(*table, 0);
    track.audible_mask = 0xffu & ~(1u << kSnare);
    track.gains[kSnare] = 0.5f;
    tembra_pattern_clip& clip = addClip(*table, 0, 0.0, 64.0);
    for (uint32_t step = 0; step < 16; ++step) setStep(clip, 0, step, kSnare, TEMBRA_DRUM_ACCENT);
    d.publish(*table);
    d.h.play(tempoOf(120.0));
    // A sixteenth is 6 000 frames: the pattern's snares at 0 and 6 000 run unheard.
    CHECK(silent(d.render(6144)));
    REQUIRE(d.renderer().triggerDrum(0, kSnare, TEMBRA_DRUM_ACCENT));
    const std::vector<float> out = d.render(2560);
    const std::vector<float>& snare = d.pcm(0, kSnare);
    for (size_t i = 0; i < 2560; ++i) REQUIRE(out[i] == Approx(i < snare.size() ? snare[i] * 0.5f : 0.0f).margin(1e-6));  // at the sound's own level
    CHECK(d.renderer().lateHits() == 0);
}

TEST_CASE("a tap for a track that is not a drum track in the table the callback renders is dropped", "[drums][trigger][renderer]") {
    DrumHarness d(2);
    // Before any table: no track is a drum track.
    REQUIRE(d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));
    CHECK(silent(d.render(512)));
    d.publish(*oneDrumTrack());
    d.render(256);
    REQUIRE(d.renderer().triggerDrum(1, kKick, TEMBRA_DRUM_ACCENT));   // an audio track
    REQUIRE(d.renderer().triggerDrum(40, kKick, TEMBRA_DRUM_ACCENT));  // no track at all
    CHECK(silent(d.render(512)));
    CHECK(d.renderer().drumState().triggers_served == 0);
    CHECK(d.renderer().lateHits() == 0);

    SECTION("a tap sent for the track that was at the index before the table changed it") {
        REQUIRE(d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));  // for token 1
        auto other = makeTable(kFourFour, 2);
        drumTrack(*other, 0, 2);  // another drum track took the place
        d.publish(*other);
        CHECK(silent(d.render(512)));
        CHECK(d.renderer().drumState().triggers_served == 0);
        REQUIRE(d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));  // for token 2
        CHECK(d.render(256)[0] == Approx(d.pcm(0, kKick)[0]).margin(1e-6));
        CHECK(d.renderer().drumState().triggers_served == 1);
    }
    SECTION("a drum track beyond the arrangement's tracks") {
        auto far = makeTable(kFourFour, 2);
        drumTrack(*far, 0);
        drumTrack(*far, 5);
        d.publish(*far);
        REQUIRE(d.renderer().triggerDrum(5, kKick, TEMBRA_DRUM_ACCENT));
        CHECK(silent(d.render(512)));
        CHECK(d.renderer().drumState().triggers_served == 0);
    }
}

TEST_CASE("65 taps without a block between: 64 are served and one is refused", "[drums][trigger][abi]") {
    DrumSession session(1);
    REQUIRE(tembra_transport_set_drums(oneDrumTrack().get(), 0) == TEMBRA_OK);
    session.pull(256);
    for (uint32_t i = 0; i < 64; ++i) REQUIRE(tembra_drum_trigger(0, i % 8, TEMBRA_DRUM_SOFT) == TEMBRA_OK);
    CHECK(tembra_drum_trigger(0, 0, TEMBRA_DRUM_SOFT) == TEMBRA_ERR_STATE);  // the fifo is full: the tap is dropped
    CHECK(session.state().triggers_served == 0);                            // nothing is served before a block
    const std::vector<float> out = session.pull(256);
    CHECK(session.state().triggers_served == 64);
    CHECK(out[0] != 0.0f);
    // Eight taps a sound on one frame: the last one sounds and the one before it releases, two voices a sound.
    CHECK(session.health().drum_voices_max == 16);
    CHECK(session.health().late_hits == 0);
    // The block emptied the fifo.
    CHECK(tembra_drum_trigger(0, 0, TEMBRA_DRUM_SOFT) == TEMBRA_OK);
    session.pull(256);
    CHECK(session.state().triggers_served == 65);
}

TEST_CASE("a tapped voice passes its track's rack and strip, stopped and playing", "[drums][trigger][renderer][effects]") {
    for (const bool playing : {false, true}) {
        INFO((playing ? "playing" : "stopped"));
        DrumRig rig(2);
        rig.d.publish(*oneDrumTrack());
        Probe probe;
        Probe other;
        rig.rack(0, {rig.add(std::make_unique<GainEffect>(&probe), {0.5f})});
        rig.rack(1, {rig.add(std::make_unique<GainEffect>(&other), {0.5f})});
        REQUIRE(rig.d.renderer().mixParams().setTrack(0, 0.5f, 1.0f, true));  // half the level, hard right
        rig.settle();
        if (playing) {
            rig.d.h.play(tempoOf(120.0));
            rig.d.render(1024);
        }
        const int before = other.processCalls;
        REQUIRE(rig.d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));
        const std::vector<float> out = rig.d.renderStereo(4096);
        const std::vector<float>& kick = rig.d.pcm(0, kKick);
        for (size_t i = 0; i < 4096; ++i) {
            REQUIRE(out[2 * i] == 0.0f);
            REQUIRE(out[2 * i + 1] == Approx(i < kick.size() ? kick[i] * 0.5f * 0.5f * kRoot2 : 0.0f).margin(1e-6));
        }
        CHECK(probe.processCalls > 0);
        CHECK(other.processCalls == before);  // the track beside it has nothing to work on
    }
}

TEST_CASE("stopped, a tapped voice rings out through the master's rack and then the racks stand still", "[drums][trigger][renderer][effects]") {
    DrumRig rig(2);
    rig.d.publish(*oneDrumTrack());
    Probe probe;
    rig.rack(TEMBRA_RACK_MASTER_INDEX, {rig.add(std::make_unique<EchoEffect>(1000, 0.5f, &probe))});
    rig.settle();
    CHECK(probe.processCalls == 0);  // stopped and nothing sounds: no rack is processed
    REQUIRE(rig.d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));
    const std::vector<float> out = rig.d.render(8192);
    const std::vector<float>& kick = rig.d.pcm(0, kKick);
    for (size_t i = 0; i < 8192; ++i) {
        const float dry = i < kick.size() ? kick[i] : 0.0f;
        const float echo = i >= 1000 && i - 1000 < kick.size() ? 0.5f * kick[i - 1000] : 0.0f;
        REQUIRE(out[i] == Approx(dry + echo).margin(1e-6));
    }
    // The rack is worked on until its gate has heard half a second of silence and the echo's own ring; then the
    // stopped path is the plain one again and the rack is left alone.
    CHECK(probe.processCalls > 0);
    CHECK(silent(rig.d.render(48000)));
    const int calls = probe.processCalls;
    CHECK(silent(rig.d.render(8192)));
    CHECK(probe.processCalls == calls);
    // The next tap finds a clean rack and sounds as the first did.
    REQUIRE(rig.d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));
    const std::vector<float> again = rig.d.render(4096);
    for (size_t i = 0; i < 4096; ++i) REQUIRE(again[i] == out[i]);
}

TEST_CASE("stopped, a tap does not let the ring a paused track holds out of its rack", "[drums][trigger][renderer][effects]") {
    // Track 1 plays a clip into an echo and the transport is paused inside it: the echo's line holds sound, and it
    // stays there while stopped (013, rule 7). A tap on the drum track beside it works on the drum track's rack and
    // the master's alone.
    DrumRig rig(2);
    tembra::ClipSource* source = rig.d.h.addSource(48000, tembra::harness::constant(0.1f));
    rig.d.h.arrange({{1, source, 0.0, 0, 48000}}, 2);
    rig.d.publish(*oneDrumTrack());
    rig.rack(1, {rig.add(std::make_unique<EchoEffect>(4800, 0.5f))});
    rig.settle();
    rig.d.h.play(tempoOf(120.0));
    rig.d.render(9600);
    rig.d.renderer().pause();
    rig.d.render(1024);
    CHECK(silent(rig.d.render(1024)));
    REQUIRE(rig.d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));
    const std::vector<float> out = rig.d.render(4096);
    const std::vector<float>& kick = rig.d.pcm(0, kKick);
    for (size_t i = 0; i < 4096; ++i) REQUIRE(out[i] == Approx(i < kick.size() ? kick[i] : 0.0f).margin(1e-6));
}

TEST_CASE("without a sounding voice the stopped path is bit for bit what it was", "[drums][trigger][renderer][stopped]") {
    // Two renderers, the same racks, the same monitored input on track 0: one has a drum track beside it and has
    // played a tap to its end, the other has never seen a drum table.
    const auto input = [](uint64_t frame) { return 0.2f * static_cast<float>((frame % 97)) / 97.0f - 0.1f; };
    DrumRig plain(2);
    DrumRig drums(2);
    for (DrumRig* rig : {&plain, &drums}) {
        rig->rack(0, {rig->add(std::make_unique<EchoEffect>(700, 0.5f))});
        rig->rack(TEMBRA_RACK_MASTER_INDEX, {rig->add(std::make_unique<GainEffect>(), {0.8f})});
        rig->d.h.arm(1, 0);
        rig->d.renderer().setArmedTrack(0);
        rig->settle();
    }
    drums.d.publish(*oneDrumTrack(1, 1));
    REQUIRE(drums.d.renderer().triggerDrum(1, kKick, TEMBRA_DRUM_ACCENT));
    std::vector<float> a = plain.renderInput(4096, input);
    std::vector<float> b = drums.renderInput(4096, input);
    CHECK(b[0] == Approx(drums.d.pcm(0, kKick)[0] * 0.8f).margin(1e-6));  // the tap, through the master's rack
    for (const float sample : a) REQUIRE(sample == 0.0f);

    // Nothing sounds: silence, to the bit, with and without the table.
    a = plain.renderInput(2048, input);
    b = drums.renderInput(2048, input);
    for (size_t i = 0; i < a.size(); ++i) REQUIRE((a[i] == 0.0f && b[i] == 0.0f));

    // The monitored input through the track's rack and the master's.
    for (DrumRig* rig : {&plain, &drums}) rig->d.renderer().setMonitor(true);
    a = plain.renderInput(8192, input);
    b = drums.renderInput(8192, input);
    REQUIRE(a == b);
    bool heard = false;
    for (const float sample : a) heard = heard || sample != 0.0f;
    REQUIRE(heard);

    // Monitoring ends: the racks ring out on silence and stand still, the same in both.
    for (DrumRig* rig : {&plain, &drums}) rig->d.renderer().setMonitor(false);
    a = plain.renderInput(48128, input);
    b = drums.renderInput(48128, input);
    REQUIRE(a == b);
    for (size_t i = a.size() - 2048; i < a.size(); ++i) REQUIRE(a[i] == 0.0f);
}
