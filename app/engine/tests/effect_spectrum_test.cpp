// The live spectrum of a watched equaliser (feature 013, T176; spec FR-073, FR-076; contracts/engine-c-abi-v9.md
// "Revision 10"): the callback hands the sound that enters a watched equaliser to the host as windows of the latest
// 4 096 mono samples, one every 1 024 frames, and tembra_effects_read_spectrum works the levels of the bands out on the
// host's thread. Four layers are driven here: the analysis by itself against a direct transform written in this file,
// the pool as the callback and the host use it, a rack over the pool, and the C ABI through a FakeAudioDevice with the
// monitored input as the sound.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <memory>
#include <thread>
#include <vector>

#include "alloc_hook.h"
#include "core/engine_core.h"
#include "effects/effect_kinds.h"
#include "effects/effect_pool.h"
#include "effects/effect_spectrum.h"
#include "effects/spectrum_analyzer.h"
#include "fake_audio_device.h"
#include "real_effects.h"
#include "tembra_engine.h"
#include "test_effects.h"

using tembra::fx::EffectPool;
using tembra::fx::kSpectrumFloorDb;
using tembra::fx::kSpectrumHop;
using tembra::fx::kSpectrumWindow;
using tembra::fx::SpectrumAnalyzer;
using tembra::fx::SpectrumWindow;
using tembra::testfx::AllocationCount;
using tembra::testfx::GainEffect;
using tembra::testfx::NoAllocation;
using tembra::testfx::PinkNoise;
using tembra::testfx::RackBench;
using tembra::testfx::sine;

namespace {

using Clock = std::chrono::steady_clock;

constexpr double kPi = 3.14159265358979323846;
constexpr uint32_t kRate = 48000;
/** What the equaliser's plot asks for. */
constexpr uint32_t kBands = 96;

/** The band of [count] that holds [hz]: band i runs from 20·1000^(i/count) to 20·1000^((i+1)/count) Hz. */
uint32_t bandOf(double hz, uint32_t count = kBands) {
    return static_cast<uint32_t>(std::floor(static_cast<double>(count) * std::log(hz / 20.0) / std::log(1000.0)));
}

uint32_t loudest(const std::vector<float>& bands) {
    return static_cast<uint32_t>(std::max_element(bands.begin(), bands.end()) - bands.begin());
}

bool allFloor(const std::vector<float>& bands) {
    return std::all_of(bands.begin(), bands.end(), [](float db) { return db == kSpectrumFloorDb; });
}

/** [frames] of a sine of [hz] at [amplitude], from phase 0. */
std::vector<float> tone(double hz, float amplitude, uint32_t frames, double rate = kRate) {
    std::vector<float> samples(frames);
    for (uint32_t n = 0; n < frames; ++n) samples[n] = amplitude * static_cast<float>(std::sin(2.0 * kPi * hz * n / rate));
    return samples;
}

/**
 * The contract's words, written a second time and without a fast transform: the Hann window, the amplitude of every
 * bin by the definition of the transform (in double precision), then per band the largest bin whose frequency lies in
 * it, or the bin that holds the band's centre when none does, as 20·log10 of the amplitude with a full-scale sine at
 * 0 dB, floored at −120.
 */
std::vector<double> bandsByDefinition(const std::vector<float>& samples, double rate, uint32_t count) {
    const uint32_t size = kSpectrumWindow;
    REQUIRE(samples.size() == size);
    std::vector<double> cosine(size);
    std::vector<double> sine(size);
    std::vector<double> windowed(size);
    for (uint32_t n = 0; n < size; ++n) {
        cosine[n] = std::cos(2.0 * kPi * n / size);
        sine[n] = std::sin(2.0 * kPi * n / size);
        windowed[n] = samples[n] * (0.5 - 0.5 * std::cos(2.0 * kPi * n / size));
    }
    std::vector<double> amplitude(size / 2, 0.0);
    for (uint32_t k = 1; k < size / 2; ++k) {
        double re = 0.0;
        double im = 0.0;
        for (uint32_t n = 0; n < size; ++n) {
            const uint32_t turn = static_cast<uint32_t>((static_cast<uint64_t>(k) * n) % size);
            re += windowed[n] * cosine[turn];
            im -= windowed[n] * sine[turn];
        }
        amplitude[k] = std::sqrt(re * re + im * im) * 4.0 / size;
    }
    const double binHz = rate / size;
    std::vector<double> bands(count, -120.0);
    for (uint32_t i = 0; i < count; ++i) {
        const double low = 20.0 * std::pow(1000.0, static_cast<double>(i) / count);
        const double high = 20.0 * std::pow(1000.0, static_cast<double>(i + 1) / count);
        const double centre = 20.0 * std::pow(1000.0, (static_cast<double>(i) + 0.5) / count);
        double largest = -1.0;
        for (uint32_t k = 1; k < size / 2; ++k) {
            if (k * binHz >= low && k * binHz < high) largest = std::max(largest, amplitude[k]);
        }
        if (largest < 0.0) {
            const long nearest = std::max(1L, std::lround(centre / binHz));
            if (nearest < static_cast<long>(size / 2)) largest = amplitude[static_cast<size_t>(nearest)];
        }
        if (largest > 0.0) bands[i] = std::max(-120.0, 20.0 * std::log10(largest));
    }
    return bands;
}

std::vector<float> analyze(SpectrumAnalyzer& analyzer, const std::vector<float>& samples, uint32_t rate, uint32_t count) {
    std::vector<float> bands(count, 99.0f);
    analyzer.analyze(samples.data(), rate, bands.data(), count);
    return bands;
}

std::vector<float> read(EffectPool& pool, uint32_t slot, uint32_t count = kBands) {
    std::vector<float> bands(count, 99.0f);
    REQUIRE(pool.readSpectrum(slot, bands.data(), count) == TEMBRA_OK);
    return bands;
}

std::vector<float> readAbi(uint32_t slot, uint32_t count = kBands) {
    std::vector<float> bands(count, 99.0f);
    REQUIRE(tembra_effects_read_spectrum(slot, bands.data(), count) == TEMBRA_OK);
    return bands;
}

uint32_t makeEq(EffectPool& pool) {
    uint32_t handle = 0;
    REQUIRE(pool.create(TEMBRA_EFFECT_EQ, nullptr, 0, handle) == TEMBRA_OK);
    return handle;
}

/** One render block in which the rack that holds pool slot [poolSlot] processed [stereo], as the pool sees it. */
void tappedBlock(EffectPool& pool, uint32_t poolSlot, const float* stereo, uint32_t frames, uint64_t block = 0) {
    pool.beginBlock();
    if (pool.tapping()) pool.tapInput(poolSlot, stereo, frames);
    pool.endBlock(block);
}

/** One render block in which no rack was processed. */
void idleBlock(EffectPool& pool) {
    pool.beginBlock();
    pool.endBlock(0);
}

tembra::FakeAudioDevice* installFake() {
    tembra_transport_close();
    tembra_tuner_stop();
    tembra_tone_stop();
    tembra_metronome_stop();
    auto fake = std::make_unique<tembra::FakeAudioDevice>();
    tembra::FakeAudioDevice* view = fake.get();
    tembra::EngineCore::instance().setDevice(std::move(fake));
    return view;
}

/** The transport open with two tracks, track 0 armed and monitored: what the device's input holds passes track 0's rack. */
void openMonitoringTrackZero() {
    tembra_transport_config config{};
    REQUIRE(tembra_transport_open(&config) == TEMBRA_OK);
    tembra_arrangement arrangement{};
    arrangement.track_count = 2;
    for (uint32_t t = 0; t < 2; ++t) {
        arrangement.tracks[t].gain_linear = 1.0f;
        arrangement.tracks[t].audible = 1;
    }
    REQUIRE(tembra_transport_set_arrangement(&arrangement) == TEMBRA_OK);
    tembra_capture_config capture{};
    capture.max_channels = 1;
    REQUIRE(tembra_transport_arm(&capture) == TEMBRA_OK);
    REQUIRE(tembra_transport_set_monitor(1, 0) == TEMBRA_OK);
}

/** Duplex callbacks of 256 frames with a sine of [hz] at the device's input, [frames] in all, from frame [from]. */
void pullTone(tembra::FakeAudioDevice* fake, double hz, float amplitude, uint32_t frames, uint64_t& from) {
    std::vector<float> input(256);
    std::vector<float> stereo(2 * 256);
    for (uint32_t done = 0; done < frames; done += 256) {
        for (uint32_t i = 0; i < 256; ++i) input[i] = amplitude * static_cast<float>(std::sin(2.0 * kPi * hz * static_cast<double>(from + i) / kRate));
        fake->feedInputWhileRendering(input.data(), 1, 256);
        fake->pullOutput(stereo.data(), 256);
        from += 256;
    }
}

}  // namespace

