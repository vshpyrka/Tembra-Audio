package audio.tembra.ui.effects

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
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
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectType
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.designsystem.KnobDefaults
import audio.tembra.ui.designsystem.averageColor
import audio.tembra.ui.designsystem.luminance
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * One effect's card (feature 013, contracts/effects-ui.md "EffectCard"; T080; spec FR-013, FR-016 to FR-020, FR-045,
 * FR-066): the open form with its header, the plot's place, the chips and the knobs; the collapsed form as one 56 dp
 * row; the header toggling the form; the switch; the dim of an effect that does not sound; what a knob reports. The
 * card is driven with controlled state and a recording [RackCallbacks]; the motion token's easing is linear here, so
 * the middle of the time is the middle of the way.
 */
@OptIn(ExperimentalTestApi::class)
class EffectCardTest {

    private val recorder = RackRecorder()
    private val shown = mutableStateOf(RackFixtures.effect(0, EffectType.Distortion))
    private var slopPx = 0f
    private var pixelDensity: Density = Density(1f)

    private fun ComposeUiTest.setCard(
        effect: EffectUi,
        width: Dp = CARD_WIDTH,
        reduceMotion: Boolean = true,
        layout: RackLayout = PHONE,
    ) {
        shown.value = effect
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(standardEasing = LinearEasing, reduceMotion = reduceMotion)) {
                    slopPx = LocalViewConfiguration.current.touchSlop
                    pixelDensity = LocalDensity.current
                    Box(Modifier.width(width)) {
                        EffectCard(
                            effect = shown.value,
                            index = shown.value.index,
                            callbacks = recorder.callbacks,
                            telemetry = RackFixtures.NoTelemetry,
                            spectrum = RackFixtures.NoSpectrum,
                            layout = layout,
                            tempo = Tempo.Default,
                            signature = TimeSignature.Default,
                            owner = RackFixtures.OWNER,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun aKnobShowsItsSettingsValueOnShowAndATurnIsBuiltFromWhatIsStored() = runComposeUiTest {
        // The tone follows a curve that reads 1.4 kHz at the playhead; 8 kHz is what is stored (feature 015, FR-040).
        val stored = DistortionSettings()
        setCard(RackFixtures.effect(0, EffectType.Distortion).copy(followed = stored.copy(toneHz = 1_400f)))
        onNodeWithTag(EffectsTestTags.knob(0, "tone"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, DistortionSettings.Tone.words(1_400f)))
        onNodeWithText(DistortionSettings.Tone.format(1_400f), useUnmergedTree = true).assertExists()
        onNodeWithText(DistortionSettings.Tone.format(stored.toneHz), useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.knob(0, "drive")).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "35 %"))

        // A turn of Drive carries the stored tone: what a curve says at the playhead is not what a hand set.
        onNodeWithTag(EffectsTestTags.knob(0, "drive")).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(0.8f) }
        val sent = recorder.adjusted.single().second as DistortionSettings
        assertNear(0.8f, sent.drive, "the drive a turn asked for")
        assertEquals(stored.toneHz, sent.toneHz, "a turn of Drive carried the tone's value on show")
    }

    /** The finger's way for [share] of a knob's travel, in pixels. */
    private fun travelPx(share: Float): Float = with(pixelDensity) { (KnobDefaults.DragDistance * share).toPx() }

    private fun count(call: String): Int = recorder.calls.count { it == call }

    private fun assertNear(expected: Float, actual: Float, what: String, tolerance: Float = 0.002f) {
        assertTrue(abs(expected - actual) <= tolerance, "$what: $actual is not $expected")
    }

