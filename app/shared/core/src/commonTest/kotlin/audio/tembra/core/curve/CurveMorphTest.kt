package audio.tembra.core.curve

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The curve between two curves for any progress from 0 to 1, also when the two differ in the number or kind of their
 * segments (spec FR-040 h, FR-041; contracts/curve-toolkit.md §A, "The curve between two curves" and Figures).
 */
class CurveMorphTest {

    private val frame = MutableCurve()
    private val point = FloatArray(2)

    /** A graph through nine points, as cubic segments whose horizontal position grows evenly. */
    private fun wave(): Curve {
        val xs = FloatArray(9) { it / 8f }
        val ys = floatArrayOf(0.5f, 0.8f, 0.3f, 0.3f, 0.6f, 0.9f, 0.2f, 0.4f, 0.5f)
        return MutableCurve().also { ThroughPoints.monotone(xs, ys, 9, it) }.toCurve()
    }

    /** Two straight segments across the middle of the unit square only. */
    private fun narrow(): Curve = CurveFixtures.build {
        moveTo(0.2f, 0f)
        lineTo(0.5f, 1f)
        lineTo(0.8f, 0f)
    }

    private fun wide(): Curve = CurveFixtures.build {
        moveTo(0f, 0f)
        lineTo(0.25f, 1f)
        lineTo(1f, 0.5f)
    }

    /** Pairs that run from left to right, with different numbers and kinds of segments. */
    private fun leftToRightPairs(): List<Pair<Curve, Curve>> = listOf(
        CurveFixtures.line() to CurveFixtures.cubic(),
        CurveFixtures.quad() to CurveFixtures.knee(),
        CurveFixtures.knee() to CurveFixtures.mixed(),
        CurveFixtures.mixed() to CurveFixtures.line(),
        wave() to CurveFixtures.knee(),
        narrow() to wide(),
    )

    /** Pairs of which at least one turns back, so they are matched by halving. */
    private fun otherPairs(): List<Pair<Curve, Curve>> = listOf(
        CurveFixtures.cubic() to CurveFixtures.loop(),
        CurveFixtures.loop() to CurveFixtures.mixed(),
        CurveFixtures.quarterCircle(1f) to CurveFixtures.knee(),
        CurveFixtures.mixed() to CurveFixtures.quarterCircle(1f),
    )

    private fun allPairs(): List<Pair<Curve, Curve>> = leftToRightPairs() + otherPairs()

    /** Every sampled point of each curve lies on the other: the two are one shape. */
    private fun assertTheSameShape(expected: Curve, actual: Curve, about: String) {
        val tolerance = 1e-4f * CurveFixtures.sizeOf(expected) + SAMPLING
        val expectedPieces = CurveFixtures.sampled(expected, perSegment = 400)
        val actualPieces = CurveFixtures.sampled(actual, perSegment = 400)
        val expectedPoints = CurveFixtures.sampled(expected, perSegment = 40)
        val actualPoints = CurveFixtures.sampled(actual, perSegment = 40)
        var leaves = 0f
        var index = 0
        while (index < actualPoints.size) {
            leaves = maxOf(leaves, CurveFixtures.distanceToPieces(actualPoints[index], actualPoints[index + 1], expectedPieces))
            index += 2
        }
        var misses = 0f
        index = 0
        while (index < expectedPoints.size) {
            misses = maxOf(misses, CurveFixtures.distanceToPieces(expectedPoints[index], expectedPoints[index + 1], actualPieces))
            index += 2
        }
        assertTrue(leaves <= tolerance, "$about leaves the shape it was given by $leaves")
        assertTrue(misses <= tolerance, "$about misses the shape it was given by $misses")
    }

    @Test
    fun theEndsOfAGlideAreTheTwoRaisedFormsBitForBit() {
        for ((from, to) in allPairs()) {
            val morph = CurveMorph.prepare(from, to)

            morph.at(0f, frame)
            assertEquals(morph.from, frame.toCurve(), "progress 0 from $from to $to")
            morph.at(1f, frame)
            assertEquals(morph.to, frame.toCurve(), "progress 1 from $from to $to")

            morph.at(-0.5f, frame)
            assertEquals(morph.from, frame.toCurve(), "a progress before the glide is its start")
            morph.at(1.5f, frame)
            assertEquals(morph.to, frame.toCurve(), "a progress after the glide is its end")
        }
    }

    @Test
    fun theRaisedFormsAreTheGivenShapesAsMatchingCubicSegments() {
        for ((from, to) in allPairs()) {
            val morph = CurveMorph.prepare(from, to)

            assertEquals(morph.from.segmentCount, morph.to.segmentCount, "from $from to $to")
            assertTrue(morph.from.segmentCount >= maxOf(from.segmentCount, to.segmentCount))
            for (segment in 0 until morph.from.segmentCount) {
                assertEquals(SegmentKind.Cubic, morph.from.kind(segment))
                assertEquals(SegmentKind.Cubic, morph.to.kind(segment))
            }
            assertTheSameShape(from, morph.from, "the start of the glide from $from to $to")
            assertTheSameShape(to, morph.to, "the end of the glide from $from to $to")
        }
    }

