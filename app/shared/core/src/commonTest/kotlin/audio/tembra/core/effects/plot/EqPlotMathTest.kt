package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurvePoint
import audio.tembra.core.curve.SegmentKind
import audio.tembra.core.effects.EffectFixtures
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.ReverbSettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What the equaliser's plot draws (feature 013, spec FR-025, FR-037, SC-003; contracts/effect-dsp.md "Parametric EQ":
 * Curve, Handles): the level of every sounding band at 241 pitches and at each band's own, drawn through those
 * points, with a node per band.
 */
class EqPlotMathTest {

    private val frame = PlotFrame()

    private fun drawn(settings: EqSettings): Curve {
        EqPlot.fill(settings, frame)
        return frame.curves[0].toCurve()
    }

    private fun assertNode(band: Int, hz: Float, db: Float) {
        assertEquals(PlotAxis.frequency(hz), frame.pointX(band), 1e-6f, "x of node ${band + 1}")
        assertEquals(PlotAxis.decibel(db, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB), frame.pointY(band), 1e-6f, "y of node ${band + 1}")
    }

    @Test
    fun aFlatEqualiserIsDrawnAlongTheZeroDecibelLine() {
        val curve = drawn(EqSettings.Default)

        assertEquals(1, frame.curveCount)
        assertEquals(0.5f, frame.baseline)
        assertEquals(0f, curve.x(0))
        assertEquals(1f, curve.x(curve.pointCount - 1))
        for (point in 0 until curve.pointCount) assertEquals(0.5f, curve.y(point), 0f, "point $point")
    }

    @Test
    fun theCurvePassesThroughTwoHundredAndFortyOnePitchesAndEachBandsOwn() {
        val curve = drawn(EqSettings.Default)

        val joins = PlotFixtures.joinsOf(curve).map { it.first }
        assertEquals(EqPlot.GRID_POINTS + EqSettings.BANDS, joins.size)
        assertEquals(241, EqPlot.GRID_POINTS)
        for (segment in 0 until curve.segmentCount) assertEquals(SegmentKind.Cubic, curve.kind(segment))
        for (index in 1 until joins.size) assertTrue(joins[index] > joins[index - 1], "pitch $index lies right of the one before")
        for (step in 0 until EqPlot.GRID_POINTS) {
            val x = step / 240f
            assertTrue(joins.any { abs(it - x) < 1e-6f }, "the pitch at $x")
        }
        for (hz in listOf(100f, 400f, 2500f, 8000f)) {
            val x = PlotAxis.frequency(hz)
            assertTrue(joins.any { abs(it - x) < 1e-6f }, "the band at $hz Hz")
        }
    }

    @Test
    fun aBandOnOneOfThePitchesAddsNoPoint() {
        val settings = EqSettings.Default
            .withBand(0) { it.copy(frequencyHz = 20f) }
            .withBand(1) { it.copy(frequencyHz = 632.45553f) }
            .withBand(3) { it.copy(frequencyHz = 20_000f) }

        val joins = PlotFixtures.joinsOf(drawn(settings))

        assertEquals(EqPlot.GRID_POINTS + 1, joins.size)
        assertEquals(0f, joins.first().first)
        assertEquals(1f, joins.last().first)
    }

    @Test
    fun twoBandsAtOnePitchShareTheirPoint() {
        val settings = EqSettings.Default.withBand(2) { it.copy(frequencyHz = 400f, gainDb = 6f) }

        val curve = drawn(settings)

        assertEquals(EqPlot.GRID_POINTS + 3, PlotFixtures.joinsOf(curve).size)
        assertTrue(curve.isLeftToRight)
    }

    @Test
    fun everyBandHasANodeAtItsFrequencyAndGain() {
        val settings = PlotFixtures.eq(EffectFixtures.eqPresets.first { it.name == "Bass Boost" }.values)

        drawn(settings)

        assertEquals(4, frame.pointCount)
        assertEquals(4, frame.handleCount)
        assertNode(0, 90f, 6f)
        assertNode(1, 250f, -2f)
        assertNode(2, 2500f, 0f)
        assertNode(3, 8000f, 0f)
    }

