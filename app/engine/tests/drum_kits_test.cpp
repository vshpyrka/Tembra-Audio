// The drum kits (feature 014; contracts/engine-c-abi-v12.md "tembra_drum_sound_load"): a slot is filled once from a
// WAV file and holds the sound at 48 kHz for the engine's life; a file at another rate is resampled into it; a
// transport that opens at another rate plays from a set of its own, at pitch; a file the decoder refuses, an empty one
// and one longer than six seconds are TEMBRA_ERR_DECODE. The first cases hold the kits themselves, the last ones the
// ABI's function and a transport at 44.1 kHz on the fake device.
#include <catch2/catch_approx.hpp>
#include <catch2/catch_test_macros.hpp>

#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

#include "core/engine_core.h"
#include "drum_fixtures.h"
#include "drum_harness.h"
#include "drums/drum_kits.h"

using namespace tembra::drumfx;
using Catch::Approx;

namespace {

constexpr double kPi = 3.14159265358979323846;

std::vector<float> sine(uint32_t frames, double hz, uint32_t rate, float amplitude = 0.5f) {
    std::vector<float> out(frames);
    for (uint32_t i = 0; i < frames; ++i) out[i] = amplitude * static_cast<float>(std::sin(2.0 * kPi * hz * i / rate));
    return out;
}

/** Upward zero crossings between [from] and [to]: the tone's cycles there. */
uint32_t cycles(const std::vector<float>& samples, size_t from, size_t to) {
    uint32_t count = 0;
    for (size_t i = from + 1; i < to; ++i) {
        if (samples[i - 1] < 0.0f && samples[i] >= 0.0f) ++count;
    }
    return count;
}

double rms(const std::vector<float>& samples, size_t from, size_t to) {
    double sum = 0.0;
    for (size_t i = from; i < to; ++i) sum += static_cast<double>(samples[i]) * samples[i];
    return std::sqrt(sum / static_cast<double>(to - from));
}

int32_t load(tembra::DrumKits& kits, uint32_t kit, uint32_t sound, const std::vector<uint8_t>& bytes) {
    return kits.load(kit, sound, bytes.data(), static_cast<uint32_t>(bytes.size()));
}

}  // namespace

TEST_CASE("a 48 kHz mono 16-bit WAV fills its slot, and the slot is filled once", "[drums][kits]") {
    tembra::DrumKits kits;
    const tembra::DrumSampleSet* set = kits.setFor(48000);
    REQUIRE(set != nullptr);
    CHECK(set->rate() == 48000);
    CHECK(set->sample(1, kSnare) == nullptr);
    CHECK_FALSE(kits.filled(1, kSnare));

    const std::vector<float> snare = testSound(1, kSnare);
    REQUIRE(load(kits, 1, kSnare, wavBytes(snare)) == TEMBRA_OK);
    CHECK(kits.filled(1, kSnare));
    const tembra::DrumSample* sample = set->sample(1, kSnare);
    REQUIRE(sample != nullptr);
    REQUIRE(sample->pcm.size() == snare.size());
    for (size_t i = 0; i < snare.size(); ++i) REQUIRE(sample->pcm[i] == Approx(snare[i]).margin(1.0 / 32768.0));
    // Its neighbours are untouched.
    CHECK(set->sample(1, kKick) == nullptr);
    CHECK(set->sample(0, kSnare) == nullptr);
    CHECK(set->sample(2, kSnare) == nullptr);

    // A second load of the filled slot is OK and changes nothing: not the pointer the callback holds, not a frame.
    const float* frames = sample->pcm.data();
    const std::vector<float> before = sample->pcm;
    REQUIRE(load(kits, 1, kSnare, wavBytes(testSound(0, kCrash))) == TEMBRA_OK);
    CHECK(set->sample(1, kSnare) == sample);
    CHECK(sample->pcm.data() == frames);
    CHECK(sample->pcm == before);
    // Not even a file the decoder would refuse disturbs it.
    const std::vector<uint8_t> garbage(64, 0x5a);
    CHECK(load(kits, 1, kSnare, garbage) == TEMBRA_OK);
    CHECK(set->sample(1, kSnare) == sample);

    // All 32 slots, each its own sound.
    for (uint32_t kit = 0; kit < TEMBRA_DRUM_KITS; ++kit) {
        for (uint32_t sound = 0; sound < TEMBRA_DRUM_SOUNDS; ++sound) REQUIRE(load(kits, kit, sound, wavBytes(testSound(kit, sound))) == TEMBRA_OK);
    }
    for (uint32_t kit = 0; kit < TEMBRA_DRUM_KITS; ++kit) {
        for (uint32_t sound = 0; sound < TEMBRA_DRUM_SOUNDS; ++sound) {
            REQUIRE(kits.filled(kit, sound));
            REQUIRE(set->sample(kit, sound)->pcm.size() == testSound(kit, sound).size());
            REQUIRE(set->sample(kit, sound)->pcm[0] == Approx(testSound(kit, sound)[0]).margin(1.0 / 32768.0));
        }
    }
    CHECK(set->sample(1, kSnare) == sample);
}

