package audio.tembra.core.project

import audio.tembra.core.drums.DrumSound

/**
 * Mutes or unmutes one sound of a drum track (feature 014, spec FR-048).
 */
data class SetSoundMuted(val track: TrackId, val sound: DrumSound, val muted: Boolean) : DrumEdit
