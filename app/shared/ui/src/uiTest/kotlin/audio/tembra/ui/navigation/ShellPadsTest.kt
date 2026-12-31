package audio.tembra.ui.navigation

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.findPatternClip
import audio.tembra.ui.pads.PadsTestTags
import kotlin.test.assertNotNull
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertTextEquals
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.PrimaryModifier
import audio.tembra.ui.shortcuts.ShortcutPlatform
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import audio.tembra.ui.drop.FakeProjectFromAudio
import audio.tembra.ui.drop.NoOpenedFiles
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.session.FakePlaybackGuard
import audio.tembra.ui.session.FakeSessionActivity
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineTestTags
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pads in the shell (feature 014, T046; spec FR-001, FR-004; contracts/pads-ui.md §1): the fourth of five icon-only
 * items in the bar and in the rail (Profile is hidden since 2026-12-27), named "Pads"; between the Timeline and Pads a
 * playing project is neither stopped nor questioned, and towards a screen without the transport bar it is questioned; Back on Pads shows the Timeline as
 * it was left, its scroll and zoom included.
 */
@OptIn(ExperimentalTestApi::class)
class ShellPadsTest {

    private class TestViewModelStoreOwner : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore = ViewModelStore()
    }

    private val order = listOf("timeline", "tuner", "metronome", "pads", "projects")
    private val factory by lazy { TestViewModelFactory() }

    private fun ComposeUiTest.withShellLocals(content: @Composable () -> Unit) {
        setContent {
            val owner = remember { TestViewModelStoreOwner() }
            val viewModels = remember { TestViewModelFactory() }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalMetroViewModelFactory provides viewModels) {
                TembraTheme(content)
            }
        }
    }

    /** The shell over the demo project with a real [ShellViewModel] behind it, without motion, in a phone's window. */
    private fun ComposeUiTest.setShell(shell: ShellViewModel) {
        setContent {
            LaunchedEffect(factory) { factory.openDemo() }
            val owner = remember { TestViewModelStoreOwner() }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    // Ctrl on both lanes: on iPad the menu bar serves the Command chords, so the test takes Android's way.
                    CompositionLocalProvider(
                        LocalTembraMotion provides TembraMotion(reduceMotion = true),
                        LocalShortcutPlatform provides ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false),
                    ) {
                        val state by shell.uiState.collectAsState()
                        Box(Modifier.requiredSize(360.dp, 700.dp)) {
                            NavigationShellContent(state = state, layoutMode = LayoutMode.BottomBar, onSelect = shell::select, onBack = { shell.back() })
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    @Test
    fun fiveIconOnlyItemsStandInTheNavigationsOrderInTheBarAndInTheRail() = runComposeUiTest {
        var layoutMode by mutableStateOf(LayoutMode.BottomBar)
        withShellLocals { NavigationShellContent(ShellUiState(), layoutMode, onSelect = {}, onBack = {}) }
        assertEquals(order, Destination.shown(drumSequencer = true).map { it.id })
        val textNodes = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)
        for ((mode, chrome) in listOf(LayoutMode.BottomBar to "chrome.bottomBar", LayoutMode.Rail to "chrome.rail")) {
            layoutMode = mode
            waitForIdle()
            onAllNodes(hasAnyAncestor(hasTestTag(chrome)) and hasTestTagPrefix("nav.item.")).assertCountEquals(5)
            onAllNodes(hasAnyAncestor(hasTestTag(chrome)) and textNodes, useUnmergedTree = true).assertCountEquals(0)
            val bounds = order.map { onNodeWithTag("nav.item.$it").getUnclippedBoundsInRoot() }
            val along = bounds.map { if (mode == LayoutMode.BottomBar) it.left else it.top }
            assertEquals(along.sorted(), along, "$mode: the items are not in the navigation's order")
            assertTrue(along.zipWithNext().all { (a, b) -> b > a }, "$mode: two items share a place")
            onNodeWithTag(PerfAnchors.NAV_PADS).assertContentDescriptionEquals("Pads")
        }
    }

    /** Icon-only controls show their name on hover (Constitution IV). */
    @Test
    fun hoveringThePadsItemShowsItsName() = runComposeUiTest {
        withShellLocals { NavigationShellContent(ShellUiState(), LayoutMode.Rail, onSelect = {}, onBack = {}) }
        onNode(hasText("Pads")).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.NAV_PADS).performMouseInput { moveTo(center) }
        waitForIdle()
        onNode(hasText("Pads")).assertExists()
    }

    @Test
    fun selectingPadsShowsItsScreenAndMarksItsItem() = runComposeUiTest {
        val guard = FakePlaybackGuard()
        val shell = ShellViewModel(guard, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), FakeWindowCapabilities())
        setShell(shell)
        onNodeWithTag(PerfAnchors.NAV_PADS).performClick()
        waitForIdle()
        onNodeWithTag(PerfAnchors.PADS_ROOT).assertIsDisplayed()
        onNodeWithTag(PerfAnchors.NAV_PADS).assertIsSelected()
        onNodeWithTag(TimelineTestTags.ROOT).assertDoesNotExist()
        assertEquals(listOf(true), guard.padsVisibility)
    }

    @Test
    fun aPlayingProjectIsNotQuestionedBetweenTheTimelineAndPadsAndIsQuestionedTowardsProjects() = runComposeUiTest {
        val guard = FakePlaybackGuard(isPlaying = true)
        val shell = ShellViewModel(guard, FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), FakeWindowCapabilities())
        setShell(shell)
        onNodeWithTag(PerfAnchors.NAV_PADS).performClick()
        waitForIdle()
        onNodeWithTag(PerfAnchors.PADS_ROOT).assertIsDisplayed()
        onNodeWithTag(PerfAnchors.NAV_TIMELINE).performClick()
        waitForIdle()
        onNodeWithTag(TimelineTestTags.ROOT).assertIsDisplayed()
        onNodeWithTag(PerfAnchors.NAV_PADS).performClick()
        waitForIdle()
        assertEquals(0, guard.asked, "nothing is asked between the two screens that carry the transport bar")
        assertTrue(guard.hostVisibility.all { it }, "the transport stayed attached: ${guard.hostVisibility}")

        onNodeWithTag(PerfAnchors.NAV_PROJECTS).performClick()
        waitForIdle()
        assertEquals(1, guard.asked)
        onNodeWithTag(PerfAnchors.PADS_ROOT).assertIsDisplayed()
        runOnIdle { guard.answerLeave(false) }
        waitForIdle()
        onNodeWithTag(PerfAnchors.PADS_ROOT).assertIsDisplayed()
        onNodeWithTag(PerfAnchors.NAV_PADS).assertIsSelected()
    }

    /** The Timeline's entry never leaves the back stack under Pads, so what the user had in view is there on return. */
    @Test
    fun backOnPadsShowsTheTimelineWithItsScrollAndZoomAsTheyWere() = runComposeUiTest {
        val shell = ShellViewModel(FakePlaybackGuard(), FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), FakeWindowCapabilities())
        setShell(shell)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasTestTag(TimelineTestTags.clip(0))).fetchSemanticsNodes().isNotEmpty() }
        val untouched = onNodeWithTag(TimelineTestTags.OVERVIEW_WINDOW).getUnclippedBoundsInRoot()
        // Both fingers land on the clip at every density, in dp from its left edge: a second finger on a clip after a
        // first one on the empty lane does not zoom (seen at 560 dpi, NOTES.md 2026-12-31), which is not this test's matter.
        val lane = onNodeWithTag(TimelineTestTags.lane(0)).fetchSemanticsNode().positionInRoot
        val clip = onNodeWithTag(TimelineTestTags.clip(0)).fetchSemanticsNode().positionInRoot
        val edge = clip.x - lane.x
        onNodeWithTag(TimelineTestTags.lane(0)).performTouchInput {
            val y = centerY
            fun at(dp: Float) = Offset(edge + dp * density, y)
            pinch(start0 = at(50f), end0 = at(10f), start1 = at(70f), end1 = at(110f))
        }
        onNodeWithTag(TimelineTestTags.lane(0)).performTouchInput { swipeLeft(startX = 200f * density, endX = 80f * density) }
        waitForIdle()
        val before = onNodeWithTag(TimelineTestTags.OVERVIEW_WINDOW).getUnclippedBoundsInRoot()
        assertTrue(
            abs((before.left - untouched.left).value) > 0.5f || abs((before.right - untouched.right).value) > 0.5f,
            "the gestures changed neither scroll nor zoom: $untouched",
        )

        onNodeWithTag(PerfAnchors.NAV_PADS).performClick()
        waitForIdle()
        onNodeWithTag(PerfAnchors.PADS_ROOT).assertIsDisplayed()
        runOnIdle { assertTrue(shell.back()) }
        waitForIdle()
        onNodeWithTag(TimelineTestTags.ROOT).assertIsDisplayed()
        val after = onNodeWithTag(TimelineTestTags.OVERVIEW_WINDOW).getUnclippedBoundsInRoot()
        assertTrue(abs((after.left - before.left).value) < 0.5f, "the scroll moved: ${before.left} became ${after.left}")
        assertTrue(abs((after.right - before.right).value) < 0.5f, "the zoom changed: ${before.right} became ${after.right}")
    }

    /**
     * Spec FR-060 through the screen: "Clear pattern" acts at once, and the snackbar's "Undo" brings every hit back.
     * Pads takes its window class from the window the test runs in, so Clear pattern is the row's button or the
     * overflow's entry as that window has it; `PadsToolsTest` holds where each window puts it.
     */
    @Test
    fun clearPatternShowsPatternClearedWhoseUndoBringsTheHitsBack() = runComposeUiTest {
        val shell = ShellViewModel(FakePlaybackGuard(), FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), FakeWindowCapabilities())
        setShell(shell)
        waitUntil(timeoutMillis = 10_000) { factory.project != null }
        val beat = ClipId("beat")
        runOnIdle {
            factory.edit(AddDrumTrack(atBeats = Beats(0.0), clipId = beat))
            factory.edit(SetHit(beat, DrumSound.Kick, bar = 0, step = 0, level = HitLevel.Accent))
            factory.edit(SetHit(beat, DrumSound.Snare, bar = 0, step = 4, level = HitLevel.Normal))
        }
        val hits = { assertNotNull(factory.project?.findPatternClip(beat)).pattern.hits }
        val before = runOnIdle { hits() }
        assertEquals(2, before.size)
        onNodeWithTag(PerfAnchors.NAV_PADS).performClick()
        waitForIdle()
        onNodeWithTag(PerfAnchors.PADS_ROOT).assertIsDisplayed()
        if (onAllNodes(hasTestTag(PadsTestTags.CLEAR)).fetchSemanticsNodes().isNotEmpty()) {
            onNodeWithTag(PadsTestTags.CLEAR).performClick()
        } else {
            onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
            onNodeWithTag(PadsTestTags.overflowEntry("clearPattern")).assertTextEquals("Clear pattern").performClick()
        }
        waitForIdle()
        runOnIdle { assertTrue(hits().isEmpty(), "cleared at once, without a question") }
        onNodeWithText("Pattern cleared").assertIsDisplayed()
        onNodeWithText("Undo").performClick()
        waitForIdle()
        runOnIdle { assertEquals(before, hits(), "the snackbar's Undo brings every hit back") }
        onNodeWithText("Pattern cleared").assertDoesNotExist()
    }

    /**
     * Spec FR-066 (T125): the primary modifier with a digit selects the destination in that place of the navigation's
     * order, Pads with 4, from wherever the keyboard is: each destination's root takes the focus when it comes, so the
     * next chord reaches the shell from it. The test graph builds the Timeline's, Pads' and Projects' screens; that 1 to
     * 6 are the six destinations' chords is `ShortcutCatalogueTest`'s, and the iPad's ⌘4 is `KeyboardTests`'.
     */
    @Test
    fun thePrimaryModifierWithADigitSelectsTheDestinationInItsPlace() = runComposeUiTest {
        val shell = ShellViewModel(FakePlaybackGuard(), FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), FakeWindowCapabilities())
        setShell(shell)
        waitUntil(timeoutMillis = 10_000) { factory.project != null }
        val digits = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five)
        // Pads from the Timeline, Projects from Pads, Pads from Projects, then back to the Timeline.
        val walk = listOf(4, 5, 4, 1)
        for (number in walk) {
            onRoot().performKeyInput {
                keyDown(Key.CtrlLeft)
                pressKey(digits[number - 1])
                keyUp(Key.CtrlLeft)
            }
            waitForIdle()
            val id = order[number - 1]
            onNodeWithTag("nav.item.$id").assertIsSelected()
            for (other in order - id) onNodeWithTag("nav.item.$other").assertIsNotSelected()
        }
        onNodeWithTag(TimelineTestTags.ROOT).assertIsDisplayed()
    }

    private fun hasTestTagPrefix(prefix: String): SemanticsMatcher =
        SemanticsMatcher("has a test tag that starts with $prefix") { node ->
            node.config.getOrElseNullable(SemanticsProperties.TestTag) { null }?.startsWith(prefix) == true
        }
}