TEST_CASE("a file that is not a WAV, is empty or is longer than six seconds is a decode error, and a slot beyond the kits an argument error", "[drums][kits]") {
    tembra::DrumKits kits;
    const tembra::DrumSampleSet* set = kits.setFor(48000);
    const std::vector<uint8_t> good = wavBytes(testSound(0, kKick));
    REQUIRE(good.size() > 44);

    CHECK(kits.load(TEMBRA_DRUM_KITS, kKick, good.data(), static_cast<uint32_t>(good.size())) == TEMBRA_ERR_ARGUMENT);
    CHECK(kits.load(0, TEMBRA_DRUM_SOUNDS, good.data(), static_cast<uint32_t>(good.size())) == TEMBRA_ERR_ARGUMENT);
    CHECK(kits.load(UINT32_MAX, UINT32_MAX, good.data(), static_cast<uint32_t>(good.size())) == TEMBRA_ERR_ARGUMENT);

    std::vector<uint8_t> garbage(4096);
    for (size_t i = 0; i < garbage.size(); ++i) garbage[i] = static_cast<uint8_t>(i * 131u);
    CHECK(load(kits, 0, kKick, garbage) == TEMBRA_ERR_DECODE);
    const std::vector<uint8_t> headerOnly(good.begin(), good.begin() + 20);  // cut inside the header
    CHECK(load(kits, 0, kKick, headerOnly) == TEMBRA_ERR_DECODE);
    CHECK(kits.load(0, kKick, good.data(), 0) == TEMBRA_ERR_DECODE);  // an empty file
    CHECK(kits.load(0, kKick, nullptr, 0) == TEMBRA_ERR_DECODE);
    CHECK(kits.load(0, kKick, nullptr, 100) == TEMBRA_ERR_ARGUMENT);  // bytes that are not there
    CHECK(load(kits, 0, kKick, wavBytes(std::vector<float>{})) == TEMBRA_ERR_DECODE);  // a header and no frame

    // Six seconds is the longest sound: one frame more is refused, at the file's own rate.
    CHECK(load(kits, 0, kKick, wavBytes(std::vector<float>(6 * 48000 + 1, 0.1f))) == TEMBRA_ERR_DECODE);
    CHECK(load(kits, 0, kKick, wavBytes(std::vector<float>(6 * 44100 + 1, 0.1f), 44100)) == TEMBRA_ERR_DECODE);
    CHECK_FALSE(kits.filled(0, kKick));  // none of them left anything behind
    CHECK(set->sample(0, kKick) == nullptr);
    CHECK(load(kits, 0, kKick, wavBytes(std::vector<float>(6 * 48000, 0.1f))) == TEMBRA_OK);
    CHECK(set->sample(0, kKick)->pcm.size() == 6u * 48000u);
    CHECK(load(kits, 0, kSnare, wavBytes(std::vector<float>(6 * 44100, 0.1f), 44100)) == TEMBRA_OK);
    CHECK(set->sample(0, kSnare)->pcm.size() == 6u * 48000u);
}

