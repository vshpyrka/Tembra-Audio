package audio.tembra.ui.theme

import androidx.compose.ui.unit.dp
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

    @Test
    fun theTwoNewGlyphsAreNamed() {
        assertTrue(TembraIcon.Automation in TembraIcon.entries)
        assertTrue(TembraIcon.Delete in TembraIcon.entries)
    }
}