    @Test
    fun aTypeWithoutAGainKeepsItsNodeOnTheZeroDecibelLine() {
        val settings = EqSettings.Default
            .withBand(0) { it.copy(type = EqBandType.LowCut, frequencyHz = 80f, gainDb = 9f, slope = EqSlope.Db24) }
            .withBand(1) { it.copy(type = EqBandType.Notch, frequencyHz = 900f, gainDb = -9f) }
            .withBand(3) { it.copy(type = EqBandType.HighCut, frequencyHz = 12_000f, gainDb = 3f) }

        drawn(settings)

        assertNode(0, 80f, 0f)
        assertNode(1, 900f, 0f)
        assertNode(2, 2500f, 0f)
        assertNode(3, 12_000f, 0f)
    }

    @Test
    fun aBandThatIsOffKeepsItsNodeAndLeavesTheCurve() {
        val settings = EqSettings.Default.withBand(1) { it.copy(on = false, gainDb = 12f) }

        val curve = drawn(settings)

        assertNode(1, 400f, 12f)
        for (point in 0 until curve.pointCount) assertEquals(0.5f, curve.y(point), 0f, "point $point")
    }

    @Test
    fun theLevelIsTheOraclesAtTheThirdOctaveFrequencies() {
        var worst = 0.0
        for (case in EffectFixtures.eqCases) {
            val settings = PlotFixtures.eq(case.values)
            for ((index, hz) in EffectFixtures.thirdOctaveHz.withIndex()) {
                val level = EqPlot.levelDb(settings, hz.toFloat())

                val off = abs(level - case.levelDb[index])
                worst = max(worst, off)
                assertTrue(off <= LEVEL_TOLERANCE_DB, "${case.name} at $hz Hz: ${case.levelDb[index]} dB expected, was $level")
            }
        }
        assertTrue(worst < 1e-3, "worst deviation $worst dB")
    }

    /**
     * The curve on screen, read between the points it is drawn through, wherever the level is inside the plot: the
     * default and the presets within 0.05 dB of the oracle, and every case, the narrowest bands included, within the
     * half decibel of spec SC-003. (A notch of Q 12 three hertz from a third-octave frequency is the worst: 0.24 dB.)
     */
    @Test
    fun theDrawnCurveIsTheOraclesAtTheThirdOctaveFrequencies() {
        val presets = EffectFixtures.eqPresets.map { it.name }
        var worstPreset = 0.0
        var worst = 0.0
        for (case in EffectFixtures.eqCases) {
            val curve = drawn(PlotFixtures.eq(case.values))
            assertTrue(curve.isLeftToRight, case.name)
            for ((index, hz) in EffectFixtures.thirdOctaveHz.withIndex()) {
                val expected = case.levelDb[index]
                if (expected < PlotAxis.EQ_LOW_DB) continue
                val level = PlotAxis.decibelAt(curve.yAt(PlotAxis.frequency(hz.toFloat())), PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)

                val off = abs(level - expected)
                worst = max(worst, off)
                if (case.name in presets) worstPreset = max(worstPreset, off)
                val tolerance = if (case.name in presets) LEVEL_TOLERANCE_DB else DRAWN_TOLERANCE_DB
                assertTrue(off <= tolerance, "${case.name} at $hz Hz: $expected dB expected, drawn at $level")
            }
        }
        assertTrue(worstPreset < 1e-3 && worst <= DRAWN_TOLERANCE_DB, "worst $worstPreset dB for a preset, $worst dB for any case")
    }

    /** Between its points a preset's curve stays on the level itself: a hundredth of a decibel at four thousand pitches. */
    @Test
    fun betweenItsPointsAPresetsCurveIsTheLevel() {
        var worst = 0f
        for (preset in EffectFixtures.eqPresets) {
            val settings = PlotFixtures.eq(preset.values)
            val curve = drawn(settings)
            for (step in 0..4000) {
                val x = step / 4000f
                val level = EqPlot.levelDb(settings, PlotAxis.frequencyAt(x))
                if (level < PlotAxis.EQ_LOW_DB) continue
                val off = abs(PlotAxis.decibelAt(curve.yAt(x), PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB) - level)
                worst = max(worst, off)
                assertTrue(off <= 0.01f, "${preset.name} at $x: $level dB, drawn $off dB away")
            }
        }
        assertTrue(worst <= 0.01f, "worst deviation $worst dB")
    }

    @Test
    fun aNarrowPeakIsDrawnToItsTop() {
        val settings = EqSettings.Default.withBand(1) { it.copy(frequencyHz = 1234f, gainDb = 18f, width = 12f) }

        val curve = drawn(settings)

        assertEquals(1f, curve.yAt(PlotAxis.frequency(1234f)), 1e-4f)
        // The curve never swings past the points it is drawn through.
        for (point in 0 until curve.pointCount) assertTrue(curve.y(point) <= 1f + 1e-6f && curve.y(point) >= 0.5f - 1e-6f, "point $point at ${curve.y(point)}")
    }

