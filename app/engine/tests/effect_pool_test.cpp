// The effect pool (feature 013, T023; research R6): create, rack, destroy, the refusal while racked, the free two blocks
// later, the limit of 520 handles, everything freed when the transport closes, every page touched by create.
//
// The callback is played by the test: beginBlock() and endBlock() are what TransportRenderer calls once per render
// block, and a slot's lastHeld is what a rack writes while it still holds an effect the newest table dropped
// (effect_rack_test proves that with a real rack).
#include <catch2/catch_test_macros.hpp>

#include <unistd.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <limits>
#include <memory>
#include <thread>
#include <vector>

#include "alloc_hook.h"
#include "effects/effect_kinds.h"
#include "effects/effect_pool.h"
#include "effects/rack_table.h"
#include "tembra_engine.h"
#include "test_effects.h"

using tembra::fx::EffectPool;
using tembra::fx::RackTable;
using tembra::testfx::MeteredEffect;
using tembra::testfx::Probe;
using tembra::testfx::ProbedEffect;

namespace {

constexpr uint32_t kRate = 48000;

/** One render block with nothing in it, as the callback counts it. */
void block(EffectPool& pool, uint64_t rendererBlock = 0) {
    pool.beginBlock();
    pool.endBlock(rendererBlock);
}

uint32_t adopt(EffectPool& pool, Probe* probe) {
    uint32_t handle = 0;
    REQUIRE(pool.adoptForTest(std::make_unique<ProbedEffect>(probe), nullptr, 0, handle) == TEMBRA_OK);
    return handle;
}

}  // namespace

TEST_CASE("without an open transport the pool makes nothing and stores nothing", "[effects][pool]") {
    auto pool = std::make_unique<EffectPool>();
    CHECK_FALSE(pool->isOpen());
    uint32_t handle = 77;
    CHECK(pool->create(TEMBRA_EFFECT_EQ, nullptr, 0, handle) == TEMBRA_ERR_STATE);
    CHECK(handle == 0);
    CHECK(pool->destroy(1025) == TEMBRA_ERR_STATE);
    CHECK(pool->setRack(0, nullptr, 0) == TEMBRA_ERR_STATE);
    CHECK(pool->setRackEnabled(0, false) == TEMBRA_ERR_STATE);
    CHECK(pool->setEnabled(1025, false) == TEMBRA_ERR_STATE);
    CHECK(pool->setParam(1025, 0, 0.0f) == TEMBRA_ERR_STATE);
    const float value = 0.0f;
    CHECK(pool->setParams(1025, &value, 1) == TEMBRA_ERR_STATE);
    CHECK(pool->watch(0, 0) == TEMBRA_ERR_STATE);
    tembra_effect_levels levels;
    levels.block = 9;
    levels.active_mask = 3;
    levels.input_db[0] = -12.0f;
    pool->readLevels(levels);
    CHECK(levels.block == 0);
    CHECK(levels.active_mask == 0);
    CHECK(levels.input_db[0] == 0.0f);
    CHECK(pool->rackEnabled(0));  // every rack is on until its switch says otherwise
}

