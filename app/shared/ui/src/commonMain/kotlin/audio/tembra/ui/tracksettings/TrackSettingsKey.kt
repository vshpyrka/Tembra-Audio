package audio.tembra.ui.tracksettings

import androidx.navigation3.runtime.NavKey
import audio.tembra.core.project.TrackId

/**
 * The nested track-settings entry above the Timeline on compact windows (contracts/timeline-screen.md). [section] is
 * the door it was opened through (feature 013, spec FR-058): the "Effects" entry and the key "E" ask for the section's
 * header at the top of what is visible; every other way opens the settings at their top.
 */
data class TrackSettingsKey(val trackId: TrackId, val section: SettingsSection = SettingsSection.Top) : NavKey
