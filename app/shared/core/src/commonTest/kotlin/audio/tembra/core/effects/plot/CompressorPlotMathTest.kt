package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.SegmentKind
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.EffectFixtures
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the compressor's plot draws (feature 013, spec FR-029, FR-037, SC-003; contracts/effect-dsp.md "Compressor":
 * Curve, Handles): the level going out against the level coming in, both from −60 to 0 dB, as a line, the knee as one
 * quadratic segment and a line, cut at the plot's top edge, with the dashed diagonal behind it.
 */
class CompressorPlotMathTest {

    private val frame = PlotFrame()

    private fun drawn(settings: CompressorSettings): Curve {
        CompressorPlot.fill(settings, frame)
        return frame.curves[0].toCurve()
    }

    /** The plot position of a level: both axes run from −60 dB at 0 to 0 dB at 1. */
    private fun at(db: Float): Float = PlotAxis.decibel(db, PlotAxis.LEVEL_LOW_DB, PlotAxis.LEVEL_HIGH_DB)

    private fun assertPoint(curve: Curve, point: Int, inDb: Float, outDb: Float, what: String) {
        assertEquals(at(inDb), curve.x(point), 1e-6f, "$what: x")
        assertEquals(at(outDb), curve.y(point), 1e-6f, "$what: y")
    }

    @Test
    fun theCurveIsALineTheKneeAsOneQuadraticAndALine() {
        val curve = drawn(CompressorSettings(thresholdDb = -18f, ratio = 4f, kneeDb = 6f, makeupDb = 0f))

        assertEquals(listOf(SegmentKind.Line, SegmentKind.Quad, SegmentKind.Line), PlotFixtures.kindsOf(curve))
        assertPoint(curve, 0, -60f, -60f, "the left end")
        assertPoint(curve, 1, -21f, -21f, "where the knee begins")
        assertPoint(curve, 2, -18f, -18f, "the knee's control point, at the threshold")
        assertPoint(curve, 3, -15f, -17.25f, "where the knee ends")
        assertPoint(curve, 4, 0f, -13.5f, "the right end")
    }

    @Test
    fun theKneesControlPointIsAtTheThresholdLiftedByTheMakeUp() {
        val curve = drawn(CompressorSettings(thresholdDb = -24f, ratio = 3f, kneeDb = 8f, makeupDb = 5f))

        assertEquals(listOf(SegmentKind.Line, SegmentKind.Quad, SegmentKind.Line), PlotFixtures.kindsOf(curve))
        assertPoint(curve, 0, -60f, -55f, "the left end")
        assertPoint(curve, 1, -28f, -23f, "where the knee begins")
        assertPoint(curve, 2, -24f, -19f, "the knee's control point")
        assertPoint(curve, 3, -20f, -24f + 4f / 3f + 5f, "where the knee ends")
        assertPoint(curve, 4, 0f, -24f + 24f / 3f + 5f, "the right end")
    }

    @Test
    fun aKneeOfZeroIsACornerBetweenTwoLines() {
        val curve = drawn(CompressorSettings(thresholdDb = -6f, ratio = 20f, kneeDb = 0f, makeupDb = 0f))

        assertEquals(listOf(SegmentKind.Line, SegmentKind.Line), PlotFixtures.kindsOf(curve))
        assertPoint(curve, 1, -6f, -6f, "the corner")
        assertPoint(curve, 2, 0f, -5.7f, "the right end")
    }

    @Test
    fun aKneeThatReachesPastThePlotIsDrawnAsThePartInside() {
        // Threshold 0 dB with a knee of 24 dB: the knee runs from −12 to +12 dB and the plot ends at 0.
        val wide = drawn(CompressorSettings(thresholdDb = 0f, ratio = 4f, kneeDb = 24f, makeupDb = 0f))
        assertEquals(listOf(SegmentKind.Line, SegmentKind.Quad), PlotFixtures.kindsOf(wide))
        assertEquals(1f, wide.x(wide.pointCount - 1))

        // Threshold −60 dB with a knee of 24 dB: the knee begins left of the plot.
        val low = drawn(CompressorSettings(thresholdDb = -60f, ratio = 4f, kneeDb = 24f, makeupDb = 0f))
        assertEquals(listOf(SegmentKind.Quad, SegmentKind.Line), PlotFixtures.kindsOf(low))
        assertEquals(0f, low.x(0))
    }

    @Test
    fun theCurveIsCutAtTheTopEdge() {
        // In the first line: the input plus 24 dB reaches 0 dB at −24 dB, before the knee.
        val early = drawn(CompressorSettings(thresholdDb = -18f, ratio = 4f, kneeDb = 6f, makeupDb = 24f))
        assertEquals(listOf(SegmentKind.Line), PlotFixtures.kindsOf(early))
        assertPoint(early, 1, -24f, 0f, "the cut in the first line")

        // In the knee.
        val inKnee = CompressorSettings(thresholdDb = -18f, ratio = 4f, kneeDb = 24f, makeupDb = 20f)
        val knee = drawn(inKnee)
        assertEquals(listOf(SegmentKind.Line, SegmentKind.Quad), PlotFixtures.kindsOf(knee))
        val cut = knee.pointCount - 1
        assertEquals(1f, knee.y(cut), 1e-6f)
        assertEquals(0f, CompressorCurve.outDb(PlotAxis.decibelAt(knee.x(cut), PlotAxis.LEVEL_LOW_DB, PlotAxis.LEVEL_HIGH_DB), inKnee), 1e-3f)

        // In the last line: −18 + (in + 18)/2 + 12 reaches 0 dB at −6 dB.
        val late = drawn(CompressorSettings(thresholdDb = -18f, ratio = 2f, kneeDb = 0f, makeupDb = 12f))
        assertEquals(listOf(SegmentKind.Line, SegmentKind.Line), PlotFixtures.kindsOf(late))
        assertPoint(late, 2, -6f, 0f, "the cut in the last line")
    }

