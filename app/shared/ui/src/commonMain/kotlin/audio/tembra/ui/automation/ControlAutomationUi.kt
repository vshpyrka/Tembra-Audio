package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationTarget

/**
 * What a fader, a slider or a knob needs of its setting's automation for its mark and its menu (feature 015,
 * data-model.md §4.2; spec FR-008, FR-039): the setting's address, the mark beside its name, whether "Record moves" is
 * on for it, and whether it has a curve and follows it.
 */
@Immutable
data class ControlAutomationUi(
    val target: AutomationTarget,
    val mark: AutomationMark = AutomationMark.None,
    val armed: Boolean = false,
    val hasCurve: Boolean = false,
    val on: Boolean = false,
)
