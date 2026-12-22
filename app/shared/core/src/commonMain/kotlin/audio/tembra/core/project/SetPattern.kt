package audio.tembra.core.project

import audio.tembra.core.drums.Pattern

/**
 * Replaces a pattern clip's hits and bars in one step (feature 014): a fill, a clear, "Clear pattern", a beat. The clip's
 * offset is reduced modulo the new bar count.
 */
data class SetPattern(val clipId: ClipId, val pattern: Pattern) : DrumEdit
