package audio.tembra.ui.tracksettings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.Pan
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.rack
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.effects.RackFixtures
import audio.tembra.ui.effects.RackLayout
import audio.tembra.ui.effects.RackMessage
import audio.tembra.ui.effects.RackRecorder
import audio.tembra.ui.effects.showRackMessage
import audio.tembra.ui.navigation.TestViewModelFactory
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.PrimaryModifier
import audio.tembra.ui.shortcuts.ShortcutPlatform
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.timeline.components.DELETE_CONFIRM_TAG
import audio.tembra.ui.timeline.components.DELETE_DIALOG_TAG
import audio.tembra.ui.transport.TransportCallbacks
import audio.tembra.ui.transport.TransportUiState
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import kotlin.math.abs
import audio.tembra.ui.pads.LocalDrumSequencerShown
import androidx.compose.ui.test.assertHasNoClickAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The nested track-settings screen: the title, the form's fields, delete behind its dialog, back, the transport bar
 * (T092, US2); and, since feature 013, the track's rack in the "Effects" section with the screen as its host (T081,
 * T114): the section's place and its history buttons, the layout told from the screen's size, the section brought to the
 * top through its door, the scroll kept for the rack, and the rack's messages in the screen's snackbar.
 */
@OptIn(ExperimentalTestApi::class)
class TrackSettingsScreenTest {

