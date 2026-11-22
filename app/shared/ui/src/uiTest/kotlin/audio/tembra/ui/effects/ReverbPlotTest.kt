package audio.tembra.ui.effects

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.v2.runComposeUiTest
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.plot.PlotAxis
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The reverb's plot (feature 013, contracts/effects-ui.md "Tests", contracts/effect-dsp.md "Reverb"; T087, T096; spec
 * FR-032, FR-066, FR-067): level against time, the plain sound as a bar at the left edge, the pre-delay as a dashed
 * marker with its time under it, the ring as a lavender curve falling from the marker and the highs' as a fainter one
 * that ends sooner, following the settings; its description in words; the same curve in the miniature. Semantics before
 * pixels; the pixels are read where the plot mathematics puts the picture.
 *
 * The settings here are wide ones, so that every part stands clear of the others: a ring of 4 s after 100 ms, at 80 %.
 */
@OptIn(ExperimentalTestApi::class)
class ReverbPlotTest : PlotTest(Wide, EffectsCopy.reverb) {

    /** Where the time [seconds] lies across the plot. */
    private fun across(seconds: Float): Float = PlotAxis.time(seconds)

    /** The ring's level [seconds] after it began. */
    private fun ring(settings: ReverbSettings, seconds: Float): Float = settings.mix * 10f.pow(-3f * seconds / settings.decaySeconds)

    @Test
    fun describesItsSettingsInWords() = runComposeUiTest {
        show(ReverbSettings())
        setPlot()
        plot().assertContentDescriptionEquals("Reverb: decay 1.8 s, pre-delay 20 ms, damping 40 %, mix 25 %")
        runOnUiThread { show(Wide) }
        waitForIdle()
        plot().assertContentDescriptionEquals("Reverb: decay 4 s, pre-delay 100 ms, damping 80 %, mix 80 %")
    }

    /** Spec FR-032: the plain sound's bar, the gap closed by the labelled marker, the ring falling from it to silence. */
    @Test
    fun drawsThePlainSoundThePreDelaysMarkerAndTheRingFallingFromIt() = runComposeUiTest {
        setPlot()
        val image = picture()
        // The plain sound: a bar at the left edge as high as what Mix leaves of it.
        assertReferenceAt(0f, 0.1f, image, "the plain sound's bar")
        assertNoReferenceAt(0f, 0.4f, image, "above the plain sound's bar")
        // The ring, a tenth, three tenths and six tenths of its way down.
        for (part in listOf(0.1f, 0.3f, 0.6f)) {
            val seconds = Wide.decaySeconds * part
            val x = across(0.1f + seconds)
            assertTrue(abs(curveHeight(Wide, x) - ring(Wide, seconds)) < 0.01f, "the plot mathematics puts the ring at ${curveHeight(Wide, x)}, not ${ring(Wide, seconds)}")
            assertCurveAt(x, ring(Wide, seconds), image, "the ring after $seconds s")
        }
        assertNoCurveAt(across(0.05f), 0.5f, image, "in the gap before the ring")
        assertNoCurveAt(across(6f), 0f, image, "after the ring has ended")
        // The marker: dashed, over the plot's height, with its time written under it.
        val marker = across(0.1f)
        val alongTheMarker = (0 until 60).map { 0.1f + it * 0.01f }.map { isDashAt(marker, it, image) }
        assertTrue(alongTheMarker.any { it }, "no marker at the pre-delay")
        assertTrue(alongTheMarker.any { !it }, "the marker is not dashed")
        assertTrue(isLabelledUnder(marker, image), "the marker's time is not written under it")
        assertTrue(!isLabelledUnder(across(3f), image), "something is written under the plot away from the marker")
    }

    /** Spec FR-032: a second, fainter curve for the high pitches ends sooner as Damping grows and lies on the first at 0 %. */
    @Test
    fun theHighsCurveEndsSoonerWithDampingAndLiesOnTheRingWithout() = runComposeUiTest {
        setPlot()
        // A tenth of the highs' own way down: 0.128 s after the ring began, where the ring itself is still far above.
        val x = across(0.1f + 0.128f)
        val highs = curveHeight(Wide, x, curve = 1)
        assertTrue(abs(highs - ring(Wide, 0.4f)) < 0.01f, "the plot mathematics puts the highs at $highs")
        assertTrue(curveHeight(Wide, x) - highs > 0.15f, "the ring is not clear of the highs' curve at $x")
        var image = picture()
        assertReferenceAt(x, highs, image, "the highs' curve")
        assertNoCurveAt(x, highs, image, "the ring where the highs' curve runs")
        runOnUiThread { show(Wide.copy(damping = 0f)) }
        waitForIdle()
        image = picture()
        assertNoReferenceAt(x, highs, image, "the highs' curve at Damping 0 %")
        assertCurveAt(x, curveHeight(Wide, x), image, "the ring at Damping 0 %")
    }

    @Test
    fun thePictureFollowsItsSettings() = runComposeUiTest {
        setPlot()
        val short = ReverbSettings(decaySeconds = 1f, preDelayMs = 200f, damping = 0f, mix = 0.5f)
        runOnUiThread { show(short) }
        waitForIdle()
        val image = picture()
        assertReferenceAt(0f, 0.4f, image, "the plain sound's bar at Mix 50 %")
        for (part in listOf(0.1f, 0.3f)) {
            val seconds = short.decaySeconds * part
            assertCurveAt(across(0.2f + seconds), ring(short, seconds), image, "the shorter ring after $seconds s")
        }
        assertNoCurveAt(across(0.1f + 0.4f), ring(Wide, 0.4f), image, "the old ring")
        assertTrue(isLabelledUnder(across(0.2f), image), "the marker's time did not move with the marker")
    }

    /** Spec FR-017: the collapsed card's small picture is the same curve. */
    @Test
    fun theMiniatureDrawsTheSameCurveSmall() = runComposeUiTest {
        setMiniature()
        val image = miniature()
        for (part in listOf(0.1f, 0.3f)) {
            val seconds = Wide.decaySeconds * part
            assertTrue(isMiniatureCurveAt(across(0.1f + seconds), ring(Wide, seconds), image), "no ring in the miniature after $seconds s")
        }
        assertTrue(!isMiniatureCurveAt(across(0.05f), 0.5f, image), "the miniature draws a ring before the pre-delay")
    }

    private companion object {
        val Wide = ReverbSettings(decaySeconds = 4f, preDelayMs = 100f, damping = 0.8f, mix = 0.8f)
    }
}