TEST_CASE("create prepares the effect at the transport's rate on the calling thread before the handle exists", "[effects][pool]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(44100);
    Probe probe;
    const uint32_t handle = adopt(*pool, &probe);
    // prepare() is where an effect allocates its buffers and fills them with zeros, which touches every page of a
    // delay's lines (Effect::prepare, DelayLine::prepare): it ran here, once, at the stream's rate, off the callback.
    CHECK(probe.prepares == 1);
    CHECK(probe.rate == 44100.0);
    CHECK(probe.prepareThread == std::this_thread::get_id());
    CHECK(probe.processCalls == 0);
    CHECK(pool->liveEffects() == 1);
    const uint32_t slot = EffectPool::slotOf(handle);
    CHECK(pool->slot(slot).effect != nullptr);
    CHECK(pool->slot(slot).presence.atZero());  // in no rack: not in the sound
    CHECK(pool->slot(slot).gate.idle());        // and holding nothing
    CHECK(pool->params(slot).isEnabled());      // it starts on

    // The five kinds are made by the pool's factory; any other kind is refused.
    for (uint32_t kind = TEMBRA_EFFECT_DISTORTION; kind <= TEMBRA_EFFECT_DELAY; ++kind) {
        INFO("kind " << kind);
        uint32_t made = 0;
        REQUIRE(pool->create(kind, nullptr, 0, made) == TEMBRA_OK);
        REQUIRE(made != 0);
        const uint32_t madeSlot = EffectPool::slotOf(made);
        REQUIRE(pool->slot(madeSlot).effect != nullptr);
        CHECK(pool->slot(madeSlot).effect->kind() == kind);
        CHECK(pool->kindOf(madeSlot) == kind);
        // Without values every setting is at the DSP contract's default.
        for (uint32_t i = 0; i < tembra::fx::paramCount(kind); ++i) {
            CHECK(pool->params(madeSlot).value[i].load() == tembra::fx::paramRange(kind, i).fallback);
        }
    }
    CHECK(pool->liveEffects() == 6);
    uint32_t refused = 5;
    CHECK(pool->create(0, nullptr, 0, refused) == TEMBRA_ERR_ARGUMENT);
    CHECK(refused == 0);
    CHECK(pool->create(6, nullptr, 0, refused) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->create(tembra::testfx::kTestKind, nullptr, 0, refused) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->liveEffects() == 6);
    pool->close();
}

TEST_CASE("create has touched every page of a delay's lines before the handle exists", "[effects][pool][pages]") {
    // The callback must never be the first to write to a page of an effect's memory: the kernel would stop it to find
    // one. The proof asks the kernel itself. Under a FreshPages scope (alloc_hook.h) the test binary's operator new
    // serves every allocation of a megabyte or more from a new anonymous mapping, pages that are in nobody's memory
    // until something writes to them; afterwards the scope asks, page by page, which of them are.
    using tembra::testfx::FreshPages;
    if (!FreshPages::supported()) {
        SUCCEED("no way to ask this platform's kernel about a page; the case above shows prepare() running on the calling thread, and DelayLine::prepare writes every element");
        return;
    }
    // A line holds 6.2 s and one frame more, 297 601 floats at 48 kHz, in a ring of exactly that and two samples for
    // the read between samples: 1.19 MB a line, 2.38 MB a delay (research R12's 2.4 MB). The ring is not rounded up to
    // a power of two (it was until 2026-11-24, 4.19 MB a delay): every page is paid for on the thread that creates
    // the effect, which for one added effect is the main thread.
    const size_t lineFloats = 297603;
    const size_t lineBytes = lineFloats * sizeof(float);

    // The instrument first: memory that was only allocated is not there, and exactly the pages written to are.
    {
        const FreshPages fresh;
        std::unique_ptr<float[]> control(new float[lineFloats]);
        REQUIRE(fresh.regions() == 1);
        FreshPages::Region region = fresh.region(0);
        REQUIRE(region.alive);
        CHECK(region.bytes == lineBytes);
        REQUIRE(region.pages > 1);
        CHECK(region.touched == 0);
        volatile float* written = control.get();  // volatile: the stores are made, whatever the optimiser thinks of them
        const size_t pageFloats = static_cast<size_t>(sysconf(_SC_PAGESIZE)) / sizeof(float);
        const size_t half = region.pages / 2;
        for (size_t i = 0; i < half * pageFloats; ++i) written[i] = 0.0f;  // the first half of the pages, to the last float
        region = fresh.region(0);
        CHECK(region.touched == half);
        control.reset();
        CHECK_FALSE(fresh.region(0).alive);
    }

    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    {
        const FreshPages fresh;
        uint32_t handle = 0;
        REQUIRE(pool->create(TEMBRA_EFFECT_DELAY, nullptr, 0, handle) == TEMBRA_OK);
        // The handle exists, nothing has processed a frame, and the two lines (the only large memory a delay has) are
        // in memory to the last page.
        REQUIRE(fresh.regions() == 2);
        for (uint32_t line = 0; line < 2; ++line) {
            INFO("line " << line);
            const FreshPages::Region region = fresh.region(line);
            CHECK(region.alive);
            CHECK(region.bytes == lineBytes);
            CHECK(region.pages > 1);
            CHECK(region.touched == region.pages);
        }
        // Closing the transport frees the effect: the lines go back to the kernel.
        pool->close();
        CHECK_FALSE(fresh.region(0).alive);
        CHECK_FALSE(fresh.region(1).alive);
    }
}

