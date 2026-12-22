// The effect pool (feature 013; research R6, R7; contracts/engine-c-abi-v9.md "Engine structures"): everything of the
// effects that outlives a rack. It owns, for the engine's life, the 520 settings blocks (so a setter never follows a
// pointer that could be freed), the 520 slots the effects live in, the rack table's triple buffer, the racks' switches,
// the watch slots, the readings' seqlock and, since revision 10, the eight taps and the analyzer of the spectrum (the
// sound that enters a watched equaliser; effect_spectrum.h, spectrum_analyzer.h). Four kinds of caller:
//
//  - The host's structural calls (open, close, create, destroy, setRack, sweep): one thread at a time, serialised by the
//    caller (EngineCore::effects_, never the command mutex). They allocate and free, so they live in effect_pool.cpp,
//    which is not a real-time unit.
//  - The host's lock-free calls (the switches, the settings, the watch, the read): any thread, atomic stores into
//    blocks that are never freed. A handle is a slot and its generation; a stale one is refused.
//  - The audio callback (beginBlock, slot, params, tapInput, endBlock, all inline here): one triple-buffer read of the
//    table per render block, no lock, no allocation.
//  - The spectrum's reader (readSpectrum): one host thread at a time, serialised by the caller with a mutex of its own
//    (EngineCore::spectrum_, which nothing else takes). It is the reader of the taps' triple buffers and the only user
//    of the analyzer's arrays; it takes nothing the callback or the structural calls wait for.
//
// A handle is `generation << 10 | slot`: the slot in the low ten bits (0..519), the generation in the 21 above, odd
// while the effect lives, so a handle is never 0 and always a positive int32 (the JNI returns it as a Kotlin Int).
//
// Destroying: refused while the published table names the handle. The effect is then retired, and freed by a later
// host call when both of these hold. (1) The callback has said so: at the end of a block in which no rack was still
// changing its order it publishes the version of the table it runs (settledVersion), and a version from the destroy
// on means that no rack holds the effect and none ever will, since no later table names it. That is a release store
// read with an acquire load, the only thing the safety of the free rests on. (2) Two render blocks have ended, counted
// from the block in progress at the destroy or from the last block in which a rack still held the effect (a removed
// effect is held while it fades out), whichever is later: the rule of clip sources (EngineCore::retireSourceLocked),
// kept as the contract words it. The callback never frees.
//
// What the callback owes the pool for (1): every rack bound to it is given each new table's order (EffectRack::setOrder)
// in the block that took the table, before the block's sound. TransportRenderer does that for its 65 racks.
#ifndef TEMBRA_EFFECTS_EFFECT_POOL_H
#define TEMBRA_EFFECTS_EFFECT_POOL_H

#include <atomic>
#include <cstdint>
#include <cstring>
#include <memory>
#include <vector>

#include "effects/effect.h"
#include "effects/effect_kinds.h"
#include "effects/effect_levels.h"
#include "effects/effect_params.h"
#include "effects/effect_spectrum.h"
#include "effects/idle_gate.h"
#include "effects/presence.h"
#include "effects/rack_table.h"
#include "metronome/triple_buffer.h"
#include "tembra_engine.h"
#include "tuner/seqlock.h"

namespace tembra::fx {

class SpectrumAnalyzer;

/**
 * One effect as the callback holds it. The host fills a slot at create, before the handle exists, and empties it when
 * it frees the effect; in between everything but [effect] and [lastHeld] belongs to the callback (EffectRack).
 */
struct EffectSlot {
    /** No whole set has this version (it is odd), so the first take() of a new effect always applies. */
    static constexpr uint32_t kNoVersion = UINT32_MAX;
    static constexpr uint8_t kNoOwner = 0;

    std::unique_ptr<Effect> effect;

