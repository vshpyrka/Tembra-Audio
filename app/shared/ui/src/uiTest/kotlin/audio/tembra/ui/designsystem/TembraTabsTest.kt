package audio.tembra.ui.designsystem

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
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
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
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The content-width tabs (spec 003 FR-024, FR-025): semantics, 44 dp targets, hover, focus ring and keyboard activation. */
@OptIn(ExperimentalTestApi::class)
class TembraTabsTest {

    private val tabs = listOf(SegmentSpec("guitar", "Guitar instrument", text = "Guitar"), SegmentSpec("cello", "Cello instrument", text = "Cello"))

    private var inputModeManager: InputModeManager? = null
    private var onSurface: Color = Color.Unspecified
    private var onSurfaceVariant: Color = Color.Unspecified
    private var primary: Color = Color.Unspecified

    private fun ComposeUiTest.setTabs(
        items: List<SegmentSpec> = tabs,
        selectedId: String = "guitar",
        onSelect: (String) -> Unit = {},
    ) {
        setContent {
            inputModeManager = LocalInputModeManager.current
            TembraTheme {
                onSurface = TembraTheme.colors.onSurface
                onSurfaceVariant = TembraTheme.colors.onSurfaceVariant
                primary = TembraTheme.colors.primary
                TembraTabs(items = items, selectedId = selectedId, onSelect = onSelect, testTag = "tabs")
            }
        }
    }

    private fun withSource(id: String, source: MutableInteractionSource): List<SegmentSpec> =
        tabs.map { if (it.id == id) it.copy(interactionSource = source) else it }

    @Test
    fun tabsExposeRoleSelectionLabelAndTag() = runComposeUiTest {
        setTabs()
        onNodeWithTag("tabs.guitar").assertIsSelected().assertContentDescriptionEquals("Guitar instrument")
        onNodeWithTag("tabs.cello").assertIsNotSelected().assertContentDescriptionEquals("Cello instrument")
        for (id in listOf("guitar", "cello")) {
            onNodeWithTag("tabs.$id").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        }
        onNode(hasText("Guitar") and hasAnyAncestor(hasTestTag("tabs.guitar")), useUnmergedTree = true).assertExists()
        onNode(hasText("Cello instrument"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun clickSelectsAnotherTabAndReselectingCallsNothing() = runComposeUiTest {
        var selected: String? = null
        setTabs(onSelect = { selected = it })
        onNodeWithTag("tabs.guitar").performClick()
        assertNull(selected)
        onNodeWithTag("tabs.cello").performClick()
        assertEquals("cello", selected)
    }

    @Test
    fun everyTabMeetsTheTouchTarget() = runComposeUiTest {
        setTabs()
        for (id in listOf("guitar", "cello")) {
            onNodeWithTag("tabs.$id").assertHeightIsAtLeast(44.dp).assertWidthIsAtLeast(44.dp)
        }
    }

    @Test
    fun hoverRaisesAnUnselectedTabsTextToOnSurface() = runComposeUiTest {
        val hover = MutableInteractionSource()
        setTabs(items = withSource("cello", hover))
        val tab = onNodeWithTag("tabs.cello")
        assertFalse(tab.captureToImage().containsColor(onSurface), "text is onSurface before hover")
        assertTrue(tab.captureToImage().containsColor(onSurfaceVariant), "text is not onSurfaceVariant before hover")
        assertTrue(hover.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        assertTrue(tab.captureToImage().containsColor(onSurface), "hovered text is not onSurface")
    }

    @Test
    fun keyboardFocusDrawsAPrimaryRing() = runComposeUiTest {
        val focus = MutableInteractionSource()
        setTabs(items = withSource("cello", focus))
        val before = onNodeWithTag("tabs.cello").captureToImage()
        assertFalse(before.containsColor(primary), "primary is drawn before focus")
        assertTrue(focus.tryEmit(FocusInteraction.Focus()))
        waitForIdle()
        val after = onNodeWithTag("tabs.cello").captureToImage()
        assertTrue(after.containsColor(primary), "no primary focus ring")
        assertFalse(after.looksLike(before), "focus changed no pixel")
    }

    @Test
    fun enterAndSpaceActivateTheFocusedTab() = runComposeUiTest {
        val picked = mutableListOf<String>()
        setTabs(onSelect = { picked += it })
        if (!enterKeyboardMode(inputModeManager)) return@runComposeUiTest
        onNodeWithTag("tabs.cello").requestFocus()
        onNodeWithTag("tabs.cello").assertIsFocused()
        onNodeWithTag("tabs.cello").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(listOf("cello"), picked)
        onNodeWithTag("tabs.cello").performKeyInput { pressKey(Key.Spacebar) }
        waitForIdle()
        assertEquals(listOf("cello", "cello"), picked)
    }
}
