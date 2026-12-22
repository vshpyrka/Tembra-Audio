package audio.tembra.core.project

/**
 * Sets a track's gain (spec FR-023); the session applies it through the engine's track fast path. A fader moved by hand
 * switches its curve off in the same result when it is on (feature 015, spec FR-041).
 */
data class SetGain(val id: TrackId, val gainDb: GainDb) : ProjectEdit
