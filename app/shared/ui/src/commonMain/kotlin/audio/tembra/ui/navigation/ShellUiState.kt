package audio.tembra.ui.navigation

import androidx.navigation3.runtime.NavKey
import audio.tembra.ui.tracksettings.TrackSettingsKey

/** The start destination: the first in display order. */
val StartDestination: Destination = Destination.entries.first()

/**
 * Navigation state (data-model.md §2 of feature 002; §5 of feature 009; §4 of feature 013): which destination is
 * selected and, on the Timeline, which screen is open above it: [nested] holds a track's settings
 * (`TrackSettingsKey(trackId, section)`) or the master's effects (`MasterEffectsKey`), never both, since one slot serves
 * both. The back stack is derived, never stored.
 */
data class ShellUiState(
    val selected: Destination = StartDestination,
    val nested: NavKey? = null,
) {
    /**
     * `[start]` on the start destination, else `[start, selected]`, plus the nested screen above the Timeline; what the
     * NavDisplay renders (spec FR-010).
     */
    val backStack: List<NavKey>
        get() = buildList {
            add(DestinationKey(StartDestination))
            if (selected != StartDestination) add(DestinationKey(selected))
            if (nested != null && selected == Destination.Timeline) add(nested)
        }

    /** The track settings entry when that is the nested screen: what the Timeline hands over to its inline form at 840 dp. */
    val trackSettings: TrackSettingsKey? get() = nested as? TrackSettingsKey
}
