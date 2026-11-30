package audio.tembra.core.curve

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Moving a point or a handle under the limits a caller states, and moving a point that lies on the curve so that the
 * curve passes under the finger (spec FR-040 i; contracts/curve-toolkit.md §A).
 */
class CurveMouldTest {

    private val point = FloatArray(2)

    private fun builderOf(curve: Curve): MutableCurve = MutableCurve().apply { set(curve) }

    /** Every point of [actual] but those in [moved] is where [before] has it. */
    private fun assertOnlyMoved(before: Curve, actual: MutableCurve, moved: Set<Int>) {
        assertEquals(before.pointCount, actual.pointCount)
        assertEquals(before.segmentCount, actual.segmentCount)
        for (index in 0 until before.pointCount) {
            if (index in moved) continue
            assertEquals(before.x(index), actual.x(index), "x of point $index")
            assertEquals(before.y(index), actual.y(index), "y of point $index")
        }
    }

    @Test
    fun aPointOrAHandleMovesToThePositionGiven() {
        val mixed = CurveFixtures.mixed()
        val builder = builderOf(mixed)

        builder.movePoint(3, 0.5f, -0.25f)
        assertEquals(0.5f, builder.x(3))
        assertEquals(-0.25f, builder.y(3))
        assertOnlyMoved(mixed, builder, setOf(3))

        builder.movePoint(0, -1f, 2f)
        assertEquals(-1f, builder.x(0))
        assertEquals(2f, builder.y(0))
        assertOnlyMoved(mixed, builder, setOf(0, 3))
    }

    @Test
    fun aPointMovesOnlyAsFarAsItsLimitsAllow() {
        val knee = CurveFixtures.knee()
        val builder = builderOf(knee)
        // The knee's end point (0.6, 0.55) between its neighbours' positions, inside the unit square.
        val limit = HandleLimit.between(builder.x(2), builder.x(4)).then(HandleLimit.box(0f, 0f, 1f, 1f))

        builder.movePoint(3, 0.2f, 1.7f, limit)
        assertEquals(0.5f, builder.x(3))
        assertEquals(1f, builder.y(3))
        assertTrue(builder.isLeftToRight, "the limit keeps the order from left to right")

        builder.movePoint(3, 7f, -3f, limit)
        assertEquals(1f, builder.x(3))
        assertEquals(0f, builder.y(3))
        assertTrue(builder.isLeftToRight)

        builder.movePoint(3, 0.7f, 0.6f, limit)
        assertEquals(0.7f, builder.x(3))
        assertEquals(0.6f, builder.y(3))
        assertOnlyMoved(knee, builder, setOf(3))
    }

    @Test
    fun aHandleMovesAlongOneAxisOrSnapsToGivenValues() {
        val builder = builderOf(CurveFixtures.cubic())

        builder.movePoint(1, 0.4f, 0.9f, HandleLimit.axis(horizontal = true, at = 1f))
        assertEquals(0.4f, builder.x(1))
        assertEquals(1f, builder.y(1))

        builder.movePoint(2, 0.4f, 0.3f, HandleLimit.snap(floatArrayOf(0f, 0.5f, 1f), horizontal = false))
        assertEquals(0.4f, builder.x(2))
        assertEquals(0.5f, builder.y(2))
    }

    @Test
    fun aPointTheCurveLacksIsRefused() {
        val builder = builderOf(CurveFixtures.cubic())

        assertFailsWith<IndexOutOfBoundsException> { builder.movePoint(4, 0f, 0f) }
        assertFailsWith<IndexOutOfBoundsException> { builder.movePoint(-1, 0f, 0f) }
    }

    @Test
    fun mouldingAQuadraticPutsItThroughTheTarget() {
        val quad = CurveFixtures.quad()
        val builder = builderOf(quad)

        assertTrue(builder.mould(0, 0.3f, 0.4f, 0.8f))

        builder.toCurve().pointAt(0, 0.3f, point)
        assertEquals(0.4f, point[0], 1e-5f)
        assertEquals(0.8f, point[1], 1e-5f)
        assertEquals(0.73809524f, builder.x(1), 1e-4f)
        assertEquals(1.9047619f, builder.y(1), 1e-4f)
        assertOnlyMoved(quad, builder, setOf(1))
    }

