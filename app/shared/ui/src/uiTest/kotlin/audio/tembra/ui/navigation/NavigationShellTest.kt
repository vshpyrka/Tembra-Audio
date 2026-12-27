package audio.tembra.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assert
import audio.tembra.ui.perf.PerfAnchors
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.TrackId
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.drop.FakeProjectFromAudio
import audio.tembra.ui.drop.NoOpenedFiles
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.effects.MasterEffectsKey
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.session.FakePlaybackGuard
import audio.tembra.ui.session.FakeSessionActivity
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineLayout
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.tracksettings.SettingsSection
import audio.tembra.ui.tracksettings.TrackSettingsKey
import audio.tembra.ui.tracksettings.TrackSettingsTestTags
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Drives the stateless shell through every layout (spec FR-004 to FR-009, FR-020). The shell starts on Timeline (Home was
 * removed on 2026-10-17) and the destination switched to is Projects, both placeholders: the Tuner and Metronome screens
 * obtain a ViewModel from the Metro graph, which these tests do not provide.
 */
@OptIn(ExperimentalTestApi::class)
class NavigationShellTest {

    private class TestViewModelStoreOwner : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore = ViewModelStore()
    }

    /** Frames the NavDisplay needs to start a transition or dispose the outgoing entry once it has ended. */
    private val SETTLE_FRAMES = 3

    private val zeroScale = object : MotionDurationScale {
        override val scaleFactor: Float get() = 0f
    }

    private var inputModeManager: InputModeManager? = null

    /** TembraNavDisplay installs the ViewModel-store entry decorator, which needs a store owner above it. */
    private fun ComposeUiTest.withShellLocals(content: @Composable () -> Unit) {
        setContent {
            inputModeManager = LocalInputModeManager.current
            val owner = remember { TestViewModelStoreOwner() }
            val factory = remember { TestViewModelFactory() }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalMetroViewModelFactory provides factory) {
                TembraTheme(content)
            }
        }
    }

    @Test
    fun bottomBarLayout() = runComposeUiTest {
        withShellLocals { NavigationShellContent(ShellUiState(), LayoutMode.BottomBar, onSelect = {}, onBack = {}) }
        onNodeWithTag("chrome.bottomBar").assertExists()
        onNodeWithTag("chrome.rail").assertDoesNotExist()
        onNodeWithTag("chrome.supportingPane").assertDoesNotExist()
        for (destination in Destination.shown(drumSequencer = true)) {
            onNodeWithTag("nav.item.${destination.id}").assertExists()
        }
        onNodeWithTag("screen.timeline").assertIsDisplayed()
    }

    /**
     * The frame has no top bar (2026-10-16): the selected item names the destination, so the content starts right under
     * the status bar (the safe-drawing top inset, zero where the window does not draw behind it) in every layout, and
     * the rail's surface reaches the top edge while its items stay clear of the inset.
     */
    @Test
    fun noLayoutHasATopBarAndTheContentStartsAtTheTopInset() = runComposeUiTest {
        var layoutMode by mutableStateOf(LayoutMode.BottomBar)
        var topInset = 0.dp
        withShellLocals {
            topInset = with(LocalDensity.current) { WindowInsets.safeDrawing.getTop(this).toDp() }
            NavigationShellContent(ShellUiState(), layoutMode, onSelect = {}, onBack = {})
        }
        for (mode in LayoutMode.entries) {
            layoutMode = mode
            waitForIdle()
            onNodeWithTag("chrome.topBar").assertDoesNotExist()
            val shell = onNodeWithTag("nav.shell").getUnclippedBoundsInRoot()
            val start = onNodeWithTag("screen.timeline").getUnclippedBoundsInRoot()
            val expected = topInset // the Timeline's root fills its entry from the inset down (feature 009)
            assertTrue(abs((start.top - shell.top - expected).value) < 0.5f, "$mode: Timeline starts ${start.top - shell.top} below the shell's top, not $expected (inset $topInset)")
            if (mode == LayoutMode.BottomBar) continue
            assertTrue(abs((onNodeWithTag("chrome.rail").getUnclippedBoundsInRoot().top - shell.top).value) < 0.5f, "$mode: the rail does not reach the top edge")
            val firstItem = onNodeWithTag("nav.item.${Destination.entries.first().id}").getUnclippedBoundsInRoot()
            assertTrue(firstItem.top >= shell.top + topInset - 0.5.dp, "$mode: the first rail item (${firstItem.top}) is under the top inset $topInset")
        }
    }

    /**
     * T153: the system's back-gesture zone under a rail is consumed by the frame, so the Timeline's overview strip keeps
     * only the 16 dp page margin from the content beside the rail: from its start beside the start rail (after the
     * 200 dp header column where the Timeline is expanded), from its end beside the iPhone Duo's end rail. Where the
     * platform reports no zone wider than the margin this holds without the consumption; with Android's gesture
     * navigation (a 30 dp zone) the strip would otherwise sit 30 dp in.
     */
    @Test
    fun theOverviewStripIsNotInsetAgainForTheGestureZoneUnderARail() = runComposeUiTest {
        var layoutMode by mutableStateOf(LayoutMode.Rail)
        var windowMode = LayoutMode.BottomBar
        var density = 1f
        var margin = 0.dp
        var headerColumn = 0.dp
        withShellLocals {
            // What TimelineScreen derives its layout from: the window's own mode, not the one the test forces on the frame.
            windowMode = rememberLayoutMode()
            density = LocalDensity.current.density
            margin = TembraTheme.spacing.pageMargin
            headerColumn = TembraTheme.spacing.headerColumnWidth
            NavigationShellContent(ShellUiState(), layoutMode, onSelect = {}, onBack = {})
        }
        // One pixel of rounding room.
        val onePixel = 1f / density
        val content = onNodeWithTag("screen.timeline").getUnclippedBoundsInRoot()
        val header = if (TimelineLayout.from(content.width, content.height, windowMode).pinnedHeaders) headerColumn else 0.dp
        val start = onNodeWithTag(TimelineTestTags.OVERVIEW).getUnclippedBoundsInRoot().left - content.left - header
        assertTrue(abs((start - margin).value) <= onePixel, "beside the rail the strip starts $start after the content (header $header), not $margin")
        layoutMode = LayoutMode.EndRail
        waitForIdle()
        val endContent = onNodeWithTag("screen.timeline").getUnclippedBoundsInRoot()
        val end = endContent.right - onNodeWithTag(TimelineTestTags.OVERVIEW).getUnclippedBoundsInRoot().right
        assertTrue(abs((end - margin).value) <= onePixel, "beside the end rail the strip ends $end before the content, not $margin")
    }

    @Test
    fun railLayout() = runComposeUiTest {
        withShellLocals { NavigationShellContent(ShellUiState(), LayoutMode.Rail, onSelect = {}, onBack = {}) }
        onNodeWithTag("chrome.rail").assertExists()
        onNodeWithTag("chrome.bottomBar").assertDoesNotExist()
        onNodeWithTag("chrome.supportingPane").assertDoesNotExist()
        for (destination in Destination.shown(drumSequencer = true)) {
            onNodeWithTag("nav.item.${destination.id}").assertExists()
        }
        onNodeWithTag("screen.timeline").assertIsDisplayed()
    }

    @Test
    fun railWithPanelWithoutSupportingContentShowsNoPane() = runComposeUiTest {
        withShellLocals { NavigationShellContent(ShellUiState(Destination.Projects), LayoutMode.RailWithPanel, onSelect = {}, onBack = {}) }
        onNodeWithTag("chrome.rail").assertExists()
        onNodeWithTag("chrome.bottomBar").assertDoesNotExist()
        onNodeWithTag("chrome.supportingPane").assertDoesNotExist()
        onNodeWithTag("screen.projects").assertIsDisplayed()
    }

    @Test
    fun layoutSwitchKeepsTheSelection() = runComposeUiTest {
        var layoutMode by mutableStateOf(LayoutMode.BottomBar)
        withShellLocals { NavigationShellContent(ShellUiState(Destination.Projects), layoutMode, onSelect = {}, onBack = {}) }
        for (mode in listOf(LayoutMode.Rail, LayoutMode.RailWithPanel, LayoutMode.BottomBar)) {
            layoutMode = mode
            waitForIdle()
            onNodeWithTag("nav.item.projects").assertIsSelected()
            onNodeWithTag("screen.projects").assertIsDisplayed()
        }
    }

    /** Home and its Library panel were removed on 2026-10-17: no destination declares supporting content now. */
    @Test
    fun railWithPanelShowsNoPaneOnAnyDestination() = runComposeUiTest {
        var state by mutableStateOf(ShellUiState())
        withShellLocals { NavigationShellContent(state, LayoutMode.RailWithPanel, onSelect = {}, onBack = {}) }
        for (destination in listOf(Destination.Timeline, Destination.Projects)) {
            state = ShellUiState(destination)
            waitForIdle()
            onNodeWithTag("screen.${destination.id}").assertIsDisplayed()
            onNodeWithTag("chrome.supportingPane").assertDoesNotExist()
        }
    }

    /**
     * Profile is hidden in every build while it is a placeholder (the owner's decision of 2026-12-27): no layout has its
     * item, and a saved back stack that stood on it returns to Timeline.
     */
    @Test
    fun profileIsInNoLayoutAndASavedSelectionOfItReturnsToTimeline() = runComposeUiTest {
        var layoutMode by mutableStateOf(LayoutMode.BottomBar)
        var state by mutableStateOf(ShellUiState())
        withShellLocals { NavigationShellContent(state, layoutMode, onSelect = { state = ShellUiState(it) }, onBack = {}) }
        for (mode in LayoutMode.entries) {
            layoutMode = mode
            waitForIdle()
            onNodeWithTag("nav.item.profile").assertDoesNotExist()
        }
        state = ShellUiState(Destination.Profile)
        waitForIdle()
        assertEquals(Destination.Timeline, state.selected)
        onNodeWithTag("screen.timeline").assertIsDisplayed()
        onNodeWithTag("screen.profile").assertDoesNotExist()
    }

    /** The start destination is the arranger itself (feature 009): its toolbar and transport bar, no placeholder sentence. */
    @Test
    fun timelineShowsTheArrangerChrome() = runComposeUiTest {
        withShellLocals { NavigationShellContent(ShellUiState(), LayoutMode.BottomBar, onSelect = {}, onBack = {}) }
        onNodeWithTag("screen.timeline").assertIsDisplayed()
        onNodeWithTag("timeline.toolbar").assertExists()
        onNodeWithTag("transport.bar").assertExists()
        onNodeWithTag("screen.timeline.message").assertDoesNotExist()
    }

    /** The items show icons only (2026-10-17): no text in the bar or the rail, each label is the item's description. */
    @Test
    fun navigationItemsShowIconsWithoutLabelsInBothLayouts() = runComposeUiTest {
        var layoutMode by mutableStateOf(LayoutMode.BottomBar)
        withShellLocals { NavigationShellContent(ShellUiState(), layoutMode, onSelect = {}, onBack = {}) }
        val textNodes = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)
        for ((mode, chrome) in listOf(LayoutMode.BottomBar to "chrome.bottomBar", LayoutMode.Rail to "chrome.rail")) {
            layoutMode = mode
            waitForIdle()
            onAllNodes(hasAnyAncestor(hasTestTag(chrome)) and textNodes, useUnmergedTree = true).assertCountEquals(0)
            for (destination in Destination.shown(drumSequencer = true)) {
                onNodeWithTag("nav.item.${destination.id}").assertContentDescriptionEquals(destination.label)
            }
        }
    }

    @Test
    fun selectingAnItemCallsOnSelectAndMarksIt() = runComposeUiTest {
        var state by mutableStateOf(ShellUiState())
        var selected: Destination? = null
        withShellLocals { NavigationShellContent(state, LayoutMode.BottomBar, onSelect = { selected = it }, onBack = {}) }
        onNodeWithTag("nav.item.projects").performClick()
        assertEquals(Destination.Projects, selected)
        state = ShellUiState(Destination.Projects)
        waitForIdle()
        onNodeWithTag("nav.item.projects").assertIsSelected()
        onNodeWithTag("nav.item.timeline").assertIsNotSelected()
        onNodeWithTag("screen.projects").assertIsDisplayed()
    }

    @Test
    fun reselectingTheActiveItemIsANoOp() = runComposeUiTest {
        var selected: Destination? = null
        withShellLocals { NavigationShellContent(ShellUiState(), LayoutMode.BottomBar, onSelect = { selected = it }, onBack = {}) }
        onNodeWithTag("nav.item.timeline").performClick()
        assertNull(selected)
    }

    @Test
    fun transitionFinishesWithinTheStandardDuration() = runComposeUiTest {
        var state by mutableStateOf(ShellUiState())
        withShellLocals { NavigationShellContent(state, LayoutMode.BottomBar, onSelect = {}, onBack = {}) }
        mainClock.autoAdvance = false
        state = ShellUiState(Destination.Projects)
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
        // Mid-fade both destinations are on screen: no blank frame (spec SC-002).
        onNodeWithTag("screen.projects").assertIsDisplayed()
        onNodeWithTag("screen.timeline").assertExists()
        mainClock.advanceTimeBy(300)
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
        onNodeWithTag("screen.projects").assertIsDisplayed()
        onNodeWithTag("screen.timeline").assertDoesNotExist()
    }

    @Test
    fun reduceMotionSwitchesInstantly() = runComposeUiTest(effectContext = zeroScale) {
        var state by mutableStateOf(ShellUiState())
        withShellLocals { NavigationShellContent(state, LayoutMode.BottomBar, onSelect = {}, onBack = {}) }
        mainClock.autoAdvance = false
        state = ShellUiState(Destination.Projects)
        repeat(SETTLE_FRAMES) { mainClock.advanceTimeByFrame() }
        // A few frames later (well under the 300 ms fade) the switch is complete: no outgoing screen remains.
        onNodeWithTag("screen.projects").assertIsDisplayed()
        onNodeWithTag("screen.timeline").assertDoesNotExist()
    }

    /**
     * Feature 013 (spec FR-004, FR-060; T110): the master effects entry shows above the Timeline inside the shell's
     * frame, at any width, with the navigation still in place, and its back control reports Back to the shell.
     */
    @Test
    fun theMasterEffectsEntryShowsAboveTheTimelineAndGoesBack() = runComposeUiTest {
        var state by mutableStateOf(ShellUiState())
        var backs = 0
        withShellLocals { NavigationShellContent(state, LayoutMode.BottomBar, onSelect = {}, onBack = { backs++ }) }
        onNodeWithTag("screen.timeline").assertExists()
        state = ShellUiState(nested = MasterEffectsKey)
        waitForIdle()
        onNodeWithTag("screen.masterEffects").assertIsDisplayed()
        onNodeWithTag("screen.timeline").assertDoesNotExist()
        onNodeWithTag("nav.item.timeline").assertIsSelected()
        onNodeWithTag("masterEffects.close").performClick()
        assertEquals(1, backs)
        state = ShellUiState()
        waitForIdle()
        onNodeWithTag("screen.timeline").assertIsDisplayed()
        onNodeWithTag("screen.masterEffects").assertDoesNotExist()
    }

    // --- Feature 013, spec FR-006 (T184): the settings follow the window across 840 dp from the screen too ---------------

    // Made by the tests that use them: the others compose the shell over no project and no ViewModel of its own.
    private val effectsFactory by lazy { TestViewModelFactory() }
    private val shell by lazy { ShellViewModel(FakePlaybackGuard(), FakeSessionActivity(), NoOpenedFiles, FakeProjectFromAudio(), FakeWindowCapabilities()) }
    private var windowWidth by mutableStateOf(360.dp)

    /**
     * The shell in a window [windowWidth] wide and 700 dp tall over the demo project, its state and its screens'
     * requests the shell's own ViewModel's, as in the app; without motion, so a screen is there or gone at once.
     * Returns the first track, which has [effect] in its rack.
     */
    private fun ComposeUiTest.setShellOverTheDemo(effect: EffectType): TrackId {
        setContent {
            LaunchedEffect(effectsFactory) { effectsFactory.openDemo() }
            val owner = remember { TestViewModelStoreOwner() }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalMetroViewModelFactory provides effectsFactory) {
                TembraTheme {
                    CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                        val state by shell.uiState.collectAsState()
                        Box(Modifier.requiredSize(windowWidth, 700.dp)) {
                            NavigationShellContent(
                                state = state,
                                layoutMode = LayoutMode.BottomBar,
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
        waitUntil(timeoutMillis = 5_000) { effectsFactory.project != null }
        val first = effectsFactory.project!!.tracks.first().id
        runOnUiThread { effectsFactory.edit(AddEffect(RackTarget.Track(first), effect)) }
        waitForIdle()
        return first
    }

    /**
     * A window that grows past 840 dp while a track's settings screen is on top moves the settings inline under the
     * track, the open card and the selected band kept; until 2026-11-24 the screen stayed, because the Timeline, which
     * hands the form over, is not composed under it. Shrunk again, the window has the screen back.
     */
    @Test
    fun aWindowThatGrowsWhileATracksSettingsScreenIsOnTopMovesThemInline() = runComposeUiTest {
        val track = setShellOverTheDemo(EffectType.ParametricEq)
        runOnUiThread { shell.openTrackSettings(track, SettingsSection.Effects) }
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.ROOT).assertExists()
        onNodeWithTag("screen.timeline").assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.cardHeader(0)).performScrollTo().performClick()
        onNodeWithTag(EffectsTestTags.band(0, 2)).performScrollTo().performClick()
        onNodeWithTag(EffectsTestTags.band(0, 2)).assertIsSelected()

        windowWidth = 1000.dp
        waitForIdle()

        onNodeWithTag(TrackSettingsTestTags.ROOT).assertDoesNotExist()
        onNodeWithTag("screen.timeline").assertExists()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        // The card is open, since its band rows are there, and the band chosen on the screen is the selected one.
        onNodeWithTag(EffectsTestTags.band(0, 2)).assertIsSelected()
        onNodeWithTag(EffectsTestTags.band(0, 0)).assertIsNotSelected()
        assertEquals(ShellUiState(), shell.uiState.value, "the screen is closed and the Timeline has taken the settings")

        windowWidth = 360.dp
        waitForIdle()

        onNodeWithTag(TrackSettingsTestTags.ROOT).assertExists()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.band(0, 2)).assertIsSelected()
        assertEquals(ShellUiState(nested = TrackSettingsKey(track)), shell.uiState.value)
    }

    /**
     * The transport bar's metronome button opens the metronome settings sheet on the nested screens as on the Timeline:
     * the sheet carries the click's switch, which turns the click on and off, and its dismissal leaves the screen.
     */
    private fun ComposeUiTest.metronomeSheetOpensFrom(open: () -> Unit, screenTag: String) {
        mainClock.autoAdvance = true
        open()
        waitForIdle()
        onNodeWithTag(screenTag).assertExists()
        onNodeWithTag(PerfAnchors.TIMELINE_METRONOME_SWITCH).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TRANSPORT_METRONOME).performClick()
        waitForIdle()
        onNodeWithTag(PerfAnchors.TIMELINE_METRONOME_SWITCH).assertIsOff().performClick()
        waitForIdle()
        onNodeWithTag(PerfAnchors.TIMELINE_METRONOME_SWITCH).assertIsOn()
        onNodeWithTag(PerfAnchors.TRANSPORT_METRONOME).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On"))
        onNodeWithTag(PerfAnchors.TIMELINE_METRONOME_SWITCH).performClick()
        waitForIdle()
        onNodeWithTag(PerfAnchors.TIMELINE_METRONOME_SWITCH).assertIsOff()
    }

    @Test
    fun theTrackSettingsScreensMetronomeButtonOpensTheMetronomeSheet() = runComposeUiTest {
        val track = setShellOverTheDemo(EffectType.Delay)
        metronomeSheetOpensFrom({ runOnUiThread { shell.openTrackSettings(track) } }, TrackSettingsTestTags.ROOT)
    }

    @Test
    fun theMasterEffectsScreensMetronomeButtonOpensTheMetronomeSheet() = runComposeUiTest {
        setShellOverTheDemo(EffectType.Delay)
        metronomeSheetOpensFrom({ runOnUiThread { shell.openMasterEffects() } }, PerfAnchors.MASTER_EFFECTS_ROOT)
    }

    /** Spec FR-042: a name typed on the screen and not yet committed is not lost on the way to the inline form. */
    @Test
    fun aNameTypedOnTheScreenIsKeptWhenTheSettingsMoveInline() = runComposeUiTest {
        val track = setShellOverTheDemo(EffectType.Delay)
        runOnUiThread { shell.openTrackSettings(track) }
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.NAME).performTextReplacement("Kit")
        waitForIdle()

        windowWidth = 1000.dp
        waitForIdle()

        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        val shown = onNodeWithTag(TrackSettingsTestTags.NAME).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text
        assertEquals("Kit", shown, "the inline form's name field")
        assertEquals("Kit", effectsFactory.project!!.tracks.first().name, "the track's name once the screen has gone")
    }

    /** A window that is wide from the start: a settings screen that is shown there all the same goes inline at once. */
    @Test
    fun aTracksSettingsScreenShownInAWideWindowGoesInline() = runComposeUiTest {
        windowWidth = 1000.dp
        val track = setShellOverTheDemo(EffectType.Compressor)
        runOnUiThread { shell.openTrackSettings(track) }
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.ROOT).assertDoesNotExist()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        assertEquals(ShellUiState(), shell.uiState.value)
    }

    /** Spec FR-004: the master's effects are a screen at every window width, a growing one included. */
    @Test
    fun theMasterEffectsScreenStaysAScreenWhenTheWindowGrows() = runComposeUiTest {
        setShellOverTheDemo(EffectType.Distortion)
        runOnUiThread { shell.openMasterEffects() }
        waitForIdle()
        onNodeWithTag("screen.masterEffects").assertExists()

        windowWidth = 1000.dp
        waitForIdle()

        onNodeWithTag("screen.masterEffects").assertExists()
        onNodeWithTag("screen.timeline").assertDoesNotExist()
        assertEquals(ShellUiState(nested = MasterEffectsKey), shell.uiState.value)
    }

    /** A window that grows but stays under 840 dp, or grows wide while it is short, keeps the screen: the Timeline's own rule (spec FR-041). */
    @Test
    fun aWindowThatStaysUnderTheInlineLayoutKeepsTheSettingsScreen() = runComposeUiTest {
        val track = setShellOverTheDemo(EffectType.Reverb)
        runOnUiThread { shell.openTrackSettings(track) }
        waitForIdle()

        windowWidth = 800.dp
        waitForIdle()

        onNodeWithTag(TrackSettingsTestTags.ROOT).assertExists()
        assertEquals(ShellUiState(nested = TrackSettingsKey(track)), shell.uiState.value)
    }

    @Test
    fun keyboardActivatesAnItemThroughTheShell() = runComposeUiTest {
        var selected: Destination? = null
        withShellLocals { NavigationShellContent(ShellUiState(), LayoutMode.BottomBar, onSelect = { selected = it }, onBack = {}) }
        if (!enterKeyboardMode(inputModeManager)) return@runComposeUiTest
        onNodeWithTag("nav.item.projects").requestFocus()
        onNodeWithTag("nav.item.projects").assertIsFocused()
        onNodeWithTag("nav.item.projects").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(Destination.Projects, selected)
    }

    @Test
    fun everyItemMeetsTheTouchTargetInBothLayouts() = runComposeUiTest {
        var layoutMode by mutableStateOf(LayoutMode.BottomBar)
        withShellLocals { NavigationShellContent(ShellUiState(), layoutMode, onSelect = {}, onBack = {}) }
        for (mode in listOf(LayoutMode.BottomBar, LayoutMode.Rail)) {
            layoutMode = mode
            waitForIdle()
            for (destination in Destination.shown(drumSequencer = true)) {
                onNodeWithTag("nav.item.${destination.id}").assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
            }
        }
    }
}
