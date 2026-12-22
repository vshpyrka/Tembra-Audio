// The revision-9 ABI (feature 013, T024; contracts/engine-c-abi-v9.md): states, arguments, every function within a
// millisecond while the command mutex is held, the sizes of the structs. Driven through a FakeAudioDevice; the mutex
// is held from a second thread through the engine core's test seam, as mixer_abi_test does for the mixer.
#include <catch2/catch_test_macros.hpp>

#include <atomic>
#include <chrono>
#include <cstddef>
#include <cstdlib>
#include <limits>
#include <memory>
#include <thread>
#include <vector>

#include "core/engine_core.h"
#include "effects/effect_kinds.h"
#include "effects/effect_pool.h"
#include "fake_audio_device.h"
#include "tembra_engine.h"

namespace {

using Clock = std::chrono::steady_clock;
using tembra::fx::EffectPool;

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

void openWithTwoTracks() {
    tembra_transport_config config{};
    REQUIRE(tembra_transport_open(&config) == TEMBRA_OK);
    tembra_arrangement arrangement{};
    arrangement.track_count = 2;
    for (uint32_t t = 0; t < 2; ++t) {
        arrangement.tracks[t].gain_linear = 1.0f;
        arrangement.tracks[t].audible = 1;
    }
    REQUIRE(tembra_transport_set_arrangement(&arrangement) == TEMBRA_OK);
}

void pull(tembra::FakeAudioDevice* fake, int blocks) {
    std::vector<float> stereo(2u * 256u);
    for (int i = 0; i < blocks; ++i) fake->pullOutput(stereo.data(), 256);
}

uint32_t create(uint32_t kind) {
    uint32_t handle = 0;
    REQUIRE(tembra_effect_create(kind, nullptr, 0, &handle) == TEMBRA_OK);
    REQUIRE(handle != 0);
    return handle;
}

/** Every command of the nine with arguments that are fine; all must answer [expected]. */
void expectFromEveryCommand(int32_t expected, uint32_t handle) {
    uint32_t made = 9;
    CHECK(tembra_effect_create(TEMBRA_EFFECT_EQ, nullptr, 0, &made) == expected);
    CHECK(made == 0);
    CHECK(tembra_effect_destroy(handle) == expected);
    CHECK(tembra_rack_set(0, nullptr, 0) == expected);
    CHECK(tembra_rack_set(0, &handle, 1) == expected);
    CHECK(tembra_rack_set_enabled(0, 1) == expected);
    CHECK(tembra_effect_set_enabled(handle, 1) == expected);
    CHECK(tembra_effect_set_param(handle, 0, 0.0f) == expected);
    const float value = 0.0f;
    CHECK(tembra_effect_set_params(handle, &value, 1) == expected);
    CHECK(tembra_effects_watch(0, handle) == expected);
    CHECK(tembra_effects_watch(0, 0) == expected);
}

void expectZeroRead() {
    tembra_effect_levels levels;
    levels.block = 7;
    levels.active_mask = 0xff;
    for (uint32_t n = 0; n < TEMBRA_EFFECT_WATCH_SLOTS; ++n) {
        levels.reduction_db[n] = -3.0f;
        levels.input_db[n] = -12.0f;
    }
    tembra_effects_read(&levels);
    CHECK(levels.block == 0);
    CHECK(levels.active_mask == 0);
    for (uint32_t n = 0; n < TEMBRA_EFFECT_WATCH_SLOTS; ++n) {
        CHECK(levels.reduction_db[n] == 0.0f);
        CHECK(levels.input_db[n] == 0.0f);
    }
}

}  // namespace

TEST_CASE("without an open transport every effect command answers TEMBRA_ERR_STATE and the read gives zeros", "[effects][abi]") {
    tembra::FakeAudioDevice* fake = installFake();
    const uint32_t someHandle = EffectPool::handleOf(0, 1);
    expectFromEveryCommand(TEMBRA_ERR_STATE, someHandle);
    expectZeroRead();
    tembra_effects_read(nullptr);  // tolerated

    // The other audio states are not a transport either.
    REQUIRE(tembra_tone_start(440.0, 0) == TEMBRA_OK);
    expectFromEveryCommand(TEMBRA_ERR_STATE, someHandle);
    tembra_tone_stop();
    REQUIRE(tembra_metronome_start() == TEMBRA_OK);
    expectFromEveryCommand(TEMBRA_ERR_STATE, someHandle);
    tembra_metronome_stop();

    // Open: they work. Closed again: the handle that worked is refused with the state, like every other.
    openWithTwoTracks();
    const uint32_t handle = create(TEMBRA_EFFECT_COMPRESSOR);
    CHECK(tembra_effect_set_param(handle, 0, -20.0f) == TEMBRA_OK);
    CHECK(tembra_rack_set(0, &handle, 1) == TEMBRA_OK);
    CHECK(tembra_effects_watch(0, handle) == TEMBRA_OK);
    pull(fake, 2);
    tembra_effect_levels levels{};
    tembra_effects_read(&levels);
    CHECK(levels.block >= 2);
    tembra_transport_close();
    expectFromEveryCommand(TEMBRA_ERR_STATE, handle);
    expectZeroRead();
}