    Presence presence;                 // 0 while off, leaving or moving; 1 in the sound
    /**
     * How far the effect has come into the sound since it last started from reset(): the highest presence it has had,
     * 0 while it is out and 1 once it has been wholly in. While it is below 1 the rack fades what an effect with lines
     * hears (Effect::holdsSound; effect_rack.cpp, "Coming in"), so they never hold a sound that begins in the middle
     * of a wave.
     */
    float reached = 0.0f;
    IdleGate gate;
    uint32_t seenVersion = kNoVersion;  // the settings version last applied
    double framesPerBeat = 0.0;         // the tempo last given
    uint8_t owner = kNoOwner;           // the rack that runs it: target + 1
    /**
     * process() ran in this render block (the readings' active bit). Atomic because the readings look at it through a
     * watched handle, which may be a stale one whose slot the host is filling again; only the callback sets it.
     */
    std::atomic<bool> sounded{false};

    /** Callback to host: the last block in which a rack still held the slot although the newest table no longer named it. */
    std::atomic<uint64_t> lastHeld{0};

    /**
     * Feature 015 (contracts/engine-c-abi-v13.md, renderer rule 10): the automation entries of the effect's settings.
     * The callback's alone; it belongs to the effect whose handle it was last given, which the rack checks.
     */
    automation::EffectFeed feed;
};

class EffectPool {
public:
    static constexpr uint32_t kSlots = TEMBRA_EFFECT_MAX_HANDLES;
    static constexpr uint32_t kWatchSlots = TEMBRA_EFFECT_WATCH_SLOTS;
    static constexpr uint32_t kSlotBits = 10;
    static constexpr uint32_t kSlotMask = (1u << kSlotBits) - 1;
    static constexpr uint32_t kGenerationMask = (1u << 21) - 1;
    /** Render blocks that must have ended before a retired effect is freed. */
    static constexpr uint64_t kRetireBlocks = 2;
    static_assert(kSlots <= kSlotMask + 1, "a slot number fits the handle's low bits");

    EffectPool();
    ~EffectPool();

    EffectPool(const EffectPool&) = delete;
    EffectPool& operator=(const EffectPool&) = delete;

    static constexpr uint32_t handleOf(uint32_t slot, uint32_t generation) { return ((generation & kGenerationMask) << kSlotBits) | slot; }
    static constexpr uint32_t slotOf(uint32_t handle) { return handle & kSlotMask; }
    static constexpr uint32_t generationOf(uint32_t handle) { return handle >> kSlotBits; }

    /** A kind's settings: the DSP contract's count, or all 24 for a kind the table does not know (only the test seam makes one). */
    static constexpr uint32_t settingsOf(uint32_t kind) { return paramCount(kind) != 0 ? paramCount(kind) : kMaxParams; }
    /** [value] inside the range of setting [index] of [kind]; unchanged for a kind without a table. */
    static constexpr float clampFor(uint32_t kind, uint32_t index, float value) {
        return paramCount(kind) != 0 ? clampParam(kind, index, value) : value;
    }

    // --- Host, one thread at a time (EngineCore::effects_) ------------------------------------------------------------

    /** The transport opened at [rate]: effects can be made from here on. No effect, no rack, no watch, every rack on. */
    void open(uint32_t rate);

    /**
     * The transport closed, and no callback can run: every effect is freed, every handle is stale, every rack and watch
     * slot is cleared, the read gives zeros. The renderer has dropped its racks before (TransportRenderer::silence).
     */
    void close();

    /**
     * Makes an effect of [kind], prepares it at the transport's rate on the calling thread (every buffer allocated and
     * every page touched there) and gives it [params] (clamped; the settings past [count] take their defaults). It starts
     * on and in no rack. TEMBRA_ERR_STATE while closed; TEMBRA_ERR_ARGUMENT for an unknown kind, a count above the
     * kind's settings, a value that is not a number, or when kSlots effects exist (those waiting to be freed included).
     */
    int32_t create(uint32_t kind, const float* params, uint32_t count, uint32_t& outHandle);

    /** TEMBRA_ERR_STATE while closed or while the published table names the handle; TEMBRA_ERR_ARGUMENT for a stale one. */
    int32_t destroy(uint32_t handle);

