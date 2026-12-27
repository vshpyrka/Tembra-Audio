package audio.tembra.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.ui.drop.FakeProjectFromAudio
import audio.tembra.ui.drop.NoOpenedFiles
import audio.tembra.ui.pads.LocalDrumSequencerShown
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.session.FakePlaybackGuard
import audio.tembra.ui.session.FakeSessionActivity
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.PrimaryModifier
import audio.tembra.ui.shortcuts.ShortcutPlatform
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCopy
import audio.tembra.ui.timeline.TimelineTestTags
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The drum sequencer hidden (release builds, the owner's decision of 2026-12-25, while it is tested by hand): the shell
 * shows four items without Pads in the bar and in the rail (Profile is hidden in every build since 2026-12-27), the
 * primary modifier with 4 or 6 opens nothing while 5 keeps Projects, and a drum track already in the project keeps its pattern
 * clip on the Timeline with no button into the sequencer. [ShellPadsTest] holds the shell with the sequencer shown.
 */
@OptIn(ExperimentalTestApi::class)
class ShellDrumSequencerHiddenTest {

    private class TestViewModelStoreOwner : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore = ViewModelStore()
    }

    private val order = listOf("timeline", "tuner", "metronome", "projects")
    private val factory by lazy { TestViewModelFactory() }

    /** [content] with the sequencer hidden, the factory's ViewModels, no motion and Ctrl as the primary modifier. */
    private fun ComposeUiTest.withSequencerHidden(content: @Composable () -> Unit) {
        setContent {
            val owner = remember { TestViewModelStoreOwner() }
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides owner,
                LocalMetroViewModelFactory provides factory,
                LocalDrumSequencerShown provides false,
            ) {
                TembraTheme {
                    // Ctrl on both lanes: on iPad the menu bar serves the Command chords, so the test takes Android's way.
                    CompositionLocalProvider(
                        LocalTembraMotion provides TembraMotion(reduceMotion = true),
                        LocalShortcutPlatform provides ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false),
                        content = content,
                    )
                }
            }
        }
    }

    /** The shell over the demo project with a real [ShellViewModel] behind it, in a phone's window. */
    private fun ComposeUiTest.setShell(shell: ShellViewModel) {
        withSequencerHidden {
            LaunchedEffect(factory) { factory.openDemo() }
            val state by shell.uiState.collectAsState()
            Box(Modifier.requiredSize(360.dp, 700.dp)) {
                NavigationShellContent(state = state, layoutMode = LayoutMode.BottomBar, onSelect = shell::select, onBack = { shell.back() })
            }
        }
        waitUntil(timeoutMillis = 10_000) { factory.project != null }
        waitForIdle()
    }

    private fun shell() = ShellViewModel(FakePlaybackGuard(), FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), FakeWindowCapabilities())

    @Test
    fun fourItemsWithoutPadsStandInTheNavigationsOrderInTheBarAndInTheRail() = runComposeUiTest {
        var layoutMode by mutableStateOf(LayoutMode.BottomBar)
        withSequencerHidden { NavigationShellContent(ShellUiState(), layoutMode, onSelect = {}, onBack = {}) }
        for ((mode, chrome) in listOf(LayoutMode.BottomBar to "chrome.bottomBar", LayoutMode.Rail to "chrome.rail")) {
            layoutMode = mode
            waitForIdle()
            onAllNodes(hasAnyAncestor(hasTestTag(chrome)) and hasTestTagPrefix("nav.item.")).assertCountEquals(4)
            onNodeWithTag(PerfAnchors.NAV_PADS).assertDoesNotExist()
            val along = order.map { id -> onNodeWithTag("nav.item.$id").getUnclippedBoundsInRoot().let { if (mode == LayoutMode.BottomBar) it.left else it.top } }
            assertEquals(along.sorted(), along, "$mode: the items are not in the navigation's order")
        }
    }

    /** Pads' and Profile's digits open nothing; the others keep their places, so the chords are the same when they come back. */
    @Test
    fun thePrimaryModifierWithFourOrSixOpensNothingAndTheOtherDigitsKeepTheirPlaces() = runComposeUiTest {
        val shell = shell()
        setShell(shell)
        val steps = listOf(Key.Four to Destination.Timeline, Key.Five to Destination.Projects, Key.Four to Destination.Projects, Key.Six to Destination.Projects)
        for ((digit, expected) in steps) {
            onRoot().performKeyInput {
                keyDown(Key.CtrlLeft)
                pressKey(digit)
                keyUp(Key.CtrlLeft)
            }
            waitForIdle()
            assertEquals(expected, shell.uiState.value.selected, "after Ctrl+$digit")
            onNodeWithTag(PerfAnchors.PADS_ROOT).assertDoesNotExist()
        }
    }

    @Test
    fun aDrumTrackAlreadyInTheProjectKeepsItsPatternClipAndHasNoWayIntoTheSequencer() = runComposeUiTest {
        setShell(shell())
        runOnIdle { factory.edit(AddDrumTrack(atBeats = Beats(0.0), clipId = ClipId("beat"))) }
        waitForIdle()
        // The demo's four tracks come first: the new one is the fifth, below the phone's window until the list scrolls.
        assertEquals(5, runOnIdle { factory.project?.tracks?.size })
        onNodeWithTag(TimelineTestTags.TRACK_LIST).performScrollToNode(hasTestTag(TimelineTestTags.patternClip(0)))
        onNodeWithTag(TimelineTestTags.patternClip(0)).assertExists()
        onNodeWithTag(TimelineTestTags.trackMenu(4)).assertExists()
        onNodeWithTag(TimelineTestTags.pads(4)).assertDoesNotExist()
        onAllNodes(hasContentDescription(TimelineCopy.openDrumSequencer)).assertCountEquals(0)
        onNodeWithTag(PerfAnchors.PADS_ROOT).assertDoesNotExist()
    }

    private fun hasTestTagPrefix(prefix: String): SemanticsMatcher =
        SemanticsMatcher("has a test tag that starts with $prefix") { node ->
            node.config.getOrElseNullable(SemanticsProperties.TestTag) { null }?.startsWith(prefix) == true
        }
}
