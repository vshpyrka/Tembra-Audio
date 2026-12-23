package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationTarget

/**
 * The selected points of one lane (feature 015, data-model.md §4.1; spec FR-022, FR-028): a run of [count] points of
 * [target]'s curve from the point at [first], counted from 0. A run and never a scattered set, so that it moves as one
 * and keeps its shape; one point is a run of one.
 */
@Immutable
data class PointSelection(val target: AutomationTarget, val first: Int, val count: Int = 1) {
    /** The last selected point's place on the curve. */
    val last: Int get() = first + count - 1

    operator fun contains(index: Int): Boolean = index in first..last
}