// --- The analysis (host side) ---------------------------------------------------------------------------------------------

TEST_CASE("a full-scale sine at a bin's frequency reads 0 dB in its band and the floor far from it", "[effects][spectrum][analyzer]") {
    SpectrumAnalyzer analyzer;
    // Bin 256 of 4 096 at 48 kHz is 3 kHz exactly: no leakage, no scalloping.
    const std::vector<float> bands = analyze(analyzer, tone(3000.0, 1.0f, kSpectrumWindow), kRate, kBands);
    const uint32_t at = bandOf(3000.0);
    CHECK(loudest(bands) == at);
    CHECK(std::fabs(bands[at]) < 0.01f);
    // Half the amplitude is 6.02 dB less.
    const std::vector<float> half = analyze(analyzer, tone(3000.0, 0.5f, kSpectrumWindow), kRate, kBands);
    CHECK(std::fabs(half[at] - (-6.0206f)) < 0.01f);
    for (uint32_t i = 0; i < kBands; ++i) {
        INFO("band " << i << " reads " << bands[i]);
        CHECK(bands[i] >= kSpectrumFloorDb);
        if (i + 4 < at || i > at + 4) CHECK(bands[i] < -100.0f);
    }
}

TEST_CASE("the bands are the contract's: the largest bin of each band, the centre's bin for a band narrower than one", "[effects][spectrum][analyzer]") {
    SpectrumAnalyzer analyzer;
    // Pink noise with two tones on it: every bin holds something, and the layout decides what a band reads.
    PinkNoise noise(0x5bec, 0.5f);
    std::vector<float> samples(kSpectrumWindow);
    for (uint32_t n = 0; n < kSpectrumWindow; ++n) {
        samples[n] = noise.next() + 0.2f * static_cast<float>(std::sin(2.0 * kPi * 61.0 * n / 48000.0)) +
                     0.1f * static_cast<float>(std::sin(2.0 * kPi * 9300.0 * n / 48000.0));
    }
    const uint32_t rates[4] = {48000, 44100, 32000, 96000};
    const uint32_t counts[5] = {96, 256, 1, 7, 33};
    for (const uint32_t rate : rates) {
        for (const uint32_t count : counts) {
            const std::vector<double> want = bandsByDefinition(samples, rate, count);
            const std::vector<float> got = analyze(analyzer, samples, rate, count);
            REQUIRE(got.size() == count);
            for (uint32_t i = 0; i < count; ++i) {
                INFO("rate " << rate << ", " << count << " bands, band " << i << ": " << got[i] << " for " << want[i]);
                CHECK(std::fabs(got[i] - want[i]) < 0.02);
            }
        }
    }
    // At 32 kHz the bands from 16 kHz up hold no bin: the floor.
    const std::vector<float> narrow = analyze(analyzer, samples, 32000, kBands);
    CHECK(narrow[bandOf(15000.0)] > -100.0f);
    for (uint32_t i = bandOf(16000.0) + 1; i < kBands; ++i) CHECK(narrow[i] == kSpectrumFloorDb);
    // At the low end several bands are narrower than a bin (11.7 Hz at 48 kHz): each reads the bin of its centre, so
    // a 23.4 Hz tone (bin 2) shows in every band whose centre that bin holds.
    const std::vector<float> low = analyze(analyzer, tone(2.0 * 48000.0 / kSpectrumWindow, 1.0f, kSpectrumWindow), kRate, kBands);
    CHECK(std::fabs(low[0]) < 0.01f);  // band 0: 20 to 21.5 Hz, centre 20.7 Hz, bin 2
    CHECK(std::fabs(low[2]) < 0.01f);  // band 2: 23.1 to 24.8 Hz
}

