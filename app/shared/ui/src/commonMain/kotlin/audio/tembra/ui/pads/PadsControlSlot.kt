package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import audio.tembra.ui.theme.TembraIcon

/**
 * One control of the sequencer's controls row (feature 014, contracts/pads-ui.md §4; spec FR-029, FR-035). The row is a
 * list of these in FR-029's order; which of them stand in the row and which go to the toolbar's overflow follows the
 * window ([controlsInRow]), so a control is written once, as [content], and shown in the row or, from its overflow
 * entry, in a small sheet.
 *
 * [id] names it: its overflow entry is tagged `pads.overflow.<id>` and reads [label], with [icon] before it. [width]
 * is the room it asks for in the row at the default font size, which the row's rule counts with. [compact] is true for
 * the controls a window under 600 dp keeps in the row. An overflow entry acts at once through [onEntry] where the
 * control is a switch, whose state [checked] the entry shows, or an action; where [onEntry] is null the control holds
 * a value and its entry opens the sheet. An action's entry is unavailable while not [enabled], as its control is; the
 * entry of a control that holds a value stays available and its sheet shows the control as it is.
 */
@Immutable
internal class PadsControlSlot(
    val id: String,
    val label: String,
    val width: Dp,
    val compact: Boolean = false,
    val icon: TembraIcon? = null,
    val checked: Boolean? = null,
    val onEntry: (() -> Unit)? = null,
    val enabled: Boolean = true,
    val content: @Composable () -> Unit,
)