TEST_CASE("the effect commands check their arguments: kinds, counts, values, indices, handles, targets and slots", "[effects][abi]") {
    installFake();
    openWithTwoTracks();
    const float nan = std::numeric_limits<float>::quiet_NaN();
    const float values[tembra::fx::kMaxParams] = {};  // enough for every kind: the equaliser reads twenty-four
    uint32_t handle = 5;

    // create
    CHECK(tembra_effect_create(0, nullptr, 0, &handle) == TEMBRA_ERR_ARGUMENT);  // an unknown kind
    CHECK(handle == 0);
    CHECK(tembra_effect_create(6, nullptr, 0, &handle) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_create(TEMBRA_EFFECT_DISTORTION, values, 6, &handle) == TEMBRA_ERR_ARGUMENT);  // five settings
    CHECK(tembra_effect_create(TEMBRA_EFFECT_COMPRESSOR, values, 7, &handle) == TEMBRA_ERR_ARGUMENT);  // six
    CHECK(tembra_effect_create(TEMBRA_EFFECT_REVERB, values, 5, &handle) == TEMBRA_ERR_ARGUMENT);      // four
    CHECK(tembra_effect_create(TEMBRA_EFFECT_DELAY, values, 8, &handle) == TEMBRA_ERR_ARGUMENT);       // seven
    CHECK(tembra_effect_create(TEMBRA_EFFECT_EQ, nullptr, 25, &handle) == TEMBRA_ERR_ARGUMENT);        // twenty-four
    const float broken[2] = {0.5f, nan};
    CHECK(tembra_effect_create(TEMBRA_EFFECT_REVERB, broken, 2, &handle) == TEMBRA_ERR_ARGUMENT);  // a value that is not a number
    CHECK(tembra_effect_create(TEMBRA_EFFECT_REVERB, nullptr, 2, &handle) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_create(TEMBRA_EFFECT_REVERB, nullptr, 0, nullptr) == TEMBRA_ERR_ARGUMENT);
    CHECK(handle == 0);
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
        INFO("kind " << kind);
        CHECK(tembra_effect_create(kind, values, tembra::fx::paramCount(kind), &handle) == TEMBRA_OK);
        CHECK(handle != 0);
        CHECK(static_cast<int32_t>(handle) > 0);
    }

    const uint32_t compressor = create(TEMBRA_EFFECT_COMPRESSOR);
    const uint32_t stale = create(TEMBRA_EFFECT_EQ);
    REQUIRE(tembra_effect_destroy(stale) == TEMBRA_OK);

    // the settings
    CHECK(tembra_effect_set_param(compressor, 5, 3.0f) == TEMBRA_OK);
    CHECK(tembra_effect_set_param(compressor, 6, 3.0f) == TEMBRA_ERR_ARGUMENT);  // an index beyond the kind
    CHECK(tembra_effect_set_param(compressor, TEMBRA_EFFECT_MAX_PARAMS, 3.0f) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_set_param(compressor, 0, nan) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_set_param(stale, 0, 0.0f) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_set_param(0, 0, 0.0f) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_set_params(compressor, values, 6) == TEMBRA_OK);
    CHECK(tembra_effect_set_params(compressor, values, 7) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_set_params(compressor, broken, 2) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_set_params(compressor, nullptr, 2) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_set_params(stale, values, 1) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_set_enabled(compressor, 0) == TEMBRA_OK);
    CHECK(tembra_effect_set_enabled(stale, 0) == TEMBRA_ERR_ARGUMENT);
    // Values are clamped to the DSP contract's ranges, not refused.
    CHECK(tembra_effect_set_param(compressor, tembra::fx::compressor::kRatio, 400.0f) == TEMBRA_OK);
    const EffectPool& pool = tembra::EngineCore::instance().effectPoolForTest();
    CHECK(pool.params(EffectPool::slotOf(compressor)).value[tembra::fx::compressor::kRatio].load() == 20.0f);

    // the racks
    std::vector<uint32_t> nine;
    for (int i = 0; i < 9; ++i) nine.push_back(create(TEMBRA_EFFECT_EQ));
    CHECK(tembra_rack_set(0, nine.data(), 9) == TEMBRA_ERR_ARGUMENT);  // more than eight
    CHECK(tembra_rack_set(0, nine.data(), 8) == TEMBRA_OK);
    CHECK(tembra_rack_set(1, &nine[3], 1) == TEMBRA_ERR_ARGUMENT);  // a handle another rack holds
    const uint32_t twice[2] = {nine[8], nine[8]};
    CHECK(tembra_rack_set(1, twice, 2) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_rack_set(1, &stale, 1) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_rack_set(1, nullptr, 1) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_rack_set(TEMBRA_RACK_MASTER_INDEX + 1, &nine[8], 1) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_rack_set(TEMBRA_RACK_MASTER_INDEX, &nine[8], 1) == TEMBRA_OK);
    CHECK(tembra_rack_set(63, nullptr, 0) == TEMBRA_OK);  // any track index: racks do not wait for the arrangement
    CHECK(tembra_rack_set_enabled(TEMBRA_RACK_MASTER_INDEX, 0) == TEMBRA_OK);
    CHECK(tembra_rack_set_enabled(TEMBRA_RACK_MASTER_INDEX + 1, 0) == TEMBRA_ERR_ARGUMENT);

    // destroy
    CHECK(tembra_effect_destroy(nine[0]) == TEMBRA_ERR_STATE);  // a published rack names it
    CHECK(tembra_effect_destroy(stale) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effect_destroy(0) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_rack_set(0, nine.data() + 1, 7) == TEMBRA_OK);
    CHECK(tembra_effect_destroy(nine[0]) == TEMBRA_OK);
    CHECK(tembra_effect_destroy(nine[0]) == TEMBRA_ERR_ARGUMENT);

    // the watch
    CHECK(tembra_effects_watch(TEMBRA_EFFECT_WATCH_SLOTS, compressor) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effects_watch(0, stale) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_effects_watch(TEMBRA_EFFECT_WATCH_SLOTS - 1, compressor) == TEMBRA_OK);
    CHECK(tembra_effects_watch(TEMBRA_EFFECT_WATCH_SLOTS - 1, 0) == TEMBRA_OK);
    tembra_transport_close();
}

