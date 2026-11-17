package audio.tembra.core.curve

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * A smooth curve exactly through a row of points, and the form that never bulges past them
 * (spec FR-040 b, FR-041; contracts/curve-toolkit.md §A, Figures).
 */
class ThroughPointsTest {

    private val curve = MutableCurve()
    private val point = FloatArray(2)
    private val arriving = FloatArray(2)
    private val leaving = FloatArray(2)

    private fun assertPoints(expected: List<Pair<Float, Float>>, actual: MutableCurve) {
        assertEquals(expected.size, actual.pointCount)
        for ((index, position) in expected.withIndex()) {
            assertEquals(position.first, actual.x(index), 1e-4f, "x of point $index")
            assertEquals(position.second, actual.y(index), 1e-4f, "y of point $index")
        }
    }

    /** A row of [count] positions that step to the right by random amounts. */
    private fun risingXs(random: Random, count: Int): FloatArray {
        var x = random.nextFloat()
        return FloatArray(count) {
            x += 0.01f + random.nextFloat()
            x
        }
    }

    @Test
    fun aSmoothCurvePassesThroughEveryPointOfItsRow() {
        val random = Random(303)
        for (count in 3..64) {
            val xs = FloatArray(count) { random.nextFloat() }
            val ys = FloatArray(count) { random.nextFloat() }

            ThroughPoints.smooth(xs, ys, count, curve)

            val through = curve.toCurve()
            val tolerance = 1e-4f * CurveFixtures.sizeOf(through)
            assertEquals(count - 1, through.segmentCount)
            for (index in 0 until count) {
                val segment = if (index < count - 1) index else index - 1
                assertEquals(SegmentKind.Cubic, through.kind(segment))
                through.pointAt(segment, if (index < count - 1) 0f else 1f, point)
                assertEquals(xs[index], point[0], tolerance, "x of point $index of $count")
                assertEquals(ys[index], point[1], tolerance, "y of point $index of $count")
            }
        }
    }

    @Test
    fun aSmoothCurveHasOneDirectionAtEveryPointInside() {
        val random = Random(304)
        for (count in 3..64) {
            val xs = FloatArray(count) { random.nextFloat() }
            val ys = FloatArray(count) { random.nextFloat() }

            ThroughPoints.smooth(xs, ys, count, curve)

            val through = curve.toCurve()
            for (join in 1 until count - 1) {
                through.directionAt(join - 1, 1f, arriving)
                through.directionAt(join, 0f, leaving)
                val together = arriving[0] * leaving[0] + arriving[1] * leaving[1]
                assertTrue(together >= 1f - 1e-4f, "a corner at point $join of $count: $together")
            }
        }
    }

    @Test
    fun theHandlesOfAKnownSmoothCurve() {
        ThroughPoints.smooth(floatArrayOf(0f, 1f, 3f, 4f), floatArrayOf(0f, 2f, 3f, 1f), 4, curve)

        assertPoints(
            listOf(
                0f to 0f,
                0.33333334f to 0.6666667f, 0.5f to 1.5f, 1f to 2f,
                1.5f to 2.5f, 2.5f to 3.1666667f, 3f to 3f,
                3.5f to 2.8333333f, 3.6666667f to 1.6666666f, 4f to 1f,
            ),
            curve,
        )
    }

    @Test
    fun aMonotoneCurveNeverLeavesTheRangeOfTwoNeighbours() {
        val random = Random(305)
        for (count in 3..64) {
            val xs = risingXs(random, count)
            val ys = FloatArray(count) { random.nextFloat() }

            ThroughPoints.monotone(xs, ys, count, curve)

            val through = curve.toCurve()
            assertEquals(count - 1, through.segmentCount)
            assertTrue(through.isLeftToRight)
            for (segment in 0 until count - 1) {
                assertEquals(SegmentKind.Cubic, through.kind(segment))
                assertEquals(xs[segment], through.x(through.startPoint(segment)), "the curve passes through point $segment")
                assertEquals(ys[segment], through.y(through.startPoint(segment)), "the curve passes through point $segment")
                assertEquals(xs[segment + 1], through.x(through.endPoint(segment)))
                assertEquals(ys[segment + 1], through.y(through.endPoint(segment)))
                val low = minOf(ys[segment], ys[segment + 1]) - ROUNDING
                val high = maxOf(ys[segment], ys[segment + 1]) + ROUNDING
                val sideways = ROUNDING * (1f + xs[segment + 1])
                for (step in 0..50) {
                    through.pointAt(segment, step / 50f, point)
                    if (point[1] !in low..high || point[0] !in xs[segment] - sideways..xs[segment + 1] + sideways) {
                        fail("(${point[0]}, ${point[1]}) leaves the range of points $segment and ${segment + 1} of $count: $low..$high")
                    }
                }
            }
        }
    }

