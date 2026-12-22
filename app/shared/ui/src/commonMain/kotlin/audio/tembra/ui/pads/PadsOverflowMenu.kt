package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.transport.TransportButton
import kotlinx.collections.immutable.ImmutableList

/**
 * The toolbar's overflow (feature 014, contracts/pads-ui.md §4; spec FR-029, FR-035): the "More" button and, from it,
 * a menu with one entry for each of [slots], the controls the window left out of the controls row, in their order. An
 * entry of a switch or an action acts at once, a switch showing its state as a check; an entry of a control that holds
 * a value opens a small sheet with that same control under its name. With no control left over the button is
 * unavailable.
 */
@Composable
internal fun PadsOverflowMenu(slots: ImmutableList<PadsControlSlot>, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    // The control whose sheet is open, by its id: a control that returns to the row takes its sheet with it.
    var sheet by remember { mutableStateOf<String?>(null) }
    val items = remember(slots) { slots.map { MenuItemSpec(id = it.id, label = it.label, icon = it.icon, enabled = it.enabled, selected = it.checked) } }
    TembraMenu(
        expanded = expanded && slots.isNotEmpty(),
        onDismiss = { expanded = false },
        items = items,
        onSelect = { id ->
            val entry = slots.firstOrNull { it.id == id }?.onEntry
            if (entry != null) entry() else sheet = id
        },
        modifier = modifier,
        testTag = PadsTestTags.OVERFLOW_MENU,
    ) {
        TransportButton(
            icon = TembraIcon.MoreVert,
            description = PadsCopy.overflow,
            onClick = { expanded = true },
            enabled = slots.isNotEmpty(),
            testTag = PadsTestTags.OVERFLOW,
        )
    }
    val shown = slots.firstOrNull { it.id == sheet }
    if (shown != null) {
        // The control in a sheet under its name: the same composable the row shows where it has the room.
        PadsControlSheet(shown.label, onDismiss = { sheet = null }, testTag = PadsTestTags.OVERFLOW_SHEET, titleTag = PadsTestTags.OVERFLOW_SHEET_TITLE, content = shown.content)
    } else if (sheet != null) {
        // The control went back to the row and its sheet with it: closed, so that it does not open again by itself
        // when the window narrows.
        SideEffect { sheet = null }
    }
}
