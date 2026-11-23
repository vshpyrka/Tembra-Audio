package audio.tembra.ui.timeline

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.TrackId
import audio.tembra.data.projects.OverviewStatus
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.PrimaryModifier
import audio.tembra.ui.shortcuts.ShortcutPlatform
import audio.tembra.ui.theme.TembraTheme
import kotlinx.collections.immutable.persistentListOf
import audio.tembra.ui.transport.RecordButtonState
import androidx.compose.foundation.layout.requiredWidth
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The keyboard map of spec FR-057 (T122): every shortcut through real key input on a focused root. Keyboard tests run
 * on both lanes; a lane that cannot enter keyboard mode fails loudly rather than returning silently.
 */
@OptIn(ExperimentalTestApi::class)
class TimelineKeyboardTest {

    private val calls = mutableListOf<String>()
    private var manager: InputModeManager? = null

    private val clip = ClipUi(ClipId("c1"), AudioAssetId("a".repeat(64)), "drums", Beats(4.0), Beats(8.0), 0, 48000, 48000, null, OverviewStatus.Ready, true)
    private val track = TrackUi(TrackId("t1"), "Track 1", null, 0, GainDb.Unity, false, false, true, persistentListOf(clip))
    private var state = TimelineUiState(
        loaded = true, tracks = persistentListOf(track), timeSignature = TimeSignature.FourFour, grid = GridSize.Eighth,
        positionBeats = Beats(8.0), selection = Selection.ClipSelected(track.id, clip.id), canSplit = true, canUndo = true, canRedo = true,
    )
    private val callbacks = TimelineCallbacks.None.copy(
        onPlayPause = { calls += "playPause" }, onSkipToStart = { calls += "skipToStart" }, onSeek = { calls += "seek(${it.value})" },
        onSplit = { calls += "split" }, onDeleteClip = { calls += "delete(${it.value})" }, onUndo = { calls += "undo" }, onRedo = { calls += "redo" },
        onZoomStep = { calls += "zoom($it)" }, onToggleMute = { calls += "mute(${it.value})" }, onToggleSolo = { calls += "solo(${it.value})" },
        onArm = { calls += "arm(${it.value})" }, onRecord = { calls += "record" }, onMonitorToggle = { calls += "monitor" },
        onMixerToggle = { calls += "mixer" },
        onTrackEffects = { calls += "effects(${it.value})" },
    )

