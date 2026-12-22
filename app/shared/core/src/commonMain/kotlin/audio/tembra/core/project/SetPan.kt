package audio.tembra.core.project

/**
 * Sets a track's pan (feature 012, spec FR-006 to FR-008); the session applies it through the engine's lock-free pan
 * path. A pan moved by hand switches its curve off in the same result when it is on (feature 015, spec FR-041).
 */
data class SetPan(val id: TrackId, val pan: Pan) : ProjectEdit
