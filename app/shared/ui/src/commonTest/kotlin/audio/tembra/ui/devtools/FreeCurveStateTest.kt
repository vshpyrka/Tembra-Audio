package audio.tembra.ui.devtools

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.SegmentKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The free curve of the curve gallery, without a screen (feature 013, contracts/curve-toolkit.md §C; T133; spec User
 * Story 7, FR-040, FR-042): what a move of a point, of a handle and of the curve itself does to it, where a touch finds
 * its nearest point, and its straight pieces at a tolerance. The plot is a phone's: 328 by 280 dp at three pixels a
 * dp, its unit square 28 dp in from every edge, so 272 by 224 dp.
 */
class FreeCurveStateTest {

    private val state = FreeCurveState().apply { place(width = WIDTH * DENSITY, height = HEIGHT * DENSITY, padding = PADDING * DENSITY, density = DENSITY) }

    private fun assertNear(expected: Float, actual: Float, tolerance: Float, what: String) {
        assertTrue(abs(expected - actual) <= tolerance, "$what: $actual is not $expected within $tolerance")
    }

    /** Every join of [curve] is smooth: its two handles are mirror images through it. */
    private fun assertJoinsSmooth(curve: Curve, what: String) {
        for (join in 1 until curve.segmentCount) {
            val at = curve.startPoint(join)
            assertNear(2f * curve.x(at) - curve.x(at - 1), curve.x(at + 1), EXACT, "$what: the handles of join $join across")
            assertNear(2f * curve.y(at) - curve.y(at - 1), curve.y(at + 1), EXACT, "$what: the handles of join $join up")
        }
    }

    private fun assertInsideTheSquare(curve: Curve, what: String) {
        for (point in 0 until curve.pointCount) {
            assertTrue(curve.x(point) in -EXACT..1f + EXACT && curve.y(point) in -EXACT..1f + EXACT, "$what: point $point left the square, ${curve.x(point)}, ${curve.y(point)}")
        }
    }

    /** The pixel of the plot the unit position ([x], [y]) lies at. */
    private fun pixelOf(x: Float, y: Float): Offset = Offset(state.transform.pixelX(x), state.transform.pixelY(y))

    /** How far, in dp, the unit position ([x], [y]) is from [curve], from 400 points of each segment. */
    private fun distanceDp(curve: Curve, x: Float, y: Float): Float {
        var nearest = Float.MAX_VALUE
        for (segment in 0 until curve.segmentCount) {
            for (step in 0..400) {
                val point = curve.pointAt(segment, step / 400f)
                nearest = minOf(nearest, hypot((point.x - x) * SQUARE_WIDTH, (point.y - y) * SQUARE_HEIGHT))
            }
        }
        return nearest
    }

    @Test
    fun startsAsThreeSmoothCubicSegmentsInsideTheSquare() {
        val curve = state.curve()
        assertEquals(3, curve.segmentCount)
        for (segment in 0 until curve.segmentCount) assertEquals(SegmentKind.Cubic, curve.kind(segment))
        assertEquals(10, state.pointCount)
        assertEquals(listOf(0, 3, 6, 9), (0 until state.pointCount).filter { state.isAnchor(it) })
        assertJoinsSmooth(curve, "at first")
        assertInsideTheSquare(curve, "at first")
        for (point in 0 until state.pointCount) {
            assertEquals(Offset(curve.x(point), curve.y(point)), state.position(point))
            assertEquals(CurveGalleryCopy.position(curve.x(point), curve.y(point)), state.readout(point))
        }
        // No two handles' 44 dp boxes overlap on a phone.
        for (one in 0 until state.pointCount) {
            for (other in one + 1 until state.pointCount) {
                val apart = hypot((curve.x(one) - curve.x(other)) * SQUARE_WIDTH, (curve.y(one) - curve.y(other)) * SQUARE_HEIGHT)
                assertTrue(apart >= 44f, "the points $one and $other are $apart dp apart")
            }
        }
    }

