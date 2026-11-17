package audio.tembra.core.effects

import audio.tembra.core.project.TrackId

/** Whose rack an edit, a screen or a count means (feature 013, spec FR-009): one track's, or the master's. */
sealed interface RackTarget {
    data class Track(val id: TrackId) : RackTarget

    data object Master : RackTarget
}
