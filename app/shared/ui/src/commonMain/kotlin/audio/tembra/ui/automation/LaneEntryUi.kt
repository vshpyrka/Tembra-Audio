package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationTarget

/**
 * One setting in the list of a lane's settings (feature 015, data-model.md §4.2; spec FR-012): the setting's address,
 * which is what choosing the entry shows in the lane, its name where it is listed and the mark of its automation.
 */
@Immutable
data class LaneEntryUi(
    val target: AutomationTarget,
    /** As the list reads it: "Volume", "Reverb · Mix" among the automated ones, "Band 3 · Frequency" under its effect. */
    val label: String,
    /** The mark of FR-039: the setting has a curve that is on, or one that is off. */
    val mark: AutomationMark = AutomationMark.None,
)
