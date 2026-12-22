package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import audio.tembra.core.drums.DrumSound
import audio.tembra.ui.session.TransportTelemetry

/**
 * What stands before a sound's steps in its row of the grid form (feature 014, contracts/pads-ui.md §5; spec FR-033):
 * the sound's pad, 96 dp wide, and after it the place for that sound's [controls]
 * (M, S, the menu, and the level where the row has the room), which takes the rest of the row's width. The caller
 * gives the row its size: the sound column's width and the height of the row's steps.
 */
@Composable
internal fun SoundRow(
    sound: SoundUi,
    selected: Boolean,
    timing: PatternTiming,
    playing: Boolean,
    telemetry: TransportTelemetry,
    onPress: (DrumSound) -> Unit,
    modifier: Modifier = Modifier,
    controls: @Composable () -> Unit = {},
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        SoundPad(sound, selected, timing, playing, telemetry, onPress, Modifier.width(PadsLayout.RowPadWidth).fillMaxHeight())
        Box(
            modifier = Modifier.weight(1f).fillMaxHeight().testTag(PadsTestTags.soundControls(sound.sound)),
            contentAlignment = Alignment.CenterStart,
        ) {
            controls()
        }
    }
}
