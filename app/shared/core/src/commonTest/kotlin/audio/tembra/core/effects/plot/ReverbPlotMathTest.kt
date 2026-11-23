package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurvePoint
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectFixtures
import audio.tembra.core.effects.ReverbSettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What the reverb's plot draws (feature 013, spec FR-032, FR-037, SC-003; contracts/effect-dsp.md "Reverb": Curve,
 * Handles): level against time on the square-root axis: the plain sound as a bar at the left edge, the ring as 24
 * falling points from the pre-delay at the height Mix sets to the pre-delay plus Decay, the highs' fainter curve
 * ending sooner with Damping, and a dashed marker at the pre-delay.
 */
class ReverbPlotMathTest {

    private val frame = PlotFrame()

    private fun fill(settings: ReverbSettings) = ReverbPlot.fill(settings, frame)

    private fun ring(): Curve = frame.curves[0].toCurve()

    private fun highs(): Curve = frame.curves[1].toCurve()

    @Test
    fun theRingIsTheOraclesTwentyFourPointsFromThePreDelayToThePreDelayPlusDecay() {
        var worstTime = 0f
        var worstLevel = 0f
        for (case in EffectFixtures.reverbCases) {
            fill(PlotFixtures.reverb(case.values))

            assertEquals(2, frame.curveCount, case.name)
            val joins = PlotFixtures.joinsOf(ring())
            assertEquals(ReverbPlot.RING_POINTS, joins.size, case.name)
            assertEquals(24, ReverbPlot.RING_POINTS)
            for ((index, join) in joins.withIndex()) {
                val x = PlotAxis.time(case.ringSeconds[index].toFloat())
                worstTime = max(worstTime, abs(join.first - x))
                worstLevel = max(worstLevel, abs(join.second - case.level[index].toFloat()))
                assertEquals(x, join.first, EXACT, "${case.name}: the time of point $index")
                assertEquals(case.level[index].toFloat(), join.second, EXACT, "${case.name}: the level of point $index")
            }
            // The two ends, in the contract's words: from the pre-delay at the height Mix sets, to the pre-delay plus Decay.
            assertEquals(PlotAxis.time(case.ringStart.toFloat()), joins.first().first, EXACT, case.name)
            assertEquals(case.values[3], joins.first().second, EXACT, case.name)
            assertEquals(PlotAxis.time(case.ringEnd.toFloat()), joins.last().first, EXACT, case.name)
        }
        assertTrue(worstTime <= EXACT && worstLevel <= EXACT, "worst $worstTime in time, $worstLevel in level")
    }

    @Test
    fun theHighsEndSoonerWithDampingAtTheSameLevels() {
        for (case in EffectFixtures.reverbCases) {
            fill(PlotFixtures.reverb(case.values))

            val joins = PlotFixtures.joinsOf(highs())
            assertEquals(ReverbPlot.RING_POINTS, joins.size, case.name)
            for ((index, join) in joins.withIndex()) {
                assertEquals(PlotAxis.time(case.highsSeconds[index].toFloat()), join.first, EXACT, "${case.name}: the time of the highs' point $index")
                assertEquals(case.level[index].toFloat(), join.second, EXACT, "${case.name}: the level of the highs' point $index")
            }
            assertEquals(PlotAxis.time(case.highsEnd.toFloat()), joins.last().first, EXACT, case.name)
            val damping = case.values[2]
            val ringEnd = PlotFixtures.joinsOf(ring()).last().first
            if (damping > 0f) assertTrue(joins.last().first < ringEnd, "${case.name}: the highs end sooner") else assertEquals(ringEnd, joins.last().first, case.name)
        }
    }

    @Test
    fun atDampingZeroTheHighsLieOnTheRing() {
        fill(ReverbSettings(decaySeconds = 2.4f, preDelayMs = 35f, damping = 0f, mix = 0.38f))

        assertEquals(ring(), highs())
    }

    @Test
    fun theHighsNeverDecayInUnderATenthOfASecond() {
        fill(ReverbSettings(decaySeconds = 0.2f, preDelayMs = 0f, damping = 1f, mix = 0.5f))

        assertEquals(PlotAxis.time(0.1f), PlotFixtures.joinsOf(highs()).last().first, EXACT)
    }

