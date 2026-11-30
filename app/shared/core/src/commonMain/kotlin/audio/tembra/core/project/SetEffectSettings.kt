package audio.tembra.core.project

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.RackTarget

/**
 * Replaces an effect's settings in one step of its own (feature 013, spec FR-014, FR-062): a chip, a band's switch,
 * a preset, a reset. The session never merges it with another edit; a continuous gesture is [AdjustEffect]. Rejected
 * for settings of another type than the effect's or with a value outside its range.
 */
data class SetEffectSettings(val target: RackTarget, val id: EffectId, val settings: EffectSettings) : ProjectEdit
