package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Pattern
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.LocalTextInputFocus
import audio.tembra.ui.shortcuts.PrimaryModifier
import audio.tembra.ui.shortcuts.ShortcutPlatform
import audio.tembra.ui.shortcuts.TextInputFocus
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.STEP_BACK_TAG
import audio.tembra.ui.transport.TransportCallbacks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Pads without a pointer (feature 014, US8; contracts/pads-ui.md §8; spec FR-066, FR-069): the step field is one Tab
 * stop whose keys move its cursor, select the neighbouring sound, turn the bar and tap, set and remove the cursor's hit,
 * each taken and no other key; the cursor's step carries the focus ring while the field has focus, and the focus stays
 * in the field when the bar or the form changes. At the screen's root "L", "M" and "O" switch Loop and mute and solo
 * the selected sound, and Space, undo and redo reach the transport and the history as on Timeline; while a text field
 * has focus no key of the screen acts. What a key asks for is recorded; the view model's test holds what the cursor's
 * intents do. The primary modifier is Ctrl on both lanes: on iPad the menu bar serves the Command chords.
 */
@OptIn(ExperimentalTestApi::class)
class PadsKeyboardTest {

    private val calls = mutableListOf<String>()

    /** The keys that went on past the screen's root, the modifier keys aside: the ones the screen did not take. */
    private val passed = mutableListOf<Key>()
    private var manager: InputModeManager? = null
    private var pattern: Pattern = Pattern.empty()
    private var state by mutableStateOf(PadsFixtures.sequencer())
    private var size by mutableStateOf(Wide)
    private var ringColor = Color.Unspecified
    private var dp = 1f

    private val callbacks = PadsCallbacks(
        onStepTap = { sound, step -> calls += "tap(${sound.name},$step)" },
        onStepLevel = { sound, step, level -> calls += "level(${sound.name},$step,${level?.name})" },
        onCursorMove = { calls += "move($it)" },
        onCursorEnd = { last -> calls += if (last) "end" else "home" },
        onNeighbourSound = { calls += "sound($it)" },
        onBar = { bar ->
            calls += "bar($bar)"
            state = state.copy(barOnShow = bar, steps = BarSteps.of(pattern, bar, state.grid))
        },
        onLoop = { calls += "loop($it)" },
        onSoundMute = { calls += "mute(${it.name})" },
        onSoundSolo = { calls += "solo(${it.name})" },
        onUndo = { calls += "undo" },
        onRedo = { calls += "redo" },
    )

