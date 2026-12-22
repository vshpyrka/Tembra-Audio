package audio.tembra.core.project

/**
 * "Pattern length" (feature 014, spec FR-027): one, two or four bars. A new bar copies the bar that sounded in its place,
 * shortening drops the later bars; the clip's length on the timeline does not change.
 */
data class SetPatternLength(val clipId: ClipId, val bars: Int) : DrumEdit
