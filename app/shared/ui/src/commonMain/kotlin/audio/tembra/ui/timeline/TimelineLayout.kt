package audio.tembra.ui.timeline

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.timeline.LaneLayout
import audio.tembra.ui.navigation.LayoutMode

/**
 * The form the Timeline takes (contracts/timeline-screen.md "Layouts"), derived from the window and never stored:
 * [Compact] under 600 dp wide, [Medium] from 600 to 839 dp, [Landscape] from 600 dp wide and under 480 dp tall (a phone
 * held sideways), [Expanded] from 840 dp wide and 480 dp tall. The iPhone Duo's end rail ([LayoutMode.EndRail]) is a
 * compact window whatever its size.
 */
enum class TimelineLayout {
    Compact,
    Medium,
    Landscape,
    Expanded;

    /** The expanded layout pins a 200 dp header column; the others keep the header inside the lane row. */
    val pinnedHeaders: Boolean get() = this == Expanded

    /** Track settings open inline under the header on expanded windows, as a nested screen elsewhere. */
    val inlineSettings: Boolean get() = this == Expanded

    /**
     * How a row with an open automation lane is arranged in a window [windowHeight] tall (feature 015,
     * contracts/automation-ui.md §2; spec FR-053): [LaneLayout.Short] in the [Landscape] layout and in any window
     * shorter than 480 dp, whatever its width (a compact window can be that short too), where the lane's strip stands
     * in the track's place; [LaneLayout.Column] beside the header column where the headers are pinned;
     * [LaneLayout.Strip], under the track's strip, elsewhere.
     */
    fun laneLayout(windowHeight: Dp): LaneLayout = when {
        this == Landscape || windowHeight < SHORT_MAX -> LaneLayout.Short
        pinnedHeaders -> LaneLayout.Column
        else -> LaneLayout.Strip
    }

    /**
     * The same for a window of the layout's usual height, which is what a preview and a test of one layout have:
     * [Landscape] gives [LaneLayout.Short], and no other layout does.
     */
    val laneLayout: LaneLayout get() = laneLayout(Dp.Infinity)

    /**
     * One automation lane is open at a time (feature 015, spec FR-005): the window is narrower than 600 dp
     * ([Compact], whatever its height) or shorter than 480 dp ([Landscape]). Elsewhere any number may be open.
     */
    val oneLaneAtATime: Boolean get() = this == Compact || this == Landscape

    companion object {
        private val MEDIUM_MIN = 600.dp
        private val EXPANDED_MIN = 840.dp
        private val SHORT_MAX = 480.dp

        fun from(width: Dp, height: Dp, layoutMode: LayoutMode): TimelineLayout = when {
            layoutMode == LayoutMode.EndRail -> Compact
            width < MEDIUM_MIN -> Compact
            height < SHORT_MAX -> Landscape
            width < EXPANDED_MIN -> Medium
            else -> Expanded
        }
    }
}
