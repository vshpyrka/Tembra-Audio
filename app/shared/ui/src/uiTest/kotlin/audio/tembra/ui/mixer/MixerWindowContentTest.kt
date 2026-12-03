package audio.tembra.ui.mixer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.TrackId
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCallbacks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf

/** The mixer window's header (feature 012, spec FR-021a): the way back, which a window with no caption bar needs. */
@OptIn(ExperimentalTestApi::class)
class MixerWindowContentTest {

    private var closes = 0
    private var manager: InputModeManager? = null

    private val state = MixerWindowUiState(
        open = true,
        strips = persistentListOf(
            StripUi(
                id = TrackId("t1"), index = 0, number = 1, name = "Drums", colorIndex = 0,
                gainDb = GainDb.Unity, pan = Pan.Centre, muted = false, soloed = false, audible = true,
            ),
        ),
    )

    private fun androidx.compose.ui.test.ComposeUiTest.setWindow(height: Int = 600) {
        setContent {
            TembraTheme {
                manager = LocalInputModeManager.current
                // Pinned top-left: wider than a phone's window, the host overflows to the right and the header stays on screen.
                Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(800.dp, height.dp)) {
                    MixerWindowContent(
                        state = state,
                        callbacks = TimelineCallbacks.None,
                        telemetry = ScriptedMixTelemetry.silent(1),
                        inputTelemetry = InputTelemetry { _, _ -> },
                        onClose = { closes++ },
                    )
                }
            }
        }
        waitForIdle()
    }

    @Test
    fun theHeaderHasABackButtonLabelledBackToTimelineAndTheTitle() = runComposeUiTest {
        setWindow()
        onNodeWithTag(MixerTestTags.WINDOW_BACK).assertIsDisplayed().assertHasClickAction().assertContentDescriptionEquals(MixerCopy.backToTimeline)
        assertEquals("Back to Timeline", MixerCopy.backToTimeline)
        // At the window's start edge and above the strips.
        val back = onNodeWithTag(MixerTestTags.WINDOW_BACK).getUnclippedBoundsInRoot()
        val strips = onNodeWithTag(MixerTestTags.STRIPS).getUnclippedBoundsInRoot()
        assertTrue(back.bottom <= strips.top + 0.5.dp, "the header overlaps the strips")
    }

    @Test
    fun theBackButtonCallsOnClose() = runComposeUiTest {
        setWindow()
        onNodeWithTag(MixerTestTags.WINDOW_BACK).performClick()
        assertEquals(1, closes)
    }

    @Test
    fun escapeCallsOnClose() = runComposeUiTest {
        setWindow()
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        onNodeWithTag(MixerTestTags.WINDOW_BACK).requestFocus()
        onNodeWithTag(MixerTestTags.WINDOW).performKeyInput { pressKey(Key.Escape) }
        assertEquals(1, closes)
    }

    /** The header's height comes off the strips' budget: a window short of 480 dp only by the header drops the dial. */
    @Test
    fun theHeaderIsShownAtEveryWindowHeight() = runComposeUiTest {
        setWindow(height = 300)
        onNodeWithTag(MixerTestTags.WINDOW_BACK).assertIsDisplayed()
    }
}
