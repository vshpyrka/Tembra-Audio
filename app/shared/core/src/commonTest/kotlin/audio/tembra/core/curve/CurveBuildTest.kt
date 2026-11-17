package audio.tembra.core.curve

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Building a curve from straight, quadratic and cubic segments, the immutable curve it gives and its joins
 * (spec FR-040 a; contracts/curve-toolkit.md §A).
 */
class CurveBuildTest {

    private fun threeKinds(lastY: Float = 1f): MutableCurve = MutableCurve().apply {
        moveTo(0f, 0f)
        lineTo(1f, 1f)
        quadTo(2f, 2f, 3f, 1f)
        cubicTo(4f, 0.5f, 5f, 0.5f, 6f, lastY)
    }

    @Test
    fun eachKindAddsItsPointsAfterTheSegmentsStart() {
        assertEquals(1, SegmentKind.Line.pointCount)
        assertEquals(2, SegmentKind.Quad.pointCount)
        assertEquals(3, SegmentKind.Cubic.pointCount)
    }

    @Test
    fun segmentsGiveTheirKindsAndPointCounts() {
        val builder = threeKinds()
        val curve = builder.toCurve()

        assertEquals(3, builder.segmentCount)
        assertEquals(7, builder.pointCount)
        assertEquals(3, curve.segmentCount)
        assertEquals(7, curve.pointCount)
        val kinds = listOf(SegmentKind.Line, SegmentKind.Quad, SegmentKind.Cubic)
        val starts = listOf(0, 1, 3)
        val ends = listOf(1, 3, 6)
        for (segment in 0 until 3) {
            assertEquals(kinds[segment], builder.kind(segment))
            assertEquals(kinds[segment], curve.kind(segment))
            assertEquals(starts[segment], builder.startPoint(segment))
            assertEquals(starts[segment], curve.startPoint(segment))
            assertEquals(ends[segment], builder.endPoint(segment))
            assertEquals(ends[segment], curve.endPoint(segment))
        }
        val xs = listOf(0f, 1f, 2f, 3f, 4f, 5f, 6f)
        val ys = listOf(0f, 1f, 2f, 1f, 0.5f, 0.5f, 1f)
        for (point in 0 until 7) {
            assertEquals(xs[point], builder.x(point))
            assertEquals(ys[point], builder.y(point))
            assertEquals(xs[point], curve.x(point))
            assertEquals(ys[point], curve.y(point))
        }
    }

    @Test
    fun aStartAloneIsAPointWithoutSegments() {
        val builder = MutableCurve().apply { moveTo(2f, 3f) }

        assertEquals(0, builder.segmentCount)
        assertEquals(1, builder.pointCount)
        assertEquals(2f, builder.toCurve().x(0))
        assertEquals(3f, builder.toCurve().y(0))
    }

    @Test
    fun anEmptyBuilderGivesAnEmptyCurve() {
        val curve = MutableCurve().toCurve()

        assertEquals(0, curve.segmentCount)
        assertEquals(0, curve.pointCount)
    }

    @Test
    fun moveToStartsTheCurveAgainAndResetEmptiesIt() {
        val builder = threeKinds()

        builder.moveTo(9f, 8f)
        assertEquals(0, builder.segmentCount)
        assertEquals(1, builder.pointCount)
        assertEquals(9f, builder.x(0))
        assertEquals(8f, builder.y(0))

        builder.reset()
        assertEquals(0, builder.segmentCount)
        assertEquals(0, builder.pointCount)
    }

    @Test
    fun aSegmentBeforeTheStartIsRefused() {
        assertFailsWith<IllegalStateException> { MutableCurve().lineTo(1f, 1f) }
        assertFailsWith<IllegalStateException> { MutableCurve().quadTo(1f, 1f, 2f, 2f) }
        assertFailsWith<IllegalStateException> { MutableCurve().cubicTo(1f, 1f, 2f, 2f, 3f, 3f) }
    }

    @Test
    fun aPointOrSegmentOutsideTheCurveIsRefused() {
        val builder = threeKinds()
        val curve = builder.toCurve()

        assertFailsWith<IndexOutOfBoundsException> { builder.x(7) }
        assertFailsWith<IndexOutOfBoundsException> { builder.y(-1) }
        assertFailsWith<IndexOutOfBoundsException> { builder.kind(3) }
        assertFailsWith<IndexOutOfBoundsException> { builder.startPoint(3) }
        assertFailsWith<IndexOutOfBoundsException> { builder.endPoint(-1) }
        assertFailsWith<IndexOutOfBoundsException> { curve.x(7) }
        assertFailsWith<IndexOutOfBoundsException> { curve.y(-1) }
        assertFailsWith<IndexOutOfBoundsException> { curve.kind(3) }
        assertFailsWith<IndexOutOfBoundsException> { curve.startPoint(3) }
        assertFailsWith<IndexOutOfBoundsException> { curve.endPoint(-1) }
    }

