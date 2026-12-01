package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurvePoint
import audio.tembra.core.curve.SegmentKind
import audio.tembra.core.effects.EffectFixtures
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.ReverbSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What the equaliser's plot draws (feature 013, spec FR-025, FR-037, SC-003; contracts/effect-dsp.md "Parametric EQ":
 * Curve, Handles): the level of every sounding band at 241 pitches and at each band's own, drawn through those
 * points, with a node per band.
 *
 * The contract samples the level "at 241 frequencies (24 per octave) plus each band's own frequency". Drawn through
 * those points alone the curve misses spec SC-003's half decibel for narrow bands and for bands near 20 kHz (0.5 dB
 * for a bell of Q 12, 3.8 dB at 20 kHz, 6.4 dB on a narrow notch's flank), and the spec's criterion outranks the
 * plan's sampling: the curve keeps those points and is drawn through more of them where a band needs it
 * ([theDrawnCurveIsTrue]).
 */
class EqPlotMathTest {

    private val frame = PlotFrame()

    private fun drawn(settings: EqSettings): Curve {
        EqPlot.fill(settings, frame)
        return frame.curves[0].toCurve()
    }

    /** Where a level in dB is drawn, held at the plot's bottom and top edges: what is beyond them is not on screen. */
    private fun onThePlot(db: Float): Float = PlotAxis.decibel(db, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB).coerceIn(0f, 1f)

    /**
     * How far, in dB, [curve] is from the level of [settings] at its worst: at 2 000 positions across the plot and,
     * finer and finer, beside each band's own frequency, both held at the plot's edges.
     */
    private fun worstDeviation(settings: EqSettings, curve: Curve): Float {
        var worst = 0f
        fun probe(x: Float) {
            if (x < 0f || x > 1f) return
            val level = EqPlot.levelDb(settings, PlotAxis.frequencyAt(x))
            worst = max(worst, abs(curve.yAt(x).coerceIn(0f, 1f) - onThePlot(level)) * (PlotAxis.EQ_HIGH_DB - PlotAxis.EQ_LOW_DB))
        }
        for (step in 0..2000) probe(step / 2000f)
        for (band in settings.bands) {
            val centre = PlotAxis.frequency(band.frequencyHz)
            var offset = 3e-6f
            while (offset < 0.05f) {
                probe(centre - offset)
                probe(centre + offset)
                offset *= 1.3f
            }
        }
        return worst
    }

