package audio.tembra.ui.designsystem

import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.transport.MasterVolumeSlider
import audio.tembra.ui.transport.TransportCopy
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every design-system slider names itself (feature 011, FR-011): it shows a value, not what it sets, so its tooltip
 * appears above the handle on hover and keyboard focus. Shown here on the master volume; the mouse path over the whole
 * slider is `TooltipCoverageTest`'s on the desktop window.
 */
@OptIn(ExperimentalTestApi::class)
class TembraSliderTooltipTest {

    private fun ComposeUiTest.setSlider(source: MutableInteractionSource) {
        setContent { TembraTheme { Box(Modifier.width(300.dp)) { MasterVolumeSlider(percent = 80, onVolume = {}, interactionSource = source) } } }
    }

    @Test
    fun theTooltipNamesTheSliderOnHover() = runComposeUiTest {
        val source = MutableInteractionSource()
        setSlider(source)
        onNodeWithText(TransportCopy.masterVolume).assertDoesNotExist()
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(TransportCopy.masterVolume).assertExists()
    }

    @Test
    fun theTooltipNamesTheSliderOnKeyboardFocus() = runComposeUiTest {
        val source = MutableInteractionSource()
        setSlider(source)
        assertTrue(source.tryEmit(FocusInteraction.Focus()))
        waitForIdle()
        onNodeWithText(TransportCopy.masterVolume).assertExists()
    }
}