    @Test
    fun aMovedPointTakesItsHandlesAlongAndEveryJoinStaysSmooth() {
        val before = state.curve()
        state.movePoint(3, 0.45f, 0.7f)
        val after = state.curve()
        assertEquals(0.45f, after.x(3))
        assertEquals(0.7f, after.y(3))
        for (handle in listOf(2, 4)) {
            assertNear(before.x(handle) + 0.45f - before.x(3), after.x(handle), EXACT, "the handle $handle across")
            assertNear(before.y(handle) + 0.7f - before.y(3), after.y(handle), EXACT, "the handle $handle up")
        }
        assertJoinsSmooth(after, "after a point moved")
        for (other in listOf(0, 1, 5, 6, 7, 8, 9)) {
            assertEquals(before.x(other), after.x(other), "point $other across")
            assertEquals(before.y(other), after.y(other), "point $other up")
        }
        // The first point has one handle, which goes with it.
        state.movePoint(0, 0.1f, 0.3f)
        val moved = state.curve()
        assertEquals(0.1f, moved.x(0))
        assertEquals(0.3f, moved.y(0))
        assertNear(after.x(1) + 0.1f - after.x(0), moved.x(1), EXACT, "the first point's handle across")
        assertNear(after.y(1) + 0.3f - after.y(0), moved.y(1), EXACT, "the first point's handle up")
        for (other in 2 until state.pointCount) assertEquals(after.pointOf(other), moved.pointOf(other), "point $other")
    }

    @Test
    fun aPointStopsWhereItOrOneOfItsHandlesWouldLeaveTheSquare() {
        val before = state.curve()
        // The join's handles lie level with it, 0.17 to either side.
        state.movePoint(3, -1f, 2f)
        val corner = state.curve()
        assertInsideTheSquare(corner, "a point dragged far up and to the left")
        assertNear(0f, corner.x(2), EXACT, "the handle before the point, at the left edge")
        assertNear(before.x(3) - before.x(2), corner.x(3), EXACT, "the point, its handle's length in from the left edge")
        assertNear(1f, corner.y(3), EXACT, "the point, at the top edge")
        assertJoinsSmooth(corner, "at the edge")
        state.movePoint(9, 3f, -3f)
        val last = state.curve()
        assertInsideTheSquare(last, "the last point dragged far down and to the right")
        assertNear(1f, last.x(9), EXACT, "the last point, at the right edge")
        // Its handle lies 0.33 below it: the point stops that far above the bottom edge.
        assertNear(0f, last.y(8), EXACT, "the last point's handle, at the bottom edge")
        assertNear(before.y(9) - before.y(8), last.y(9), EXACT, "the last point, its handle's length above the bottom edge")
    }

    @Test
    fun aMovedHandleIsMirroredThroughItsJoinAndBendsOnlyTheSegmentsBesideIt() {
        val before = state.curve()
        // The handle the curve arrives at the first join by.
        state.movePoint(2, 0.25f, 0.9f)
        val arriving = state.curve()
        assertEquals(0.25f, arriving.x(2))
        assertEquals(0.9f, arriving.y(2))
        assertNear(2f * before.x(3) - 0.25f, arriving.x(4), EXACT, "the handle across the join, across")
        assertNear(2f * before.y(3) - 0.9f, arriving.y(4), EXACT, "the handle across the join, up")
        assertJoinsSmooth(arriving, "after the arriving handle moved")
        for (other in listOf(0, 1, 3, 5, 6, 7, 8, 9)) assertEquals(before.pointOf(other), arriving.pointOf(other), "point $other")
        for (step in 0..8) assertEquals(before.pointAt(2, step / 8f), arriving.pointAt(2, step / 8f), "the far segment at ${step / 8f}")
        assertNotEquals(before.pointAt(0, 0.5f), arriving.pointAt(0, 0.5f), "the segment before the join did not bend")
        assertNotEquals(before.pointAt(1, 0.5f), arriving.pointAt(1, 0.5f), "the segment after the join did not bend")
        // The handle the curve leaves the second join by.
        state.movePoint(7, 0.7f, 0.05f)
        val leaving = state.curve()
        assertEquals(0.7f, leaving.x(7))
        assertEquals(0.05f, leaving.y(7))
        assertNear(2f * arriving.x(6) - 0.7f, leaving.x(5), EXACT, "the handle across the second join, across")
        assertNear(2f * arriving.y(6) - 0.05f, leaving.y(5), EXACT, "the handle across the second join, up")
        assertJoinsSmooth(leaving, "after the leaving handle moved")
        for (step in 0..8) assertEquals(arriving.pointAt(0, step / 8f), leaving.pointAt(0, step / 8f), "the far segment at ${step / 8f}")
    }

    @Test
    fun aHandleStopsWhereItsMirrorImageWouldLeaveTheSquare() {
        val before = state.curve()
        // The first join stands at 0.8 of the height: a handle 0.6 or lower would put its mirror image above the top edge.
        state.movePoint(2, 0.2f, 0.1f)
        val curve = state.curve()
        assertInsideTheSquare(curve, "a join's handle dragged far down")
        assertNear(2f * before.y(3) - 1f, curve.y(2), EXACT, "the handle, as far down as its mirror image has room")
        assertNear(1f, curve.y(4), EXACT, "its mirror image, at the top edge")
        assertJoinsSmooth(curve, "with a handle at its limit")
    }

