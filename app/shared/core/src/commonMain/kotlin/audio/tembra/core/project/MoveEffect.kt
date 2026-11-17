package audio.tembra.core.project

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget

/** "Move up" and "Move down" in a card's menu (feature 013, spec FR-012): swaps the effect with its neighbour, as `MoveTrack`; rejected at the ends of the rack. */
data class MoveEffect(val target: RackTarget, val id: EffectId, val direction: MoveDirection) : ProjectEdit