TEST_CASE("every one of the nine effect functions returns within a millisecond while another thread holds the command mutex", "[effects][abi][rt]") {
    tembra::FakeAudioDevice* fake = installFake();
    openWithTwoTracks();
    pull(fake, 2);
    const uint32_t eq = create(TEMBRA_EFFECT_EQ);
    const uint32_t compressor = create(TEMBRA_EFFECT_COMPRESSOR);
    const uint32_t spare = create(TEMBRA_EFFECT_REVERB);
    float eqValues[24];
    for (uint32_t i = 0; i < 24; ++i) eqValues[i] = tembra::fx::paramRange(TEMBRA_EFFECT_EQ, i).fallback;
    eqValues[tembra::fx::eq::kGainDb] = 6.0f;

    std::atomic<bool> held{false};
    std::thread holder([&] {
        const std::unique_lock<std::mutex> hold = tembra::EngineCore::instance().holdCommandsForTest();
        held.store(true, std::memory_order_release);
        std::this_thread::sleep_for(std::chrono::milliseconds(200));
    });
    while (!held.load(std::memory_order_acquire)) std::this_thread::yield();

    // Each of the nine is timed by itself; nothing is asserted until the mutex is free again.
    struct Timed {
        const char* name;
        int32_t result;
        Clock::duration took;
    };
    std::vector<Timed> calls;
    calls.reserve(10);
    const auto timed = [&calls](const char* name, const auto& call) {
        const Clock::time_point start = Clock::now();
        const int32_t result = call();
        calls.push_back(Timed{name, result, Clock::now() - start});
    };
    uint32_t made = 0;
    uint32_t delay = 0;
    const uint32_t chain[2] = {eq, compressor};
    tembra_effect_levels levels{};
    timed("tembra_effect_create", [&] { return tembra_effect_create(TEMBRA_EFFECT_COMPRESSOR, nullptr, 0, &made); });
    timed("tembra_effect_destroy", [&] { return tembra_effect_destroy(spare); });
    timed("tembra_rack_set", [&] { return tembra_rack_set(0, chain, 2); });
    timed("tembra_rack_set_enabled", [&] { return tembra_rack_set_enabled(0, 0); });
    timed("tembra_effect_set_enabled", [&] { return tembra_effect_set_enabled(eq, 0); });
    timed("tembra_effect_set_param", [&] { return tembra_effect_set_param(compressor, tembra::fx::compressor::kThresholdDb, -30.0f); });
    timed("tembra_effect_set_params", [&] { return tembra_effect_set_params(eq, eqValues, 24); });
    timed("tembra_effects_watch", [&] { return tembra_effects_watch(1, compressor); });
    timed("tembra_effects_read", [&] {
        tembra_effects_read(&levels);
        return static_cast<int32_t>(TEMBRA_OK);
    });
    // The largest effect, a delay with its six-second lines, by itself: its create allocates and touches megabytes on
    // this thread, which is its own cost (the facade's cost test bounds it on the devices), not a wait.
    const Clock::time_point delayStart = Clock::now();
    const int32_t delayCreated = tembra_effect_create(TEMBRA_EFFECT_DELAY, nullptr, 0, &delay);
    const Clock::duration delayTook = Clock::now() - delayStart;
    holder.join();

    // The mutex is held for 200 ms: a call that waited behind it would take that long. A millisecond on a development
    // Mac; 20 ms on GitHub's shared macOS runners, which preempt the test thread for milliseconds at a time.
    const auto bound = std::getenv("GITHUB_ACTIONS") != nullptr ? std::chrono::milliseconds(20) : std::chrono::milliseconds(1);
    REQUIRE(calls.size() == 9);
    for (const Timed& call : calls) {
        INFO(call.name << " took " << std::chrono::duration_cast<std::chrono::microseconds>(call.took).count() << " us");
        CHECK(call.result == TEMBRA_OK);
        CHECK(call.took < bound);
    }
    INFO("creating a delay took " << std::chrono::duration_cast<std::chrono::microseconds>(delayTook).count() << " us");
    CHECK(delayCreated == TEMBRA_OK);
    CHECK(delayTook < std::chrono::milliseconds(50));  // a quarter of the hold: it did not wait for it

    // What was done while the mutex was held is there.
    EffectPool& pool = tembra::EngineCore::instance().effectPoolForTest();
    CHECK(pool.resolve(made) >= 0);
    CHECK(pool.resolve(delay) >= 0);
    CHECK(pool.resolve(spare) == -1);
    CHECK_FALSE(pool.rackEnabled(0));
    CHECK_FALSE(pool.params(EffectPool::slotOf(eq)).isEnabled());
    CHECK(pool.params(EffectPool::slotOf(compressor)).value[tembra::fx::compressor::kThresholdDb].load() == -30.0f);
    CHECK(pool.params(EffectPool::slotOf(eq)).value[tembra::fx::eq::kGainDb].load() == 6.0f);
    CHECK(tembra_effect_destroy(eq) == TEMBRA_ERR_STATE);  // racked
    pull(fake, 2);
    tembra_effects_read(&levels);
    CHECK(levels.block >= 4);  // the watch took: the callback publishes
    tembra_transport_close();
}