    @Test
    fun anEndPointsHandleBendsOnlyItsOwnSegment() {
        val before = state.curve()
        state.movePoint(1, 0.2f, 0.4f)
        val after = state.curve()
        assertEquals(0.2f, after.x(1))
        assertEquals(0.4f, after.y(1))
        for (other in (0 until state.pointCount).filter { it != 1 }) assertEquals(before.pointOf(other), after.pointOf(other), "point $other")
        // Far outside it is held at the square's edge.
        state.movePoint(1, -4f, 9f)
        assertEquals(Offset(0f, 1f), state.position(1))
    }

    @Test
    fun stepsPagesAndHomeMoveAPoint() {
        val start = state.position(6)
        val handle = state.position(5)
        val mirror = state.position(7)
        state.stepPoint(6, 1, 0)
        assertNear(start.x + FreeCurveState.STEP, state.position(6).x, EXACT, "one step to the right")
        state.stepPoint(6, 0, -2)
        assertNear(start.y - 2 * FreeCurveState.STEP, state.position(6).y, EXACT, "two steps down")
        state.pagePoint(6, 1)
        assertNear(start.y - 2 * FreeCurveState.STEP + FreeCurveState.PAGE, state.position(6).y, EXACT, "a page up")
        assertJoinsSmooth(state.curve(), "after steps and a page")
        state.homePoint(6)
        assertEquals(start, state.position(6))
        // A handle goes home too, and takes its mirror image with it.
        state.stepPoint(5, -3, 3)
        assertNear(handle.x - 3 * FreeCurveState.STEP, state.position(5).x, EXACT, "the handle, three steps to the left")
        assertNear(mirror.x + 3 * FreeCurveState.STEP, state.position(7).x, EXACT, "its mirror image, three steps to the right")
        assertNear(mirror.y - 3 * FreeCurveState.STEP, state.position(7).y, EXACT, "its mirror image, three steps down")
        state.homePoint(5)
        assertEquals(handle, state.position(5))
        assertNear(mirror.x, state.position(7).x, EXACT, "the mirror image, home across")
        assertNear(mirror.y, state.position(7).y, EXACT, "the mirror image, home up")
    }

    @Test
    fun theHeldPointsReadoutFollowsItAndEveryReadoutIsRightOnceItSettles() {
        val beside = state.readout(4)
        state.movePoint(3, 0.5f, 0.6f)
        assertEquals(CurveGalleryCopy.position(0.5f, 0.6f), state.readout(3))
        assertEquals("0.50 · 0.60", state.readout(3))
        // The handles beside it moved with it; their readouts follow when the finger lifts.
        assertEquals(beside, state.readout(4))
        state.settle()
        val curve = state.curve()
        for (point in 0 until state.pointCount) assertEquals(CurveGalleryCopy.position(curve.x(point), curve.y(point)), state.readout(point), "the readout of point $point")
        assertNotEquals(beside, state.readout(4))
    }

    @Test
    fun aTouchWithinTwentyTwoDpMarksTheNearestPointAndAFartherOneMarksNothing() {
        assertEquals(22f, FreeCurveState.REACH_DP)
        assertFalse(state.touched)
        assertTrue(state.distance.isNaN())
        assertFalse(state.mark.isSpecified)
        val curve = state.curve()
        val on = curve.pointAt(1, 0.5f)
        // Beside the middle of the curve, where it runs steeply: 12 dp to its right.
        val near = Offset(on.x + 12f / SQUARE_WIDTH, on.y)
        val pixel = pixelOf(near.x, near.y)
        assertTrue(state.touchDown(pixel.x, pixel.y))
        assertTrue(state.touched)
        assertNear(distanceDp(curve, near.x, near.y), state.distance, 0.3f, "the distance to the nearest point")
        assertTrue(state.distance > 8f && state.distance <= 12f, "a touch 12 dp beside a steep stretch is ${state.distance} dp from it")
        assertNear(0f, distanceDp(curve, state.mark.x, state.mark.y), 0.3f, "the marked point lies on the curve")
        assertNear(state.distance, hypot((state.mark.x - near.x) * SQUARE_WIDTH, (state.mark.y - near.y) * SQUARE_HEIGHT), 0.01f, "the distance is the touch's to the marked point")
        assertNear(near.x, state.touch.x, EXACT, "the touch across")
        assertNear(near.y, state.touch.y, EXACT, "the touch up")
        // Far from every part of the curve.
        val far = pixelOf(0.25f, 0.3f)
        assertTrue(distanceDp(curve, 0.25f, 0.3f) > 30f)
        assertFalse(state.touchDown(far.x, far.y))
        assertTrue(state.touched)
        assertTrue(state.distance.isNaN())
        assertFalse(state.mark.isSpecified)
        assertEquals(curve, state.curve(), "a touch changed the curve")
    }

