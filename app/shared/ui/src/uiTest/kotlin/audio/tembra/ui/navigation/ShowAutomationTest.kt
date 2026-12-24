package audio.tembra.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automation
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.TrackId
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.automation.AutomationTestTags
import audio.tembra.ui.drop.FakeProjectFromAudio
import audio.tembra.ui.drop.NoOpenedFiles
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.mixer.MixerTestTags
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.session.FakePlaybackGuard
import audio.tembra.ui.session.FakeSessionActivity
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.tracksettings.TrackSettingsTestTags
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Show automation" and a recorded pass's "Show" through the app's own screens (feature 015, T067;
 * contracts/automation-ui.md §9 and §11; spec FR-010, FR-036): the shell over the demo project with the Timeline's,
 * the track settings' and the session's own state behind it, as in the app. From a control's menu on the nested track
 * settings screen, in the inline form and in the mixer sheet the Timeline comes in front with the track's lane open on
 * that setting; the screen the request came from steps back, the inline form closes, the sheet drops to its half
 * height or, in a short window where it has one height only, closes; and the engine is asked nothing of its
 * transport. A control's menu is opened with a secondary click, which every form of the app takes; the held touch that
 * opens it too is `ControlMenuTest`'s.
 */
@OptIn(ExperimentalTestApi::class)
class ShowAutomationTest {

