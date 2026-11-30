// One effect's settings as they travel from the host to the callback (feature 013; research R7; contracts/
// engine-c-abi-v9.md "Engine structures"): 24 atomic floats, the effect's switch, a version and a generation. No lock:
// a knob drag on the main thread is one atomic store and one version bump, and the callback copies a block whose
// version is even and has changed, once per render block. EffectPool owns 520 of these for the engine's life, so a
// late setter can never follow a pointer into freed memory; the generation refuses a handle whose slot was reused.
//
// The version is odd while a writer puts in a whole set (a preset, a create): the callback leaves an odd block alone
// and reads it at its next block, so a set of values is applied as one or not at all. Writers of whole sets exclude
// each other with a compare-and-swap on the version (a few dozen stores long; the callback never waits on it). A
// single value needs no such care: the latest store is the one that counts.
#ifndef TEMBRA_EFFECTS_EFFECT_PARAMS_H
#define TEMBRA_EFFECTS_EFFECT_PARAMS_H

#include <atomic>
#include <cstdint>

#include "effects/effect_kinds.h"

namespace tembra::fx {

static_assert(std::atomic<float>::is_always_lock_free, "a setting must be a lock-free store on every shipped ABI");
static_assert(std::atomic<uint32_t>::is_always_lock_free, "the version and the switch must be lock-free");

struct EffectParams {
    std::atomic<float> value[kMaxParams];
    std::atomic<uint32_t> enabled{1};
    std::atomic<uint32_t> version{0};
    std::atomic<uint32_t> generation{0};

    EffectParams() {
        for (auto& slot : value) slot.store(0.0f, std::memory_order_relaxed);
    }

    // --- Any host thread ------------------------------------------------------------------------------------------

    /** One setting: the store, then the version (by two, so an even version stays even and an odd one odd). */
    void set(uint32_t index, float v) {
        value[index].store(v, std::memory_order_relaxed);
        version.fetch_add(2, std::memory_order_release);
    }

    /**
     * The first [count] settings as one set: the callback sees all of them or none. The values are release stores: a
     * reader that has seen one of them has, after its acquire fence, also seen the odd version that came before it.
     */
    void setAll(const float* values, uint32_t count) {
        beginSet();
        for (uint32_t i = 0; i < count && i < kMaxParams; ++i) value[i].store(values[i], std::memory_order_release);
        version.fetch_add(1, std::memory_order_release);
    }

    void setEnabled(bool on) { enabled.store(on ? 1u : 0u, std::memory_order_release); }

    // --- The callback ---------------------------------------------------------------------------------------------

    bool isEnabled() const { return enabled.load(std::memory_order_acquire) != 0; }

    /**
     * Copies the 24 values into [out] when the block holds a whole set the caller has not seen: the version is even,
     * differs from [seen] and did not move during the copy. [seen] then becomes that version. False otherwise, with
     * [out] not to be used; the caller asks again at its next block.
     */
    bool take(float* out, uint32_t& seen) const {
        const uint32_t before = version.load(std::memory_order_acquire);
        if ((before & 1u) != 0 || before == seen) return false;
        for (uint32_t i = 0; i < kMaxParams; ++i) out[i] = value[i].load(std::memory_order_relaxed);
        // The fence orders the 24 loads before the second look at the version. Without it a weakly ordered processor
        // (every ARM the app ships on) and the optimiser are both free to look at the version first and read values of
        // a set that began afterwards: a copy of two sets under one unchanged version.
        std::atomic_thread_fence(std::memory_order_acquire);
        if (version.load(std::memory_order_relaxed) != before) return false;
        seen = before;
        return true;
    }

private:
    /** Takes the version from even to odd; another writer of a whole set is waited out (it holds it for a few stores). */
    void beginSet() {
        uint32_t current = version.load(std::memory_order_relaxed);
        for (;;) {
            if ((current & 1u) != 0) {
                current = version.load(std::memory_order_relaxed);
                continue;
            }
            if (version.compare_exchange_weak(current, current + 1, std::memory_order_acq_rel, std::memory_order_relaxed)) return;
        }
    }
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_EFFECT_PARAMS_H