TEST_CASE("a 44.1 kHz file is resampled into the 48 kHz slot at pitch", "[drums][kits]") {
    tembra::DrumKits kits;
    // 441 Hz for half a second at 44.1 kHz: 22 050 frames, 220.5 cycles.
    REQUIRE(load(kits, 2, kLowTom, wavBytes(sine(22050, 441.0, 44100), 44100)) == TEMBRA_OK);
    const tembra::DrumSample* sample = kits.setFor(48000)->sample(2, kLowTom);
    REQUIRE(sample != nullptr);
    REQUIRE(sample->pcm.size() == 24000);  // round(22 050 x 48 000 / 44 100)
    // The same tone at the same level, not one played faster: 0.4 s away from the ends, where the resampler's low-pass
    // settles, hold 176.4 cycles of 441 Hz (the frames read as they are would hold 192 of 480 Hz).
    const uint32_t tone = cycles(sample->pcm, 2400, 21600);
    CHECK((tone == 176 || tone == 177));
    CHECK(rms(sample->pcm, 2400, 21600) == Approx(0.5 / std::sqrt(2.0)).epsilon(0.02));
    // A stereo file is taken as the mean of its sides.
    std::vector<float> stereo(2 * 480);
    for (size_t i = 0; i < 480; ++i) {
        stereo[2 * i] = 0.5f;
        stereo[2 * i + 1] = 0.1f;
    }
    REQUIRE(load(kits, 2, kHighTom, wavBytes(stereo, 48000, 2)) == TEMBRA_OK);
    const tembra::DrumSample* mean = kits.setFor(48000)->sample(2, kHighTom);
    REQUIRE(mean->pcm.size() == 480);
    CHECK(mean->pcm[100] == Approx(0.3).margin(2.0 / 32768.0));
}

TEST_CASE("a transport at another rate gets a set of its own, built once, and a later sound joins both sets", "[drums][kits]") {
    tembra::DrumKits kits;
    REQUIRE(load(kits, 0, kKick, wavBytes(sine(4800, 1000.0, 48000))) == TEMBRA_OK);
    REQUIRE(load(kits, 0, kSnare, wavBytes(testSound(0, kSnare))) == TEMBRA_OK);
    const tembra::DrumSampleSet* base = kits.setFor(48000);
    const tembra::DrumSample* kick48 = base->sample(0, kKick);
    const float* kickFrames = kick48->pcm.data();
    CHECK(kits.find(44100) == nullptr);  // nothing is built before a transport asks

    const tembra::DrumSampleSet* other = kits.setFor(44100);
    REQUIRE(other != nullptr);
    REQUIRE(other != base);
    CHECK(other->rate() == 44100);
    CHECK(kits.find(44100) == other);
    const tembra::DrumSample* kick44 = other->sample(0, kKick);
    REQUIRE(kick44 != nullptr);
    REQUIRE(kick44->pcm.size() == 4410);  // 44 100 / 48 000 of the length
    // Still 1 kHz: 80 ms inside the sound hold 80 cycles at either rate (the 48 kHz frames read at 44.1 kHz would hold 73).
    const uint32_t at44 = cycles(kick44->pcm, 441, 3969);
    const uint32_t at48 = cycles(kick48->pcm, 480, 4320);
    CHECK((at44 >= 79 && at44 <= 81));
    CHECK((at48 >= 79 && at48 <= 81));  // 79 when the window's edges fall on crossings
    CHECK(rms(kick44->pcm, 441, 3969) == Approx(0.5 / std::sqrt(2.0)).epsilon(0.02));
    REQUIRE(other->sample(0, kSnare)->pcm.size() == 2205);
    CHECK(other->sample(0, kClap) == nullptr);

    // The 48 kHz set is what it was, pointer for pointer.
    CHECK(kits.setFor(48000) == base);
    CHECK(base->sample(0, kKick) == kick48);
    CHECK(kick48->pcm.data() == kickFrames);
    // Built once: the next transport at that rate reads the same set and the same samples.
    CHECK(kits.setFor(44100) == other);
    CHECK(other->sample(0, kKick) == kick44);

    // A sound loaded while that transport is open joins both sets.
    REQUIRE(load(kits, 0, kClap, wavBytes(testSound(0, kClap))) == TEMBRA_OK);
    REQUIRE(base->sample(0, kClap) != nullptr);
    REQUIRE(other->sample(0, kClap) != nullptr);
    CHECK(base->sample(0, kClap)->pcm.size() == 2400);
    CHECK(other->sample(0, kClap)->pcm.size() == 2205);
    CHECK(base->sample(0, kKick) == kick48);
    CHECK(other->sample(0, kKick) == kick44);

    // A third rate is a third set.
    const tembra::DrumSampleSet* high = kits.setFor(96000);
    REQUIRE(high != other);
    CHECK(high->sample(0, kKick)->pcm.size() == 9600);
    CHECK(kits.setFor(44100) == other);
}

