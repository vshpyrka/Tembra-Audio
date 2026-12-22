package audio.tembra.core.project

/**
 * "Duplicate" (feature 014, spec FR-023): directly after the pattern clip [clipId] a copy under [newId] with an equal
 * pattern of its own and the same offset and name; its length is the original's, shortened to the room before the next
 * clip, and it is refused when less than one bar is free.
 */
data class DuplicatePatternClip(val clipId: ClipId, val newId: ClipId = IdGenerator.clipId()) : DrumEdit
