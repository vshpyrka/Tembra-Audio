// What the automation tests share (feature 015; contracts/engine-c-abi-v13.md): curves and points in the ABI's own
// structs, built in a line, and the whole engine behind the C ABI on the fake device, where the test pulls the output
// as a platform callback would.
#ifndef TEMBRA_TESTS_AUTOMATION_HARNESS_H
#define TEMBRA_TESTS_AUTOMATION_HARNESS_H

#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cstdint>
#include <memory>
#include <vector>

#include "automation/automation_host.h"
#include "core/engine_core.h"
#include "effects/effect_pool.h"
#include "fake_audio_device.h"
#include "renderer_harness.h"
#include "tembra_engine.h"

namespace tembra::autofx {

/** A point at [beats] with [value], whose travel is [travel] and whose stretch is straight unless a bend is given. */
inline tembra_automation_point point(double beats, float value, float travel, float bendX = 0.5f, float bendY = 0.5f) {
    tembra_automation_point p{};
    p.beats = beats;
    p.value = value;
    p.travel = travel;
    p.bend_x = bendX;
    p.bend_y = bendY;
    return p;
}

/** A point of a linear setting between [low] and [high]: the travel is the value's place in the range. */
inline tembra_automation_point linearPoint(double beats, float value, float low = 0.0f, float high = 1.0f) {
    return point(beats, value, (value - low) / (high - low));
}

/** The header of a curve of [count] points with a linear law from [low] to [high]. */
inline tembra_automation_curve curve(uint32_t target, uint32_t kind, uint32_t count, uint32_t effect = 0, uint32_t param = 0, uint32_t law = TEMBRA_LAW_LINEAR, float low = 0.0f,
                                     float high = 1.0f) {
    tembra_automation_curve c{};
    c.target = target;
    c.kind = kind;
    c.effect = effect;
    c.param = param;
    c.law = law;
    c.low = low;
    c.high = high;
    c.point_count = count;
    return c;
}

/** A track's volume by the fader's law: the points carry a linear gain and the fader's travel. */
inline tembra_automation_curve volume(uint32_t target, uint32_t count) { return curve(target, TEMBRA_AUTOMATION_VOLUME, count, 0, 0, TEMBRA_LAW_FADER, 0.0f, 0.0f); }

/** A track's pan: linear from -1 to 1. */
inline tembra_automation_curve pan(uint32_t target, uint32_t count) { return curve(target, TEMBRA_AUTOMATION_PAN, count, 0, 0, TEMBRA_LAW_LINEAR, -1.0f, 1.0f); }

/** The master's volume: linear from 0 to 1. */
inline tembra_automation_curve masterVolume(uint32_t count) { return curve(TEMBRA_MIXER_MASTER_INDEX, TEMBRA_AUTOMATION_VOLUME, count); }

/**
 * The renderer alone at 48 kHz and 120 BPM (a beat is 24 000 frames), through the harness of transport_renderer_test,
 * with an effect pool and an automation host of its own beside it, as EngineCore wires them: every block is the
 * test's own.
 */
struct AutomationRig {
    static constexpr double kFramesPerBeat = 24000.0;

    std::unique_ptr<tembra::fx::EffectPool> pool = std::make_unique<tembra::fx::EffectPool>();  // before the harness: the racks read it
    tembra::automation::AutomationHost host;
    tembra::harness::Harness h;

    AutomationRig() {
        pool->open(tembra::harness::kRate);
        h.renderer().setEffects(pool.get());
        h.renderer().setAutomation(&host);
        h.renderer().setTempo(tembra::harness::tempoOf(120.0));
        host.open(&h.renderer().arrangementSerial());
    }

    ~AutomationRig() {
        h.renderer().silence();  // the followers and the racks let go before the host and the pool free
        host.close();
        pool->close();
    }

    AutomationRig(const AutomationRig&) = delete;
    AutomationRig& operator=(const AutomationRig&) = delete;

    tembra::TransportRenderer& renderer() { return h.renderer(); }

    /** tembra_automation_set behind its state check. */
    void set(tembra_automation_curve header, const std::vector<tembra_automation_point>& points) {
        header.point_count = static_cast<uint32_t>(points.size());
        REQUIRE(host.set(&header, points.data()) == TEMBRA_OK);
    }

    /** The setting of [header] has no curve from here on. */
    void remove(tembra_automation_curve header) {
        header.point_count = 0;
        REQUIRE(host.set(&header, nullptr) == TEMBRA_OK);
    }

    void play() { h.play(tembra::harness::tempoOf(120.0)); }

    tembra_automation_state state() const {
        tembra_automation_state out{};
        host.read(out);
        return out;
    }

    std::vector<float> render(uint32_t frames, uint32_t block = 256) { return h.render(frames, block); }
    std::vector<float> renderStereo(uint32_t frames, uint32_t block = 256) { return h.renderStereo(frames, block); }
};

/**
 * The engine behind the C ABI on a fake device at 48 kHz: idle, then an open transport with [tracks] tracks at unity
 * and 120 BPM in 4/4. The transport is closed when the session ends.
 */
struct AutomationSession {
    tembra::FakeAudioDevice* fake = nullptr;

    explicit AutomationSession(uint32_t tracks = 2, bool open = true) {
        tembra_transport_close();
        tembra_tuner_stop();
        tembra_tone_stop();
        tembra_metronome_stop();
        auto device = std::make_unique<tembra::FakeAudioDevice>();
        fake = device.get();
        tembra::EngineCore::instance().setDevice(std::move(device));
        if (!open) return;
        this->open(tracks);
    }

    ~AutomationSession() {
        tembra_transport_pause();
        if (fake != nullptr && tembra_audio_state() == TEMBRA_AUDIO_TRANSPORT) pull(512);  // the release, so the close does not wait for it
        tembra_transport_close();
    }

    AutomationSession(const AutomationSession&) = delete;
    AutomationSession& operator=(const AutomationSession&) = delete;

    void open(uint32_t tracks = 2) {
        tembra_transport_config config{};
        REQUIRE(tembra_transport_open(&config) == TEMBRA_OK);
        arrange(tracks);
        REQUIRE(tembra_transport_set_tempo(120, 4, 4) == TEMBRA_OK);
    }

    /** A new arrangement of [tracks] tracks at unity, without clips. */
    void arrange(uint32_t tracks) {
        auto arrangement = std::make_unique<tembra_arrangement>();
        arrangement->track_count = tracks;
        for (uint32_t t = 0; t < tracks; ++t) {
            arrangement->tracks[t].gain_linear = 1.0f;
            arrangement->tracks[t].audible = 1;
        }
        REQUIRE(tembra_transport_set_arrangement(arrangement.get()) == TEMBRA_OK);
    }

    /** [frames] frames pulled in callbacks of [block]. */
    void pull(uint32_t frames, uint32_t block = 256) {
        std::vector<float> stereo(static_cast<size_t>(block) * 2);
        for (uint32_t done = 0; done < frames;) {
            const uint32_t n = std::min(block, frames - done);
            fake->pullOutput(stereo.data(), n);
            done += n;
        }
    }

    tembra_automation_state state() const {
        tembra_automation_state out{};
        tembra_automation_read(&out);
        return out;
    }

    tembra_audio_health health() const {
        tembra_audio_health out{};
        tembra_engine_audio_health(&out);
        return out;
    }
};

}  // namespace tembra::autofx

#endif  // TEMBRA_TESTS_AUTOMATION_HARNESS_H
