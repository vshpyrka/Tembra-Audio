package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.EffectFixtures
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the delay's plot draws (feature 013, spec FR-035, FR-037, SC-003; contracts/effect-dsp.md "Delay": Curve,
 * Handles): level against time, in beats when in time with the project and in seconds when free: the plain sound as a
 * bar at the left edge, echo n at n times the delay's time with the height `mix·feedback^(n − 1)`, left out from the
 * first that falls below 0.001, one falling curve through the tops, and with ping-pong the echoes on alternate sides
 * of a middle line.
 */
class DelayPlotMathTest {

    private val frame = PlotFrame()
    private val tempo = Tempo.Default
    private val four = TimeSignature.FourFour

    private fun fill(settings: DelaySettings, signature: TimeSignature = four) = DelayPlot.fill(settings, tempo, signature, frame)

    private fun tops(): Curve = frame.curves[0].toCurve()

    /** Where an echo that sounds [milliseconds] after the plain sound stands in [case]'s plot. */
    private fun positionOf(case: EffectFixtures.DelayCase, milliseconds: Double): Float =
        if (case.values[0] >= 0.5f) {
            PlotAxis.beats((milliseconds * case.tempoBpm / 60_000.0).toFloat())
        } else {
            PlotAxis.time((milliseconds / 1000.0).toFloat())
        }

    @Test
    fun theEchoesAreTheOraclesInTimeAndHeight() {
        var worstTime = 0f
        var worstHeight = 0f
        for (case in EffectFixtures.delayCases) {
            val settings = PlotFixtures.delay(case)
            DelayPlot.fill(settings, PlotFixtures.tempo(case), PlotFixtures.signature(case), frame)

            assertEquals(1 + case.echoCount, frame.barCount, "${case.name}: the plain sound and the echoes above the floor")
            for (echo in 1..case.echoCount) {
                val x = positionOf(case, case.echoMs[echo - 1])
                val height = abs(frame.barTip(echo) - frame.barBase(echo)) * (if (settings.pingPong) 2f else 1f)
                worstTime = max(worstTime, abs(frame.barX(echo) - x))
                worstHeight = max(worstHeight, abs(height - case.echoHeight[echo - 1].toFloat()))
                assertEquals(x, frame.barX(echo), EXACT, "${case.name}: the time of echo $echo")
                assertEquals(case.echoHeight[echo - 1].toFloat(), height, EXACT, "${case.name}: the height of echo $echo")
            }
        }
        assertTrue(worstTime <= EXACT && worstHeight <= EXACT, "worst $worstTime in time, $worstHeight in height")
    }

    @Test
    fun thePlainSoundIsABarAtTheLeftEdge() {
        fill(DelaySettings(mix = 0.3f))

        assertEquals(0f, frame.barX(0))
        assertEquals(0f, frame.barBase(0))
        assertEquals(0.7f, frame.barTip(0), EXACT)
        assertEquals(0f, frame.baseline)
    }

    @Test
    fun echoNStandsAtNTimesTheNoteWithTheHeightOfTheFeedbacksPower() {
        fill(DelaySettings(sync = true, note = NoteValue.Quarter, feedback = 0.5f, mix = 0.8f))

        assertEquals(7, frame.barCount)
        for (echo in 1..6) {
            assertEquals(PlotAxis.beats(echo.toFloat()), frame.barX(echo), EXACT, "echo $echo")
            assertEquals(0f, frame.barBase(echo), "echo $echo")
        }
        assertEquals(0.8f, frame.barTip(1), EXACT)
        assertEquals(0.4f, frame.barTip(2), EXACT)
        assertEquals(0.2f, frame.barTip(3), EXACT)
        assertEquals(0.025f, frame.barTip(6), EXACT)
    }

