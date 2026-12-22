package audio.tembra.ui.pads

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import audio.tembra.ui.theme.DawColors
import audio.tembra.ui.theme.TembraColorScheme
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A hit against an empty step (feature 014, spec FR-040, FR-070; data-model §6): the hit's colour must stand out from
 * both grounds a step can lie on by at least 3:1, by the WCAG contrast formula, computed from the theme's own tokens.
 */
class StepColorsContrastTest {

    private val daw = DawColors.Default
    private val colors = StepColors.of(daw, TembraColorScheme.dark)

    private fun contrast(a: Color, b: Color): Double {
        val first = a.luminance().toDouble()
        val second = b.luminance().toDouble()
        return (max(first, second) + 0.05) / (min(first, second) + 0.05)
    }

    @Test
    fun aHitStandsOutFromBothStepGroundsByThreeToOne() {
        val onGround = contrast(colors.hit, colors.ground)
        val onAlternate = contrast(colors.hit, colors.groundAlternate)
        assertTrue(onGround >= 3.0, "the hit against the first surface level is $onGround:1")
        assertTrue(onAlternate >= 3.0, "the hit against the canvas is $onAlternate:1")
    }

    @Test
    fun theStepsUseTheDesignSystemsTokens() {
        assertEquals(daw.surfaceLevel1, colors.ground)
        assertEquals(daw.canvasLevel0, colors.groundAlternate)
        assertEquals(daw.surfaceLevel2Border, colors.outline)
        assertEquals(daw.winePadActive, colors.hit)
        assertEquals(daw.roseLight, colors.pulse)
        assertEquals(daw.playhead, colors.sounding)
    }

    @Test
    fun aLighterSurfaceWouldNotCarryAHit() {
        // Why no step lies on the second surface level: the hit would fall under 3:1 there.
        assertTrue(contrast(daw.winePadActive, daw.surfaceLevel2) < 3.0)
    }
}
