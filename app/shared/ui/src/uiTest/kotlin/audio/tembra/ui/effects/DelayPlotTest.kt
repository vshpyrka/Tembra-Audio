package audio.tembra.ui.effects

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.plot.DelayPlot
import audio.tembra.core.effects.plot.PlotAxis
import audio.tembra.core.metronome.TimeSignature
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The delay's plot (feature 013, contracts/effects-ui.md "Tests", contracts/effect-dsp.md "Delay"; T087, T096; spec
 * FR-035, FR-066, FR-067): level against time, the plain sound as a bar at the left edge, each echo a bar at its time,
 * each lower than the one before, one curve through their tops; lines on the project's beats labelled in beats in time
 * with the project, seconds when free; with ping-pong the bars alternate above and below a middle line marked L and R.
 * Its description in words; the same picture in the miniature. Semantics before pixels; the pixels are read where the
 * plot mathematics puts the picture.
 *
 * The settings here are loud ones, so that six echoes stand tall: Mix 80 %, Feedback 70 %, a quarter note in 4/4.
 */
@OptIn(ExperimentalTestApi::class)
class DelayPlotTest : PlotTest(Loud, EffectsCopy.delay) {

    /** Where beat [beat] lies across the plot of a delay in time with the project. */
    private fun beat(beat: Float): Float = PlotAxis.beats(beat)

    /** The height of echo [echo], from 1, of [settings]. */
    private fun echo(settings: DelaySettings, echo: Int): Float {
        var height = settings.mix
        repeat(echo - 1) { height *= settings.feedback }
        return height
    }

    /** Whether something is written beside the middle line at the square's right end, above it or below. */
    private fun ComposeUiTest.isSideMarked(above: Boolean, image: PixelMap): Boolean {
        val corner = pixelOf(1f, 0.5f, image)
        val rows = if (above) (corner.y - dp(20.dp)).roundToInt()..(corner.y - dp(3.dp)).roundToInt() else (corner.y + dp(3.dp)).roundToInt()..(corner.y + dp(20.dp)).roundToInt()
        for (y in rows) {
            for (x in (corner.x - dp(12.dp)).roundToInt()..corner.x.roundToInt()) {
                if (image[x, y].isInk()) return true
            }
        }
        return false
    }

    @Test
    fun describesItsSettingsInWords() = runComposeUiTest {
        show(DelaySettings())
        setPlot()
        plot().assertContentDescriptionEquals("Delay: time 1/4, feedback 35 %, mix 30 %")
        runOnUiThread { show(DelaySettings(sync = false, timeMs = 350f, feedback = 0.5f, pingPong = true, mix = 0.4f)) }
        waitForIdle()
        plot().assertContentDescriptionEquals("Delay: time 350 ms, feedback 50 %, mix 40 %, ping-pong")
    }

    /** Spec FR-035: the plain sound's bar, a bar for each echo at its time, each lower by the feedback, one curve through the tops. */
    @Test
    fun drawsThePlainSoundABarForEachEchoAndOneCurveThroughTheirTops() = runComposeUiTest {
        setPlot()
        val image = picture()
        assertReferenceAt(0f, 0.1f, image, "the plain sound's bar")
        assertNoReferenceAt(0f, 0.4f, image, "above the plain sound's bar")
        // A quarter note in 4/4 is a beat: echo n stands on beat n, as high as the feedback leaves it.
        for (number in 1..6) {
            val height = echo(Loud, number)
            assertCurveAt(beat(number.toFloat()), height / 2f, image, "the middle of echo $number's bar")
            if (number > 1) assertNoCurveAt(beat(number.toFloat()), height + 0.12f, image, "above echo $number's bar")
        }
        assertNoCurveAt(beat(1.5f), 0.2f, image, "between the first two echoes")
        assertNoCurveAt(beat(7.5f), 0.05f, image, "after the sixth echo")
        // The curve through the tops, between two bars.
        for (at in listOf(2.5f, 3.5f, 4.5f)) assertCurveAt(beat(at), curveHeight(Loud, beat(at)), image, "the curve through the tops at beat $at")
    }