TEST_CASE("create clamps the values it is given, fills the others with defaults and refuses a bad count or value", "[effects][pool]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    const float given[3] = {7.0f, 5.0f, 100.0f};  // character above Clip, drive above 1, tone below 500 Hz
    uint32_t handle = 0;
    REQUIRE(pool->create(TEMBRA_EFFECT_DISTORTION, given, 3, handle) == TEMBRA_OK);
    const tembra::fx::EffectParams& params = pool->params(EffectPool::slotOf(handle));
    CHECK(params.value[tembra::fx::distortion::kCharacter].load() == 2.0f);
    CHECK(params.value[tembra::fx::distortion::kDrive].load() == 1.0f);
    CHECK(params.value[tembra::fx::distortion::kToneHz].load() == 500.0f);
    CHECK(params.value[tembra::fx::distortion::kMix].load() == 1.0f);       // default
    CHECK(params.value[tembra::fx::distortion::kOutputDb].load() == 0.0f);  // default
    CHECK((params.version.load() & 1u) == 0);

    uint32_t refused = 0;
    const float six[6] = {0, 0, 0, 0, 0, 0};
    CHECK(pool->create(TEMBRA_EFFECT_DISTORTION, six, 6, refused) == TEMBRA_ERR_ARGUMENT);  // it has five settings
    CHECK(pool->create(TEMBRA_EFFECT_REVERB, six, 5, refused) == TEMBRA_ERR_ARGUMENT);      // four
    CHECK(pool->create(TEMBRA_EFFECT_REVERB, nullptr, 2, refused) == TEMBRA_ERR_ARGUMENT);
    const float broken[2] = {1.0f, std::numeric_limits<float>::quiet_NaN()};
    CHECK(pool->create(TEMBRA_EFFECT_REVERB, broken, 2, refused) == TEMBRA_ERR_ARGUMENT);
    CHECK(refused == 0);
    CHECK(pool->liveEffects() == 1);
    pool->close();
}

TEST_CASE("the switches and the settings are stores into the handle's block, clamped, or refused whole", "[effects][pool]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    uint32_t handle = 0;
    REQUIRE(pool->create(TEMBRA_EFFECT_COMPRESSOR, nullptr, 0, handle) == TEMBRA_OK);
    const uint32_t slot = EffectPool::slotOf(handle);
    const tembra::fx::EffectParams& params = pool->params(slot);
    const float nan = std::numeric_limits<float>::quiet_NaN();

    CHECK(pool->setParam(handle, tembra::fx::compressor::kThresholdDb, -24.0f) == TEMBRA_OK);
    CHECK(params.value[tembra::fx::compressor::kThresholdDb].load() == -24.0f);
    CHECK(pool->setParam(handle, tembra::fx::compressor::kRatio, 99.0f) == TEMBRA_OK);
    CHECK(params.value[tembra::fx::compressor::kRatio].load() == 20.0f);  // clamped to the contract's range

    uint32_t version = params.version.load();
    CHECK(pool->setParam(handle, tembra::fx::compressor::kCount, 1.0f) == TEMBRA_ERR_ARGUMENT);  // beyond the kind
    CHECK(pool->setParam(handle, 0, nan) == TEMBRA_ERR_ARGUMENT);
    CHECK(params.version.load() == version);

    const float set[6] = {-30.0f, 2.0f, 5.0f, 100.0f, 30.0f, 3.0f};  // the knee above 24 dB
    CHECK(pool->setParams(handle, set, 6) == TEMBRA_OK);
    CHECK(params.value[0].load() == -30.0f);
    CHECK(params.value[tembra::fx::compressor::kKneeDb].load() == 24.0f);
    CHECK((params.version.load() & 1u) == 0);
    version = params.version.load();
    const float seven[7] = {0, 0, 0, 0, 0, 0, 0};
    CHECK(pool->setParams(handle, seven, 7) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setParams(handle, nullptr, 2) == TEMBRA_ERR_ARGUMENT);
    const float half[3] = {-10.0f, nan, 1.0f};
    CHECK(pool->setParams(handle, half, 3) == TEMBRA_ERR_ARGUMENT);  // nothing of a set with a bad value is stored
    CHECK(params.version.load() == version);
    CHECK(params.value[0].load() == -30.0f);
    CHECK(pool->setParams(handle, nullptr, 0) == TEMBRA_OK);  // an empty set changes nothing

    CHECK(pool->setEnabled(handle, false) == TEMBRA_OK);
    CHECK_FALSE(params.isEnabled());
    CHECK(pool->setEnabled(handle, true) == TEMBRA_OK);
    CHECK(params.isEnabled());

    CHECK(pool->setRackEnabled(3, false) == TEMBRA_OK);
    CHECK_FALSE(pool->rackEnabled(3));
    CHECK(pool->rackEnabled(2));
    CHECK(pool->setRackEnabled(TEMBRA_RACK_MASTER_INDEX, false) == TEMBRA_OK);
    CHECK_FALSE(pool->rackEnabled(TEMBRA_RACK_MASTER_INDEX));
    CHECK(pool->setRackEnabled(TEMBRA_RACK_MASTER_INDEX + 1, false) == TEMBRA_ERR_ARGUMENT);

    CHECK(pool->watch(TEMBRA_EFFECT_WATCH_SLOTS, handle) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->watch(0, handle) == TEMBRA_OK);
    CHECK(pool->watch(0, 0) == TEMBRA_OK);
    pool->close();
    CHECK(pool->rackEnabled(3));  // a closed transport leaves every rack on for the next one
}