    /**
     * Publishes [target]'s chain, first to last. TEMBRA_ERR_ARGUMENT for a target above the master, more than eight
     * handles, a stale or unknown handle, a handle twice, or one another rack holds; nothing is published then.
     */
    int32_t setRack(uint32_t target, const uint32_t* handles, uint32_t count);

    /** Frees the retired effects the callback has let go for two blocks (create, destroy and setRack do it too). */
    void sweep();

    uint32_t liveEffects() const { return live_; }
    /** Destroyed effects whose memory is still waiting for its two blocks. */
    uint32_t retiredEffects() const { return retired_; }

#ifdef TEMBRA_BUILD_TESTS
    /**
     * Test seam: puts the caller's [effect] into the pool as create() does a made one (prepare at the rate, the
     * settings, a handle). Its kind decides its settings; a kind the table does not know has all 24, unclamped.
     */
    int32_t adoptForTest(std::unique_ptr<Effect> effect, const float* params, uint32_t count, uint32_t& outHandle);
#endif

    // --- Host, any thread, lock-free ------------------------------------------------------------------------------------

    bool isOpen() const { return rate_.load(std::memory_order_acquire) != 0; }
    uint32_t rate() const { return rate_.load(std::memory_order_acquire); }

    /** The slot [handle] names, or -1 for 0, an unknown or a stale handle. */
    int32_t resolve(uint32_t handle) const {
        const uint32_t slot = slotOf(handle);
        const uint32_t generation = generationOf(handle);
        if (slot >= kSlots || (generation & 1u) == 0) return -1;
        if ((params_[slot].generation.load(std::memory_order_acquire) & kGenerationMask) != generation) return -1;
        return static_cast<int32_t>(slot);
    }

    /** Each: TEMBRA_ERR_STATE while closed, TEMBRA_ERR_ARGUMENT as the ABI contract says, nothing stored then. */
    int32_t setRackEnabled(uint32_t target, bool enabled);
    int32_t setEnabled(uint32_t handle, bool enabled);
    int32_t setParam(uint32_t handle, uint32_t index, float value);
    int32_t setParams(uint32_t handle, const float* values, uint32_t count);
    /** The callback writes [handle]'s readings into entry [watchSlot]; 0 clears the slot. */
    int32_t watch(uint32_t watchSlot, uint32_t handle);

    /** A seqlock copy of the last published readings; zeros while closed. */
    void readLevels(tembra_effect_levels& out) const {
        if (!isOpen()) {
            std::memset(&out, 0, sizeof(out));
            return;
        }
        out = levels_.load();
    }

    /** Render blocks ended since the engine started (the clock of the retire rule). */
    uint64_t blocksRendered() const { return blocks_.load(std::memory_order_acquire); }

    // --- Host, the spectrum's one reading thread at a time (EngineCore::spectrum_) -------------------------------------

    /**
     * The levels in dB of [count] bands, 20 Hz to 20 kHz by equal ratios (spectrum_analyzer.h), of the sound that
     * enters the equaliser watched in [watchSlot], from the newest window its tap published: -120 everywhere while the
     * pool is closed, the slot is empty or names another kind of effect, or its equaliser is in no rack that is being
     * processed. TEMBRA_ERR_ARGUMENT, and nothing written, for a slot past the eighth, a null [outDb] or a count outside
     * 1..kSpectrumMaxBands. Lock-free towards the callback (a triple-buffer read) and allocates nothing.
     */
    int32_t readSpectrum(uint32_t watchSlot, float* outDb, uint32_t count);

#ifdef TEMBRA_BUILD_TESTS
    /** Test seam: the newest window of [watchSlot]'s tap. The test is the reading thread. */
    const SpectrumWindow& spectrumWindowForTest(uint32_t watchSlot) { return taps_[watchSlot].latest(); }
#endif

    /** The newest table version the callback has reported itself settled on: no rack holds anything that table does not name. */
    uint64_t settledVersion() const { return settled_.load(std::memory_order_acquire); }

