// The host side of the effect pool (feature 013; research R6, R7): making, retiring and freeing effects, the rack
// table's publication and the lock-free stores of the switches and settings. Not a real-time unit: it allocates and
// frees. Everything the audio callback calls is inline in effect_pool.h.
#include "effects/effect_pool.h"

#include <algorithm>
#include <cmath>

#include "effects/compressor_effect.h"
#include "effects/delay_effect.h"
#include "effects/distortion_effect.h"
#include "effects/eq_effect.h"
#include "effects/reverb_effect.h"
#include "effects/spectrum_analyzer.h"

namespace tembra::fx {

namespace {

/** The effect of [kind], not yet prepared; null for a kind the engine does not have. */
std::unique_ptr<Effect> make(uint32_t kind) {
    switch (kind) {
        case TEMBRA_EFFECT_DISTORTION: return std::make_unique<DistortionEffect>();
        case TEMBRA_EFFECT_EQ: return std::make_unique<EqEffect>();
        case TEMBRA_EFFECT_COMPRESSOR: return std::make_unique<CompressorEffect>();
        case TEMBRA_EFFECT_REVERB: return std::make_unique<ReverbEffect>();
        case TEMBRA_EFFECT_DELAY: return std::make_unique<DelayEffect>();
        default: return nullptr;
    }
}

}  // namespace

EffectPool::EffectPool()
    : rackDry_(static_cast<size_t>(kMaxBlockFrames) * 2, 0.0f),
      effectDry_(static_cast<size_t>(kMaxBlockFrames) * 2, 0.0f),
      // The spectrum's memory, for the engine's life: eight taps of a ring and three windows each (half a megabyte,
      // every page written here by the value-initialisation) and the analyzer's tables and work arrays.
      taps_(std::make_unique<SpectrumTap[]>(kWatchSlots)),
      analyzer_(std::make_unique<SpectrumAnalyzer>()) {
    for (auto& kind : kinds_) kind.store(0, std::memory_order_relaxed);
    for (auto& on : rackOn_) on.store(1, std::memory_order_relaxed);
    for (auto& watched : watch_) watched.store(0, std::memory_order_relaxed);
    for (uint16_t& from : tapSlot_) from = kNoTap;
    for (uint32_t i = 0; i < kSlots; ++i) free_[i] = static_cast<uint16_t>(i);
    freeCount_ = kSlots;
}

EffectPool::~EffectPool() = default;

// --- Host, one thread at a time ---------------------------------------------------------------------------------------

void EffectPool::open(uint32_t rate) {
    if (isOpen()) close();
    // Again what close() left, so a switch or a watch that a setter stored while the last transport was closing (it
    // had passed the check before) does not reach this one: a new transport starts with every rack on and no watch.
    for (auto& on : rackOn_) on.store(1, std::memory_order_release);
    for (auto& watched : watch_) watched.store(0, std::memory_order_release);
    levels_.store(emptyEffectLevels());
    levelsPublished_ = false;
    clearTaps();
    rate_.store(rate == 0 ? 48000 : rate, std::memory_order_release);
}

void EffectPool::clearTaps() {
    // No callback runs (the transport is opening or closing), so this thread is the taps' writer for a moment; the
    // spectrum's reader may be in readSpectrum meanwhile, which a triple buffer allows.
    for (uint32_t n = 0; n < kWatchSlots; ++n) {
        taps_[n].clear();
        tapSlot_[n] = kNoTap;
    }
    tapping_ = false;
}

void EffectPool::close() {
    // Closed first: from here on the lock-free calls answer TEMBRA_ERR_STATE. One that is already past the check stores
    // into a block that is never freed, under a handle that is stale a moment later.
    rate_.store(0, std::memory_order_release);
    for (uint32_t i = 0; i < kSlots; ++i) {
        if (host_[i].use == Use::Free) continue;
        if (host_[i].use == Use::Live) params_[i].generation.fetch_add(1, std::memory_order_release);
        release(i);
    }
    live_ = 0;
    retired_ = 0;
    const uint64_t version = hostTable_.version + 1;
    hostTable_ = RackTable{};
    hostTable_.version = version;
    tables_.write(hostTable_);
    for (auto& on : rackOn_) on.store(1, std::memory_order_release);
    for (auto& watched : watch_) watched.store(0, std::memory_order_release);
    levels_.store(emptyEffectLevels());
    levelsPublished_ = false;
    clearTaps();
}

void EffectPool::release(uint32_t index) {
    EffectSlot& slot = slots_[index];
    slot.effect.reset();
    slot.owner = EffectSlot::kNoOwner;
    slot.sounded.store(false, std::memory_order_relaxed);
    host_[index] = HostSlot{};
    free_[(freeHead_ + freeCount_) % kSlots] = static_cast<uint16_t>(index);
    ++freeCount_;
}

void EffectPool::sweep() {
    if (retired_ == 0) return;
    // What the free rests on: the callback's own word that its racks have settled on a table from the destroy on. Such
    // a table does not name the effect and no later one will, so no rack holds it or will hold it again.
    const uint64_t settled = settled_.load(std::memory_order_acquire);
    // And the contract's two blocks. The block count first, the slot's mark second: a mark the callback writes after
    // this load can only belong to a block the count does not cover yet, and then the effect stays.
    const uint64_t blocks = blocks_.load(std::memory_order_acquire);
    for (uint32_t i = 0; i < kSlots; ++i) {
        if (host_[i].use != Use::Retired) continue;
        if (settled < host_[i].retiredVersion) continue;
        const uint64_t held = slots_[i].lastHeld.load(std::memory_order_acquire);
        const uint64_t last = std::max(host_[i].retiredAt, held);
        if (blocks < last + kRetireBlocks) continue;
        release(i);
        --retired_;
    }
}

int32_t EffectPool::create(uint32_t kind, const float* params, uint32_t count, uint32_t& outHandle) {
    outHandle = 0;
    if (!isOpen()) return TEMBRA_ERR_STATE;
    const uint32_t settings = paramCount(kind);
    if (settings == 0 || count > settings || (count > 0 && params == nullptr)) return TEMBRA_ERR_ARGUMENT;
    for (uint32_t i = 0; i < count; ++i) {
        if (std::isnan(params[i])) return TEMBRA_ERR_ARGUMENT;
    }
    sweep();
    if (freeCount_ == 0) return TEMBRA_ERR_ARGUMENT;
    return install(make(kind), kind, params, count, outHandle);
}

#ifdef TEMBRA_BUILD_TESTS
int32_t EffectPool::adoptForTest(std::unique_ptr<Effect> effect, const float* params, uint32_t count, uint32_t& outHandle) {
    outHandle = 0;
    if (!isOpen()) return TEMBRA_ERR_STATE;
    if (!effect || count > kMaxParams || (count > 0 && params == nullptr)) return TEMBRA_ERR_ARGUMENT;
    sweep();
    if (freeCount_ == 0) return TEMBRA_ERR_ARGUMENT;
    const uint32_t kind = effect->kind();
    return install(std::move(effect), kind, params, count, outHandle);
}
#endif

int32_t EffectPool::install(std::unique_ptr<Effect> effect, uint32_t kind, const float* params, uint32_t count, uint32_t& outHandle) {
    if (!effect) return TEMBRA_ERR_ARGUMENT;
    const uint32_t rate = rate_.load(std::memory_order_acquire);
    // Every buffer is allocated and filled here, on the host's thread, so the callback never faults on a page.
    effect->prepare(static_cast<double>(rate));

    const uint32_t index = free_[freeHead_];
    freeHead_ = (freeHead_ + 1) % kSlots;
    --freeCount_;

    float values[kMaxParams] = {};
    for (uint32_t i = 0; i < paramCount(kind); ++i) values[i] = paramRange(kind, i).fallback;
    for (uint32_t i = 0; i < count; ++i) values[i] = clampFor(kind, i, params[i]);
    EffectParams& block = params_[index];
    block.setAll(values, kMaxParams);
    block.setEnabled(true);
    kinds_[index].store(kind, std::memory_order_relaxed);

    // The slot's callback state, written while no table and no watch can name the slot: the handle does not exist yet.
    EffectSlot& slot = slots_[index];
    slot.effect = std::move(effect);
    slot.presence = Presence(static_cast<double>(rate), 0.0f);
    slot.reached = 0.0f;
    slot.gate.prepare(static_cast<double>(rate));
    slot.gate.rest();
    slot.seenVersion = EffectSlot::kNoVersion;
    slot.framesPerBeat = 0.0;
    slot.owner = EffectSlot::kNoOwner;
    slot.sounded.store(false, std::memory_order_relaxed);
    slot.lastHeld.store(0, std::memory_order_relaxed);

    // Free (even) to live (odd); the store publishes everything above to whoever resolves the handle.
    const uint32_t generation = block.generation.load(std::memory_order_relaxed) + 1;
    block.generation.store(generation, std::memory_order_release);
    host_[index] = HostSlot{Use::Live, 0, 0, 0};
    ++live_;
    outHandle = handleOf(index, generation);
    return TEMBRA_OK;
}

int32_t EffectPool::destroy(uint32_t handle) {
    if (!isOpen()) return TEMBRA_ERR_STATE;
    sweep();
    const int32_t resolved = resolve(handle);
    if (resolved < 0) return TEMBRA_ERR_ARGUMENT;
    const uint32_t index = static_cast<uint32_t>(resolved);
    if (host_[index].use != Use::Live) return TEMBRA_ERR_ARGUMENT;
    if (host_[index].owner != 0) return TEMBRA_ERR_STATE;  // the published table names it: unrack it first
    params_[index].generation.fetch_add(1, std::memory_order_release);  // stale from here on
    for (auto& watched : watch_) {
        uint32_t expected = handle;
        watched.compare_exchange_strong(expected, 0, std::memory_order_acq_rel);
    }
    host_[index].use = Use::Retired;
    host_[index].retiredAt = blocks_.load(std::memory_order_acquire);
    host_[index].retiredVersion = hostTable_.version;
    --live_;
    ++retired_;
    return TEMBRA_OK;
}

int32_t EffectPool::setRack(uint32_t target, const uint32_t* handles, uint32_t count) {
    if (!isOpen()) return TEMBRA_ERR_STATE;
    if (target >= kRackTargets || count > kRackEffects || (count > 0 && handles == nullptr)) return TEMBRA_ERR_ARGUMENT;
    RackOrder order;
    for (uint32_t i = 0; i < count; ++i) {
        const int32_t resolved = resolve(handles[i]);
        if (resolved < 0) return TEMBRA_ERR_ARGUMENT;
        const uint32_t index = static_cast<uint32_t>(resolved);
        if (host_[index].use != Use::Live) return TEMBRA_ERR_ARGUMENT;
        if (host_[index].owner != 0 && host_[index].owner != target + 1) return TEMBRA_ERR_ARGUMENT;  // another rack holds it
        if (order.holds(index)) return TEMBRA_ERR_ARGUMENT;                                            // twice
        order.slot[order.count++] = static_cast<uint16_t>(index);
    }
    sweep();
    RackOrder& entry = hostTable_.racks[target];
    for (uint32_t i = 0; i < entry.count; ++i) host_[entry.slot[i]].owner = 0;
    for (uint32_t i = 0; i < order.count; ++i) host_[order.slot[i]].owner = static_cast<uint8_t>(target + 1);
    entry = order;
    ++hostTable_.version;
    tables_.write(hostTable_);
    return TEMBRA_OK;
}

// --- Host, any thread, lock-free --------------------------------------------------------------------------------------

int32_t EffectPool::setRackEnabled(uint32_t target, bool enabled) {
    if (!isOpen()) return TEMBRA_ERR_STATE;
    if (target >= kRackTargets) return TEMBRA_ERR_ARGUMENT;
    rackOn_[target].store(enabled ? 1u : 0u, std::memory_order_release);
    return TEMBRA_OK;
}

int32_t EffectPool::setEnabled(uint32_t handle, bool enabled) {
    if (!isOpen()) return TEMBRA_ERR_STATE;
    const int32_t index = resolve(handle);
    if (index < 0) return TEMBRA_ERR_ARGUMENT;
    params_[index].setEnabled(enabled);
    return TEMBRA_OK;
}

int32_t EffectPool::setParam(uint32_t handle, uint32_t index, float value) {
    if (!isOpen()) return TEMBRA_ERR_STATE;
    const int32_t slot = resolve(handle);
    if (slot < 0) return TEMBRA_ERR_ARGUMENT;
    const uint32_t kind = kinds_[slot].load(std::memory_order_relaxed);
    if (index >= settingsOf(kind) || std::isnan(value)) return TEMBRA_ERR_ARGUMENT;
    params_[slot].set(index, clampFor(kind, index, value));
    return TEMBRA_OK;
}

int32_t EffectPool::setParams(uint32_t handle, const float* values, uint32_t count) {
    if (!isOpen()) return TEMBRA_ERR_STATE;
    const int32_t slot = resolve(handle);
    if (slot < 0) return TEMBRA_ERR_ARGUMENT;
    const uint32_t kind = kinds_[slot].load(std::memory_order_relaxed);
    if (count > settingsOf(kind) || (count > 0 && values == nullptr)) return TEMBRA_ERR_ARGUMENT;
    float clamped[kMaxParams];
    for (uint32_t i = 0; i < count; ++i) {
        if (std::isnan(values[i])) return TEMBRA_ERR_ARGUMENT;
        clamped[i] = clampFor(kind, i, values[i]);
    }
    if (count > 0) params_[slot].setAll(clamped, count);
    return TEMBRA_OK;
}

int32_t EffectPool::watch(uint32_t watchSlot, uint32_t handle) {
    if (!isOpen()) return TEMBRA_ERR_STATE;
    if (watchSlot >= kWatchSlots) return TEMBRA_ERR_ARGUMENT;
    if (handle != 0 && resolve(handle) < 0) return TEMBRA_ERR_ARGUMENT;
    watch_[watchSlot].store(handle, std::memory_order_release);
    return TEMBRA_OK;
}

// --- Host, the spectrum's one reading thread at a time ---------------------------------------------------------------

int32_t EffectPool::readSpectrum(uint32_t watchSlot, float* outDb, uint32_t count) {
    if (watchSlot >= kWatchSlots || outDb == nullptr || count == 0 || count > kSpectrumMaxBands) return TEMBRA_ERR_ARGUMENT;
    SpectrumAnalyzer::fillFloor(outDb, count);
    const uint32_t rate = rate_.load(std::memory_order_acquire);
    if (rate == 0) return TEMBRA_OK;  // closed: nothing sounds
    // What the slot names now, as the callback asks it once per block: an equaliser that lives, or nothing to show.
    const uint32_t handle = watch_[watchSlot].load(std::memory_order_acquire);
    if (handle == 0) return TEMBRA_OK;
    const int32_t index = resolve(handle);
    if (index < 0 || kinds_[static_cast<uint32_t>(index)].load(std::memory_order_relaxed) != TEMBRA_EFFECT_EQ) return TEMBRA_OK;
    // The newest window is of that equaliser, or of what the slot named before (the callback has not run a block since
    // the watch changed) or the zeros that end a picture: only the first is this slot's sound.
    const SpectrumWindow& window = taps_[watchSlot].latest();
    if (window.handle != handle) return TEMBRA_OK;
    analyzer_->analyze(window.samples, rate, outDb, count);
    return TEMBRA_OK;
}

}  // namespace tembra::fx