TEST_CASE("a rack is published as a table, and a handle twice, in another rack or past eight is refused", "[effects][pool]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    std::vector<uint32_t> handles(10);
    for (uint32_t& handle : handles) REQUIRE(pool->create(TEMBRA_EFFECT_EQ, nullptr, 0, handle) == TEMBRA_OK);
    const uint64_t before = pool->beginBlock().version;

    const uint32_t chain[3] = {handles[2], handles[0], handles[1]};
    REQUIRE(pool->setRack(5, chain, 3) == TEMBRA_OK);
    const RackTable& table = pool->beginBlock();
    CHECK(table.version != before);
    REQUIRE(table.racks[5].count == 3);
    CHECK(table.racks[5].slot[0] == EffectPool::slotOf(handles[2]));
    CHECK(table.racks[5].slot[1] == EffectPool::slotOf(handles[0]));
    CHECK(table.racks[5].slot[2] == EffectPool::slotOf(handles[1]));
    CHECK(table.racks[4].count == 0);

    const uint64_t published = table.version;
    const uint32_t twice[2] = {handles[3], handles[3]};
    CHECK(pool->setRack(6, twice, 2) == TEMBRA_ERR_ARGUMENT);
    const uint32_t taken[2] = {handles[3], handles[0]};  // handles[0] is in rack 5
    CHECK(pool->setRack(6, taken, 2) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setRack(TEMBRA_RACK_MASTER_INDEX + 1, chain, 1) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setRack(6, handles.data() + 1, 9) == TEMBRA_ERR_ARGUMENT);  // more than eight
    CHECK(pool->setRack(6, nullptr, 1) == TEMBRA_ERR_ARGUMENT);
    const uint32_t unknown[1] = {EffectPool::handleOf(300, 1)};
    CHECK(pool->setRack(6, unknown, 1) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->beginBlock().version == published);  // a refused call publishes nothing
    CHECK(pool->beginBlock().racks[6].count == 0);

    // The same rack may be given its own effects again in another order; an emptied rack lets them go to another.
    const uint32_t reordered[2] = {handles[1], handles[2]};
    REQUIRE(pool->setRack(5, reordered, 2) == TEMBRA_OK);
    const uint32_t freed[1] = {handles[0]};
    REQUIRE(pool->setRack(TEMBRA_RACK_MASTER_INDEX, freed, 1) == TEMBRA_OK);
    const RackTable& after = pool->beginBlock();
    CHECK(after.racks[5].count == 2);
    CHECK(after.racks[TEMBRA_RACK_MASTER_INDEX].count == 1);
    CHECK(after.racks[TEMBRA_RACK_MASTER_INDEX].slot[0] == EffectPool::slotOf(handles[0]));
    REQUIRE(pool->setRack(5, nullptr, 0) == TEMBRA_OK);
    CHECK(pool->beginBlock().racks[5].count == 0);
    pool->close();
}

