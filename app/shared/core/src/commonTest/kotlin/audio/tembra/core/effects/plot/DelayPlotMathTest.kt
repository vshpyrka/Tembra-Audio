package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.CurvePoint
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.EffectFixtures
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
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

    // --- The handles (contracts/effect-dsp.md "Handles"; spec FR-019, FR-035, FR-046, FR-066) --------------------------

    private val inTime = DelaySettings(sync = true, note = NoteValue.Quarter, timeMs = 350f, feedback = 0.5f, damping = 0.3f, pingPong = false, mix = 0.8f)
    private val free = inTime.copy(sync = false)
    private val byLength = NoteValue.entries.sortedBy { it.quarterNotes }

    private fun time(settings: DelaySettings, signature: TimeSignature = four): PlotHandle = DelayPlot.handles(settings, signature)[0]

    private fun feedback(settings: DelaySettings, signature: TimeSignature = four): PlotHandle = DelayPlot.handles(settings, signature)[1]

    @Test
    fun theHandlesAreTheTimeWithMixAndTheFeedback() {
        for (settings in listOf(inTime, free, inTime.copy(pingPong = true), free.copy(pingPong = true))) {
            val handles = DelayPlot.handles(settings, four)

            assertEquals(listOf("time", "feedback"), handles.map { it.id })
            assertEquals(listOf(DelayPlot.TIME, DelayPlot.FEEDBACK), handles.map { it.id })
            assertSame(DelaySettings.Time, handles[0].horizontal)
            assertSame(DelaySettings.Mix, handles[0].vertical)
            assertEquals(null, handles[1].horizontal)
            assertSame(DelaySettings.Feedback, handles[1].vertical)
            assertSame(handles, DelayPlot.handles(settings.copy(mix = 0.1f, feedback = 0.2f), four))
        }
    }

    @Test
    fun inTimeTheFirstEchoSnapsToTheTenNoteValues() {
        val limit = time(inTime).limit

        for (note in NoteValue.entries) {
            val x = PlotAxis.beats(note.beatsOf(four).toFloat())
            assertEquals(x, limit.apply(x + 0.001f, 0.4f).x, 1e-6f, note.label)
            assertEquals(0.4f, limit.apply(x + 0.001f, 0.4f).y)
        }
        // Far to the right of the longest note it stays on the longest, a half note of two beats.
        assertEquals(PlotAxis.beats(2f), limit.apply(1.2f, 1.3f).x, 1e-6f)
        assertEquals(1f, limit.apply(1.2f, 1.3f).y)
        assertEquals(0f, limit.apply(0.2f, -0.3f).y)
    }

    @Test
    fun whereTheSignatureCountsEighthsTheNoteValuesStandTwiceAsFarInBeats() {
        val limit = time(inTime, TimeSignature.SixEight).limit

        assertEquals(PlotAxis.beats(2f), limit.apply(PlotAxis.beats(2f) + 0.002f, 0.4f).x, 1e-6f, "a quarter note is two beats")
        assertEquals(PlotAxis.beats(4f), limit.apply(1f, 0.4f).x, 1e-6f, "a half note is four")
        assertSame(DelayPlot.handles(inTime, TimeSignature.SixEight), DelayPlot.handles(inTime, TimeSignature.SevenEight))
        assertSame(DelayPlot.handles(inTime, TimeSignature.FourFour), DelayPlot.handles(inTime, TimeSignature.ThreeFour))
    }

    @Test
    fun freeTheFirstEchoMovesFromOneMillisecondToTwoSeconds() {
        val limit = time(free).limit

        assertEquals(CurvePoint(0.2f, 0.4f), limit.apply(0.2f, 0.4f))
        assertEquals(CurvePoint(PlotAxis.time(0.001f), 0f), limit.apply(0f, -0.2f))
        assertEquals(CurvePoint(PlotAxis.time(2f), 1f), limit.apply(0.9f, 1.2f))
    }

    @Test
    fun withPingPongTheFirstEchoStaysAboveTheMiddleLineAndTheSecondBelowIt() {
        val settings = inTime.copy(pingPong = true)

        assertEquals(0.5f, time(settings).limit.apply(PlotAxis.beats(1f), 0.2f).y)
        assertEquals(0.8f, time(settings).limit.apply(PlotAxis.beats(1f), 0.8f).y)
        assertEquals(0.5f, feedback(settings).limit.apply(0.4f, 0.9f).y)
        assertEquals(0.3f, feedback(settings).limit.apply(0.4f, 0.3f).y)
        assertEquals(0f, feedback(settings).limit.apply(0.4f, -0.3f).y)
        // Without it both move over the whole height.
        assertEquals(0.2f, time(inTime).limit.apply(PlotAxis.beats(1f), 0.2f).y)
        assertEquals(0.9f, feedback(inTime).limit.apply(0.4f, 0.9f).y)
    }

    @Test
    fun inTimeASidewaysDragStepsThroughTheTenNoteValuesAndAnUpAndDownDragSetsMix() {
        val visited = mutableListOf<NoteValue>()
        for (step in 0..1000) {
            val after = DelayPlot.drag(inTime, time(inTime), step / 1000f, 0.6f, four)
            if (visited.lastOrNull() != after.note) visited += after.note
            assertEquals(inTime.copy(note = after.note, mix = 0.6f), after, "only the note value and Mix change")
        }
        assertEquals(byLength, visited, "from the shortest at the left to the longest at the right")

        for (note in NoteValue.entries) {
            val x = PlotAxis.beats(note.beatsOf(four).toFloat())
            assertEquals(note, DelayPlot.drag(inTime, time(inTime), x, 0.6f, four).note, note.label)
        }
        assertEquals(350f, DelayPlot.drag(inTime, time(inTime), 0.1f, 0.6f, four).timeMs, "the free time is kept")
    }

    @Test
    fun inTimeADragReadsTheNoteValuesAtTheSignaturesBeats() {
        val six = TimeSignature.SixEight
        val handle = time(inTime, six)

        assertEquals(NoteValue.Quarter, DelayPlot.drag(inTime.copy(note = NoteValue.Half), handle, PlotAxis.beats(2f), 0.5f, six).note)
        assertEquals(NoteValue.Half, DelayPlot.drag(inTime, handle, PlotAxis.beats(4f), 0.5f, six).note)
        assertEquals(NoteValue.Eighth, DelayPlot.drag(inTime, handle, PlotAxis.beats(1f), 0.5f, six).note)
    }

    @Test
    fun freeASidewaysDragSetsTheTime() {
        val after = DelayPlot.drag(free, time(free), PlotAxis.time(0.5f), 0.3f, four)

        assertEquals(500f, after.timeMs, 0.01f)
        assertEquals(free.copy(timeMs = after.timeMs, mix = 0.3f), after, "only the time and Mix change")
        assertEquals(NoteValue.Quarter, after.note, "the note value is kept")
        assertEquals(1f, DelayPlot.drag(free, time(free), 0f, 0.3f, four).timeMs)
        assertEquals(1f, DelayPlot.drag(free, time(free), -0.4f, 0.3f, four).timeMs)
        assertEquals(2000f, DelayPlot.drag(free, time(free), 1f, 0.3f, four).timeMs)
    }

    @Test
    fun mixIsHeldBetweenNothingAndAll() {
        assertEquals(0f, DelayPlot.drag(inTime, time(inTime), 0.35f, -0.2f, four).mix)
        assertEquals(1f, DelayPlot.drag(inTime, time(inTime), 0.35f, 1.2f, four).mix)
        // With ping-pong the first echo's side is the upper half.
        val pingPong = inTime.copy(pingPong = true)
        assertEquals(0.6f, DelayPlot.drag(pingPong, time(pingPong), 0.35f, 0.8f, four).mix, 1e-6f)
        assertEquals(0f, DelayPlot.drag(pingPong, time(pingPong), 0.35f, 0.3f, four).mix)
        assertEquals(1f, DelayPlot.drag(pingPong, time(pingPong), 0.35f, 1f, four).mix)
    }

    @Test
    fun aDragOfTheSecondEchoSetsTheFeedbackThatBringsItsTopUnderThePointer() {
        // Mix 0.8: a second echo at 0.4 is half of the first.
        val after = DelayPlot.drag(inTime.copy(feedback = 0.1f), feedback(inTime), 0.9f, 0.4f, four)

        assertEquals(0.5f, after.feedback, 1e-6f)
        assertEquals(inTime.copy(feedback = after.feedback), after, "only Feedback changes")
        assertEquals(0f, DelayPlot.drag(inTime, feedback(inTime), 0.5f, -0.2f, four).feedback)
        assertEquals(0.95f, DelayPlot.drag(inTime, feedback(inTime), 0.5f, 1f, four).feedback, "never more than 95 %")

        // With ping-pong the second echo hangs below the middle line at half the scale: 0.5 − 0.4·0.5.
        val pingPong = inTime.copy(pingPong = true, feedback = 0.1f)
        assertEquals(0.5f, DelayPlot.drag(pingPong, feedback(pingPong), 0.5f, 0.3f, four).feedback, 1e-6f)
        assertEquals(0f, DelayPlot.drag(pingPong, feedback(pingPong), 0.5f, 0.7f, four).feedback)
    }

    @Test
    fun withoutAFirstEchoTheSecondEchosHandleChangesNothing() {
        val silent = inTime.copy(mix = 0f)

        assertSame(silent, DelayPlot.drag(silent, feedback(silent), 0.5f, 0.4f, four))
    }

    @Test
    fun aDraggedHandleStandsUnderThePointer() {
        for (settings in listOf(free, free.copy(pingPong = true))) {
            fill(DelayPlot.drag(settings, time(settings), 0.25f, 0.75f, four))
            assertEquals(0.25f, frame.pointX(0), 1e-5f)
            assertEquals(0.75f, frame.pointY(0), 1e-6f)
        }
        fill(DelayPlot.drag(inTime, feedback(inTime), 0.5f, 0.3f, four))
        assertEquals(0.3f, frame.pointY(1), 1e-6f)
        val pingPong = inTime.copy(pingPong = true)
        fill(DelayPlot.drag(pingPong, feedback(pingPong), 0.5f, 0.35f, four))
        assertEquals(0.35f, frame.pointY(1), 1e-6f)
    }

    @Test
    fun aHandleOfAnotherPlotChangesNothing() {
        val other = ReverbPlot.handles(ReverbSettings()).last()

        assertSame(inTime, DelayPlot.drag(inTime, other, 0.5f, 0.5f, four))
        assertSame(inTime, DelayPlot.step(inTime, other, 1, 1))
        assertSame(inTime, DelayPlot.page(inTime, other, 1, 1))
        assertEquals("", DelayPlot.readout(inTime, other))
    }

    @Test
    fun theLimitsHoldAPositionAsTheDragReadsIt() {
        for (settings in listOf(inTime, free, inTime.copy(pingPong = true), free.copy(pingPong = true))) {
            for (signature in listOf(four, TimeSignature.SixEight)) {
                for (handle in DelayPlot.handles(settings, signature)) {
                    for (x in listOf(-0.4f, 0f, 0.005f, 0.19f, 0.37f, 0.6f, 1f, 1.3f)) {
                        for (y in listOf(-0.3f, 0.2f, 0.5f, 0.75f, 1.4f)) {
                            val held = handle.limit.apply(x, y)
                            assertEquals(
                                DelayPlot.drag(settings, handle, held.x, held.y, signature),
                                DelayPlot.drag(settings, handle, x, y, signature),
                                "$handle of $settings in ${signature.label} at $x, $y",
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun inTimeAStepSidewaysIsTheNextNoteValueByLength() {
        val handle = time(inTime)

        assertEquals(NoteValue.DottedQuarter, DelayPlot.step(inTime, handle, 1, 0).note)
        assertEquals(NoteValue.DottedEighth, DelayPlot.step(inTime, handle, -1, 0).note)
        assertEquals(NoteValue.Half, DelayPlot.step(inTime, handle, 2, 0).note)
        assertEquals(NoteValue.Half, DelayPlot.step(inTime, handle, 5, 0).note, "held at the longest")
        assertEquals(NoteValue.TripletSixteenth, DelayPlot.step(inTime, handle, -20, 0).note, "held at the shortest")
        var settings = inTime.copy(note = NoteValue.TripletSixteenth)
        val walked = mutableListOf(settings.note)
        repeat(9) {
            settings = DelayPlot.step(settings, handle, 1, 0)
            walked += settings.note
        }
        assertEquals(byLength, walked)
        assertEquals(inTime.copy(note = NoteValue.DottedQuarter), DelayPlot.step(inTime, handle, 1, 0), "only the note value changes")
        // Ten values over the travel: a page, a tenth of it, is one value as well.
        assertEquals(NoteValue.DottedQuarter, DelayPlot.page(inTime, handle, 1, 0).note)
        assertEquals(NoteValue.DottedEighth, DelayPlot.page(inTime, handle, -1, 0).note)
    }

    @Test
    fun freeAStepSidewaysIsAHundredthOfTheTimesTravelAndAPageATenth() {
        val handle = time(free)
        val travel = DelaySettings.Time.travelOf(350f)

        assertEquals(DelaySettings.Time.valueOf(travel + 0.01f), DelayPlot.step(free, handle, 1, 0).timeMs, 0.01f)
        assertEquals(DelaySettings.Time.valueOf(travel - 0.01f), DelayPlot.step(free, handle, -1, 0).timeMs, 0.01f)
        assertEquals(DelaySettings.Time.valueOf(travel + 0.1f), DelayPlot.page(free, handle, 1, 0).timeMs, 0.05f)
        assertEquals(NoteValue.Quarter, DelayPlot.step(free, handle, 1, 0).note)
    }

    @Test
    fun aStepUpOrDownIsOnePerCentOfMixOrOfFeedbackAndAPageTen() {
        assertEquals(0.81f, DelayPlot.step(inTime, time(inTime), 0, 1).mix, 1e-6f)
        assertEquals(0.79f, DelayPlot.step(inTime, time(inTime), 0, -1).mix, 1e-6f)
        assertEquals(0.9f, DelayPlot.page(inTime, time(inTime), 0, 1).mix, 1e-6f)
        assertEquals(0.51f, DelayPlot.step(inTime, feedback(inTime), 0, 1).feedback, 1e-6f)
        assertEquals(0.49f, DelayPlot.step(inTime, feedback(inTime), 0, -1).feedback, 1e-6f)
        assertEquals(0.6f, DelayPlot.page(inTime, feedback(inTime), 0, 1).feedback, 1e-6f)
        assertEquals(0.95f, DelayPlot.page(inTime.copy(feedback = 0.9f), feedback(inTime), 0, 1).feedback)
        assertEquals(inTime, DelayPlot.step(inTime, feedback(inTime), 1, 0), "the second echo's handle does not move sideways")
        val both = DelayPlot.step(inTime, time(inTime), 1, 1)
        assertEquals(inTime.copy(note = NoteValue.DottedQuarter, mix = both.mix), both)
    }

    @Test
    fun withPingPongTheSecondEchoHangsDownSoAStepUpShortensIt() {
        val pingPong = inTime.copy(pingPong = true)

        assertEquals(0.49f, DelayPlot.step(pingPong, feedback(pingPong), 0, 1).feedback, 1e-6f)
        assertEquals(0.51f, DelayPlot.step(pingPong, feedback(pingPong), 0, -1).feedback, 1e-6f)
        assertEquals(0.4f, DelayPlot.page(pingPong, feedback(pingPong), 0, 1).feedback, 1e-6f)
        // The first echo stands above the line: up is more Mix, as without ping-pong.
        assertEquals(0.81f, DelayPlot.step(pingPong, time(pingPong), 0, 1).mix, 1e-6f)
    }

    @Test
    fun thePlotIsDescribedByWhatItDraws() {
        assertEquals("Delay: time 1/4, feedback 35 %, mix 30 %", DelayPlot.describe(DelaySettings()))
        assertEquals(
            "Delay: time Dotted 1/8, feedback 40 %, mix 30 %, ping-pong",
            DelayPlot.describe(DelaySettings(note = NoteValue.DottedEighth, feedback = 0.4f, pingPong = true)),
        )
        assertEquals("Delay: time 110 ms, feedback 0 %, mix 35 %", DelayPlot.describe(DelaySettings(sync = false, timeMs = 110f, feedback = 0f, mix = 0.35f)))
    }

    @Test
    fun theHandlesReadTheirSettings() {
        assertEquals("1/4 · 80 %", DelayPlot.readout(inTime, time(inTime)))
        assertEquals("Triplet 1/8 · 80 %", DelayPlot.readout(inTime.copy(note = NoteValue.TripletEighth), time(inTime)))
        assertEquals("350 ms · 80 %", DelayPlot.readout(free, time(free)))
        assertEquals("50 %", DelayPlot.readout(inTime, feedback(inTime)))
        // Spec FR-066: said to a screen reader, the two values of the first echo apart.
        assertEquals("1/4, 80 %", DelayPlot.words(inTime, time(inTime)))
        assertEquals("350 ms, 80 %", DelayPlot.words(free, time(free)))
        assertEquals("50 %", DelayPlot.words(inTime, feedback(inTime)))
    }

    @Test
    fun thePointerReadsTheTimeAndTheLevelUnderIt() {
        assertEquals("1.5 beats · 30 %", DelayPlot.hover(inTime, PlotAxis.beats(1.5f), 0.3f))
        assertEquals("1 beat · 100 %", DelayPlot.hover(inTime, PlotAxis.beats(1f), 1.2f))
        assertEquals("4 beats · 0 %", DelayPlot.hover(inTime, PlotAxis.beats(4f), -0.1f))
        assertEquals("350 ms · 30 %", DelayPlot.hover(free, PlotAxis.time(0.35f), 0.3f))
        assertEquals("2.5 s · 30 %", DelayPlot.hover(free, PlotAxis.time(2.5f), 0.3f))
        // With ping-pong the level is read from the middle line, on the side the pointer is.
        val pingPong = inTime.copy(pingPong = true)
        assertEquals("2 beats · L 60 %", DelayPlot.hover(pingPong, PlotAxis.beats(2f), 0.8f))
        assertEquals("2 beats · R 40 %", DelayPlot.hover(pingPong, PlotAxis.beats(2f), 0.3f))
    }

    private companion object {
        /** "Exact" for a setting held in 32 bits (the fixtures' note): seven digits of a position between 0 and 1. */
        const val EXACT = 1e-6f
    }
}
