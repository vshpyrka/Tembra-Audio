package audio.tembra.core.automation

import audio.tembra.core.automation.AutomationFixture.point
import audio.tembra.core.automation.PointPlacement.Neighbour
import audio.tembra.core.curve.HandleLimit
import audio.tembra.core.project.Beats
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Where a point may rest (feature 015, spec FR-018, FR-026; research R18; contracts/document-and-session.md §8). The
 * toolkit's `HandleLimit.snap` and `HandleLimit.between` are the reference for the cases they can state: the nearest
 * of the grid lines and the neighbours' places, between the neighbours.
 */
class PointPlacementTest {

    private fun place(wanted: Double, earlier: Neighbour?, later: Neighbour?, grid: Double?, gap: Double = grid ?: 0.01): Double =
        PointPlacement.place(Beats(wanted), earlier, later, grid?.let(::Beats), Beats(gap)).value

    private fun at(beats: Double, full: Boolean = false): Neighbour = Neighbour(Beats(beats), full)

    @Test
    fun withSnapOffAPointRestsWhereItIsPut() {
        assertEquals(3.3, place(3.3, earlier = null, later = null, grid = null))
        assertEquals(3.3, place(3.3, at(1.0), at(7.0), grid = null))
        assertEquals(0.0, place(-2.0, earlier = null, later = null, grid = null), "never before the start of the song")
    }

    @Test
    fun withSnapOnAPointRestsOnTheNearestGridLine() {
        assertEquals(3.0, place(3.3, earlier = null, later = null, grid = 1.0))
        assertEquals(4.0, place(3.6, earlier = null, later = null, grid = 1.0))
        assertEquals(3.25, place(3.3, at(1.0), at(7.0), grid = 0.25))
        assertEquals(0.0, place(-0.4, earlier = null, later = null, grid = 1.0))
        assertEquals(8.0, place(6.1, earlier = null, later = null, grid = 4.0))
    }

    @Test
    fun aNeighboursPlaceWinsWhenItIsNearer() {
        // Neighbours placed with Snap off lie between grid lines.
        assertEquals(3.1, place(3.2, at(3.1), at(9.0), grid = 1.0), "the grid line 3 lies before the neighbour")
        assertEquals(4.0, place(3.7, at(3.1), at(9.0), grid = 1.0))
        assertEquals(6.6, place(6.7, at(1.0), at(6.6), grid = 1.0), "the grid line 7 lies after the neighbour")
        assertEquals(6.6, place(6.5, at(1.0), at(6.6), grid = 1.0), "the neighbour at 6.6 is nearer than the line at 6")
        assertEquals(6.0, place(6.2, at(1.0), at(6.6), grid = 1.0))
    }

    @Test
    fun aPointNeverPassesANeighbour() {
        for (grid in listOf(null, 1.0, 0.25)) {
            assertEquals(2.0, place(0.5, at(2.0), at(6.0), grid), "grid $grid")
            assertEquals(6.0, place(9.0, at(2.0), at(6.0), grid), "grid $grid")
            assertEquals(2.5, place(1.0, at(2.5), at(6.5), grid), "grid $grid: it stops at the neighbour's place, on the grid or not")
            assertEquals(6.5, place(8.0, at(2.5), at(6.5), grid), "grid $grid")
        }
    }

    @Test
    fun aPointStopsOneGapShortOfAPlaceTwoPointsShare() {
        assertEquals(3.0, place(1.0, at(2.0, full = true), at(8.0), grid = 1.0), "one grid step after the shared place")
        assertEquals(7.0, place(9.0, at(2.0), at(8.0, full = true), grid = 1.0))
        assertEquals(2.25, place(2.0, at(2.0, full = true), at(8.0), grid = 0.25))
        assertEquals(2.0625, place(2.0, at(2.0, full = true), at(8.0), grid = null, gap = 0.0625), "with Snap off the gap is what the zoom can tell apart")
        assertEquals(7.9375, place(8.5, at(2.0), at(8.0, full = true), grid = null, gap = 0.0625))
        assertEquals(5.0, place(5.2, at(2.0, full = true), at(8.0, full = true), grid = 1.0), "well away from both it rests as usual")
        // A shared place between grid lines: one grid step short of it is between them too (FR-026).
        assertEquals(3.5, place(2.5, at(2.5, full = true), at(8.0), grid = 1.0))
        assertEquals(3.5, place(3.6, at(2.5, full = true), at(8.0), grid = 1.0))
        assertEquals(4.0, place(3.8, at(2.5, full = true), at(8.0), grid = 1.0))
        assertEquals(3.5, place(2.5, at(2.5, full = true), at(3.9), grid = 1.0))
        assertEquals(3.9, place(3.8, at(2.5, full = true), at(3.9), grid = 1.0), "no grid line fits: the nearer of the two stops")
    }

    @Test
    fun betweenTwoSharedPlacesWithoutRoomItRestsHalfWay() {
        assertEquals(2.5, place(2.1, at(2.0, full = true), at(3.0, full = true), grid = 1.0))
        assertEquals(2.5, place(9.0, at(2.0, full = true), at(3.0, full = true), grid = 1.0))
    }

    @Test
    fun thePlaceIsTheToolkitsSnapBetweenTheNeighbours() {
        val grids = listOf(1.0, 0.5, 0.25)
        val neighbours = listOf(0.0 to 16.0, 2.0 to 6.0, 2.25 to 6.75, 3.0 to 3.5, 1.125 to 9.875)
        val position = FloatArray(2)
        for (grid in grids) {
            for ((earlier, later) in neighbours) {
                val lines = generateSequence(0.0) { it + grid }.takeWhile { it <= 20.0 }.filter { it in earlier..later }.map { it.toFloat() }.toList()
                val reference = HandleLimit.snap((lines + earlier.toFloat() + later.toFloat()).toFloatArray(), horizontal = true)
                    .then(HandleLimit.between(earlier.toFloat(), later.toFloat()))
                var wanted = -0.99
                while (wanted <= 18.0) {
                    reference.apply(wanted.toFloat(), 0f, position)
                    assertEquals(position[0].toDouble(), place(wanted, at(earlier), at(later), grid), "wanted $wanted between $earlier and $later on a grid of $grid")
                    // Steps of a little more than a sixteenth from a place off every grid, so that no wanted place is as
                    // near to one line as to the next: there the toolkit takes the earlier and Snap rounds to the even.
                    wanted += 0.0625 + 0.001953125
                }
            }
        }
    }

    @Test
    fun theNeighboursOfARunAreThePointsBesideIt() {
        val points = listOf(point(0.0, 0f), point(2.0, 1f), point(2.0, 2f), point(4.0, 3f), point(6.0, 4f), point(8.0, 5f), point(8.0, 6f))
        assertEquals(at(2.0, full = true) to at(6.0), PointPlacement.neighbours(points, 3))
        assertEquals(at(4.0) to at(8.0, full = true), PointPlacement.neighbours(points, 4))
        assertEquals(null to at(2.0, full = true), PointPlacement.neighbours(points, 0))
        assertEquals(at(8.0) to null, PointPlacement.neighbours(points, 6))
        assertEquals(at(0.0) to at(4.0), PointPlacement.neighbours(points, first = 1, last = 2), "the run's own points do not count")
        assertEquals(at(2.0) to at(4.0), PointPlacement.neighbours(points, 2), "one of two points at a place can move away and back")
        assertEquals(at(2.0, full = true) to at(8.0, full = true), PointPlacement.neighbours(points, first = 3, last = 4))
    }
}
