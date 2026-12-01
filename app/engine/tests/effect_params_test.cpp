// The settings block (feature 013, T023; research R7): whole sets from four writer threads while a reader copies, the
// version's parity, stale generations and unknown handles.
#include <catch2/catch_test_macros.hpp>

#include <atomic>
#include <chrono>
#include <cstdint>
#include <memory>
#include <thread>
#include <vector>

#include "effects/effect_params.h"
#include "effects/effect_pool.h"
#include "tembra_engine.h"
#include "test_effects.h"

using tembra::fx::EffectParams;
using tembra::fx::EffectPool;
using tembra::fx::kMaxParams;

TEST_CASE("whole sets written from four threads reach a reader as one write or not at all", "[effects][params]") {
    EffectParams params;
    std::atomic<bool> stop{false};
    std::vector<std::thread> writers;
    for (uint32_t writer = 0; writer < 4; ++writer) {
        writers.emplace_back([&params, &stop, writer] {
            float values[kMaxParams];
            for (uint32_t round = 0; !stop.load(std::memory_order_acquire); ++round) {
                // One stamp in all 24 places: a copy that mixed two writes would hold two stamps.
                const float stamp = static_cast<float>(writer * 100000u + round % 100000u);
                for (float& value : values) value = stamp;
                params.setAll(values, kMaxParams);
                std::this_thread::yield();
            }
        });
    }
    float copy[kMaxParams];
    uint32_t seen = UINT32_MAX;
    int copies = 0;
    int mixed = 0;
    int oddVersions = 0;
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(10);
    while (copies < 2000 && std::chrono::steady_clock::now() < deadline) {
        if (!params.take(copy, seen)) continue;
        ++copies;
        if ((seen & 1u) != 0) ++oddVersions;
        for (uint32_t i = 1; i < kMaxParams; ++i) {
            if (copy[i] != copy[0]) {
                ++mixed;
                break;
            }
        }
    }
    stop.store(true, std::memory_order_release);
    for (std::thread& writer : writers) writer.join();
    // How many sets a busy machine takes in the ten seconds is its own business (a hosted runner took 1 228 with the
    // simulator's tests beside it); what is asked for is that none of those it took was a mix.
    INFO("took " << copies << " sets");
    REQUIRE(copies >= 200);
    CHECK(mixed == 0);
    CHECK(oddVersions == 0);
    // Every writer has finished its last set: the version is even again.
    CHECK((params.version.load() & 1u) == 0);
}

TEST_CASE("presets pushed from four threads are applied by a rack as one whole set each", "[effects][params][rack]") {
    // The same promise through the engine's own optimised code (the effects' sources are built at -O2): the writers are
    // EffectPool::setParams, the reader is the rack's once-per-block take, and what the effect is given by apply() is
    // looked at. This is the case that caught the reader looking at the version before it had read the values: on a
    // weakly ordered processor about one applied set in two hundred was a mix of two presets.
    tembra::testfx::RackBench bench;
    tembra::testfx::Probe probe;
    const uint32_t handle = bench.add(std::make_unique<tembra::testfx::ProbedEffect>(&probe));
    REQUIRE(handle != 0);
    REQUIRE(bench.chain({handle}) == TEMBRA_OK);
    std::atomic<bool> stop{false};
    std::vector<std::thread> writers;
    for (uint32_t writer = 0; writer < 4; ++writer) {
        writers.emplace_back([&bench, &stop, handle, writer] {
            float values[kMaxParams];
            for (uint32_t round = 0; !stop.load(std::memory_order_acquire); ++round) {
                const float stamp = static_cast<float>(writer * 100000u + round % 100000u);
                for (float& value : values) value = stamp;
                bench.pool->setParams(handle, values, kMaxParams);
                std::this_thread::yield();
            }
        });
    }
    float stereo[2] = {0.0f, 0.0f};
    int applied = 0;
    int mixed = 0;
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(20);
    while (applied < 20000 && std::chrono::steady_clock::now() < deadline) {
        const int before = probe.applies;
        bench.block(stereo, 1);  // one render block: the rack takes the settings once
        if (probe.applies == before) continue;
        ++applied;
        for (uint32_t i = 1; i < kMaxParams; ++i) {
            if (probe.values[i] != probe.values[0]) {
                ++mixed;
                break;
            }
        }
    }
    stop.store(true, std::memory_order_release);
    for (std::thread& writer : writers) writer.join();
    // What is asked for is that no applied set is a mix of two; how many sets a machine applies in the time is its own
    // business. A developer's machine reaches the 20 000 in under a second, a hosted macOS runner with three cores and
    // the simulator's tests beside it applied 4 216 to 9 149 in the twenty seconds (2026-12-01). The fault this case
    // caught showed in about one applied set of two hundred, so a thousand is five times what it takes to meet it.
    INFO("applied " << applied << " sets");
    REQUIRE(applied >= 1000);
    CHECK(mixed == 0);
}