TEST_CASE("silence and a window that holds no number read the floor", "[effects][spectrum][analyzer]") {
    SpectrumAnalyzer analyzer;
    const std::vector<float> zeros(kSpectrumWindow, 0.0f);
    CHECK(allFloor(analyze(analyzer, zeros, kRate, kBands)));
    CHECK(allFloor(analyze(analyzer, zeros, kRate, 1)));
    CHECK(allFloor(analyze(analyzer, zeros, kRate, 256)));
    // The quietest sound a 24-bit file holds is far above the floor's meaning of silence, but below −120 dB.
    CHECK(allFloor(analyze(analyzer, tone(1000.0, 1e-7f, kSpectrumWindow), kRate, kBands)));
    std::vector<float> broken = tone(1000.0, 0.5f, kSpectrumWindow);
    broken[100] = std::numeric_limits<float>::quiet_NaN();
    const std::vector<float> bands = analyze(analyzer, broken, kRate, kBands);
    for (const float db : bands) CHECK(db == kSpectrumFloorDb);
}

// --- The tap (the callback's side of the pool) -----------------------------------------------------------------------------

TEST_CASE("a window goes out every 1 024 frames whatever the block size and holds the latest 4 096 mono samples in order", "[effects][spectrum][tap]") {
    const auto left = [](uint64_t n) { return 1e-4f * static_cast<float>(n % 9973); };
    const auto right = [](uint64_t n) { return 0.25f - 5e-5f * static_cast<float>(n % 7919); };
    const uint32_t chunks[7] = {1, 37, 256, 1000, 1024, 1500, 4096};
    for (const uint32_t chunk : chunks) {
        INFO("blocks of " << chunk);
        auto pool = std::make_unique<EffectPool>();
        pool->open(kRate);
        const uint32_t eq = makeEq(*pool);
        const uint32_t poolSlot = EffectPool::slotOf(eq);
        REQUIRE(pool->watch(6, eq) == TEMBRA_OK);
        CHECK(pool->spectrumWindowForTest(6).number == 0);  // nothing before the first 1 024 frames

        std::vector<float> stereo(2 * static_cast<size_t>(chunk));
        uint64_t fed = 0;
        const uint64_t total = 3 * 4096 + 5 * chunk;
        while (fed < total) {
            for (uint32_t i = 0; i < chunk; ++i) {
                stereo[2 * i] = left(fed + i);
                stereo[2 * i + 1] = right(fed + i);
            }
            tappedBlock(*pool, poolSlot, stereo.data(), chunk);
            fed += chunk;
            const SpectrumWindow& window = pool->spectrumWindowForTest(6);
            REQUIRE(window.number == fed / kSpectrumHop);
            if (window.number == 0) continue;
            CHECK(window.handle == eq);
            // The window's last sample is the last frame of the 1 024 that completed it; before the first frame, zeros.
            const uint64_t end = window.number * kSpectrumHop;
            bool inOrder = true;
            for (uint32_t j = 0; j < kSpectrumWindow; ++j) {
                const int64_t frame = static_cast<int64_t>(end) - kSpectrumWindow + j;
                const float want = frame < 0 ? 0.0f : 0.5f * (left(static_cast<uint64_t>(frame)) + right(static_cast<uint64_t>(frame)));
                if (window.samples[j] != want) inOrder = false;
            }
            CHECK(inOrder);
        }
        pool->close();
    }
}