    @Test
    fun theCurveIsTheOraclesForEveryCase() {
        var worst = 0.0
        for (case in EffectFixtures.compressorCases) {
            val curve = drawn(PlotFixtures.compressor(case.values))
            assertTrue(curve.isLeftToRight, case.name)
            for ((index, input) in EffectFixtures.compressorInputDb.withIndex()) {
                val out = PlotAxis.decibelAt(curve.yAt(at(input.toFloat())), PlotAxis.LEVEL_LOW_DB, PlotAxis.LEVEL_HIGH_DB)

                // Above the top edge nothing is drawn: the curve ends there.
                val expected = min(case.outputDb[index], 0.0)
                val off = abs(out - expected)
                worst = max(worst, off)
                assertTrue(off <= TOLERANCE_DB, "${case.name} at $input dB: $expected dB expected, drawn at $out")
            }
        }
        assertTrue(worst < 1e-3, "worst deviation $worst dB")
    }

    @Test
    fun theCurveIsTheGainComputersAtEverySetting() {
        val random = Random(29)
        repeat(300) {
            val settings = CompressorSettings(
                thresholdDb = -60f * random.nextFloat(),
                ratio = 1f + 19f * random.nextFloat(),
                kneeDb = if (it % 5 == 0) 0f else 24f * random.nextFloat(),
                makeupDb = if (it % 3 == 0) 0f else 24f * random.nextFloat(),
            )
            val curve = drawn(settings)
            assertTrue(curve.isLeftToRight, "$settings")
            assertEquals(0f, curve.x(0), "$settings")
            for (point in 0 until curve.pointCount) assertTrue(curve.y(point) <= 1f + 1e-6f, "$settings: point $point above the plot")
            for (step in 0..60) {
                val x = step / 60f
                val out = CompressorCurve.outDb(PlotAxis.decibelAt(x, PlotAxis.LEVEL_LOW_DB, PlotAxis.LEVEL_HIGH_DB), settings)
                val expected = min(1f, at(out))
                assertEquals(expected, curve.yAt(x), 2e-5f, "$settings at $x")
                assertEquals(expected, CompressorPlot.heightAt(settings, x), 1e-6f, "$settings at $x")
            }
        }
    }

    @Test
    fun theDashedDiagonalLiesBehindTheCurve() {
        drawn(CompressorSettings())

        assertEquals(2, frame.curveCount)
        val reference = frame.curves[1].toCurve()
        assertEquals(listOf(SegmentKind.Line), PlotFixtures.kindsOf(reference))
        assertEquals(listOf(0f to 0f, 1f to 1f), PlotFixtures.joinsOf(reference))
    }

    @Test
    fun theThresholdHandleSitsOnTheCurveAtTheThresholdAndTheRatioHandleAtItsRightEnd() {
        val settings = CompressorSettings(thresholdDb = -18f, ratio = 4f, kneeDb = 6f, makeupDb = 0f)

        val curve = drawn(settings)

        assertEquals(2, frame.pointCount)
        assertEquals(2, frame.handleCount)
        assertEquals(at(-18f), frame.pointX(0), 1e-6f)
        assertEquals(at(-18.5625f), frame.pointY(0), 1e-6f)
        assertEquals(curve.yAt(frame.pointX(0)), frame.pointY(0), 2e-5f)
        assertEquals(1f, frame.pointX(1))
        assertEquals(at(-13.5f), frame.pointY(1), 1e-6f)
    }

    @Test
    fun theRatioHandleIsOfferedWhileTheThresholdIsAtMostMinusThreeDecibels() {
        drawn(CompressorSettings(thresholdDb = -3f))
        assertEquals(2, frame.handleCount)
        assertEquals(2, frame.pointCount)

        drawn(CompressorSettings(thresholdDb = -2.5f))
        assertEquals(1, frame.handleCount)
        assertEquals(1, frame.pointCount)
        // Its place is kept behind the count, so a glide has where to move it from.
        assertEquals(1f, frame.pointX(1))
    }

    @Test
    fun aHandleLiftedPastTheTopStaysOnTheEdge() {
        drawn(CompressorSettings(thresholdDb = -6f, ratio = 2f, kneeDb = 0f, makeupDb = 24f))

        assertEquals(1f, frame.pointY(0))
        assertEquals(1f, frame.pointY(1))
    }

    @Test
    fun thePlotHasNoBarsMarkersOrGrid() {
        drawn(CompressorSettings())

        assertEquals(0, frame.barCount)
        assertEquals(0, frame.markerCount)
        assertEquals(0, frame.gridXCount)
        assertEquals(0, frame.gridYCount)
        assertEquals(0f, frame.baseline)
    }

    private companion object {
        /** contracts/effect-dsp.md, "The oracle and the fixtures": within 0.01 dB. */
        const val TOLERANCE_DB = 0.01
    }
}