TEST_CASE("the version is even after every write and the reader takes each change once", "[effects][params]") {
    EffectParams params;
    float copy[kMaxParams];
    uint32_t seen = UINT32_MAX;
    REQUIRE(params.take(copy, seen));  // a new block is a whole set of zeros
    CHECK(copy[0] == 0.0f);
    CHECK_FALSE(params.take(copy, seen));  // nothing changed since

    params.set(3, 0.5f);
    CHECK((params.version.load() & 1u) == 0);
    REQUIRE(params.take(copy, seen));
    CHECK(copy[3] == 0.5f);
    CHECK_FALSE(params.take(copy, seen));

    float values[kMaxParams];
    for (uint32_t i = 0; i < kMaxParams; ++i) values[i] = static_cast<float>(i);
    params.setAll(values, 7);  // the first seven as one set, the others kept
    CHECK((params.version.load() & 1u) == 0);
    REQUIRE(params.take(copy, seen));
    for (uint32_t i = 0; i < 7; ++i) CHECK(copy[i] == static_cast<float>(i));
    CHECK(copy[7] == 0.0f);
}

TEST_CASE("a set that is being written is left alone and read at the next block", "[effects][params]") {
    EffectParams params;
    float copy[kMaxParams];
    uint32_t seen = UINT32_MAX;
    REQUIRE(params.take(copy, seen));
    const uint32_t before = seen;
    // A writer of a whole set has taken the version to odd and stored half of its values.
    params.version.fetch_add(1);
    params.value[0].store(9.0f);
    CHECK_FALSE(params.take(copy, seen));
    CHECK(seen == before);
    // A single store arriving meanwhile keeps the version odd.
    params.set(1, 4.0f);
    CHECK_FALSE(params.take(copy, seen));
    params.version.fetch_add(1);  // the set is whole
    REQUIRE(params.take(copy, seen));
    CHECK(copy[0] == 9.0f);
    CHECK(copy[1] == 4.0f);
    CHECK((seen & 1u) == 0);
}

TEST_CASE("the switch is a store of its own and does not move the version", "[effects][params]") {
    EffectParams params;
    CHECK(params.isEnabled());
    const uint32_t version = params.version.load();
    params.setEnabled(false);
    CHECK_FALSE(params.isEnabled());
    CHECK(params.version.load() == version);
    params.setEnabled(true);
    CHECK(params.isEnabled());
}

TEST_CASE("a handle is a slot and a generation: a stale generation and an unknown handle are refused", "[effects][params][pool]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(48000);
    uint32_t handle = 0;
    REQUIRE(pool->create(TEMBRA_EFFECT_COMPRESSOR, nullptr, 0, handle) == TEMBRA_OK);
    REQUIRE(handle != 0);
    CHECK(static_cast<int32_t>(handle) > 0);  // the JNI returns it as a Kotlin Int
    const uint32_t slot = EffectPool::slotOf(handle);
    const uint32_t generation = EffectPool::generationOf(handle);
    CHECK(slot < EffectPool::kSlots);
    CHECK((generation & 1u) == 1);  // odd while the effect lives
    CHECK(pool->resolve(handle) == static_cast<int32_t>(slot));
    CHECK(pool->setParam(handle, 0, -20.0f) == TEMBRA_OK);

    // Unknown handles: nothing, another generation of the same slot, a slot beyond the pool, a slot never used.
    CHECK(pool->resolve(0) == -1);
    CHECK(pool->setParam(0, 0, -20.0f) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setParam(EffectPool::handleOf(slot, generation + 2), 0, -20.0f) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setParam(EffectPool::handleOf(slot, generation + 1), 0, -20.0f) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setParam(EffectPool::handleOf(EffectPool::kSlots, 1), 0, -20.0f) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setParam(EffectPool::handleOf(slot + 1, 1), 0, -20.0f) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setParam(handle | 0x80000000u, 0, -20.0f) == TEMBRA_ERR_ARGUMENT);

    // Destroyed: the same number is stale at once, for every call that takes a handle.
    const uint32_t versionBefore = pool->params(slot).version.load();
    REQUIRE(pool->destroy(handle) == TEMBRA_OK);
    CHECK(pool->resolve(handle) == -1);
    CHECK(pool->setParam(handle, 0, -30.0f) == TEMBRA_ERR_ARGUMENT);
    const float values[2] = {-30.0f, 2.0f};
    CHECK(pool->setParams(handle, values, 2) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setEnabled(handle, false) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->watch(0, handle) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->destroy(handle) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setRack(0, &handle, 1) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->params(slot).version.load() == versionBefore);  // nothing was stored
    CHECK(pool->params(slot).value[0].load() == -20.0f);
    pool->close();
}