    /**
     * Pads in a box that records the keys the screen passes on. The box declines them, so a key nobody takes gets the
     * platform's own handling, as Tab's move; with [takePassed] it takes them, as the shell's shortcut layer above a
     * screen would, which keeps Android's default moves (an arrow searches for a neighbour, Escape leaves the group) out
     * of a case about what the screen does.
     */
    private fun ComposeUiTest.setPads(
        sequencer: PadsUiState.Sequencer,
        at: DpSize = Wide,
        textFocus: TextInputFocus? = null,
        takePassed: Boolean = false,
    ) {
        state = sequencer
        size = at
        setContent {
            TembraTheme {
                manager = LocalInputModeManager.current
                ringColor = TembraTheme.colors.primary
                CompositionLocalProvider(
                    LocalShortcutPlatform provides ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false),
                    LocalTextInputFocus provides textFocus,
                ) {
                    Box(
                        Modifier.onKeyEvent { event ->
                            val recorded = event.type == KeyEventType.KeyDown && event.key !in ModifierKeys
                            if (recorded) passed += event.key
                            takePassed && event.key !in ModifierKeys
                        },
                    ) {
                        PadsHost(size, onDensity = { dp = it }) {
                            PadsScreenContent(
                                state = state,
                                callbacks = callbacks,
                                transportCallbacks = TransportCallbacks.None.copy(onPlayPause = { calls += "play" }, onSkipToStart = { calls += "start" }),
                                telemetry = ScriptedTransportTelemetry.stopped(0.0),
                                windowWidth = widthOf(size.width),
                                shortWindow = false,
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    /** The sequencer over [pattern], which [PadsCallbacks.onBar] turns the pages of. */
    private fun sequencer(
        pattern: Pattern = Pattern.empty(),
        selected: DrumSound = DrumSound.Kick,
        cursor: Int? = null,
        canUndo: Boolean = false,
        canRedo: Boolean = false,
        editable: Boolean = true,
    ): PadsUiState.Sequencer {
        this.pattern = pattern
        return PadsFixtures.sequencer(pattern, selected = selected, canUndo = canUndo, canRedo = canRedo, editable = editable)
            .copy(cursor = cursor?.let(::StepCursor))
    }

    private fun ComposeUiTest.press(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
        onNodeWithTag(PadsTestTags.ROOT).performKeyInput {
            if (ctrl) keyDown(Key.CtrlLeft)
            if (shift) keyDown(Key.ShiftLeft)
            pressKey(key)
            if (shift) keyUp(Key.ShiftLeft)
            if (ctrl) keyUp(Key.CtrlLeft)
        }
        waitForIdle()
    }

    private fun ComposeUiTest.focusField() {
        onNodeWithTag(PadsTestTags.STEPS).requestFocus()
        waitForIdle()
        onNodeWithTag(PadsTestTags.STEPS).assertIsFocused()
    }

    private fun ComposeUiTest.ringOn(sound: DrumSound, step: Int): Boolean =
        outlinedIn(onRoot().captureToImage(), PadsTestTags.step(sound, step), ringColor, dp)

    // --- The step field's keys ---------------------------------------------------------------------------------------

    @Test
    fun theFieldsKeysAskForTheirIntentsOnTheSelectedSoundAndTheCursorsStepAndAreTaken() = runComposeUiTest {
        setPads(sequencer(PadsFixtures.pattern(0, bars = 2), selected = DrumSound.Snare, cursor = 4))
        focusField()
        val keys = listOf(
            Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.MoveHome, Key.MoveEnd,
            Key.Enter, Key.NumPadEnter, Key.One, Key.Two, Key.Three, Key.Delete, Key.Backspace, Key.PageUp,
        )
        for (key in keys) press(key)
        assertEquals(
            listOf(
                "move(-1)", "move(1)", "sound(-1)", "sound(1)", "home", "end", "tap(Snare,4)", "tap(Snare,4)",
                "level(Snare,4,Soft)", "level(Snare,4,Normal)", "level(Snare,4,Accent)", "level(Snare,4,null)", "level(Snare,4,null)",
            ),
            calls,
            "Page Up on the first bar shows no other",
        )
        assertTrue(passed.isEmpty(), "the field let these keys go on: $passed")
        onNodeWithTag(PadsTestTags.STEPS).assertIsFocused()
    }

    @Test
    fun withoutACursorTheKeysActOnTheBarsFirstStep() = runComposeUiTest {
        setPads(sequencer())
        focusField()
        press(Key.Enter)
        press(Key.Three)
        assertEquals(listOf("tap(Kick,0)", "level(Kick,0,Accent)"), calls)
    }

    @Test
    fun whileNothingIsEditableTheFieldsEditsAskForNothingAndItsKeysAreStillTaken() = runComposeUiTest {
        setPads(sequencer(cursor = 3, editable = false))
        focusField()
        for (key in listOf(Key.Enter, Key.One, Key.Delete, Key.DirectionRight)) press(key)
        assertEquals(listOf("move(1)"), calls, "the cursor still moves: it changes nothing")
        assertTrue(passed.isEmpty(), "$passed")
    }

    @Test
    fun theFieldTakesNoOtherKey() = runComposeUiTest {
        // Shift+Left and Escape pass the field; on Android a key nobody takes would then move the focus by default.
        setPads(sequencer(cursor = 2), takePassed = true)
        focusField()
        press(Key.X)
        press(Key.Four)
        press(Key.DirectionLeft, shift = true)
        press(Key.One, ctrl = true)
        press(Key.Q)
        press(Key.Escape)
        assertEquals(listOf(Key.X, Key.Four, Key.DirectionLeft, Key.One, Key.Q, Key.Escape), passed)
        assertTrue(calls.isEmpty(), "$calls")
        onNodeWithTag(PadsTestTags.STEPS).assertIsFocused()
    }

    @Test
    fun atTheRootTheFieldsKeysAskForNoneOfItsIntentsAndHomeSkipsToStartAsOnTimeline() = runComposeUiTest {
        // Outside the field its keys are not the field's: the screen's root declines them (PadsRootKeys). Home is then
        // the Timeline's skip to start, which Pads keeps with its transport; the others go on.
        setPads(sequencer(PadsFixtures.pattern(0, bars = 2), selected = DrumSound.Snare, cursor = 4), takePassed = true)
        onNodeWithTag(PadsTestTags.ROOT).requestFocus()
        waitForIdle()
        val keys = listOf(
            Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.MoveHome, Key.MoveEnd,
            Key.Enter, Key.One, Key.Two, Key.Three, Key.Delete, Key.PageUp, Key.PageDown,
        )
        for (key in keys) press(key)
        assertEquals(listOf("start"), calls)
        assertEquals(keys - Key.MoveHome, passed)
    }

    // --- The focus ring and the focus across changes -----------------------------------------------------------------

    @Test
    fun theCursorsStepCarriesTheFocusRingWhileTheFieldHasFocus() = runComposeUiTest {
        setPads(sequencer(cursor = 5), at = Narrow)
        assertFalse(ringOn(DrumSound.Kick, 5), "no ring before the field has focus")
        focusField()
        assertTrue(ringOn(DrumSound.Kick, 5), "the cursor's step carries the ring")
        assertFalse(ringOn(DrumSound.Kick, 4), "one step carries it")
        state = state.copy(cursor = StepCursor(6))
        waitForIdle()
        assertTrue(ringOn(DrumSound.Kick, 6), "the ring follows the cursor")
        assertFalse(ringOn(DrumSound.Kick, 5))
    }

    @Test
    fun inTheGridFormTheRingIsInTheSelectedSoundsRow() = runComposeUiTest {
        setPads(sequencer(selected = DrumSound.Snare, cursor = 3), at = Wide)
        onNodeWithTag(PadsTestTags.FORM_GRID).assertExists()
        focusField()
        assertTrue(ringOn(DrumSound.Snare, 3), "the selected sound's row")
        assertFalse(ringOn(DrumSound.Kick, 3), "not another row")
    }

    @Test
    fun pageDownAndPageUpTurnTheBarAndTheFocusStaysInTheField() = runComposeUiTest {
        setPads(sequencer(PadsFixtures.pattern(0, bars = 2), cursor = 1))
        focusField()
        press(Key.PageDown)
        assertEquals(1, state.barOnShow)
        onNodeWithTag(PadsTestTags.STEPS).assertIsFocused()
        press(Key.PageDown)
        press(Key.PageUp)
        assertEquals(0, state.barOnShow)
        onNodeWithTag(PadsTestTags.STEPS).assertIsFocused()
        assertEquals(listOf("bar(1)", "bar(0)"), calls, "nothing comes after the last bar")
        assertTrue(passed.isEmpty(), "$passed")
    }

    @Test
    fun theFocusStaysInTheFieldWhenTheFormChangesAndUpAndDownChangeTheSoundInBoth() = runComposeUiTest {
        setPads(sequencer(selected = DrumSound.Snare), at = Wide)
        onNodeWithTag(PadsTestTags.FORM_GRID).assertExists()
        focusField()
        press(Key.DirectionDown)
        size = Narrow
        waitForIdle()
        onNodeWithTag(PadsTestTags.FORM_FOCUS).assertExists()
        onNodeWithTag(PadsTestTags.STEPS).assertIsFocused()
        press(Key.DirectionUp)
        assertEquals(listOf("sound(1)", "sound(-1)"), calls)
    }

    // --- The screen's own keys ---------------------------------------------------------------------------------------

    @Test
    fun lSwitchesLoopAndMAndOMuteAndSoloTheSelectedSound() = runComposeUiTest {
        setPads(sequencer(selected = DrumSound.Snare))
        onNodeWithTag(PadsTestTags.ROOT).requestFocus()
        press(Key.L)
        press(Key.M)
        press(Key.O)
        // From the field the three go on to the screen's root.
        focusField()
        press(Key.L)
        // Loop is on at first: "L" asks for it off.
        assertEquals(listOf("loop(false)", "mute(Snare)", "solo(Snare)", "loop(false)"), calls)
        assertTrue(passed.isEmpty(), "$passed")
    }

    @Test
    fun spaceUndoAndRedoReachTheTransportAndTheHistoryAsOnTimeline() = runComposeUiTest {
        setPads(sequencer(canUndo = true, canRedo = true))
        focusField()
        press(Key.Spacebar)
        press(Key.Z, ctrl = true)
        press(Key.Z, ctrl = true, shift = true)
        press(Key.Y, ctrl = true)
        assertEquals(listOf("play", "undo", "redo", "redo"), calls)
        assertTrue(passed.isEmpty(), "$passed")
    }

    /**
     * Spec FR-066 with 011 FR-023: while a text field has focus, which the shell's [TextInputFocus] reports, no key of
     * the screen acts and each goes on, Escape to the shell. Pads holds no text field of its own (its tempo dialog has a
     * dial, steppers, a slider and Tap), so the report stands for one.
     */
    @Test
    fun whileATextFieldHasFocusNoKeyOfTheScreenActs() = runComposeUiTest {
        val typing = TextInputFocus().apply { report(true) }
        setPads(sequencer(canUndo = true, canRedo = true), textFocus = typing)
        onNodeWithTag(PadsTestTags.ROOT).requestFocus()
        press(Key.L)
        press(Key.M)
        press(Key.O)
        press(Key.Spacebar)
        press(Key.Z, ctrl = true)
        press(Key.Y, ctrl = true)
        press(Key.Escape)
        assertTrue(calls.isEmpty(), "$calls")
        assertEquals(listOf(Key.L, Key.M, Key.O, Key.Spacebar, Key.Z, Key.Y, Key.Escape), passed)
    }

    // --- The Tab order -----------------------------------------------------------------------------------------------

    /**
     * Toolbar, controls, sounds, the step field as one stop, the bar chips, the transport bar. Runs where the lane
     * declares keyboard input mode (the iOS simulator): in touch mode the buttons take no focus.
     */
    @Test
    fun tabWalksTheToolbarTheControlsTheSoundsTheFieldAsOneStopTheChipsAndTheTransportBar() = runComposeUiTest {
        setPads(sequencer(PadsFixtures.pattern(0, bars = 2)), at = Wide)
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        onNodeWithTag(PadsTestTags.ROOT).requestFocus()
        val tags = listOf(PadsTestTags.PICKER, PadsTestTags.KIT, PadsTestTags.sound(DrumSound.Kick), PadsTestTags.STEPS, PadsTestTags.bar(0), STEP_BACK_TAG)
        val seen = mutableMapOf<String, MutableList<Int>>()
        repeat(TABS) { step ->
            press(Key.Tab)
            for (tag in tags) {
                if (isFocused().matches(onNodeWithTag(tag).fetchSemanticsNode())) seen.getOrPut(tag) { mutableListOf() } += step
            }
        }
        val first = tags.map { tag -> seen[tag]?.first() ?: fail("$tag never had focus within $TABS tabs: $seen") }
        assertEquals(first.sorted(), first, "the order of $tags: $first")
        val field = seen.getValue(PadsTestTags.STEPS)
        assertTrue(field.zipWithNext().none { (a, b) -> b == a + 1 }, "the field held the focus for two Tabs in a row: $field")
    }

    private companion object {
        /** The grid form with every control in the row, as `PadsToolsTest` sets it. */
        val Wide = DpSize(1184.dp, 800.dp)

        /** A phone's window: the focus form, its steps in lines of four. */
        val Narrow = DpSize(360.dp, 720.dp)

        const val TABS = 120
        val ModifierKeys = setOf(Key.CtrlLeft, Key.CtrlRight, Key.ShiftLeft, Key.ShiftRight)

        fun widthOf(width: Dp): WindowWidth = when {
            width >= 840.dp -> WindowWidth.Expanded
            width >= 600.dp -> WindowWidth.Medium
            else -> WindowWidth.Compact
        }
    }
}