TEST_CASE("a slot that stops being an equaliser's, or whose rack stops being processed, publishes one window of zeros", "[effects][spectrum][tap]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    const uint32_t eq = makeEq(*pool);
    const uint32_t other = makeEq(*pool);
    uint32_t compressor = 0;
    REQUIRE(pool->create(TEMBRA_EFFECT_COMPRESSOR, nullptr, 0, compressor) == TEMBRA_OK);
    REQUIRE(pool->watch(1, eq) == TEMBRA_OK);
    const std::vector<float> sound = tone(1000.0, 0.5f, 256);
    std::vector<float> stereo(2 * 256);
    for (uint32_t i = 0; i < 256; ++i) stereo[2 * i] = stereo[2 * i + 1] = sound[i];
    const auto feed = [&](uint32_t handle, uint32_t blocks) {
        for (uint32_t b = 0; b < blocks; ++b) tappedBlock(*pool, EffectPool::slotOf(handle), stereo.data(), 256);
    };
    const auto windows = [&] { return pool->spectrumWindowForTest(1).number; };

    feed(eq, 16);  // 4 096 frames
    CHECK(windows() == 4);
    CHECK(pool->spectrumWindowForTest(1).handle == eq);
    CHECK_FALSE(allFloor(read(*pool, 1)));

    // Its rack is not processed in a block (the transport paused, the track fell idle, the rack went off): one window
    // of zeros, and then nothing.
    idleBlock(*pool);
    CHECK(windows() == 5);
    CHECK(pool->spectrumWindowForTest(1).handle == 0);
    CHECK(allFloor(read(*pool, 1)));
    for (int i = 0; i < 4; ++i) idleBlock(*pool);
    CHECK(windows() == 5);

    // Sound again: the picture starts from nothing, the 1 024 new samples at the window's end.
    feed(eq, 4);
    CHECK(windows() == 6);
    const SpectrumWindow& first = pool->spectrumWindowForTest(1);
    bool startsEmpty = true;
    for (uint32_t j = 0; j < kSpectrumWindow - kSpectrumHop; ++j) startsEmpty = startsEmpty && first.samples[j] == 0.0f;
    CHECK(startsEmpty);
    CHECK(first.samples[kSpectrumWindow - 1] == sound[255]);

    // The slot is given to a compressor: the read answers the floor at once, the callback publishes its zeros at the
    // next block and feeds the slot nothing although the compressor's rack is processed.
    REQUIRE(pool->watch(1, compressor) == TEMBRA_OK);
    CHECK(allFloor(read(*pool, 1)));
    feed(compressor, 1);
    CHECK(windows() == 7);
    CHECK(pool->spectrumWindowForTest(1).handle == 0);
    feed(compressor, 8);
    CHECK(windows() == 7);

    // From one equaliser to another: zeros between them, so the second never shows the first one's sound.
    REQUIRE(pool->watch(1, eq) == TEMBRA_OK);
    feed(eq, 8);
    CHECK(windows() == 9);
    REQUIRE(pool->watch(1, other) == TEMBRA_OK);
    CHECK(allFloor(read(*pool, 1)));  // the window in hand is the first one's
    feed(other, 3);
    CHECK(windows() == 10);  // the zeros
    feed(other, 1);
    CHECK(windows() == 11);
    CHECK(pool->spectrumWindowForTest(1).handle == other);

    // The slot is cleared, then the effect destroyed while watched: zeros once each time, never a look into the slot.
    REQUIRE(pool->watch(1, 0) == TEMBRA_OK);
    idleBlock(*pool);
    CHECK(windows() == 12);
    REQUIRE(pool->watch(1, eq) == TEMBRA_OK);
    feed(eq, 4);
    CHECK(windows() == 13);
    REQUIRE(pool->destroy(eq) == TEMBRA_OK);
    CHECK(allFloor(read(*pool, 1)));
    idleBlock(*pool);
    CHECK(windows() == 14);
    idleBlock(*pool);
    CHECK(windows() == 14);
    pool->close();
}

TEST_CASE("two slots that watch one equaliser each get its sound, and a slot of another effect gets none", "[effects][spectrum][tap]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    const uint32_t eq = makeEq(*pool);
    const uint32_t other = makeEq(*pool);
    REQUIRE(pool->watch(0, eq) == TEMBRA_OK);
    REQUIRE(pool->watch(7, eq) == TEMBRA_OK);
    REQUIRE(pool->watch(3, other) == TEMBRA_OK);
    const std::vector<float> sound = tone(1000.0, 0.5f, 4096);
    std::vector<float> stereo(2 * 4096);
    for (uint32_t i = 0; i < 4096; ++i) stereo[2 * i] = stereo[2 * i + 1] = sound[i];
    tappedBlock(*pool, EffectPool::slotOf(eq), stereo.data(), 4096);
    CHECK(loudest(read(*pool, 0)) == bandOf(1000.0));
    CHECK(loudest(read(*pool, 7)) == bandOf(1000.0));
    CHECK(allFloor(read(*pool, 3)));  // watched, an equaliser, but its rack was not processed
    CHECK(pool->spectrumWindowForTest(3).number == 0);
    pool->close();
}

// --- A rack over the pool -------------------------------------------------------------------------------------------------

TEST_CASE("a 1 kHz tone through a watched equaliser peaks in the band that holds 1 kHz and is at least 40 dB lower two octaves away", "[effects][spectrum]") {
    const uint32_t blocks[3] = {96, 256, 1024};
    for (const uint32_t blockFrames : blocks) {
        INFO("blocks of " << blockFrames);
        RackBench bench;
        const uint32_t eq = makeEq(*bench.pool);
        REQUIRE(bench.chain({eq}) == TEMBRA_OK);
        REQUIRE(bench.pool->watch(2, eq) == TEMBRA_OK);
        bench.run(2 * kSpectrumWindow, blockFrames, sine(1000.0, 0.5f));

        const std::vector<float> bands = read(*bench.pool, 2);
        const uint32_t at = bandOf(1000.0);
        REQUIRE(at == 54);
        CHECK(loudest(bands) == at);
        // A sine of half of full scale is −6.02 dB; between two bins the Hann window reads up to 1.42 dB less.
        INFO("the band of 1 kHz reads " << bands[at] << " dB");
        CHECK(bands[at] <= -6.0f);
        CHECK(bands[at] >= -6.02f - 1.5f);
        for (uint32_t i = 0; i < kBands; ++i) {
            INFO("band " << i << " reads " << bands[i]);
            if (i <= bandOf(250.0) || i >= bandOf(4000.0)) CHECK(bands[i] <= bands[at] - 40.0f);
            CHECK(bands[i] >= kSpectrumFloorDb);
        }
        // Any count from 1 to 256: the band that holds 1 kHz is the loudest of each layout.
        for (const uint32_t count : {1u, 12u, 32u, 256u}) {
            const std::vector<float> other = read(*bench.pool, 2, count);
            CHECK(loudest(other) == bandOf(1000.0, count));
            CHECK(std::fabs(other[bandOf(1000.0, count)] - bands[at]) < 0.01f);
        }
    }
}