    /** Spec FR-035: in time with the project the plot carries lines on the project's beats and labels them in beats; free, in seconds. */
    @Test
    fun carriesBeatLinesInTimeWithTheProjectAndSecondLinesWhenFree() = runComposeUiTest {
        setPlot()
        var image = picture()
        assertTrue(colorAt(beat(7.5f), 0.6f, image).grid() < BARE, "a line between two beats")
        for (line in listOf(7f, 8f)) assertTrue(colorAt(beat(line), 0.6f, image).grid() > LINE, "no line on beat $line")
        for (line in 1..8) assertTrue(isLabelledUnder(beat(line.toFloat()), image), "beat $line is not labelled")
        val free = Loud.copy(sync = false, timeMs = 500f)
        runOnUiThread { show(free) }
        waitForIdle()
        image = picture()
        for (seconds in listOf(0.5f, 1f, 2f, 4f, 8f)) assertTrue(isLabelledUnder(PlotAxis.time(seconds), image), "$seconds s is not labelled")
        assertTrue(!isLabelledUnder(beat(7f), image), "beat 7 is still labelled on a free delay")
        assertTrue(colorAt(PlotAxis.time(8f), 0.6f, image).grid() > LINE, "no line at 8 s")
        assertTrue(colorAt(PlotAxis.time(6f), 0.6f, image).grid() < BARE, "a line at 6 s")
        // Half a second between echoes: the first stands at 0.5 s, the second at 1 s.
        assertCurveAt(PlotAxis.time(0.5f), echo(free, 1) / 2f, image, "the first echo of a free delay")
        assertCurveAt(PlotAxis.time(1f), echo(free, 2) / 2f, image, "the second echo of a free delay")
    }

    /** A note value is as long in beats as the signature makes it: a quarter note is two beats where the signature counts eighths. */
    @Test
    fun aNoteValueStandsWhereTheSignaturePutsIt() = runComposeUiTest {
        setPlot(signature = TimeSignature.SixEight)
        val image = picture()
        assertCurveAt(beat(2f), echo(Loud, 1) / 2f, image, "the first echo of a quarter note in 6/8")
        assertCurveAt(beat(4f), echo(Loud, 2) / 2f, image, "the second echo of a quarter note in 6/8")
        assertNoCurveAt(beat(1f), 0.1f, image, "on the first beat of 6/8")
    }

    /** Spec FR-035: with Ping-pong the bars alternate above and below a middle line marked L and R. */
    @Test
    fun withPingPongTheBarsAlternateAboveAndBelowAMiddleLineMarkedLAndR() = runComposeUiTest {
        setPlot()
        assertTrue(!isSideMarked(above = true, picture()) && !isSideMarked(above = false, picture()), "a side is marked without ping-pong")
        val pingPong = Loud.copy(pingPong = true)
        runOnUiThread { show(pingPong) }
        waitForIdle()
        val image = picture()
        // Each side at half the scale: the first echo above the line, the second below it.
        assertCurveAt(beat(1f), 0.5f + echo(Loud, 1) / 4f, image, "the first echo, above the middle line")
        assertNoCurveAt(beat(1f), 0.5f - echo(Loud, 1) / 4f, image, "the first echo below the middle line")
        assertCurveAt(beat(2f), 0.5f - echo(Loud, 2) / 4f, image, "the second echo, below the middle line")
        assertNoCurveAt(beat(2f), 0.5f + echo(Loud, 2) / 8f, image, "the second echo above the middle line")
        assertCurveAt(beat(3f), 0.5f + echo(Loud, 3) / 4f, image, "the third echo, above the middle line")
        // The curve through the tops above the line, and its mirror below as the second curve.
        val between = beat(2.5f)
        assertEquals(1f, curveHeight(pingPong, between) + curveHeight(pingPong, between, curve = 1), 1e-4f, "the second curve is not the first one's mirror")
        assertCurveAt(between, curveHeight(pingPong, between), image, "the curve through the tops")
        assertReferenceAt(between, curveHeight(pingPong, between, curve = 1), image, "the mirrored curve")
        // The middle line, and the plain sound across it.
        assertTrue(colorAt(beat(7.5f), 0.5f, image).grid() > LINE, "no middle line")
        assertTrue(colorAt(beat(7.5f), 0.3f, image).grid() < BARE, "a level line away from the middle")
        assertReferenceAt(0f, 0.5f + 0.05f, image, "the plain sound above the middle line")
        assertReferenceAt(0f, 0.5f - 0.05f, image, "the plain sound below the middle line")
        assertTrue(isSideMarked(above = true, image), "the left side is not marked above the middle line")
        assertTrue(isSideMarked(above = false, image), "the right side is not marked below the middle line")
    }

