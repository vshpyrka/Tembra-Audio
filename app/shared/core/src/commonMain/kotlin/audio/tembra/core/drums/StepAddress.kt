package audio.tembra.core.drums

/**
 * A hit's place in a pattern (feature 014; Constitution III's exception, v1.6.0): the sound, the pattern's bar from 0
 * and the step of that bar from 0, a step being a sixteenth note. Counts, never beats: a time signature change moves
 * no hit (spec FR-028).
 */
data class StepAddress(val sound: DrumSound, val bar: Int, val step: Int)
