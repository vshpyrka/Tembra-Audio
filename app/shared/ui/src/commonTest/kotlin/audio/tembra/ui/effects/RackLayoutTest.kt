package audio.tembra.ui.effects

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The four rows of the layout table of contracts/effects-ui.md "Layout rules" (feature 013, spec FR-017, FR-063; T079),
 * each at its boundaries: 600 and 840 dp of the section's width, 480 dp of the window's height.
 */
class RackLayoutTest {

    private val oneAtATime = RackLayout(columns = 1, singleOpen = true, plotBeside = false)
    private val oneAtATimePlotBeside = RackLayout(columns = 1, singleOpen = true, plotBeside = true)
    private val oneColumn = RackLayout(columns = 1, singleOpen = false, plotBeside = false)
    private val twoColumns = RackLayout(columns = 2, singleOpen = false, plotBeside = false)

    @Test
    fun under600dpWideOneColumnOneCardOpenThePlotAbove() {
        assertEquals(oneAtATime, RackLayout.from(360.dp, 780.dp))
        assertEquals(oneAtATime, RackLayout.from(599.dp, 480.dp))
        assertEquals(oneAtATime, RackLayout.from(599.dp, 1200.dp))
    }

    @Test
    fun under480dpTallOneColumnOneCardOpenThePlotBesideAtAnyWidth() {
        assertEquals(oneAtATimePlotBeside, RackLayout.from(780.dp, 360.dp))
        assertEquals(oneAtATimePlotBeside, RackLayout.from(600.dp, 479.dp))
        assertEquals(oneAtATimePlotBeside, RackLayout.from(839.dp, 479.dp))
        assertEquals(oneAtATimePlotBeside, RackLayout.from(840.dp, 479.dp))
        assertEquals(oneAtATimePlotBeside, RackLayout.from(1200.dp, 330.dp))
    }

    @Test
    fun aWindowBothNarrowAndShortPlacesThePlotBeside() {
        assertEquals(oneAtATimePlotBeside, RackLayout.from(599.dp, 479.dp))
        assertEquals(oneAtATimePlotBeside, RackLayout.from(360.dp, 360.dp))
    }

    @Test
    fun from600To839dpWideAnd480dpTallOneColumnAnyNumberOpen() {
        assertEquals(oneColumn, RackLayout.from(600.dp, 480.dp))
        assertEquals(oneColumn, RackLayout.from(839.dp, 480.dp))
        assertEquals(oneColumn, RackLayout.from(700.dp, 900.dp))
    }

    @Test
    fun from840dpWideAnd480dpTallTwoColumnsAnyNumberOpen() {
        assertEquals(twoColumns, RackLayout.from(840.dp, 480.dp))
        assertEquals(twoColumns, RackLayout.from(1200.dp, 800.dp))
    }
}