    /** The first echo that falls below the plot's floor and every one after it are left out. */
    @Test
    fun echoesBelowTheFloorAreLeftOut() = runComposeUiTest {
        val dying = DelaySettings(note = NoteValue.Quarter, feedback = 0f, mix = 0.8f)
        show(dying)
        setPlot()
        val image = picture()
        assertCurveAt(beat(1f), 0.4f, image, "the one echo")
        // The second echo's handle stands on the baseline; over it there is no bar.
        assertNoCurveAt(beat(2f), 0.15f, image, "a second echo without feedback")
        assertNoCurveAt(beat(3f), 0f, image, "a third echo without feedback")
        assertNoCurveAt(beat(1.5f), 0.4f, image, "a curve from a single echo")
    }

    private fun delay(settings: EffectSettings): DelaySettings = settings as DelaySettings

    /** Spec FR-035: the first echo's top sets the time sideways, from note value to note value in time with the project, and Mix up and down. */
    @Test
    fun theFirstEchosTopSetsTheTimeFromNoteToNoteAndMix() = runComposeUiTest {
        setPlot()
        // A quarter note stands on beat 1; a dotted quarter on beat 1.5 is the next to the right, a half note on beat 2 the one after.
        dragHandle(DelayPlot.TIME, beat(1.5f) - beat(1f), 0f, held = true)
        assertTimeAndMix(Loud.copy(note = NoteValue.DottedQuarter), adjusted.last(), "the first echo dragged onto beat 1.5")
        assertEquals(0, settled, "the drag settled while the finger was down")
        assertEquals(listOf(true), heldCalls)
        letGo(DelayPlot.TIME)
        assertEquals(1, settled)
        assertEquals(listOf(true, false), heldCalls)
        dragHandle(DelayPlot.TIME, beat(2f) - beat(1.5f), 0f)
        assertTimeAndMix(Loud.copy(note = NoteValue.Half), adjusted.last(), "the first echo dragged on to beat 2")
        // Every report on the way was one of the note values the finger passed: the handle never stood between two.
        val passed = setOf(NoteValue.Quarter, NoteValue.DottedQuarter, NoteValue.Half)
        assertTrue(adjusted.all { delay(it).sync && delay(it).note in passed }, "a drag sideways left the note values on its way: $adjusted")
        // Up and down is Mix.
        dragHandle(DelayPlot.TIME, 0f, -0.3f)
        assertTimeAndMix(Loud.copy(note = NoteValue.Half, mix = 0.5f), adjusted.last(), "the first echo's top three tenths of the plot lower", mixTolerance = 0.02f)
    }

    /** The first echo's handle sets the time and Mix together: [actual] is [expected] with its Mix within [mixTolerance], which the finger's place on the screen decides. */
    private fun assertTimeAndMix(expected: DelaySettings, actual: EffectSettings, what: String, mixTolerance: Float = 1e-3f) {
        assertNear(expected.mix, delay(actual).mix, mixTolerance, "$what: Mix")
        assertEquals(expected, delay(actual).copy(mix = expected.mix), what)
    }

    /** Spec FR-035: free, the first echo's top sets the time in milliseconds. */
    @Test
    fun freeTheFirstEchosTopSetsTheTimeInMilliseconds() = runComposeUiTest {
        val free = Loud.copy(sync = false, timeMs = 500f)
        show(free)
        setPlot()
        dragHandle(DelayPlot.TIME, 0.1f, 0f)
        val later = delay(adjusted.last())
        assertNear(PlotAxis.timeAt(PlotAxis.time(0.5f) + 0.1f) * 1000f, later.timeMs, 40f, "the free time with the first echo a tenth of the plot later")
        assertTimeAndMix(free.copy(timeMs = later.timeMs), later, "a drag sideways on a free delay")
    }

