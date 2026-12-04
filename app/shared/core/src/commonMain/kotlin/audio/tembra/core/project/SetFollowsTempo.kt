package audio.tembra.core.project

/**
 * The clip's "Follow tempo" switch (contracts/clip-tempo.md): on, the clip keeps its length in beats at every project
 * tempo; off, it keeps its own speed. The clip's tempo is never changed, so off then on restores the clip exactly.
 * Moves nothing, but may create an overlap while it is turned off.
 */
data class SetFollowsTempo(val clipId: ClipId, val follows: Boolean) : ProjectEdit
