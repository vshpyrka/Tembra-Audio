package audio.tembra.ui.effects

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.designsystem.averageColor
import audio.tembra.ui.designsystem.luminance
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * A rack's section (feature 013, contracts/effects-ui.md "EffectRackSection"; T080; spec FR-003, FR-008, FR-011,
 * FR-016 to FR-019, FR-021, FR-024, FR-026, FR-028, FR-031, FR-034): the header, the cards in the rack's order and
 * "Add effect" with its picker; every effect's knobs and chips and what each reports. The section is the plain content
 * composable both hosts drive: here it is given controlled state and a recording [RackCallbacks].
 */
@OptIn(ExperimentalTestApi::class)
class EffectRackSectionTest {

    private val recorder = RackRecorder()
    private val shown = mutableStateOf(RackFixtures.rackOf())
    private val scroll = ScrollState(0)

    /** The section [width] wide; inside a scrolling viewport [viewport] tall when one is given, as its hosts place it. */
    private fun ComposeUiTest.setSection(
        rack: RackUi,
        width: Dp = SECTION_WIDTH,
        viewport: Dp? = null,
        showHistory: Boolean = false,
        layout: RackLayout = PHONE,
        callbacks: RackCallbacks = recorder.callbacks,
    ) {
        shown.value = rack
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(standardEasing = LinearEasing, reduceMotion = true)) {
                    val host = if (viewport == null) Modifier.width(width) else Modifier.width(width).height(viewport).testTag(VIEWPORT).verticalScroll(scroll)
                    Column(host) {
                        EffectRackSection(
                            rack = shown.value,
                            callbacks = callbacks,
                            telemetry = RackFixtures.NoTelemetry,
                            layout = layout,
                            showHistory = showHistory,
                        )
                    }
                }
            }
        }
    }

    /** The tags of the knobs of card [index] as they read on screen: top to bottom, then left to right. */
    private fun ComposeUiTest.knobsInReadingOrder(index: Int, settings: List<String>): List<String> =
        settings.map { it to onNodeWithTag(EffectsTestTags.knob(index, it)).getUnclippedBoundsInRoot() }
            .sortedWith(compareBy({ it.second.top.value }, { it.second.left.value }))
            .map { it.first }

    private fun assertNear(expected: Float, actual: Float, what: String, tolerance: Float = 0.01f) {
        assertTrue(abs(expected - actual) <= tolerance, "$what: $actual is not $expected")
    }

    @Test
    fun anEmptyRackShowsItsSentenceAndAddEffect() = runComposeUiTest {
        setSection(RackFixtures.rackOf())
        onNodeWithTag(EffectsTestTags.SECTION).assertExists()
        onNodeWithText(EffectsCopy.effects).assert(isHeading())
        onNodeWithText(EffectsCopy.emptyTrackRack).assertExists()
        onNodeWithTag(EffectsTestTags.ADD)
            .assertIsEnabled()
            .assert(hasText(EffectsCopy.addEffect))
            .assertHeightIsAtLeast(44.dp)
            .assertWidthIsEqualTo(SECTION_WIDTH)
        onNodeWithTag(EffectsTestTags.card(0)).assertDoesNotExist()
        // The master's rack invites with its own sentence.
        shown.value = RackFixtures.rack(emptyList(), target = RackTarget.Master)
        waitForIdle()
        onNodeWithText(EffectsCopy.emptyMasterRack).assertExists()
        onNodeWithText(EffectsCopy.emptyTrackRack).assertDoesNotExist()
    }

    @Test
    fun thePickerListsTheFiveTypesWithTheirLinesAndAddsTheChosenOne() = runComposeUiTest {
        setSection(RackFixtures.rackOf())
        onNodeWithTag(EffectsTestTags.picker("distortion")).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.ADD).performClick()
        val rows = listOf(
            EffectType.Distortion to (EffectsCopy.distortion to EffectsCopy.distortionLine),
            EffectType.ParametricEq to (EffectsCopy.parametricEq to EffectsCopy.parametricEqLine),
            EffectType.Compressor to (EffectsCopy.compressor to EffectsCopy.compressorLine),
            EffectType.Reverb to (EffectsCopy.reverb to EffectsCopy.reverbLine),
            EffectType.Delay to (EffectsCopy.delay to EffectsCopy.delayLine),
        )
        for ((type, words) in rows) {
            onNodeWithTag(EffectsTestTags.picker(type.wire))
                .assert(hasText(words.first))
                .assert(hasText(words.second))
                .assertHeightIsAtLeast(44.dp)
        }
        // The picker's order is the types' own (spec FR-011).
        val tops = rows.map { onNodeWithTag(EffectsTestTags.picker(it.first.wire)).getUnclippedBoundsInRoot().top.value }
        assertEquals(tops.sorted(), tops, "the picker's rows are not in the types' order")
        onNodeWithTag(EffectsTestTags.picker("reverb")).performClick()
        waitForIdle()
        assertEquals(listOf("add(reverb)"), recorder.calls)
        onNodeWithTag(EffectsTestTags.picker("reverb")).assertDoesNotExist()
    }

    /** Spec FR-011: the chosen effect's card is open and in view, whatever the screen had scrolled to. */
    @Test
    fun addingOpensTheCardAndBringsItIntoView() = runComposeUiTest {
        val adding = recorder.callbacks.copy(
            onAdd = { type ->
                recorder.callbacks.onAdd(type)
                // What the rack's owner does: the effect at the end of the rack, its card open.
                shown.value = RackFixtures.rack(shown.value.effects + RackFixtures.effect(shown.value.effects.size, type, open = true))
            },
        )
        setSection(RackFixtures.rackOf(EffectType.Distortion, EffectType.ParametricEq, EffectType.Compressor, open = null), viewport = 420.dp, callbacks = adding)
        assertEquals(0, scroll.value)
        onNodeWithTag(EffectsTestTags.ADD).performClick()
        onNodeWithTag(EffectsTestTags.picker("reverb")).performClick()
        waitForIdle()
        assertEquals(listOf("add(reverb)"), recorder.calls)
        onNodeWithTag(EffectsTestTags.knob(3, "decay")).assertExists()
        assertTrue(scroll.value > 0, "the screen did not scroll to the added card")
        val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
        val card = onNodeWithTag(EffectsTestTags.card(3)).getUnclippedBoundsInRoot()
        assertTrue(
            card.top >= viewport.top - 0.5.dp && card.bottom <= viewport.bottom + 0.5.dp,
            "the added card (${card.top} to ${card.bottom}) is not inside the viewport (${viewport.top} to ${viewport.bottom})",
        )
    }

    /** A card that was in the rack when the section appeared is not brought into view: only what the user adds here. */
    @Test
    fun aRackThatArrivesAfterTheSectionDoesNotScrollTheScreen() = runComposeUiTest {
        setSection(RackFixtures.rackOf(), viewport = 300.dp)
        shown.value = RackFixtures.rackOf(EffectType.Distortion, EffectType.ParametricEq, EffectType.Compressor, EffectType.Reverb, open = 3)
        waitForIdle()
        onNodeWithTag(EffectsTestTags.card(3)).assertExists()
        assertEquals(0, scroll.value, "the rack's arrival scrolled the screen")
    }

    /** Spec FR-017: in a window narrower than 600 dp the state keeps one card open; the others are one row each. */
    @Test
    fun at360DpOneCardIsOpenAndTheOthersAreRows() = runComposeUiTest {
        setSection(RackFixtures.rackOf(EffectType.Distortion, EffectType.ParametricEq, EffectType.Reverb, open = 0))
        onNodeWithTag(EffectsTestTags.knob(0, "drive")).assertExists()
        onNodeWithTag(EffectsTestTags.card(1)).assertHeightIsEqualTo(ROW_HEIGHT).assertWidthIsEqualTo(SECTION_WIDTH)
        onNodeWithTag(EffectsTestTags.card(2)).assertHeightIsEqualTo(ROW_HEIGHT)
        onNodeWithTag(EffectsTestTags.knob(1, "frequency")).assertDoesNotExist()
        // The cards stand in the rack's order, then "Add effect".
        val tops = (0..2).map { onNodeWithTag(EffectsTestTags.card(it)).getUnclippedBoundsInRoot().top.value }
        assertEquals(tops.sorted(), tops)
        assertTrue(onNodeWithTag(EffectsTestTags.ADD).getUnclippedBoundsInRoot().top.value > tops.last(), "\"Add effect\" is not after the last card")
        onNodeWithTag(EffectsTestTags.cardHeader(1)).performClick()
        assertEquals(listOf("toggle(e1)"), recorder.calls)
        // The state answers as `RackViewState.opened` does where one card may be open.
        shown.value = RackFixtures.rackOf(EffectType.Distortion, EffectType.ParametricEq, EffectType.Reverb, open = 1)
        waitForIdle()
        onNodeWithTag(EffectsTestTags.card(0)).assertHeightIsEqualTo(ROW_HEIGHT)
        onNodeWithTag(EffectsTestTags.knob(0, "drive")).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.knob(1, "frequency")).assertExists()
    }

    /** Spec FR-003, FR-015: Undo and Redo stand in the header on the two screens, not inline beside Timeline's toolbar. */
    @Test
    fun undoAndRedoShowWhenTheHostAsksForThem() = runComposeUiTest {
        setSection(RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.Delay, open = false)), canUndo = true, canRedo = false), showHistory = true)
        onNodeWithTag(EffectsTestTags.UNDO).assertIsEnabled().assertContentDescriptionEquals(EffectsCopy.undo).assertHeightIsAtLeast(44.dp)
        onNodeWithTag(EffectsTestTags.REDO).assertIsNotEnabled().assertContentDescriptionEquals(EffectsCopy.redo)
        onNodeWithTag(EffectsTestTags.UNDO).performClick()
        onNodeWithTag(EffectsTestTags.REDO).performClick()
        assertEquals(listOf("undo"), recorder.calls, "an unavailable Redo answered")
        shown.value = shown.value.copy(canUndo = false, canRedo = true)
        waitForIdle()
        onNodeWithTag(EffectsTestTags.REDO).performClick()
        assertEquals(listOf("undo", "redo"), recorder.calls)
    }

    @Test
    fun undoAndRedoAreAbsentInline() = runComposeUiTest {
        setSection(RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.Delay, open = false)), canUndo = true, canRedo = true))
        onNodeWithTag(EffectsTestTags.UNDO).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.REDO).assertDoesNotExist()
    }

    /** Spec FR-018, FR-021, FR-024, FR-028, FR-031, FR-034: one knob per continuous setting, in the DSP contract's order. */
    @Test
    fun everyEffectsKnobsArePresentInTheContractsOrder() = runComposeUiTest {
        setSection(RackFixtures.rackOf(EffectType.Distortion))
        val expected = mapOf(
            EffectType.Distortion to listOf("drive", "tone", "mix", "output"),
            EffectType.ParametricEq to listOf("frequency", "gain", "width"),
            EffectType.Compressor to listOf("threshold", "ratio", "attack", "release", "knee", "makeup"),
            EffectType.Reverb to listOf("decay", "preDelay", "damping", "mix"),
            EffectType.Delay to listOf("time", "feedback", "damping", "mix"),
        )
        for ((type, settings) in expected) {
            // The equaliser's second band is a bell, which uses all three of its knobs.
            shown.value = RackFixtures.rack(listOf(RackFixtures.effect(0, type, selectedBand = if (type == EffectType.ParametricEq) 1 else null)))
            waitForIdle()
            assertEquals(settings, knobsInReadingOrder(0, settings), "the knobs of ${type.wire}")
            for (setting in settings) onNodeWithTag(EffectsTestTags.knob(0, setting)).assertIsEnabled()
        }
    }

    /** Spec FR-021: the character is a choice of three chips, each an undo step by itself. */
    @Test
    fun theDistortionsCharacterIsAChoiceOfChips() = runComposeUiTest {
        setSection(RackFixtures.rackOf(EffectType.Distortion))
        onNodeWithTag(EffectsTestTags.chip(0, "tube")).assertIsSelected().assert(hasText(EffectsCopy.tube))
        onNodeWithTag(EffectsTestTags.chip(0, "tape")).assertIsNotSelected().assert(hasText(EffectsCopy.tape)).assertHeightIsAtLeast(44.dp)
        onNodeWithTag(EffectsTestTags.chip(0, "tape")).performClick()
        assertEquals(listOf("choose(e0)"), recorder.calls)
        assertEquals(DistortionSettings(character = DistortionCharacter.Tape), recorder.chosen.single().second)
    }

    /** Spec FR-024, FR-026: one row per band with its number, type, values and switch; a tap selects the band. */
    @Test
    fun theEqualisersRowsShowEveryBandAndSelectOne() = runComposeUiTest {
        val vocal = EffectPresets.of(EffectType.ParametricEq).first { it.name == "Vocal Presence" }.settings
        setSection(RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.ParametricEq, settings = vocal, selectedBand = 2))))
        onNodeWithTag(EffectsTestTags.band(0, 0)).assert(hasText("1 · Low cut · 90 Hz · 12 dB/oct")).assertIsNotSelected().assertHeightIsAtLeast(44.dp)
        onNodeWithTag(EffectsTestTags.band(0, 1)).assert(hasText("2 · Bell · 300 Hz · −2.5dB"))
        onNodeWithTag(EffectsTestTags.band(0, 2)).assert(hasText("3 · Bell · 3.5 kHz · +3.5dB")).assertIsSelected()
        onNodeWithTag(EffectsTestTags.band(0, 3)).assert(hasText("4 · High shelf · 10 kHz · +2.0dB"))
        onNodeWithTag(EffectsTestTags.bandOn(0, 3)).assertIsOn().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        onNodeWithTag(EffectsTestTags.band(0, 1)).performClick()
        assertEquals(listOf("selectBand(e0,1)"), recorder.calls)
        // A band's switch is a choice of its own and does not select the band.
        onNodeWithTag(EffectsTestTags.bandOn(0, 3)).performClick()
        assertEquals(listOf("selectBand(e0,1)", "choose(e0)"), recorder.calls)
        val switched = recorder.chosen.single().second as EqSettings
        assertEquals(false, switched.bands[3].on)
        assertEquals((vocal as EqSettings).withBand(3) { it.copy(on = false) }, switched)
    }

    /** Spec FR-026: the Frequency, Gain and Width knobs act on the selected band; one its type does not use is unavailable. */
    @Test
    fun theEqualisersKnobsActOnTheSelectedBand() = runComposeUiTest {
        val flat = EqSettings.Default
        setSection(RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.ParametricEq, selectedBand = 2))))
        onNodeWithTag(EffectsTestTags.knob(0, "frequency")).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2.5 kHz"))
            .assertContentDescriptionEquals("${RackFixtures.OWNER}, ${EffectsCopy.parametricEq}, band 3, ${EffectsCopy.frequency}")
        onNodeWithTag(EffectsTestTags.knob(0, "gain")).performSemanticsAction(SemanticsActions.SetProgress) { it(0.75f) }
        val raised = recorder.adjusted.single().second as EqSettings
        assertNear(9f, raised.bands[2].gainDb, "three quarters of the gain's travel on band 3")
        assertEquals(flat.withBand(2) { it.copy(gainDb = raised.bands[2].gainDb) }, raised, "another band changed")
        // A bell uses all three; a shelf has no width; a cut has neither gain nor width (spec FR-024).
        for (setting in listOf("frequency", "gain", "width")) onNodeWithTag(EffectsTestTags.knob(0, setting)).assertIsEnabled()
        shown.value = RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.ParametricEq, selectedBand = 0)))
        waitForIdle()
        onNodeWithTag(EffectsTestTags.knob(0, "frequency")).assertIsEnabled().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "100 Hz"))
        onNodeWithTag(EffectsTestTags.knob(0, "gain")).assertIsEnabled()
        onNodeWithTag(EffectsTestTags.knob(0, "width")).assertIsNotEnabled()
        val cut = flat.withBand(0) { it.copy(type = EqBandType.LowCut, slope = EqSlope.Db24) }
        shown.value = RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.ParametricEq, settings = cut, selectedBand = 0)))
        waitForIdle()
        onNodeWithTag(EffectsTestTags.knob(0, "frequency")).assertIsEnabled()
        onNodeWithTag(EffectsTestTags.knob(0, "gain")).assertIsNotEnabled()
        onNodeWithTag(EffectsTestTags.knob(0, "width")).assertIsNotEnabled()
    }

    /** With no band selected by the state the first band is the one the rows mark and the chips and knobs edit. */
    @Test
    fun withNoBandSelectedTheEqualiserEditsItsFirstBand() = runComposeUiTest {
        setSection(RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.ParametricEq, selectedBand = null))))
        onNodeWithTag(EffectsTestTags.band(0, 0)).assertIsSelected()
        onNodeWithTag(EffectsTestTags.chip(0, "lowShelf")).assertIsSelected()
        onNodeWithTag(EffectsTestTags.knob(0, "frequency")).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "100 Hz"))
        onNodeWithTag(EffectsTestTags.knob(0, "gain")).performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        assertNear(18f, (recorder.adjusted.single().second as EqSettings).bands[0].gainDb, "the gain of band 1")
    }

    /** Spec FR-024, FR-026: the type chips and, for a cut, the slope chips act on the selected band. */
    @Test
    fun theEqualisersChipsChooseTheSelectedBandsTypeAndSlope() = runComposeUiTest {
        val flat = EqSettings.Default
        setSection(RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.ParametricEq, selectedBand = 1))))
        val types = listOf("lowCut" to EffectsCopy.lowCut, "lowShelf" to EffectsCopy.lowShelf, "bell" to EffectsCopy.bell, "notch" to EffectsCopy.notch, "highShelf" to EffectsCopy.highShelf, "highCut" to EffectsCopy.highCut)
        for ((choice, label) in types) onNodeWithTag(EffectsTestTags.chip(0, choice)).assert(hasText(label))
        onNodeWithTag(EffectsTestTags.chip(0, "bell")).assertIsSelected()
        // A bell has no slope: the slope chips are for the two cuts.
        onNodeWithTag(EffectsTestTags.chip(0, "db12")).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.chip(0, "notch")).performClick()
        assertEquals(flat.withBand(1) { it.copy(type = EqBandType.Notch) }, recorder.chosen.single().second)
        val cut = flat.withBand(1) { it.copy(type = EqBandType.HighCut) }
        shown.value = RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.ParametricEq, settings = cut, selectedBand = 1)))
        waitForIdle()
        onNodeWithTag(EffectsTestTags.chip(0, "highCut")).assertIsSelected()
        onNodeWithTag(EffectsTestTags.chip(0, "db12")).assertIsSelected().assert(hasText(EffectsCopy.slope12))
        onNodeWithTag(EffectsTestTags.chip(0, "db24")).assertIsNotSelected().assert(hasText(EffectsCopy.slope24))
        onNodeWithTag(EffectsTestTags.chip(0, "db24")).performClick()
        assertEquals(cut.withBand(1) { it.copy(slope = EqSlope.Db24) }, recorder.chosen.last().second)
        assertEquals(listOf("choose(e0)", "choose(e0)"), recorder.calls)
    }

    /** Spec FR-034: Sync takes the nearest note value, or keeps the note's time, at the rack's own tempo and signature. */
    @Test
    fun theDelaysSyncChipSwitchesThroughWithSyncAtTheRacksTempo() = runComposeUiTest {
        val tempo = Tempo(90)
        val signature = TimeSignature.Default
        val inTime = DelaySettings()
        setSection(RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.Delay)), tempo = tempo, signature = signature))
        onNodeWithTag(EffectsTestTags.chip(0, "sync")).assertIsOn().assert(hasText(EffectsCopy.sync)).assertHeightIsAtLeast(44.dp)
        onNodeWithTag(EffectsTestTags.chip(0, "pingPong")).assertIsOff().assert(hasText(EffectsCopy.pingPong))
        onNodeWithTag(EffectsTestTags.chip(0, "sync")).performClick()
        val free = inTime.withSync(false, tempo, signature)
        assertEquals(free, recorder.chosen.single().second)
        assertNotEquals(inTime.withSync(false, Tempo.Default, signature), free, "the fixture's tempo is the default: the test proves nothing")
        // Back on from the free time: the nearest note value at that tempo.
        val slow = DelaySettings(sync = false, timeMs = 1000f)
        shown.value = RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.Delay, settings = slow)), tempo = tempo, signature = signature)
        waitForIdle()
        onNodeWithTag(EffectsTestTags.chip(0, "sync")).assertIsOff()
        onNodeWithTag(EffectsTestTags.chip(0, "sync")).performClick()
        assertEquals(slow.withSync(true, tempo, signature), recorder.chosen.last().second)
        onNodeWithTag(EffectsTestTags.chip(0, "pingPong")).performClick()
        assertEquals(slow.copy(pingPong = true), recorder.chosen.last().second)
        assertEquals(listOf("choose(e0)", "choose(e0)", "choose(e0)"), recorder.calls)
    }

    /** Spec FR-034: in time with the project the Time knob steps through the ten note values; free, it is milliseconds. */
    @Test
    fun theDelaysTimeKnobStepsThroughTheNoteValuesWhenInTime() = runComposeUiTest {
        setSection(RackFixtures.rackOf(EffectType.Delay))
        onNodeWithTag(EffectsTestTags.knob(0, "time")).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, NoteValue.Quarter.label))
        onNodeWithTag(EffectsTestTags.knob(0, "time")).requestFocus()
        onNodeWithTag(EffectsTestTags.knob(0, "time")).performKeyInput { pressKey(Key.DirectionUp) }
        assertEquals(DelaySettings(note = NoteValue.DottedQuarter), recorder.adjusted.last().second, "the next longer note value")
        onNodeWithTag(EffectsTestTags.knob(0, "time")).performKeyInput { pressKey(Key.DirectionDown) }
        assertEquals(DelaySettings(note = NoteValue.DottedEighth), recorder.adjusted.last().second, "the next shorter note value")
        assertEquals(listOf("adjust(e0)", "stepSettled", "adjust(e0)", "stepSettled"), recorder.calls)
        shown.value = RackFixtures.rack(listOf(RackFixtures.effect(0, EffectType.Delay, settings = DelaySettings(sync = false))))
        waitForIdle()
        onNodeWithTag(EffectsTestTags.knob(0, "time")).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "350 ms"))
        onNodeWithTag(EffectsTestTags.knob(0, "time")).performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        assertEquals(DelaySettings(sync = false, timeMs = 2000f), recorder.adjusted.last().second)
    }

    /** Spec FR-011: at eight effects "Add effect" is unavailable and says why. */
    @Test
    fun atEightAddEffectIsUnavailableAndSaysThatARackHoldsEight() = runComposeUiTest {
        val full = List(RackFixtures.MAX) { RackFixtures.effect(it, EffectType.entries[it % EffectType.entries.size], open = false) }
        setSection(RackFixtures.rack(full), viewport = 900.dp)
        onNodeWithTag(EffectsTestTags.card(7)).assertExists()
        onNodeWithTag(EffectsTestTags.ADD).assertIsNotEnabled().assert(hasText(EffectsCopy.rackFull)).assertHeightIsAtLeast(44.dp)
        onNodeWithText(EffectsCopy.addEffect).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.ADD).performClick()
        onNodeWithTag(EffectsTestTags.picker("distortion")).assertDoesNotExist()
        assertEquals(emptyList(), recorder.calls)
    }

    /** Spec FR-003, FR-013, FR-066 (T115): the rack's switch stands in the header, named "All effects". */
    @Test
    fun theRacksSwitchIsNamedAllEffectsAndReportsTheRack() = runComposeUiTest {
        setSection(RackFixtures.rackOf(EffectType.Distortion, open = null), showHistory = true)
        onNodeWithTag(EffectsTestTags.RACK_ON)
            .assertIsOn()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertContentDescriptionEquals(EffectsCopy.allEffects)
            .assertHeightIsAtLeast(44.dp)
        onNodeWithTag(EffectsTestTags.RACK_ON).performClick()
        assertEquals(listOf("rackOn(false)"), recorder.calls)
        // Keyboard order (spec FR-065): the rack's switch, then Undo and Redo.
        val switch = onNodeWithTag(EffectsTestTags.RACK_ON).getUnclippedBoundsInRoot()
        val undo = onNodeWithTag(EffectsTestTags.UNDO).getUnclippedBoundsInRoot()
        val redo = onNodeWithTag(EffectsTestTags.REDO).getUnclippedBoundsInRoot()
        assertTrue(switch.right <= undo.left && undo.right <= redo.left, "the header does not read switch, Undo, Redo")
    }

    /** Spec FR-013 (T114): the rack's switch dims every card, and each card's own switch still shows its own state. */
    @Test
    fun theRacksSwitchDimsEveryCardWhileEachKeepsItsOwnSwitchsState() = runComposeUiTest {
        val effects = listOf(
            RackFixtures.effect(0, EffectType.Distortion, open = false, on = true),
            RackFixtures.effect(1, EffectType.Compressor, open = false, on = false),
            RackFixtures.effect(2, EffectType.Reverb, open = false, on = true),
        )
        setSection(RackFixtures.rack(effects, on = true))
        fun brightness(card: Int): Float =
            onNodeWithTag("${EffectsTestTags.cardOn(card)}.track", useUnmergedTree = true).captureToImage().averageColor().luminance()
        val lit = listOf(brightness(0), brightness(2))
        shown.value = RackFixtures.rack(effects, on = false)
        waitForIdle()
        onNodeWithTag(EffectsTestTags.RACK_ON).assertIsOff()
        onNodeWithTag(EffectsTestTags.cardOn(0)).assertIsOn()
        onNodeWithTag(EffectsTestTags.cardOn(1)).assertIsOff()
        onNodeWithTag(EffectsTestTags.cardOn(2)).assertIsOn()
        val dimmed = listOf(brightness(0), brightness(2))
        for (card in lit.indices) assertTrue(dimmed[card] < lit[card] * 0.75f, "a card of a rack that is off reads ${dimmed[card]} against ${lit[card]}")
        // Switched on again, exactly the two that were on sound: nothing of theirs was touched.
        shown.value = RackFixtures.rack(effects, on = true)
        waitForIdle()
        assertTrue(abs(brightness(0) - lit[0]) < 0.02f, "the card did not return from its dim")
        assertEquals(emptyList(), recorder.calls)
    }

    /** Spec FR-009, US4 scenario 2 (T114): a type may stand in a rack twice, each card with its own settings. */
    @Test
    fun aSecondEqualiserIsItsOwnCard() = runComposeUiTest {
        val raised = EqSettings.Default.withBand(2) { it.copy(gainDb = 6f) }
        setSection(
            RackFixtures.rack(
                listOf(
                    RackFixtures.effect(0, EffectType.ParametricEq, open = true, settings = raised, selectedBand = 2),
                    RackFixtures.effect(1, EffectType.ParametricEq, open = false),
                ),
            ),
        )
        onNodeWithTag(EffectsTestTags.cardHeader(0)).assert(hasText(EffectsCopy.parametricEq)).assert(hasText(EffectsCopy.presetCustom))
        onNodeWithTag(EffectsTestTags.cardHeader(1)).assert(hasText(EffectsCopy.parametricEq)).assert(hasText(EffectsCopy.presetDefault))
        onNodeWithTag(EffectsTestTags.band(0, 2)).assert(hasText("3 · Bell · 2.5 kHz · +6.0dB"))
        onNodeWithTag(EffectsTestTags.band(1, 2)).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.card(1)).assertHeightIsEqualTo(ROW_HEIGHT)
        onNodeWithTag(EffectsTestTags.bandOn(0, 0)).performClick()
        onNodeWithTag(EffectsTestTags.cardHeader(1)).performClick()
        assertEquals(listOf("choose(e0)", "toggle(e1)"), recorder.calls)
        assertEquals(raised.withBand(0) { it.copy(on = false) }, recorder.chosen.single().second)
    }

    private companion object {
        /** A 360 dp window less the settings form's 16 dp margins. */
        val SECTION_WIDTH = 328.dp
        val ROW_HEIGHT = 56.dp
        val PHONE = RackLayout.from(360.dp, 800.dp)
        const val VIEWPORT = "test.viewport"
    }
}
