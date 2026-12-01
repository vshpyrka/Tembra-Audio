package audio.tembra.core.curve

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Splitting a curve into two parts that together are the same shape, and the part between two positions
 * (spec FR-040 d, FR-041; contracts/curve-toolkit.md §A, Figures).
 */
class CurveSplitTest {

    private val left = MutableCurve()
    private val right = MutableCurve()
    private val expected = FloatArray(2)
    private val actual = FloatArray(2)

    /** The two parts of [curve] cut at [t] of [segment] pass through the same points as [curve] itself. */
    private fun assertTheSameShape(curve: Curve, segment: Int, t: Float, first: Curve, second: Curve, tolerance: Float) {
        assertEquals(segment + 1, first.segmentCount)
        assertEquals(curve.segmentCount - segment, second.segmentCount)
        for (index in 0 until curve.segmentCount) {
            val part = if (index <= segment) first.kind(index) else second.kind(index - segment)
            assertEquals(curve.kind(index), part)
        }
        assertEquals(curve.kind(segment), second.kind(0))
        assertEquals(first.x(first.pointCount - 1), second.x(0), "the two parts meet in one point")
        assertEquals(first.y(first.pointCount - 1), second.y(0), "the two parts meet in one point")

        for (index in 0 until curve.segmentCount) {
            for (step in 0..10) {
                val fraction = step / 10f
                curve.pointAt(index, fraction, expected)
                when {
                    index < segment -> first.pointAt(index, fraction, actual)
                    index > segment -> second.pointAt(index - segment, fraction, actual)
                    fraction <= t -> first.pointAt(segment, if (t > 0f) fraction / t else 0f, actual)
                    else -> second.pointAt(0, (fraction - t) / (1f - t), actual)
                }
                if (abs(expected[0] - actual[0]) > tolerance || abs(expected[1] - actual[1]) > tolerance) {
                    fail(
                        "(${actual[0]}, ${actual[1]}) for (${expected[0]}, ${expected[1]}) at $fraction of segment $index, " +
                            "cut at $t of $segment: $curve",
                    )
                }
            }
        }
    }

    @Test
    fun aCurveSplitAnywhereAndJoinedAgainIsTheOriginal() {
        val random = Random(20261117)
        repeat(200) {
            val curve = CurveFixtures.random(random, segments = 1 + random.nextInt(6))
            val tolerance = 1e-4f * CurveFixtures.sizeOf(curve)
            repeat(20) {
                val segment = random.nextInt(curve.segmentCount)
                val t = random.nextFloat()

                curve.split(segment, t, left, right)

                assertTheSameShape(curve, segment, t, left.toCurve(), right.toCurve(), tolerance)
            }
        }
    }

    @Test
    fun aKnownCubicSplitInTheMiddle() {
        CurveFixtures.cubic().split(0, 0.5f, left, right)

        val firstHalf = CurveFixtures.build {
            moveTo(0f, 0f)
            cubicTo(0.125f, 0.5f, 0.3125f, 0.375f, 0.5f, 0.25f)
        }
        val secondHalf = CurveFixtures.build {
            moveTo(0.5f, 0.25f)
            cubicTo(0.6875f, 0.125f, 0.875f, 0f, 1f, 0.5f)
        }
        assertEquals(firstHalf, left.toCurve())
        assertEquals(secondHalf, right.toCurve())
    }

    @Test
    fun aKnownCurveSplitInsideItsQuadratic() {
        CurveFixtures.knee().split(1, 0.5f, left, right)

        val first = left.toCurve()
        val second = right.toCurve()
        assertEquals(2, first.segmentCount)
        assertEquals(2, second.segmentCount)
        val firstPoints = listOf(0f to 0f, 0.4f to 0.4f, 0.45f to 0.45f, 0.5f to 0.4875f)
        val secondPoints = listOf(0.5f to 0.4875f, 0.55f to 0.525f, 0.6f to 0.55f, 1f to 0.65f)
        for ((point, position) in firstPoints.withIndex()) {
            assertEquals(position.first, first.x(point), 1e-6f)
            assertEquals(position.second, first.y(point), 1e-6f)
        }
        for ((point, position) in secondPoints.withIndex()) {
            assertEquals(position.first, second.x(point), 1e-6f)
            assertEquals(position.second, second.y(point), 1e-6f)
        }
    }

