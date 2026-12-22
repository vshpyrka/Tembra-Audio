package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import audio.tembra.core.drums.DrumSound
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.theme.TembraTheme
import kotlinx.collections.immutable.ImmutableList

/**
 * The eight sound pads of the focus form in the kit's order (feature 014, spec FR-032), [columns] to a line: four in
 * two lines where the form is taller than wide, eight in one line or two in four lines where it is wider
 * ([PadsLayout]). The pads share the grid's room evenly; the caller gives the grid its size.
 */
@Composable
internal fun SoundPadGrid(
    sounds: ImmutableList<SoundUi>,
    selected: DrumSound,
    timing: PatternTiming,
    playing: Boolean,
    telemetry: TransportTelemetry,
    onPress: (DrumSound) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 4,
) {
    val spacing = TembraTheme.spacing
    val lines = (sounds.size + columns - 1) / columns
    Column(modifier = modifier.testTag(PadsTestTags.SOUNDS), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        for (line in 0 until lines) {
            Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                for (column in 0 until columns) {
                    val sound = sounds.getOrNull(line * columns + column)
                    if (sound != null) {
                        SoundPad(sound, selected = sound.sound == selected, timing, playing, telemetry, onPress, Modifier.weight(1f).fillMaxHeight())
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
