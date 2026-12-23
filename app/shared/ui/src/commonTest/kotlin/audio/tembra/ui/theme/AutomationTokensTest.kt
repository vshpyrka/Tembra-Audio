package audio.tembra.ui.theme

import androidx.compose.ui.unit.dp
import audio.tembra.core.timeline.LaneLayout
import audio.tembra.core.timeline.RowGeometry
import audio.tembra.core.timeline.RowKind
import audio.tembra.ui.timeline.components.HeaderHeight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pins automation's sizes to data-model.md §6 of feature 015; the feature adds no colour. */
class AutomationTokensTest {

    @Test
    fun spacingCarriesTheAutomationSizes() {
        val spacing = TembraSpacing()
        assertEquals(168.dp, spacing.automationLane)
        assertEquals(112.dp, spacing.automationLaneShort)
        assertEquals(48.dp, spacing.automationLaneStrip)
        assertEquals(12.dp, spacing.automationLaneInset)
        assertEquals(8.dp, spacing.automationPoint)
        assertEquals(22.dp, spacing.automationReach)
        assertEquals(12.dp, spacing.automationNodeGap)
        assertEquals(44.dp, spacing.automationBendMin)
    }

    @Test
    fun aTouchReachesAPointFromATargetOfItsOwnSize() {
        val spacing = TembraSpacing()
        // The reach on either side of a point is a 44 dp target, the size of the app's other controls.
        assertEquals(44.dp, spacing.automationReach * 2)
        assertTrue(spacing.automationPoint < spacing.automationReach)
        assertTrue(spacing.automationLaneShort < spacing.automationLane)
        // The plot keeps room for a point at its head and at its foot inside the short lane.
        assertTrue(spacing.automationLaneInset * 2 + spacing.automationPoint < spacing.automationLaneShort)
    }

    /**
     * `RowGeometry` adds the rows' heights up in the domain, in plain numbers (data-model.md §5); the rows are drawn
     * with the theme's sizes. The two must be the same numbers, or a dragged clip lands on a row it is not over.
     */
    @Test
    fun theRowsGeometryCountsInTheThemesSizes() {
        val spacing = TembraSpacing()
        assertEquals(spacing.laneHeightExpanded, RowGeometry.ROW_COLUMN.dp)
        assertEquals(HeaderHeight, RowGeometry.HEADER_STRIP.dp)
        assertEquals(spacing.laneHeightCompact, RowGeometry.LANE_UNDER_STRIP.dp)
        assertEquals(spacing.automationLaneStrip, RowGeometry.LANE_STRIP.dp)
        assertEquals(spacing.automationLane, RowGeometry.AUTOMATION_LANE.dp)
        assertEquals(spacing.automationLaneShort, RowGeometry.AUTOMATION_LANE_SHORT.dp)
        // A row with an open lane, as each layout has it (spec FR-053).
        assertEquals(272.dp, RowGeometry.height(RowKind.TrackWithLane, LaneLayout.Column).dp)
        assertEquals(HeaderHeight + spacing.automationLaneStrip + spacing.automationLane, RowGeometry.height(RowKind.TrackWithLane, LaneLayout.Strip).dp)
        assertEquals(spacing.automationLaneStrip + spacing.automationLaneShort, RowGeometry.height(RowKind.TrackWithLane, LaneLayout.Short).dp)
        assertEquals(HeaderHeight + spacing.laneHeightCompact, RowGeometry.height(RowKind.Track, LaneLayout.Strip).dp)
    }

    @Test
    fun theTwoNewGlyphsAreNamed() {
        assertTrue(TembraIcon.Automation in TembraIcon.entries)
        assertTrue(TembraIcon.Delete in TembraIcon.entries)
    }
}