    @Test
    fun mouldingACubicPutsItThroughTheTargetAndShiftsBothHandlesAlike() {
        val cubic = CurveFixtures.cubic()
        val builder = builderOf(cubic)

        assertTrue(builder.mould(0, 0.25f, 0.3f, 0.6f))

        builder.toCurve().pointAt(0, 0.25f, point)
        assertEquals(0.3f, point[0], 1e-5f)
        assertEquals(0.6f, point[1], 1e-5f)
        assertEquals(0.38055557f, builder.x(1), 1e-4f)
        assertEquals(1.4277778f, builder.y(1), 1e-4f)
        assertEquals(0.88055557f, builder.x(2), 1e-4f)
        assertEquals(-0.07222222f, builder.y(2), 1e-4f)
        assertEquals(builder.x(1) - cubic.x(1), builder.x(2) - cubic.x(2), 1e-5f)
        assertEquals(builder.y(1) - cubic.y(1), builder.y(2) - cubic.y(2), 1e-5f)
        assertOnlyMoved(cubic, builder, setOf(1, 2))
    }

    @Test
    fun aCurveMouldedAnywherePassesThroughTheTarget() {
        val random = Random(909)
        repeat(200) {
            val curve = CurveFixtures.random(random, segments = 1 + random.nextInt(4))
            val builder = builderOf(curve)
            val segment = random.nextInt(curve.segmentCount)
            val t = 0.1f + 0.8f * random.nextFloat()
            val x = random.nextFloat()
            val y = random.nextFloat()

            val moulded = builder.mould(segment, t, x, y)

            assertEquals(curve.kind(segment) != SegmentKind.Line, moulded)
            if (moulded) {
                builder.toCurve().pointAt(segment, t, point)
                assertEquals(x, point[0], 1e-4f, "x at $t of segment $segment of $curve")
                assertEquals(y, point[1], 1e-4f, "y at $t of segment $segment of $curve")
            }
            val handles = (curve.startPoint(segment) + 1 until curve.endPoint(segment)).toSet()
            assertOnlyMoved(curve, builder, if (moulded) handles else emptySet())
        }
    }

    @Test
    fun mouldingFrameAfterFrameFollowsTheFinger() {
        val builder = builderOf(CurveFixtures.mixed())
        val direct = builderOf(CurveFixtures.mixed())
        val path = listOf(0.4f to 0.5f, 0.42f to 0.55f, 0.47f to 0.7f, 0.5f to 0.9f)

        for ((x, y) in path) {
            assertTrue(builder.mould(1, 0.4f, x, y))
            builder.toCurve().pointAt(1, 0.4f, point)
            assertEquals(x, point[0], 1e-5f)
            assertEquals(y, point[1], 1e-5f)
        }

        // The drag ends on the curve one move straight to its last position gives.
        direct.mould(1, 0.4f, 0.5f, 0.9f)
        for (index in 0 until direct.pointCount) {
            assertEquals(direct.x(index), builder.x(index), 1e-5f)
            assertEquals(direct.y(index), builder.y(index), 1e-5f)
        }
    }

    @Test
    fun aStraightSegmentOrAnEndOfASegmentCannotBeMoulded() {
        val mixed = CurveFixtures.mixed()
        val builder = builderOf(mixed)

        assertFalse(builder.mould(0, 0.5f, 0.9f, 0.9f), "a straight segment has no handle")
        for (t in floatArrayOf(0f, 1f, -0.5f, 1.5f)) {
            assertFalse(builder.mould(1, t, 0.9f, 0.9f), "the end of a segment is a point, moved as one: $t")
            assertFalse(builder.mould(2, t, 0.9f, 0.9f))
        }
        assertEquals(mixed, builder.toCurve())
    }

    @Test
    fun aSegmentTheCurveLacksIsRefused() {
        val builder = builderOf(CurveFixtures.mixed())

        assertFailsWith<IndexOutOfBoundsException> { builder.mould(3, 0.5f, 0f, 0f) }
        assertFailsWith<IndexOutOfBoundsException> { builder.mould(-1, 0.5f, 0f, 0f) }
    }
}
