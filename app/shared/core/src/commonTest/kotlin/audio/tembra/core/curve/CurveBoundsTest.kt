package audio.tembra.core.curve

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The bounding box of a curve: its end points and the places where it turns, from the roots of the derivative
 * (spec FR-040 e, FR-041; contracts/curve-toolkit.md §A, Figures).
 */
class CurveBoundsTest {

    private val bounds = CurveBounds()

    private fun assertBounds(left: Float, top: Float, right: Float, bottom: Float, curve: Curve) {
        curve.bounds(bounds)
        assertEquals(left, bounds.left, TOLERANCE, "left of $curve")
        assertEquals(top, bounds.top, TOLERANCE, "top of $curve")
        assertEquals(right, bounds.right, TOLERANCE, "right of $curve")
        assertEquals(bottom, bounds.bottom, TOLERANCE, "bottom of $curve")
    }

    @Test
    fun theBoxOfKnownCurves() {
        assertBounds(0f, 0f, 1f, 0.5f, CurveFixtures.line())
        assertBounds(0f, 0f, 1f, 0.5f, CurveFixtures.quad())
        assertBounds(0f, 0f, 1f, 0.5f, CurveFixtures.cubic())
        assertBounds(0f, 0f, 1f, 0.65f, CurveFixtures.knee())
        assertBounds(0f, 0.2f, 1f, 0.636339f, CurveFixtures.mixed())
        assertBounds(0f, 0f, 1f, 0.75f, CurveFixtures.loop())
        assertBounds(0f, 0f, 1f, 1f, CurveFixtures.quarterCircle(1f))
    }

    @Test
    fun theBoxReachesWhereTheCurveTurnsNotWhereItsHandlesLie() {
        val bulge = CurveFixtures.build {
            moveTo(0.2f, 0.3f)
            cubicTo(-0.4f, 1.1f, 1.3f, 1f, 0.8f, 0.1f)
        }

        assertBounds(0.0700039f, 0.1f, 0.8933541f, 0.8424547f, bulge)
        assertEquals(0.8233502f, bounds.width, TOLERANCE)
        assertEquals(0.7424547f, bounds.height, TOLERANCE)
    }

    @Test
    fun theBoxContainsEveryPointAndTouchesTheCurveOnEachSide() {
        val random = Random(1311)
        val point = FloatArray(2)
        repeat(100) {
            val curve = CurveFixtures.random(random, segments = 1 + random.nextInt(6))
            val size = CurveFixtures.sizeOf(curve)
            val rounding = 1e-6f * size
            curve.bounds(bounds)

            var nearestLeft = Float.POSITIVE_INFINITY
            var nearestTop = Float.POSITIVE_INFINITY
            var nearestRight = Float.POSITIVE_INFINITY
            var nearestBottom = Float.POSITIVE_INFINITY
            for (segment in 0 until curve.segmentCount) {
                for (step in 0..1000) {
                    curve.pointAt(segment, step / 1000f, point)
                    assertTrue(point[0] >= bounds.left - rounding, "left of the box: $curve")
                    assertTrue(point[0] <= bounds.right + rounding, "right of the box: $curve")
                    assertTrue(point[1] >= bounds.top - rounding, "above the box: $curve")
                    assertTrue(point[1] <= bounds.bottom + rounding, "below the box: $curve")
                    nearestLeft = minOf(nearestLeft, point[0] - bounds.left)
                    nearestTop = minOf(nearestTop, point[1] - bounds.top)
                    nearestRight = minOf(nearestRight, bounds.right - point[0])
                    nearestBottom = minOf(nearestBottom, bounds.bottom - point[1])
                }
            }
            val touch = 1e-4f * size
            assertTrue(nearestLeft <= touch, "the left side is $nearestLeft away from $curve")
            assertTrue(nearestTop <= touch, "the top side is $nearestTop away from $curve")
            assertTrue(nearestRight <= touch, "the right side is $nearestRight away from $curve")
            assertTrue(nearestBottom <= touch, "the bottom side is $nearestBottom away from $curve")
        }
    }

    @Test
    fun aCurveWithoutSegmentsHasABoxWithoutSize() {
        CurveFixtures.build { moveTo(2f, 3f) }.bounds(bounds)
        assertEquals(listOf(2f, 3f, 2f, 3f), listOf(bounds.left, bounds.top, bounds.right, bounds.bottom))
        assertEquals(0f, bounds.width)
        assertEquals(0f, bounds.height)

        MutableCurve().toCurve().bounds(bounds)
        assertEquals(listOf(0f, 0f, 0f, 0f), listOf(bounds.left, bounds.top, bounds.right, bounds.bottom))
    }

    @Test
    fun aNewBoxHasNoSize() {
        val fresh = CurveBounds()

        assertEquals(listOf(0f, 0f, 0f, 0f), listOf(fresh.left, fresh.top, fresh.right, fresh.bottom))
    }

    private companion object {
        /** The figure both platforms are held to (spec FR-041): one ten-thousandth of the fixtures' unit size. */
        const val TOLERANCE = 1e-4f
    }
}
