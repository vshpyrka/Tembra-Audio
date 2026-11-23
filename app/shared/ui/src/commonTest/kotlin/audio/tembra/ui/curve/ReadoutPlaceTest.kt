package audio.tembra.ui.curve

import androidx.compose.ui.unit.IntOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Where a readout stands by a place of a plot (feature 013, spec FR-026, FR-046, FR-063, SC-010): above the place, or
 * under it, or to its right, or to its left, the first of these that lies inside the plot and over neither its own
 * place nor another handle of the plot; and where every one of them covers something, the one that covers least.
 */
class ReadoutPlaceTest {

    /** A plot of 328 by 160 pixels, whose unit square is the whole of it: a unit position times the size is its pixel. */
    private val plot = PlotTransform().apply { set(WIDTH, HEIGHT) }

    /** Handles at the given pixels of the plot. */
    private fun handles(vararg at: Pair<Float, Float>): HandlePlaces = object : HandlePlaces {
        override val count: Int = at.size

        override fun x(index: Int): Float = at[index].first / WIDTH

        override fun y(index: Int): Float = 1f - at[index].second / HEIGHT
    }

    private fun place(x: Float, y: Float, width: Int = 120, height: Int = 20, others: HandlePlaces = HandlePlaces.None): IntOffset =
        plot.readoutPlace(x = x, y = y, reach = REACH, width = width, height = height, others = others, box = BOX)

    /** Whether a readout of [width] by [height] at [place] lies over the box of a handle at ([x], [y]). */
    private fun covers(place: IntOffset, width: Int, height: Int, x: Float, y: Float): Boolean =
        place.x < x + BOX / 2 && place.x + width > x - BOX / 2 && place.y < y + BOX / 2 && place.y + height > y - BOX / 2

    @Test
    fun aReadoutStandsAboveItsPlaceCentredOnItAndItsReachAway() {
        assertEquals(IntOffset(40, 34), place(x = 100f, y = 80f))
        assertEquals(IntOffset(104, 74), place(x = 164f, y = 120f))
    }

    @Test
    fun aboveItsPlaceItIsHeldInsideThePlotsWidth() {
        assertEquals(IntOffset(0, 34), place(x = 30f, y = 80f))
        assertEquals(IntOffset(208, 34), place(x = 310f, y = 80f))
        // Wider than the plot, it starts at the plot's left edge.
        assertEquals(IntOffset(0, 34), place(x = 164f, y = 80f, width = 400))
    }

    @Test
    fun withoutRoomAboveItStandsUnderItsPlace() {
        // 30 pixels under the plot's top edge: above, it would have to lie on its own place.
        assertEquals(IntOffset(104, 56), place(x = 164f, y = 30f))
        assertEquals(IntOffset(0, 56), place(x = 30f, y = 30f))
    }

    @Test
    fun withoutRoomAboveOrUnderItStandsBesideItsPlaceItsMiddleLevelWithIt() {
        // A readout 120 pixels tall has no room above or under a place in the middle of a plot 160 tall.
        assertEquals(IntOffset(126, 20), place(x = 100f, y = 80f, width = 120, height = 120))
        // No room on the right either: to the left.
        assertEquals(IntOffset(74, 20), place(x = 220f, y = 80f, width = 120, height = 120))
    }

    /** Spec SC-010: the screenshots' case. Four nodes level with one another: the readout stands over the row, never on a neighbour. */
    @Test
    fun amongHandlesLevelWithItItStandsAboveTheRow() {
        val row = listOf(89f, 145f, 220f, 267f)
        for (own in row.indices) {
            val others = handles(*row.filterIndexed { index, _ -> index != own }.map { it to 76f }.toTypedArray())
            for (width in listOf(106, 196)) {
                val at = place(x = row[own], y = 76f, width = width, height = 35, others = others)
                assertEquals(76 - REACH.toInt() - 35, at.y, "the readout of node ${own + 1}, $width wide, is not above the row")
                assertTrue(at.x >= 0 && at.x + width <= WIDTH.toInt(), "the readout of node ${own + 1} leaves the plot: $at")
                for (other in row.indices) if (other != own) assertTrue(!covers(at, width, 35, row[other], 76f), "the readout of node ${own + 1} at $at lies over node ${other + 1}")
            }
        }
    }

    @Test
    fun aHandleAboveItsPlaceSendsItUnderAndOneUnderItToTheSide() {
        // Another handle right where the readout would stand above.
        val above = handles(100f to 40f)
        assertEquals(IntOffset(40, 106), place(x = 100f, y = 80f, others = above))
        // Handles above and under: to the right; a third one there: to the left.
        val aboveAndUnder = handles(100f to 40f, 100f to 120f)
        assertEquals(IntOffset(126, 70), place(x = 100f, y = 80f, others = aboveAndUnder))
        val allButTheLeft = handles(160f to 40f, 160f to 120f, 200f to 80f)
        assertEquals(IntOffset(14, 70), place(x = 160f, y = 80f, others = allButTheLeft))
    }

    @Test
    fun whereEveryPlaceCoversSomethingItTakesTheOneThatCoversLeast() {
        // Handles above, under, right and left; the one above only just reaches into the readout's place.
        val around = handles(205f to 44f, 164f to 120f, 230f to 80f, 98f to 80f)
        val at = place(x = 164f, y = 80f, width = 60, height = 20, others = around)
        assertEquals(IntOffset(134, 34), at, "the place above covers a corner of one handle, every other place more")
        // A plot too crowded and a readout too large for any place: it still lies inside the plot.
        val crowd = handles(40f to 40f, 120f to 40f, 200f to 40f, 280f to 40f, 40f to 120f, 120f to 120f, 200f to 120f, 280f to 120f)
        val large = place(x = 164f, y = 80f, width = 300, height = 100, others = crowd)
        assertTrue(large.x >= 0 && large.x + 300 <= WIDTH.toInt() && large.y >= 0 && large.y + 100 <= HEIGHT.toInt(), "the readout leaves the plot: $large")
    }

    @Test
    fun aPlaceThatIsNotANumberIsTheOrigin() {
        assertEquals(IntOffset(0, 0), place(x = Float.NaN, y = Float.NaN))
    }

    private companion object {
        const val WIDTH = 328f
        const val HEIGHT = 160f

        /** A handle's 44 pixel box, and a readout's distance from its place: half the box and a gap of four. */
        const val BOX = 44f
        const val REACH = 26f
    }
}
