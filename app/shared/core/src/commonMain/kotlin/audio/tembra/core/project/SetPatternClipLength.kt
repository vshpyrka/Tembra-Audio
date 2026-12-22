package audio.tembra.core.project

/**
 * A pattern clip's length (feature 014, spec FR-020): the handle, "]" and "[", "Longer by one bar" and "Shorter by one bar".
 * A whole number of bars from the clip's start, at least one, and not into the next clip on the track.
 */
data class SetPatternClipLength(val clipId: ClipId, val lengthBeats: Beats) : DrumEdit
