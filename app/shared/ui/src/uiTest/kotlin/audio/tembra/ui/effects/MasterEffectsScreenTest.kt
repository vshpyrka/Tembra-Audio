package audio.tembra.ui.effects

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
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsFocused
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
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.rack
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.navigation.TestViewModelFactory
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.PrimaryModifier
import audio.tembra.ui.shortcuts.ShortcutPlatform
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.tracksettings.TrackSettingsCopy
import audio.tembra.ui.transport.TransportCallbacks
import audio.tembra.ui.transport.TransportUiState
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The master effects screen (feature 013, contracts/effects-ui.md "MasterEffectsScreen"; T106, T117; spec FR-003 to
 * FR-005, FR-007, FR-012): the track settings screen's frame around the master's rack. The content composable over
 * controlled state: the back button and the title "Master", the section whose header reads "Effects" with Undo and
 * Redo, the transport bar in reach, the layout and the scroll told to the host, the rack's messages in the screen's
 * snackbar. And the wiring over the real ViewModel: opened again, the screen is where it was last scrolled to.
 */
@OptIn(ExperimentalTestApi::class)
class MasterEffectsScreenTest {

    private class Owner : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore = ViewModelStore()
    }

    private val calls = mutableListOf<String>()
    private val recorder = RackRecorder()
    private val snackbar = SnackbarHostState()
    private val empty = MasterEffectsUiState(transport = TransportUiState(lengthSeconds = 30.9677, hasProject = true))

    /** A rack's message for the screen's host to show, as the wiring's collector hands it over. */
    private var message by mutableStateOf<RackMessage?>(null)
    private var manager: InputModeManager? = null

    /** The master's rack holding one effect of each of [types], the card at [open] open: titled "Master", as its owner maps it. */
    private fun master(vararg types: EffectType, open: Int? = 0): MasterEffectsUiState = empty.copy(
        rack = RackFixtures.rack(types.mapIndexed { place, type -> RackFixtures.effect(place, type, open = place == open) }, target = RackTarget.Master)
            .copy(title = EffectsCopy.master),
    )

    private fun ComposeUiTest.setScreen(state: MasterEffectsUiState = empty, size: Pair<Dp, Dp>? = null) {
        setContent {
            TembraTheme {
                manager = LocalInputModeManager.current
                val text = message
                LaunchedEffect(text) {
                    if (text != null) snackbar.showRackMessage(text, EffectsCopy.message(text, null)) { calls += "overloadShown" }
                }
                // Ctrl on both lanes: on iPad the menu bar serves the Command chords, so the test takes Android's way.
                CompositionLocalProvider(LocalShortcutPlatform provides ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false)) {
                    Box(if (size == null) Modifier else Modifier.requiredSize(size.first, size.second)) {
                        MasterEffectsScreenContent(
                            state = state,
                            callbacks = recorder.callbacks,
                            transportCallbacks = TransportCallbacks.None.copy(onPlayPause = { calls += "play" }, onSkipToStart = { calls += "skipToStart" }),
                            telemetry = ScriptedTransportTelemetry.stopped(0.0),
                            effectTelemetry = RackFixtures.NoTelemetry,
                            spectrumTelemetry = RackFixtures.NoSpectrum,
                            onBack = { calls += "back" },
                            onRackLayout = { calls += "layout(${it.columns},${it.singleOpen},${it.plotBeside})" },
                            onRackScroll = { calls += "scroll($it)" },
                            snackbarHostState = snackbar,
                        )
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.press(key: Key, shift: Boolean = false, ctrl: Boolean = false) {
        onNodeWithTag(EffectsTestTags.MASTER_SCREEN).performKeyInput {
            if (shift) keyDown(Key.ShiftLeft)
            if (ctrl) keyDown(Key.CtrlLeft)
            pressKey(key)
            if (ctrl) keyUp(Key.CtrlLeft)
            if (shift) keyUp(Key.ShiftLeft)
        }
    }

    /** What the user asked for: [calls] without what the screen tells its host by itself. */
    private fun intents(): List<String> = calls.filterNot { it.startsWith("layout(") || it.startsWith("scroll(") }

    /** Spec FR-004, FR-005 (T106): a back button and the title "Master", the master's section and nothing else, the transport bar in reach. */
    @Test
    fun theFrameIsABackButtonTheTitleTheSectionAndTheTransportBar() = runComposeUiTest {
        setScreen()
        onNodeWithTag("screen.masterEffects").assertExists()
        onNodeWithTag(EffectsTestTags.MASTER_TITLE).assertTextEquals("Master")
        onNodeWithTag(EffectsTestTags.SECTION).assertExists()
        onNodeWithText("No effects yet. Add one to shape the whole mix.").assertExists()
        onNodeWithTag(EffectsTestTags.ADD).assertHasClickAction()
        onNodeWithTag("transport.bar").assertExists()
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).performClick()
        onNodeWithTag("masterEffects.close").assertContentDescriptionEquals("Back").performClick()
        assertEquals(listOf("play", "back"), intents())
        val title = onNodeWithTag(EffectsTestTags.MASTER_TITLE).getUnclippedBoundsInRoot()
        val header = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot()
        val bar = onNodeWithTag("transport.bar").getUnclippedBoundsInRoot()
        assertTrue(header.top >= title.bottom && header.bottom <= bar.top, "the section $header is not between the title $title and the transport bar $bar")
    }

    /** Spec FR-003: the section's header reads "Effects" on the master's screen too, and carries the rack's switch, Undo and Redo. */
    @Test
    fun theSectionsHeaderReadsEffectsAndCarriesTheHistory() = runComposeUiTest {
        setScreen(master(EffectType.Compressor).let { it.copy(rack = it.rack.copy(canUndo = true)) })
        onNode(hasText("Effects") and isHeading()).assertExists()
        onNode(hasText("Master") and isHeading()).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.card(0)).assertExists()
        onNodeWithTag(EffectsTestTags.RACK_ON).performClick()
        onNodeWithTag(EffectsTestTags.UNDO).performClick()
        onNodeWithTag(EffectsTestTags.REDO).assertExists()
        assertEquals(listOf("rackOn(false)", "undo"), recorder.calls)
    }

    /** Contracts/effects-ui.md "Layout rules": the screen derives the rack's layout from its own size and tells it. */
    @Test
    fun theScreenTellsTheRackTheLayoutOfItsOwnSize() = runComposeUiTest {
        setScreen(size = 900.dp to 600.dp)
        waitForIdle()
        assertEquals(listOf("layout(2,false,false)"), calls.filter { it.startsWith("layout(") }, "two columns from 840 dp")
    }

    /**
     * Spec FR-063, User Story 9 scenario 3 (T139): in a window 840 dp wide the master's cards stand in two columns of
     * equal width across the section, filled row by row, several open at once, with "Add effect" under them across both.
     */
    @Test
    fun at840DpTheMastersCardsStandInTwoColumnsWithSeveralOpen() = runComposeUiTest {
        val effects = listOf(EffectType.Compressor, EffectType.ParametricEq, EffectType.Reverb).mapIndexed { place, type -> RackFixtures.effect(place, type, open = true) }
        setScreen(empty.copy(rack = RackFixtures.rack(effects, target = RackTarget.Master).copy(title = EffectsCopy.master)), size = 840.dp to 700.dp)
        waitForIdle()
        assertEquals(listOf("layout(2,false,false)"), calls.filter { it.startsWith("layout(") }, "two columns and any number open from 840 dp")
        fun near(expected: Dp, actual: Dp, what: String) = assertTrue(abs((expected - actual).value) <= 1f, "$what: $actual is not $expected")
        val section = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot()
        val cards = (0..2).map { onNodeWithTag(EffectsTestTags.card(it)).getUnclippedBoundsInRoot() }
        val column = (section.right - section.left - GAP) / 2
        for (card in cards) near(column, card.right - card.left, "a card's width in two columns")
        near(section.left, cards[0].left, "the first card's left edge")
        near(section.left + column + GAP, cards[1].left, "the second card's left edge")
        near(cards[0].top, cards[1].top, "the second card beside the first")
        near(cards[0].left, cards[2].left, "the third card under the first")
        near(cards[0].bottom + GAP, cards[2].top, "the third card's top")
        // Each card is open: its plot and its knobs are there.
        for ((place, setting) in listOf("threshold", "frequency", "decay").withIndex()) {
            onNodeWithTag(EffectsTestTags.plot(place)).assertExists()
            onNodeWithTag(EffectsTestTags.knob(place, setting)).assertExists()
        }
        val button = onNodeWithTag(EffectsTestTags.ADD).getUnclippedBoundsInRoot()
        near(section.right - section.left, button.right - button.left, "\"Add effect\" across both columns")
        assertTrue(button.top >= maxOf(cards[1].bottom, cards[2].bottom), "\"Add effect\" $button is not under the cards")
    }

    /** Spec FR-007: where the screen comes to rest is told for the rack, once it rests. */
    @Test
    fun theScrollIsToldOnceItComesToRest() = runComposeUiTest {
        setScreen(master(EffectType.Distortion, EffectType.ParametricEq, EffectType.Compressor, EffectType.Reverb, EffectType.Delay), size = 360.dp to 420.dp)
        waitForIdle()
        calls.clear()
        onNodeWithTag(EffectsTestTags.ADD).performScrollTo()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        val told = calls.filter { it.startsWith("scroll(") }
        assertEquals(1, told.size, "one offset for one scroll: $calls")
        assertTrue(told.single().removePrefix("scroll(").removeSuffix(")").toInt() > 0, "the offset told: $told")
    }

    /** Spec FR-012 (T117): a removal is answered by the screen's snackbar, which names the effect and offers Undo. */
    @Test
    fun aRemovalIsASnackbarWithUndo() = runComposeUiTest {
        var undone = 0
        setScreen(master(EffectType.Compressor))
        message = RackMessage.Removed("Reverb") { undone++ }
        waitForIdle()
        onNodeWithText("Reverb removed").assertExists()
        onNodeWithText("Undo").performClick()
        waitForIdle()
        assertEquals(1, undone)
        onNodeWithText("Reverb removed").assertDoesNotExist()
    }

    /** Spec FR-015 (T117, T120): a step that is not the master's rack's, a clip move undone here, is named in a plain line. */
    @Test
    fun aStepThatIsNotOnShowIsNamed() = runComposeUiTest {
        setScreen()
        message = RackMessage.Undone(ProjectChange.ClipsChanged)
        waitForIdle()
        onNodeWithText("Undone: Clips").assertExists()
        onNodeWithText("Undo").assertDoesNotExist()
    }

    /**
     * Spec FR-015 (T120, T123): the Timeline's chords for undo, redo, play and go-to-start work on the screen, whose
     * root has the keyboard focus from the start. A lane without a keyboard mode declares so by returning from
     * [enterKeyboardMode].
     */
    @Test
    fun theTimelinesChordsWorkOnTheScreen() = runComposeUiTest {
        setScreen(empty.copy(canUndo = true, canRedo = true))
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        onNodeWithTag(EffectsTestTags.MASTER_SCREEN).assertIsFocused()
        press(Key.Z, ctrl = true)
        press(Key.Z, ctrl = true, shift = true)
        press(Key.Spacebar)
        press(Key.MoveHome)
        press(Key.M)
        assertEquals(listOf("undo", "redo"), recorder.calls)
        assertEquals(listOf("play", "skipToStart"), intents())
    }

    /**
     * Spec FR-007 (T106): opened again, the screen is where it was last scrolled to. The wiring over the real ViewModels:
     * each opening is a new entry with a ViewModel of its own, and the racks' store outlives them.
     */
    @Test
    fun openedAgainTheScreenIsWhereItWasLastScrolledTo() = runComposeUiTest {
        val factory = TestViewModelFactory()
        var ready by mutableStateOf(false)
        var entry by mutableStateOf(1)
        setContent {
            LaunchedEffect(factory) { factory.openDemo() }
            CompositionLocalProvider(LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    if (ready && entry != 0) {
                        key(entry) {
                            val owner = remember { Owner() }
                            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                                Box(Modifier.requiredSize(360.dp, 420.dp)) { MasterEffectsScreen(onBack = {}) }
                            }
                        }
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { factory.project != null }
        runOnUiThread {
            for (type in listOf(EffectType.ParametricEq, EffectType.Compressor, EffectType.Reverb, EffectType.Delay)) factory.edit(AddEffect(RackTarget.Master, type))
        }
        ready = true
        waitForIdle()
        val atTop = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot().top
        onNodeWithTag(EffectsTestTags.ADD).performScrollTo()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        val scrolled = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot().top
        assertTrue(scrolled < atTop - 50.dp, "the screen did not scroll: $scrolled from $atTop")
        // Back to the Timeline, then "FX" again.
        entry = 0
        waitForIdle()
        onNodeWithTag(EffectsTestTags.MASTER_SCREEN).assertDoesNotExist()
        entry = 2
        waitForIdle()
        val again = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot().top
        assertTrue(abs((again - scrolled).value) <= 1f, "the screen opened again at $again, not at $scrolled where it was left")
    }

    // --- The wiring's own collector (the review's 3-7 and 6-1) ----------------------------------------------------------

    /** Whether the wired screen is on show: [setWired] raises it once the demo project holds the master's effects. */
    private var wired by mutableStateOf(false)

    /**
     * The real screen over its real ViewModel and [factory]'s session, the master's rack holding one effect of each of
     * [types], their cards collapsed: what the screen's own collector does with the ViewModel's messages.
     */
    private fun ComposeUiTest.setWired(factory: TestViewModelFactory, vararg types: EffectType) {
        setContent {
            LaunchedEffect(factory) { factory.openDemo() }
            CompositionLocalProvider(LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    if (wired) {
                        val owner = remember { Owner() }
                        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                            Box(Modifier.requiredSize(360.dp, 640.dp)) { MasterEffectsScreen(onBack = {}) }
                        }
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { factory.project != null }
        runOnUiThread { for (type in types) factory.edit(AddEffect(RackTarget.Master, type)) }
        wired = true
        waitForIdle()
    }

    private fun TestViewModelFactory.mastersEffects(): List<EffectType?> = project?.rack(RackTarget.Master)?.chain.orEmpty().map { it.type }

    private fun ComposeUiTest.removeThroughTheMenu(card: Int) {
        onNodeWithTag(EffectsTestTags.cardMenu(card)).performClick()
        onNodeWithTag(EffectsTestTags.menuEntry(card, EffectsTestTags.ENTRY_REMOVE)).performClick()
        waitForIdle()
    }

    /** Spec FR-012: "Remove" in a card's menu is answered by the screen's snackbar, and its Undo brings the effect back. */
    @Test
    fun theWiringAnswersARemovalWithItsMessageWhoseUndoBringsTheEffectBack() = runComposeUiTest {
        val factory = TestViewModelFactory()
        setWired(factory, EffectType.Reverb, EffectType.Delay)
        removeThroughTheMenu(card = 0)
        assertEquals(listOf<EffectType?>(EffectType.Delay), factory.mastersEffects())
        onNodeWithText("Reverb removed").assertExists()
        onNodeWithText("Undo").performClick()
        waitForIdle()
        assertEquals(listOf<EffectType?>(EffectType.Reverb, EffectType.Delay), factory.mastersEffects(), "Undo did not bring the effect back")
        onNodeWithText("Reverb removed").assertDoesNotExist()
    }

    /**
     * Spec FR-012 (the review's 6-1): the message's Undo is the removal's. A step taken while the message stands, here
     * on the Timeline, makes that step the latest: the message is withdrawn, and nothing is undone.
     */
    @Test
    fun theRemovalsMessageIsWithdrawnWhenAnotherStepBecomesTheLatest() = runComposeUiTest {
        val factory = TestViewModelFactory()
        setWired(factory, EffectType.Reverb, EffectType.Delay)
        val drums = factory.project!!.tracks.first().id
        removeThroughTheMenu(card = 0)
        onNodeWithText("Reverb removed").assertExists()
        runOnUiThread { factory.edit(SetGain(drums, GainDb(-6f))) }
        waitForIdle()
        onNodeWithText("Reverb removed").assertDoesNotExist()
        onNodeWithText("Undo").assertDoesNotExist()
        assertEquals(listOf<EffectType?>(EffectType.Delay), factory.mastersEffects())
        assertEquals(GainDb(-6f), factory.project?.tracks?.first()?.gainDb, "the step taken after the removal was undone")
    }

    /** Spec FR-015: a step that is not the master's rack's, undone with the section's Undo, is named in the screen's snackbar. */
    @Test
    fun theWiringNamesAnUndoneStepThatIsNotTheMastersRacks() = runComposeUiTest {
        val factory = TestViewModelFactory()
        setWired(factory, EffectType.Reverb)
        val drums = factory.project!!.tracks.first()
        runOnUiThread { factory.edit(SetGain(drums.id, GainDb(-6f))) }
        waitForIdle()
        onNodeWithTag(EffectsTestTags.UNDO).performClick()
        waitForIdle()
        assertEquals(drums.gainDb, factory.project?.tracks?.first()?.gainDb, "the section's Undo did not take the fader's step back")
        onNodeWithText("Undone: ${TrackSettingsCopy.gain}, ${drums.name}").assertExists()
        // The master's own step, undone next, is on show and is not named.
        onNodeWithTag(EffectsTestTags.UNDO).performClick()
        waitForIdle()
        assertEquals(emptyList(), factory.mastersEffects())
        onNodeWithText("Undone: Reverb, Master").assertDoesNotExist()
    }

    /** Spec FR-056: the overload notice is shown by the screen in front, once, and reported as shown so that no other screen shows it again. */
    @Test
    fun theWiringShowsTheOverloadNoticeOnceAndReportsIt() = runComposeUiTest {
        val factory = TestViewModelFactory()
        setWired(factory, EffectType.Reverb)
        // Three under-runs between two readings raise the notice once the screen's transport is open.
        var underRuns = 0
        waitUntil(timeoutMillis = 5_000) {
            runOnUiThread { factory.audioHealth(underRuns) }
            underRuns += 3
            onAllNodesWithText(EffectsCopy.overload(hasDrums = false)).fetchSemanticsNodes().isNotEmpty()
        }
        waitForIdle()
        onAllNodesWithText(EffectsCopy.overload(hasDrums = false)).assertCountEquals(1)
        assertFalse(factory.overloaded, "the screen did not report that it showed the notice")
        // The sound keeps breaking up: the project had its notice.
        repeat(3) {
            runOnUiThread { factory.audioHealth(underRuns) }
            underRuns += 3
            waitForIdle()
        }
        assertFalse(factory.overloaded, "the notice was raised a second time for the same project")
        onAllNodesWithText(EffectsCopy.overload(hasDrums = false)).assertCountEquals(1)
    }

    private companion object {
        /** Between two cards of a rack, across and down. */
        val GAP = 8.dp
    }
}
