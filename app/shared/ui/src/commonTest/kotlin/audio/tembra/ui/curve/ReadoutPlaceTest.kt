package audio.tembra.ui.curve

import androidx.compose.ui.unit.IntOffset
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Where a readout stands beside a place of a plot (feature 013, spec FR-026, FR-046, FR-063): to the right where there
 * is room, otherwise to the left, and above or under the place when it is too wide for either side, as the largest
 * font sizes make it; always inside the plot.
 */
class ReadoutPlaceTest {

    /** A plot of 328 by 160 pixels; the readout's place does not depend on the padding. */
    private val plot = PlotTransform().apply { set(328f, 160f, 24f, 16f, 24f, 24f) }

    @Test
    fun aReadoutStandsToTheRightWhereThePlotHasRoomItsMiddleLevelWithThePlace() {
        assertEquals(IntOffset(126, 70), plot.readoutPlace(x = 100f, y = 80f, reach = 26f, width = 120, height = 20))
        // It just fits: its right edge on the plot's.
        assertEquals(IntOffset(208, 70), plot.readoutPlace(x = 182f, y = 80f, reach = 26f, width = 120, height = 20))
    }

    @Test
    fun withoutRoomOnTheRightItStandsToTheLeft() {
        assertEquals(IntOffset(74, 70), plot.readoutPlace(x = 220f, y = 80f, reach = 26f, width = 120, height = 20))
    }

    @Test
    fun besideThePlaceItIsHeldInsideThePlotsHeight() {
        assertEquals(IntOffset(126, 0), plot.readoutPlace(x = 100f, y = 4f, reach = 26f, width = 120, height = 20))
        assertEquals(IntOffset(126, 140), plot.readoutPlace(x = 100f, y = 158f, reach = 26f, width = 120, height = 20))
    }

    /** The largest font sizes: a readout wider than either side of its place. */
    @Test
    fun tooWideForEitherSideItStandsAboveThePlaceInsideThePlotsWidth() {
        // Centred over the place where that lies inside the plot.
        assertEquals(IntOffset(52, 19), plot.readoutPlace(x = 164f, y = 80f, reach = 26f, width = 224, height = 35))
        // Held at the plot's right edge, and at its left.
        assertEquals(IntOffset(104, 19), plot.readoutPlace(x = 240f, y = 80f, reach = 26f, width = 224, height = 35))
        assertEquals(IntOffset(0, 19), plot.readoutPlace(x = 100f, y = 80f, reach = 26f, width = 224, height = 35))
    }

    @Test
    fun tooWideAndWithoutRoomAboveItStandsUnderThePlace() {
        assertEquals(IntOffset(52, 66), plot.readoutPlace(x = 164f, y = 40f, reach = 26f, width = 224, height = 35))
    }

    @Test
    fun widerThanThePlotItStartsAtThePlotsLeftEdge() {
        assertEquals(IntOffset(0, 19), plot.readoutPlace(x = 164f, y = 80f, reach = 26f, width = 400, height = 35))
    }

    @Test
    fun aPlaceThatIsNotANumberIsTheOrigin() {
        assertEquals(IntOffset(0, 0), plot.readoutPlace(x = Float.NaN, y = Float.NaN, reach = 26f, width = 120, height = 20))
    }
}