TEST_CASE("destroy is refused while a published rack names the handle", "[effects][pool]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    Probe probe;
    const uint32_t handle = adopt(*pool, &probe);
    REQUIRE(pool->setRack(0, &handle, 1) == TEMBRA_OK);
    CHECK(pool->destroy(handle) == TEMBRA_ERR_STATE);
    CHECK(pool->resolve(handle) >= 0);  // still alive, still settable
    CHECK(pool->setEnabled(handle, false) == TEMBRA_OK);
    REQUIRE(pool->setRack(0, nullptr, 0) == TEMBRA_OK);
    CHECK(pool->destroy(handle) == TEMBRA_OK);
    CHECK_FALSE(probe.destroyed);  // retired, not freed
    pool->close();
    CHECK(probe.destroyed);
}

TEST_CASE("a destroyed effect is freed by a later host call two rendered blocks after the callback last saw it", "[effects][pool]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);

    SECTION("never before the callback has said its racks settled on a table from the destroy on") {
        // The two blocks are the contract's wording; what makes the free safe is the callback's own word.
        Probe probe;
        const uint32_t handle = adopt(*pool, &probe);
        REQUIRE(pool->setRack(0, &handle, 1) == TEMBRA_OK);
        block(*pool);  // the callback runs the table that names it, and says so
        const uint64_t named = pool->settledVersion();
        CHECK(named == pool->beginBlock().version);
        pool->rackChanging(1);  // a rack begins a change of order (EffectRack::setOrder does this)
        REQUIRE(pool->setRack(0, nullptr, 0) == TEMBRA_OK);
        REQUIRE(pool->destroy(handle) == TEMBRA_OK);
        for (int i = 0; i < 10; ++i) {
            block(*pool);
            pool->sweep();
        }
        CHECK(pool->settledVersion() == named);  // a rack is still between two orders: nothing newer is settled
        CHECK_FALSE(probe.destroyed);            // ten blocks have ended, and it stays
        pool->rackChanging(-1);  // the rack adopted the new order
        block(*pool);
        CHECK(pool->settledVersion() == pool->beginBlock().version);
        CHECK_FALSE(probe.destroyed);  // the callback never frees
        pool->sweep();
        CHECK(probe.destroyed);
    }

    SECTION("an effect no rack ever held: two blocks after the destroy") {
        Probe probe;
        const uint32_t handle = adopt(*pool, &probe);
        block(*pool);
        block(*pool);
        REQUIRE(pool->destroy(handle) == TEMBRA_OK);
        CHECK(pool->liveEffects() == 0);
        CHECK(pool->retiredEffects() == 1);
        pool->sweep();
        CHECK_FALSE(probe.destroyed);  // the block in progress may still hold a table that named it
        block(*pool);
        pool->sweep();
        CHECK_FALSE(probe.destroyed);  // one block is not two
        block(*pool);
        CHECK_FALSE(probe.destroyed);  // the callback never frees: a host call does
        pool->sweep();
        CHECK(probe.destroyed);
        CHECK(pool->retiredEffects() == 0);
    }

    SECTION("an effect a rack is still fading out: two blocks after the rack let it go") {
        Probe probe;
        const uint32_t handle = adopt(*pool, &probe);
        const uint32_t slot = EffectPool::slotOf(handle);
        REQUIRE(pool->setRack(0, &handle, 1) == TEMBRA_OK);
        block(*pool);
        REQUIRE(pool->setRack(0, nullptr, 0) == TEMBRA_OK);
        REQUIRE(pool->destroy(handle) == TEMBRA_OK);
        // Five blocks in which the callback's rack still holds the slot (it marks it at each block's start). After the
        // last of them one block has ended since the callback last saw it.
        for (int i = 0; i < 5; ++i) {
            pool->beginBlock();
            pool->slot(slot).lastHeld.store(pool->block(), std::memory_order_relaxed);
            pool->endBlock(0);
            pool->sweep();
            CHECK_FALSE(probe.destroyed);
        }
        block(*pool);  // a whole block that did not hold it: the second
        CHECK_FALSE(probe.destroyed);
        // Any of the three structural calls sweeps.
        uint32_t other = 0;
        REQUIRE(pool->create(TEMBRA_EFFECT_EQ, nullptr, 0, other) == TEMBRA_OK);
        CHECK(probe.destroyed);
    }

    SECTION("without a callback nothing is freed until the transport closes") {
        Probe probe;
        const uint32_t handle = adopt(*pool, &probe);
        REQUIRE(pool->destroy(handle) == TEMBRA_OK);
        for (int i = 0; i < 4; ++i) pool->sweep();
        CHECK_FALSE(probe.destroyed);
        pool->close();
        CHECK(probe.destroyed);
    }
    pool->close();
}

