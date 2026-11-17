package audio.tembra.core.curve

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A curve as straight pieces that never leave it by more than the tolerance the caller states
 * (spec FR-040 g, FR-041; contracts/curve-toolkit.md §A, Figures). The fixtures are the unit curves at 400 units, the
 * size of a plot in pixels, so the tolerances 1, 0.25 and 0.05 are a pixel and fractions of one.
 */
class CurveFlattenTest {

    private val pieces = MutableCurve()

    private fun plotSized(curve: Curve): Curve = CurveFixtures.scaled(curve, PLOT_SIZE)

    /** The end points of the straight pieces as `x`, `y` pairs. */
    private fun vertices(): FloatArray = FloatArray(pieces.pointCount * 2) { index ->
        if (index % 2 == 0) pieces.x(index / 2) else pieces.y(index / 2)
    }

    @Test
    fun straightPiecesNeverLeaveTheCurveByMoreThanTheTolerance() {
        for (curve in CurveFixtures.all().map(::plotSized)) {
            val dense = CurveFixtures.sampled(curve, perSegment = 2_000)
            for (tolerance in floatArrayOf(1f, 0.25f, 0.05f)) {
                curve.flatten(tolerance, pieces)

                val row = vertices()
                val allowed = tolerance + SAMPLING
                for (segment in 0 until pieces.segmentCount) assertEquals(SegmentKind.Line, pieces.kind(segment))
                assertEquals(curve.x(0), row[0])
                assertEquals(curve.y(0), row[1])
                assertEquals(curve.x(curve.pointCount - 1), row[row.size - 2])
                assertEquals(curve.y(curve.pointCount - 1), row[row.size - 1])

                // The curve never leaves the pieces.
                var curveAway = 0f
                var index = 0
                while (index < dense.size) {
                    curveAway = maxOf(curveAway, CurveFixtures.distanceToPieces(dense[index], dense[index + 1], row))
                    index += 2
                }
                assertTrue(curveAway <= allowed, "the curve is $curveAway from its pieces at tolerance $tolerance: $curve")

                // The pieces never leave the curve: their ends lie on it and the points along them stay near it.
                var endsAway = 0f
                var piecesAway = 0f
                for (piece in 0 until pieces.segmentCount) {
                    val ax = row[piece * 2]
                    val ay = row[piece * 2 + 1]
                    val bx = row[piece * 2 + 2]
                    val by = row[piece * 2 + 3]
                    endsAway = maxOf(endsAway, CurveFixtures.distanceToPieces(ax, ay, dense))
                    for (quarter in 1..3) {
                        val x = ax + (bx - ax) * quarter / 4f
                        val y = ay + (by - ay) * quarter / 4f
                        piecesAway = maxOf(piecesAway, CurveFixtures.distanceToPieces(x, y, dense))
                    }
                }
                assertTrue(endsAway <= SAMPLING, "a piece starts $endsAway off $curve")
                assertTrue(piecesAway <= allowed, "a piece is $piecesAway from the curve at tolerance $tolerance: $curve")
            }
        }
    }

    @Test
    fun aFinerToleranceTakesMorePiecesAndTheirNumberIsTheSameOnEveryPlatform() {
        val counts = mapOf(
            CurveFixtures.cubic() to listOf(28, 56, 110),
            CurveFixtures.quad() to listOf(18, 36, 90),
            CurveFixtures.mixed() to listOf(31, 63, 138),
            CurveFixtures.loop() to listOf(32, 64, 128),
            CurveFixtures.knee() to listOf(6, 10, 18),
        )
        for ((curve, expected) in counts) {
            val measured = floatArrayOf(1f, 0.25f, 0.05f).map { tolerance ->
                plotSized(curve).flatten(tolerance, pieces)
                pieces.segmentCount
            }
            assertEquals(expected, measured, "pieces of $curve at 400 units")
            assertTrue(measured[0] < measured[1] && measured[1] < measured[2])
        }
    }

    @Test
    fun theToleranceIsInTheCurvesOwnUnits() {
        CurveFixtures.cubic().flatten(1f / PLOT_SIZE, pieces)
        val unitSized = pieces.segmentCount

        plotSized(CurveFixtures.cubic()).flatten(1f, pieces)

        assertEquals(unitSized, pieces.segmentCount)
    }

    @Test
    fun aStraightSegmentIsOnePiece() {
        val polyline = CurveFixtures.build {
            moveTo(0f, 0f)
            lineTo(10f, 5f)
            lineTo(20f, 0f)
            lineTo(20f, 30f)
        }

        polyline.flatten(0.01f, pieces)
        assertEquals(polyline, pieces.toCurve())

        // A cubic whose handles lie on its chord is as flat as a line.
        CurveFixtures.build {
            moveTo(0f, 0f)
            cubicTo(10f, 10f, 20f, 20f, 30f, 30f)
        }.flatten(0.01f, pieces)
        assertEquals(CurveFixtures.build { moveTo(0f, 0f); lineTo(30f, 30f) }, pieces.toCurve())
    }

    @Test
    fun aHandleBeyondTheEndOfTheChordIsNotFlat() {
        // Every point lies on one line, but the curve runs past its end and back: one piece would cut that off.
        val overshoot = CurveFixtures.build {
            moveTo(0f, 0f)
            cubicTo(-100f, 0f, 200f, 0f, 100f, 0f)
        }
        val dense = CurveFixtures.sampled(overshoot, perSegment = 2_000)

        overshoot.flatten(0.25f, pieces)

        assertTrue(pieces.segmentCount > 1)
        val row = vertices()
        var index = 0
        while (index < dense.size) {
            assertTrue(CurveFixtures.distanceToPieces(dense[index], dense[index + 1], row) <= 0.25f + SAMPLING)
            index += 2
        }
    }

    @Test
    fun theVerticesAreWrittenOverWhatTheTargetHeld() {
        pieces.set(CurveFixtures.mixed())

        CurveFixtures.line().flatten(0.5f, pieces)

        assertEquals(CurveFixtures.line(), pieces.toCurve())
    }

    @Test
    fun aCurveWithoutSegmentsFlattensToItsPointOrNothing() {
        CurveFixtures.build { moveTo(2f, 3f) }.flatten(1f, pieces)
        assertEquals(CurveFixtures.build { moveTo(2f, 3f) }, pieces.toCurve())

        MutableCurve().toCurve().flatten(1f, pieces)
        assertEquals(0, pieces.pointCount)
    }

    @Test
    fun aToleranceThatCannotBeReachedStopsAtTheDepthLimit() {
        CurveFixtures.cubic().flatten(Float.MIN_VALUE, pieces)

        // Sixteen halvings at most; fewer where a `Float` can no longer tell a part from its chord.
        assertTrue(pieces.segmentCount in 1_024..65_536, "${pieces.segmentCount} pieces")
    }

    @Test
    fun aToleranceThatIsNotPositiveIsRefused() {
        assertFailsWith<IllegalArgumentException> { CurveFixtures.cubic().flatten(0f, pieces) }
        assertFailsWith<IllegalArgumentException> { CurveFixtures.cubic().flatten(-1f, pieces) }
        assertFailsWith<IllegalArgumentException> { CurveFixtures.cubic().flatten(Float.NaN, pieces) }
    }

    private companion object {
        const val PLOT_SIZE = 400f

        /**
         * What the measurement itself adds: the curve is compared as 2 000 straight pieces per segment, which lie
         * within 0.0003 units of it at this size, and a `Float` near 400 resolves 0.00003.
         */
        const val SAMPLING = 1e-3f
    }
}