    @Test
    fun bothCurvesOnlyFall() {
        for (case in EffectFixtures.reverbCases) {
            fill(PlotFixtures.reverb(case.values))

            for (curve in listOf(ring(), highs())) {
                assertTrue(curve.isLeftToRight, case.name)
                val heights = PlotFixtures.heightsAlong(curve)
                for (index in 1 until heights.size) {
                    assertTrue(heights[index] <= heights[index - 1] + 1e-7f, "${case.name}: the curve rises at sample $index")
                }
                if (case.values[3] > 0f) assertTrue(heights.last() < heights.first(), case.name)
            }
        }
    }

    @Test
    fun thePlainSoundIsABarAtTheLeftEdge() {
        for (case in EffectFixtures.reverbCases) {
            fill(PlotFixtures.reverb(case.values))

            assertEquals(1, frame.barCount, case.name)
            assertEquals(0f, frame.barX(0), case.name)
            assertEquals(0f, frame.barBase(0), case.name)
            assertEquals(1f - case.values[3], frame.barTip(0), EXACT, case.name)
            assertEquals(0f, frame.baseline, case.name)
        }
    }

    @Test
    fun aDashedMarkerStandsAtThePreDelay() {
        for (case in EffectFixtures.reverbCases) {
            fill(PlotFixtures.reverb(case.values))

            assertEquals(1, frame.markerCount, case.name)
            assertEquals(PlotAxis.time(case.ringStart.toFloat()), frame.markers[0], EXACT, case.name)
        }
        assertEquals("20 ms", ReverbPlot.markerLabel(ReverbSettings()))
        assertEquals("200 ms", ReverbPlot.markerLabel(ReverbSettings(preDelayMs = 200f)))
    }

    @Test
    fun theHandlesAreTheRingsEndTheMarkerAndTheRingsStart() {
        fill(ReverbSettings(decaySeconds = 1.8f, preDelayMs = 20f, damping = 0.4f, mix = 0.25f))

        assertEquals(3, frame.pointCount)
        assertEquals(3, frame.handleCount)
        // The ring's end, on the baseline.
        assertEquals(PlotAxis.time(1.82f), frame.pointX(0), EXACT)
        assertEquals(0f, frame.pointY(0))
        // The marker, held at the top of its line.
        assertEquals(PlotAxis.time(0.02f), frame.pointX(1), EXACT)
        assertEquals(1f, frame.pointY(1))
        // The ring's start, at the height Mix sets.
        assertEquals(PlotAxis.time(0.02f), frame.pointX(2), EXACT)
        assertEquals(0.25f, frame.pointY(2), EXACT)
    }

    /**
     * The marker's handle and the ring's start share the marker's line. The marker's keeps to the end of the line farther
     * from the ring's start, so the two are never nearer than half the plot's height and each can be taken hold of at
     * every Mix: at the top alone, the ring's start at 100 % would lie on it.
     */
    @Test
    fun theMarkersHandleStandsAtTheEndOfItsLineFartherFromTheRingsStart() {
        for (mix in listOf(0f, 0.25f, 0.5f)) {
            fill(ReverbSettings(preDelayMs = 80f, mix = mix))
            assertEquals(1f, frame.pointY(1), "the marker's handle at Mix $mix")
        }
        for (mix in listOf(0.51f, 0.8f, 1f)) {
            fill(ReverbSettings(preDelayMs = 80f, mix = mix))
            assertEquals(0f, frame.pointY(1), "the marker's handle at Mix $mix")
        }
        for (step in 0..100) {
            val mix = step / 100f
            fill(ReverbSettings(preDelayMs = 80f, mix = mix))
            assertEquals(frame.pointX(2), frame.pointX(1), "the two stand on the marker at Mix $mix")
            assertEquals(frame.markers[0], frame.pointX(1), "the marker's handle on its marker at Mix $mix")
            assertTrue(abs(frame.pointY(1) - frame.pointY(2)) >= 0.49f, "at Mix $mix the two handles are ${abs(frame.pointY(1) - frame.pointY(2))} of the height apart")
        }
        assertEquals(0.5f, ReverbPlot.MARKER_HANDLE_AT_TOP_UP_TO)
    }