TEST_CASE("at most 520 handles exist, the ones waiting to be freed included", "[effects][pool]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    std::vector<uint32_t> handles;
    for (uint32_t i = 0; i < TEMBRA_EFFECT_MAX_HANDLES; ++i) {
        uint32_t handle = 0;
        REQUIRE(pool->create(TEMBRA_EFFECT_COMPRESSOR, nullptr, 0, handle) == TEMBRA_OK);
        handles.push_back(handle);
    }
    CHECK(pool->liveEffects() == TEMBRA_EFFECT_MAX_HANDLES);
    // Every handle is its own number.
    std::vector<uint32_t> sorted = handles;
    std::sort(sorted.begin(), sorted.end());
    CHECK(std::adjacent_find(sorted.begin(), sorted.end()) == sorted.end());

    uint32_t refused = 1;
    CHECK(pool->create(TEMBRA_EFFECT_COMPRESSOR, nullptr, 0, refused) == TEMBRA_ERR_ARGUMENT);
    CHECK(refused == 0);

    // A destroyed effect keeps its slot until it is freed, two blocks later; the slot then comes back under a new
    // generation, and the old handle stays stale.
    const uint32_t old = handles[123];
    REQUIRE(pool->destroy(old) == TEMBRA_OK);
    CHECK(pool->create(TEMBRA_EFFECT_COMPRESSOR, nullptr, 0, refused) == TEMBRA_ERR_ARGUMENT);
    block(*pool);
    block(*pool);
    uint32_t again = 0;
    REQUIRE(pool->create(TEMBRA_EFFECT_REVERB, nullptr, 0, again) == TEMBRA_OK);
    CHECK(EffectPool::slotOf(again) == EffectPool::slotOf(old));
    CHECK(again != old);
    CHECK(static_cast<int32_t>(again) > 0);
    CHECK(pool->resolve(old) == -1);
    CHECK(pool->setEnabled(old, false) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->params(EffectPool::slotOf(again)).isEnabled());
    CHECK(pool->kindOf(EffectPool::slotOf(again)) == TEMBRA_EFFECT_REVERB);
    CHECK(pool->liveEffects() == TEMBRA_EFFECT_MAX_HANDLES);
    pool->close();
    CHECK(pool->liveEffects() == 0);
}

TEST_CASE("closing the transport frees every effect and clears every rack, switch and watch slot", "[effects][pool]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    Probe racked;
    Probe loose;
    Probe retired;
    const uint32_t a = adopt(*pool, &racked);
    const uint32_t b = adopt(*pool, &loose);
    const uint32_t c = adopt(*pool, &retired);
    REQUIRE(pool->setRack(7, &a, 1) == TEMBRA_OK);
    REQUIRE(pool->setRackEnabled(7, false) == TEMBRA_OK);
    REQUIRE(pool->watch(2, b) == TEMBRA_OK);
    REQUIRE(pool->destroy(c) == TEMBRA_OK);
    block(*pool, 41);
    tembra_effect_levels levels{};
    pool->readLevels(levels);
    CHECK(levels.block == 41);

    pool->close();
    CHECK(racked.destroyed);
    CHECK(loose.destroyed);
    CHECK(retired.destroyed);
    CHECK(pool->liveEffects() == 0);
    CHECK(pool->retiredEffects() == 0);
    CHECK_FALSE(pool->isOpen());
    pool->readLevels(levels);
    CHECK(levels.block == 0);

    // The next transport starts with none: the old handles are stale, the racks empty and on, nothing watched.
    pool->open(kRate);
    CHECK(pool->beginBlock().racks[7].count == 0);
    CHECK(pool->rackEnabled(7));
    CHECK(pool->resolve(a) == -1);
    CHECK(pool->setParam(a, 0, 1.0f) == TEMBRA_ERR_ARGUMENT);
    CHECK(pool->setRack(7, &a, 1) == TEMBRA_ERR_ARGUMENT);
    block(*pool, 50);
    pool->readLevels(levels);
    CHECK(levels.block == 0);  // no slot is watched: nothing is published
    Probe fresh;
    const uint32_t d = adopt(*pool, &fresh);
    CHECK(d != a);
    CHECK(d != b);
    CHECK(d != c);
    pool->close();
    CHECK(fresh.destroyed);
}

