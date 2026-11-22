package audio.tembra.ui.effects

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.v2.runComposeUiTest
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.plot.CompressorPlot
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The compressor's plot (feature 013, contracts/effects-ui.md "Tests", contracts/effect-dsp.md "Compressor"; T087, T096;
 * spec FR-029, FR-066, FR-067): the level going out against the level coming in as one lavender curve over the dashed
 * diagonal, following the settings; its description in words; the same curve in the miniature. Semantics before pixels;
 * the pixels are read where the plot mathematics puts the curve.
 */
@OptIn(ExperimentalTestApi::class)
class CompressorPlotTest : PlotTest(CompressorSettings(), EffectsCopy.compressor) {

    private fun height(settings: CompressorSettings, x: Float): Float = CompressorPlot.heightAt(settings, x)

    @Test
    fun describesItsSettingsInWords() = runComposeUiTest {
        setPlot()
        plot().assertContentDescriptionEquals("Compressor: threshold −18 dB, ratio 4 to 1, knee 6 dB")
        runOnUiThread { show(CompressorSettings(thresholdDb = -24f, ratio = 2.5f, kneeDb = 0f, makeupDb = 5f)) }
        waitForIdle()
        plot().assertContentDescriptionEquals("Compressor: threshold −24 dB, ratio 2.5 to 1, knee 0 dB, make-up 5 dB")
    }

    /** Spec FR-029: along the diagonal up to the threshold, flatter above it by the ratio, the diagonal dashed behind. */
    @Test
    fun drawsTheCurveOfItsSettingsOverTheDashedDiagonal() = runComposeUiTest {
        setPlot()
        val default = CompressorSettings()
        val image = picture()
        // Under the knee the curve is the diagonal itself; above the threshold it is a quarter as steep.
        for (x in listOf(0.1f, 0.3f, 0.5f)) assertCurveAt(x, x, image, "the default curve under the threshold")
        assertTrue(abs(height(default, 0.9f) - (0.7f + 0.2f / 4f)) < 0.002f, "the plot mathematics puts the curve at ${height(default, 0.9f)}")
        for (x in listOf(0.8f, 0.9f)) assertCurveAt(x, height(default, x), image, "the default curve above the threshold")
        assertNoCurveAt(0.9f, 0.9f, image, "on the diagonal above the threshold")
        val alongTheDiagonal = (0 until 50).map { 0.8f + it * 0.003f }.map { isDashAt(it, it, image) }
        assertTrue(alongTheDiagonal.any { it }, "no diagonal behind the curve")
        assertTrue(alongTheDiagonal.any { !it }, "the diagonal is not dashed")
    }

    @Test
    fun theCurveFollowsItsSettings() = runComposeUiTest {
        setPlot()
        val default = CompressorSettings()
        val deeper = default.copy(thresholdDb = -36f, ratio = 8f)
        runOnUiThread { show(deeper) }
        waitForIdle()
        var image = picture()
        for (x in listOf(0.1f, 0.3f, 0.6f, 0.9f)) assertCurveAt(x, height(deeper, x), image, "at threshold −36 dB and 8:1")
        assertNoCurveAt(0.6f, height(default, 0.6f), image, "the default curve after the change")
        // The make-up lifts the whole curve, which is cut at the plot's top edge.
        val lifted = default.copy(makeupDb = 24f)
        runOnUiThread { show(lifted) }
        waitForIdle()
        image = picture()
        for (x in listOf(0.1f, 0.3f, 0.5f)) assertCurveAt(x, height(lifted, x), image, "with 24 dB of make-up")
        assertNoCurveAt(0.3f, 0.3f, image, "the unlifted curve")
        assertNoCurveAt(0.85f, 1.05f, image, "above the plot")
    }

    /** Spec FR-017: the collapsed card's small picture is the same curve. */
    @Test
    fun theMiniatureDrawsTheSameCurveSmall() = runComposeUiTest {
        setMiniature()
        val default = CompressorSettings()
        val image = miniature()
        for (x in listOf(0.1f, 0.4f, 0.95f)) assertTrue(isMiniatureCurveAt(x, height(default, x), image), "no curve in the miniature at $x")
        assertTrue(!isMiniatureCurveAt(0.95f, 0.95f, image), "the miniature's curve is the diagonal")
    }
}
