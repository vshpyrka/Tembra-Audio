package audio.tembra.ui.tuner

import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import audio.tembra.core.tuner.TunerMode
import audio.tembra.ui.designsystem.containsColor
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.designsystem.looksLike
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The phone tuner's one mode button (spec 003 FR-024, FR-025): its label, 44 dp target, hover, focus ring and keyboard activation. */
@OptIn(ExperimentalTestApi::class)
class ModeSwitchButtonTest {

    private var inputModeManager: InputModeManager? = null
    private var primary: Color = Color.Unspecified

    private fun ComposeUiTest.setButton(
        to: TunerMode = TunerMode.ByEar,
        source: MutableInteractionSource? = null,
        onMode: (TunerMode) -> Unit = {},
    ) {
        setContent {
            inputModeManager = LocalInputModeManager.current
            TembraTheme {
                primary = TembraTheme.colors.primary
                ModeSwitchButton(to = to, onMode = onMode, interactionSource = source)
            }
        }
    }

    @Test
    fun namesTheModeItSwitchesToAsAButton() = runComposeUiTest {
        setButton(to = TunerMode.ByEar)
        onNodeWithTag("tuner.mode.byEar").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        onNode(hasText(TunerMode.ByEar.label) and hasAnyAncestor(hasTestTag("tuner.mode.byEar")), useUnmergedTree = true).assertExists()
        onNodeWithTag("tuner.mode.autoListen").assertDoesNotExist()
    }

    @Test
    fun clickSwitchesToTheNamedMode() = runComposeUiTest {
        var picked: TunerMode? = null
        setButton(to = TunerMode.AutoListen, onMode = { picked = it })
        onNodeWithTag("tuner.mode.autoListen").performClick()
        assertEquals(TunerMode.AutoListen, picked)
    }

    @Test
    fun meetsTheTouchTargetInBothDimensions() = runComposeUiTest {
        setButton()
        onNodeWithTag("tuner.mode.byEar").assertHeightIsAtLeast(44.dp).assertWidthIsAtLeast(44.dp)
    }

    @Test
    fun hoverTintsTheButton() = runComposeUiTest {
        val hover = MutableInteractionSource()
        setButton(source = hover)
        val before = onNodeWithTag("tuner.mode.byEar").captureToImage()
        assertTrue(hover.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        val after = onNodeWithTag("tuner.mode.byEar").captureToImage()
        assertFalse(after.looksLike(before), "hover changed no pixel")
    }

    @Test
    fun keyboardFocusDrawsAPrimaryRing() = runComposeUiTest {
        val focus = MutableInteractionSource()
        setButton(source = focus)
        val before = onNodeWithTag("tuner.mode.byEar").captureToImage()
        assertTrue(focus.tryEmit(FocusInteraction.Focus()))
        waitForIdle()
        val after = onNodeWithTag("tuner.mode.byEar").captureToImage()
        assertTrue(after.containsColor(primary), "no primary focus ring")
        assertFalse(after.looksLike(before), "focus changed no pixel")
    }

    @Test
    fun enterActivatesTheFocusedButton() = runComposeUiTest {
        var picked: TunerMode? = null
        setButton(onMode = { picked = it })
        if (!enterKeyboardMode(inputModeManager)) return@runComposeUiTest
        onNodeWithTag("tuner.mode.byEar").requestFocus()
        onNodeWithTag("tuner.mode.byEar").assertIsFocused()
        onNodeWithTag("tuner.mode.byEar").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(TunerMode.ByEar, picked)
    }
}