    /** The settings the drawn curve is held to the level with: the presets, each type at its extremes at seven pitches from edge to edge, and bands on top of each other. */
    private fun spread(): List<Pair<String, EqSettings>> = buildList {
        for (preset in EffectFixtures.eqPresets) add(preset.name to PlotFixtures.eq(preset.values))
        val flat = EqSettings.Default
        for (hz in listOf(20f, 27f, 440f, 1000f, 9000f, 17_500f, 20_000f)) {
            for (width in listOf(12f, 3f, 0.3f)) {
                add("a bell of +18 dB, Q $width at $hz Hz" to flat.withBand(1) { it.copy(frequencyHz = hz, gainDb = 18f, width = width) })
                add("a bell of −18 dB, Q $width at $hz Hz" to flat.withBand(1) { it.copy(frequencyHz = hz, gainDb = -18f, width = width) })
                add("a notch of Q $width at $hz Hz" to flat.withBand(1) { it.copy(type = EqBandType.Notch, frequencyHz = hz, width = width) })
            }
            add("a bell of +3 dB, Q 12 at $hz Hz" to flat.withBand(1) { it.copy(frequencyHz = hz, gainDb = 3f, width = 12f) })
            for (slope in EqSlope.entries) {
                add("a low cut at $hz Hz, $slope" to flat.withBand(1) { it.copy(type = EqBandType.LowCut, frequencyHz = hz, slope = slope) })
                add("a high cut at $hz Hz, $slope" to flat.withBand(1) { it.copy(type = EqBandType.HighCut, frequencyHz = hz, slope = slope) })
            }
            for (gain in listOf(18f, -18f)) {
                add("a low shelf of $gain dB at $hz Hz" to flat.withBand(1) { it.copy(type = EqBandType.LowShelf, frequencyHz = hz, gainDb = gain) })
                add("a high shelf of $gain dB at $hz Hz" to flat.withBand(1) { it.copy(type = EqBandType.HighShelf, frequencyHz = hz, gainDb = gain) })
            }
        }
        fun four(change: (Int, EqBand) -> EqBand): EqSettings {
            var settings = flat
            for (band in 0 until EqSettings.BANDS) settings = settings.withBand(band) { change(band, it) }
            return settings
        }
        val apart = listOf(100f, 1000f, 5000f, 16_000f)
        val close = listOf(980f, 1000f, 1020f, 1045f)
        add("four bells of +18 dB, Q 12 apart" to four { band, it -> it.copy(type = EqBandType.Bell, frequencyHz = apart[band], gainDb = 18f, width = 12f) })
        add("four bells of −18 dB, Q 12 apart" to four { band, it -> it.copy(type = EqBandType.Bell, frequencyHz = apart[band], gainDb = -18f, width = 12f) })
        add("four notches of Q 12 apart" to four { band, it -> it.copy(type = EqBandType.Notch, frequencyHz = apart[band], width = 12f) })
        add("four bells of +18 dB, Q 12 at one pitch" to four { _, it -> it.copy(type = EqBandType.Bell, frequencyHz = 3000f, gainDb = 18f, width = 12f) })
        add("four bells of −18 dB, Q 12 at one pitch" to four { _, it -> it.copy(type = EqBandType.Bell, frequencyHz = 3000f, gainDb = -18f, width = 12f) })
        add("four bells of Q 12 side by side, up and down" to four { band, it -> it.copy(type = EqBandType.Bell, frequencyHz = close[band], gainDb = if (band % 2 == 0) 18f else -18f, width = 12f) })
        add("four notches of Q 12 side by side" to four { band, it -> it.copy(type = EqBandType.Notch, frequencyHz = close[band], width = 12f) })
        add("a notch of Q 12 under three bells of +18 dB, Q 12 at one pitch" to four { band, it -> if (band == 0) it.copy(type = EqBandType.Notch, frequencyHz = 3000f, width = 12f) else it.copy(type = EqBandType.Bell, frequencyHz = 3000f, gainDb = 18f, width = 12f) })
        add("a notch of Q 12 under three bells of +18 dB, Q 0.3 at 18 kHz" to four { band, it -> if (band == 0) it.copy(type = EqBandType.Notch, frequencyHz = 18_000f, width = 12f) else it.copy(type = EqBandType.Bell, frequencyHz = 18_000f, gainDb = 18f, width = 0.3f) })
        add("four narrow bands at 20 kHz" to four { band, it -> it.copy(type = if (band == 0) EqBandType.Notch else EqBandType.Bell, frequencyHz = 20_000f - 400f * band, gainDb = 18f, width = 12f) })
        add("four narrow bands at 20 Hz" to four { band, it -> it.copy(type = if (band == 0) EqBandType.Notch else EqBandType.Bell, frequencyHz = 20f + 0.6f * band, gainDb = -18f, width = 12f) })
        add("both cuts of 24 dB/oct at 20 kHz and two shelves" to four { band, it ->
            when (band) {
                0 -> it.copy(type = EqBandType.LowCut, frequencyHz = 20_000f, slope = EqSlope.Db24)
                1 -> it.copy(type = EqBandType.HighCut, frequencyHz = 20_000f, slope = EqSlope.Db24)
                2 -> it.copy(type = EqBandType.HighShelf, frequencyHz = 19_000f, gainDb = 18f)
                else -> it.copy(type = EqBandType.LowShelf, frequencyHz = 19_500f, gainDb = -18f)
            }
        })
        val random = Random(1303)
        repeat(60) { index ->
            add("random $index" to four { _, it ->
                it.copy(
                    on = random.nextInt(8) != 0,
                    type = EqBandType.entries[random.nextInt(EqBandType.entries.size)],
                    frequencyHz = if (random.nextInt(6) == 0) listOf(20f, 20_000f)[random.nextInt(2)] else PlotAxis.frequencyAt(random.nextFloat()),
                    gainDb = if (random.nextInt(3) == 0) listOf(-18f, 18f)[random.nextInt(2)] else -18f + 36f * random.nextFloat(),
                    width = if (random.nextInt(3) == 0) 12f else 0.3f * 40f.pow(random.nextFloat()),
                    slope = EqSlope.entries[random.nextInt(2)],
                )
            })
        }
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

    /**
     * The filters are shaped evenly over `tan(ω/2)`, not over pitch: towards 20 kHz a shape is squeezed into a fifth
     * of the width it has lower down. From 8 kHz up the pitches are therefore completed, for every setting, by
     * pitches 24 to the octave on the filters' own scale.
     */
    @Test
    fun aboveEightKilohertzThePitchesStandAsCloseAsTheFiltersAreSqueezed() {
        val joins = PlotFixtures.joinsOf(drawn(EqSettings.Default)).map { it.first }

        assertEquals(EqPlot.GRID_POINTS + EqPlot.TOP_POINTS + EqSettings.BANDS, joins.size)
        val added = joins.filter { x -> (0 until EqPlot.GRID_POINTS).none { abs(it / 240f - x) < 1e-6f } && listOf(100f, 400f, 2500f, 8000f).none { abs(PlotAxis.frequency(it) - x) < 1e-6f } }
        assertEquals(EqPlot.TOP_POINTS, added.size)
        assertTrue(added.all { it > PlotAxis.frequency(7990f) && it < 1f }, "the added pitches lie between 8 and 20 kHz")
        // Evenly spaced on the filters' scale, ln tan(π·f / rate), a twenty-fourth of an octave apart.
        val scale = added.map { ln(tan(PI * PlotAxis.frequencyAt(it) / EqPlot.RATE)) }
        for (index in 1 until scale.size) assertEquals(ln(2.0) / 24.0, scale[index] - scale[index - 1], 1e-4, "step $index")
    }

    @Test
    fun aBandOnOneOfThePitchesAddsNoPoint() {
        val settings = EqSettings.Default
            .withBand(0) { it.copy(frequencyHz = 20f) }
            .withBand(1) { it.copy(frequencyHz = 632.45553f) }
            .withBand(3) { it.copy(frequencyHz = 20_000f) }

        val joins = PlotFixtures.joinsOf(drawn(settings))

        assertEquals(EqPlot.GRID_POINTS + EqPlot.TOP_POINTS + 1, joins.size)
        assertEquals(0f, joins.first().first)
        assertEquals(1f, joins.last().first)
    }

    @Test
    fun twoBandsAtOnePitchShareTheirPoint() {
        val settings = EqSettings.Default.withBand(2) { it.copy(frequencyHz = 400f, gainDb = 6f) }

        val curve = drawn(settings)

        assertEquals(EqPlot.GRID_POINTS + EqPlot.TOP_POINTS + 3, PlotFixtures.joinsOf(curve).size)
        assertTrue(curve.isLeftToRight)
    }

    /** A narrow band is a shape far finer than the pitches' spacing: the level is taken closer and closer beside its own frequency. */
    @Test
    fun aNarrowBandIsSampledCloserAndCloserBesideItsOwnFrequency() {
        val plain = PlotFixtures.joinsOf(drawn(EqSettings.Default.withBand(1) { it.copy(frequencyHz = 1000f) })).map { it.first }
        val centre = PlotAxis.frequency(1000f)

        for (narrow in listOf(
            EqSettings.Default.withBand(1) { it.copy(frequencyHz = 1000f, gainDb = 18f, width = 12f) },
            EqSettings.Default.withBand(1) { it.copy(type = EqBandType.Notch, frequencyHz = 1000f, width = 12f) },
        )) {
            val joins = PlotFixtures.joinsOf(drawn(narrow)).map { it.first }

            assertTrue(joins.size > plain.size + 8, "${joins.size} points for a narrow band, ${plain.size} without")
            assertTrue(joins.containsAll(plain), "every pitch of the plain curve is kept")
            val beside = joins.filter { it !in plain }
            assertTrue(beside.all { abs(it - centre) < 5f / 240f }, "the added pitches lie within five steps of the band")
            // On each side they step away from the band by half as much again each time.
            val above = beside.filter { it > centre }.map { it - centre }
            assertTrue(above.size >= 4)
            for (index in 1 until above.size) assertEquals(1.5f, above[index] / above[index - 1], 0.05f, "step $index above the band")
            assertEquals(above.size, beside.count { it < centre }, "as many below the band")
        }
    }

    @Test
    fun aWideBandNeedsNoMorePitchesThanThePlainCurve() {
        val plain = PlotFixtures.joinsOf(drawn(EqSettings.Default)).size

        for (settings in listOf(
            EqSettings.Default.withBand(1) { it.copy(gainDb = 12f, width = 1f) },
            EqSettings.Default.withBand(1) { it.copy(type = EqBandType.LowCut, slope = EqSlope.Db24) },
            EqSettings.Default.withBand(0) { it.copy(gainDb = -9f) }.withBand(3) { it.copy(gainDb = 6f) },
        )) {
            assertEquals(plain, PlotFixtures.joinsOf(drawn(settings)).size)
        }
    }

    /**
     * Spec SC-003 and FR-037: the curve on screen is the level, within half a decibel from 20 Hz to 20 kHz at every
     * setting. Held here to 0.3 dB against [EqPlot.levelDb] for the presets, every type at its narrowest and widest
     * from edge to edge, bands on top of each other and sixty random equalisers; where the level leaves the plot both
     * are held at its edge.
     *
     * Measured: a single band stays within 0.1 dB (a notch of Q 3 at 17.5 kHz is the worst), four bells of Q 12 and
     * 18 dB on one pitch within 0.16 dB, and the worst of all, 0.24 dB, is a notch of Q 12 under three full boosts at
     * 18 kHz, whose flank comes into the plot within a millionth of the plot's width of its own frequency.
     */
    @Test
    fun theDrawnCurveIsTrue() {
        var worst = 0f
        var worstOf = ""
        for ((name, settings) in spread()) {
            val curve = drawn(settings)
            assertTrue(curve.isLeftToRight, name)
            val joins = PlotFixtures.joinsOf(curve)
            assertTrue(joins.size <= EqPlot.MAX_POINTS, "$name: ${joins.size} points")
            for (index in 1 until joins.size) assertTrue(joins[index].first > joins[index - 1].first, "$name: point $index lies right of the one before")

            val deviation = worstDeviation(settings, curve)
            if (deviation > worst) {
                worst = deviation
                worstOf = name
            }
        }
        assertTrue(worst <= TRUE_TOLERANCE_DB, "the worst is $worst dB, for $worstOf")
    }

    @Test
    fun noEqualiserNeedsMorePointsThanAFrameHasRoomFor() {
        // Four of the narrowest notches where the pitches are squeezed most, each under the others' reach.
        var settings = EqSettings.Default
        for (band in 0 until EqSettings.BANDS) {
            settings = settings.withBand(band) { it.copy(type = EqBandType.Notch, frequencyHz = 11_000f + 2000f * band, width = 12f) }
        }

        val joins = PlotFixtures.joinsOf(drawn(settings))

        assertTrue(joins.size <= EqPlot.MAX_POINTS, "${joins.size} points")
        assertTrue(joins.size > EqPlot.GRID_POINTS + EqPlot.TOP_POINTS + 40)
        assertTrue(EqPlot.MAX_POINTS < 600, "a frame's curve stays small: ${EqPlot.MAX_POINTS} points")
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

    /**
     * A level is drawn no further than 6 dB beyond the plot's edges: what is further is not on screen, and a point a
     * hundred decibels down would bend the curve beside it.
     */
    @Test
    fun aNotchFallsOutOfThePlotAtItsOwnFrequencyAndIsDrawnNoFurtherThanSixDecibelsBeyondIt() {
        val settings = EqSettings.Default.withBand(1) { it.copy(type = EqBandType.Notch, frequencyHz = 1000f) }

        val curve = drawn(settings)

        val lowest = PlotAxis.decibel(-24f, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)
        assertEquals(lowest, curve.yAt(PlotAxis.frequency(1000f)), 1e-6f)
        for (point in 0 until curve.pointCount) assertTrue(curve.y(point) >= lowest - 1e-6f, "point $point at ${curve.y(point)}")
        assertEquals(-120f, EqPlot.levelDb(settings, 1000f), 0f)
    }

    @Test
    fun boostsOnTopOfEachOtherAreDrawnNoFurtherThanSixDecibelsAboveThePlot() {
        var settings = EqSettings.Default
        for (band in 0 until EqSettings.BANDS) settings = settings.withBand(band) { it.copy(type = EqBandType.Bell, frequencyHz = 1000f, gainDb = 18f, width = 1f) }

        val curve = drawn(settings)

        val highest = PlotAxis.decibel(24f, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)
        assertEquals(highest, curve.yAt(PlotAxis.frequency(1000f)), 1e-6f)
        for (point in 0 until curve.pointCount) assertTrue(curve.y(point) <= highest + 1e-6f, "point $point at ${curve.y(point)}")
        assertEquals(72f, EqPlot.levelDb(settings, 1000f), 1e-3f)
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
        assertEquals(EqPlot.GRID_POINTS + EqPlot.TOP_POINTS + EqSettings.BANDS - 1, curve.segmentCount)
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

    /** Spec FR-066, User Story 9 scenario 6: "band 3, 3.2 kilohertz, plus 4.2 decibels" is what a reader makes of these. */
    @Test
    fun aNodeSaysItsFrequencyAndItsGainOrSlopeInWords() {
        val handles = EqPlot.handles(cutsAndBells)

        assertEquals("80 Hz, 24 dB per octave", EqPlot.words(cutsAndBells, handles[0]))
        assertEquals("900 Hz", EqPlot.words(cutsAndBells, handles[1]))
        assertEquals("3.2 kHz, +4.2 dB", EqPlot.words(cutsAndBells, handles[2]))
        assertEquals("10 kHz, +1.5 dB", EqPlot.words(cutsAndBells, handles[3]))
        assertEquals("100 Hz, 0 dB", EqPlot.words(EqSettings.Default, node(0)))
        assertEquals("300 Hz, −2.5 dB", EqPlot.words(EqSettings.Default.withBand(1) { it.copy(frequencyHz = 300f, gainDb = -2.5f) }, node(1)))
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

        /** What the drawn curve is held to against the level itself: well inside SC-003's half decibel. */
        const val TRUE_TOLERANCE_DB = 0.3f
    }
}