    @Test
    fun aNoteIsTwiceTheBeatsWhereTheSignatureCountsEighths() {
        fill(DelaySettings(sync = true, note = NoteValue.Quarter), TimeSignature.SixEight)

        assertEquals(PlotAxis.beats(2f), frame.barX(1), EXACT)
        assertEquals(PlotAxis.beats(4f), frame.barX(2), EXACT)
    }

    @Test
    fun aFreeTimeIsDrawnInSeconds() {
        fill(DelaySettings(sync = false, timeMs = 350f, feedback = 0.5f, mix = 0.4f))

        assertEquals(PlotAxis.time(0.35f), frame.barX(1), EXACT)
        assertEquals(PlotAxis.time(0.7f), frame.barX(2), EXACT)
        assertEquals(PlotAxis.time(2.1f), frame.barX(6), EXACT)
    }

    @Test
    fun anEchoBelowTheFloorAndEveryOneAfterItIsLeftOut() {
        // 0.5 · 0.1^(n − 1): 0.5, 0.05, 0.005, then 0.0005 under the floor of 0.001.
        fill(DelaySettings(feedback = 0.1f, mix = 0.5f))
        assertEquals(1 + 3, frame.barCount)

        fill(DelaySettings(feedback = 0f, mix = 0.5f))
        assertEquals(1 + 1, frame.barCount)

        fill(DelaySettings(feedback = 0.5f, mix = 0f))
        assertEquals(1, frame.barCount)
        assertEquals(1f, frame.barTip(0))
        assertEquals(0.001f, DelayPlot.ECHO_FLOOR)
        assertEquals(6, DelayPlot.MAX_ECHOES)
    }

    @Test
    fun anEchoLeftOutKeepsItsPlaceWithNoHeight() {
        fill(DelaySettings(sync = true, note = NoteValue.Quarter, feedback = 0f, mix = 0.5f))

        assertEquals(2, frame.barCount)
        for (echo in 2..6) {
            assertEquals(PlotAxis.beats(echo.toFloat()), frame.barX(echo), EXACT, "echo $echo")
            assertEquals(frame.barBase(echo), frame.barTip(echo), "echo $echo")
        }
    }

    @Test
    fun oneFallingCurveRunsThroughTheTops() {
        for (case in EffectFixtures.delayCases) {
            val settings = PlotFixtures.delay(case)
            DelayPlot.fill(settings, PlotFixtures.tempo(case), PlotFixtures.signature(case), frame)

            val curve = tops()
            val joins = PlotFixtures.joinsOf(curve)
            assertEquals(case.echoCount, joins.size, case.name)
            assertTrue(curve.isLeftToRight, case.name)
            for (echo in 1..case.echoCount) {
                val top = if (settings.pingPong) frame.baseline + abs(frame.barTip(echo) - frame.barBase(echo)) else frame.barTip(echo)
                assertEquals(frame.barX(echo), joins[echo - 1].first, case.name)
                assertEquals(top, joins[echo - 1].second, EXACT, case.name)
            }
            val heights = PlotFixtures.heightsAlong(curve)
            for (index in 1 until heights.size) {
                assertTrue(heights[index] <= heights[index - 1] + 1e-7f, "${case.name}: the curve rises at sample $index")
            }
        }
    }

    @Test
    fun inTimeWithTheProjectALineStandsOnEachBeat() {
        fill(DelaySettings(sync = true))

        assertEquals(8, frame.gridXCount)
        for (beat in 1..8) assertEquals(PlotAxis.beats(beat.toFloat()), frame.gridX[beat - 1], EXACT, "beat $beat")
        assertEquals(1f, frame.gridX[7])
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8"), DelayPlot.gridLabels(DelaySettings(sync = true)))
        assertEquals(0, frame.gridYCount)
    }

    @Test
    fun aFreeTimeIsLabelledInSeconds() {
        fill(DelaySettings(sync = false))

        val seconds = listOf(0.5f, 1f, 2f, 4f, 8f)
        assertEquals(seconds.size, frame.gridXCount)
        for ((index, second) in seconds.withIndex()) assertEquals(PlotAxis.time(second), frame.gridX[index], EXACT, "$second s")
        assertEquals(listOf("0.5 s", "1 s", "2 s", "4 s", "8 s"), DelayPlot.gridLabels(DelaySettings(sync = false)))
    }