TEST_CASE("the spectrum is of the sound that enters the equaliser: its curve, its switch and what follows it change nothing, what precedes it does", "[effects][spectrum]") {
    const uint32_t at = bandOf(1000.0);
    float plain = 0.0f;
    {
        RackBench bench;
        const uint32_t eq = makeEq(*bench.pool);
        REQUIRE(bench.chain({eq}) == TEMBRA_OK);
        REQUIRE(bench.pool->watch(0, eq) == TEMBRA_OK);
        bench.run(2 * kSpectrumWindow, 256, sine(1000.0, 0.5f));
        plain = read(*bench.pool, 0)[at];
    }
    RackBench bench;
    const uint32_t before = bench.add(std::make_unique<GainEffect>(), {0.5f});
    const uint32_t eq = makeEq(*bench.pool);
    const uint32_t after = bench.add(std::make_unique<GainEffect>(), {4.0f});
    // The equaliser cuts 18 dB at 1 kHz.
    REQUIRE(bench.pool->setParam(eq, tembra::fx::eq::kPerBand + tembra::fx::eq::kFrequencyHz, 1000.0f) == TEMBRA_OK);
    REQUIRE(bench.pool->setParam(eq, tembra::fx::eq::kPerBand + tembra::fx::eq::kGainDb, -18.0f) == TEMBRA_OK);
    REQUIRE(bench.chain({before, eq, after}) == TEMBRA_OK);
    REQUIRE(bench.pool->watch(0, eq) == TEMBRA_OK);
    const std::vector<float> heard = bench.run(4 * kSpectrumWindow, 256, sine(1000.0, 0.5f));
    // What leaves the rack is the tone halved, cut by 18 dB and multiplied by four: a quarter of full scale.
    const float out = tembra::testfx::peakOf(heard, heard.size() - 4096);
    CHECK(out > 0.5f * 0.5f * 4.0f * 0.1259f * 0.9f);
    CHECK(out < 0.5f * 0.5f * 4.0f * 0.1259f * 1.1f);
    // What the slot shows is the tone halved, and nothing else.
    const std::vector<float> on = read(*bench.pool, 0);
    CHECK(loudest(on) == at);
    CHECK(std::fabs(on[at] - (plain - 6.0206f)) < 0.05f);

    // Switched off, the equaliser is still entered by the same sound: the rack is processed for the other two.
    REQUIRE(bench.pool->setEnabled(eq, false) == TEMBRA_OK);
    bench.run(2 * kSpectrumWindow, 256, sine(1000.0, 0.5f));
    REQUIRE(bench.slot(eq).presence.atZero());
    const std::vector<float> off = read(*bench.pool, 0);
    CHECK(loudest(off) == at);
    CHECK(std::fabs(off[at] - (plain - 6.0206f)) < 0.05f);

    // A stereo sound is summed to mono, (L + R) / 2: one side alone reads 6 dB less, opposite sides cancel.
    RackBench stereoBench;
    const uint32_t stereoEq = makeEq(*stereoBench.pool);
    REQUIRE(stereoBench.chain({stereoEq}) == TEMBRA_OK);
    REQUIRE(stereoBench.pool->watch(0, stereoEq) == TEMBRA_OK);
    const std::vector<float> sound = tone(1000.0, 0.5f, 2 * kSpectrumWindow);
    std::vector<float> stereo(2 * 256);
    const auto runSides = [&](float leftGain, float rightGain) {
        for (uint32_t done = 0; done < 2 * kSpectrumWindow; done += 256) {
            for (uint32_t i = 0; i < 256; ++i) {
                stereo[2 * i] = leftGain * sound[done + i];
                stereo[2 * i + 1] = rightGain * sound[done + i];
            }
            stereoBench.block(stereo.data(), 256);
        }
    };
    runSides(1.0f, 0.0f);
    CHECK(std::fabs(read(*stereoBench.pool, 0)[at] - (plain - 6.0206f)) < 0.05f);
    runSides(1.0f, -1.0f);
    CHECK(allFloor(read(*stereoBench.pool, 0)));
}

TEST_CASE("silence reads the floor, and a tone that stops has sunk to it one window later", "[effects][spectrum]") {
    RackBench bench;
    const uint32_t eq = makeEq(*bench.pool);
    REQUIRE(bench.chain({eq}) == TEMBRA_OK);
    REQUIRE(bench.pool->watch(4, eq) == TEMBRA_OK);
    bench.alwaysProcess = true;
    bench.run(2 * kSpectrumWindow, 256, tembra::testfx::silence);
    CHECK(bench.pool->spectrumWindowForTest(4).number == 8);
    CHECK(allFloor(read(*bench.pool, 4)));

    bench.run(2 * kSpectrumWindow, 256, sine(1000.0, 0.5f));
    CHECK(loudest(read(*bench.pool, 4)) == bandOf(1000.0));
    // The rack goes on being processed (the equaliser's idle gate holds for half a second): silence fills the window.
    bench.run(kSpectrumWindow, 256, tembra::testfx::silence);
    CHECK(allFloor(read(*bench.pool, 4)));
}

