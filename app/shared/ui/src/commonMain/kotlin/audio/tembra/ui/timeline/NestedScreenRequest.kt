package audio.tembra.ui.timeline

import audio.tembra.core.project.TrackId
import audio.tembra.ui.tracksettings.SettingsSection

/**
 * A screen the Timeline asks the shell to open above it (feature 013, spec FR-057 to FR-059; research R21): what a
 * door of the Timeline leads to where the window does not show it inline. The shell answers each with its nested key.
 */
sealed interface NestedScreenRequest {
    /** [trackId]'s settings as a screen, under 840 dp: at their top for "Track settings", at the rack for "Effects" and the key "E". */
    data class TrackSettings(val trackId: TrackId, val section: SettingsSection) : NestedScreenRequest

    /** The master effects screen, at every window width: the "FX" button of the mixer's master strip. */
    data object MasterEffects : NestedScreenRequest
}
