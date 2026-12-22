package audio.tembra.ui.timeline.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.timeline.TimelineCopy
import audio.tembra.ui.timeline.TimelineTestTags

/**
 * What "+ Track" offers (feature 014, spec FR-007, FR-008; contracts/pads-ui.md §10): "Audio track", which is what
 * the button did before there were two kinds, and "Drum track". Rows `timeline.addTrack.audio` and
 * `timeline.addTrack.drum`. The empty project's invitation opens the same menu from its own button; [anchor] is
 * whichever of the two it hangs from. While a count-in or a take runs no drum track is added ([canAddDrumTrack], spec
 * FR-013).
 */
@Composable
internal fun AddTrackMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onAudioTrack: () -> Unit,
    onDrumTrack: () -> Unit,
    modifier: Modifier = Modifier,
    canAddDrumTrack: Boolean = true,
    anchor: @Composable () -> Unit,
) {
    TembraMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        items = listOf(
            MenuItemSpec(ADD_AUDIO_TRACK, TimelineCopy.audioTrack, TembraIcon.GraphicEq),
            MenuItemSpec(ADD_DRUM_TRACK, TimelineCopy.drumTrack, TembraIcon.GridView, enabled = canAddDrumTrack),
        ),
        onSelect = { id ->
            when (id) {
                ADD_AUDIO_TRACK -> onAudioTrack()
                ADD_DRUM_TRACK -> onDrumTrack()
            }
        },
        modifier = modifier,
        testTag = TimelineTestTags.ADD_TRACK_MENU,
        anchor = anchor,
    )
}

private const val ADD_AUDIO_TRACK = "audio"
private const val ADD_DRUM_TRACK = "drum"
