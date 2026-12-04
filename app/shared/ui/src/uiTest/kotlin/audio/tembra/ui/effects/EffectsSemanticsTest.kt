package audio.tembra.ui.effects

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.plot.CompressorPlot
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.project.TrackId
import audio.tembra.ui.designsystem.FocusMemory
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.designsystem.focusRestoringRoot
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.tracksettings.TrackSettingsCallbacks
import audio.tembra.ui.tracksettings.TrackSettingsInlineContent
import audio.tembra.ui.tracksettings.TrackSettingsUiState
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A rack for a screen reader (feature 013, contracts/effects-ui.md "Semantics and anchors"; T142; spec FR-066, User
 * Story 9 scenario 6, SC-011): every knob and handle is an adjustable control that names whose rack it is in, its
 * effect and what it sets, and says its value in words; an equaliser's node gives its frequency as its progress and its
 * gain through two named actions; every plot describes its settings; the switches are switches named by what they
 * switch; the gain-reduction meter says its value from the mirror of the readings; a card's header is a heading that
 * says whether its card is open; and every focus stop of a rack has an identity of its own within Timeline.
 *
 * The section and the inline row are driven as plain content with controlled state. What a reader makes of the words
 * ("3.2 kHz" as "3.2 kilohertz", "+4.2 dB" as "plus 4.2 decibels") is TalkBack's and VoiceOver's and is heard on a
 * device (T147).
 */
@OptIn(ExperimentalTestApi::class)
class EffectsSemanticsTest {

    private val recorder = RackRecorder()
    private val shown = mutableStateOf(RackFixtures.rackOf())
    private val memory = FocusMemory()
    private var manager: InputModeManager? = null