    private class TestViewModelStoreOwner : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore = ViewModelStore()
    }

    private val factory by lazy { TestViewModelFactory() }
    private val shell by lazy { ShellViewModel(FakePlaybackGuard(), FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), FakeWindowCapabilities()) }

    /** The shell in a window of [width] by [height] over the demo project, without motion; returns the first track. */
    private fun ComposeUiTest.setShell(width: Dp = PHONE_WIDTH, height: Dp = PHONE_HEIGHT, layoutMode: LayoutMode = LayoutMode.BottomBar): TrackId {
        setContent {
            LaunchedEffect(factory) { factory.openDemo() }
            val owner = remember { TestViewModelStoreOwner() }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                        val state by shell.uiState.collectAsState()
                        Box(Modifier.requiredSize(width, height)) {
                            NavigationShellContent(
                                state = state,
                                layoutMode = layoutMode,
                                onSelect = shell::select,
                                onBack = { shell.back() },
                                onOpenTrackSettings = shell::openTrackSettings,
                                onTrackSettingsInline = shell::moveTrackSettingsInline,
                                onInlineTrackSettingsTaken = shell::inlineTrackSettingsTaken,
                                onOpenMasterEffects = shell::openMasterEffects,
                            )
                        }
                    }
                }
            }
        }
        waitUntil(timeoutMillis = LOAD_MS) { factory.project != null }
        waitUntil(timeoutMillis = LOAD_MS) { onAllNodes(hasTestTag(TimelineTestTags.header(0))).fetchSemanticsNodes().isNotEmpty() }
        return factory.project!!.tracks.first().id
    }

    /** "Show automation" in the menu of the control tagged [control]. */
    private fun ComposeUiTest.showAutomationOf(control: String, scroll: Boolean = false) {
        if (scroll) onNodeWithTag(control).performScrollTo()
        onNodeWithTag(control).performMouseInput { rightClick(center) }
        waitForIdle()
        onNodeWithTag(AutomationTestTags.controlMenuEntry("show")).assertTextEquals(AutomationCopy.showAutomation).performClick()
        waitForIdle()
    }

    /** The lane of the row [row] is on show on [setting], and the request has been taken. */
    private fun ComposeUiTest.assertLaneOn(setting: String, row: Int = 0) {
        onNodeWithTag(AutomationTestTags.lane(row)).assertExists()
        onNodeWithTag(AutomationTestTags.setting(row)).assertContentDescriptionContains(setting, substring = true)
        runOnIdle { assertNull(factory.automation?.request, "the request to show the setting was left standing") }
    }

    /** The engine was asked nothing of its transport since call number [from]. */
    private fun assertPlaybackLeftAlone(from: Int) {
        val since = factory.engineCalls.drop(from).filter { it == "play" || it == "pause" || it.startsWith("seek") }
        assertTrue(since.isEmpty(), "showing a setting touched the transport: $since")
    }

    private fun ComposeUiTest.openTheMixerSheet() {
        if (onAllNodes(hasTestTag(MixerTestTags.TOOLBAR_BUTTON)).fetchSemanticsNodes().isNotEmpty()) {
            onNodeWithTag(MixerTestTags.TOOLBAR_BUTTON).performClick()
        } else {
            onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
            waitForIdle()
            onNodeWithTag(MixerTestTags.OVERFLOW_BUTTON).performClick()
        }
        waitForIdle()
        onNodeWithTag(MixerTestTags.SHEET).assertExists()
    }

    private fun ComposeUiTest.sheetHeight(): Dp = onNodeWithTag(MixerTestTags.SHEET).getUnclippedBoundsInRoot().height

    // --- "Show automation" (FR-010) ------------------------------------------------------------------------------------

    @Test
    fun fromTheNestedSettingsScreenTheScreenStepsBackAndTheTimelineShowsTheLaneOnThatSetting() = runComposeUiTest {
        val track = setShell()
        runOnUiThread { shell.openTrackSettings(track) }
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.ROOT).assertExists()
        onNodeWithTag(PerfAnchors.TIMELINE_ROOT).assertDoesNotExist()
        val calls = runOnIdle { factory.engineCalls.size }

        showAutomationOf(TrackSettingsTestTags.PAN, scroll = true)

        onNodeWithTag(TrackSettingsTestTags.ROOT).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_ROOT).assertIsDisplayed()
        onNodeWithTag(AutomationTestTags.lane(0)).assertIsDisplayed()
        assertLaneOn(AutomationCopy.pan)
        runOnIdle {
            assertNull(shell.uiState.value.nested, "the nested screen is still on the shell's stack")
            assertPlaybackLeftAlone(calls)
        }
    }

    /**
     * Spec US4 and FR-010 with FR-016: "Show automation" on an effect's own knob shows the lane on that knob, a setting
     * the lane's list holds under its effect and marks as the one on show. The case goes through the app's own state:
     * the session's project with the reverb added, the track settings' card, the ViewModel's mapping of the list.
     */
    @Test
    fun fromAnEffectsKnobOnTheSettingsScreenTheTimelineShowsTheLaneOnThatKnob() = runComposeUiTest {
        val track = setShell()
        runOnUiThread {
            factory.edit(AddEffect(RackTarget.Track(track), EffectType.Reverb))
            shell.openTrackSettings(track)
        }
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.ROOT).assertExists()
        val knob = EffectsTestTags.knob(0, ReverbSettings.Decay.id)
        if (onAllNodes(hasTestTag(knob)).fetchSemanticsNodes().isEmpty()) {
            // The card is closed: its header opens it.
            onNodeWithTag(EffectsTestTags.cardHeader(0)).performScrollTo().performClick()
            waitForIdle()
        }
        val calls = runOnIdle { factory.engineCalls.size }

        showAutomationOf(knob, scroll = true)

        onNodeWithTag(TrackSettingsTestTags.ROOT).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_ROOT).assertIsDisplayed()
        onNodeWithTag(AutomationTestTags.lane(0)).assertIsDisplayed()
        assertLaneOn(REVERB_DECAY)
        runOnIdle {
            assertNull(shell.uiState.value.nested, "the nested screen is still on the shell's stack")
            assertPlaybackLeftAlone(calls)
        }

        // The lane's list has the knob under its effect, as the one on show.
        onNodeWithTag(AutomationTestTags.setting(0)).performClick()
        waitForIdle()
        onNodeWithTag(AutomationTestTags.listEffect(0)).assertTextEquals("Reverb").performClick()
        waitForIdle()
        onNodeWithTag(AutomationTestTags.listSetting(0, SettingKey.of(ReverbSettings.Decay))).assertTextEquals("Decay").assertIsSelected()
    }

    @Test
    fun fromTheInlineFormTheFormClosesAndItsRowShowsTheLane() = runComposeUiTest {
        val track = setShell(width = WIDE_WIDTH)
        runOnUiThread { shell.openTrackSettings(track) }
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        val calls = runOnIdle { factory.engineCalls.size }

        showAutomationOf(TrackSettingsTestTags.GAIN_SLIDER, scroll = true)

        onNodeWithTag(TrackSettingsTestTags.INLINE).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.lane(0)).assertIsDisplayed()
        assertLaneOn(AutomationCopy.volume)
        runOnIdle { assertPlaybackLeftAlone(calls) }
    }

    @Test
    fun fromTheMixerSheetAtItsFullHeightTheSheetDropsToHalf() = runComposeUiTest {
        setShell()
        openTheMixerSheet()
        val half = sheetHeight()
        onNodeWithTag(MixerTestTags.HANDLE).performClick()
        waitForIdle()
        val full = sheetHeight()
        assertTrue(full > half + 40.dp, "the sheet did not rise to its full height: $half, then $full")
        val calls = runOnIdle { factory.engineCalls.size }

        showAutomationOf(MixerTestTags.fader(0))

        assertEquals(half, sheetHeight(), "the sheet after \"Show automation\"")
        assertLaneOn(AutomationCopy.volume)
        runOnIdle { assertPlaybackLeftAlone(calls) }
    }

    /**
     * A phone on its side, with the navigation in a rail: the sheet has its one height. In a window this low inside the
     * shell that height leaves a strip's fader no room in view, so the request is made as a control's menu makes it,
     * through a controller's own command; the menu's way to it is the three cases above.
     */
    @Test
    fun whereTheSheetHasOneHeightOnlyItCloses() = runComposeUiTest {
        val track = setShell(width = SHORT_WIDTH, height = SHORT_HEIGHT, layoutMode = LayoutMode.Rail)
        openTheMixerSheet()
        val calls = runOnIdle { factory.engineCalls.size }

        runOnUiThread { factory.showAutomation(AutomationTarget.TrackVolume(track)) }
        waitForIdle()

        onNodeWithTag(MixerTestTags.SHEET).assertDoesNotExist()
        assertLaneOn(AutomationCopy.volume)
        runOnIdle { assertPlaybackLeftAlone(calls) }
    }

    // --- A recorded pass (FR-036) ----------------------------------------------------------------------------------------

    /** The session records a move of the armed fader while the project plays; its notice's "Show" opens the lane on what was written. */
    @Test
    fun showOnTheNoticeOfARecordedPassOpensTheLaneOnWhatWasWritten() = runComposeUiTest {
        val track = setShell()
        val volume = AutomationTarget.TrackVolume(track)
        // A playing project never comes to rest: the clock is the test's while it plays.
        mainClock.autoAdvance = false
        runOnUiThread {
            factory.arm(volume)
            factory.at(FROM_BEATS)
            factory.play()
        }
        pass()
        runOnUiThread {
            factory.edit(SetGain(track, GainDb(-12f)))
            factory.at(TO_BEATS)
            factory.pause()
        }
        pass()
        mainClock.autoAdvance = true
        waitForIdle()
        val written = runOnIdle { assertNotNull(factory.project?.automation(volume), "the pass wrote no curve") }
        assertTrue(written.on && written.points.isNotEmpty(), "the pass's curve: $written")
        onNodeWithTag(AutomationTestTags.lane(0)).assertDoesNotExist()
        val calls = runOnIdle { factory.engineCalls.size }

        onNodeWithTag(AutomationTestTags.NOTICE_SHOW).assertTextEquals(AutomationCopy.show).performClick()
        waitForIdle()

        onNodeWithTag(AutomationTestTags.lane(0)).assertIsDisplayed()
        assertLaneOn(AutomationCopy.volume)
        onNodeWithTag(AutomationTestTags.NOTICE_SHOW).assertDoesNotExist()
        runOnIdle {
            assertFalse(factory.automation?.lanes.isNullOrEmpty(), "no lane is open in the view")
            assertPlaybackLeftAlone(calls)
        }
    }

    /** Some frames of the test's clock, and whatever the main thread was handed meanwhile. */
    private fun ComposeUiTest.pass() {
        repeat(PASS_FRAMES) {
            mainClock.advanceTimeByFrame()
            waitForIdle()
        }
    }

    private companion object {
        /** A phone's window, a window past the inline form's 840 dp, and a phone's on its side, where the sheet has one height. */
        val PHONE_WIDTH = 360.dp
        val PHONE_HEIGHT = 700.dp
        val WIDE_WIDTH = 1000.dp
        val SHORT_WIDTH = 740.dp
        val SHORT_HEIGHT = 360.dp

        const val LOAD_MS = 10_000L

        /** The lane's name of the first reverb's Decay knob (`AutomationCopy.title`). */
        const val REVERB_DECAY = "Reverb · Decay"
        const val PASS_FRAMES = 6
        const val FROM_BEATS = 4.0
        const val TO_BEATS = 8.0
    }
}
