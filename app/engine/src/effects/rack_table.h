// The racks as the host publishes them to the callback (feature 013; research R6; contracts/engine-c-abi-v9.md "Engine
// structures"): for each of the 65 targets (the tracks 0..63 and the master) the order of at most eight pool slots. A
// plain value: the host changes its own copy under EngineCore::effects_ and publishes the whole table through a
// TripleBuffer (one writer), the callback takes the newest one once per render block and compares its version.
#ifndef TEMBRA_EFFECTS_RACK_TABLE_H
#define TEMBRA_EFFECTS_RACK_TABLE_H

#include <cstdint>
#include <type_traits>

#include "tembra_engine.h"

namespace tembra::fx {

/** The tracks' racks are targets 0..63; the master's is the last. */
constexpr uint32_t kRackTargets = TEMBRA_RACK_MASTER_INDEX + 1;
constexpr uint32_t kMasterRack = TEMBRA_RACK_MASTER_INDEX;
constexpr uint32_t kRackEffects = TEMBRA_RACK_MAX_EFFECTS;

/** One rack's chain, first to last, as pool slot numbers. */
struct RackOrder {
    uint8_t count = 0;
    uint16_t slot[kRackEffects] = {};

    /** The position of [poolSlot] in the chain, or -1. */
    int32_t indexOf(uint32_t poolSlot) const {
        for (uint32_t i = 0; i < count; ++i) {
            if (slot[i] == poolSlot) return static_cast<int32_t>(i);
        }
        return -1;
    }

    bool holds(uint32_t poolSlot) const { return indexOf(poolSlot) >= 0; }

    bool operator==(const RackOrder& other) const {
        if (count != other.count) return false;
        for (uint32_t i = 0; i < count; ++i) {
            if (slot[i] != other.slot[i]) return false;
        }
        return true;
    }
    bool operator!=(const RackOrder& other) const { return !(*this == other); }
};

struct RackTable {
    /** Counts the publications: the callback hands the orders to its racks only when it changed. */
    uint64_t version = 0;
    RackOrder racks[kRackTargets];
};

static_assert(std::is_trivially_copyable_v<RackTable>, "the table travels through a TripleBuffer by value");

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_RACK_TABLE_H
