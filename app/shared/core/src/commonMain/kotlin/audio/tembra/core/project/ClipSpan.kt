package audio.tembra.core.project

/**
 * Where a clip of either kind lies on its track, in beats at the current tempo (feature 014; data-model §1.10): the one
 * input of the editor's free-span rules, so audio clips and pattern clips are held apart by the same arithmetic.
 */
data class ClipSpan(val id: ClipId, val startBeats: Beats, val endBeats: Beats)
