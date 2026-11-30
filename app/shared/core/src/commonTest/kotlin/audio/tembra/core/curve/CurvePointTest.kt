package audio.tembra.core.curve

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The point at a fraction of a segment, the height at a horizontal position and the direction at a point
 * (spec FR-040 c and e, FR-041; contracts/curve-toolkit.md §A, Figures). Expected values are literals, so the JVM and
 * the simulator are held to the same numbers.
 */
class CurvePointTest {

    private val point = FloatArray(2)

    private fun assertPoint(expectedX: Float, expectedY: Float, curve: Curve, segment: Int, t: Float) {
        curve.pointAt(segment, t, point)
        assertEquals(expectedX, point[0], TOLERANCE, "x at $t of segment $segment of $curve")
        assertEquals(expectedY, point[1], TOLERANCE, "y at $t of segment $segment of $curve")
    }

    @Test
    fun thePointAtAFractionOfAKnownLine() {
        val line = CurveFixtures.line()

        assertPoint(0f, 0f, line, 0, 0f)
        assertPoint(0.25f, 0.125f, line, 0, 0.25f)
        assertPoint(0.5f, 0.25f, line, 0, 0.5f)
        assertPoint(1f, 0.5f, line, 0, 1f)
    }

    @Test
    fun thePointAtAFractionOfAKnownQuadratic() {
        val quad = CurveFixtures.quad()

        assertPoint(0f, 0f, quad, 0, 0f)
        assertPoint(0.25f, 0.375f, quad, 0, 0.25f)
        assertPoint(0.5f, 0.5f, quad, 0, 0.5f)
        assertPoint(1f, 0f, quad, 0, 1f)
    }

    @Test
    fun thePointAtAFractionOfAKnownCubic() {
        val cubic = CurveFixtures.cubic()

        assertPoint(0f, 0f, cubic, 0, 0f)
        assertPoint(0.2265625f, 0.359375f, cubic, 0, 0.25f)
        assertPoint(0.5f, 0.25f, cubic, 0, 0.5f)
        assertPoint(0.7734375f, 0.140625f, cubic, 0, 0.75f)
        assertPoint(1f, 0.5f, cubic, 0, 1f)
    }

    @Test
    fun thePointOfEachSegmentOfACurve() {
        val mixed = CurveFixtures.mixed()

        assertPoint(0.1f, 0.4f, mixed, 0, 0.5f)
        assertPoint(0.38125f, 0.45f, mixed, 1, 0.5f)
        assertPoint(0.8f, 0.625f, mixed, 2, 0.5f)
    }

    @Test
    fun theEndsAreExactAndAFractionOutsideIsHeldAtTheEnd() {
        for (curve in CurveFixtures.all()) {
            for (segment in 0 until curve.segmentCount) {
                val start = curve.startPoint(segment)
                val end = curve.endPoint(segment)
                for (t in floatArrayOf(0f, -0.5f)) {
                    curve.pointAt(segment, t, point)
                    assertEquals(curve.x(start), point[0])
                    assertEquals(curve.y(start), point[1])
                }
                for (t in floatArrayOf(1f, 1.5f)) {
                    curve.pointAt(segment, t, point)
                    assertEquals(curve.x(end), point[0])
                    assertEquals(curve.y(end), point[1])
                }
            }
        }
    }

    @Test
    fun thePointIsWrittenAtTheOffsetAndReadAsAValue() {
        val cubic = CurveFixtures.cubic()
        val points = FloatArray(6) { -1f }

        cubic.pointAt(0, 0.5f, points, offset = 2)

        assertEquals(listOf(-1f, -1f, 0.5f, 0.25f, -1f, -1f), points.toList())
        assertEquals(CurvePoint(0.5f, 0.25f), cubic.pointAt(0, 0.5f))
    }

    @Test
    fun aQuarterCircleFromOneCubicStaysWithinThreeHundredthsOfAPercentOfItsRadius() {
        for (radius in floatArrayOf(1f, 250f)) {
            val circle = CurveFixtures.quarterCircle(radius)
            var worst = 0f
            for (step in 0..1000) {
                circle.pointAt(0, step / 1000f, point)
                worst = maxOf(worst, abs(hypot(point[0], point[1]) - radius) / radius)
            }
            assertTrue(worst <= 0.0003f, "radius $radius leaves its circle by ${worst * 100} %")
            assertTrue(worst >= 0.0002f, "the primer's figure is 0.027 %, measured ${worst * 100} %")
        }
    }

    @Test
    fun theHeightAtAPositionAgreesWithThePointOnEveryLeftToRightFixture() {
        for (curve in CurveFixtures.leftToRight()) {
            val tolerance = 1e-4f * CurveFixtures.sizeOf(curve)
            for (segment in 0 until curve.segmentCount) {
                for (step in 0..50) {
                    curve.pointAt(segment, step / 50f, point)
                    assertEquals(point[1], curve.yAt(point[0]), tolerance, "at x ${point[0]} of $curve")
                }
            }
        }
    }