    /** The section [width] wide in a layout that lets every card be open, under a root that remembers the focused identity as Timeline's does. */
    private fun ComposeUiTest.setSection(rack: RackUi, telemetry: EffectTelemetry = RackFixtures.NoTelemetry, width: Dp = WIDTH) {
        shown.value = rack
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                    manager = LocalInputModeManager.current
                    Column(Modifier.requiredWidth(width).testTag(HOST).focusRestoringRoot(memory).focusable()) {
                        EffectRackSection(rack = shown.value, callbacks = recorder.callbacks, telemetry = telemetry, spectrum = RackFixtures.NoSpectrum, layout = SEVERAL_OPEN, showHistory = true)
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun state(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    private val adjustable = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)

    private val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    /** An equaliser whose third band is the scenario's: a bell at 3.2 kHz, 4.2 dB up, and the selected one. */
    private val presence = EqSettings.Default.withBand(2) { it.copy(frequencyHz = 3200f, gainDb = 4.2f) }

    private fun open(vararg effects: EffectUi, target: RackTarget = RackFixtures.Track): RackUi = RackFixtures.rack(effects.map { it.copy(open = true) }, target = target)

    @Test
    fun aKnobNamesItsRackItsEffectAndItsSettingAndSaysItsValueInWords() = runComposeUiTest {
        setSection(
            open(
                RackFixtures.effect(0, EffectType.ParametricEq, settings = presence, selectedBand = 2),
                RackFixtures.effect(1, EffectType.Compressor),
                RackFixtures.effect(2, EffectType.Distortion),
            ),
        )
        onNodeWithTag(EffectsTestTags.knob(0, "frequency")).assertContentDescriptionEquals("Track 1, Parametric EQ, band 3, Frequency").assert(state("3.2 kHz")).assert(adjustable)
        onNodeWithTag(EffectsTestTags.knob(0, "gain")).assertContentDescriptionEquals("Track 1, Parametric EQ, band 3, Gain").assert(state("+4.2 dB")).assert(adjustable)
        onNodeWithTag(EffectsTestTags.knob(0, "width")).assertContentDescriptionEquals("Track 1, Parametric EQ, band 3, Width").assert(state("1")).assert(adjustable)
        onNodeWithTag(EffectsTestTags.knob(1, "threshold")).assertContentDescriptionEquals("Track 1, Compressor, Threshold").assert(state("−18 dB"))
        onNodeWithTag(EffectsTestTags.knob(1, "ratio")).assertContentDescriptionEquals("Track 1, Compressor, Ratio").assert(state("4 to 1"))
        onNodeWithTag(EffectsTestTags.knob(1, "attack")).assertContentDescriptionEquals("Track 1, Compressor, Attack").assert(state("10 ms"))
        onNodeWithTag(EffectsTestTags.knob(1, "makeup")).assertContentDescriptionEquals("Track 1, Compressor, Make-up").assert(state("0 dB"))
        onNodeWithTag(EffectsTestTags.knob(2, "drive")).assertContentDescriptionEquals("Track 1, Distortion, Drive").assert(state("35 %"))
        onNodeWithTag(EffectsTestTags.knob(2, "tone")).assertContentDescriptionEquals("Track 1, Distortion, Tone").assert(state("8 kHz"))
        // The reader's adjust gesture is a set of the progress: one settled change of that setting.
        onNodeWithTag(EffectsTestTags.knob(1, "ratio")).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(1f) }
        assertEquals(listOf("adjust(e1)", "settled"), recorder.calls)
        assertEquals(CompressorSettings.Ratio.range.endInclusive, (recorder.adjusted.single().second as CompressorSettings).ratio)
    }

    @Test
    fun onTheMastersRackEveryControlStartsWithMaster() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.Reverb), RackFixtures.effect(1, EffectType.Compressor), target = RackTarget.Master))
        onNodeWithTag(EffectsTestTags.knob(0, "decay")).assertContentDescriptionEquals("Master, Reverb, Decay").assert(state("1.8 s"))
        onNodeWithTag(EffectsTestTags.handle(0, "preDelay")).assertContentDescriptionEquals("Master, Reverb, Pre-delay").assert(state("20 ms"))
        onNodeWithTag(EffectsTestTags.handle(1, CompressorPlot.THRESHOLD)).assertContentDescriptionEquals("Master, Compressor, Threshold").assert(state("−18 dB")).assert(adjustable)
        onNodeWithTag(EffectsTestTags.handle(1, CompressorPlot.RATIO)).assertContentDescriptionEquals("Master, Compressor, Ratio").assert(state("4 to 1")).assert(adjustable)
    }

    /** User Story 9 scenario 6: "Track 1, Parametric EQ, band 3, 3.2 kilohertz, plus 4.2 decibels", changed step by step. */
    @Test
    fun anEqualisersNodeIsItsBandWithItsFrequencyAsProgressAndItsGainAsTwoActions() = runComposeUiTest {
        setSection(open(RackFixtures.effect(0, EffectType.ParametricEq, settings = presence.withBand(0) { it.copy(type = EqBandType.LowCut) }, selectedBand = 2)))
        val node = onNodeWithTag(EffectsTestTags.handle(0, EqPlot.nodeId(2)))
        node.assertContentDescriptionEquals("Track 1, Parametric EQ, band 3").assert(state("3.2 kHz, +4.2 dB")).assert(adjustable)
        val semantics = node.fetchSemanticsNode()
        val progress = semantics.config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(0f..1f, progress.range)
        assertTrue(abs(progress.current - EqSettings.frequency(2).travelOf(3200f)) < 0.005f, "the node's progress ${progress.current} is not its frequency's place across the plot")
        val actions = semantics.config[SemanticsActions.CustomActions]
        assertEquals(listOf("Raise gain", "Lower gain"), actions.map { it.label })
        runOnUiThread { actions[0].action() }
        waitForIdle()
        assertTrue(abs((recorder.adjusted.last().second as EqSettings).bands[2].gainDb - 4.7f) < 0.01f, "\"Raise gain\" is one step of half a decibel")
        runOnUiThread { actions[1].action() }
        waitForIdle()
        // The plot builds on what it last asked for: a step down from the step up is where the node stood.
        assertTrue(abs((recorder.adjusted.last().second as EqSettings).bands[2].gainDb - 4.2f) < 0.01f, "\"Lower gain\" is one step of half a decibel")
        assertEquals(listOf("adjust(e0)", "stepSettled", "adjust(e0)", "stepSettled"), recorder.calls, "each action is one step of its own run")
        // A cut has a slope where the others have a gain: it says so and offers nothing to raise.
        onNodeWithTag(EffectsTestTags.handle(0, EqPlot.nodeId(0)))
            .assertContentDescriptionEquals("Track 1, Parametric EQ, band 1")
            .assert(state("100 Hz, 12 dB per octave"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
    }

    /** Spec FR-066 with gap (b) of the cards' and the plots' work: one node carries `effects.plot.<i>`, and it is the plot. */
    @Test
    fun everyPlotDescribesItsSettingsInWordsOnTheOneNodeThatCarriesItsTag() = runComposeUiTest {
        setSection(open(*EffectType.entries.mapIndexed { place, type -> RackFixtures.effect(place, type) }.toTypedArray()))
        val words = listOf(
            "Distortion: Tube, drive 35 %, mix 100 %",
            "Parametric EQ: band 1 low shelf 100 Hz 0 dB, band 2 bell 400 Hz 0 dB, band 3 bell 2.5 kHz 0 dB, band 4 high shelf 8 kHz 0 dB",
            "Compressor: threshold −18 dB, ratio 4 to 1, knee 6 dB",
            "Reverb: decay 1.8 s, pre-delay 20 ms, damping 40 %, mix 25 %",
            "Delay: time 1/4, feedback 35 %, mix 30 %",
        )
        assertEquals(EffectType.entries.size, words.size)
        words.forEachIndexed { place, description ->
            onAllNodesWithTag(EffectsTestTags.plot(place)).assertCountEquals(1)
            onNodeWithTag(EffectsTestTags.plot(place)).assertContentDescriptionEquals(description).assert(hasAnyAncestor(hasTestTag(EffectsTestTags.card(place))))
        }
        // The description follows the settings.
        shown.value = open(RackFixtures.effect(0, EffectType.Compressor, settings = CompressorSettings(thresholdDb = -20f, ratio = 2.5f, kneeDb = 12f, makeupDb = 2f)))
        waitForIdle()
        onNodeWithTag(EffectsTestTags.plot(0)).assertContentDescriptionEquals("Compressor: threshold −20 dB, ratio 2.5 to 1, knee 12 dB, make-up 2 dB")
    }

    /**
     * The switches are activated as a screen reader activates them, through their own action, wherever they stand: this
     * class's section is a tablet's, 600 dp wide and two open cards tall, and reaches past a phone's window on three
     * sides (on the Redmi Note 5 a tap meant for the rack's switch landed on the first card, 2026-11-24). What a finger
     * finds under it on a phone is `EffectsNarrowWindowTest`'s.
     */
    @Test
    fun theSwitchesAreSwitchesNamedByWhatTheySwitchAndSayTheirState() = runComposeUiTest {
        setSection(
            open(
                RackFixtures.effect(0, EffectType.ParametricEq, settings = EqSettings.Default.withBand(1) { it.copy(on = false) }),
                RackFixtures.effect(1, EffectType.Reverb, on = false),
            ),
        )
        onNodeWithTag(EffectsTestTags.RACK_ON).assert(isSwitch).assertContentDescriptionEquals("All effects").assertIsOn()
        onNodeWithTag(EffectsTestTags.cardOn(0)).assert(isSwitch).assertContentDescriptionEquals("Parametric EQ").assertIsOn()
        onNodeWithTag(EffectsTestTags.cardOn(1)).assert(isSwitch).assertContentDescriptionEquals("Reverb").assertIsOff()
        onNodeWithTag(EffectsTestTags.bandOn(0, 0)).assert(isSwitch).assertContentDescriptionEquals("band 1").assertIsOn()
        onNodeWithTag(EffectsTestTags.bandOn(0, 1)).assert(isSwitch).assertContentDescriptionEquals("band 2").assertIsOff()
        onNodeWithTag(EffectsTestTags.RACK_ON).performSemanticsAction(SemanticsActions.OnClick)
        onNodeWithTag(EffectsTestTags.cardOn(1)).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("rackOn(false)", "effectOn(e1,true)"), recorder.calls)
        // The rack switched off: its own switch says so, and every effect's keeps its own state.
        shown.value = shown.value.copy(on = false)
        waitForIdle()
        onNodeWithTag(EffectsTestTags.RACK_ON).assertIsOff()
        onNodeWithTag(EffectsTestTags.cardOn(0)).assertIsOn()
    }

    /** Spec FR-030, FR-066: the meter gives its value on request, as the mirror of the engine's readings has it. */
    @Test
    fun theMeterSaysItsReductionFromTheMirror() = runComposeUiTest {
        var reductionDb = -4.5f
        val readings = ScriptedEffectTelemetry.sounding(slot = 0, reductionDb = { reductionDb }, inputDb = { -12f })
        // The readings run every frame: the clock is the test's.
        mainClock.autoAdvance = false
        setSection(open(RackFixtures.effect(0, EffectType.Compressor).copy(watchSlot = 0)), telemetry = readings)
        mainClock.advanceTimeBy(MIRROR_MILLIS)
        onNodeWithTag(EffectsTestTags.reduction(0)).assertContentDescriptionEquals("Gain reduction").assert(state("−4.5 dB"))
        reductionDb = -9f
        mainClock.advanceTimeBy(MIRROR_MILLIS)
        onNodeWithTag(EffectsTestTags.reduction(0)).assert(state("−9 dB"))
        // A card that reads nothing rests at 0 dB.
        shown.value = open(RackFixtures.effect(0, EffectType.Compressor))
        mainClock.advanceTimeBy(MIRROR_MILLIS)
        onNodeWithTag(EffectsTestTags.reduction(0)).assert(state("0 dB"))
    }

    @Test
    fun aCardsHeaderIsAHeadingThatSaysWhetherItsCardIsOpen() = runComposeUiTest {
        setSection(
            RackFixtures.rack(
                listOf(
                    RackFixtures.effect(0, EffectType.Delay, open = true),
                    RackFixtures.effect(1, EffectType.Compressor, open = false),
                    RackFixtures.effect(2, type = null, open = false),
                ),
            ),
        )
        onNode(hasText(EffectsCopy.effects) and isHeading()).assertExists()
        onNodeWithTag(EffectsTestTags.cardHeader(0)).assert(isHeading()).assert(hasText("Delay")).assert(hasText("Default"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse)).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Expand))
        onNodeWithTag(EffectsTestTags.cardHeader(1)).assert(isHeading()).assert(hasText("Compressor"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Collapse))
        onNodeWithTag(EffectsTestTags.cardHeader(2)).assert(isHeading()).assert(hasText("Unavailable effect"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Expand)).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Collapse))
        onNodeWithTag(EffectsTestTags.cardHeader(1)).performSemanticsAction(SemanticsActions.Expand)
        onNodeWithTag(EffectsTestTags.cardHeader(0)).performSemanticsAction(SemanticsActions.Collapse)
        assertEquals(listOf("toggle(e1)", "toggle(e0)"), recorder.calls)
        // The menu's button names its effect; the card's two controls stay their own nodes under the heading.
        onNodeWithTag(EffectsTestTags.cardMenu(0)).assertContentDescriptionEquals("Delay menu")
        onNodeWithTag(EffectsTestTags.cardMenu(2)).assertContentDescriptionEquals("Unavailable effect menu")
    }

    /**
     * Contracts/effects-ui.md "Semantics and anchors": the focus identities are the tags, unique within Timeline. The
     * inline row as Timeline's track list shows it, with one card of every effect and a second equaliser, all open:
     * no two focus stops share a tag, every stop of the rack carries one of the effects' own, and, on a lane with a
     * keyboard, the root remembers each stop by that tag.
     */
    @Test
    fun everyFocusStopOfARackHasAnIdentityOfItsOwnWithinTimeline() = runComposeUiTest {
        val types = EffectType.entries + EffectType.ParametricEq
        val rack = open(*types.mapIndexed { place, type -> RackFixtures.effect(place, type, selectedBand = if (type == EffectType.ParametricEq) 0 else null) }.toTypedArray())
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                    manager = LocalInputModeManager.current
                    Box(Modifier.requiredWidth(INLINE_WIDTH).testTag(HOST).focusRestoringRoot(memory).focusable()) {
                        TrackSettingsInlineContent(
                            state = TrackSettingsUiState(trackId = TrackId("t1"), name = RackFixtures.OWNER, rack = rack),
                            callbacks = TrackSettingsCallbacks.None.copy(rack = recorder.callbacks),
                            onCollapse = {},
                        )
                    }
                }
            }
        }
        waitForIdle()
        val stops = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused) and hasAnyAncestor(hasTestTag(HOST))).fetchSemanticsNodes()
        val tags = stops.mapNotNull { it.tag() }
        assertEquals(tags.distinct().size, tags.size, "two focus stops share a tag: ${tags.groupBy { it }.filterValues { it.size > 1 }.keys}")
        val ofTheRack = stops.filter { stop -> stop.tag()?.startsWith(EFFECTS) == true || stop.ancestors().any { it.tag()?.startsWith(EFFECTS) == true } }
        val anonymous = ofTheRack.filter { it.tag()?.startsWith(EFFECTS) != true }
        assertTrue(anonymous.isEmpty(), "focus stops of the rack without a tag of the effects' own: ${anonymous.map { it.config }}")
        val rackTags = ofTheRack.mapNotNull { it.tag() }
        // What the stops are: the rack's switch, per card its header, switch and menu, its handles, chips and knobs, an
        // equaliser's rows and their switches, and "Add effect".
        for (expected in listOf(
            EffectsTestTags.RACK_ON, EffectsTestTags.ADD,
            EffectsTestTags.cardHeader(0), EffectsTestTags.cardOn(0), EffectsTestTags.cardMenu(0),
            EffectsTestTags.handle(0, "drive"), EffectsTestTags.chip(0, "tape"), EffectsTestTags.knob(0, "output"),
            EffectsTestTags.handle(1, EqPlot.nodeId(3)), EffectsTestTags.band(1, 3), EffectsTestTags.bandOn(1, 3), EffectsTestTags.chip(1, "notch"), EffectsTestTags.knob(1, "gain"),
            EffectsTestTags.handle(4, "feedback"), EffectsTestTags.chip(4, "sync"), EffectsTestTags.knob(4, "time"),
            EffectsTestTags.handle(5, EqPlot.nodeId(3)), EffectsTestTags.band(5, 3), EffectsTestTags.knob(5, "gain"),
        )) {
            assertTrue(expected in rackTags, "$expected is no focus stop of the rack: $rackTags")
        }
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        for (tag in rackTags) {
            onNodeWithTag(tag).requestFocus()
            runOnIdle { assertEquals(tag, memory.focusedId, "the root remembers the stop $tag by another identity") }
        }
    }

    private fun SemanticsNode.tag(): String? = config.getOrNull(SemanticsProperties.TestTag)

    private fun SemanticsNode.ancestors(): Sequence<SemanticsNode> = generateSequence(parent) { it.parent }

    private companion object {
        const val HOST = "test.host"
        const val EFFECTS = "effects."

        /** A tablet's section: wide enough for several open cards in one column. */
        val WIDTH = 600.dp
        val SEVERAL_OPEN = RackLayout.from(600.dp, 800.dp)

        /** Timeline's content beside the navigation in an expanded window: two columns of cards. */
        val INLINE_WIDTH = 900.dp

        /** Longer than the mirror's tenth of a second and the meter's smoothing together. */
        const val MIRROR_MILLIS = 600L
    }
}
