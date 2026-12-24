package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * The list of FR-012 for one row, top to bottom (feature 015, data-model.md §4.2; contracts/automation-ui.md §6): what
 * the setting button of the row's lane opens. A setting with a curve carries its mark wherever it is listed, so an
 * automated knob stands in [automated] and under its effect with the same one.
 */
@Immutable
data class LaneListUi(
    /** "Volume" and "Pan"; on the Master row "Master volume" alone. */
    val fixed: ImmutableList<LaneEntryUi> = persistentListOf(),
    /** Every other setting of the row that has a curve, in rack order and then the settings' order, named with its effect (`AutomationCopy.listed`). */
    val automated: ImmutableList<LaneEntryUi> = persistentListOf(),
    /** The rack's effects of a known type, in rack order. */
    val effects: ImmutableList<LaneEffectUi> = persistentListOf(),
) {
    companion object {
        /** The list of a lane that is drawn for itself, in a preview or a test, and of a row the project does not hold. */
        val Empty = LaneListUi()
    }
}
