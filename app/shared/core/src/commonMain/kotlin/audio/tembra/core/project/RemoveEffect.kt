package audio.tembra.core.project

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget

/** "Remove" in a card's menu (feature 013, spec FR-012): takes the effect out of the rack of [target]; undo brings it back with its settings. */
data class RemoveEffect(val target: RackTarget, val id: EffectId) : ProjectEdit
