package audio.tembra.core.project

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel

/**
 * One step of a pattern (feature 014, spec FR-037, FR-039): a tap, a level, a key. A [level] sets or replaces the hit, null
 * removes it; [bar] and [step] count from 0.
 */
data class SetHit(val clipId: ClipId, val sound: DrumSound, val bar: Int, val step: Int, val level: HitLevel?) : DrumEdit