    @Test
    fun theOpenFormShowsTheHeaderThePlotsPlaceTheChipsAndTheKnobs() = runComposeUiTest {
        setCard(RackFixtures.effect(0, EffectType.Distortion))
        onNodeWithTag(EffectsTestTags.card(0)).assertExists()
        onNodeWithTag(EffectsTestTags.cardHeader(0))
            .assert(isHeading())
            .assert(hasText(EffectsCopy.distortion))
            .assert(hasText(EffectsCopy.presetDefault))
        onNodeWithTag(EffectsTestTags.cardOn(0))
            .assertIsOn()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertContentDescriptionEquals(EffectsCopy.distortion)
        for (choice in listOf("tube", "tape", "clip")) onNodeWithTag(EffectsTestTags.chip(0, choice)).assertExists()
        onNodeWithTag(EffectsTestTags.chip(0, "tube")).assertIsSelected()
        for (setting in listOf("drive", "tone", "mix", "output")) onNodeWithTag(EffectsTestTags.knob(0, setting)).assertExists()
        onNodeWithTag(EffectsTestTags.knob(0, "drive"))
            .assertContentDescriptionEquals("${RackFixtures.OWNER}, ${EffectsCopy.distortion}, ${EffectsCopy.drive}")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "35 %"))
        // Each knob stands over its name and its value (spec FR-018).
        onNodeWithText(EffectsCopy.drive).assertExists()
        onNodeWithText("35 %").assertExists()
        onNodeWithText("8 kHz").assertExists()
        onNodeWithText("+0.0dB").assertExists()
        // The plot's place is between the header and the controls: as wide as the card and 160 dp tall (spec FR-063).
        val header = onNodeWithTag(EffectsTestTags.cardHeader(0)).getUnclippedBoundsInRoot()
        val chips = onNodeWithTag(EffectsTestTags.chip(0, "tube")).getUnclippedBoundsInRoot()
        assertTrue(chips.top - header.bottom >= PLOT_HEIGHT, "the plot has ${chips.top - header.bottom} between the header and the chips")
    }

    @Test
    fun theCollapsedFormIsOneFiftySixDpRowForEveryEffect() = runComposeUiTest {
        setCard(RackFixtures.effect(0, EffectType.Distortion, open = false))
        for (type in EffectType.entries) {
            shown.value = RackFixtures.effect(0, type, open = false)
            waitForIdle()
            onNodeWithTag(EffectsTestTags.card(0)).assertHeightIsEqualTo(ROW_HEIGHT)
            onNodeWithTag(EffectsTestTags.cardHeader(0)).assert(hasText(RackFixtures.nameOf(type))).assert(hasText(EffectsCopy.presetDefault))
            onNodeWithTag(EffectsTestTags.cardOn(0)).assertIsOn()
        }
        // A collapsed card composes no knob and no chip.
        onNodeWithTag(EffectsTestTags.knob(0, "mix")).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.chip(0, "sync")).assertDoesNotExist()
    }

    @Test
    fun aTapOnTheHeaderOutsideItsSwitchTogglesTheCard() = runComposeUiTest {
        setCard(RackFixtures.effect(0, EffectType.Reverb))
        onNodeWithTag(EffectsTestTags.cardHeader(0)).performClick()
        assertEquals(listOf("toggle(e0)"), recorder.calls)
        onNodeWithTag(EffectsTestTags.cardOn(0)).performClick()
        assertEquals(listOf("toggle(e0)", "effectOn(e0,false)"), recorder.calls, "the switch also toggled the card")
    }

    /** Spec FR-045: collapsing and opening are animated moves; a collapsed card has left its body behind. */
    @Test
    fun theBodyClosesOverTheStandardTimeAndThenLeavesComposition() = runComposeUiTest {
        val open = RackFixtures.effect(0, EffectType.Reverb)
        setCard(open, reduceMotion = false)
        val full = onNodeWithTag(EffectsTestTags.card(0)).getUnclippedBoundsInRoot().height
        mainClock.autoAdvance = false
        shown.value = open.copy(open = false)
        mainClock.advanceTimeBy(DURATION_MILLIS / 2)
        val half = onNodeWithTag(EffectsTestTags.card(0)).getUnclippedBoundsInRoot().height
        assertTrue(half > ROW_HEIGHT + 8.dp && half < full - 8.dp, "at half time the card is $half tall, between $ROW_HEIGHT and $full")
        onNodeWithTag(EffectsTestTags.knob(0, "decay")).assertExists()
        mainClock.advanceTimeBy(DURATION_MILLIS)
        onNodeWithTag(EffectsTestTags.card(0)).assertHeightIsEqualTo(ROW_HEIGHT)
        onNodeWithTag(EffectsTestTags.knob(0, "decay")).assertDoesNotExist()
    }

    @Test
    fun underReduceMotionTheBodyClosesAtOnce() = runComposeUiTest {
        val open = RackFixtures.effect(0, EffectType.Reverb)
        setCard(open, reduceMotion = true)
        mainClock.autoAdvance = false
        shown.value = open.copy(open = false)
        repeat(2) { mainClock.advanceTimeByFrame() }
        onNodeWithTag(EffectsTestTags.card(0)).assertHeightIsEqualTo(ROW_HEIGHT)
        onNodeWithTag(EffectsTestTags.knob(0, "decay")).assertDoesNotExist()
    }

    /** Spec FR-013: an effect that does not sound is drawn dimmed, keeps its own switch's state and stays editable. */
    @Test
    fun anEffectThatDoesNotSoundIsDimmedAndStaysEditable() = runComposeUiTest {
        val sounding = RackFixtures.effect(0, EffectType.Distortion)
        setCard(sounding)
        val track = "${EffectsTestTags.cardOn(0)}.track"
        val lit = onNodeWithTag(track, useUnmergedTree = true).captureToImage().averageColor().luminance()
        // The rack is off: the effect's own switch stays on, and the card dims.
        shown.value = sounding.copy(sounds = false)
        waitForIdle()
        val dimmed = onNodeWithTag(track, useUnmergedTree = true).captureToImage().averageColor().luminance()
        assertTrue(dimmed < lit * 0.75f, "the card that does not sound reads $dimmed against $lit while it sounds")
        onNodeWithTag(EffectsTestTags.cardOn(0)).assertIsOn()
        onNodeWithTag(EffectsTestTags.knob(0, "drive")).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(0.8f) }
        assertNear(0.8f, (recorder.adjusted.single().second as DistortionSettings).drive, "the drive set on a dimmed card")
        onNodeWithTag(EffectsTestTags.chip(0, "clip")).performClick()
        assertEquals(DistortionCharacter.Clip, (recorder.chosen.single().second as DistortionSettings).character)
        // Its own switch off dims it the same way.
        shown.value = sounding.copy(on = false, sounds = false)
        waitForIdle()
        onNodeWithTag(EffectsTestTags.cardOn(0)).assertIsOff()
    }

    /** Spec FR-014, FR-018: a drag is one run of adjustments closed by one settle, and the card says while its knob is held. */
    @Test
    fun aKnobsDragAdjustsSettlesOnceAndSaysWhileItIsHeld() = runComposeUiTest {
        setCard(RackFixtures.effect(0, EffectType.Distortion))
        onNodeWithTag(EffectsTestTags.knob(0, "drive")).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slopPx + travelPx(0.2f))))
        }
        assertEquals("held(true)", recorder.calls.first(), "the card did not say its knob is held before it turned")
        assertTrue(recorder.calls.contains("adjust(e0)"), "the drag adjusted nothing: ${recorder.calls}")
        assertEquals(0, count("settled"), "the knob settled while it was held")
        assertEquals(0, count("held(false)"))
        val reached = recorder.adjusted.last()
        assertEquals(RackFixtures.id(0), reached.first)
        assertNear(0.55f, (reached.second as DistortionSettings).drive, "35 % and a fifth of the travel")
        onNodeWithTag(EffectsTestTags.knob(0, "drive")).performTouchInput { up() }
        assertEquals(1, count("settled"), "one gesture settles once: ${recorder.calls}")
        assertEquals(1, count("held(true)"))
        assertEquals(1, count("held(false)"), "the card did not say its knob was let go: ${recorder.calls}")
        assertEquals(0, count("stepSettled"))
    }

    /** Spec FR-006: a knob whose card collapses under the finger ends its gesture as a release, the value kept, and is let go. */
    @Test
    fun aKnobHeldWhileItsCardCollapsesSettlesAndIsLetGo() = runComposeUiTest {
        val open = RackFixtures.effect(0, EffectType.Distortion)
        setCard(open)
        onNodeWithTag(EffectsTestTags.knob(0, "mix")).performTouchInput {
            down(center)
            moveBy(Offset(0f, slopPx + travelPx(0.3f)))
        }
        assertNear(0.7f, (recorder.adjusted.last().second as DistortionSettings).mix, "Mix turned down by three tenths")
        assertEquals(0, count("settled"))
        val adjustments = count("adjust(e0)")
        shown.value = open.copy(open = false)
        waitForIdle()
        onNodeWithTag(EffectsTestTags.knob(0, "mix")).assertDoesNotExist()
        assertEquals(1, count("settled"), "the knob that left under the finger did not end its gesture: ${recorder.calls}")
        assertEquals(1, count("held(false)"), "the card did not say its knob was let go: ${recorder.calls}")
        assertEquals(adjustments, count("adjust(e0)"), "leaving changed the value")
    }

    /** Spec FR-014, FR-019: a key step is 1 %, one semitone or 0.5 dB, a page 6 dB, and a run of steps closes by the rack's own clock. */
    @Test
    fun aKnobsKeyStepsAreTheSettingsOwnAndEndWithTheRacksStepSettle() = runComposeUiTest {
        setCard(RackFixtures.effect(0, EffectType.Distortion))
        onNodeWithTag(EffectsTestTags.knob(0, "drive")).requestFocus()
        onNodeWithTag(EffectsTestTags.knob(0, "drive")).performKeyInput { pressKey(Key.DirectionUp) }
        assertNear(0.36f, (recorder.adjusted.last().second as DistortionSettings).drive, "one per cent up from 35 %")
        onNodeWithTag(EffectsTestTags.knob(0, "tone")).requestFocus()
        onNodeWithTag(EffectsTestTags.knob(0, "tone")).performKeyInput { pressKey(Key.DirectionUp) }
        val semitone = 8000f * 2f.pow(1f / 12f)
        assertNear(semitone, (recorder.adjusted.last().second as DistortionSettings).toneHz, "one semitone up from 8 kHz", tolerance = 2f)
        onNodeWithTag(EffectsTestTags.knob(0, "output")).requestFocus()
        onNodeWithTag(EffectsTestTags.knob(0, "output")).performKeyInput { pressKey(Key.DirectionDown) }
        assertNear(-0.5f, (recorder.adjusted.last().second as DistortionSettings).outputDb, "half a decibel down from 0 dB", tolerance = 0.01f)
        onNodeWithTag(EffectsTestTags.knob(0, "output")).performKeyInput { pressKey(Key.PageUp) }
        assertNear(6f, (recorder.adjusted.last().second as DistortionSettings).outputDb, "a page up from 0 dB", tolerance = 0.01f)
        assertEquals(4, count("adjust(e0)"))
        assertEquals(4, count("stepSettled"), "every key step ends with the rack's step settle: ${recorder.calls}")
        assertEquals(0, count("settled"), "a key step closed the undo step at once")
        assertEquals(0, count("held(true)"), "a key step is not a held knob")
    }

    @Test
    fun aKnobsHomeIsTheSettingsDefault() = runComposeUiTest {
        setCard(RackFixtures.effect(0, EffectType.Compressor, settings = CompressorSettings(thresholdDb = -40f, ratio = 12f)))
        onNodeWithTag(EffectsTestTags.knob(0, "threshold")).requestFocus()
        onNodeWithTag(EffectsTestTags.knob(0, "threshold")).performKeyInput { pressKey(Key.MoveHome) }
        assertNear(-18f, (recorder.adjusted.last().second as CompressorSettings).thresholdDb, "Home on Threshold", tolerance = 0.01f)
        onNodeWithTag(EffectsTestTags.knob(0, "ratio")).requestFocus()
        onNodeWithTag(EffectsTestTags.knob(0, "ratio")).performKeyInput { pressKey(Key.MoveHome) }
        assertNear(4f, (recorder.adjusted.last().second as CompressorSettings).ratio, "Home on Ratio", tolerance = 0.01f)
        // The other setting of the same card is kept: a knob changes its own setting only.
        assertNear(-40f, (recorder.adjusted.last().second as CompressorSettings).thresholdDb, "Threshold while Ratio went home", tolerance = 0.01f)
    }

    /**
     * Feature 015 (spec FR-041; contracts/document-and-session.md §5 rule 7): Home on a knob whose setting holds its
     * default already, while the knob shows its curve's value, is the hand's return of that setting, reported by its
     * name and not as an adjustment; on a knob whose setting holds another value Home stays the adjustment it was.
     */
    @Test
    fun homeOnAKnobThatHoldsItsDefaultWhileItShowsItsCurvesValueReportsTheSettingsReturn() = runComposeUiTest {
        val stored = CompressorSettings(thresholdDb = -40f)
        setCard(RackFixtures.effect(0, EffectType.Compressor, settings = stored).copy(followed = stored.copy(makeupDb = 12f)))
        onNodeWithTag(EffectsTestTags.knob(0, "makeup")).requestFocus()
        onNodeWithTag(EffectsTestTags.knob(0, "makeup")).performKeyInput { pressKey(Key.MoveHome) }
        assertEquals(listOf(SettingKey.of(CompressorSettings.Makeup)), recorder.returned.map { it.second })
        assertEquals(0, count("adjust(e0)"), "a return to the value the setting holds was reported as an adjustment: ${recorder.calls}")

        onNodeWithTag(EffectsTestTags.knob(0, "threshold")).requestFocus()
        onNodeWithTag(EffectsTestTags.knob(0, "threshold")).performKeyInput { pressKey(Key.MoveHome) }
        assertEquals(1, count("adjust(e0)"), "Home on a knob that holds another value is its adjustment: ${recorder.calls}")
        assertEquals(1, recorder.returned.size, "an adjustment was also reported as a return: ${recorder.calls}")
    }

    /** Spec FR-012 (T114): the card's menu moves, resets and removes the effect; each row closes the menu and reports itself. */
    @Test
    fun theMenuOffersPresetsTheMovesResetAndRemove() = runComposeUiTest {
        setCard(RackFixtures.effect(1, EffectType.Distortion, isFirst = false, isLast = false))
        onNodeWithTag(EffectsTestTags.cardMenu(1)).assertHeightIsAtLeast(44.dp).assertWidthIsAtLeast(44.dp)
        onNodeWithTag(EffectsTestTags.menuEntry(1, EffectsTestTags.ENTRY_REMOVE)).assertDoesNotExist()
        val rows = listOf(
            EffectsTestTags.ENTRY_PRESETS to EffectsCopy.presets,
            EffectsTestTags.ENTRY_MOVE_UP to EffectsCopy.moveUp,
            EffectsTestTags.ENTRY_MOVE_DOWN to EffectsCopy.moveDown,
            EffectsTestTags.ENTRY_RESET to EffectsCopy.resetToDefault,
            EffectsTestTags.ENTRY_REMOVE to EffectsCopy.remove,
        )
        onNodeWithTag(EffectsTestTags.cardMenu(1)).performClick()
        for ((entry, label) in rows) onNodeWithTag(EffectsTestTags.menuEntry(1, entry)).assertIsEnabled().assert(hasText(label))
        val tops = rows.map { onNodeWithTag(EffectsTestTags.menuEntry(1, it.first)).getUnclippedBoundsInRoot().top.value }
        assertEquals(tops.sorted(), tops, "the menu's rows are not in the contract's order")
        onNodeWithTag(EffectsTestTags.menuEntry(1, EffectsTestTags.ENTRY_MOVE_UP)).performClick()
        waitForIdle()
        onNodeWithTag(EffectsTestTags.menuEntry(1, EffectsTestTags.ENTRY_MOVE_UP)).assertDoesNotExist()
        for (entry in listOf(EffectsTestTags.ENTRY_MOVE_DOWN, EffectsTestTags.ENTRY_RESET, EffectsTestTags.ENTRY_REMOVE)) {
            onNodeWithTag(EffectsTestTags.cardMenu(1)).performClick()
            onNodeWithTag(EffectsTestTags.menuEntry(1, entry)).performClick()
            waitForIdle()
        }
        assertEquals(listOf("move(e1,Up)", "move(e1,Down)", "reset(e1)", "remove(e1)"), recorder.calls)
    }

    /** Spec FR-012 (T114): the first card cannot move up and the last cannot move down; the rows stay listed. */
    @Test
    fun moveUpIsUnavailableOnTheFirstCardAndMoveDownOnTheLast() = runComposeUiTest {
        setCard(RackFixtures.effect(0, EffectType.Reverb, isFirst = true, isLast = false))
        onNodeWithTag(EffectsTestTags.cardMenu(0)).performClick()
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_MOVE_UP)).assertIsNotEnabled()
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_MOVE_DOWN)).assertIsEnabled()
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_MOVE_UP)).performClick()
        assertEquals(emptyList(), recorder.calls)
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_MOVE_DOWN)).performClick()
        waitForIdle()
        assertEquals(listOf("move(e0,Down)"), recorder.calls)
        shown.value = RackFixtures.effect(0, EffectType.Reverb, isFirst = false, isLast = true)
        waitForIdle()
        onNodeWithTag(EffectsTestTags.cardMenu(0)).performClick()
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_MOVE_UP)).assertIsEnabled()
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_MOVE_DOWN)).assertIsNotEnabled()
    }

    /** Spec FR-038 (T114): an effect this version does not know is kept, named as unavailable, and can only be moved or removed. */
    @Test
    fun anUnknownEffectReadsUnavailableAndOffersTheMovesAndRemoveOnly() = runComposeUiTest {
        setCard(RackFixtures.effect(1, type = null, open = true, sounds = false, isFirst = false, isLast = false))
        onNodeWithTag(EffectsTestTags.cardHeader(1)).assert(isHeading()).assert(hasText(EffectsCopy.unavailableEffect))
        onNodeWithTag(EffectsTestTags.card(1)).assertHeightIsEqualTo(ROW_HEIGHT)
        onNodeWithTag(EffectsTestTags.cardOn(1)).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.knob(1, "drive")).assertDoesNotExist()
        // Its row opens nothing.
        onNodeWithTag(EffectsTestTags.cardHeader(1)).performClick()
        assertEquals(emptyList(), recorder.calls)
        onNodeWithTag(EffectsTestTags.cardMenu(1)).performClick()
        for (entry in listOf(EffectsTestTags.ENTRY_MOVE_UP, EffectsTestTags.ENTRY_MOVE_DOWN, EffectsTestTags.ENTRY_REMOVE)) {
            onNodeWithTag(EffectsTestTags.menuEntry(1, entry)).assertIsEnabled()
        }
        onNodeWithTag(EffectsTestTags.menuEntry(1, EffectsTestTags.ENTRY_PRESETS)).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.menuEntry(1, EffectsTestTags.ENTRY_RESET)).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.menuEntry(1, EffectsTestTags.ENTRY_REMOVE)).performClick()
        waitForIdle()
        assertEquals(listOf("remove(e1)"), recorder.calls)
    }

    /** Spec FR-061, FR-062 (T136): "Presets" lists the type's presets in the menu's place, "Default" first, the current one checked. */
    @Test
    fun theMenusPresetsListTheTypesPresetsWithDefaultFirstAndTheCurrentOneChecked() = runComposeUiTest {
        val presets = EffectPresets.of(EffectType.Reverb)
        val plate = presets.first { it.name == "Plate" }
        setCard(RackFixtures.effect(0, EffectType.Reverb, settings = plate.settings))
        onNodeWithTag(EffectsTestTags.cardHeader(0)).assert(hasText("Plate"))
        onNodeWithTag(EffectsTestTags.cardMenu(0)).performClick()
        onNodeWithTag(EffectsTestTags.cardPreset(0, 0)).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_PRESETS)).performClick()
        waitForIdle()
        // The list takes the menu's place.
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_REMOVE)).assertDoesNotExist()
        assertEquals(listOf(EffectPresets.DEFAULT, "Small Room", "Plate", "Large Hall", "Dreamy Space"), presets.map { it.name })
        presets.forEachIndexed { place, preset ->
            val row = onNodeWithTag(EffectsTestTags.cardPreset(0, place)).assert(hasText(preset.name))
            if (preset.name == "Plate") row.assertIsSelected() else row.assertIsNotSelected()
        }
        onNodeWithTag(EffectsTestTags.cardPreset(0, 0)).assert(hasText(EffectsCopy.presetDefault))
        onNodeWithTag("${EffectsTestTags.cardPreset(0, 2)}.check", useUnmergedTree = true).assertExists()
        onNodeWithTag("${EffectsTestTags.cardPreset(0, 0)}.check", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.cardPreset(0, 3)).performClick()
        waitForIdle()
        assertEquals(listOf("preset(e0,Large Hall)"), recorder.calls, "choosing \"Presets\" or a preset reported something else")
        onNodeWithTag(EffectsTestTags.cardPreset(0, 3)).assertDoesNotExist()
    }

    /** Spec FR-062 (T136): settings that are no preset's check no row. */
    @Test
    fun customSettingsCheckNoPreset() = runComposeUiTest {
        setCard(RackFixtures.effect(0, EffectType.Compressor, settings = CompressorSettings(ratio = 7f)))
        onNodeWithTag(EffectsTestTags.cardHeader(0)).assert(hasText(EffectsCopy.presetCustom))
        onNodeWithTag(EffectsTestTags.cardMenu(0)).performClick()
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_PRESETS)).performClick()
        waitForIdle()
        for (place in EffectPresets.of(EffectType.Compressor).indices) onNodeWithTag(EffectsTestTags.cardPreset(0, place)).assertIsNotSelected()
    }

    /** Spec FR-064, feature 011's rule: a secondary click anywhere on a card opens its menu at the pointer and does nothing else. */
    @Test
    fun aSecondaryClickOnTheCardOpensItsMenuAtThePointer() = runComposeUiTest {
        setCard(RackFixtures.effect(0, EffectType.Reverb, isFirst = false, isLast = false))
        val scale = pixelDensity.density
        val local = Offset(60f * scale, 150f * scale)
        onNodeWithTag(EffectsTestTags.card(0)).performMouseInput { rightClick(local) }
        waitForIdle()
        val click = onNodeWithTag(EffectsTestTags.card(0)).fetchSemanticsNode().positionOnScreen + local
        // The list's first row stands just inside the list, whose corner is at the pointer.
        val row = onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_PRESETS)).fetchSemanticsNode()
        val topLeft = row.positionOnScreen
        val bottomRight = topLeft + Offset(row.size.width.toFloat(), 5f * row.size.height)
        val slack = 32f * scale
        val nearX = abs(topLeft.x - click.x) <= slack || abs(bottomRight.x - click.x) <= slack
        val nearY = abs(topLeft.y - click.y) <= slack || abs(bottomRight.y - click.y) <= slack
        assertTrue(nearX && nearY, "the menu ($topLeft to $bottomRight px) is not at the pointer $click px")
        assertEquals(emptyList(), recorder.calls, "the secondary click did something besides opening the menu")
    }

    // The card with its real plot (T080's last clause, User Story 1 scenario 3) is `EffectCardPlotTest`, which reads the
    // picture with the plot tests' probes: each effect's curve following one changed setting, the plot's bounds in both
    // forms of the body, the small picture in a collapsed row, and a held knob making the plot follow without a glide.

    private companion object {
        /** A 360 dp window less the settings form's 16 dp margins. */
        val CARD_WIDTH = 328.dp
        val ROW_HEIGHT = 56.dp
        val PLOT_HEIGHT = 160.dp
        val PHONE = RackLayout.from(360.dp, 800.dp)
        const val DURATION_MILLIS = 300L
    }
}