    @Test
    fun aSplitAtAnEndLeavesOnePartWithoutLength() {
        val curve = CurveFixtures.mixed()

        curve.split(1, 0f, left, right)
        assertTheSameShape(curve, 1, 0f, left.toCurve(), right.toCurve(), 1e-6f)
        assertEquals(left.x(1), left.x(4), "the part before the cut ends where the segment starts")
        assertEquals(curve.x(1), right.x(0))

        curve.split(1, 1f, left, right)
        assertTheSameShape(curve, 1, 1f, left.toCurve(), right.toCurve(), 1e-6f)
        assertEquals(curve.x(4), right.x(0))
        assertEquals(curve.x(4), right.x(3), "the part after the cut starts where the segment ends")

        curve.split(2, 7f, left, right)
        assertEquals(curve, left.toCurve(), "a fraction past the end is the end")
    }

    @Test
    fun theTwoPartsReplaceWhatTheirCurvesHeld() {
        left.moveTo(9f, 9f)
        left.lineTo(8f, 8f)
        right.set(CurveFixtures.mixed())

        CurveFixtures.line().split(0, 0.5f, left, right)

        assertEquals(CurveFixtures.build { moveTo(0f, 0f); lineTo(0.5f, 0.25f) }, left.toCurve())
        assertEquals(CurveFixtures.build { moveTo(0.5f, 0.25f); lineTo(1f, 0.5f) }, right.toCurve())
    }

    @Test
    fun aSplitOfASegmentTheCurveLacksIsRefused() {
        assertFailsWith<IndexOutOfBoundsException> { CurveFixtures.mixed().split(3, 0.5f, left, right) }
        assertFailsWith<IndexOutOfBoundsException> { CurveFixtures.mixed().split(-1, 0.5f, left, right) }
    }

    @Test
    fun aSliceIsThePartBetweenTwoPositions() {
        val part = MutableCurve()
        val spans = listOf(0.1f to 0.9f, 0.25f to 0.3f, 0f to 0.5f, 0.45f to 1f, 0.33f to 0.67f)
        for (curve in CurveFixtures.leftToRight()) {
            val tolerance = 1e-4f * CurveFixtures.sizeOf(curve)
            for ((fromX, toX) in spans) {
                curve.slice(fromX, toX, part)
                val slice = part.toCurve()

                assertTrue(slice.isLeftToRight)
                assertEquals(fromX, slice.x(0), 1e-5f, "the start of $fromX..$toX of $curve")
                assertEquals(toX, slice.x(slice.pointCount - 1), 1e-5f, "the end of $fromX..$toX of $curve")
                for (step in 0..50) {
                    val x = fromX + (toX - fromX) * step / 50f
                    assertEquals(curve.yAt(x), slice.yAt(x), tolerance, "at $x of $fromX..$toX of $curve")
                }
            }
        }
    }

    @Test
    fun aSliceKeepsTheSegmentsItCrosses() {
        val part = MutableCurve()

        CurveFixtures.knee().slice(0.2f, 0.8f, part)
        val expectedPoints = listOf(0.2f to 0.2f, 0.4f to 0.4f, 0.5f to 0.5f, 0.6f to 0.55f, 0.8f to 0.6f)
        assertEquals(3, part.segmentCount)
        assertEquals(listOf(SegmentKind.Line, SegmentKind.Quad, SegmentKind.Line), List(3) { part.kind(it) })
        for ((point, position) in expectedPoints.withIndex()) {
            assertEquals(position.first, part.x(point), 1e-6f)
            assertEquals(position.second, part.y(point), 1e-6f)
        }

        CurveFixtures.mixed().slice(0.3f, 0.5f, part)
        assertEquals(1, part.segmentCount)
        assertEquals(SegmentKind.Cubic, part.kind(0))

        CurveFixtures.mixed().slice(0.1f, 0.3f, part)
        assertEquals(listOf(SegmentKind.Line, SegmentKind.Cubic), List(part.segmentCount) { part.kind(it) })
    }

    @Test
    fun aSliceAcrossTheWholeCurveIsTheCurve() {
        val part = MutableCurve()
        for (curve in CurveFixtures.leftToRight()) {
            curve.slice(-1f, 2f, part)
            assertEquals(curve, part.toCurve())

            curve.slice(curve.x(0), curve.x(curve.pointCount - 1), part)
            assertEquals(curve, part.toCurve())
        }
    }

    @Test
    fun theOrderOfTheTwoPositionsDoesNotMatter() {
        val forwards = MutableCurve()
        val backwards = MutableCurve()

        CurveFixtures.mixed().slice(0.15f, 0.85f, forwards)
        CurveFixtures.mixed().slice(0.85f, 0.15f, backwards)

        assertEquals(forwards.toCurve(), backwards.toCurve())
    }

