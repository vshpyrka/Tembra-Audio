package audio.tembra.ui.pads

import kotlin.jvm.JvmInline

/** The keyboard's place in the selected sound's row (feature 014, spec FR-066): the step it stands on, from 0. */
@JvmInline
value class StepCursor(val step: Int)