    @Test
    fun aNotchFallsToTheFloorAtItsOwnFrequency() {
        val settings = EqSettings.Default.withBand(1) { it.copy(type = EqBandType.Notch, frequencyHz = 1000f) }

        val curve = drawn(settings)

        val floor = PlotAxis.decibel(-120f, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)
        assertEquals(floor, curve.yAt(PlotAxis.frequency(1000f)), 1e-3f)
        assertEquals(-120f, EqPlot.levelDb(settings, 1000f), 0f)
    }

    @Test
    fun theGridHasTheSpecsPitchesAndLevels() {
        drawn(EqSettings.Default)

        assertEquals(5, frame.gridXCount)
        for ((index, hz) in listOf(20f, 100f, 1000f, 10_000f, 20_000f).withIndex()) {
            assertEquals(PlotAxis.frequency(hz), frame.gridX[index], 1e-6f, "the line at $hz Hz")
        }
        assertEquals(listOf("20 Hz", "100 Hz", "1 kHz", "10 kHz", "20 kHz"), EqPlot.gridLabels)
        assertEquals(5, frame.gridYCount)
        for ((index, db) in listOf(-12f, -6f, 0f, 6f, 12f).withIndex()) {
            assertEquals(PlotAxis.decibel(db, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB), frame.gridY[index], 1e-6f, "the line at $db dB")
        }
        assertEquals(0, frame.barCount)
        assertEquals(0, frame.markerCount)
    }

    @Test
    fun aFrameThatHeldAnotherPictureIsFilledAnew() {
        ReverbPlot.fill(ReverbSettings(), frame)

        val curve = drawn(EqSettings.Default)

        assertEquals(1, frame.curveCount)
        assertEquals(0, frame.barCount)
        assertEquals(0, frame.markerCount)
        assertEquals(4, frame.pointCount)
        assertEquals(EqPlot.GRID_POINTS + EqSettings.BANDS - 1, curve.segmentCount)
    }

    // --- The nodes (contracts/effect-dsp.md "Handles"; spec FR-019, FR-026, FR-027, FR-046, FR-066) --------------------

    private val cutsAndBells = EqSettings.Default
        .withBand(0) { it.copy(type = EqBandType.LowCut, frequencyHz = 80f, gainDb = 9f, slope = EqSlope.Db24) }
        .withBand(1) { it.copy(type = EqBandType.Notch, frequencyHz = 900f) }
        .withBand(2) { it.copy(frequencyHz = 3200f, gainDb = 4.2f) }
        .withBand(3) { it.copy(on = false, frequencyHz = 10_000f, gainDb = 1.5f) }

    private fun node(band: Int, settings: EqSettings = EqSettings.Default): PlotHandle = EqPlot.handles(settings)[band]

    @Test
    fun everyBandHasANodeThatSetsItsFrequencySidewaysAndItsGainUpAndDown() {
        val handles = EqPlot.handles(EqSettings.Default)

        assertEquals(listOf("band1", "band2", "band3", "band4"), handles.map { it.id })
        for ((band, handle) in handles.withIndex()) {
            assertEquals(EqPlot.nodeId(band), handle.id)
            assertSame(EqSettings.frequency(band), handle.horizontal)
            assertSame(EqSettings.gain(band), handle.vertical)
            // Limited to the plot.
            assertEquals(CurvePoint(0.3f, 0.8f), handle.limit.apply(0.3f, 0.8f))
            assertEquals(CurvePoint(0f, 1f), handle.limit.apply(-0.2f, 1.7f))
            assertEquals(CurvePoint(1f, 0f), handle.limit.apply(1.2f, -0.1f))
        }
        assertSame(handles, EqPlot.handles(EqSettings.Default.withBand(2) { it.copy(gainDb = 3f) }))
    }

    @Test
    fun theNodeOfATypeWithoutAGainMovesAlongTheZeroDecibelLineOnly() {
        val handles = EqPlot.handles(cutsAndBells)

        assertEquals(listOf("band1", "band2", "band3", "band4"), handles.map { it.id })
        for (band in 0..1) {
            assertSame(EqSettings.frequency(band), handles[band].horizontal)
            assertEquals(null, handles[band].vertical, "band ${band + 1}")
            assertEquals(CurvePoint(0.3f, 0.5f), handles[band].limit.apply(0.3f, 0.9f))
            assertEquals(CurvePoint(1f, 0.5f), handles[band].limit.apply(1.4f, 0.1f))
        }
        assertSame(EqSettings.gain(2), handles[2].vertical)
        assertSame(EqSettings.gain(3), handles[3].vertical, "a band that is off keeps its gain's direction")
    }

