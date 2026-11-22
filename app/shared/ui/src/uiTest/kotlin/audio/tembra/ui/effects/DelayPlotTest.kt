package audio.tembra.ui.effects

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.NoteValue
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
        assertNoCurveAt(beat(2f), 0f, image, "a second echo without feedback")
        assertNoCurveAt(beat(1.5f), 0.4f, image, "a curve from a single echo")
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
