package audio.tembra.core.project

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel

/**
 * [SetHit]'s change made during a paint (feature 014, spec FR-038): the session joins it with the `PaintHit` before it on
 * the same clip until the step field closes the group, so one drag is one history step.
 */
data class PaintHit(val clipId: ClipId, val sound: DrumSound, val bar: Int, val step: Int, val level: HitLevel?) : DrumEdit
