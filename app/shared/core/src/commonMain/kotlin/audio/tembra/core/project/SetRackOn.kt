package audio.tembra.core.project

import audio.tembra.core.effects.RackTarget

/** The rack's switch (feature 013, spec FR-013): turns the whole rack of [target] off and on and leaves every effect's own switch as it is. */
data class SetRackOn(val target: RackTarget, val on: Boolean) : ProjectEdit
