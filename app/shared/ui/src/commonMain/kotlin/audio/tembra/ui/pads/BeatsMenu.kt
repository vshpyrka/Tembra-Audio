package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.timeline.components.RulerPill
import kotlinx.collections.immutable.ImmutableList

/**
 * "Beats" (feature 014, contracts/pads-ui.md §4; spec FR-058): a pill named "Beats" and from it a menu of [beats], the
 * project signature's, in their order. The one chosen is asked for through [onBeat] by its id, at once and without a
 * question: it replaces the pattern on show, which one undo step brings back. No beat is checked, since a beat is a
 * starting point the pattern leaves as soon as it is edited. While not [enabled], or with no beat to list, the pill
 * opens nothing.
 */
@Composable
internal fun BeatsMenu(beats: ImmutableList<BeatUi>, onBeat: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    // Closed whenever its availability changes: a menu that a take closed does not open again when the take ends.
    var expanded by remember(enabled) { mutableStateOf(false) }
    val available = enabled && beats.isNotEmpty()
    val items = remember(beats) { beats.mapIndexed { index, beat -> MenuItemSpec(id = "$index", label = beat.name) } }
    TembraMenu(
        expanded = expanded && available,
        onDismiss = { expanded = false },
        items = items,
        onSelect = { id -> id.toIntOrNull()?.let(beats::getOrNull)?.let { onBeat(it.id) } },
        modifier = modifier,
        testTag = PadsTestTags.BEATS_MENU,
        // The rows are named after the control, as the journeys' anchors name them: `pads.beats.2`.
        rowTagPrefix = PadsTestTags.BEATS,
    ) {
        RulerPill(
            text = PadsCopy.beats,
            description = PadsCopy.beats,
            onClick = { expanded = true },
            enabled = available,
            testTag = PadsTestTags.BEATS,
        )
    }
}