TEST_CASE("the health read of the overload watch returns within a millisecond while another thread holds the command mutex", "[effects][abi][rt]") {
    // Since feature 013 the app reads the engine's health on its main thread once a second in every build (the session's
    // overload watch, spec FR-056). A read that falls while a command holds the mutex (record-stop's drain, play's prime,
    // an open or a close of the transport) must not wait for it.
    tembra::FakeAudioDevice* fake = installFake();
    openWithTwoTracks();
    pull(fake, 2);
    tembra_audio_health before{};
    REQUIRE(tembra_engine_audio_health(&before) == 0);

    std::atomic<bool> held{false};
    std::thread holder([&] {
        const std::unique_lock<std::mutex> hold = tembra::EngineCore::instance().holdCommandsForTest();
        held.store(true, std::memory_order_release);
        std::this_thread::sleep_for(std::chrono::milliseconds(200));
    });
    while (!held.load(std::memory_order_acquire)) std::this_thread::yield();
    pull(fake, 3);  // the callback goes on meanwhile
    tembra_audio_health during{};
    const Clock::time_point start = Clock::now();
    const int32_t result = tembra_engine_audio_health(&during);
    const Clock::duration took = Clock::now() - start;
    holder.join();

    const auto bound = std::getenv("GITHUB_ACTIONS") != nullptr ? std::chrono::milliseconds(20) : std::chrono::milliseconds(1);
    INFO("tembra_engine_audio_health took " << std::chrono::duration_cast<std::chrono::microseconds>(took).count() << " us");
    CHECK(result == 0);
    CHECK(took < bound);
    // Everything the callback counts is as fresh as ever; only the capture counters, which the mutex guards, are those
    // of the reading before.
    CHECK(during.callbacks == before.callbacks + 3);
    CHECK(during.input_overruns == before.input_overruns);
    CHECK(during.record_backlog == before.record_backlog);
    CHECK(during.input_xruns == before.input_xruns);
    tembra_transport_close();
}