TEST_CASE("a slot whose effect is not an equaliser, an empty slot and a closed transport read the floor", "[effects][spectrum]") {
    RackBench bench;
    const uint32_t eq = makeEq(*bench.pool);
    uint32_t compressor = 0;
    REQUIRE(bench.pool->create(TEMBRA_EFFECT_COMPRESSOR, nullptr, 0, compressor) == TEMBRA_OK);
    REQUIRE(bench.chain({compressor, eq}) == TEMBRA_OK);
    REQUIRE(bench.pool->watch(0, compressor) == TEMBRA_OK);
    REQUIRE(bench.pool->watch(1, eq) == TEMBRA_OK);
    bench.run(2 * kSpectrumWindow, 256, sine(1000.0, 0.25f));
    CHECK(allFloor(read(*bench.pool, 0)));  // a compressor's slot: its readings are in tembra_effects_read
    CHECK(bench.pool->spectrumWindowForTest(0).number == 0);
    CHECK(loudest(read(*bench.pool, 1)) == bandOf(1000.0));
    for (uint32_t slot = 2; slot < EffectPool::kWatchSlots; ++slot) {
        CHECK(allFloor(read(*bench.pool, slot)));  // empty
        CHECK(bench.pool->spectrumWindowForTest(slot).number == 0);
    }

    // The rack goes off: after its 10 ms it is not processed, and the equaliser's slot sinks.
    REQUIRE(bench.pool->setRackEnabled(0, false) == TEMBRA_OK);
    bench.run(4096, 256, sine(1000.0, 0.25f));
    REQUIRE_FALSE(bench.rack.sounds());
    CHECK(allFloor(read(*bench.pool, 1)));
    const uint64_t windows = bench.pool->spectrumWindowForTest(1).number;
    bench.run(4096, 256, sine(1000.0, 0.25f));
    CHECK(bench.pool->spectrumWindowForTest(1).number == windows);
    REQUIRE(bench.pool->setRackEnabled(0, true) == TEMBRA_OK);
    bench.run(2 * kSpectrumWindow, 256, sine(1000.0, 0.25f));
    CHECK(loudest(read(*bench.pool, 1)) == bandOf(1000.0));

    // Closed: the floor, and still TEMBRA_OK; the next transport starts with nothing in any slot.
    bench.rack.clear();
    bench.pool->close();
    for (uint32_t slot = 0; slot < EffectPool::kWatchSlots; ++slot) CHECK(allFloor(read(*bench.pool, slot)));
    bench.pool->open(kRate);
    for (uint32_t slot = 0; slot < EffectPool::kWatchSlots; ++slot) {
        CHECK(allFloor(read(*bench.pool, slot)));
        CHECK(bench.pool->spectrumWindowForTest(slot).handle == 0);
    }
}

TEST_CASE("the read checks its arguments and writes nothing when it refuses", "[effects][spectrum][abi]") {
    installFake();
    float bands[258];
    const auto reset = [&] { std::fill(std::begin(bands), std::end(bands), 7.0f); };
    const auto untouched = [&] { return std::all_of(std::begin(bands), std::end(bands), [](float v) { return v == 7.0f; }); };
    for (int open = 0; open < 2; ++open) {
        INFO((open ? "transport open" : "transport closed"));
        if (open) {
            tembra_transport_config config{};
            REQUIRE(tembra_transport_open(&config) == TEMBRA_OK);
        }
        reset();
        CHECK(tembra_effects_read_spectrum(TEMBRA_EFFECT_WATCH_SLOTS, bands, 96) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_effects_read_spectrum(UINT32_MAX, bands, 96) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_effects_read_spectrum(0, nullptr, 96) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_effects_read_spectrum(0, bands, 0) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_effects_read_spectrum(0, bands, TEMBRA_EFFECT_SPECTRUM_MAX_BANDS + 1) == TEMBRA_ERR_ARGUMENT);
        CHECK(untouched());
        // Fine arguments: exactly `count` levels are written, the floor while nothing is watched.
        CHECK(tembra_effects_read_spectrum(TEMBRA_EFFECT_WATCH_SLOTS - 1, bands, 1) == TEMBRA_OK);
        CHECK(bands[0] == kSpectrumFloorDb);
        CHECK(bands[1] == 7.0f);
        reset();
        CHECK(tembra_effects_read_spectrum(0, bands, TEMBRA_EFFECT_SPECTRUM_MAX_BANDS) == TEMBRA_OK);
        CHECK(std::all_of(bands, bands + 256, [](float v) { return v == kSpectrumFloorDb; }));
        CHECK(bands[256] == 7.0f);
    }
    tembra_transport_close();
    static_assert(TEMBRA_EFFECT_SPECTRUM_MAX_BANDS == 256u, "at most 256 bands");
    static_assert(kSpectrumWindow == 4096u && kSpectrumHop == 1024u, "the latest 4 096 samples every 1 024 frames");
}

// --- Real time ------------------------------------------------------------------------------------------------------------