    @Test
    fun aSliceAtOnePositionOrOutsideTheCurveHasNoLength() {
        val part = MutableCurve()
        val mixed = CurveFixtures.mixed()

        mixed.slice(0.4f, 0.4f, part)
        assertEquals(1, part.segmentCount)
        for (point in 0 until part.pointCount) {
            assertEquals(0.4f, part.x(point), 1e-5f)
            assertEquals(mixed.yAt(0.4f), part.y(point), 1e-5f)
        }

        mixed.slice(-3f, -2f, part)
        for (point in 0 until part.pointCount) {
            assertEquals(0f, part.x(point))
            assertEquals(0.2f, part.y(point))
        }
    }

    @Test
    fun aSliceOfACurveWithoutSegmentsIsItsPointOrEmpty() {
        val part = MutableCurve().apply { moveTo(9f, 9f) }

        MutableCurve().toCurve().slice(0f, 1f, part)
        assertEquals(0, part.pointCount)

        CurveFixtures.build { moveTo(2f, 3f) }.slice(0f, 1f, part)
        assertEquals(CurveFixtures.build { moveTo(2f, 3f) }, part.toCurve())
    }

    @Test
    fun aSliceOfACurveThatTurnsBackIsRefused() {
        assertFailsWith<IllegalStateException> { CurveFixtures.loop().slice(0.2f, 0.8f, MutableCurve()) }
    }

    // The same of a scratch curve (feature 013, T181, 2026-11-24): what a plot has on screen is a scratch curve, in the
    // middle of a glide too, and the lit part of the distortion's curve is cut from it each frame.

    @Test
    fun aScratchCurvesSliceIsTheFinishedCurvesBitForBit() {
        val scratch = MutableCurve()
        val wanted = MutableCurve()
        val part = MutableCurve()
        val spans = listOf(
            0.1f to 0.9f, 0.25f to 0.3f, 0f to 0.5f, 0.45f to 1f, 0.33f to 0.67f, 0.85f to 0.15f,
            0.4f to 0.4f, -1f to 2f, -3f to -2f, 2f to 3f, 0.2f to 0.6f, 0.6f to 1f,
        )
        val random = Random(24)
        val curves = CurveFixtures.leftToRight() + List(40) { CurveFixtures.random(random, segments = 1 + it % 6, leftToRight = true) }
        for (curve in curves) {
            scratch.set(curve)
            for ((fromX, toX) in spans) {
                curve.slice(fromX, toX, wanted)

                scratch.slice(fromX, toX, part)

                assertEquals(wanted.toCurve(), part.toCurve(), "$fromX..$toX of $curve")
            }
            assertEquals(curve, scratch.toCurve(), "the curve that was cut from is as it was")
        }
    }

    @Test
    fun aScratchCurvesSliceReplacesWhatItsCurveHeld() {
        val scratch = MutableCurve().apply { set(CurveFixtures.knee()) }
        val part = MutableCurve().apply { set(CurveFixtures.mixed()) }

        scratch.slice(0.2f, 0.8f, part)

        assertEquals(listOf(SegmentKind.Line, SegmentKind.Quad, SegmentKind.Line), List(part.segmentCount) { part.kind(it) })
        assertEquals(0.2f, part.x(0), 1e-6f)
        assertEquals(0.8f, part.x(part.pointCount - 1), 1e-6f)
    }

    @Test
    fun aScratchSliceOfACurveWithoutSegmentsIsItsPointOrEmpty() {
        val part = MutableCurve().apply { moveTo(9f, 9f) }

        MutableCurve().slice(0f, 1f, part)
        assertEquals(0, part.pointCount)

        MutableCurve().apply { moveTo(2f, 3f) }.slice(0f, 1f, part)
        assertEquals(CurveFixtures.build { moveTo(2f, 3f) }, part.toCurve())
    }

    @Test
    fun aScratchSliceOfACurveThatTurnsBackOrIntoTheCurveItselfIsRefused() {
        val loop = MutableCurve().apply { set(CurveFixtures.loop()) }
        assertFailsWith<IllegalStateException> { loop.slice(0.2f, 0.8f, MutableCurve()) }

        val knee = MutableCurve().apply { set(CurveFixtures.knee()) }
        assertFailsWith<IllegalArgumentException> { knee.slice(0.2f, 0.8f, knee) }
        assertEquals(CurveFixtures.knee(), knee.toCurve())
    }
}
