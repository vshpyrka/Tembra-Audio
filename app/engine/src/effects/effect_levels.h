// The live readings of the watched effects (feature 013; research R15; contracts/engine-c-abi-v9.md "Structs added"):
// the 80-byte record the callback publishes once per render block through one Seqlock while any slot is watched, and
// tembra_effects_read copies out. Entry n holds the readings of the effect watched in slot n: a compressor's deepest
// gain reduction and its input peak over the block, a distortion's input peak with a reduction of 0 (T175,
// 2026-11-24); the other kinds have none.
#ifndef TEMBRA_EFFECTS_EFFECT_LEVELS_H
#define TEMBRA_EFFECTS_EFFECT_LEVELS_H

#include <type_traits>

#include "tembra_engine.h"

namespace tembra::fx {

/** The ABI's struct is the record: one layout for the callback, the seqlock and the host. */
using EffectLevelsRecord = tembra_effect_levels;

static_assert(sizeof(EffectLevelsRecord) == 80, "tembra_effect_levels is 80 bytes");
static_assert(std::is_trivially_copyable_v<EffectLevelsRecord>, "the seqlock copies it byte for byte");

/**
 * What a watched effect reads in a block it did not sound in, and what an effect without readings always reads. An
 * empty slot reads zeros in both fields (the ABI's "zeros for an empty slot").
 */
constexpr float kNoReductionDb = 0.0f;
constexpr float kSilentInputDb = -120.0f;

/** A record with every slot empty, as published when a watch ends and read while the transport is closed. */
inline EffectLevelsRecord emptyEffectLevels() {
    EffectLevelsRecord record{};
    return record;
}

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_EFFECT_LEVELS_H
