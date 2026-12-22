// The two stages the drum tests play on (feature 014): the renderer alone, through the harness of
// transport_renderer_test with the test kits beside it, where every block is the test's own; and the whole engine
// behind the C ABI on the fake device, where the test pulls the output as a platform callback would.
#ifndef TEMBRA_TESTS_DRUM_HARNESS_H
#define TEMBRA_TESTS_DRUM_HARNESS_H

#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cstdint>
#include <memory>
#include <vector>

#include "core/engine_core.h"
#include "drum_fixtures.h"
#include "drums/drum_table.h"
#include "fake_audio_device.h"
#include "renderer_harness.h"
#include "tembra_engine.h"

namespace tembra::drumfx {

/** A renderer at 48 kHz with [tracks] tracks at unity and no clip, the test kits, and the tempo [bpm] in 4/4. */
struct DrumHarness {
    TestKits kits;  // before the harness: the renderer reads the kits until it is gone
    tembra::harness::Harness h;

    explicit DrumHarness(uint32_t tracks = 2, double bpm = 120.0) {
        h.renderer().setDrumKits(kits.set);
        h.renderer().setTempo(tembra::harness::tempoOf(bpm));
        h.arrange({}, tracks);
    }

    tembra::TransportRenderer& renderer() { return h.renderer(); }

    /** What tembra_transport_set_drums does behind its state check. */
    void publish(const tembra_drum_table& table, bool withNextArrangement = false) {
        REQUIRE(tembra::validateDrumTable(table) == TEMBRA_OK);
        h.renderer().setDrums(&table, withNextArrangement);
    }

    /** Left channel of [frames] frames in blocks of [block]. */
    std::vector<float> render(uint32_t frames, uint32_t block = 256) { return h.render(frames, block); }
    std::vector<float> renderStereo(uint32_t frames, uint32_t block = 256) { return h.renderStereo(frames, block); }

    const std::vector<float>& pcm(uint32_t kit, uint32_t sound) const { return kits.pcm(kit, sound); }
};

/** True when no sample from [from] up to [to] (or the end) sounds. */
inline bool silent(const std::vector<float>& samples, size_t from = 0, size_t to = SIZE_MAX) {
    for (size_t i = from; i < std::min(to, samples.size()); ++i) {
        if (samples[i] != 0.0f) return false;
    }
    return true;
}

/**
 * The engine behind the C ABI on a fake device at [rate]: idle, empty kits (the device swap forgets them), then,
 * unless [loadKits] is false, the test kits through tembra_drum_sound_load, an open transport, [tracks] tracks at unity
 * and 120 BPM in 4/4. The transport is closed when the session ends.
 */
struct DrumSession {
    tembra::FakeAudioDevice* fake = nullptr;

    explicit DrumSession(uint32_t tracks = 2, uint32_t rate = 48000, bool loadKits = true) {
        tembra_transport_close();
        tembra_tuner_stop();
        tembra_tone_stop();
        tembra_metronome_stop();
        auto device = std::make_unique<tembra::FakeAudioDevice>();
        device->reportedRate = rate;
        fake = device.get();
        tembra::EngineCore::instance().setDevice(std::move(device));
        if (loadKits) loadTestKits();
        tembra_transport_config config{};
        REQUIRE(tembra_transport_open(&config) == TEMBRA_OK);
        arrange(tracks);
        REQUIRE(tembra_transport_set_tempo(120, 4, 4) == TEMBRA_OK);
    }

    ~DrumSession() {
        tembra_transport_pause();
        if (fake != nullptr && tembra_audio_state() == TEMBRA_AUDIO_TRANSPORT) pull(512);  // the release, so the close does not wait for it
        tembra_transport_close();
    }

    DrumSession(const DrumSession&) = delete;
    DrumSession& operator=(const DrumSession&) = delete;

    static void loadTestKits() {
        for (uint32_t kit = 0; kit < 2; ++kit) {
            for (uint32_t sound = 0; sound < TEMBRA_DRUM_SOUNDS; ++sound) {
                const std::vector<uint8_t> bytes = wavBytes(testSound(kit, sound));
                REQUIRE(tembra_drum_sound_load(kit, sound, bytes.data(), static_cast<uint32_t>(bytes.size())) == TEMBRA_OK);
            }
        }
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

    /** Left channel of [frames] frames pulled in callbacks of [block]. */
    std::vector<float> pull(uint32_t frames, uint32_t block = 256) {
        std::vector<float> left;
        left.reserve(frames);
        std::vector<float> stereo(static_cast<size_t>(block) * 2);
        for (uint32_t done = 0; done < frames;) {
            const uint32_t n = std::min(block, frames - done);
            fake->pullOutput(stereo.data(), n);
            for (uint32_t i = 0; i < n; ++i) left.push_back(stereo[2 * i]);
            done += n;
        }
        return left;
    }

    tembra_drum_state state() const {
        tembra_drum_state out{};
        tembra_drums_read(&out);
        return out;
    }

    tembra_audio_health health() const {
        tembra_audio_health out{};
        tembra_engine_audio_health(&out);
        return out;
    }
};

}  // namespace tembra::drumfx

#endif  // TEMBRA_TESTS_DRUM_HARNESS_H
