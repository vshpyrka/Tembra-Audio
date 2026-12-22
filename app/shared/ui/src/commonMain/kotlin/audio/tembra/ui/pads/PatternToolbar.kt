package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import audio.tembra.core.metronome.Tempo
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.components.TempoPill
import audio.tembra.ui.transport.TransportButton
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * The sequencer's toolbar (feature 014, contracts/pads-ui.md §4; spec FR-029, FR-030): the pattern on show as a pill
 * ([pattern], with its track's name before it when the project has more than one drum track), Undo and Redo as on
 * Timeline, the project's tempo pill, which opens Timeline's tempo dialog, and the overflow ([PadsOverflowMenu]) with
 * [overflow], the controls the window left out of the controls row; without one the overflow is unavailable. The pill
 * is the pattern picker ([PatternPicker]) over [patterns].
 */
@Composable
internal fun PatternToolbar(
    pattern: String,
    tempo: Tempo,
    canUndo: Boolean,
    canRedo: Boolean,
    editable: Boolean,
    windowWidth: WindowWidth,
    callbacks: PadsCallbacks,
    modifier: Modifier = Modifier,
    overflow: ImmutableList<PadsControlSlot> = persistentListOf(),
    patterns: ImmutableList<PatternGroupUi> = persistentListOf(),
) {
    val spacing = TembraTheme.spacing
    Row(
        modifier = modifier.fillMaxWidth().height(spacing.toolbarHeight).padding(horizontal = spacing.xs).testTag(PadsTestTags.TOOLBAR),
        // As Timeline's toolbar: a compact row sets its 44 dp targets edge to edge, so the pill keeps its room.
        horizontalArrangement = Arrangement.spacedBy(if (windowWidth.isWide) spacing.xs else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The pill takes the room the actions leave and no more than its name needs; the actions stand at the row's end.
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            PatternPicker(
                label = pattern,
                groups = patterns,
                onSelect = callbacks.onSelectPattern,
                onAdd = callbacks.onAddPattern,
                onDuplicate = callbacks.onDuplicate,
                editable = editable,
            )
        }
        TransportButton(icon = TembraIcon.Undo, description = PadsCopy.undo, onClick = callbacks.onUndo, enabled = canUndo, testTag = PadsTestTags.UNDO)
        TransportButton(icon = TembraIcon.Redo, description = PadsCopy.redo, onClick = callbacks.onRedo, enabled = canRedo, testTag = PadsTestTags.REDO)
        TempoPill(tempo = tempo, onClick = callbacks.onTempo, enabled = editable, testTag = PadsTestTags.TEMPO)
        PadsOverflowMenu(overflow)
    }
}