// --- The ABI's function and a transport at another rate ---------------------------------------------------------------

namespace {

int32_t abiLoad(uint32_t kit, uint32_t sound, const std::vector<uint8_t>& bytes) {
    return tembra_drum_sound_load(kit, sound, bytes.data(), static_cast<uint32_t>(bytes.size()));
}

std::unique_ptr<tembra_drum_table> drumTrackOnly(uint32_t kit = 0) {
    auto table = makeTable(kFourFour, 1);
    drumTrack(*table, 0, 1, kit);
    return table;
}

}  // namespace

TEST_CASE("tembra_drum_sound_load fills a slot in every state, once, and refuses what the kits refuse", "[drums][kits][abi]") {
    DrumSession session(1, 48000, false);  // an open transport and empty kits
    tembra::DrumKits& kits = tembra::EngineCore::instance().drumKitsForTest();
    const std::vector<float> kick = testSound(0, kKick);
    REQUIRE(kits.find(48000)->sample(0, kKick) == nullptr);

    // While the transport is open.
    REQUIRE(abiLoad(0, kKick, wavBytes(kick)) == TEMBRA_OK);
    const tembra::DrumSample* sample = kits.find(48000)->sample(0, kKick);
    REQUIRE(sample != nullptr);
    REQUIRE(sample->pcm.size() == kick.size());
    for (size_t i = 0; i < kick.size(); i += 7) REQUIRE(sample->pcm[i] == Approx(kick[i]).margin(1.0 / 32768.0));
    // A filled slot: TEMBRA_OK and nothing changes, whatever the second file is.
    CHECK(abiLoad(0, kKick, wavBytes(testSound(1, kCrash))) == TEMBRA_OK);
    CHECK(kits.find(48000)->sample(0, kKick) == sample);
    CHECK(sample->pcm.size() == kick.size());
    // The sound plays from the slot.
    REQUIRE(tembra_transport_set_drums(drumTrackOnly().get(), 0) == TEMBRA_OK);
    session.pull(256);
    REQUIRE(tembra_drum_trigger(0, kKick, TEMBRA_DRUM_ACCENT) == TEMBRA_OK);
    const std::vector<float> out = session.pull(4096);
    for (size_t i = 0; i < 4096; ++i) REQUIRE(out[i] == Approx(i < sample->pcm.size() ? sample->pcm[i] : 0.0f).margin(1e-6));

    // What is refused, with the slot left empty.
    const std::vector<uint8_t> good = wavBytes(testSound(0, kSnare));
    CHECK(abiLoad(4, kSnare, good) == TEMBRA_ERR_ARGUMENT);
    CHECK(abiLoad(0, 8, good) == TEMBRA_ERR_ARGUMENT);
    const std::vector<uint8_t> garbage(512, 0x5a);
    CHECK(abiLoad(0, kSnare, garbage) == TEMBRA_ERR_DECODE);
    CHECK(tembra_drum_sound_load(0, kSnare, good.data(), 0) == TEMBRA_ERR_DECODE);  // an empty file
    CHECK(abiLoad(0, kSnare, wavBytes(std::vector<float>(6 * 48000 + 1, 0.1f))) == TEMBRA_ERR_DECODE);
    CHECK(kits.find(48000)->sample(0, kSnare) == nullptr);

    // And while no transport is open: the kits are loaded once, before or after the first session.
    tembra_transport_close();
    REQUIRE(tembra_audio_state() == TEMBRA_AUDIO_IDLE);
    CHECK(abiLoad(0, kSnare, good) == TEMBRA_OK);
    CHECK(kits.find(48000)->sample(0, kSnare) != nullptr);
    CHECK(kits.find(48000)->sample(0, kKick) == sample);  // closing a transport keeps the kits
}