    @Test
    fun withPingPongOddEchoesStandAboveAndEvenEchoesHangBelowAMiddleLine() {
        fill(DelaySettings(sync = true, note = NoteValue.Eighth, feedback = 0.5f, pingPong = true, mix = 0.8f))

        assertEquals(0.5f, frame.baseline)
        assertEquals(7, frame.barCount)
        for (echo in 1..6) {
            assertEquals(0.5f, frame.barBase(echo), "echo $echo stands on the middle line")
            if (echo % 2 == 1) assertTrue(frame.barTip(echo) > 0.5f, "echo $echo above") else assertTrue(frame.barTip(echo) < 0.5f, "echo $echo below")
        }
        // Each side has half the plot: a level of 0.8 reaches 0.4 above the line, the next of 0.4 reaches 0.2 below it.
        assertEquals(0.9f, frame.barTip(1), EXACT)
        assertEquals(0.3f, frame.barTip(2), EXACT)
        assertEquals(0.6f, frame.barTip(3), EXACT)
        // The plain sound is on both sides.
        assertEquals(0.4f, frame.barBase(0), EXACT)
        assertEquals(0.6f, frame.barTip(0), EXACT)
    }

    @Test
    fun withPingPongTheCurveThroughTheTopsIsMirroredBelowTheLine() {
        fill(DelaySettings(sync = true, note = NoteValue.Eighth, feedback = 0.5f, pingPong = true, mix = 0.8f))

        assertEquals(2, frame.curveCount)
        val above = PlotFixtures.joinsOf(tops())
        val below = PlotFixtures.joinsOf(frame.curves[1].toCurve())
        assertEquals(6, above.size)
        assertEquals(6, below.size)
        for (index in above.indices) {
            assertEquals(above[index].first, below[index].first, "echo ${index + 1}")
            assertEquals(1f - above[index].second, below[index].second, EXACT, "echo ${index + 1}")
        }
        assertEquals(0.9f, above[0].second, EXACT)
        assertEquals(0.7f, above[1].second, EXACT)

        fill(DelaySettings(pingPong = false))
        assertEquals(1, frame.curveCount)
    }

    @Test
    fun theHandlesAreTheFirstAndTheSecondEchosTops() {
        fill(DelaySettings(sync = true, note = NoteValue.Quarter, feedback = 0.5f, mix = 0.8f))

        assertEquals(2, frame.pointCount)
        assertEquals(2, frame.handleCount)
        assertEquals(frame.barX(1), frame.pointX(0))
        assertEquals(frame.barTip(1), frame.pointY(0))
        assertEquals(frame.barX(2), frame.pointX(1))
        assertEquals(frame.barTip(2), frame.pointY(1))
    }

    @Test
    fun theSecondHandleKeepsItsPlaceWhenItsEchoIsLeftOut() {
        fill(DelaySettings(sync = true, note = NoteValue.Quarter, feedback = 0f, mix = 0.8f))

        assertEquals(2, frame.handleCount)
        assertEquals(PlotAxis.beats(2f), frame.pointX(1), EXACT)
        assertEquals(0f, frame.pointY(1))

        fill(DelaySettings(sync = true, note = NoteValue.Quarter, feedback = 0f, pingPong = true, mix = 0.8f))
        assertEquals(0.5f, frame.pointY(1))
    }

    @Test
    fun thePlotHasNoMarkers() {
        fill(DelaySettings())

        assertEquals(0, frame.markerCount)
    }

    private companion object {
        /** "Exact" for a setting held in 32 bits (the fixtures' note): seven digits of a position between 0 and 1. */
        const val EXACT = 1e-6f
    }
}