    @Test
    fun everyRingFromTheShortestToTheLongestEndsInsideThePlot() {
        fill(ReverbSettings(decaySeconds = 10f, preDelayMs = 200f, damping = 0f, mix = 1f))
        assertTrue(PlotFixtures.joinsOf(ring()).last().first < 1f)

        fill(ReverbSettings(decaySeconds = 0.2f, preDelayMs = 0f, damping = 0f, mix = 1f))
        assertEquals(0f, PlotFixtures.joinsOf(ring()).first().first)
        assertTrue(PlotFixtures.joinsOf(ring()).last().first > 0.1f)
    }

    @Test
    fun thePlotHasNoGrid() {
        fill(ReverbSettings())

        assertEquals(0, frame.gridXCount)
        assertEquals(0, frame.gridYCount)
    }

    // --- The handles (contracts/effect-dsp.md "Handles"; spec FR-019, FR-032, FR-046, FR-066) --------------------------

    private val handles: List<PlotHandle> get() = ReverbPlot.handles(ReverbSettings())
    private val decay: PlotHandle get() = handles[0]
    private val preDelay: PlotHandle get() = handles[1]
    private val mix: PlotHandle get() = handles[2]

    @Test
    fun theHandlesAreDecaySidewaysPreDelaySidewaysAndMixUpAndDown() {
        assertEquals(listOf("decay", "preDelay", "mix"), handles.map { it.id })
        assertEquals(listOf(ReverbPlot.DECAY, ReverbPlot.PRE_DELAY, ReverbPlot.MIX), handles.map { it.id })
        assertSame(handles, ReverbPlot.handles(ReverbSettings(mix = 0.9f)))

        // The ring's end, along the baseline, as far as the shortest and the longest ring reach.
        assertSame(ReverbSettings.Decay, decay.horizontal)
        assertEquals(null, decay.vertical)
        assertEquals(CurvePoint(0.5f, 0f), decay.limit.apply(0.5f, 0.7f))
        assertEquals(CurvePoint(PlotAxis.time(0.2f), 0f), decay.limit.apply(0f, 0.7f))
        assertEquals(CurvePoint(PlotAxis.time(10.2f), 0f), decay.limit.apply(1f, -0.2f))

        // The marker, sideways over the 200 ms a pre-delay may take; its height is the frame's, which the limit leaves alone.
        assertSame(ReverbSettings.PreDelay, preDelay.horizontal)
        assertEquals(null, preDelay.vertical)
        assertEquals(CurvePoint(0.05f, 0.3f), preDelay.limit.apply(0.05f, 0.3f))
        assertEquals(CurvePoint(PlotAxis.time(0.2f), 0.3f), preDelay.limit.apply(0.6f, 0.3f))
        assertEquals(CurvePoint(0f, 1f), preDelay.limit.apply(-0.1f, 1f))

        // The ring's start, up and down.
        assertEquals(null, mix.horizontal)
        assertSame(ReverbSettings.Mix, mix.vertical)
        assertEquals(CurvePoint(0.3f, 1f), mix.limit.apply(0.3f, 1.5f))
        assertEquals(CurvePoint(0.3f, 0f), mix.limit.apply(0.3f, -0.5f))
    }

    @Test
    fun aDragOfTheRingsEndSetsDecay() {
        val before = ReverbSettings(decaySeconds = 1.8f, preDelayMs = 100f, damping = 0.4f, mix = 0.25f)

        val after = ReverbPlot.drag(before, decay, PlotAxis.time(3.1f), 0.6f)

        // The end stands at the pre-delay plus Decay.
        assertEquals(3f, after.decaySeconds, 1e-4f)
        assertEquals(before.copy(decaySeconds = after.decaySeconds), after, "only Decay changes")
        assertEquals(0.2f, ReverbPlot.drag(before, decay, 0f, 0f).decaySeconds)
        assertEquals(0.2f, ReverbPlot.drag(before, decay, -0.5f, 0f).decaySeconds)
        assertEquals(10f, ReverbPlot.drag(before, decay, 1f, 0f).decaySeconds)
    }

