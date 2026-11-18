package audio.tembra.ui.tracksettings

import audio.tembra.core.project.TrackId

/**
 * What the track-settings ViewModel owns beside the session: the track shown, the name draft and the delete prompt.
 * The 10 Hz position mirror of the nested screen's transport bar lives in `NestedTransport` since feature 013.
 */
internal data class TrackSettingsViewState(
    val trackId: TrackId? = null,
    val nameDraft: String? = null,
    val confirmDelete: Boolean = false,
)
