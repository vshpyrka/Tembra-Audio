package audio.tembra.core.drums

import audio.tembra.core.project.ClipId
import audio.tembra.core.project.TrackId

/**
 * What Timeline asks the sequencer to show (feature 014, spec FR-005, FR-010, FR-018): one pattern clip, or a drum
 * track, for which the sequencer picks the clip itself and shows the track's own empty state when it has none.
 */
sealed interface PadsRequest {
    data class Clip(val id: ClipId) : PadsRequest

    data class Track(val id: TrackId) : PadsRequest
}