    @Test
    fun aLineAndAQuadraticAreExactlyTheirCubics() {
        val line = CurveFixtures.build {
            moveTo(0f, 0f)
            lineTo(3f, 6f)
        }
        val quad = CurveFixtures.build {
            moveTo(0f, 0f)
            quadTo(3f, 6f, 6f, 0f)
        }
        val cubic = CurveFixtures.build {
            moveTo(0f, 1f)
            cubicTo(1f, 5f, 2f, -5f, 9f, 1f)
        }

        CurveMorph.prepare(line, cubic).at(0f, frame)
        assertEquals(CurveFixtures.build { moveTo(0f, 0f); cubicTo(1f, 2f, 2f, 4f, 3f, 6f) }, frame.toCurve())

        CurveMorph.prepare(quad, cubic).at(0f, frame)
        assertEquals(CurveFixtures.build { moveTo(0f, 0f); cubicTo(2f, 4f, 4f, 4f, 6f, 0f) }, frame.toCurve())

        CurveMorph.prepare(quad, cubic).at(1f, frame)
        assertEquals(cubic, frame.toCurve())
    }

    @Test
    fun theMiddleOfAGlideLiesHalfwayBetweenItsEnds() {
        CurveMorph.prepare(CurveFixtures.quad(), CurveFixtures.cubic()).at(0.5f, frame)

        val expected = listOf(0f to 0f, 0.29166666f to 0.8333333f, 0.7083333f to 0.083333336f, 1f to 0.25f)
        assertEquals(4, frame.pointCount)
        for ((index, position) in expected.withIndex()) {
            assertEquals(position.first, frame.x(index), 1e-4f)
            assertEquals(position.second, frame.y(index), 1e-4f)
        }
    }

    @Test
    fun aGlideBetweenTwoGraphsOverTheSamePositionsPassesThroughTheirMeanHeights() {
        val rising = CurveFixtures.build {
            moveTo(0f, 0f)
            lineTo(0.5f, 1f)
            lineTo(1f, 0f)
        }
        val falling = CurveFixtures.build {
            moveTo(0f, 1f)
            lineTo(0.25f, 0.5f)
            lineTo(1f, 1f)
        }
        val morph = CurveMorph.prepare(rising, falling)

        for (progress in floatArrayOf(0.25f, 0.5f, 0.75f)) {
            morph.at(progress, frame)
            val between = frame.toCurve()
            for (step in 0..40) {
                val x = step / 40f
                val expected = rising.yAt(x) + (falling.yAt(x) - rising.yAt(x)) * progress
                assertEquals(expected, between.yAt(x), 1e-4f, "at $x, progress $progress")
            }
        }
    }

    @Test
    fun twoLeftToRightCurvesShareTheirJoins() {
        // The knee joins at 0.4 and 0.6, the mixed curve at 0.2 and 0.6: both get the three of them.
        val morph = CurveMorph.prepare(CurveFixtures.knee(), CurveFixtures.mixed())

        assertEquals(4, morph.from.segmentCount)
        assertEquals(4, morph.to.segmentCount)
        for ((segment, join) in listOf(0.2f, 0.4f, 0.6f, 1f).withIndex()) {
            assertEquals(join, morph.from.x(morph.from.endPoint(segment)), 1e-5f)
            assertEquals(join, morph.to.x(morph.to.endPoint(segment)), 1e-5f)
        }
    }

    @Test
    fun aSegmentCutMoreThanOnceHasEveryJoinInItsPlace() {
        // One cubic segment across the width against four straight ones: it is cut at each of their three joins.
        val zigzag = CurveFixtures.build {
            moveTo(0f, 0f)
            lineTo(0.25f, 1f)
            lineTo(0.5f, 0f)
            lineTo(0.75f, 1f)
            lineTo(1f, 0f)
        }
        val morph = CurveMorph.prepare(CurveFixtures.cubic(), zigzag)

        assertEquals(4, morph.from.segmentCount)
        assertEquals(4, morph.to.segmentCount)
        for ((segment, join) in listOf(0.25f, 0.5f, 0.75f, 1f).withIndex()) {
            assertEquals(join, morph.from.x(morph.from.endPoint(segment)), 1e-5f, "the cubic's join $segment")
            assertEquals(join, morph.to.x(morph.to.endPoint(segment)), 1e-5f, "the zigzag's join $segment")
        }
    }