TEST_CASE("the callback's part of the spectrum allocates nothing, and neither does the read", "[effects][spectrum][alloc]") {
    RackBench bench;
    const uint32_t eq = makeEq(*bench.pool);
    const uint32_t second = makeEq(*bench.pool);
    uint32_t compressor = 0;
    REQUIRE(bench.pool->create(TEMBRA_EFFECT_COMPRESSOR, nullptr, 0, compressor) == TEMBRA_OK);
    REQUIRE(bench.chain({eq, compressor, second}) == TEMBRA_OK);

    PinkNoise noise(0x5bec7, 0.2f);
    std::vector<float> stereo(2 * 1024);
    const auto sound = [&](uint32_t blocks) {
        for (uint32_t i = 0; i < blocks; ++i) {
            const uint32_t frames = 1 + (i * 131) % 1024;
            noise.fill(stereo.data(), frames);
            const NoAllocation armed;  // the table read, the taps' aim, the rack with its taps, the end of the block
            bench.block(stereo.data(), frames);
        }
    };
    std::vector<float> bands(256);
    int32_t results = 0;
    const auto readAll = [&] {
        const NoAllocation armed;  // the host's side: the window taken, the transform, the bands
        for (uint32_t slot = 0; slot < EffectPool::kWatchSlots; ++slot) {
            results |= bench.pool->readSpectrum(slot, bands.data(), 96);
            results |= bench.pool->readSpectrum(slot, bands.data(), 256);
        }
    };

    readAll();  // the first read of a layout works its bands out: that is before the count starts
    const AllocationCount before = AllocationCount::now();
    REQUIRE(bench.pool->watch(0, eq) == TEMBRA_OK);
    REQUIRE(bench.pool->watch(5, second) == TEMBRA_OK);
    REQUIRE(bench.pool->watch(6, compressor) == TEMBRA_OK);
    sound(40);
    readAll();
    REQUIRE(bench.pool->watch(0, second) == TEMBRA_OK);  // another equaliser: zeros, then its sound
    REQUIRE(bench.pool->watch(5, 0) == TEMBRA_OK);
    sound(40);
    readAll();
    REQUIRE(bench.pool->setRackEnabled(0, false) == TEMBRA_OK);  // not processed: zeros
    sound(40);
    readAll();
    REQUIRE(bench.pool->setRackEnabled(0, true) == TEMBRA_OK);
    sound(40);
    readAll();
    const AllocationCount after = AllocationCount::now();

    CHECK(after.allocations == before.allocations);
    CHECK(after.frees == before.frees);
    CHECK(results == TEMBRA_OK);
    CHECK(bench.pool->spectrumWindowForTest(0).handle == second);
    CHECK_FALSE(allFloor(read(*bench.pool, 0)));
}

TEST_CASE("a host thread reads the spectrum while the callback fills it: every read is whole", "[effects][spectrum][rt]") {
    RackBench bench;
    const uint32_t eq = makeEq(*bench.pool);
    REQUIRE(bench.chain({eq}) == TEMBRA_OK);
    REQUIRE(bench.pool->watch(0, eq) == TEMBRA_OK);
    std::atomic<bool> done{false};
    std::atomic<uint64_t> reads{0};
    std::atomic<uint64_t> wrong{0};
    std::atomic<uint64_t> tones{0};
    const uint32_t at = bandOf(1000.0);
    std::thread reader([&] {
        float bands[kBands];
        while (!done.load(std::memory_order_acquire)) {
            if (bench.pool->readSpectrum(0, bands, kBands) != TEMBRA_OK) wrong.fetch_add(1);
            uint32_t top = 0;
            for (uint32_t i = 0; i < kBands; ++i) {
                if (!(bands[i] >= kSpectrumFloorDb && bands[i] <= 0.5f)) wrong.fetch_add(1);
                if (bands[i] > bands[top]) top = i;
            }
            // A window is the tone, the zeros between two watches, or the tone coming in after them: never anything else.
            if (bands[top] != kSpectrumFloorDb) {
                if (top != at) wrong.fetch_add(1);
                tones.fetch_add(1);
            }
            reads.fetch_add(1);
        }
    });
    // The callback: the tone in blocks of 256, the watch taken away and given back every so often, for at least three
    // seconds of sound and until the reader has seen the tone twenty times (it is given ten seconds on any machine).
    const Clock::time_point deadline = Clock::now() + std::chrono::seconds(10);
    for (uint32_t round = 0; round < 30 || tones.load() < 20; ++round) {
        REQUIRE(Clock::now() < deadline);
        if (round % 5 == 4) REQUIRE(bench.pool->watch(0, 0) == TEMBRA_OK);
        bench.run(256, 256, sine(1000.0, 0.5f));
        if (round % 5 == 4) REQUIRE(bench.pool->watch(0, eq) == TEMBRA_OK);
        bench.run(18 * 256, 256, sine(1000.0, 0.5f));
        std::this_thread::yield();
    }
    done.store(true, std::memory_order_release);
    reader.join();
    CHECK(wrong.load() == 0);
    CHECK(reads.load() > 0);
    CHECK(tones.load() >= 20);
}

// --- Through the C ABI -----------------------------------------------------------------------------------------------------