    @Test
    fun theReachIsAFingersWidthInDpOnTheScreenWhateverThePlotsShape() {
        val curve = state.curve()
        val on = curve.pointAt(1, 0.5f)
        var inside = 0
        var outside = 0
        // A ring of touches around a point of the curve: each is marked exactly when it lies within 22 dp of the curve.
        for (step in 0 until 72) {
            val angle = step * (2.0 * PI / 72)
            for (radius in listOf(15f, 21f, 23f, 30f)) {
                val x = on.x + radius * cos(angle).toFloat() / SQUARE_WIDTH
                val y = on.y + radius * sin(angle).toFloat() / SQUARE_HEIGHT
                val truth = distanceDp(curve, x, y)
                if (abs(truth - FreeCurveState.REACH_DP) < 0.5f) continue
                val pixel = pixelOf(x, y)
                assertEquals(truth <= FreeCurveState.REACH_DP, state.touchDown(pixel.x, pixel.y), "a touch $truth dp from the curve")
                if (truth <= FreeCurveState.REACH_DP) inside++ else outside++
            }
        }
        assertTrue(inside > 50 && outside > 20, "the ring did not try both sides of the reach: $inside inside, $outside outside")
    }

    @Test
    fun theHeldCurveIsMouldedUnderTheFingerAndItsJoinsStaySmooth() {
        val before = state.curve()
        val on = before.pointAt(1, 0.5f)
        val from = pixelOf(on.x, on.y)
        assertTrue(state.touchDown(from.x, from.y))
        assertNear(0f, state.distance, 0.3f, "a touch on the curve")
        val to = Offset(on.x - 0.08f, on.y + 0.04f)
        val pixel = pixelOf(to.x, to.y)
        state.mould(pixel.x, pixel.y)
        val after = state.curve()
        assertNear(0f, distanceDp(after, to.x, to.y), 0.3f, "the curve passes under the finger")
        assertTrue(distanceDp(before, to.x, to.y) > 12f, "the finger did not leave the curve as it was")
        assertNear(0f, state.distance, 0.3f, "the held point is under the finger")
        assertNear(to.x, state.mark.x, 0.002f, "the held point across")
        assertNear(to.y, state.mark.y, 0.002f, "the held point up")
        for (anchor in listOf(0, 3, 6, 9)) assertEquals(before.pointOf(anchor), after.pointOf(anchor), "point $anchor")
        assertJoinsSmooth(after, "after the curve was moulded")
        assertInsideTheSquare(after, "after the curve was moulded")
        // A finger that would carry a handle out of the square is not followed: the curve stays inside and smooth.
        val out = pixelOf(1f, 1f)
        state.mould(out.x, out.y)
        assertInsideTheSquare(state.curve(), "a finger in the square's corner")
        assertJoinsSmooth(state.curve(), "a finger in the square's corner")
        assertTrue(state.distance > 22f, "the finger is ${state.distance} dp from the point it holds")
    }

    @Test
    fun aMovedPointTakesTheMarkAwayWithTheCurveItWasOn() {
        val on = state.curve().pointAt(1, 0.5f)
        val pixel = pixelOf(on.x + 6f / SQUARE_WIDTH, on.y)
        assertTrue(state.touchDown(pixel.x, pixel.y))
        assertTrue(state.mark.isSpecified)
        // The marked point belonged to the curve as it was: a point that moves leaves no ring beside the new curve.
        state.movePoint(4, 0.6f, 0.9f)
        assertFalse(state.mark.isSpecified)
        assertTrue(state.distance.isNaN())
        assertFalse(state.touched, "the line under the plot still speaks of the last touch")
        val moved = state.curve()
        state.mould(pixel.x + 60f, pixel.y)
        assertEquals(moved, state.curve(), "a finger that holds no point moulded the curve")
        // The tolerance leaves the curve alone, and so the mark.
        val there = moved.pointAt(2, 0.5f)
        val again = pixelOf(there.x, there.y)
        assertTrue(state.touchDown(again.x, again.y))
        state.flattenWithin(6f)
        assertTrue(state.mark.isSpecified)
        assertTrue(state.touched)
    }