    @Test
    fun aDragSetsTheBandsFrequencyAndGainTogether() {
        val before = EqSettings.Default

        val after = EqPlot.drag(before, node(2), PlotAxis.frequency(3200f), PlotAxis.decibel(4.2f, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB))

        assertEquals(3200f, after.bands[2].frequencyHz, 0.5f)
        assertEquals(4.2f, after.bands[2].gainDb, 1e-4f)
        assertEquals(before.withBand(2) { after.bands[2] }, after, "the other bands stay")
        assertEquals(before.bands[2].copy(frequencyHz = after.bands[2].frequencyHz, gainDb = after.bands[2].gainDb), after.bands[2], "only frequency and gain change")
    }

    @Test
    fun aDragIsHeldInsideThePlot() {
        val low = EqPlot.drag(EqSettings.Default, node(1), -0.3f, -0.2f).bands[1]
        assertEquals(20f, low.frequencyHz)
        assertEquals(-18f, low.gainDb)

        val high = EqPlot.drag(EqSettings.Default, node(1), 1.3f, 1.2f).bands[1]
        assertEquals(20_000f, high.frequencyHz)
        assertEquals(18f, high.gainDb)
    }

    @Test
    fun aDragOfANodeWithoutAGainSetsItsFrequencyAndKeepsTheGainItHolds() {
        val after = EqPlot.drag(cutsAndBells, node(0, cutsAndBells), PlotAxis.frequency(120f), 0.9f)

        assertEquals(120f, after.bands[0].frequencyHz, 0.05f)
        assertEquals(9f, after.bands[0].gainDb)
        assertEquals(cutsAndBells.withBand(0) { it.copy(frequencyHz = after.bands[0].frequencyHz) }, after)
    }

    @Test
    fun theLimitHoldsAPositionAsTheDragReadsIt() {
        for (band in 0 until EqSettings.BANDS) {
            val handle = node(band, cutsAndBells)
            for (x in listOf(-0.4f, 0f, 0.37f, 1f, 1.3f)) {
                for (y in listOf(-0.3f, 0.2f, 0.5f, 0.91f, 1.4f)) {
                    val held = handle.limit.apply(x, y)
                    assertEquals(EqPlot.drag(cutsAndBells, handle, held.x, held.y), EqPlot.drag(cutsAndBells, handle, x, y), "band ${band + 1} at $x, $y")
                }
            }
        }
    }

    @Test
    fun aHandleOfAnotherPlotChangesNothing() {
        val other = ReverbPlot.handles(ReverbSettings()).first()

        assertSame(cutsAndBells, EqPlot.drag(cutsAndBells, other, 0.5f, 0.5f))
        assertSame(cutsAndBells, EqPlot.step(cutsAndBells, other, 1, 1))
        assertSame(cutsAndBells, EqPlot.page(cutsAndBells, other, 1, 1))
        assertEquals("", EqPlot.readout(cutsAndBells, other))
    }

    @Test
    fun aStepIsASemitoneSidewaysAndHalfADecibelUpOrDown() {
        val settings = EqSettings.Default.withBand(1) { it.copy(frequencyHz = 440f, gainDb = 3f) }
        val handle = node(1)

        assertEquals(466.16f, EqPlot.step(settings, handle, 1, 0).bands[1].frequencyHz, 0.01f)
        assertEquals(415.30f, EqPlot.step(settings, handle, -1, 0).bands[1].frequencyHz, 0.01f)
        assertEquals(3f, EqPlot.step(settings, handle, 1, 0).bands[1].gainDb)
        assertEquals(3.5f, EqPlot.step(settings, handle, 0, 1).bands[1].gainDb, 1e-5f)
        assertEquals(2f, EqPlot.step(settings, handle, 0, -2).bands[1].gainDb, 1e-5f)
        assertEquals(440f, EqPlot.step(settings, handle, 0, 1).bands[1].frequencyHz)
        val both = EqPlot.step(settings, handle, 1, 1)
        assertEquals(settings.withBand(1) { both.bands[1] }, both, "the other bands stay")
        // Held at the ends of the ranges.
        assertEquals(18f, EqPlot.step(settings.withBand(1) { it.copy(gainDb = 17.8f) }, handle, 0, 1).bands[1].gainDb)
        assertEquals(20f, EqPlot.step(settings.withBand(1) { it.copy(frequencyHz = 20.5f) }, handle, -1, 0).bands[1].frequencyHz)
    }