TEST_CASE("the monitored input through the armed track's equaliser reads its spectrum through the ABI, and the floor once the transport closes", "[effects][spectrum][abi]") {
    tembra::FakeAudioDevice* fake = installFake();
    CHECK(allFloor(readAbi(0)));  // no transport: the floor, not an error
    openMonitoringTrackZero();
    uint32_t eq = 0;
    uint32_t compressor = 0;
    REQUIRE(tembra_effect_create(TEMBRA_EFFECT_EQ, nullptr, 0, &eq) == TEMBRA_OK);
    REQUIRE(tembra_effect_create(TEMBRA_EFFECT_COMPRESSOR, nullptr, 0, &compressor) == TEMBRA_OK);
    const uint32_t chain[2] = {eq, compressor};
    REQUIRE(tembra_rack_set(0, chain, 2) == TEMBRA_OK);
    REQUIRE(tembra_effects_watch(3, eq) == TEMBRA_OK);
    REQUIRE(tembra_effects_watch(4, compressor) == TEMBRA_OK);
    CHECK(allFloor(readAbi(3)));  // watched, nothing rendered yet

    uint64_t frame = 0;
    pullTone(fake, 1000.0, 0.5f, 3 * kSpectrumWindow, frame);
    const std::vector<float> bands = readAbi(3);
    const uint32_t at = bandOf(1000.0);
    CHECK(loudest(bands) == at);
    CHECK(bands[at] <= -6.0f);
    CHECK(bands[at] >= -7.6f);
    CHECK(bands[bandOf(250.0)] <= bands[at] - 40.0f);
    CHECK(bands[bandOf(4000.0)] <= bands[at] - 40.0f);
    CHECK(allFloor(readAbi(4)));  // the compressor's slot
    CHECK(allFloor(readAbi(0)));  // an empty one
    // The compressor's readings are where they were: the two reads do not disturb each other.
    tembra_effect_levels levels{};
    tembra_effects_read(&levels);
    CHECK((levels.active_mask & (1u << 4)) != 0);

    // An equaliser on the master shows the whole mix (FR-073).
    uint32_t masterEq = 0;
    REQUIRE(tembra_effect_create(TEMBRA_EFFECT_EQ, nullptr, 0, &masterEq) == TEMBRA_OK);
    REQUIRE(tembra_rack_set(TEMBRA_RACK_MASTER_INDEX, &masterEq, 1) == TEMBRA_OK);
    REQUIRE(tembra_effects_watch(0, masterEq) == TEMBRA_OK);
    pullTone(fake, 1000.0, 0.5f, 3 * kSpectrumWindow, frame);
    CHECK(loudest(readAbi(0)) == at);

    // Monitoring stops: the input no longer passes the rack, and the picture has sunk a window later.
    REQUIRE(tembra_transport_set_monitor(0, 0) == TEMBRA_OK);
    pullTone(fake, 1000.0, 0.5f, 2 * kSpectrumWindow, frame);
    CHECK(allFloor(readAbi(3)));

    tembra_transport_close();
    CHECK(allFloor(readAbi(3)));
    CHECK(allFloor(readAbi(0)));
}

TEST_CASE("the spectrum read returns within a millisecond while another thread holds the command mutex, and costs little", "[effects][spectrum][abi][rt]") {
    tembra::FakeAudioDevice* fake = installFake();
    openMonitoringTrackZero();
    uint32_t eq = 0;
    REQUIRE(tembra_effect_create(TEMBRA_EFFECT_EQ, nullptr, 0, &eq) == TEMBRA_OK);
    REQUIRE(tembra_rack_set(0, &eq, 1) == TEMBRA_OK);
    REQUIRE(tembra_effects_watch(0, eq) == TEMBRA_OK);
    uint64_t frame = 0;
    pullTone(fake, 1000.0, 0.5f, 3 * kSpectrumWindow, frame);
    float bands[kBands];
    REQUIRE(tembra_effects_read_spectrum(0, bands, kBands) == TEMBRA_OK);  // the layout of 96 bands is worked out here

    std::atomic<bool> held{false};
    std::thread holder([&] {
        const std::unique_lock<std::mutex> hold = tembra::EngineCore::instance().holdCommandsForTest();
        held.store(true, std::memory_order_release);
        std::this_thread::sleep_for(std::chrono::milliseconds(200));
    });
    while (!held.load(std::memory_order_acquire)) std::this_thread::yield();
    pullTone(fake, 1000.0, 0.5f, 1024, frame);  // the callback goes on meanwhile: a new window is there to take
    std::fill(std::begin(bands), std::end(bands), 99.0f);
    const Clock::time_point start = Clock::now();
    const int32_t result = tembra_effects_read_spectrum(0, bands, kBands);
    const Clock::duration took = Clock::now() - start;
    holder.join();

    // The mutex is held for 200 ms: a read that waited behind it would take that long. A millisecond on a development
    // Mac; 20 ms on GitHub's shared macOS runners, which preempt the test thread for milliseconds at a time.
    const auto bound = std::getenv("GITHUB_ACTIONS") != nullptr ? std::chrono::milliseconds(20) : std::chrono::milliseconds(1);
    INFO("tembra_effects_read_spectrum took " << std::chrono::duration_cast<std::chrono::microseconds>(took).count() << " us");
    CHECK(result == TEMBRA_OK);
    CHECK(took < bound);
    uint32_t top = 0;
    for (uint32_t i = 0; i < kBands; ++i) {
        if (bands[i] > bands[top]) top = i;
    }
    CHECK(top == bandOf(1000.0));  // it did its whole work meanwhile

    // The cost of one read with a window of sound in hand (the transform runs every time): the equaliser's plot asks
    // thirty times a second from a background thread, so a second of the picture costs thirty of these.
    std::vector<double> micros;
    micros.reserve(400);
    for (int i = 0; i < 400; ++i) {
        if (i % 4 == 0) pullTone(fake, 1000.0, 0.5f, 1024, frame);
        const Clock::time_point from = Clock::now();
        const int32_t read = tembra_effects_read_spectrum(0, bands, kBands);
        micros.push_back(std::chrono::duration<double, std::micro>(Clock::now() - from).count());
        REQUIRE(read == TEMBRA_OK);
    }
    std::sort(micros.begin(), micros.end());
    const double median = micros[micros.size() / 2];
    const double worst = micros.back();
    std::printf("\ntembra_effects_read_spectrum, 96 bands of a 4 096-point window: median %.1f us, worst %.1f us of 400 reads; thirty a second are %.3f %% of one core\n\n",
                median, worst, 30.0 * median / 1e6 * 100.0);
    CHECK(median < 500.0);  // half a millisecond: 1.5 % of a core at thirty a second, on the slowest machine that runs this
    tembra_transport_close();
}