    @Test
    fun nothingIsMouldedWithoutAHeldPoint() {
        val before = state.curve()
        val far = pixelOf(0.25f, 0.3f)
        assertFalse(state.touchDown(far.x, far.y))
        val to = pixelOf(0.5f, 0.5f)
        state.mould(to.x, to.y)
        assertEquals(before, state.curve())
    }

    @Test
    fun fewerStraightPiecesAtAWiderToleranceAndNoneLeavesTheCurveByMore() {
        assertEquals(FreeCurveState.DEFAULT_TOLERANCE_DP, state.tolerance)
        val curve = state.curve()
        var last = Int.MAX_VALUE
        for (tolerance in listOf(0.25f, 1f, 4f, 12f)) {
            state.flattenWithin(tolerance)
            assertEquals(tolerance, state.tolerance)
            val count = state.pieceCount
            assertTrue(count < last, "a tolerance of $tolerance dp gave $count pieces after $last")
            assertTrue(count >= curve.segmentCount)
            last = count
            assertNear(curve.x(0), state.pieceEnd(0).x, EXACT, "the first piece starts at the curve's start, across")
            assertNear(curve.y(0), state.pieceEnd(0).y, EXACT, "the first piece starts at the curve's start, up")
            assertNear(curve.x(9), state.pieceEnd(count).x, EXACT, "the last piece ends at the curve's end, across")
            assertNear(curve.y(9), state.pieceEnd(count).y, EXACT, "the last piece ends at the curve's end, up")
            for (piece in 1..count) {
                val from = state.pieceEnd(piece - 1)
                val to = state.pieceEnd(piece)
                assertNear(0f, distanceDp(curve, to.x, to.y), 0.3f, "the end of piece $piece at $tolerance dp")
                for (step in 1..3) {
                    val x = from.x + (to.x - from.x) * step / 4f
                    val y = from.y + (to.y - from.y) * step / 4f
                    assertTrue(distanceDp(curve, x, y) <= tolerance + 0.3f, "piece $piece leaves the curve by ${distanceDp(curve, x, y)} dp at a tolerance of $tolerance")
                }
            }
        }
        // The slider's ends hold a tolerance outside them.
        state.flattenWithin(100f)
        assertEquals(FreeCurveState.ToleranceRange.endInclusive, state.tolerance)
        state.flattenWithin(0f)
        assertEquals(FreeCurveState.ToleranceRange.start, state.tolerance)
        assertEquals(curve, state.curve(), "the tolerance changed the curve")
    }

    @Test
    fun theBoundingBoxHoldsTheCurveAndTouchesIt() {
        state.movePoint(4, 0.6f, 0.95f)
        val curve = state.curve()
        var left = 1f
        var right = 0f
        var low = 1f
        var high = 0f
        for (segment in 0 until curve.segmentCount) {
            for (step in 0..400) {
                val point = curve.pointAt(segment, step / 400f)
                left = minOf(left, point.x)
                right = maxOf(right, point.x)
                low = minOf(low, point.y)
                high = maxOf(high, point.y)
            }
        }
        assertNear(left, state.boxLeft, 0.001f, "the box's left side")
        assertNear(right, state.boxRight, 0.001f, "the box's right side")
        assertNear(low, state.boxLow, 0.001f, "the box's lower side")
        assertNear(high, state.boxHigh, 0.001f, "the box's upper side")
        // The curve swings past its points: the box is the curve's, not its handles'.
        assertTrue(state.boxHigh < curve.y(4), "the box reaches the handle above the curve")
    }

    @Test
    fun beforeThePlotHasASizeNothingIsMeasuredAndNothingFails() {
        val fresh = FreeCurveState()
        assertEquals(0, fresh.pieceCount)
        assertFalse(fresh.isMeasured)
        assertFalse(fresh.touchDown(10f, 10f))
        fresh.mould(20f, 20f)
        fresh.movePoint(3, 0.4f, 0.7f)
        fresh.flattenWithin(4f)
        assertEquals(0, fresh.pieceCount)
        fresh.place(width = WIDTH, height = HEIGHT, padding = PADDING, density = 1f)
        assertTrue(fresh.isMeasured)
        assertTrue(fresh.pieceCount >= 3)
        assertEquals(Offset(0.4f, 0.7f), fresh.position(3))
    }

    private fun Curve.pointOf(point: Int): Offset = Offset(x(point), y(point))

    private companion object {
        const val DENSITY = 3f
        const val WIDTH = 328f
        const val HEIGHT = 280f
        const val PADDING = 28f
        const val SQUARE_WIDTH = WIDTH - 2 * PADDING
        const val SQUARE_HEIGHT = HEIGHT - 2 * PADDING

        /** Two positions that differ by a float's rounding. */
        const val EXACT = 1e-5f
    }
}