    /** Composes the key-handling root, enters keyboard mode and focuses it; false when this lane declares no keyboard mode. */
    private fun ComposeUiTest.setRoot(): Boolean {
        setContent {
            TembraTheme {
                manager = LocalInputModeManager.current
                // Ctrl on both lanes: on iPad the menu bar serves the Command chords, so the test takes Android's way.
                CompositionLocalProvider(LocalShortcutPlatform provides ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false)) {
                    Box(Modifier.size(200.dp).testTag("root").focusable().timelineKeyHandling({ state }, callbacks))
                }
            }
        }
        if (!enterKeyboardMode(manager)) return false
        onNodeWithTag("root").requestFocus()
        return true
    }

    private fun ComposeUiTest.press(key: Key, shift: Boolean = false, ctrl: Boolean = false) {
        onNodeWithTag("root").performKeyInput {
            if (shift) keyDown(Key.ShiftLeft)
            if (ctrl) keyDown(Key.CtrlLeft)
            pressKey(key)
            if (ctrl) keyUp(Key.CtrlLeft)
            if (shift) keyUp(Key.ShiftLeft)
        }
    }

    @Test
    fun transportAndSeekKeys() = runComposeUiTest {
        if (!setRoot()) return@runComposeUiTest
        press(Key.Spacebar)
        press(Key.MoveHome)
        press(Key.DirectionRight)
        press(Key.DirectionLeft)
        press(Key.DirectionRight, shift = true)
        assertEquals(listOf("playPause", "skipToStart", "seek(8.5)", "seek(7.5)", "seek(12.0)"), calls)
    }

    @Test
    fun editingKeys() = runComposeUiTest {
        if (!setRoot()) return@runComposeUiTest
        press(Key.S)
        press(Key.Delete)
        press(Key.Backspace)
        press(Key.Z, ctrl = true)
        press(Key.Z, ctrl = true, shift = true)
        press(Key.Y, ctrl = true)
        assertEquals(listOf("split", "delete(c1)", "delete(c1)", "undo", "redo", "redo"), calls)
    }

    @Test
    fun zoomAndTrackKeys() = runComposeUiTest {
        if (!setRoot()) return@runComposeUiTest
        press(Key.Plus)
        // "+" typed as Shift+= on a US keyboard (feature 011, spec FR-023: chords follow the character typed).
        press(Key.Equals, shift = true)
        press(Key.Minus)
        press(Key.M)
        press(Key.O)
        assertEquals(listOf("zoom(1)", "zoom(1)", "zoom(-1)", "mute(t1)", "solo(t1)"), calls)
    }

    /** Feature 012 (FR-017, FR-029; T047): X opens and closes the mixer. */
    @Test
    fun theMixerKey() = runComposeUiTest {
        if (!setRoot()) return@runComposeUiTest
        press(Key.X)
        press(Key.X)
        assertEquals(listOf("mixer", "mixer"), calls)
    }

    /** Feature 013 (FR-057; T120): E opens the selected track's effects; with no track selected the key does nothing. */
    @Test
    fun theEffectsKey() = runComposeUiTest {
        if (!setRoot()) return@runComposeUiTest
        press(Key.E)
        assertEquals(listOf("effects(t1)"), calls)
        state = state.copy(selection = Selection.None)
        press(Key.E)
        assertEquals(listOf("effects(t1)"), calls, "E opened the effects of no track")
    }

    /** Feature 010 (FR-028; T076): A arms the selected track, R records, I toggles monitoring. */
    @Test
    fun armRecordAndMonitorKeys() = runComposeUiTest {
        if (!setRoot()) return@runComposeUiTest
        press(Key.A)
        press(Key.R)
        press(Key.I)
        assertEquals(listOf("arm(t1)", "record", "monitor"), calls)
    }

    /** Escape during a count-in cancels it through Record; at any other time it is left to whoever owns it (FR-028). */
    @Test
    fun escapeCancelsOnlyACountIn() = runComposeUiTest {
        if (!setRoot()) return@runComposeUiTest
        press(Key.Escape)
        assertEquals(emptyList(), calls)
        state = state.copy(takeRunning = true, recordPhase = RecordButtonState.CountIn, countInBeatsLeft = 3)
        press(Key.Escape)
        assertEquals(listOf("record"), calls)
    }

    /** While a take runs the keys of the actions FR-018 and FR-009 make unavailable do nothing; space still pauses (ending the take) and R ends it. */
    @Test
    fun theUnavailableKeysAreNoOpsWhileATakeRuns() = runComposeUiTest {
        if (!setRoot()) return@runComposeUiTest
        state = state.copy(takeRunning = true, recordPhase = RecordButtonState.Recording, canSplit = false, canUndo = false, canRedo = false)
        press(Key.MoveHome)
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        press(Key.S)
        press(Key.Delete)
        press(Key.Z, ctrl = true)
        press(Key.Y, ctrl = true)
        press(Key.A)
        assertEquals(emptyList(), calls)
        press(Key.Spacebar)
        press(Key.R)
        press(Key.M)
        assertEquals(listOf("playPause", "record", "mute(t1)"), calls)
    }

    /**
     * Tab walks toolbar → headers → clips → transport on the real screen (spec FR-057); since D1 the toolbar's tempo pill
     * comes after "+ Track". The overview strip takes no focus: the "+" and "−" keys zoom from the keyboard.
     */
    @Test
    fun tabOrderIsToolbarHeadersClipsTransport() = runComposeUiTest {
        val screenState = state.copy(
            viewport = audio.tembra.core.timeline.TimelineViewport.fitted(800.0, 1.0, Beats(64.0), 4), lengthBeats = Beats(64.0), isFirstContentReady = true,
        )
        setContent {
            TembraTheme {
                manager = LocalInputModeManager.current
                TimelineScreenContent(screenState, callbacks, ScriptedTransportTelemetry.stopped(0.0), TimelineLayout.Compact, androidx.compose.material3.SnackbarHostState())
            }
        }
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        onNodeWithTag(TimelineTestTags.ROOT).requestFocus()
        // One pass of Tabs from the root; the first time each target is focused fixes its place in the order.
        val targets = listOf(
            TimelineTestTags.ADD_TRACK, TimelineTestTags.TOOLBAR_TEMPO, TimelineTestTags.OVERFLOW_BUTTON,
            TimelineTestTags.header(0), TimelineTestTags.clip(0), audio.tembra.ui.perf.PerfAnchors.TRANSPORT_PLAY,
        )
        val firstSeen = mutableMapOf<String, Int>()
        repeat(40) { step ->
            onNodeWithTag(TimelineTestTags.ROOT).performKeyInput { pressKey(Key.Tab) }
            for (tag in targets) {
                if (tag !in firstSeen && androidx.compose.ui.test.isFocused().matches(onNodeWithTag(tag).fetchSemanticsNode())) firstSeen[tag] = step
            }
        }
        val order = targets.map { firstSeen[it] ?: throw AssertionError("$it never received focus in 40 tabs") }
        assertEquals(order.sorted(), order, "focus visits toolbar, headers, clips, transport in that order; steps $firstSeen")
    }

    /**
     * Feature 010 (FR-028; T076): the arm toggle follows "S" in each header, Record follows play/pause in the bar and the
     * monitor toggle follows the scissors, all by composition order on a 900 dp expanded screen with the bar wide enough for Record.
     */
    @Test
    fun tabOrderPlacesArmAfterSoloRecordAfterPlayAndMonitorAfterTheScissors() = runComposeUiTest {
        val screenState = state.copy(
            viewport = audio.tembra.core.timeline.TimelineViewport.fitted(800.0, 1.0, Beats(64.0), 4), lengthBeats = Beats(64.0), isFirstContentReady = true,
            barWidth = 900.dp,
        )
        setContent {
            TembraTheme {
                manager = LocalInputModeManager.current
                Box(Modifier.requiredWidth(900.dp)) {
                    TimelineScreenContent(screenState, callbacks, ScriptedTransportTelemetry.stopped(0.0), TimelineLayout.Expanded, androidx.compose.material3.SnackbarHostState())
                }
            }
        }
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        onNodeWithTag(TimelineTestTags.ROOT).requestFocus()
        // Feature 012 moved the expanded header's arm toggle to the first row (the second had no room for the readout), so
        // Tab reaches it before S and the chevron.
        val targets = listOf(
            TimelineTestTags.SPLIT, TimelineTestTags.MONITOR, TimelineTestTags.UNDO,
            TimelineTestTags.arm(0), TimelineTestTags.solo(0), TimelineTestTags.chevron(0),
            audio.tembra.ui.perf.PerfAnchors.TRANSPORT_PLAY, audio.tembra.ui.perf.PerfAnchors.TRANSPORT_RECORD,
        )
        val firstSeen = mutableMapOf<String, Int>()
        repeat(60) { step ->
            onNodeWithTag(TimelineTestTags.ROOT).performKeyInput { pressKey(Key.Tab) }
            for (tag in targets) {
                if (tag !in firstSeen && androidx.compose.ui.test.isFocused().matches(onNodeWithTag(tag).fetchSemanticsNode())) firstSeen[tag] = step
            }
        }
        val order = targets.map { firstSeen[it] ?: throw AssertionError("$it never received focus in 60 tabs") }
        assertEquals(order.sorted(), order, "scissors, monitor, undo; arm, S, chevron; play, Record in that order; steps $firstSeen")
    }

    @Test
    fun splitIsIgnoredWhenNotPossibleAndArrowsUseABarWhenTheGridIsOff() = runComposeUiTest {
        state = state.copy(canSplit = false, grid = GridSize.Off)
        if (!setRoot()) return@runComposeUiTest
        press(Key.S)
        press(Key.DirectionRight)
        assertEquals(listOf("seek(12.0)"), calls)
    }
}
