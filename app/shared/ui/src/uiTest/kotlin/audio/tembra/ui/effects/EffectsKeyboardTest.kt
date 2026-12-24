package audio.tembra.ui.effects

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.plot.CompressorPlot
import audio.tembra.core.effects.plot.EqPlot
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
import audio.tembra.ui.shortcuts.SHORTCUT_LIST_TAG
import audio.tembra.ui.shortcuts.ShortcutCopy
import audio.tembra.ui.shortcuts.ShortcutPlatform
import audio.tembra.ui.shortcuts.ShortcutScope
import audio.tembra.ui.shortcuts.ShortcutSheet
import audio.tembra.ui.shortcuts.shortcutGroupTag
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ClipUi
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.timeline.Selection
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.TimelineUiState
import audio.tembra.ui.timeline.TrackUi
import audio.tembra.ui.timeline.timelineKeyHandling
import audio.tembra.ui.tracksettings.TrackSettingsCallbacks
import audio.tembra.ui.tracksettings.TrackSettingsInlineContent
import audio.tembra.ui.tracksettings.TrackSettingsScreenContent
import audio.tembra.ui.tracksettings.TrackSettingsTestTags
import audio.tembra.ui.tracksettings.TrackSettingsUiState
import audio.tembra.ui.transport.TransportCallbacks
import audio.tembra.ui.transport.TransportUiState
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf

/**
 * A rack with the keyboard alone (feature 013, contracts/effects-ui.md "Keyboard"; T141; spec FR-015, FR-065, User Story
 * 9 scenario 5, SC-011). Every case is declared per lane: a lane without a keyboard input mode returns from
 * [enterKeyboardMode], as the mixer's keyboard tests do.
 *
 * **Traversal.** Tab walks the settings' own fields, then the rack's switch, Undo and Redo, then card by card, then "Add
 * effect". Within a card the contract's order holds, the switch, the menu, the handles in the DSP contract's order, the
 * chips and the knobs, with two stops the contract does not list where they stand on the card: the header row first,
 * which opens and collapses the card and is its heading (without it a collapsed card could not be opened by keyboard,
 * SC-011), and an equaliser's band rows with their switches between its plot and its chips.
 *
 * **Keys.** The arrows, Page Up, Page Down and Home on a focused knob and on a focused handle are steps, pages and the
 * return to the default (spec FR-019). In the inline row, under the Timeline's own key map, none of them reaches that
 * map, the arrows of a direction a handle lacks included: the playhead does not move while a handle has the focus.
 * Task T141 lists Space and Delete with them. That half cannot hold: a handle answers exactly its seven keys (the
 * contract's "Each control consumes exactly these keys"), and spec FR-015 wants the Timeline's undo, redo and play
 * wherever a rack is edited, which they are only while the keys a handle does not answer still reach the map. So Space
 * plays and the undo chord undoes from a focused handle, as they do on the two nested screens, and Delete stays what it
 * is on every other focused control of Timeline.
 */
@OptIn(ExperimentalTestApi::class)
class EffectsKeyboardTest {

    private val recorder = RackRecorder()
    private val shown = mutableStateOf(RackFixtures.rackOf())
    private var manager: InputModeManager? = null
    private val calls = mutableListOf<String>()

    /** The recording callbacks, answered as the rack answers them: an adjustment and a choice come back as the effect's settings. */
    private val answering = recorder.callbacks.copy(
        onAdjust = { id, settings ->
            recorder.callbacks.onAdjust(id, settings)
            show(id.value, settings)
        },
        onHandle = { id, settings, moved ->
            recorder.callbacks.onHandle(id, settings, moved)
            show(id.value, settings)
        },
        onChoose = { id, settings ->
            recorder.callbacks.onChoose(id, settings)
            show(id.value, settings)
        },
        onHome = { id, settings, moved ->
            recorder.callbacks.onHome(id, settings, moved)
            show(id.value, settings)
        },
    )

