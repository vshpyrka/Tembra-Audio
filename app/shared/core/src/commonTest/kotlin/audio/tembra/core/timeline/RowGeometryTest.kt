package audio.tembra.core.timeline

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The heights of Timeline's rows added up in one place (feature 015, data-model.md §5; spec FR-017, FR-053): a closed
 * row and a row with an open lane in each of the three layouts, the Master row, and the row a height falls in, which
 * the vertical clip drag and the drop target ask.
 */
class RowGeometryTest {

    @Test
    fun aClosedRowAndAnOpenOneInTheHeaderColumnLayout() {
        val rows = RowGeometry(listOf(RowKind.Track, RowKind.TrackWithLane, RowKind.Track), LaneLayout.Column)
        assertEquals(96f, rows.height(0))
        assertEquals(272f, rows.height(1))
        assertEquals(listOf(0f, 96f, 368f), List(3, rows::top))
        assertEquals(464f, rows.total)
        assertEquals(272f, RowGeometry.laneHeight(LaneLayout.Column), "the lane stands beside the whole column")
    }

    @Test
    fun aClosedRowAndAnOpenOneInTheStripLayout() {
        val rows = RowGeometry(listOf(RowKind.TrackWithLane, RowKind.Track), LaneLayout.Strip)
        assertEquals(56f + 48f + 168f, rows.height(0))
        assertEquals(56f + 88f, rows.height(1))
        assertEquals(272f, rows.top(1))
        assertEquals(416f, rows.total)
        assertEquals(168f, RowGeometry.laneHeight(LaneLayout.Strip))
    }

    @Test
    fun inAShortWindowTheStripTakesTheHeadersPlace() {
        val rows = RowGeometry(listOf(RowKind.Track, RowKind.TrackWithLane), LaneLayout.Short)
        assertEquals(56f + 88f, rows.height(0), "a closed row is as it is today")
        assertEquals(48f + 112f, rows.height(1))
        assertEquals(304f, rows.total)
        assertEquals(112f, RowGeometry.laneHeight(LaneLayout.Short))
    }

    @Test
    fun theMasterRowIsLaidOutAsATracksRowWithAnOpenLane() {
        for (layout in LaneLayout.entries) {
            val rows = RowGeometry(listOf(RowKind.TrackWithLane, RowKind.MasterLane), layout)
            assertEquals(rows.height(0), rows.height(1), "$layout")
            assertEquals(rows.height(0) * 2, rows.total, "$layout")
        }
    }

    @Test
    fun theRowAHeightFallsIn() {
        val rows = RowGeometry(listOf(RowKind.Track, RowKind.TrackWithLane, RowKind.Track), LaneLayout.Strip)
        assertEquals(0, rows.rowAt(0f))
        assertEquals(0, rows.rowAt(143.9f))
        assertEquals(1, rows.rowAt(144f), "a row's top is its own")
        assertEquals(1, rows.rowAt(415.9f))
        assertEquals(2, rows.rowAt(416f))
        assertEquals(2, rows.rowAt(559.9f))
        assertEquals(-1, rows.rowAt(-0.1f), "above the first row")
        assertEquals(-1, rows.rowAt(560f), "the foot of the last row is no row's")
        assertEquals(-1, rows.rowAt(Float.NaN))
    }

    @Test
    fun theNearestRowHoldsAHeightOutsideTheList() {
        val rows = RowGeometry(listOf(RowKind.Track, RowKind.TrackWithLane), LaneLayout.Column)
        assertEquals(0, rows.rowNear(-500f))
        assertEquals(0, rows.rowNear(95f))
        assertEquals(1, rows.rowNear(96f))
        assertEquals(1, rows.rowNear(10_000f))
        assertEquals(-1, RowGeometry(emptyList(), LaneLayout.Column).rowNear(0f), "no rows, no nearest")
    }

    @Test
    fun rowsOfOneHeightCountAsAPitchDoes() {
        // What the vertical clip drag asked before rows had several heights: the rows crossed are the distance over one
        // row's pitch, rounded. From the middle of a row the geometry gives the same count.
        val rows = RowGeometry(List(6) { RowKind.Track }, LaneLayout.Strip)
        val pitch = 144f
        for (origin in 0..5) {
            for (crossed in -5..5) {
                val target = (origin + crossed).coerceIn(0, 5)
                assertEquals(target, rows.rowNear(rows.top(origin) + pitch / 2 + crossed * pitch), "from $origin by $crossed")
            }
        }
    }

    @Test
    fun anEmptyListHasNoHeight() {
        val rows = RowGeometry(emptyList(), LaneLayout.Strip)
        assertEquals(0, rows.size)
        assertEquals(0f, rows.total)
        assertEquals(-1, rows.rowAt(0f))
    }
}