TEST_CASE("setters that race the transport's close store into blocks that outlive it and end refused", "[effects][abi][rt]") {
    for (int round = 0; round < 20; ++round) {
        installFake();
        openWithTwoTracks();
        const uint32_t handle = create(TEMBRA_EFFECT_COMPRESSOR);
        REQUIRE(tembra_rack_set(0, &handle, 1) == TEMBRA_OK);
        std::atomic<bool> go{false};
        std::atomic<bool> stop{false};
        std::atomic<int> unexpected{0};
        std::thread setter([&] {
            while (!go.load(std::memory_order_acquire)) std::this_thread::yield();
            const float values[6] = {-20.0f, 4.0f, 10.0f, 100.0f, 6.0f, 0.0f};
            tembra_effect_levels levels{};
            while (!stop.load(std::memory_order_acquire)) {
                const int32_t results[5] = {
                    tembra_effect_set_param(handle, 0, -24.0f),
                    tembra_effect_set_params(handle, values, 6),
                    tembra_effect_set_enabled(handle, 1),
                    tembra_rack_set_enabled(0, 1),
                    tembra_effects_watch(0, handle),
                };
                tembra_effects_read(&levels);
                for (const int32_t result : results) {
                    // Before the close: done. After it: the state, or a stale handle while the pool is being emptied.
                    if (result != TEMBRA_OK && result != TEMBRA_ERR_STATE && result != TEMBRA_ERR_ARGUMENT) unexpected.fetch_add(1);
                }
            }
        });
        go.store(true, std::memory_order_release);
        std::this_thread::sleep_for(std::chrono::microseconds(200 + 100 * round));
        tembra_transport_close();
        std::this_thread::sleep_for(std::chrono::microseconds(200));
        stop.store(true, std::memory_order_release);
        setter.join();
        CHECK(unexpected.load() == 0);
        CHECK(tembra_effect_set_param(handle, 0, -24.0f) == TEMBRA_ERR_STATE);
        // The next transport starts with none: the handle of the last one is stale there.
        openWithTwoTracks();
        CHECK(tembra_effect_set_param(handle, 0, -24.0f) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_effect_destroy(handle) == TEMBRA_ERR_ARGUMENT);
        tembra_transport_close();
    }
}

TEST_CASE("the readings struct and the effects' constants are the contract's", "[effects][abi]") {
    static_assert(sizeof(tembra_effect_levels) == 80, "the record the seqlock copies is 80 bytes");
    static_assert(offsetof(tembra_effect_levels, block) == 0, "block first");
    static_assert(offsetof(tembra_effect_levels, reduction_db) == 8, "eight reductions follow the block");
    static_assert(offsetof(tembra_effect_levels, input_db) == 40, "eight input peaks follow the reductions");
    static_assert(offsetof(tembra_effect_levels, active_mask) == 72, "the active bits");
    static_assert(offsetof(tembra_effect_levels, _reserved) == 76, "a reserved word closes the struct");
    static_assert(sizeof(tembra_audio_health) == 80, "revision 9 appends broken_output; revision 12 takes the word after it and appends two more; revision 13 two more");
    static_assert(offsetof(tembra_audio_health, broken_output) == 56, "broken_output follows master_clips");
    static_assert(TEMBRA_RACK_MASTER_INDEX == TEMBRA_MIXER_MASTER_INDEX, "the master's rack is target 64, as the mixer's master");
    static_assert(TEMBRA_EFFECT_MAX_HANDLES == (TEMBRA_RACK_MASTER_INDEX + 1) * TEMBRA_RACK_MAX_EFFECTS, "65 racks of 8");
    static_assert(TEMBRA_EFFECT_MAX_PARAMS == 24u, "the equaliser's four bands of six");
    static_assert(TEMBRA_EFFECT_WATCH_SLOTS == 8u, "eight watch slots");
    static_assert(TEMBRA_EFFECT_DELAY == 5u, "the five kinds are 1..5");
    REQUIRE(TEMBRA_ENGINE_ABI_VERSION == 13u);  // revision 10 adds the spectrum's read (effect_spectrum_test) and changes nothing here; 12 is the drums', 13 automation's
    REQUIRE(tembra_engine_abi_version() == 13u);
}
