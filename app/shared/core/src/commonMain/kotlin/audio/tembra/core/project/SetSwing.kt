package audio.tembra.core.project

import audio.tembra.core.drums.Swing

/**
 * A drum track's swing (feature 014, spec FR-050); a completed drag is one history step, as a gain's is.
 */
data class SetSwing(val track: TrackId, val swing: Swing) : DrumEdit