    @Test
    fun theHeightAtKnownPositions() {
        val mixed = CurveFixtures.mixed()
        assertEquals(0.4f, mixed.yAt(0.1f), TOLERANCE)
        assertEquals(0.63480958f, mixed.yAt(0.25f), TOLERANCE)
        assertEquals(0.41634314f, mixed.yAt(0.4f), TOLERANCE)
        assertEquals(0.26418738f, mixed.yAt(0.55f), TOLERANCE)
        assertEquals(0.53125f, mixed.yAt(0.7f), TOLERANCE)
        assertEquals(0.58125f, mixed.yAt(0.9f), TOLERANCE)

        val knee = CurveFixtures.knee()
        assertEquals(0.2f, knee.yAt(0.2f), TOLERANCE)
        assertEquals(0.446875f, knee.yAt(0.45f), TOLERANCE)
        assertEquals(0.4875f, knee.yAt(0.5f), TOLERANCE)
        assertEquals(0.521875f, knee.yAt(0.55f), TOLERANCE)
        assertEquals(0.6f, knee.yAt(0.8f), TOLERANCE)

        val cubic = CurveFixtures.cubic()
        assertEquals(0.26073973f, cubic.yAt(0.1f), TOLERANCE)
        assertEquals(0.25f, cubic.yAt(0.5f), TOLERANCE)
        assertEquals(0.23926027f, cubic.yAt(0.9f), TOLERANCE)
    }

    @Test
    fun theHeightOutsideTheCurveIsTheHeightOfItsEnd() {
        val mixed = CurveFixtures.mixed()

        assertEquals(0.2f, mixed.yAt(-3f))
        assertEquals(0.2f, mixed.yAt(0f))
        assertEquals(0.4f, mixed.yAt(1f))
        assertEquals(0.4f, mixed.yAt(7f))
    }

    @Test
    fun theHeightAtAStepIsTheHeightBeforeIt() {
        val step = CurveFixtures.build {
            moveTo(0f, 0f)
            lineTo(0.5f, 0f)
            lineTo(0.5f, 1f)
            lineTo(1f, 1f)
        }

        assertEquals(0f, step.yAt(0.25f))
        assertEquals(0f, step.yAt(0.5f))
        assertEquals(1f, step.yAt(0.75f))
    }

    @Test
    fun aCurveWithoutSegmentsHasItsPointsHeightOrNone() {
        assertEquals(3f, CurveFixtures.build { moveTo(2f, 3f) }.yAt(5f))
        assertTrue(MutableCurve().toCurve().yAt(0f).isNaN())
    }

    @Test
    fun theHeightOfACurveThatTurnsBackIsRefused() {
        assertFailsWith<IllegalStateException> { CurveFixtures.loop().yAt(0.5f) }
    }

    @Test
    fun theDirectionHasUnitLength() {
        for (curve in CurveFixtures.all()) {
            for (segment in 0 until curve.segmentCount) {
                for (step in 0..20) {
                    curve.directionAt(segment, step / 20f, point)
                    assertEquals(1f, hypot(point[0], point[1]), 1e-5f, "at ${step / 20f} of segment $segment of $curve")
                }
            }
        }
    }

    @Test
    fun theDirectionAtKnownFractions() {
        val cubic = CurveFixtures.cubic()
        val expected = listOf(
            0f to CurvePoint(0.24253562f, 0.9701425f),
            0.25f to CurvePoint(0.9838699f, 0.17888544f),
            0.5f to CurvePoint(0.8320503f, -0.5547002f),
            1f to CurvePoint(0.24253562f, 0.9701425f),
        )
        for ((t, direction) in expected) {
            cubic.directionAt(0, t, point)
            assertEquals(direction.x, point[0], TOLERANCE)
            assertEquals(direction.y, point[1], TOLERANCE)
        }

        CurveFixtures.quad().directionAt(0, 0.25f, point)
        assertEquals(0.70710677f, point[0], TOLERANCE)
        assertEquals(0.70710677f, point[1], TOLERANCE)

        val direction = FloatArray(4)
        CurveFixtures.line().directionAt(0, 0.3f, direction, offset = 2)
        assertEquals(0.8944272f, direction[2], TOLERANCE)
        assertEquals(0.4472136f, direction[3], TOLERANCE)
        assertEquals(0f, direction[0])
    }

    @Test
    fun aHandleLyingOnItsPointLeavesTheDirectionTowardsTheNextPoint() {
        val curve = CurveFixtures.build {
            moveTo(0f, 0f)
            cubicTo(0f, 0f, 1f, 0f, 1f, 1f)
            cubicTo(1f, 2f, 3f, 2f, 3f, 2f)
        }

        curve.directionAt(0, 0f, point)
        assertEquals(1f, point[0], 1e-5f)
        assertEquals(0f, point[1], 1e-5f)

        curve.directionAt(1, 1f, point)
        assertEquals(1f, point[0], 1e-5f)
        assertEquals(0f, point[1], 1e-5f)
    }

    @Test
    fun aSegmentOfNoLengthHasNoDirection() {
        val curve = CurveFixtures.build {
            moveTo(2f, 2f)
            cubicTo(2f, 2f, 2f, 2f, 2f, 2f)
        }

        curve.directionAt(0, 0.5f, point)

        assertEquals(0f, point[0])
        assertEquals(0f, point[1])
    }

    private companion object {
        /** The figure both platforms are held to (spec FR-041): one ten-thousandth of the fixtures' unit size. */
        const val TOLERANCE = 1e-4f
    }
}