    private fun show(id: String, settings: EffectSettings) {
        shown.value = RackFixtures.rack(shown.value.effects.map { if (it.id.value == id) it.copy(settings = settings) else it }, canUndo = shown.value.canUndo, canRedo = shown.value.canRedo)
    }

    private fun open(vararg effects: EffectUi): RackUi = RackFixtures.rack(effects.map { it.copy(open = true) }, canUndo = true, canRedo = true)

    /** The section alone, [width] wide in [layout], in a column that scrolls as its hosts do. */
    private fun ComposeUiTest.setSection(rack: RackUi, layout: RackLayout, width: Dp) {
        shown.value = rack
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                    manager = LocalInputModeManager.current
                    Column(Modifier.requiredWidth(width).testTag(HOST).focusable().verticalScroll(rememberScrollState())) {
                        EffectRackSection(rack = shown.value, callbacks = answering, telemetry = RackFixtures.NoTelemetry, spectrum = RackFixtures.NoSpectrum, layout = layout, showHistory = true)
                    }
                }
            }
        }
        waitForIdle()
    }

    /** The tag of the control that has the keyboard focus; null while it carries none or nothing has the focus. */
    private fun ComposeUiTest.focusedTag(): String? =
        onAllNodes(isFocused()).fetchSemanticsNodes().lastOrNull()?.config?.getOrNull(SemanticsProperties.TestTag)

    /** Presses Tab from [from] until [until] has the focus, at most [limit] times, and returns the tags of the stops on the way, [until] included. */
    private fun ComposeUiTest.tabFrom(from: String, until: String, limit: Int = 80): List<String?> {
        onNodeWithTag(from).requestFocus()
        onNodeWithTag(from).assertIsFocused()
        val stops = mutableListOf<String?>()
        var at = from
        while (stops.size < limit && stops.lastOrNull() != until) {
            onNodeWithTag(at).performKeyInput { pressKey(Key.Tab) }
            waitForIdle()
            val next = focusedTag()
            stops += next
            if (next != null) at = next
        }
        return stops
    }

    private fun ComposeUiTest.press(tag: String, key: Key, ctrl: Boolean = false) {
        onNodeWithTag(tag).performKeyInput {
            if (ctrl) keyDown(Key.CtrlLeft)
            pressKey(key)
            if (ctrl) keyUp(Key.CtrlLeft)
        }
        waitForIdle()
    }

    private fun count(call: String): Int = recorder.calls.count { it == call }

    private fun assertNear(expected: Float, actual: Float, what: String, tolerance: Float = 0.01f) {
        assertTrue(abs(expected - actual) <= tolerance, "$what: $actual is not $expected")
    }

    /** What a card's stops are after its header, in the contract's order. */
    private fun card(index: Int, handles: List<String>, rows: Int = 0, chips: List<String> = emptyList(), knobs: List<String>): List<String> =
        listOf(EffectsTestTags.cardHeader(index), EffectsTestTags.cardOn(index), EffectsTestTags.cardMenu(index)) +
            handles.map { EffectsTestTags.handle(index, it) } +
            (0 until rows).flatMap { listOf(EffectsTestTags.band(index, it), EffectsTestTags.bandOn(index, it)) } +
            chips.map { EffectsTestTags.chip(index, it) } +
            knobs.map { EffectsTestTags.knob(index, it) }

    /**
     * Spec FR-065 on the settings screen at 360 dp: the settings' own fields, the rack's switch, Undo and Redo, the open
     * card's header, switch, menu, handles and knobs, the collapsed card's header, switch and menu, then "Add effect",
     * and after the rack the form's own "Delete track".
     */
    @Test
    fun tabWalksTheSettingsFieldsTheRacksHeaderEachCardThenAddEffect() = runComposeUiTest {
        val rack = RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.Compressor, open = true), RackFixtures.effect(1, EffectType.Delay, open = false)), canUndo = true, canRedo = true)
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                    manager = LocalInputModeManager.current
                    Box(Modifier.requiredSize(360.dp, 760.dp)) {
                        TrackSettingsScreenContent(
                            state = TrackSettingsUiState(trackId = TrackId("t1"), name = RackFixtures.OWNER, rack = rack, canUndo = true, canRedo = true, transport = TransportUiState(lengthSeconds = 30.0, hasProject = true)),
                            callbacks = TrackSettingsCallbacks.None.copy(rack = recorder.callbacks),
                            transportCallbacks = TransportCallbacks.None,
                            telemetry = ScriptedTransportTelemetry.stopped(0.0),
                            onBack = {},
                        )
                    }
                }
            }
        }
        waitForIdle()
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        val stops = tabFrom(TrackSettingsTestTags.LABEL, until = TrackSettingsTestTags.DELETE)
        val rackFrom = stops.indexOf(EffectsTestTags.RACK_ON)
        assertTrue(rackFrom > 0, "Tab never reached the rack's switch: $stops")
        // Before the rack: the settings' own fields and nothing else, the Solo toggle the last of them.
        val fields = stops.take(rackFrom)
        assertTrue(fields.all { it != null && it.startsWith(SETTINGS) }, "a stop before the rack's switch is not one of the settings' fields: $fields")
        assertEquals(listOf(TrackSettingsTestTags.MUTE, TrackSettingsTestTags.SOLO), fields.takeLast(2), "the fields end with Mute and Solo: $fields")
        assertTrue(TrackSettingsTestTags.GAIN_SLIDER in fields && TrackSettingsTestTags.PAN in fields, "the gain and the pan are no stops: $fields")
        // From the rack's switch on: the contract's order.
        val expected = listOf(EffectsTestTags.RACK_ON, EffectsTestTags.UNDO, EffectsTestTags.REDO) +
            card(0, handles = listOf(CompressorPlot.THRESHOLD, CompressorPlot.RATIO), knobs = listOf("threshold", "ratio", "attack", "release", "knee", "makeup")) +
            card(1, handles = emptyList(), knobs = emptyList()) +
            listOf(EffectsTestTags.ADD, TrackSettingsTestTags.DELETE)
        assertEquals<List<String?>>(expected, stops.drop(rackFrom))
    }

    /** Spec FR-065 for each of the five effects, several cards open: per card the header, the switch, the menu, the handles, an equaliser's rows, the chips, the knobs. */
    @Test
    fun tabWalksEveryEffectsControlsInTheContractsOrder() = runComposeUiTest {
        setSection(
            open(
                RackFixtures.effect(0, EffectType.Distortion),
                // The third band is a bell, which uses all three of its knobs.
                RackFixtures.effect(1, EffectType.ParametricEq, selectedBand = 2),
                RackFixtures.effect(2, EffectType.Compressor),
                RackFixtures.effect(3, EffectType.Reverb),
                RackFixtures.effect(4, EffectType.Delay),
            ),
            layout = SEVERAL_OPEN,
            width = 600.dp,
        )
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        val expected = listOf(EffectsTestTags.UNDO, EffectsTestTags.REDO) +
            card(0, handles = listOf("drive"), chips = listOf("tube", "tape", "clip"), knobs = listOf("drive", "tone", "mix", "output")) +
            card(
                1, handles = (0..3).map(EqPlot::nodeId), rows = 4,
                chips = listOf("lowCut", "lowShelf", "bell", "notch", "highShelf", "highCut"), knobs = listOf("frequency", "gain", "width"),
            ) +
            card(2, handles = listOf(CompressorPlot.THRESHOLD, CompressorPlot.RATIO), knobs = listOf("threshold", "ratio", "attack", "release", "knee", "makeup")) +
            card(3, handles = listOf("decay", "preDelay", "mix"), knobs = listOf("decay", "preDelay", "damping", "mix")) +
            card(4, handles = listOf("time", "feedback"), chips = listOf("sync", "pingPong"), knobs = listOf("time", "feedback", "damping", "mix")) +
            EffectsTestTags.ADD
        assertEquals<List<String?>>(expected, tabFrom(EffectsTestTags.RACK_ON, until = EffectsTestTags.ADD, limit = 120))
    }

    /** Spec FR-063, FR-065: in two columns the cards are still walked one after the other, in the rack's order. */
    @Test
    fun inTwoColumnsTabWalksTheCardsInTheRacksOrder() = runComposeUiTest {
        setSection(
            RackFixtures.rack((0..3).map { RackFixtures.effect(it, EffectType.Reverb, open = false) }, canUndo = true, canRedo = true),
            layout = TWO_COLUMNS,
            width = 840.dp,
        )
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        val expected = listOf(EffectsTestTags.UNDO, EffectsTestTags.REDO) + (0..3).flatMap { card(it, handles = emptyList(), knobs = emptyList()) } + EffectsTestTags.ADD
        assertEquals<List<String?>>(expected, tabFrom(EffectsTestTags.RACK_ON, until = EffectsTestTags.ADD))
    }

    /** SC-011: what Tab reaches, Enter and Space work: the header opens its card, the switches switch, a chip chooses, a row selects, "Add effect" opens its list. */
    @Test
    fun enterAndSpaceWorkEveryControlTabReaches() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.ParametricEq, selectedBand = 2)), layout = SEVERAL_OPEN, width = 600.dp)
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        for ((tag, key) in listOf(
            EffectsTestTags.RACK_ON to Key.Spacebar,
            EffectsTestTags.UNDO to Key.Enter,
            EffectsTestTags.cardHeader(0) to Key.Enter,
            EffectsTestTags.cardOn(0) to Key.Spacebar,
            EffectsTestTags.band(0, 1) to Key.Enter,
            EffectsTestTags.bandOn(0, 3) to Key.Spacebar,
            EffectsTestTags.chip(0, "notch") to Key.Enter,
        )) {
            onNodeWithTag(tag).requestFocus()
            press(tag, key)
        }
        assertEquals(listOf("rackOn(false)", "undo", "toggle(e0)", "effectOn(e0,false)", "selectBand(e0,1)", "choose(e0)", "choose(e0)"), recorder.calls)
        onNodeWithTag(EffectsTestTags.cardMenu(0)).requestFocus()
        press(EffectsTestTags.cardMenu(0), Key.Enter)
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_REMOVE)).assertExists()
    }

    /** Spec FR-019, FR-065: on a focused knob Up and Right are a step up, Down and Left a step back, the pages a page, Home the default. */
    @Test
    fun theArrowsThePagesAndHomeTurnAFocusedKnob() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.Distortion, settings = DistortionSettings(character = DistortionCharacter.Tape, drive = 0.5f))), layout = SEVERAL_OPEN, width = 600.dp)
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        val knob = EffectsTestTags.knob(0, "drive")
        onNodeWithTag(knob).requestFocus()
        fun drive(): Float = (recorder.adjusted.last().second as DistortionSettings).drive
        val expected = listOf(Key.DirectionUp to 0.51f, Key.DirectionRight to 0.52f, Key.DirectionDown to 0.51f, Key.DirectionLeft to 0.50f, Key.PageUp to 0.60f, Key.PageDown to 0.50f, Key.MoveHome to 0.35f)
        for ((key, value) in expected) {
            press(knob, key)
            assertNear(value, drive(), "Drive after $key", tolerance = 0.002f)
        }
        assertEquals(7, count("adjust(e0)"))
        assertEquals(7, count("stepSettled"), "every key ends with the rack's step settle: ${recorder.calls}")
        assertEquals(0, count("settled"), "a key closed the undo step at once")
        onNodeWithTag(knob).assertIsFocused()
        // Tone is a pitch: a step is a semitone and a page an octave.
        val tone = EffectsTestTags.knob(0, "tone")
        onNodeWithTag(tone).requestFocus()
        press(tone, Key.DirectionDown)
        assertNear(8000f / 2f.pow(1f / 12f), (recorder.adjusted.last().second as DistortionSettings).toneHz, "a semitone down from 8 kHz", tolerance = 2f)
        press(tone, Key.PageDown)
        assertNear(8000f / 2f.pow(13f / 12f), (recorder.adjusted.last().second as DistortionSettings).toneHz, "an octave further down", tolerance = 2f)
    }

    /** Spec FR-019, FR-065: a focused handle moves one step along each of its directions, a page, and home to its default. */
    @Test
    fun theArrowsThePagesAndHomeMoveAFocusedHandle() = runComposeUiTest {
        val presence = EqSettings.Default.withBand(2) { it.copy(frequencyHz = 3200f, gainDb = 4.2f) }
        setSection(
            open(
                RackFixtures.effect(0, EffectType.ParametricEq, settings = presence, selectedBand = 2),
                RackFixtures.effect(1, EffectType.Compressor, settings = CompressorSettings(thresholdDb = -30f, ratio = 8f)),
            ),
            layout = SEVERAL_OPEN,
            width = 600.dp,
        )
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        // An equaliser's node: sideways its frequency by semitones, up and down its gain by half decibels.
        val node = EffectsTestTags.handle(0, EqPlot.nodeId(2))
        onNodeWithTag(node).requestFocus()
        fun band() = (shown.value.effects[0].settings as EqSettings).bands[2]
        press(node, Key.DirectionRight)
        assertNear(3200f * 2f.pow(1f / 12f), band().frequencyHz, "a semitone up from 3.2 kHz", tolerance = 2f)
        press(node, Key.DirectionLeft)
        assertNear(3200f, band().frequencyHz, "and a semitone back", tolerance = 2f)
        press(node, Key.DirectionUp)
        assertNear(4.7f, band().gainDb, "half a decibel up")
        press(node, Key.DirectionDown)
        press(node, Key.DirectionDown)
        assertNear(3.7f, band().gainDb, "two half decibels down")
        press(node, Key.PageUp)
        assertNear(9.7f, band().gainDb, "a page is six decibels")
        press(node, Key.PageDown)
        assertNear(3.7f, band().gainDb, "and six back")
        assertEquals(7, count("stepSettled"), "every key on the node ends with the rack's step settle: ${recorder.calls}")
        press(node, Key.MoveHome)
        assertEquals(0f, band().gainDb, "Home returns the node's gain to 0 dB")
        assertNear(3200f, band().frequencyHz, "and keeps its frequency", tolerance = 2f)
        assertEquals(1, count("choose(e0)"), "Home is an undo step by itself: ${recorder.calls}")
        onNodeWithTag(node).assertIsFocused()
        // The compressor's Threshold moves sideways only, its Ratio up and down only: a page goes along the one way each has.
        recorder.calls.clear()
        fun compressor() = shown.value.effects[1].settings as CompressorSettings
        val threshold = EffectsTestTags.handle(1, CompressorPlot.THRESHOLD)
        onNodeWithTag(threshold).requestFocus()
        press(threshold, Key.DirectionRight)
        assertNear(-29.5f, compressor().thresholdDb, "half a decibel up")
        press(threshold, Key.PageDown)
        assertNear(-35.5f, compressor().thresholdDb, "a page down")
        press(threshold, Key.MoveHome)
        assertNear(-18f, compressor().thresholdDb, "Home on Threshold")
        val ratio = EffectsTestTags.handle(1, CompressorPlot.RATIO)
        onNodeWithTag(ratio).requestFocus()
        // The curve's right end rises as the ratio falls.
        press(ratio, Key.DirectionUp)
        assertNear(CompressorSettings.Ratio.step(8f, -1), compressor().ratio, "one step up the plot")
        press(ratio, Key.DirectionDown)
        assertNear(8f, compressor().ratio, "and one back")
        press(ratio, Key.MoveHome)
        assertNear(4f, compressor().ratio, "Home on Ratio")
        assertNear(-18f, compressor().thresholdDb, "Threshold while Ratio went home")
        assertEquals(0, count("settled"), "a key closed the undo step at once: ${recorder.calls}")
    }

    // --- The inline row under the Timeline's own key map ---------------------------------------------------------------

    private val clip = ClipUi(ClipId("c1"), AudioAssetId("a".repeat(64)), "drums", Beats(4.0), Beats(8.0), 0, 48000, 48000, null, OverviewStatus.Ready, true)
    private val track = TrackUi(TrackId("t1"), RackFixtures.OWNER, null, 0, GainDb.Unity, false, false, true, persistentListOf(clip))
    private val timeline = TimelineUiState(
        loaded = true, tracks = persistentListOf(track), timeSignature = TimeSignature.FourFour, grid = GridSize.Eighth,
        positionBeats = Beats(8.0), selection = Selection.ClipSelected(track.id, clip.id), canSplit = true, canUndo = true, canRedo = true, expandedTrack = track.id,
    )
    private val timelineCallbacks = TimelineCallbacks.None.copy(
        onPlayPause = { calls += "playPause" }, onSkipToStart = { calls += "skipToStart" }, onSeek = { calls += "seek(${it.value})" },
        onSplit = { calls += "split" }, onDeleteClip = { calls += "delete(${it.value})" }, onUndo = { calls += "undo" }, onRedo = { calls += "redo" },
        onZoomStep = { calls += "zoom($it)" }, onToggleMute = { calls += "mute(${it.value})" }, onToggleSolo = { calls += "solo(${it.value})" },
    )

    /** The inline row as the track list shows it, under a root that answers the Timeline's key map as Timeline's does. */
    private fun ComposeUiTest.setInlineRow(rack: RackUi) {
        shown.value = rack
        setContent {
            TembraTheme {
                manager = LocalInputModeManager.current
                CompositionLocalProvider(
                    LocalTembraMotion provides TembraMotion(reduceMotion = true),
                    // Ctrl on both lanes: on iPad the menu bar serves the Command chords, so the test takes Android's way.
                    LocalShortcutPlatform provides ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false),
                ) {
                    Box(Modifier.requiredWidth(900.dp).testTag(HOST).focusable().timelineKeyHandling({ timeline }, timelineCallbacks)) {
                        TrackSettingsInlineContent(
                            state = TrackSettingsUiState(trackId = track.id, name = track.name, rack = shown.value),
                            callbacks = TrackSettingsCallbacks.None.copy(rack = answering),
                            onCollapse = {},
                        )
                    }
                }
            }
        }
        waitForIdle()
    }

    /**
     * The keys a focused handle may be given never move the playhead or the project: the arrows, also those of a
     * direction the handle lacks, the pages and Home stay inside the plot. The root itself answers them, which shows the
     * map is listening.
     */
    @Test
    fun inTheInlineRowAFocusedHandlesKeysDoNotReachTheTimelinesMap() = runComposeUiTest {
        setInlineRow(open(RackFixtures.effect(0, EffectType.Compressor), RackFixtures.effect(1, EffectType.ParametricEq, selectedBand = 2)))
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        onNodeWithTag(HOST).requestFocus()
        press(HOST, Key.DirectionRight)
        press(HOST, Key.MoveHome)
        assertEquals(listOf("seek(8.5)", "skipToStart"), calls, "the Timeline's map does not answer its own root")
        calls.clear()
        val keys = listOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.PageUp, Key.PageDown, Key.MoveHome)
        // Ratio moves up and down only, Threshold sideways only, a node both ways.
        for (handle in listOf(EffectsTestTags.handle(0, CompressorPlot.RATIO), EffectsTestTags.handle(0, CompressorPlot.THRESHOLD), EffectsTestTags.handle(1, EqPlot.nodeId(2)))) {
            onNodeWithTag(handle).requestFocus()
            for (key in keys) {
                press(handle, key)
                assertEquals(emptyList(), calls, "$key on the focused $handle reached the Timeline's map")
                onNodeWithTag(handle).assertIsFocused()
            }
        }
        // A knob answers the same seven keys.
        val knob = EffectsTestTags.knob(0, "attack")
        onNodeWithTag(knob).requestFocus()
        for (key in keys) press(knob, key)
        assertEquals(emptyList(), calls, "a key on a focused knob reached the Timeline's map")
        assertTrue(count("adjust(e0)") > 0 && count("adjust(e1)") > 0, "the keys moved nothing: ${recorder.calls}")
    }

    /** Spec FR-015: undo, redo and play work wherever a rack is edited, so the keys a handle does not answer stay the Timeline's. */
    @Test
    fun inTheInlineRowTheTimelinesUndoRedoAndPlayWorkFromAFocusedHandle() = runComposeUiTest {
        setInlineRow(open(RackFixtures.effect(0, EffectType.Compressor)))
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        val handle = EffectsTestTags.handle(0, CompressorPlot.THRESHOLD)
        onNodeWithTag(handle).requestFocus()
        press(handle, Key.Z, ctrl = true)
        press(handle, Key.Y, ctrl = true)
        press(handle, Key.Spacebar)
        assertEquals(listOf("undo", "redo", "playPause"), calls)
        assertEquals(emptyList(), recorder.calls, "a key that is the Timeline's changed the effect")
        onNodeWithTag(handle).assertIsFocused()
    }

    /** Spec FR-065, FR-057: the sheet lists "Open effects" with its key under Timeline, and the knob's and the handle's seven keys under Effects, after the mixer's. */
    @Test
    fun theShortcutSheetListsOpenEffectsUnderTimelineAndTheKnobAndHandleKeysUnderEffects() = runComposeUiTest {
        setContent { TembraTheme { ShortcutSheet(onDismiss = {}) } }
        val underTimeline = hasAnyAncestor(hasTestTag(shortcutGroupTag(ShortcutScope.Timeline)))
        val underEffects = hasAnyAncestor(hasTestTag(shortcutGroupTag(ShortcutScope.Effects)))
        onNodeWithTag(SHORTCUT_LIST_TAG).performScrollToIndex(ShortcutScope.Timeline.ordinal)
        onNode(hasText("Open effects") and underTimeline, useUnmergedTree = true).assertExists()
        onNode(hasText("E") and underTimeline, useUnmergedTree = true).assertExists()
        assertEquals(ShortcutScope.Mixer.ordinal + 1, ShortcutScope.Effects.ordinal, "the effects' keys follow the mixer's")
        onNodeWithTag(SHORTCUT_LIST_TAG).performScrollToIndex(ShortcutScope.Effects.ordinal)
        onNode(hasText("Effects") and underEffects, useUnmergedTree = true).assertExists()
        val lines = listOf(
            ShortcutCopy.effectStepUp, ShortcutCopy.effectStepDown, ShortcutCopy.effectStepLeft, ShortcutCopy.effectStepRight,
            ShortcutCopy.effectPageUp, ShortcutCopy.effectPageDown, ShortcutCopy.effectHome,
        )
        for (line in lines) onNode(hasText(line) and underEffects, useUnmergedTree = true).assertExists()
        for (cap in listOf("↑", "↓", "←", "→", "Home")) onNode(hasText(cap) and underEffects, useUnmergedTree = true).assertExists()
        assertTrue(lines.all { "knob" in it && ("handle" in it) }, "a line does not say which control it is for: $lines")
    }

    private companion object {
        const val HOST = "test.host"
        const val SETTINGS = "trackSettings."

        /** A tablet's section: several cards open in one column. */
        val SEVERAL_OPEN = RackLayout.from(600.dp, 800.dp)
        val TWO_COLUMNS = RackLayout.from(840.dp, 800.dp)
    }
}
