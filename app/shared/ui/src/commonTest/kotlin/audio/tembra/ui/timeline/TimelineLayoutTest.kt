package audio.tembra.ui.timeline

import androidx.compose.ui.unit.dp
import audio.tembra.core.timeline.LaneLayout
import audio.tembra.ui.navigation.LayoutMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The four layouts of contracts/timeline-screen.md from the window's size and the shell's layout mode. */
class TimelineLayoutTest {

    @Test
    fun compactUnder600dp() {
        assertEquals(TimelineLayout.Compact, TimelineLayout.from(360.dp, 780.dp, LayoutMode.BottomBar))
        assertEquals(TimelineLayout.Compact, TimelineLayout.from(599.dp, 400.dp, LayoutMode.BottomBar))
    }

    @Test
    fun mediumFrom600To839dpWhenTallEnough() {
        assertEquals(TimelineLayout.Medium, TimelineLayout.from(600.dp, 480.dp, LayoutMode.Rail))
        assertEquals(TimelineLayout.Medium, TimelineLayout.from(839.dp, 900.dp, LayoutMode.Rail))
    }

    @Test
    fun landscapeFrom600dpWideUnder480dpTall() {
        assertEquals(TimelineLayout.Landscape, TimelineLayout.from(780.dp, 360.dp, LayoutMode.Rail))
        assertEquals(TimelineLayout.Landscape, TimelineLayout.from(892.dp, 330.dp, LayoutMode.Rail))
        assertEquals(TimelineLayout.Landscape, TimelineLayout.from(1200.dp, 479.dp, LayoutMode.Rail))
    }

    @Test
    fun expandedFrom840dpWideAnd480dpTall() {
        assertEquals(TimelineLayout.Expanded, TimelineLayout.from(840.dp, 480.dp, LayoutMode.RailWithPanel))
        assertEquals(TimelineLayout.Expanded, TimelineLayout.from(1200.dp, 800.dp, LayoutMode.RailWithPanel))
    }

    @Test
    fun theIphoneDuoEndRailIsCompactWhateverTheSize() {
        assertEquals(TimelineLayout.Compact, TimelineLayout.from(700.dp, 700.dp, LayoutMode.EndRail))
    }

    @Test
    fun onlyExpandedPinsHeadersAndOpensSettingsInline() {
        assertTrue(TimelineLayout.Expanded.pinnedHeaders)
        assertTrue(TimelineLayout.Expanded.inlineSettings)
        for (layout in listOf(TimelineLayout.Compact, TimelineLayout.Medium, TimelineLayout.Landscape)) {
            assertFalse(layout.pinnedHeaders, "$layout pins headers")
            assertFalse(layout.inlineSettings, "$layout opens settings inline")
        }
    }

    /**
     * Feature 015 (contracts/automation-ui.md §2): the lane lies beside the header column where the headers are pinned
     * and under the track's strip elsewhere; in the layout of a phone held sideways the lane's strip stands in the
     * track's place, the short arrangement.
     */
    @Test
    fun aLaneLiesBesideThePinnedHeadersUnderTheStripElsewhereAndInTheTracksPlaceInAShortWindow() {
        assertEquals(LaneLayout.Column, TimelineLayout.Expanded.laneLayout)
        assertEquals(LaneLayout.Strip, TimelineLayout.Compact.laneLayout)
        assertEquals(LaneLayout.Strip, TimelineLayout.Medium.laneLayout)
        assertEquals(LaneLayout.Short, TimelineLayout.Landscape.laneLayout)
    }

    /** Spec FR-053: a window shorter than 480 dp has the short arrangement whatever its width and its layout; from 480 dp it has the layout's own. */
    @Test
    fun aWindowShorterThan480dpHasTheShortArrangementWhateverItsLayout() {
        for (layout in TimelineLayout.entries) {
            for (height in listOf(0.dp, 320.dp, 479.dp, 479.9.dp)) {
                assertEquals(LaneLayout.Short, layout.laneLayout(height), "$layout at $height")
            }
        }
        for (height in listOf(480.dp, 481.dp, 740.dp, 1200.dp)) {
            assertEquals(LaneLayout.Strip, TimelineLayout.Compact.laneLayout(height), "Compact at $height")
            assertEquals(LaneLayout.Strip, TimelineLayout.Medium.laneLayout(height), "Medium at $height")
            assertEquals(LaneLayout.Column, TimelineLayout.Expanded.laneLayout(height), "Expanded at $height")
            // The layout itself says that the window is short: it is never taken for a taller one.
            assertEquals(LaneLayout.Short, TimelineLayout.Landscape.laneLayout(height), "Landscape at $height")
        }
    }

    /** The window's own layout and its height agree with the arrangement of data-model.md §5 at every size around the two lines. */
    @Test
    fun theArrangementFollowsTheWindowAroundTheLinesOf480And840dp() {
        fun arrangement(width: Int, height: Int): LaneLayout = TimelineLayout.from(width.dp, height.dp, LayoutMode.Rail).laneLayout(height.dp)
        assertEquals(LaneLayout.Strip, arrangement(360, 740))
        assertEquals(LaneLayout.Short, arrangement(568, 320), "a narrow phone held sideways is a compact window that is short")
        assertEquals(LaneLayout.Short, arrangement(740, 360))
        assertEquals(LaneLayout.Short, arrangement(740, 479))
        assertEquals(LaneLayout.Strip, arrangement(740, 480))
        assertEquals(LaneLayout.Strip, arrangement(839, 900))
        assertEquals(LaneLayout.Short, arrangement(1200, 479), "a wide window that is short has the strip of the shorter windows")
        assertEquals(LaneLayout.Column, arrangement(840, 480))
        assertEquals(LaneLayout.Column, arrangement(1200, 800))
        // The iPhone Duo's end rail is a compact window whatever its size, and short only when it is.
        assertEquals(LaneLayout.Strip, TimelineLayout.from(700.dp, 700.dp, LayoutMode.EndRail).laneLayout(700.dp))
        assertEquals(LaneLayout.Short, TimelineLayout.from(700.dp, 400.dp, LayoutMode.EndRail).laneLayout(400.dp))
    }

    /** Spec FR-005: one lane at a time where the window is narrower than 600 dp or shorter than 480 dp, any number elsewhere. */
    @Test
    fun oneLaneAtATimeInACompactWindowAndInAShortOne() {
        assertTrue(TimelineLayout.Compact.oneLaneAtATime)
        assertTrue(TimelineLayout.Landscape.oneLaneAtATime)
        assertFalse(TimelineLayout.Medium.oneLaneAtATime)
        assertFalse(TimelineLayout.Expanded.oneLaneAtATime)

        fun one(width: Int, height: Int): Boolean = TimelineLayout.from(width.dp, height.dp, LayoutMode.Rail).oneLaneAtATime
        assertTrue(one(360, 740))
        assertTrue(one(599, 900), "narrower than 600 dp")
        assertFalse(one(600, 480))
        assertTrue(one(600, 479), "shorter than 480 dp")
        assertTrue(one(1200, 479))
        assertFalse(one(840, 480))
        assertFalse(one(1200, 800))
        assertTrue(TimelineLayout.from(700.dp, 700.dp, LayoutMode.EndRail).oneLaneAtATime, "the end rail is a compact window")
    }
}