    @Test
    fun curvesOfDifferentWidthsAreMatchedAlongTheirOwnWidths() {
        // The narrow curve joins halfway along its width, the wide one a quarter along its own.
        val morph = CurveMorph.prepare(narrow(), wide())

        assertEquals(3, morph.from.segmentCount)
        assertEquals(3, morph.to.segmentCount)
        for ((segment, join) in listOf(0.35f, 0.5f, 0.8f).withIndex()) {
            assertEquals(join, morph.from.x(morph.from.endPoint(segment)), 1e-5f)
        }
        for ((segment, join) in listOf(0.25f, 0.5f, 1f).withIndex()) {
            assertEquals(join, morph.to.x(morph.to.endPoint(segment)), 1e-5f)
        }
    }

    @Test
    fun aGlideOfSixtyFramesMovesNoPointByMoreThanATwentiethOfTheLargestMove() {
        for ((from, to) in allPairs()) {
            val morph = CurveMorph.prepare(from, to)
            val segments = morph.from.segmentCount
            val size = segments * (FRACTIONS + 1)

            fun positions(progress: Float): FloatArray {
                morph.at(progress, frame)
                val shape = frame.toCurve()
                val positions = FloatArray(size * 2)
                for (segment in 0 until segments) {
                    for (step in 0..FRACTIONS) {
                        shape.pointAt(segment, step.toFloat() / FRACTIONS, positions, (segment * (FRACTIONS + 1) + step) * 2)
                    }
                }
                return positions
            }

            fun largestMove(first: FloatArray, second: FloatArray): Float {
                var largest = 0f
                for (index in 0 until size) {
                    largest = maxOf(largest, hypot(second[index * 2] - first[index * 2], second[index * 2 + 1] - first[index * 2 + 1]))
                }
                return largest
            }

            val whole = largestMove(positions(0f), positions(1f))
            assertTrue(whole > 0.05f, "the pair from $from to $to moves")
            var before = positions(0f)
            for (frameNumber in 1..FRAMES) {
                val now = positions(frameNumber.toFloat() / FRAMES)
                val moved = largestMove(before, now)
                assertTrue(moved <= whole / 20f, "frame $frameNumber moves a point by $moved of $whole from $from to $to")
                before = now
            }
        }
    }

    @Test
    fun twoLeftToRightCurvesStayLeftToRightAtEveryProgress() {
        for ((from, to) in leftToRightPairs()) {
            val morph = CurveMorph.prepare(from, to)
            assertTrue(morph.from.isLeftToRight)
            assertTrue(morph.to.isLeftToRight)
            for (frameNumber in 0..FRAMES) {
                morph.at(frameNumber.toFloat() / FRAMES, frame)
                assertTrue(frame.isLeftToRight, "progress $frameNumber/$FRAMES from $from to $to")
            }
        }
    }

    @Test
    fun aNewGlideStartsFromTheFrameOfTheOldOne() {
        CurveMorph.prepare(CurveFixtures.knee(), CurveFixtures.mixed()).at(0.4f, frame)
        val onScreen = frame.toCurve()

        val next = CurveMorph.prepare(onScreen, CurveFixtures.quad())

        assertTheSameShape(onScreen, next.from, "the glide that takes over")
        next.at(0f, frame)
        for (step in 0..40) {
            val x = step / 40f
            assertEquals(onScreen.yAt(x), frame.toCurve().yAt(x), 1e-4f, "at $x")
        }
    }

    @Test
    fun aCurveWithoutSegmentsGrowsOutOfItsPoint() {
        val dot = CurveFixtures.build { moveTo(0.5f, 0.25f) }
        val morph = CurveMorph.prepare(dot, CurveFixtures.knee())

        morph.at(0f, frame)
        assertEquals(3, frame.segmentCount)
        for (index in 0 until frame.pointCount) {
            assertEquals(0.5f, frame.x(index))
            assertEquals(0.25f, frame.y(index))
        }
        assertTheSameShape(CurveFixtures.knee(), morph.to, "the end of the glide from a point")
    }

    @Test
    fun anEmptyCurveGrowsOutOfTheOthersStart() {
        val empty = MutableCurve().toCurve()

        CurveMorph.prepare(empty, CurveFixtures.mixed()).at(0f, frame)
        assertEquals(3, frame.segmentCount)
        for (index in 0 until frame.pointCount) {
            assertEquals(0f, frame.x(index))
            assertEquals(0.2f, frame.y(index))
        }

        CurveMorph.prepare(CurveFixtures.mixed(), empty).at(1f, frame)
        for (index in 0 until frame.pointCount) {
            assertEquals(0f, frame.x(index))
            assertEquals(0.2f, frame.y(index))
        }

        frame.moveTo(1f, 1f)
        CurveMorph.prepare(empty, empty).at(0.5f, frame)
        assertEquals(0, frame.pointCount)
    }

    private companion object {
        const val FRAMES = 60
        const val FRACTIONS = 8

        /** What comparing a curve as 400 straight pieces per segment adds for a curve of the unit size. */
        const val SAMPLING = 2e-5f
    }
}