    @Test
    fun theBuilderGrowsPastItsCapacity() {
        val builder = MutableCurve(capacity = 1)
        builder.moveTo(0f, 0f)
        for (i in 1..100) {
            when (i % 3) {
                0 -> builder.lineTo(i.toFloat(), -i.toFloat())
                1 -> builder.quadTo(i - 0.5f, 1f, i.toFloat(), -i.toFloat())
                else -> builder.cubicTo(i - 0.75f, 1f, i - 0.25f, 2f, i.toFloat(), -i.toFloat())
            }
        }

        assertEquals(100, builder.segmentCount)
        for (segment in 0 until 100) {
            val end = builder.endPoint(segment)
            assertEquals((segment + 1).toFloat(), builder.x(end))
            assertEquals(-(segment + 1).toFloat(), builder.y(end))
        }
        assertEquals(SegmentKind.Quad, builder.kind(0))
        assertEquals(SegmentKind.Cubic, builder.kind(1))
        assertEquals(SegmentKind.Line, builder.kind(2))
    }

    @Test
    fun curvesAreEqualByContent() {
        val first = threeKinds().toCurve()
        val second = threeKinds().toCurve()
        val moved = threeKinds(lastY = 1.5f).toCurve()
        val longer = threeKinds().apply { lineTo(7f, 7f) }.toCurve()
        val bent = CurveFixtures.build {
            moveTo(0f, 0f)
            quadTo(1f, 1f, 2f, 0f)
        }
        val straight = CurveFixtures.build {
            moveTo(0f, 0f)
            lineTo(1f, 1f)
            lineTo(2f, 0f)
        }

        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
        assertNotEquals(first, moved)
        assertNotEquals(first, longer)
        assertNotEquals(bent, straight, "the same points as other kinds of segment are another curve")
        assertFalse(first.equals("a curve"))
    }

    @Test
    fun aCurveReadsAsItsSegments() {
        val text = CurveFixtures.build {
            moveTo(0f, 0f)
            lineTo(1f, 0.5f)
            quadTo(2f, 2f, 3f, 1f)
        }.toString()

        assertEquals("Curve(M 0.0,0.0 L 1.0,0.5 Q 2.0,2.0 3.0,1.0)", text)
        assertEquals("Curve()", MutableCurve().toCurve().toString())

        val builder = MutableCurve().apply {
            moveTo(0f, 0f)
            cubicTo(1f, 2f, 3f, 4f, 5f, 6f)
        }
        assertEquals("MutableCurve(M 0.0,0.0 C 1.0,2.0 3.0,4.0 5.0,6.0)", builder.toString())
    }

    @Test
    fun aBuilderMayStartWithoutRoomButNotWithLessThanNone() {
        val builder = MutableCurve(capacity = 0).apply {
            moveTo(1f, 2f)
            lineTo(3f, 4f)
        }

        assertEquals(1, builder.segmentCount)
        assertEquals(3f, builder.x(1))
        assertFailsWith<IllegalArgumentException> { MutableCurve(capacity = -1) }
    }

    @Test
    fun aCurveKeepsItsShapeWhenItsBuilderChanges() {
        val builder = threeKinds()
        val curve = builder.toCurve()
        val same = threeKinds().toCurve()

        builder.smoothJoin(2)
        builder.lineTo(7f, 7f)
        assertEquals(0f, builder.y(4), "the join moved the builder's handle")
        assertEquals(same, curve)

        builder.reset()
        assertEquals(same, curve)
        assertEquals(3, curve.segmentCount)
        assertEquals(1f, curve.x(1))
    }

    @Test
    fun setCopiesACurveOrABuilder() {
        val source = threeKinds()
        val curve = source.toCurve()
        val fromCurve = MutableCurve(capacity = 1).apply {
            moveTo(5f, 5f)
            lineTo(6f, 6f)
        }
        val fromBuilder = MutableCurve()

        fromCurve.set(curve)
        fromBuilder.set(source)
        source.smoothJoin(2)
        source.lineTo(7f, 7f)

        assertEquals(curve, fromCurve.toCurve())
        assertEquals(curve, fromBuilder.toCurve())
    }