    /** Spec FR-035: the second echo's top sets Feedback when dragged up and down, and nothing else. */
    @Test
    fun theSecondEchosTopSetsFeedback() = runComposeUiTest {
        setPlot()
        // The second echo stands at Mix times Feedback: at 0.4 of the plot with Mix 80 % it is half.
        dragHandle(DelayPlot.FEEDBACK, 0.2f, -0.16f)
        val less = delay(adjusted.last())
        assertNear(0.5f, less.feedback, 0.02f, "Feedback with the second echo's top at 0.4")
        assertEquals(Loud.copy(feedback = less.feedback), less, "the drag changed more than Feedback")
        assertEquals(1, settled)
    }

    /** Spec FR-020: a drag that starts on the empty part of the plot scrolls the rack and changes nothing. */
    @Test
    fun aDragBesideTheHandlesScrollsTheRackAndChangesNothing() = runComposeUiTest {
        setPlot()
        dragEmptyPlot(0.15f, 0.5f)
        assertTrue(scroll.value > 0, "a drag on the empty plot did not scroll the rack")
        assertEquals(emptyList(), adjusted)
        assertEquals(0, settled)
        val scrolled = scroll.value
        dragHandle(DelayPlot.FEEDBACK, 0f, -0.2f)
        assertEquals(scrolled, scroll.value, "the rack scrolled under a held handle")
    }

    /** Spec FR-020: a double tap on a handle returns its settings to their defaults. */
    @Test
    fun aDoubleTapReturnsAHandlesSettingsToTheirDefaults() = runComposeUiTest {
        val set = Loud.copy(note = NoteValue.Half)
        show(set)
        setPlot()
        handle(DelayPlot.TIME).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(listOf<EffectSettings>(set.copy(note = NoteValue.Quarter, mix = 0.3f)), chosen, "the first echo returns to a quarter note at Mix 30 %")
        handle(DelayPlot.FEEDBACK).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(set.copy(note = NoteValue.Quarter, mix = 0.3f, feedback = 0.35f), chosen.last())
        assertEquals(emptyList(), adjusted)
        assertEquals(0, settled)
    }

    /** Spec FR-046, FR-066: a held or focused handle shows its value beside it; the first echo offers Mix as two named actions. */
    @Test
    fun theHandlesAreNamedAndShowTheirValues() = runComposeUiTest {
        setPlot()
        handle(DelayPlot.TIME)
            .assertContentDescriptionEquals("Track 1, Delay, Time")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1/4 · 80 %"))
        handle(DelayPlot.FEEDBACK)
            .assertContentDescriptionEquals("Track 1, Delay, Feedback")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "70 %"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
        val actions = handle(DelayPlot.TIME).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Raise mix", "Lower mix"), actions.map { it.label })
        runOnUiThread { actions.last().action() }
        waitForIdle()
        assertNear(0.79f, delay(adjusted.last()).mix, 1e-4f, "Mix after the action that lowers it")
        readoutOf(DelayPlot.FEEDBACK).assertDoesNotExist()
        handle(DelayPlot.FEEDBACK).performTouchInput { down(center) }
        waitForIdle()
        readoutOf(DelayPlot.FEEDBACK).assertTextEquals("70 %")
        handle(DelayPlot.FEEDBACK).performTouchInput { up() }
        waitForIdle()
        readoutOf(DelayPlot.FEEDBACK).assertDoesNotExist()
        handle(DelayPlot.TIME).requestFocus()
        waitForIdle()
        readoutOf(DelayPlot.TIME).assertTextEquals("1/4 · 79 %")
    }