    @Test
    fun aPageIsAnOctaveSidewaysAndSixDecibelsUpOrDown() {
        val settings = EqSettings.Default.withBand(1) { it.copy(frequencyHz = 440f, gainDb = 3f) }
        val handle = node(1)

        assertEquals(880f, EqPlot.page(settings, handle, 1, 0).bands[1].frequencyHz, 0.01f)
        assertEquals(220f, EqPlot.page(settings, handle, -1, 0).bands[1].frequencyHz, 0.01f)
        assertEquals(9f, EqPlot.page(settings, handle, 0, 1).bands[1].gainDb, 1e-5f)
        assertEquals(-3f, EqPlot.page(settings, handle, 0, -1).bands[1].gainDb, 1e-5f)
    }

    @Test
    fun aStepUpOrDownLeavesANodeWithoutAGainAlone() {
        val handle = node(0, cutsAndBells)

        assertEquals(cutsAndBells, EqPlot.step(cutsAndBells, handle, 0, 1))
        assertEquals(cutsAndBells, EqPlot.page(cutsAndBells, handle, 0, -1))
        assertEquals(84.76f, EqPlot.step(cutsAndBells, handle, 1, 1).bands[0].frequencyHz, 0.01f)
        assertEquals(9f, EqPlot.step(cutsAndBells, handle, 1, 1).bands[0].gainDb)
    }

    @Test
    fun thePlotIsDescribedBandByBand() {
        assertEquals(
            "Parametric EQ: band 1 low shelf 100 Hz 0 dB, band 2 bell 400 Hz 0 dB, band 3 bell 2.5 kHz 0 dB, band 4 high shelf 8 kHz 0 dB",
            EqPlot.describe(EqSettings.Default),
        )
        assertEquals(
            "Parametric EQ: band 1 low cut 80 Hz 24 dB per octave, band 2 notch 900 Hz, band 3 bell 3.2 kHz 4.2 dB, band 4 off",
            EqPlot.describe(cutsAndBells),
        )
        assertEquals(
            "Parametric EQ: band 1 low shelf 100 Hz 0 dB, band 2 bell 300 Hz −2.5 dB, band 3 bell 2.5 kHz 0 dB, band 4 high cut 12 kHz 12 dB per octave",
            EqPlot.describe(
                EqSettings.Default
                    .withBand(1) { it.copy(frequencyHz = 300f, gainDb = -2.5f) }
                    .withBand(3) { it.copy(type = EqBandType.HighCut, frequencyHz = 12_000f) },
            ),
        )
    }

    @Test
    fun aNodeReadsItsFrequencyAndItsGainOrSlope() {
        val handles = EqPlot.handles(cutsAndBells)

        assertEquals("80 Hz · 24 dB/oct", EqPlot.readout(cutsAndBells, handles[0]))
        assertEquals("900 Hz", EqPlot.readout(cutsAndBells, handles[1]))
        assertEquals("3.2 kHz · +4.2dB", EqPlot.readout(cutsAndBells, handles[2]))
        assertEquals("10 kHz · +1.5dB", EqPlot.readout(cutsAndBells, handles[3]))
        assertEquals("100 Hz · +0.0dB", EqPlot.readout(EqSettings.Default, node(0)))
    }

    @Test
    fun thePointerReadsThePitchAndTheLevelChangeUnderIt() {
        assertEquals("1 kHz · +6.0dB", EqPlot.hover(PlotAxis.frequency(1000f), PlotAxis.decibel(6f, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)))
        assertEquals("20 Hz · −18.0dB", EqPlot.hover(0f, 0f))
        assertEquals("632 Hz · +0.0dB", EqPlot.hover(0.5f, 0.5f))
    }

    private companion object {
        /** contracts/effect-dsp.md, "The oracle and the fixtures": the plot within 0.05 dB of the oracle. */
        const val LEVEL_TOLERANCE_DB = 0.05

        /** Spec SC-003: the drawn curve within 0.5 dB of the measured response. */
        const val DRAWN_TOLERANCE_DB = 0.5
    }
}
