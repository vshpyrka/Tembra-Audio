package audio.tembra.ui.effects

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.effects.plot.DistortionPlot
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The distortion's plot (feature 013, contracts/effects-ui.md "Tests", contracts/effect-dsp.md "Distortion"; T087, T096;
 * spec FR-022, FR-066, FR-067): the sound going out against the sound coming in as one lavender curve over the dashed
 * diagonal with a mark at the centre, following the settings; its description in words; its size; the same curve in
 * the miniature. Semantics before pixels; the pixels are read where the plot mathematics puts the curve.
 */
@OptIn(ExperimentalTestApi::class)
class DistortionPlotTest : PlotTest(DistortionSettings(), EffectsCopy.distortion) {

    private fun height(settings: DistortionSettings, x: Float): Float = DistortionPlot.heightAt(settings, x)

    @Test
    fun describesItsSettingsInWords() = runComposeUiTest {
        setPlot()
        plot().assertContentDescriptionEquals("Distortion: Tube, drive 35 %, mix 100 %")
        runOnUiThread { show(DistortionSettings(character = DistortionCharacter.Clip, drive = 0.8f, mix = 0.5f)) }
        waitForIdle()
        plot().assertContentDescriptionEquals("Distortion: Clip, drive 80 %, mix 50 %")
    }

    @Test
    fun isAsWideAsItIsGivenAndOneHundredAndSixtyDpTallWhereItsCardSetsNoHeight() = runComposeUiTest {
        setPlot()
        assertEquals(160.dp, PlotDefaults.Height)
        plot().assertWidthIsEqualTo(WIDTH).assertHeightIsEqualTo(PlotDefaults.Height)
    }

    @Test
    fun takesTheHeightItsCardGives() = runComposeUiTest {
        setPlot(height = PlotDefaults.MinHeight)
        assertEquals(120.dp, PlotDefaults.MinHeight)
        plot().assertWidthIsEqualTo(WIDTH).assertHeightIsEqualTo(PlotDefaults.MinHeight)
        val default = DistortionSettings()
        val image = picture()
        for (x in listOf(0.1f, 0.3f, 0.65f, 0.95f)) assertCurveAt(x, height(default, x), image, "at 120 dp")
    }

    /** Spec FR-022: the curve of the character, Drive and Mix, with the straight diagonal dashed behind it and a mark at the centre. */
    @Test
    fun drawsTheCurveOfItsSettingsOverTheDashedDiagonalWithAMarkAtTheCentre() = runComposeUiTest {
        setPlot()
        val default = DistortionSettings()
        val image = picture()
        for (x in listOf(0.05f, 0.2f, 0.4f, 0.65f, 0.95f)) assertCurveAt(x, height(default, x), image, "the default curve")
        // Away from the centre the curve has left the diagonal, which stays behind it, dashed.
        assertTrue(abs(height(default, 0.9f) - 0.9f) > 0.1f, "the default curve is still on the diagonal at 0.9")
        assertNoCurveAt(0.9f, 0.9f, image, "on the diagonal")
        val alongTheDiagonal = (0 until 60).map { 0.7f + it * 0.004f }.map { isDashAt(it, it, image) }
        assertTrue(alongTheDiagonal.any { it }, "no diagonal behind the curve")
        assertTrue(alongTheDiagonal.any { !it }, "the diagonal is not dashed")
        // The mark's arm beside the centre, where the curve has gone on.
        val arm = dp(PlotDefaults.MarkArm) * 0.75f / (image.width - 2 * dp(SPACING.lg))
        assertReferenceAt(0.5f + arm, 0.5f, image, "the centre mark's arm")
    }

    @Test
    fun theCurveFollowsItsSettings() = runComposeUiTest {
        setPlot()
        val default = DistortionSettings()
        runOnUiThread { show(default.copy(drive = 0f)) }
        waitForIdle()
        var image = picture()
        for (x in listOf(0.1f, 0.3f, 0.7f, 0.9f)) assertCurveAt(x, x, image, "at Drive 0 the curve is the diagonal")
        assertNoCurveAt(0.9f, height(default, 0.9f), image, "the default curve after Drive 0")
        val clip = DistortionSettings(character = DistortionCharacter.Clip, drive = 0.75f)
        runOnUiThread { show(clip) }
        waitForIdle()
        image = picture()
        // Clip is straight with flat tops: the same height from the corner to the edge.
        assertEquals(height(clip, 0.7f), height(clip, 0.95f), "Clip's top is not flat")
        for (x in listOf(0.05f, 0.3f, 0.7f, 0.95f)) assertCurveAt(x, height(clip, x), image, "Clip at Drive 75 %")
        assertNoCurveAt(0.9f, 0.9f, image, "the diagonal after Clip")
    }

    /** Spec FR-038: an effect this version does not know has no curve to show. */
    @Test
    fun anEffectOfATypeItDoesNotKnowHasNoPicture() = runComposeUiTest {
        effect.value = effect.value.copy(type = null, settings = UnknownEffectSettings("flanger", JsonObject(emptyMap())))
        setPlot()
        onNodeWithTag(PLOT).assertDoesNotExist()
    }

    /** Spec FR-017: the collapsed card's small picture is the same curve, 72 by 24 dp. */
    @Test
    fun theMiniatureDrawsTheSameCurveSmall() = runComposeUiTest {
        setMiniature()
        onNodeWithTag(MINIATURE).assertWidthIsEqualTo(72.dp).assertHeightIsEqualTo(24.dp)
        val default = DistortionSettings()
        var image = miniature()
        for (x in listOf(0.1f, 0.3f, 0.7f, 0.95f)) assertTrue(isMiniatureCurveAt(x, height(default, x), image), "no curve in the miniature at $x")
        runOnUiThread { show(default.copy(drive = 0f)) }
        waitForIdle()
        image = miniature()
        for (x in listOf(0.1f, 0.3f, 0.7f, 0.95f)) assertTrue(isMiniatureCurveAt(x, x, image), "the miniature did not follow Drive 0 at $x")
    }
}