    private class Owner : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore = ViewModelStore()
    }

    private val calls = mutableListOf<String>()
    private val recorder = RackRecorder()
    private val guitar = TrackId("t2")
    private val state = TrackSettingsUiState(
        trackId = guitar, name = "Guitar", label = InstrumentLabel.Guitar, colorIndex = 1, gainDb = GainDb(-2.4f), pan = Pan(-35),
        muted = true, soloed = false, transport = TransportUiState(lengthSeconds = 30.9677, hasProject = true),
    )

    /** The state on show, held so a test can change it under the screen, as the ViewModel does. */
    private var shown by mutableStateOf(state)
    private val snackbar = SnackbarHostState()

    /** A rack's message for the screen's host to show; each new one takes the place of the one before, as the wiring's collector does. */
    private var message by mutableStateOf<RackMessage?>(null)
    private var overloadsShown = 0
    private var manager: InputModeManager? = null

    /**
     * The screen over controlled state. [size] makes it a window of that size whatever the test's own is (bounds are
     * then read between nodes, never from the root's corner); [frozen] holds the clock, as the tests of feature 009 do.
     */
    private fun ComposeUiTest.setScreen(state: TrackSettingsUiState = this@TrackSettingsScreenTest.state, size: Pair<Dp, Dp>? = null, frozen: Boolean = true, drumSequencer: Boolean = true) {
        mainClock.autoAdvance = !frozen
        shown = state
        setContent {
            TembraTheme {
                manager = LocalInputModeManager.current
                // The name field is controlled: the typed text comes back through the state, or the device's IME resets it.
                var current by remember { mutableStateOf(state) }
                LaunchedEffect(shown) { current = shown }
                val text = message
                LaunchedEffect(text) {
                    // The words the ViewModels give a message (`messageText`), without a project to name tracks from.
                    if (text != null) snackbar.showRackMessage(text, EffectsCopy.message(text, null)) { overloadsShown++ }
                }
                // Ctrl on both lanes: on iPad the menu bar serves the Command chords, so the test takes Android's way.
                CompositionLocalProvider(LocalShortcutPlatform provides ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false), LocalDrumSequencerShown provides drumSequencer) {
                    Box(if (size == null) Modifier else Modifier.requiredSize(size.first, size.second)) {
                        TrackSettingsScreenContent(
                            state = current,
                            callbacks = TrackSettingsCallbacks(
                                onName = { calls += "name($it)"; current = current.copy(name = it) }, onNameCommit = { calls += "commit" }, onLabel = { calls += "label($it)" },
                                onGain = { calls += "gain(${it.readout})" }, onMute = { calls += "mute($it)" }, onSolo = { calls += "solo($it)" },
                                onDelete = { calls += "delete" }, onConfirmDelete = { calls += "confirm" }, onDismissDelete = { calls += "dismiss" },
                                onPan = { calls += "pan(${it.readout})" }, onPanSettled = { calls += "panSettled" },
                                rack = recorder.callbacks,
                                onRackLayout = { calls += "layout(${it.columns},${it.singleOpen},${it.plotBeside})" },
                                onRackScroll = { calls += "scroll($it)" },
                                onOpenPads = { calls += "pads" },
                            ),
                            transportCallbacks = TransportCallbacks.None.copy(onPlayPause = { calls += "play" }, onSkipToStart = { calls += "skipToStart" }),
                            telemetry = ScriptedTransportTelemetry.stopped(0.0),
                            onBack = { calls += "back" },
                            snackbarHostState = snackbar,
                        )
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.press(key: Key, shift: Boolean = false, ctrl: Boolean = false) {
        onNodeWithTag(TrackSettingsTestTags.ROOT).performKeyInput {
            if (shift) keyDown(Key.ShiftLeft)
            if (ctrl) keyDown(Key.CtrlLeft)
            pressKey(key)
            if (ctrl) keyUp(Key.CtrlLeft)
            if (shift) keyUp(Key.ShiftLeft)
        }
    }

    /** What the user asked for, in order: [calls] without what the screen tells its host by itself (the layout, the scroll at rest). */
    private fun intents(): List<String> = calls.filterNot { it.startsWith("layout(") || it.startsWith("scroll(") }

    private fun assertNear(expected: Dp, actual: Dp, what: String) {
        assertTrue(abs((expected - actual).value) <= 1f, "$what: $actual is not $expected")
    }

    /** The top of the form's viewport: under the screen's header row. */
    private fun ComposeUiTest.viewportTop(): Dp = onNodeWithTag(TrackSettingsTestTags.ROOT).getUnclippedBoundsInRoot().top + HEADER

    @Test
    fun theScreenShowsTheTrackAndItsFields() = runComposeUiTest {
        setScreen()
        onNodeWithTag(TrackSettingsTestTags.ROOT).assertExists()
        onNodeWithTag(TrackSettingsTestTags.TITLE).assertTextEquals("Guitar")
        onNodeWithTag(TrackSettingsTestTags.NAME).assertTextEquals("Name", "Guitar")
        onNodeWithTag(TrackSettingsTestTags.LABEL).assertContentDescriptionEquals("Instrument, Guitar")
        onNodeWithTag(TrackSettingsTestTags.GAIN).assertExists()
        onNodeWithTag(TrackSettingsTestTags.GAIN_SLIDER).assertExists()
        // Feature 012 (spec FR-007; T068): the pan row after the gain row, the slider named "Pan" with the readout as its state.
        val gain = onNodeWithTag(TrackSettingsTestTags.GAIN_SLIDER).getUnclippedBoundsInRoot()
        val pan = onNodeWithTag(TrackSettingsTestTags.PAN).assertContentDescriptionEquals(TrackSettingsCopy.pan)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "L 35")).getUnclippedBoundsInRoot()
        assertTrue(pan.top >= gain.bottom, "the pan row $pan is not under the gain row $gain")
        onNodeWithText("L 35").assertExists()
        onNodeWithTag(TrackSettingsTestTags.PAN).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(20f) }
        assertEquals(listOf("pan(R 20)", "panSettled"), intents())
        onNodeWithTag(TrackSettingsTestTags.MUTE).assertIsOn()
        onNodeWithTag(TrackSettingsTestTags.SOLO).assertIsOff()
        onNodeWithTag("transport.bar").assertExists()
        onNodeWithTag(PerfAnchors.TRANSPORT_READOUT).assertContentDescriptionEquals("00:00.00 of 00:30.00")
    }

    /** Feature 014 (spec FR-011; T063): a drum track's settings name its kit in a row that opens the sequencer. */
    @Test
    fun aDrumTracksSettingsNameItsKitAndOpenTheSequencer() = runComposeUiTest {
        setScreen(state.copy(name = "Drums", label = InstrumentLabel.Drums, kitName = "Studio"))
        val pan = onNodeWithTag(TrackSettingsTestTags.PAN).getUnclippedBoundsInRoot()
        // The height by the test API's own rule, which allows for a density whose 44 dp is not a whole pixel.
        val kit = onNodeWithTag(TrackSettingsTestTags.KIT).assertTextEquals("Kit: Studio").assertHasClickAction().assertIsEnabled()
            .assertHeightIsAtLeast(44.dp).getUnclippedBoundsInRoot()
        assertTrue(kit.top >= pan.bottom, "the kit row $kit is not under the pan row $pan")
        onNodeWithTag(TrackSettingsTestTags.KIT).performClick()
        assertEquals(listOf("pads"), intents())
    }

    /** The drum sequencer hidden (release builds, 2026-12-25): the row still names the kit and opens nothing. */
    @Test
    fun withTheSequencerHiddenTheKitRowOnlyNamesTheKit() = runComposeUiTest {
        setScreen(state.copy(name = "Drums", label = InstrumentLabel.Drums, kitName = "Studio"), drumSequencer = false)
        onNodeWithTag(TrackSettingsTestTags.KIT).assertTextEquals("Kit: Studio").assertHasNoClickAction()
    }

    @Test
    fun anAudioTracksSettingsHaveNoKitRow() = runComposeUiTest {
        setScreen()
        onNodeWithTag(TrackSettingsTestTags.KIT).assertDoesNotExist()
    }

    @Test
    fun whileATakeRunsTheKitRowOpensNothing() = runComposeUiTest {
        setScreen(state.copy(name = "Drums", label = InstrumentLabel.Drums, kitName = "Studio", canOpenPads = false))
        onNodeWithTag(TrackSettingsTestTags.KIT).assertIsNotEnabled()
    }

    @Test
    fun typingEditsTheNameAndTheTogglesAreIntents() = runComposeUiTest {
        setScreen()
        onNodeWithTag(TrackSettingsTestTags.NAME).performTextInput("s")
        onNodeWithTag(TrackSettingsTestTags.MUTE).performClick()
        onNodeWithTag(TrackSettingsTestTags.SOLO).performClick()
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).performClick()
        assertEquals(listOf("name(sGuitar)", "mute(false)", "solo(true)", "play"), intents())
    }

    @Test
    fun theLabelMenuOffersEveryInstrumentAndNone() = runComposeUiTest {
        setScreen(frozen = false) // the menu is a popup that needs frames to appear
        onNodeWithTag(TrackSettingsTestTags.LABEL).performClick()
        onNodeWithText("None").performClick()
        assertEquals(listOf("label(null)"), intents())
    }

    @Test
    fun deleteAsksBeforeConfirming() = runComposeUiTest {
        setScreen(frozen = false)
        onNodeWithTag(TrackSettingsTestTags.DELETE).performScrollTo().performClick()
        assertEquals(listOf("delete"), intents())
    }

    @Test
    fun thePendingDeleteShowsTheDialogAndConfirms() = runComposeUiTest {
        setScreen(state.copy(confirmDelete = true), frozen = false) // the dialog is a popup that needs frames to appear
        onNodeWithTag(DELETE_DIALOG_TAG).assertExists()
        onNodeWithTag(DELETE_CONFIRM_TAG).performClick()
        assertEquals(listOf("confirm"), intents())
    }

    /**
     * Feature 013 (spec FR-002, FR-003, FR-008; T081): the "Effects" section holds the track's rack in the place of
     * feature 009's sentence, after the track's own controls and before "Delete track"; on the screen its header carries
     * Undo and Redo, because Timeline's toolbar is not on show.
     */
    @Test
    fun theEffectsSectionHoldsTheTracksRackBeforeDeleteTrack() = runComposeUiTest {
        setScreen(frozen = false)
        onNodeWithTag(EffectsTestTags.SECTION).assertExists()
        onNode(hasText("Effects") and isHeading()).assertExists()
        onNodeWithText("No effects yet. Add one to shape this track.").assertExists()
        onNodeWithText("Effects for this track arrive in a later version.").assertDoesNotExist()
        val solo = onNodeWithTag(TrackSettingsTestTags.SOLO).getUnclippedBoundsInRoot()
        val header = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot()
        val add = onNodeWithTag(EffectsTestTags.ADD).assertHasClickAction().getUnclippedBoundsInRoot()
        val delete = onNodeWithTag(TrackSettingsTestTags.DELETE).getUnclippedBoundsInRoot()
        assertTrue(header.top >= solo.bottom, "the section $header is not after the track's controls $solo")
        assertTrue(add.top >= header.bottom && add.bottom <= delete.top, "\"Add effect\" $add is not between the header $header and \"Delete track\" $delete")
        onNodeWithTag(EffectsTestTags.UNDO).assertExists()
        onNodeWithTag(EffectsTestTags.REDO).assertExists()
        onNodeWithTag(EffectsTestTags.RACK_ON).performScrollTo().performClick()
        assertEquals(listOf("rackOn(false)"), recorder.calls)
    }

    /** The rack's cards are the form's (spec FR-002): a card's control reports through the form's rack callbacks. */
    @Test
    fun aCardOfTheRackReportsThroughTheFormsCallbacks() = runComposeUiTest {
        val rack = RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.Distortion)), target = RackTarget.Track(guitar))
        setScreen(state.copy(rack = rack), frozen = false)
        onNodeWithTag(EffectsTestTags.card(0)).assertExists()
        onNodeWithText("No effects yet. Add one to shape this track.").assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.cardOn(0)).performScrollTo().performClick()
        assertEquals(listOf("effectOn(e0,false)"), recorder.calls)
    }

    /** Contracts/effects-ui.md "Layout rules" (T143): the screen derives the rack's layout from its own size and tells it, anew when it changes. */
    @Test
    fun theScreenTellsTheRackTheLayoutOfItsOwnSize() = runComposeUiTest {
        var size by mutableStateOf(360.dp to 700.dp)
        mainClock.autoAdvance = true
        setContent {
            TembraTheme {
                Box(Modifier.requiredSize(size.first, size.second)) {
                    TrackSettingsScreenContent(
                        state = state,
                        callbacks = TrackSettingsCallbacks.None.copy(onRackLayout = { calls += "layout(${it.columns},${it.singleOpen},${it.plotBeside})" }),
                        transportCallbacks = TransportCallbacks.None,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        onBack = {},
                    )
                }
            }
        }
        waitForIdle()
        assertEquals(RackLayout(columns = 1, singleOpen = true, plotBeside = false), RackLayout.from(360.dp, 700.dp))
        assertEquals(listOf("layout(1,true,false)"), calls)
        size = 700.dp to 360.dp
        waitForIdle()
        assertEquals(listOf("layout(1,true,false)", "layout(1,true,true)"), calls, "a window under 480 dp tall puts the plot beside the knobs")
    }

    /** Spec FR-058 (T081): opened through "Effects", the section's header stands at the top of what is visible. */
    @Test
    fun openedThroughEffectsTheSectionsHeaderIsAtTheTopOfTheViewport() = runComposeUiTest {
        // As the wiring shows it: first as the ViewModel was before it was told the door, then with the request.
        setScreen(size = 360.dp to 520.dp, frozen = false)
        waitForIdle()
        val before = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot().top
        assertTrue(before > viewportTop() + 100.dp, "the section starts under the track's own controls: $before")
        shown = state.copy(showSection = 1)
        waitForIdle()
        assertNear(viewportTop(), onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot().top, "the section's header")
        // The same request shown again (a recomposition) scrolls nothing; the user's own scroll stands.
        onNodeWithTag(TrackSettingsTestTags.NAME).performScrollTo()
        shown = state.copy(showSection = 1, muted = false)
        waitForIdle()
        assertTrue(onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot().top > viewportTop() + 100.dp, "the request was answered twice")
    }

    /** Spec FR-007: where the form comes to rest is told for the rack, once it rests. */
    @Test
    fun theScrollIsToldOnceItComesToRest() = runComposeUiTest {
        setScreen(size = 360.dp to 420.dp, frozen = false)
        waitForIdle()
        calls.clear()
        onNodeWithTag(TrackSettingsTestTags.DELETE).performScrollTo()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        val told = calls.filter { it.startsWith("scroll(") }
        assertEquals(1, told.size, "one offset for one scroll: $calls")
        assertTrue(told.single().removePrefix("scroll(").removeSuffix(")").toInt() > 0, "the offset told: $told")
    }

    /**
     * Spec FR-007 (T081): shown again without a door, as on the hand-off from the inline form, the screen is where its
     * rack was last scrolled to. The wiring over the real ViewModels: each showing is a new entry with a ViewModel of
     * its own, and the racks' store outlives them.
     */
    @Test
    fun shownAgainWithoutADoorTheScreenIsWhereItsRackWasLastScrolledTo() = runComposeUiTest {
        val factory = TestViewModelFactory()
        var track by mutableStateOf<TrackId?>(null)
        var entry by mutableStateOf(1)
        mainClock.autoAdvance = true
        setContent {
            LaunchedEffect(factory) { factory.openDemo() }
            CompositionLocalProvider(LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    val id = track
                    if (id != null && entry != 0) {
                        key(entry) {
                            val owner = remember { Owner() }
                            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                                Box(Modifier.requiredSize(360.dp, 420.dp)) { TrackSettingsScreen(trackId = id, onBack = {}) }
                            }
                        }
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { factory.project != null }
        track = factory.project?.tracks?.first()?.id
        waitForIdle()
        val atTop = onNodeWithTag(TrackSettingsTestTags.NAME).getUnclippedBoundsInRoot().top
        onNodeWithTag(TrackSettingsTestTags.DELETE).performScrollTo()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        val scrolled = onNodeWithTag(TrackSettingsTestTags.NAME).getUnclippedBoundsInRoot().top
        assertTrue(scrolled < atTop - 50.dp, "the form did not scroll: $scrolled from $atTop")
        // The entry leaves (the window grew past 840 dp and the form went inline) and a new one is shown (it shrank again).
        entry = 0
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.ROOT).assertDoesNotExist()
        entry = 2
        waitForIdle()
        mainClock.advanceTimeBy(100)
        waitForIdle()
        assertNear(scrolled, onNodeWithTag(TrackSettingsTestTags.NAME).getUnclippedBoundsInRoot().top, "the name field of the screen shown again")
    }

    /** Spec FR-012 (T114): a removal is answered by a snackbar that names the effect and offers Undo. */
    @Test
    fun aRemovalIsASnackbarWithUndo() = runComposeUiTest {
        var undone = 0
        setScreen(frozen = false)
        message = RackMessage.Removed("Distortion") { undone++ }
        waitForIdle()
        onNodeWithText("Distortion removed").assertExists()
        onNodeWithText("Undo").performClick()
        waitForIdle()
        assertEquals(1, undone)
        onNodeWithText("Distortion removed").assertDoesNotExist()
    }

    /** Spec FR-015 (T117, T120): a step that is not on show, a clip move undone here, is named in a plain line, without an action. */
    @Test
    fun aStepThatIsNotOnShowIsAPlainLine() = runComposeUiTest {
        setScreen(frozen = false)
        message = RackMessage.Undone(ProjectChange.ClipsChanged)
        waitForIdle()
        onNodeWithText("Undone: Clips").assertExists()
        onNodeWithText("Undo").assertDoesNotExist()
    }

    /** Spec FR-056 (T149): the overload notice appears, once, and the screen says that it showed it. */
    @Test
    fun theOverloadNoticeAppearsOnce() = runComposeUiTest {
        setScreen(frozen = false)
        message = RackMessage.Overloaded
        waitForIdle()
        onAllNodesWithText(OVERLOAD).assertCountEquals(1)
        assertEquals(1, overloadsShown)
        // The state changing under the screen shows no second notice and reports none.
        shown = state.copy(muted = false)
        waitForIdle()
        onAllNodesWithText(OVERLOAD).assertCountEquals(1)
        assertEquals(1, overloadsShown)
    }

    /**
     * Spec FR-015 (T120, T123): the Timeline's chords for undo, redo, play and go-to-start work on the screen, whose
     * root has the keyboard focus from the start; a key that is not one of the four is not the screen's. A lane
     * without a keyboard mode declares so by returning from [enterKeyboardMode].
     */
    @Test
    fun theTimelinesChordsWorkOnTheScreen() = runComposeUiTest {
        setScreen(state.copy(canUndo = true, canRedo = true), frozen = false)
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        onNodeWithTag(TrackSettingsTestTags.ROOT).assertIsFocused()
        press(Key.Z, ctrl = true)
        press(Key.Z, ctrl = true, shift = true)
        press(Key.Y, ctrl = true)
        press(Key.Spacebar)
        press(Key.MoveHome)
        press(Key.S)
        press(Key.X)
        assertEquals(listOf("undo", "redo", "redo"), recorder.calls)
        assertEquals(listOf("play", "skipToStart"), intents())
    }

    /** As on the Timeline: with nothing to undo the chord is still the screen's, and does nothing. */
    @Test
    fun undoWithNothingToUndoDoesNothing() = runComposeUiTest {
        setScreen(frozen = false)
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        press(Key.Z, ctrl = true)
        assertEquals(emptyList(), recorder.calls)
    }

    @Test
    fun backLeavesTheScreen() = runComposeUiTest {
        setScreen()
        onNodeWithTag(TrackSettingsTestTags.CLOSE).assertContentDescriptionEquals("Back").performClick()
        assertEquals(listOf("back"), intents())
    }

    // --- The wiring's own collector (the review's 3-7 and 6-1) ----------------------------------------------------------

    /** The track whose wired screen is on show: [setWired] names it once the demo project holds the track's effects. */
    private var wiredTrack by mutableStateOf<TrackId?>(null)

    /**
     * The real screen over its real ViewModel and [factory]'s session, for the demo's first track, whose rack holds one
     * effect of each of [types], their cards collapsed: what the screen's own collector does with the ViewModel's
     * messages. Returns the track's id.
     */
    private fun ComposeUiTest.setWired(factory: TestViewModelFactory, vararg types: EffectType): TrackId {
        mainClock.autoAdvance = true
        setContent {
            LaunchedEffect(factory) { factory.openDemo() }
            CompositionLocalProvider(LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    val id = wiredTrack
                    if (id != null) {
                        val owner = remember { Owner() }
                        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                            Box(Modifier.requiredSize(360.dp, 640.dp)) { TrackSettingsScreen(trackId = id, onBack = {}) }
                        }
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { factory.project != null }
        val id = factory.project!!.tracks.first().id
        runOnUiThread { for (type in types) factory.edit(AddEffect(RackTarget.Track(id), type)) }
        wiredTrack = id
        waitForIdle()
        return id
    }

    private fun TestViewModelFactory.effectsOf(track: TrackId): List<EffectType?> = project?.rack(RackTarget.Track(track))?.chain.orEmpty().map { it.type }

    private fun ComposeUiTest.removeThroughTheMenu(card: Int) {
        onNodeWithTag(EffectsTestTags.cardMenu(card)).performScrollTo().performClick()
        onNodeWithTag(EffectsTestTags.menuEntry(card, EffectsTestTags.ENTRY_REMOVE)).performClick()
        waitForIdle()
    }

    /** Spec FR-012: "Remove" in a card's menu is answered by the screen's snackbar, and its Undo brings the effect back. */
    @Test
    fun theWiringAnswersARemovalWithItsMessageWhoseUndoBringsTheEffectBack() = runComposeUiTest {
        val factory = TestViewModelFactory()
        val track = setWired(factory, EffectType.Distortion, EffectType.Delay)
        removeThroughTheMenu(card = 0)
        assertEquals(listOf<EffectType?>(EffectType.Delay), factory.effectsOf(track))
        onNodeWithText("Distortion removed").assertExists()
        onNodeWithText("Undo").performClick()
        waitForIdle()
        assertEquals(listOf<EffectType?>(EffectType.Distortion, EffectType.Delay), factory.effectsOf(track), "Undo did not bring the effect back")
        onNodeWithText("Distortion removed").assertDoesNotExist()
    }

    /**
     * Spec FR-012 (the review's 6-1): the message's Undo is the removal's. An undo from elsewhere while the message
     * stands takes the removal back itself: the message has nothing left to offer and is withdrawn.
     */
    @Test
    fun theRemovalsMessageIsWithdrawnWhenTheRemovalIsNoLongerTheLatestStep() = runComposeUiTest {
        val factory = TestViewModelFactory()
        val track = setWired(factory, EffectType.Distortion, EffectType.Delay)
        removeThroughTheMenu(card = 0)
        onNodeWithText("Distortion removed").assertExists()
        runOnUiThread { factory.undo() }
        waitForIdle()
        onNodeWithText("Distortion removed").assertDoesNotExist()
        onNodeWithText("Undo").assertDoesNotExist()
        assertEquals(listOf<EffectType?>(EffectType.Distortion, EffectType.Delay), factory.effectsOf(track))
    }

    /** Spec FR-015: a step that is not this track's rack's, undone with the section's Undo, is named in the screen's snackbar. */
    @Test
    fun theWiringNamesAnUndoneStepThatIsNotThisRacks() = runComposeUiTest {
        val factory = TestViewModelFactory()
        val track = setWired(factory, EffectType.Distortion)
        runOnUiThread { factory.edit(AddEffect(RackTarget.Master, EffectType.Reverb)) }
        waitForIdle()
        onNodeWithTag(EffectsTestTags.UNDO).performScrollTo().performClick()
        waitForIdle()
        assertEquals(0, factory.project?.rack(RackTarget.Master)?.chain?.size, "the section's Undo did not take the master's step back")
        onNodeWithText("Undone: Reverb, Master").assertExists()
        // The track's own step, undone next, is on show and is not named.
        onNodeWithTag(EffectsTestTags.UNDO).performClick()
        waitForIdle()
        assertEquals(emptyList(), factory.effectsOf(track))
        onNodeWithText("Undone: Distortion, ${factory.project?.tracks?.first()?.name}").assertDoesNotExist()
    }

    /** Spec FR-056: the overload notice is shown by the screen in front, once, and reported as shown so that no other screen shows it again. */
    @Test
    fun theWiringShowsTheOverloadNoticeOnceAndReportsIt() = runComposeUiTest {
        val factory = TestViewModelFactory()
        setWired(factory, EffectType.Distortion)
        // Three under-runs between two readings raise the notice once the screen's transport is open.
        var underRuns = 0
        waitUntil(timeoutMillis = 5_000) {
            runOnUiThread { factory.audioHealth(underRuns) }
            underRuns += 3
            onAllNodesWithText(OVERLOAD).fetchSemanticsNodes().isNotEmpty()
        }
        waitForIdle()
        onAllNodesWithText(OVERLOAD).assertCountEquals(1)
        assertFalse(factory.overloaded, "the screen did not report that it showed the notice")
        // The sound keeps breaking up: the project had its notice.
        repeat(3) {
            runOnUiThread { factory.audioHealth(underRuns) }
            underRuns += 3
            waitForIdle()
        }
        assertFalse(factory.overloaded, "the notice was raised a second time for the same project")
        onAllNodesWithText(OVERLOAD).assertCountEquals(1)
    }

    private companion object {
        /** The screen's header row, `TembraSpacing.toolbarHeight`. */
        val HEADER = 48.dp
        const val OVERLOAD = "This device can't keep up with all the effects. Turn some off to stop the crackling."
    }
}
