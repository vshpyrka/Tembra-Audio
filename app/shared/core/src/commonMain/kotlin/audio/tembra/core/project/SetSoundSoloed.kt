package audio.tembra.core.project

import audio.tembra.core.drums.DrumSound

/**
 * Solos or unsolos one sound of a drum track among that track's sounds (feature 014, spec FR-048).
 */
data class SetSoundSoloed(val track: TrackId, val sound: DrumSound, val soloed: Boolean) : DrumEdit