    @Test
    fun aDragOfTheMarkerSetsThePreDelay() {
        val before = ReverbSettings(decaySeconds = 1.8f, preDelayMs = 20f, damping = 0.4f, mix = 0.25f)

        val after = ReverbPlot.drag(before, preDelay, PlotAxis.time(0.08f), 0.2f)

        assertEquals(80f, after.preDelayMs, 1e-2f)
        assertEquals(before.copy(preDelayMs = after.preDelayMs), after, "only Pre-delay changes")
        assertEquals(0f, ReverbPlot.drag(before, preDelay, -0.2f, 1f).preDelayMs)
        assertEquals(200f, ReverbPlot.drag(before, preDelay, 0.7f, 1f).preDelayMs)
    }

    @Test
    fun aDragOfTheRingsStartSetsMix() {
        val before = ReverbSettings(decaySeconds = 1.8f, preDelayMs = 20f, damping = 0.4f, mix = 0.25f)

        val after = ReverbPlot.drag(before, mix, 0.9f, 0.62f)

        assertEquals(0.62f, after.mix)
        assertEquals(before.copy(mix = 0.62f), after, "only Mix changes")
        assertEquals(0f, ReverbPlot.drag(before, mix, 0f, -0.3f).mix)
        assertEquals(1f, ReverbPlot.drag(before, mix, 0f, 1.3f).mix)
    }

    @Test
    fun aDraggedHandleStandsUnderThePointer() {
        val before = ReverbSettings(decaySeconds = 1.8f, preDelayMs = 50f, damping = 0.4f, mix = 0.25f)

        fill(ReverbPlot.drag(before, decay, 0.6f, 0f))
        assertEquals(0.6f, frame.pointX(0), 1e-5f)

        fill(ReverbPlot.drag(before, preDelay, 0.1f, 1f))
        assertEquals(0.1f, frame.pointX(1), 1e-5f)

        fill(ReverbPlot.drag(before, mix, 0f, 0.7f))
        assertEquals(0.7f, frame.pointY(2), 1e-6f)
    }

    @Test
    fun aHandleOfAnotherPlotChangesNothing() {
        val settings = ReverbSettings()
        val other = DistortionPlot.handles(DistortionSettings()).first()

        assertSame(settings, ReverbPlot.drag(settings, other, 0.5f, 0.5f))
        assertSame(settings, ReverbPlot.step(settings, other, 1, 1))
        assertSame(settings, ReverbPlot.page(settings, other, 1, 1))
        assertEquals("", ReverbPlot.readout(settings, other))
    }

    @Test
    fun theLimitsHoldAPositionAsTheDragReadsIt() {
        val settings = ReverbSettings(decaySeconds = 2.4f, preDelayMs = 35f, damping = 0.45f, mix = 0.38f)
        for (handle in handles) {
            for (x in listOf(-0.4f, 0f, 0.07f, 0.37f, 0.95f, 1f, 1.3f)) {
                for (y in listOf(-0.3f, 0.2f, 0.75f, 1.4f)) {
                    val held = handle.limit.apply(x, y)
                    assertEquals(ReverbPlot.drag(settings, handle, held.x, held.y), ReverbPlot.drag(settings, handle, x, y), "$handle at $x, $y")
                }
            }
        }
    }

