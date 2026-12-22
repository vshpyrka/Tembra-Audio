package audio.tembra.core.project

import audio.tembra.core.drums.DrumSound

/**
 * The level of one sound of a drum track in decibels, silence to +6 (feature 014, spec FR-048); a completed drag is one
 * history step, as a track gain's is.
 */
data class SetSoundGain(val track: TrackId, val sound: DrumSound, val gainDb: Float) : DrumEdit