TEST_CASE("a transport at 44.1 kHz sounds a kit at pitch from a set of its own, and a sound loaded while it is open joins both sets", "[drums][kits][abi]") {
    // A 1 kHz tone of a tenth of a second as the Kick, so the pitch can be counted in the output.
    const std::vector<float> tone = sine(4800, 1000.0, 48000);
    tembra::DrumKits* kits = nullptr;
    const tembra::DrumSample* kick48 = nullptr;
    {
        DrumSession session(1, 44100, false);
        kits = &tembra::EngineCore::instance().drumKitsForTest();
        // Opened before any sound: the transport's set exists and is empty.
        REQUIRE(kits->find(44100) != nullptr);
        CHECK(kits->find(44100)->sample(0, kKick) == nullptr);
        REQUIRE(abiLoad(0, kKick, wavBytes(tone)) == TEMBRA_OK);  // loaded while it is open: both sets
        kick48 = kits->find(48000)->sample(0, kKick);
        const tembra::DrumSample* kick44 = kits->find(44100)->sample(0, kKick);
        REQUIRE(kick48 != nullptr);
        REQUIRE(kick44 != nullptr);
        CHECK(kick48->pcm.size() == 4800);
        CHECK(kick44->pcm.size() == 4410);  // 44 100 / 48 000 of the length

        REQUIRE(tembra_transport_set_drums(drumTrackOnly().get(), 0) == TEMBRA_OK);
        session.pull(256);
        REQUIRE(tembra_drum_trigger(0, kKick, TEMBRA_DRUM_ACCENT) == TEMBRA_OK);
        const std::vector<float> out = session.pull(8192);
        // The stream's own set, sample for sample: a tenth of a second at 44.1 kHz, not the 48 kHz frames played slow.
        for (size_t i = 0; i < 8192; ++i) REQUIRE(out[i] == Approx(i < kick44->pcm.size() ? kick44->pcm[i] : 0.0f).margin(1e-6));
        const uint32_t heard = cycles(out, 441, 3969);  // 80 ms at 44.1 kHz: 80 cycles of 1 kHz (73 if the 48 kHz frames had been played)
        CHECK((heard >= 79 && heard <= 81));
    }
    // The next transport at 44.1 kHz, the kits loaded before it opens: the same set, nothing resampled again.
    {
        const tembra::DrumSampleSet* set44 = kits->find(44100);
        const tembra::DrumSample* kick44 = set44->sample(0, kKick);
        tembra_transport_config config{};
        REQUIRE(tembra_transport_open(&config) == TEMBRA_OK);
        CHECK(kits->find(44100) == set44);
        CHECK(set44->sample(0, kKick) == kick44);
        CHECK(kits->find(48000)->sample(0, kKick) == kick48);  // the 48 kHz set's pointers are unchanged by it
        REQUIRE(abiLoad(1, kCrash, wavBytes(testSound(1, kCrash))) == TEMBRA_OK);
        CHECK(kits->find(48000)->sample(1, kCrash)->pcm.size() == 9600);
        CHECK(kits->find(44100)->sample(1, kCrash)->pcm.size() == 8820);
        CHECK(kits->find(48000)->sample(0, kKick) == kick48);
        tembra_transport_close();
    }
}