    @Test
    fun aStepIsAHundredthOfTheTravelForTheTimesAndOnePerCentForMix() {
        val settings = ReverbSettings(decaySeconds = 1.8f, preDelayMs = 20f, damping = 0.4f, mix = 0.25f)

        val decayTravel = ReverbSettings.Decay.travelOf(1.8f)
        assertEquals(ReverbSettings.Decay.valueOf(decayTravel + 0.01f), ReverbPlot.step(settings, decay, 1, 0).decaySeconds, 1e-4f)
        assertEquals(ReverbSettings.Decay.valueOf(decayTravel - 0.02f), ReverbPlot.step(settings, decay, -2, 0).decaySeconds, 1e-4f)
        assertEquals(settings, ReverbPlot.step(settings, decay, 0, 1))
        // Pre-delay's travel is 200 ms.
        assertEquals(22f, ReverbPlot.step(settings, preDelay, 1, 0).preDelayMs, 1e-3f)
        assertEquals(18f, ReverbPlot.step(settings, preDelay, -1, 0).preDelayMs, 1e-3f)
        assertEquals(settings, ReverbPlot.step(settings, preDelay, 0, -1))
        assertEquals(0.26f, ReverbPlot.step(settings, mix, 0, 1).mix, 1e-6f)
        assertEquals(0.24f, ReverbPlot.step(settings, mix, 0, -1).mix, 1e-6f)
        assertEquals(settings, ReverbPlot.step(settings, mix, 1, 0))
        val stepped = ReverbPlot.step(settings, decay, 1, 0)
        assertEquals(settings.copy(decaySeconds = stepped.decaySeconds), stepped, "only Decay changes")
    }

    @Test
    fun aPageIsATenthOfTheTravelForTheTimesAndTenPerCentForMix() {
        val settings = ReverbSettings(decaySeconds = 1.8f, preDelayMs = 20f, damping = 0.4f, mix = 0.25f)

        val decayTravel = ReverbSettings.Decay.travelOf(1.8f)
        assertEquals(ReverbSettings.Decay.valueOf(decayTravel + 0.1f), ReverbPlot.page(settings, decay, 1, 0).decaySeconds, 1e-4f)
        assertEquals(40f, ReverbPlot.page(settings, preDelay, 1, 0).preDelayMs, 1e-3f)
        assertEquals(0f, ReverbPlot.page(settings, preDelay, -1, 0).preDelayMs)
        assertEquals(0.35f, ReverbPlot.page(settings, mix, 0, 1).mix, 1e-6f)
        assertEquals(0.15f, ReverbPlot.page(settings, mix, 0, -1).mix, 1e-6f)
    }

    @Test
    fun thePlotIsDescribedByItsFourSettings() {
        assertEquals("Reverb: decay 1.8 s, pre-delay 20 ms, damping 40 %, mix 25 %", ReverbPlot.describe(ReverbSettings()))
        assertEquals(
            "Reverb: decay 8 s, pre-delay 80 ms, damping 15 %, mix 50 %",
            ReverbPlot.describe(ReverbSettings(decaySeconds = 8f, preDelayMs = 80f, damping = 0.15f, mix = 0.5f)),
        )
    }

    @Test
    fun theHandlesReadTheirSettingsAndThePointerTheTimeAndTheLevel() {
        val settings = ReverbSettings(decaySeconds = 2.4f, preDelayMs = 35f, damping = 0.45f, mix = 0.38f)

        assertEquals("2.4 s", ReverbPlot.readout(settings, decay))
        assertEquals("35 ms", ReverbPlot.readout(settings, preDelay))
        assertEquals("38 %", ReverbPlot.readout(settings, mix))
        // Spec FR-066: a time and a share are said as they read.
        assertEquals("2.4 s", ReverbPlot.words(settings, decay))
        assertEquals("35 ms", ReverbPlot.words(settings, preDelay))
        assertEquals("38 %", ReverbPlot.words(settings, mix))
        assertEquals("1.2 s · 25 %", ReverbPlot.hover(PlotAxis.time(1.2f), 0.25f))
        assertEquals("350 ms · 80 %", ReverbPlot.hover(PlotAxis.time(0.35f), 0.8f))
        assertEquals("0 ms · 0 %", ReverbPlot.hover(-0.2f, -0.1f))
        assertEquals("12 s · 100 %", ReverbPlot.hover(1.4f, 1.3f))
    }

    private companion object {
        /** "Exact" for a setting held in 32 bits (the fixtures' note): seven digits of a position between 0 and 1. */
        const val EXACT = 1e-6f
    }
}