    @Test
    fun aFallingRowStaysFalling() {
        val random = Random(306)
        for (count in 3..64) {
            val xs = risingXs(random, count)
            var y = 100f
            val ys = FloatArray(count) {
                y -= 0.001f + random.nextFloat() * random.nextFloat() * 10f
                y
            }

            ThroughPoints.monotone(xs, ys, count, curve)

            val through = curve.toCurve()
            var before = Float.POSITIVE_INFINITY
            for (segment in 0 until count - 1) {
                for (step in 0..50) {
                    through.pointAt(segment, step / 50f, point)
                    if (point[1] > before + 100f * ROUNDING) fail("the curve rises to ${point[1]} after $before in a row of $count")
                    before = point[1]
                }
            }
        }
    }

    @Test
    fun theHandlesOfAKnownMonotoneCurve() {
        // A level stretch between two rises: the tangents at its ends are level, so nothing bulges past it.
        ThroughPoints.monotone(floatArrayOf(0f, 1f, 2f, 4f), floatArrayOf(0f, 1f, 1f, 3f), 4, curve)
        assertPoints(
            listOf(
                0f to 0f,
                0.33333334f to 0.33333334f, 0.6666667f to 1f, 1f to 1f,
                1.3333334f to 1f, 1.6666666f to 1f, 2f to 1f,
                2.6666667f to 1f, 3.3333333f to 2.3333333f, 4f to 3f,
            ),
            curve,
        )

        // A steep rise between two gentle ones: the tangents are shortened to keep the gentle stretches rising.
        ThroughPoints.monotone(floatArrayOf(0f, 1f, 2f, 3f), floatArrayOf(0f, 0.1f, 2f, 2.1f), 4, curve)
        assertPoints(
            listOf(
                0f to 0f,
                0.33333334f to 0.00995037f, 0.6666667f to 0.00049628f, 1f to 0.1f,
                1.3333334f to 0.19950372f, 1.6666666f to 1.9004963f, 2f to 2f,
                2.3333333f to 2.0995038f, 2.6666667f to 2.0900497f, 3f to 2.1f,
            ),
            curve,
        )
    }

    @Test
    fun aRowOfTwoPointsIsAStraightSegmentAndShorterRowsHaveNone() {
        val xs = floatArrayOf(0f, 3f)
        val ys = floatArrayOf(0f, 6f)
        val straight = listOf(0f to 0f, 1f to 2f, 2f to 4f, 3f to 6f)

        ThroughPoints.smooth(xs, ys, 2, curve)
        assertPoints(straight, curve)
        ThroughPoints.monotone(xs, ys, 2, curve)
        assertPoints(straight, curve)

        ThroughPoints.smooth(xs, ys, 1, curve)
        assertPoints(listOf(0f to 0f), curve)
        ThroughPoints.monotone(xs, ys, 1, curve)
        assertPoints(listOf(0f to 0f), curve)

        ThroughPoints.smooth(xs, ys, 0, curve)
        assertEquals(0, curve.pointCount)
        curve.moveTo(1f, 1f)
        ThroughPoints.monotone(xs, ys, 0, curve)
        assertEquals(0, curve.pointCount)
    }

    @Test
    fun onlyTheCountedPointsAreUsedAndTheTargetIsReplaced() {
        val xs = floatArrayOf(0f, 1f, 2f, 99f, 98f)
        val ys = floatArrayOf(0f, 1f, 0f, 99f, 98f)
        curve.set(CurveFixtures.mixed())

        ThroughPoints.smooth(xs, ys, 3, curve)
        assertEquals(2, curve.segmentCount)
        assertEquals(2f, curve.x(curve.pointCount - 1))

        ThroughPoints.monotone(xs, ys, 3, curve)
        assertEquals(2, curve.segmentCount)
        assertEquals(2f, curve.x(curve.pointCount - 1))
    }

    @Test
    fun aRowLongerThanItsArraysIsRefused() {
        assertFailsWith<IllegalArgumentException> { ThroughPoints.smooth(FloatArray(3), FloatArray(4), 4, curve) }
        assertFailsWith<IllegalArgumentException> { ThroughPoints.monotone(FloatArray(4), FloatArray(3), 4, curve) }
        assertFailsWith<IllegalArgumentException> { ThroughPoints.smooth(FloatArray(3), FloatArray(3), -1, curve) }
        assertFailsWith<IllegalArgumentException> { ThroughPoints.monotone(FloatArray(3), FloatArray(3), -1, curve) }
    }

    private companion object {
        /** What a `Float` of the size of the rows' heights cannot tell apart. */
        const val ROUNDING = 1e-6f
    }
}
