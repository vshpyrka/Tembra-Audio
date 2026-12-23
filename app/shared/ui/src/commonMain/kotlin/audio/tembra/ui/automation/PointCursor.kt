package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationTarget

/** The point the keys are on (feature 015, data-model.md §4.1; spec FR-055): the point at [index] of [target]'s curve, drawn with the focus ring. */
@Immutable
data class PointCursor(val target: AutomationTarget, val index: Int)