    /** Spec FR-019, FR-065: Left and Right walk the note values by their length, Up and Down step Mix and Feedback by one per cent. */
    @Test
    fun theKeysStepTheHandles() = runComposeUiTest {
        setPlot()
        handle(DelayPlot.TIME).requestFocus()
        handle(DelayPlot.TIME).performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals(Loud.copy(note = NoteValue.DottedQuarter), adjusted.last(), "the next longer note value")
        handle(DelayPlot.TIME).performKeyInput { pressKey(Key.DirectionLeft) }
        handle(DelayPlot.TIME).performKeyInput { pressKey(Key.DirectionLeft) }
        assertEquals(Loud.copy(note = NoteValue.DottedEighth), adjusted.last(), "the next shorter note value")
        handle(DelayPlot.TIME).performKeyInput { pressKey(Key.DirectionUp) }
        assertNear(0.81f, delay(adjusted.last()).mix, 1e-4f, "Mix after Up")
        handle(DelayPlot.FEEDBACK).requestFocus()
        handle(DelayPlot.FEEDBACK).performKeyInput { pressKey(Key.DirectionDown) }
        assertNear(0.69f, delay(adjusted.last()).feedback, 1e-4f, "Feedback after Down")
        assertEquals(5, stepSettled)
        assertEquals(0, settled)
    }

    /** Spec FR-044: a mode chip's jump glides from the shape on screen. */
    @Test
    fun aJumpOfTheSettingsGlides() = runComposeUiTest {
        setPlot()
        assertGlidesTo(Loud.copy(pingPong = true), beat(2.5f))
    }

    /** Spec FR-048: under reduce motion the new shape is shown at once. */
    @Test
    fun underReduceMotionAJumpIsShownAtOnce() = runComposeUiTest {
        setPlot(reduceMotion = true)
        assertShowsAtOnce(Loud.copy(pingPong = true), beat(2.5f))
    }

    /** Spec FR-043: while a knob of the card is held the curve follows it in the same frame. */
    @Test
    fun whileAControlOfTheCardIsHeldThePlotFollowsAtOnce() = runComposeUiTest {
        setPlot()
        cardHeld = true
        assertShowsAtOnce(Loud.copy(pingPong = true), beat(2.5f))
    }

    /** Spec FR-045: an opening card draws its echoes in from none: each bar grows where it belongs. */
    @Test
    fun anOpeningCardDrawsItsEchoesInFromNone() = runComposeUiTest {
        val third = echo(Loud, 3)
        mainClock.autoAdvance = false
        setPlot()
        repeat(2) { mainClock.advanceTimeByFrame() }
        val first = drawnTop(beat(3f), picture())
        assertTrue(first.isNaN() || first < third * 0.25f, "the card opened with its third echo at $first")
        mainClock.advanceTimeBy(DURATION_MILLIS / 2)
        val middle = drawnTop(beat(3f), picture())
        assertTrue(middle > third * 0.2f && middle < third * 0.8f, "half the standard time after opening the third echo's bar reaches $middle of $third")
        mainClock.advanceTimeBy(DURATION_MILLIS)
        assertNear(third, drawnTop(beat(3f), picture()), HEIGHT_TOLERANCE, "the third echo's bar after the draw-in")
    }

    /** Spec FR-046: under a hovering pointer the plot shows the time and the level at the pointer, in beats in time with the project. */
    @Test
    fun underAHoveringPointerThePlotShowsTheValuesThere() = runComposeUiTest {
        setPlot()
        val place = placeOf(beat(4f), 0.9f)
        plot().performMouseInput { moveTo(place) }
        waitForIdle()
        hoverReadout().assertTextEquals("4 beats · 90 %")
        plot().performMouseInput { exit() }
        waitForIdle()
        hoverReadout().assertDoesNotExist()
    }

    /** Spec FR-017: the collapsed card's small picture is the same picture. */
    @Test
    fun theMiniatureDrawsTheSameEchoesSmall() = runComposeUiTest {
        setMiniature()
        val image = miniature()
        for (number in 1..3) assertTrue(isMiniatureCurveAt(beat(number.toFloat()), echo(Loud, number) / 2f, image), "no bar in the miniature for echo $number")
        assertTrue(!isMiniatureCurveAt(beat(1.5f), 0.1f, image), "the miniature draws a bar between the echoes")
    }

    private companion object {
        val Loud = DelaySettings(feedback = 0.7f, mix = 0.8f)
    }
}
