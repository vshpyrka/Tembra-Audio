package audio.tembra.core.project

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget

/** An effect's own switch (feature 013, spec FR-013): off, it passes the sound unchanged and keeps its settings. */
data class SetEffectOn(val target: RackTarget, val id: EffectId, val on: Boolean) : ProjectEdit