    // --- The audio callback -----------------------------------------------------------------------------------------------

    /**
     * The newest rack table: the one triple-buffer read of a render block. The spectrum's taps are aimed here too
     * (eight atomic loads): each watch slot's tap at the equaliser the slot names, or at nothing.
     */
    const RackTable& beginBlock() {
        const RackTable& table = tables_.latest();
        takenVersion_ = table.version;
        aimTaps();
        return table;
    }

    /** True when some watch slot names an equaliser in this block: a rack then offers what enters each of its effects. */
    bool tapping() const { return tapping_; }

    /**
     * [frames] interleaved stereo frames that are about to enter the effect in pool slot [poolSlot], whatever its
     * switch or presence: every watch slot that names it as an equaliser takes their mono sum (effect_spectrum.h).
     * At most eight compares for any other effect.
     */
    void tapInput(uint32_t poolSlot, const float* stereo, uint32_t frames) {
        for (uint32_t n = 0; n < kWatchSlots; ++n) {
            if (tapSlot_[n] == poolSlot) taps_[n].push(stereo, frames);
        }
    }

    /** A rack bound to this pool began (+1) or ended (-1) a change of order: while any is changing nothing is settled. */
    void rackChanging(int32_t delta) {
        changingRacks_ += delta;
        if (changingRacks_ < 0) changingRacks_ = 0;
    }

    /** The number of the render block in progress. */
    uint64_t block() const { return blocks_.load(std::memory_order_relaxed); }

    EffectSlot& slot(uint32_t index) { return slots_[index]; }
    /** Feature 015: a transport session ends and no effect follows a curve any more. While no callback runs. */
    void releaseFeeds() {
        for (EffectSlot& slot : slots_) slot.feed.release();
    }
    const EffectParams& params(uint32_t index) const { return params_[index]; }
    uint32_t kindOf(uint32_t index) const { return kinds_[index].load(std::memory_order_relaxed); }
    bool rackEnabled(uint32_t target) const { return rackOn_[target].load(std::memory_order_acquire) != 0; }

    /** Two blocks of kMaxBlockFrames stereo frames the racks blend with: one rack is processed at a time. */
    float* rackDry() { return rackDry_.data(); }
    float* effectDry() { return effectDry_.data(); }

    /**
     * Ends a render block: writes the watched effects' readings (renderer rule 9; one seqlock store while any slot is
     * watched, one empty record when the last watch ends) stamped with the renderer's [rendererBlock], ends the picture
     * of every spectrum tap that got no sound in the block (rule 10), tells the host which table the racks have settled
     * on (one store, and only when it changed), and counts the block.
     */
    void endBlock(uint64_t rendererBlock) {
        EffectLevelsRecord record{};
        bool watched = false;
        for (uint32_t n = 0; n < kWatchSlots; ++n) {
            const uint32_t handle = watch_[n].load(std::memory_order_acquire);
            if (handle == 0) continue;
            watched = true;
            // The generation first: a slot whose effect was destroyed is never looked into (it reads as an empty one).
            const int32_t index = resolve(handle);
            if (index < 0) continue;
            EffectSlot& watchedSlot = slots_[static_cast<uint32_t>(index)];
            record.reduction_db[n] = kNoReductionDb;
            record.input_db[n] = kSilentInputDb;
            if (!watchedSlot.sounded.load(std::memory_order_relaxed)) continue;
            watchedSlot.effect->readings(record.reduction_db[n], record.input_db[n]);
            record.active_mask |= 1u << n;
        }
        if (watched || levelsPublished_) {
            record.block = rendererBlock;
            levels_.store(record);
            levelsPublished_ = watched;
        }
        // The spectrum: a tap that held sound and was given none in this block publishes its window of zeros.
        for (uint32_t n = 0; n < kWatchSlots; ++n) taps_[n].endBlock();
        // No rack is on its way from one order to another: what the racks hold is what the taken table names.
        if (changingRacks_ == 0 && takenVersion_ != settledPublished_) {
            settled_.store(takenVersion_, std::memory_order_release);
            settledPublished_ = takenVersion_;
        }
        blocks_.store(blocks_.load(std::memory_order_relaxed) + 1, std::memory_order_release);
    }

private:
    enum class Use : uint8_t { Free, Live, Retired };

