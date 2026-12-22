package audio.tembra.ui.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import audio.tembra.ui.timeline.TimelineLayout
import audio.tembra.ui.tracksettings.TrackSettingsKey
import audio.tembra.ui.tracksettings.TrackSettingsScreen

/**
 * The track settings entry above the Timeline: the settings screen of [key]'s track, and the hand-off to the Timeline's
 * inline form when the window grows (feature 013, spec FR-006; the owner's session of 2026-11-24, T184).
 *
 * The entry fills the place the Timeline fills when it is on top, so the form the Timeline would take there is known
 * here from the entry's own size and the window's layout mode ([TimelineLayout.from], the Timeline's own rule). Once
 * that form shows a track's settings inline (840 dp wide and 480 dp tall), the entry asks the shell through [onInline]
 * to move them there: the Timeline cannot, since it is not composed under this screen. Asked once for each time the
 * layout comes to say so, and for each track.
 */
@Composable
internal fun TrackSettingsEntry(
    key: TrackSettingsKey,
    onBack: () -> Unit,
    onInline: () -> Unit,
    modifier: Modifier = Modifier,
    /** A drum track's kit row (feature 014, spec FR-011): the shell shows Pads, which takes the screen's place. */
    onOpenPads: () -> Unit = {},
) {
    val layoutMode = rememberLayoutMode()
    val moveInline by rememberUpdatedState(onInline)
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val inline = TimelineLayout.from(maxWidth, maxHeight, layoutMode).inlineSettings
        LaunchedEffect(inline, key.trackId) {
            if (inline) moveInline()
        }
        TrackSettingsScreen(trackId = key.trackId, section = key.section, onBack = onBack, onOpenPads = onOpenPads)
    }
}
