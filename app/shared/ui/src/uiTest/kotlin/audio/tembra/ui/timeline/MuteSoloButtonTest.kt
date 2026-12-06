package audio.tembra.ui.timeline

import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.MUTE_DESCRIPTION
import audio.tembra.ui.timeline.components.MuteSoloButton
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The M and S toggles (spec FR-024; feature 011, FR-011): the letter alone does not say what the toggle does, so its
 * name shows as a tooltip on hover and keyboard focus, as an icon-only control's does.
 */
@OptIn(ExperimentalTestApi::class)
class MuteSoloButtonTest {

    private fun ComposeUiTest.setMute(source: MutableInteractionSource) {
        setContent {
            TembraTheme {
                MuteSoloButton(letter = "M", description = MUTE_DESCRIPTION, checked = false, tint = Color.Red, onCheckedChange = {}, interactionSource = source, testTag = TAG)
            }
        }
    }

    @Test
    fun theTooltipNamesItOnHover() = runComposeUiTest {
        val source = MutableInteractionSource()
        setMute(source)
        onNodeWithTag(TAG).assertContentDescriptionEquals(MUTE_DESCRIPTION)
        onNodeWithText(MUTE_DESCRIPTION).assertDoesNotExist()
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(MUTE_DESCRIPTION).assertExists()
    }

    @Test
    fun theTooltipNamesItOnKeyboardFocus() = runComposeUiTest {
        val source = MutableInteractionSource()
        setMute(source)
        assertTrue(source.tryEmit(FocusInteraction.Focus()))
        waitForIdle()
        onNodeWithText(MUTE_DESCRIPTION).assertExists()
    }

    private companion object {
        const val TAG = "mute"
    }
}
