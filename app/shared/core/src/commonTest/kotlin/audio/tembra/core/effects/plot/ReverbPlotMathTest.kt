package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.effects.EffectFixtures
import audio.tembra.core.effects.ReverbSettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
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
        // The marker, held at the plot's top.
        assertEquals(PlotAxis.time(0.02f), frame.pointX(1), EXACT)
        assertEquals(1f, frame.pointY(1))
        // The ring's start, at the height Mix sets.
        assertEquals(PlotAxis.time(0.02f), frame.pointX(2), EXACT)
        assertEquals(0.25f, frame.pointY(2), EXACT)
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

    private companion object {
        /** "Exact" for a setting held in 32 bits (the fixtures' note): seven digits of a position between 0 and 1. */
        const val EXACT = 1e-6f
    }
}