    @Test
    fun aCurveRunsFromLeftToRightWhenNoPointStepsBack() {
        for (curve in CurveFixtures.leftToRight()) assertTrue(curve.isLeftToRight, curve.toString())
        assertFalse(CurveFixtures.loop().isLeftToRight)
        assertFalse(CurveFixtures.quarterCircle(1f).isLeftToRight)

        val handleStepsBack = MutableCurve().apply {
            moveTo(0f, 0f)
            cubicTo(0.6f, 0f, 0.4f, 1f, 1f, 1f)
        }
        assertFalse(handleStepsBack.isLeftToRight)
        assertFalse(handleStepsBack.toCurve().isLeftToRight)

        val step = MutableCurve().apply {
            moveTo(0f, 0f)
            lineTo(0.5f, 0f)
            lineTo(0.5f, 1f)
            lineTo(1f, 1f)
        }
        assertTrue(step.isLeftToRight, "a vertical step does not step back")
        assertTrue(step.toCurve().isLeftToRight)

        assertTrue(MutableCurve().isLeftToRight)
        assertTrue(MutableCurve().toCurve().isLeftToRight)
        assertTrue(MutableCurve().apply { moveTo(1f, 1f) }.toCurve().isLeftToRight)
    }

    @Test
    fun aSmoothJoinMirrorsTheIncomingHandle() {
        val cubics = MutableCurve().apply {
            moveTo(0f, 0f)
            cubicTo(0.1f, 0.5f, 0.4f, 0.8f, 0.5f, 0.5f)
            cubicTo(0.9f, 0.9f, 0.8f, 0.1f, 1f, 0f)
        }
        val expected = CurveFixtures.build {
            moveTo(0f, 0f)
            cubicTo(0.1f, 0.5f, 0.4f, 0.8f, 0.5f, 0.5f)
            cubicTo(0.6f, 0.2f, 0.8f, 0.1f, 1f, 0f)
        }

        cubics.smoothJoin(1)

        assertEquals(0.6f, cubics.x(4), 1e-6f)
        assertEquals(0.2f, cubics.y(4), 1e-6f)
        for (point in 0 until 7) {
            assertEquals(expected.x(point), cubics.x(point), 1e-6f)
            assertEquals(expected.y(point), cubics.y(point), 1e-6f)
        }
    }

    @Test
    fun aSmoothJoinTakesAQuadraticsHandleAndALinesStart() {
        val quads = MutableCurve().apply {
            moveTo(0f, 0f)
            quadTo(1f, 2f, 2f, 1f)
            quadTo(5f, 5f, 4f, 1f)
        }
        quads.smoothJoin(1)
        assertEquals(3f, quads.x(3), 1e-6f)
        assertEquals(0f, quads.y(3), 1e-6f)

        val afterALine = MutableCurve().apply {
            moveTo(0f, 0f)
            lineTo(1f, 1f)
            cubicTo(1f, 5f, 3f, 3f, 4f, 0f)
        }
        afterALine.smoothJoin(1)
        assertEquals(2f, afterALine.x(2), 1e-6f)
        assertEquals(2f, afterALine.y(2), 1e-6f)
        assertEquals(3f, afterALine.x(3))
        assertEquals(3f, afterALine.y(3))
    }

    @Test
    fun aLineLeavingAJoinHasNoHandleAndStays() {
        val builder = MutableCurve().apply {
            moveTo(0f, 0f)
            quadTo(1f, 2f, 2f, 1f)
            lineTo(4f, 4f)
        }
        val before = builder.toCurve()

        builder.smoothJoin(1)

        assertEquals(before, builder.toCurve())
    }

    @Test
    fun aSmoothJoinHasOneDirection() {
        val builder = MutableCurve().apply {
            moveTo(0f, 0f)
            cubicTo(0.1f, 0.5f, 0.4f, 0.8f, 0.5f, 0.5f)
            quadTo(0.9f, 0.9f, 1f, 0f)
        }
        val arriving = FloatArray(2)
        val leaving = FloatArray(2)

        builder.toCurve().let { corner ->
            corner.directionAt(0, 1f, arriving)
            corner.directionAt(1, 0f, leaving)
            assertTrue(arriving[0] * leaving[0] + arriving[1] * leaving[1] < 0.9f, "the fixture starts as a corner")
        }
        builder.smoothJoin(1)
        builder.toCurve().let { smooth ->
            smooth.directionAt(0, 1f, arriving)
            smooth.directionAt(1, 0f, leaving)
            assertEquals(arriving[0], leaving[0], 1e-5f)
            assertEquals(arriving[1], leaving[1], 1e-5f)
        }
    }

    @Test
    fun aJoinThatIsNotBetweenTwoSegmentsIsRefused() {
        val builder = threeKinds()

        assertFailsWith<IndexOutOfBoundsException> { builder.smoothJoin(0) }
        assertFailsWith<IndexOutOfBoundsException> { builder.smoothJoin(3) }
    }
}
