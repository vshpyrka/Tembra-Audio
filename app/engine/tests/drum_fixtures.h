// What the drum tests share (feature 014): the six signatures' grids and a builder for the ABI's drum table. A table is
// 52 504 bytes, so it lives on the heap; the builder writes the ABI struct the host would send.
#ifndef TEMBRA_TESTS_DRUM_FIXTURES_H
#define TEMBRA_TESTS_DRUM_FIXTURES_H

#include <array>
#include <atomic>
#include <cstdint>
#include <cstdio>
#include <memory>
#include <string>
#include <vector>

#include "drums/drum_kits.h"
#include "tembra_engine.h"
#include "wav_fixtures.h"

namespace tembra::drumfx {

/** A signature's grid as the session sends it: the tempo counts the unit note, a step is a sixteenth. */
struct Signature {
    const char* name;
    uint32_t beatsPerBar;
    uint32_t stepsPerBar;
    double beatsPerStep;
};

inline constexpr std::array<Signature, 6> kSignatures{{
    {"4/4", 4, 16, 0.25}, {"3/4", 3, 12, 0.25}, {"6/8", 6, 12, 0.5}, {"2/4", 2, 8, 0.25}, {"5/4", 5, 20, 0.25}, {"7/8", 7, 14, 0.5},
}};

inline constexpr const Signature& kFourFour = kSignatures[0];

enum Sound : uint32_t { kKick = 0, kSnare = 1, kClap = 2, kClosedHat = 3, kOpenHat = 4, kLowTom = 5, kHighTom = 6, kCrash = 7 };

/** A table of [signature]'s grid with no drum track and no clip. */
inline std::unique_ptr<tembra_drum_table> makeTable(const Signature& signature = kFourFour, uint32_t version = 1) {
    auto table = std::make_unique<tembra_drum_table>();
    table->version = version;
    table->steps_per_bar = signature.stepsPerBar;
    table->beats_per_step = signature.beatsPerStep;
    return table;
}

/** Makes track [index] a drum track: every sound at unity and audible. */
inline tembra_drum_track& drumTrack(tembra_drum_table& table, uint32_t index, uint32_t token = 1, uint32_t kit = 0, uint32_t swing = 0) {
    tembra_drum_track& track = table.tracks[index];
    track.is_drum = 1;
    track.token = token;
    track.kit = kit;
    track.swing = swing;
    track.audible_mask = 0xffu;
    for (float& gain : track.gains) gain = 1.0f;
    return track;
}

/** Appends an empty pattern clip of [bars] bars on [track]. */
inline tembra_pattern_clip& addClip(tembra_drum_table& table, uint32_t track, double startBeats, double lengthBeats, double offsetBeats = 0.0, uint32_t bars = 1) {
    tembra_pattern_clip& clip = table.clips[table.clip_count++];
    clip = tembra_pattern_clip{};
    clip.start_beats = startBeats;
    clip.length_beats = lengthBeats;
    clip.offset_beats = offsetBeats;
    clip.track = track;
    clip.bars = bars;
    return clip;
}

inline void setStep(tembra_pattern_clip& clip, uint32_t bar, uint32_t step, uint32_t sound, uint32_t level = TEMBRA_DRUM_NORMAL) {
    const uint32_t shift = 2u * sound;
    clip.steps[bar][step] = static_cast<uint16_t>((clip.steps[bar][step] & ~(3u << shift)) | (level << shift));
}

/** [mono] at [rate] as the bytes of a 16-bit PCM WAV file, the kits' format. */
inline std::vector<uint8_t> wavBytes(const std::vector<float>& mono, uint32_t rate = 48000, uint32_t channels = 1) {
    static std::atomic<uint32_t> counter{0};
    const std::string path = tembra::fixtures::tempPath("tembra-drum-fixture-" + std::to_string(counter.fetch_add(1)) + ".wav");
    std::vector<uint8_t> bytes;
    if (tembra::fixtures::writeWav(path, rate, channels, tembra::fixtures::WavEncoding::Pcm16, mono)) bytes = tembra::fixtures::readFile(path);
    std::remove(path.c_str());
    return bytes;
}

/**
 * The test sound of [kit]'s [sound]: a step up to its own height and a straight fall to nothing, so an output sample
 * names the hit's first frame, its sound and its kit. Heights 0.05 to 0.085 (kit 0), each further kit 0.02 lower;
 * 2 400 frames, the Open Hat 4 800 and the Crash 9 600.
 */
inline std::vector<float> testSound(uint32_t kit, uint32_t sound) {
    const uint32_t frames = sound == kCrash ? 9600u : (sound == kOpenHat ? 4800u : 2400u);
    const float height = 0.05f - 0.02f * static_cast<float>(kit) + 0.005f * static_cast<float>(sound);
    std::vector<float> out(frames);
    for (uint32_t i = 0; i < frames; ++i) out[i] = height * (1.0f - static_cast<float>(i) / static_cast<float>(frames));
    return out;
}

/** Kits 0 and 1 loaded with the test sounds, and the 48 kHz set a renderer at 48 kHz plays from. */
struct TestKits {
    tembra::DrumKits kits;
    const tembra::DrumSampleSet* set = nullptr;

    TestKits() {
        for (uint32_t kit = 0; kit < 2; ++kit) {
            for (uint32_t sound = 0; sound < TEMBRA_DRUM_SOUNDS; ++sound) {
                const std::vector<uint8_t> bytes = wavBytes(testSound(kit, sound));
                kits.load(kit, sound, bytes.data(), static_cast<uint32_t>(bytes.size()));
            }
        }
        set = kits.setFor(48000);
    }

    /** The sound as the slot holds it (16-bit steps of the test sound). */
    const std::vector<float>& pcm(uint32_t kit, uint32_t sound) const { return set->sample(kit, sound)->pcm; }
};

}  // namespace tembra::drumfx

#endif  // TEMBRA_TESTS_DRUM_FIXTURES_H