    struct HostSlot {
        Use use = Use::Free;
        uint8_t owner = 0;            // the rack of the published table that names it: target + 1
        uint64_t retiredAt = 0;       // the block that was in progress when it was destroyed
        uint64_t retiredVersion = 0;  // the table published at the destroy: it and every later one do not name the slot
    };

    /** No tap takes from this pool slot. */
    static constexpr uint16_t kNoTap = UINT16_MAX;

    int32_t install(std::unique_ptr<Effect> effect, uint32_t kind, const float* params, uint32_t count, uint32_t& outHandle);
    void release(uint32_t index);
    /** Host, while no callback can run (open, close): every tap aims at nothing and holds nothing. */
    void clearTaps();

    /** Callback: which pool slot each watch slot's tap takes from in this block (a live equaliser's, or none). */
    void aimTaps() {
        bool tapping = false;
        for (uint32_t n = 0; n < kWatchSlots; ++n) {
            uint16_t from = kNoTap;
            uint32_t handle = watch_[n].load(std::memory_order_acquire);
            // The generation first, as the readings do: a destroyed effect's slot is never looked into.
            const int32_t index = handle != 0 ? resolve(handle) : -1;
            if (index >= 0 && kinds_[static_cast<uint32_t>(index)].load(std::memory_order_relaxed) == TEMBRA_EFFECT_EQ) {
                from = static_cast<uint16_t>(index);
                tapping = true;
            } else {
                handle = 0;
            }
            tapSlot_[n] = from;
            taps_[n].aim(handle);
        }
        tapping_ = tapping;
    }

    // Lock-free blocks, never freed.
    EffectParams params_[kSlots];
    std::atomic<uint32_t> kinds_[kSlots];
    std::atomic<uint32_t> rackOn_[kRackTargets];
    std::atomic<uint32_t> watch_[kWatchSlots];
    std::atomic<uint32_t> rate_{0};  // 0 while the transport is closed
    std::atomic<uint64_t> blocks_{0};
    std::atomic<uint64_t> settled_{0};  // callback to host: the table version the racks have settled on

    // Host to callback and back.
    EffectSlot slots_[kSlots];
    TripleBuffer<RackTable> tables_;
    Seqlock<EffectLevelsRecord> levels_;
    bool levelsPublished_ = false;  // callback-owned: a record with a watched slot went out last
    uint64_t takenVersion_ = 0;     // callback-owned: the version of the table beginBlock() returned
    uint64_t settledPublished_ = 0; // callback-owned: what settled_ holds
    int32_t changingRacks_ = 0;     // callback-owned: racks between two orders
    std::vector<float> rackDry_;
    std::vector<float> effectDry_;

    // The spectrum (revision 10). The taps are the callback's but for their windows' reading side; the analyzer and
    // that reading side belong to the one thread inside readSpectrum. Allocated once, for the engine's life.
    std::unique_ptr<SpectrumTap[]> taps_;
    uint16_t tapSlot_[kWatchSlots];  // callback-owned: the pool slot each tap takes from in this block
    bool tapping_ = false;           // callback-owned: some tap takes from a slot
    std::unique_ptr<SpectrumAnalyzer> analyzer_;

    // Host-owned, under the caller's mutex.
    HostSlot host_[kSlots];
    RackTable hostTable_;
    uint16_t free_[kSlots];  // a queue: the slot freed longest ago is reused first
    uint32_t freeHead_ = 0;
    uint32_t freeCount_ = 0;
    uint32_t live_ = 0;
    uint32_t retired_ = 0;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_EFFECT_POOL_H
