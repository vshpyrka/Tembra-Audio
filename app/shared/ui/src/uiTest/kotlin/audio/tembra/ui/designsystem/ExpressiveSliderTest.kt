package audio.tembra.ui.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.ui.metronome.components.TempoSlider
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.tracksettings.GainSlider
import audio.tembra.ui.tracksettings.PanSlider
import audio.tembra.ui.transport.MasterVolumeSlider
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Expressive sliders show their value as the filled part of the track: from the start, and from the middle for pan. */
@OptIn(ExperimentalTestApi::class)
class ExpressiveSliderTest {

    private var primary = Color.Unspecified
    private var grey = Color.Unspecified
    private var pixelDensity = 1f

    /** What the track shows at each of [fractions] of the slider's width, a little above its middle line, clear of the end dots. */
    private fun ComposeUiTest.partsAt(vararg fractions: Float, slider: @Composable () -> Unit): List<String> {
        setContent {
            TembraTheme {
                primary = TembraTheme.colors.primary
                grey = TembraTheme.colors.surfaceContainerHighest
                pixelDensity = LocalDensity.current.density
                Box(Modifier.width(300.dp).background(TembraTheme.colors.surface)) { slider() }
            }
        }
        val pixels = onNodeWithTag(TAG).captureToImage().toPixelMap()
        val y = (pixels.height / 2 - 4 * pixelDensity).toInt()
        return fractions.map { fraction ->
            val color = pixels[(pixels.width * fraction).toInt(), y]
            when {
                color.near(primary) -> "filled"
                color.near(grey) -> "empty"
                else -> "other $color"
            }
        }
    }

    private fun Color.near(other: Color) = abs(red - other.red) < 0.03f && abs(green - other.green) < 0.03f && abs(blue - other.blue) < 0.03f

    @Test
    fun theMasterVolumeFillsToItsLevel() = runComposeUiTest {
        assertEquals(listOf("filled", "filled", "empty"), partsAt(0.1f, 0.6f, 0.9f) { MasterVolumeSlider(percent = 75, onVolume = {}, testTag = TAG) })
    }

    @Test
    fun aGivenUnfilledColourReplacesTheGreyAlone() = runComposeUiTest {
        val parts = partsAt(0.1f, 0.9f) { MasterVolumeSlider(percent = 75, onVolume = {}, testTag = TAG, unfilled = Color.Blue) }
        assertEquals(listOf("filled", "other ${Color.Blue}"), parts)
    }

    @Test
    fun theGainFillsToItsLevel() = runComposeUiTest {
        assertEquals(listOf("filled", "empty", "empty"), partsAt(0.1f, 0.6f, 0.9f) { GainSlider(gain = GainDb.clamped(-40f), onGain = {}, testTag = TAG) })
    }

    @Test
    fun theTempoFillsToItsValue() = runComposeUiTest {
        assertEquals(listOf("filled", "filled", "empty"), partsAt(0.1f, 0.35f, 0.7f) { TempoSlider(tempo = Tempo(140), onTempo = {}, testTag = TAG) })
    }

    @Test
    fun aPanToTheLeftFillsFromTheMiddleToTheLeft() = runComposeUiTest {
        assertEquals(listOf("empty", "filled", "empty", "empty"), partsAt(0.1f, 0.35f, 0.65f, 0.9f) { PanSlider(pan = Pan.clamped(-60), onPan = {}, onSettled = {}, testTag = TAG) })
    }

    @Test
    fun aPanToTheRightFillsFromTheMiddleToTheRight() = runComposeUiTest {
        assertEquals(listOf("empty", "empty", "filled", "empty"), partsAt(0.1f, 0.35f, 0.65f, 0.9f) { PanSlider(pan = Pan.clamped(60), onPan = {}, onSettled = {}, testTag = TAG) })
    }

    @Test
    fun aCentredPanFillsNothing() = runComposeUiTest {
        assertEquals(listOf("empty", "empty", "empty", "empty"), partsAt(0.1f, 0.35f, 0.65f, 0.9f) { PanSlider(pan = Pan.clamped(0), onPan = {}, onSettled = {}, testTag = TAG) })
    }

    private companion object {
        const val TAG = "slider"
    }
}