TEST_CASE("the watched effects' readings go out once per render block, and one empty record when the last watch ends", "[effects][pool][levels]") {
    auto pool = std::make_unique<EffectPool>();
    pool->open(kRate);
    Probe probe;
    const float reduction[1] = {-4.5f};
    uint32_t metered = 0;
    REQUIRE(pool->adoptForTest(std::make_unique<MeteredEffect>(&probe), reduction, 1, metered) == TEMBRA_OK);
    const uint32_t slot = EffectPool::slotOf(metered);
    uint32_t plain = 0;
    REQUIRE(pool->create(TEMBRA_EFFECT_EQ, nullptr, 0, plain) == TEMBRA_OK);
    tembra_effect_levels levels{};

    block(*pool, 1);
    pool->readLevels(levels);
    CHECK(levels.block == 0);  // nothing watched, nothing published

    REQUIRE(pool->watch(3, metered) == TEMBRA_OK);
    REQUIRE(pool->watch(5, plain) == TEMBRA_OK);
    // A block in which the watched effect did not sound: no reduction, a silent input, no active bit.
    block(*pool, 2);
    pool->readLevels(levels);
    CHECK(levels.block == 2);
    CHECK(levels.active_mask == 0);
    CHECK(levels.reduction_db[3] == 0.0f);
    CHECK(levels.input_db[3] == -120.0f);
    CHECK(levels.input_db[5] == -120.0f);
    CHECK(levels.input_db[0] == 0.0f);  // an empty slot reads zeros
    CHECK(probe.readingsCalls == 0);

    // A block in which a rack processed it (the rack sets `sounded`; it applies the settings before).
    float values[tembra::fx::kMaxParams];
    uint32_t seen = UINT32_MAX;
    REQUIRE(pool->params(slot).take(values, seen));
    pool->slot(slot).effect->apply(values);
    float stereo[8] = {0.5f, -0.25f, 0.1f, 0.1f, 0.0f, 0.0f, 0.0f, 0.0f};
    pool->beginBlock();
    pool->slot(slot).effect->process(stereo, 4);
    pool->slot(slot).sounded = true;
    pool->endBlock(3);
    pool->readLevels(levels);
    CHECK(levels.block == 3);
    CHECK(levels.active_mask == (1u << 3));
    CHECK(levels.reduction_db[3] == -4.5f);
    CHECK(std::abs(levels.input_db[3] - (-6.0206f)) < 1e-3f);
    CHECK(levels.reduction_db[5] == 0.0f);
    CHECK(probe.readingsCalls == 1);  // once per block
    pool->slot(slot).sounded = false;

    // A destroyed effect's slot reads as an empty one from the next block on, and its watch is cleared with it.
    REQUIRE(pool->destroy(plain) == TEMBRA_OK);
    REQUIRE(pool->watch(3, 0) == TEMBRA_OK);
    block(*pool, 4);
    pool->readLevels(levels);
    CHECK(levels.block == 4);  // the one empty record that tells a reader the watches ended
    CHECK(levels.active_mask == 0);
    CHECK(levels.input_db[3] == 0.0f);
    CHECK(levels.input_db[5] == 0.0f);
    block(*pool, 5);
    pool->readLevels(levels);
    CHECK(levels.block == 4);  // and then nothing
    pool->close();
}
