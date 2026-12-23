package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationTarget

/**
 * The selected points of one lane (feature 015, data-model.md §4.1; spec FR-022, FR-028): a run of [count] points of
 * [target]'s curve from the point at [first], counted from 0. A run and never a scattered set, so that it moves as one
 * and keeps its shape; one point is a run of one.
 *
 * The points are named by their places on the curve, which is all a curve gives them, so a selection holds only while
 * no point comes or goes behind it: [of] is how many points the curve had when the selection was made, and the view
 * state drops a selection whose curve has another number (`AutomationViewState.reconciled`). A move keeps the number
 * and with it the selection, also when it is undone; a point that is added or removed, a recorded pass and the undo
 * and the redo of each change it, and what was selected is then no longer known. [UNCOUNTED] makes no such claim: a
 * lane that is drawn for itself, in a preview or a test, has no curve to change behind it.
 */
@Immutable
data class PointSelection(val target: AutomationTarget, val first: Int, val count: Int = 1, val of: Int = UNCOUNTED) {
    /** The last selected point's place on the curve. */
    val last: Int get() = first + count - 1

    operator fun contains(index: Int): Boolean = index in first..last

    companion object {
        /** [of] for a selection that was made without its curve's number of points: it holds while its places are on the curve. */
        const val UNCOUNTED = -1
    }
}
