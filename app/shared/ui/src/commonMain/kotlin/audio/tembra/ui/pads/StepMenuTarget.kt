package audio.tembra.ui.pads

import audio.tembra.core.drums.DrumSound

/**
 * The hit a level menu is asked for (feature 014, contracts/pads-ui.md §6.2; spec FR-039): [step] of [sound] in the
 * bar on show, and the place in the step field's own coordinates where the pointer asked, at which the menu opens
 * ([x], [y]). [touch] is true for a held finger and false for a secondary click.
 */
internal data class StepMenuTarget(val sound: DrumSound, val step: Int, val x: Float, val y: Float, val touch: Boolean)
