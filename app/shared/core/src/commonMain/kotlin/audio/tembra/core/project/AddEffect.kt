package audio.tembra.core.project

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget

/**
 * "Add effect" (feature 013, spec FR-011): appends an effect of [type] at its default settings, switched on, to the
 * rack of [target]; rejected at eight effects. The fresh [id] arrives with the edit, so applying it is pure.
 */
data class AddEffect(val target: RackTarget, val type: EffectType, val id: EffectId = IdGenerator.effectId()) : ProjectEdit
