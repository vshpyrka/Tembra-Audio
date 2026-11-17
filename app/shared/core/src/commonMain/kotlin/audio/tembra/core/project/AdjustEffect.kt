package audio.tembra.core.project

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.RackTarget

/**
 * The same change as [SetEffectSettings], made by a continuous gesture (feature 013, spec FR-014): one step of a
 * knob's or a handle's drag, or of a run of key or wheel steps. The editor applies the two alike; the session merges
 * a run of adjustments of one effect into one undo step until the gesture ends, which is why it is a type of its own
 * rather than a flag.
 */
data class AdjustEffect(val target: RackTarget, val id: EffectId, val settings: EffectSettings) : ProjectEdit
