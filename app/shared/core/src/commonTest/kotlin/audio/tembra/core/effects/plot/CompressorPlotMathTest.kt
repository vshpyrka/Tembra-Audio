package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurvePoint
import audio.tembra.core.curve.SegmentKind
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.EffectFixtures
import audio.tembra.core.effects.EqSettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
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

    // --- The handles (contracts/effect-dsp.md "Handles"; spec FR-019, FR-029, FR-046, FR-066) --------------------------

    private val threshold: PlotHandle get() = CompressorPlot.handles(CompressorSettings())[0]
    private val ratio: PlotHandle get() = CompressorPlot.handles(CompressorSettings())[1]

    @Test
    fun theThresholdHandleMovesSidewaysAndTheRatioHandleUpAndDownAtTheRightEdge() {
        val handles = CompressorPlot.handles(CompressorSettings())

        assertEquals(listOf("threshold", "ratio"), handles.map { it.id })
        assertEquals(listOf(CompressorPlot.THRESHOLD, CompressorPlot.RATIO), handles.map { it.id })
        assertSame(CompressorSettings.Threshold, threshold.horizontal)
        assertEquals(null, threshold.vertical)
        assertEquals(CurvePoint(0.3f, 0.9f), threshold.limit.apply(0.3f, 0.9f))
        assertEquals(CurvePoint(0f, -0.4f), threshold.limit.apply(-0.2f, -0.4f))
        assertEquals(CurvePoint(1f, 0.5f), threshold.limit.apply(1.3f, 0.5f))
        assertEquals(null, ratio.horizontal)
        assertSame(CompressorSettings.Ratio, ratio.vertical)
        assertEquals(CurvePoint(1f, 0.6f), ratio.limit.apply(0.2f, 0.6f))
        assertEquals(CurvePoint(1f, 1f), ratio.limit.apply(0.2f, 1.6f))
        assertEquals(CurvePoint(1f, 0f), ratio.limit.apply(1.4f, -0.6f))
    }

    @Test
    fun theRatioHandleIsListedWhileTheThresholdIsAtMostMinusThreeDecibels() {
        assertEquals(listOf("threshold", "ratio"), CompressorPlot.handles(CompressorSettings(thresholdDb = -60f)).map { it.id })
        assertEquals(listOf("threshold", "ratio"), CompressorPlot.handles(CompressorSettings(thresholdDb = -3f)).map { it.id })
        assertEquals(listOf("threshold"), CompressorPlot.handles(CompressorSettings(thresholdDb = -2.9f)).map { it.id })
        assertEquals(listOf("threshold"), CompressorPlot.handles(CompressorSettings(thresholdDb = 0f)).map { it.id })
        assertEquals(-3f, CompressorPlot.RATIO_HANDLE_MAX_THRESHOLD_DB)
    }

    @Test
    fun aSidewaysDragSetsTheThreshold() {
        val before = CompressorSettings(thresholdDb = -18f, ratio = 4f, attackMs = 12f, releaseMs = 180f, kneeDb = 6f, makeupDb = 2f)

        val after = CompressorPlot.drag(before, threshold, at(-30f), 0.95f)

        assertEquals(-30f, after.thresholdDb, 1e-4f)
        assertEquals(before.copy(thresholdDb = after.thresholdDb), after, "only Threshold changes")
        assertEquals(-60f, CompressorPlot.drag(before, threshold, -0.3f, 0.5f).thresholdDb)
        assertEquals(0f, CompressorPlot.drag(before, threshold, 1.3f, 0.5f).thresholdDb)
    }

    @Test
    fun anUpAndDownDragSetsTheRatioWhoseCurveEndsUnderThePointer() {
        val settings = listOf(
            // The right end above the knee.
            CompressorSettings(thresholdDb = -18f, kneeDb = 6f, makeupDb = 0f),
            CompressorSettings(thresholdDb = -30f, kneeDb = 0f, makeupDb = 4f),
            // The right end inside the knee.
            CompressorSettings(thresholdDb = -6f, kneeDb = 24f, makeupDb = 0f),
        )
        for (before in settings) {
            for (wanted in listOf(1.5f, 2f, 4f, 10f, 20f)) {
                val y = at(CompressorCurve.outDb(0f, before.copy(ratio = wanted)))

                val after = CompressorPlot.drag(before.copy(ratio = 7f), ratio, 0.3f, y)

                assertEquals(wanted, after.ratio, wanted * 2e-3f, "$before")
                assertEquals(before.copy(ratio = after.ratio), after, "only Ratio changes")
            }
        }
    }

    @Test
    fun theRatioIsHeldBetweenOneAndTwenty() {
        val before = CompressorSettings(thresholdDb = -18f, ratio = 4f, kneeDb = 6f, makeupDb = 0f)

        // At the top the curve's end is the diagonal's: 1:1. At the bottom it would take more than 20:1.
        assertEquals(1f, CompressorPlot.drag(before, ratio, 1f, 1.2f).ratio, 1e-4f)
        assertEquals(1f, CompressorPlot.drag(before, ratio, 1f, 1f).ratio, 1e-4f)
        assertEquals(20f, CompressorPlot.drag(before, ratio, 1f, 0f).ratio, 1e-3f)
        assertEquals(20f, CompressorPlot.drag(before, ratio, 1f, -0.5f).ratio, 1e-3f)
    }

    @Test
    fun theRatioHandleDoesNothingWhileItIsNotOffered() {
        val settings = CompressorSettings(thresholdDb = -1f, ratio = 4f)

        assertSame(settings, CompressorPlot.drag(settings, ratio, 1f, 0.5f))
        assertSame(settings, CompressorPlot.step(settings, ratio, 0, 1))
        assertSame(settings, CompressorPlot.page(settings, ratio, 0, 1))
    }

    @Test
    fun aHandleOfAnotherPlotChangesNothing() {
        val settings = CompressorSettings()
        val other = EqPlot.handles(EqSettings.Default).first()

        assertSame(settings, CompressorPlot.drag(settings, other, 0.5f, 0.5f))
        assertSame(settings, CompressorPlot.step(settings, other, 1, 1))
        assertSame(settings, CompressorPlot.page(settings, other, 1, 1))
        assertEquals("", CompressorPlot.readout(settings, other))
    }

    @Test
    fun theLimitsHoldAPositionAsTheDragReadsIt() {
        val settings = CompressorSettings(thresholdDb = -24f, ratio = 3f, kneeDb = 8f, makeupDb = 5f)
        for (handle in CompressorPlot.handles(settings)) {
            for (x in listOf(-0.4f, 0f, 0.37f, 1f, 1.3f)) {
                for (y in listOf(-0.3f, 0.2f, 0.75f, 0.91f, 1.4f)) {
                    val held = handle.limit.apply(x, y)
                    assertEquals(CompressorPlot.drag(settings, handle, held.x, held.y), CompressorPlot.drag(settings, handle, x, y), "$handle at $x, $y")
                }
            }
        }
    }

    @Test
    fun aStepMovesTheThresholdByHalfADecibelAndTheRatioHandleByAHundredthOfItsTravel() {
        val settings = CompressorSettings(thresholdDb = -18f, ratio = 4f)

        assertEquals(-17.5f, CompressorPlot.step(settings, threshold, 1, 0).thresholdDb, 1e-5f)
        assertEquals(-19f, CompressorPlot.step(settings, threshold, -2, 0).thresholdDb, 1e-5f)
        assertEquals(settings, CompressorPlot.step(settings, threshold, 0, 1), "the threshold handle does not move up or down by keys")
        // The curve's right end falls as the ratio rises: a step up is a hundredth of the travel less ratio.
        val travel = CompressorSettings.Ratio.travelOf(4f)
        assertEquals(CompressorSettings.Ratio.valueOf(travel - 0.01f), CompressorPlot.step(settings, ratio, 0, 1).ratio, 1e-4f)
        assertEquals(CompressorSettings.Ratio.valueOf(travel + 0.01f), CompressorPlot.step(settings, ratio, 0, -1).ratio, 1e-4f)
        assertEquals(settings, CompressorPlot.step(settings, ratio, 1, 0), "the ratio handle does not move sideways")
        assertEquals(0f, CompressorPlot.step(CompressorSettings(thresholdDb = -0.2f), threshold, 1, 0).thresholdDb)
    }

    @Test
    fun aPageMovesTheThresholdBySixDecibelsAndTheRatioHandleByATenthOfItsTravel() {
        val settings = CompressorSettings(thresholdDb = -18f, ratio = 4f)

        assertEquals(-12f, CompressorPlot.page(settings, threshold, 1, 0).thresholdDb, 1e-5f)
        assertEquals(-24f, CompressorPlot.page(settings, threshold, -1, 0).thresholdDb, 1e-5f)
        val travel = CompressorSettings.Ratio.travelOf(4f)
        assertEquals(CompressorSettings.Ratio.valueOf(travel - 0.1f), CompressorPlot.page(settings, ratio, 0, 1).ratio, 1e-4f)
        assertEquals(CompressorSettings.Ratio.valueOf(travel + 0.1f), CompressorPlot.page(settings, ratio, 0, -1).ratio, 1e-4f)
    }

    @Test
    fun thePlotIsDescribedByWhatItsCurveShows() {
        assertEquals("Compressor: threshold −18 dB, ratio 4 to 1, knee 6 dB", CompressorPlot.describe(CompressorSettings()))
        assertEquals(
            "Compressor: threshold −20 dB, ratio 2.5 to 1, knee 12 dB, make-up 2 dB",
            CompressorPlot.describe(CompressorSettings(thresholdDb = -20f, ratio = 2.5f, kneeDb = 12f, makeupDb = 2f)),
        )
        assertEquals(
            "Compressor: threshold −6 dB, ratio 20 to 1, knee 0 dB",
            CompressorPlot.describe(CompressorSettings(thresholdDb = -6f, ratio = 20f, kneeDb = 0f)),
        )
    }

    @Test
    fun theHandlesReadTheirSettingsAndThePointerTheLevelInAndOut() {
        val settings = CompressorSettings(thresholdDb = -22f, ratio = 2.5f)

        assertEquals("−22.0dB", CompressorPlot.readout(settings, threshold))
        assertEquals("2.5:1", CompressorPlot.readout(settings, ratio))
        // Spec FR-066: said to a screen reader, the same values in words.
        assertEquals("−22 dB", CompressorPlot.words(settings, threshold))
        assertEquals("2.5 to 1", CompressorPlot.words(settings, ratio))
        assertEquals("", CompressorPlot.words(settings, EqPlot.handles(EqSettings.Default).first()))
        assertEquals("In −18.0dB · Out −13.5dB", CompressorPlot.hover(at(-18f), at(-13.5f)))
        assertEquals("In −60.0dB · Out +0.0dB", CompressorPlot.hover(0f, 1f))
    }

    private companion object {
        /** contracts/effect-dsp.md, "The oracle and the fixtures": within 0.01 dB. */
        const val TOLERANCE_DB = 0.01
    }
}
