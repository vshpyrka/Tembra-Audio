package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import audio.tembra.core.drums.Pattern
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.timeline.components.RulerPill

/**
 * "Pattern length" (feature 014, contracts/pads-ui.md §4; spec FR-027): a pill with the pattern's length, "1 bar",
 * "2 bars" or "4 bars", and from it a menu of the three, the pattern's own checked. Another length is asked for
 * through [onLength]; the one the pattern has asks for nothing. While not [enabled] the pill opens nothing.
 */
@Composable
internal fun PatternLengthMenu(bars: Int, onLength: (Int) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    // Closed whenever its availability changes: a menu that a take closed does not open again when the take ends.
    var expanded by remember(enabled) { mutableStateOf(false) }
    val items = remember(bars) { Pattern.LENGTHS.map { length -> MenuItemSpec(id = "$length", label = PadsCopy.bars(length), selected = length == bars) } }
    TembraMenu(
        expanded = expanded && enabled,
        onDismiss = { expanded = false },
        items = items,
        onSelect = { id -> id.toIntOrNull()?.takeIf { it != bars }?.let(onLength) },
        modifier = modifier,
        testTag = PadsTestTags.LENGTH_MENU,
        // The rows are named after the control, as the journeys' anchors name them: `pads.length.2`.
        rowTagPrefix = PadsTestTags.LENGTH,
    ) {
        RulerPill(
            text = PadsCopy.bars(bars),
            description = PadsCopy.lengthPill(bars),
            onClick = { expanded = true },
            enabled = enabled,
            testTag = PadsTestTags.LENGTH,
        )
    }
}
