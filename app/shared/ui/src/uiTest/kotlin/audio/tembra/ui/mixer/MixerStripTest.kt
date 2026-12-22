package audio.tembra.ui.mixer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.TrackId
import audio.tembra.engine.MixSnapshot
import audio.tembra.ui.designsystem.FaderDefaults
import audio.tembra.ui.designsystem.LevelMeterDefaults
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.DawColors
import audio.tembra.ui.theme.LocalDawColors
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedInputTelemetry
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.timeline.components.MENU_MOVE_UP
import audio.tembra.ui.timeline.components.MENU_SETTINGS
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * One mixer strip in its compact form (feature 012, contracts/mixer-ui.md "MixerStrip"; research R2; T045): the
 * number, Solo, Mute, the fader and the name top to bottom, the sizes of the targets, the callbacks each control
 * reports, the selection on the number and the name, and the focus order Solo → Mute → fader. The meter arrives in
 * User Story 2 and the knob in User Story 3 (their tests extend this file).
 */
@OptIn(ExperimentalTestApi::class)
class MixerStripTest {

    private val calls = mutableListOf<String>()
    private var manager: InputModeManager? = null
    private val strip = StripUi(
        id = TrackId("t1"), index = 0, number = 1, name = "Drums", colorIndex = 0, gainDb = GainDb(-3f), pan = Pan.Centre,
        muted = false, soloed = false, audible = true,
    )
    private val callbacks = TimelineCallbacks.None.copy(
        onToggleSolo = { calls += "solo(${it.value})" },
        onToggleMute = { calls += "mute(${it.value})" },
        onGain = { id, gain -> calls += "gain(${id.value},${gain.readout})" },
        onGainSettled = { calls += "settled" },
        onStripSelect = { calls += "select(${it.value})" },
        onPan = { id, pan -> calls += "pan(${id.value},${pan.readout})" },
        onPanSettled = { calls += "panSettled" },
        onTrackEffects = { calls += "effects(${it.value})" },
        onOpenPads = { calls += "pads(${it.value})" },
        onAddPattern = { calls += "addPattern(${it.value})" },
    )

    /** The strip shown, held so a test can re-arm or disarm it; the meters' snapshot is written as the sheet root would write it. */
    private val shown = mutableStateOf(strip)
    private val levels = MixSnapshot()
    private val body = Color(0xFF00FF00)
    private val meterColors = DawColors.Default.copy(meterBody = body)

    private fun ComposeUiTest.setStrip(
        strip: StripUi = this@MixerStripTest.strip,
        form: StripForm = StripForm.Compact,
        selected: Boolean = false,
        height: Dp = 400.dp,
        input: InputTelemetry = InputTelemetry { _, _ -> },
        capture: @Composable () -> Unit = {},
    ) {
        shown.value = strip
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true), LocalDawColors provides meterColors) {
                    manager = LocalInputModeManager.current
                    capture()
                    val feed = MeterFeed(levels = levels, tick = rememberFrameTick(active = true), mirror = remember { MixerLevelMirror() }, inputTelemetry = input)
                    Box(Modifier.height(height)) {
                        MixerStrip(strip = shown.value, form = form, selected = selected, callbacks = callbacks, feed = feed)
                    }
                }
            }
        }
    }

    /** The y of every pixel of the body colour down the meter's left bar. */
    private fun ComposeUiTest.meterBodyRows(): List<Int> {
        val pixels = onNodeWithTag(MixerTestTags.meter(0)).captureToImage().toPixelMap()
        val x = with(density) { (LevelMeterDefaults.BarWidth / 2).roundToPx() }
        return (0 until pixels.height).filter { y -> abs(pixels[x, y].green - body.green) < 0.1f && abs(pixels[x, y].red - body.red) < 0.1f && abs(pixels[x, y].blue - body.blue) < 0.1f }
    }

    /** Feature 012 (spec FR-002, FR-013; research R2; T059): the full form adds the VU dial above the toggles; the meter stands beside the fader in both forms. */
    @Test
    fun theFullFormAddsTheDialAboveTheTogglesAndTheMeterBesideTheFader() = runComposeUiTest {
        setStrip(form = StripForm.Full, height = 520.dp)
        val dial = onNodeWithTag(MixerTestTags.vu(0)).assertContentDescriptionEquals(MixerCopy.vu).getUnclippedBoundsInRoot()
        val solo = onNodeWithTag(MixerTestTags.solo(0)).getUnclippedBoundsInRoot()
        val fader = onNodeWithTag(MixerTestTags.fader(0)).getUnclippedBoundsInRoot()
        val meter = onNodeWithTag(MixerTestTags.meter(0)).assertContentDescriptionEquals(MixerCopy.level).getUnclippedBoundsInRoot()
        assertTrue(dial.bottom <= solo.top, "the dial $dial is not above Solo $solo")
        // Feature 012, User Story 3 (T073): the knob between the dial and the toggles, named after the track.
        val knob = onNodeWithTag(MixerTestTags.pan(0)).assertContentDescriptionEquals(MixerCopy.panDescription("Drums"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "C")).getUnclippedBoundsInRoot()
        assertTrue(knob.top >= dial.bottom && knob.bottom <= solo.top, "the knob $knob is not between the dial $dial and Solo $solo")
        onNodeWithTag(MixerTestTags.pan(0)).performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(-35f) }
        assertEquals(listOf("pan(t1,L 35)", "panSettled"), calls)
        calls.clear()
        assertTrue(meter.left >= fader.right, "the meter $meter is not beside the fader $fader")
        assertTrue(abs((meter.top - fader.top).value) <= 1f && abs((meter.bottom - fader.bottom).value) <= 1f, "the meter $meter does not span the fader $fader")
        onNodeWithTag(MixerTestTags.clip(0)).assertContentDescriptionEquals(MixerCopy.clipIndicator)
        assertTrue(fader.height >= FaderDefaults.MinThrow, "the fader keeps its throw under the dial: ${fader.height}")
    }

    /** Spec FR-014 (T059): the armed strip's meter is the input meter; disarmed, it returns to the playback meter. */
    @Test
    fun anArmedStripShowsTheInputMeterAndReturnsToPlaybackWhenDisarmed() = runComposeUiTest {
        val input = ScriptedInputTelemetry.level(0.5f)
        setStrip(strip = strip.copy(meterSource = MeterSource.Input), input = input)
        mainClock.autoAdvance = false
        mainClock.advanceTimeBy(200)
        assertTrue(input.reads > 0, "the armed strip's meter read the input")
        assertTrue(meterBodyRows().isNotEmpty(), "the input's −6 dB fills the bar")
        shown.value = strip
        mainClock.advanceTimeBy(200)
        assertEquals(emptyList(), meterBodyRows(), "the silent playback snapshot empties the bar once disarmed")
    }

    @Test
    fun theCompactFormStacksNumberTogglesFaderAndName() = runComposeUiTest {
        setStrip()
        val frame = onNodeWithTag(MixerTestTags.strip(0)).getUnclippedBoundsInRoot()
        val number = onNodeWithTag(MixerTestTags.number(0)).assertTextEquals("1").getUnclippedBoundsInRoot()
        val solo = onNodeWithTag(MixerTestTags.solo(0)).getUnclippedBoundsInRoot()
        val mute = onNodeWithTag(MixerTestTags.mute(0)).getUnclippedBoundsInRoot()
        val fader = onNodeWithTag(MixerTestTags.fader(0)).getUnclippedBoundsInRoot()
        val name = onNodeWithTag(MixerTestTags.name(0)).assertTextEquals("Drums").getUnclippedBoundsInRoot()
        // Half a dp of pixel rounding at any density (the fold emulator's 2.6× reports 72.2 dp).
        assertTrue(abs((frame.width - MixerStripDefaults.Width).value) <= 0.5f, "the strip is ${frame.width} wide")
        assertTrue(number.bottom <= solo.top, "the number $number is not above Solo $solo")
        assertTrue(solo.right <= mute.left && solo.top == mute.top, "Solo $solo and Mute $mute are not side by side")
        assertTrue(fader.top >= solo.bottom, "the fader $fader is not under the toggles")
        assertTrue(name.top >= fader.bottom, "the name $name is not under the fader")
        onNodeWithTag(MixerTestTags.pan(0)).assertDoesNotExist()
        onNodeWithTag(MixerTestTags.vu(0)).assertDoesNotExist()
    }

    @Test
    fun theTargetsHaveTheirSizes() = runComposeUiTest {
        // The strip's room at the least half height: the sheet less its handle row.
        setStrip(height = MixerAnchors.MinHalf - MixerSheetDefaults.HandleHeight)
        // Research R2: the Solo and Mute toggles are the 36 dp squares the strip's 72 dp hold side by side; the fader's
        // handle is 44 dp wide and its throw at the half height stays 120 dp or more (spec FR-018, FR-025).
        val solo = onNodeWithTag(MixerTestTags.solo(0)).getUnclippedBoundsInRoot()
        val mute = onNodeWithTag(MixerTestTags.mute(0)).getUnclippedBoundsInRoot()
        val fader = onNodeWithTag(MixerTestTags.fader(0)).getUnclippedBoundsInRoot()
        val rounding = 0.5.dp
        assertTrue(solo.width >= 36.dp - rounding && solo.height >= 36.dp - rounding, "Solo is $solo")
        assertTrue(mute.width >= 36.dp - rounding && mute.height >= 36.dp - rounding, "Mute is $mute")
        assertTrue(fader.width >= FaderDefaults.HandleWidth - rounding, "the fader is ${fader.width} wide")
        // The throw is the fader's height, the handle included, as research R2 counts it (140 dp in its budget).
        assertTrue(fader.height >= FaderDefaults.MinThrow, "the fader's throw is ${fader.height}, under ${FaderDefaults.MinThrow}")
    }

    @Test
    fun theControlsReportTheTrack() = runComposeUiTest {
        setStrip(strip.copy(muted = true))
        onNodeWithTag(MixerTestTags.solo(0)).assertIsOff().assertContentDescriptionEquals(MixerCopy.solo).performClick()
        onNodeWithTag(MixerTestTags.mute(0)).assertIsOn().assertContentDescriptionEquals(MixerCopy.mute).performClick()
        onNodeWithTag(MixerTestTags.fader(0))
            .assertContentDescriptionEquals(MixerCopy.gainDescription("Drums"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "−3.0dB"))
            .performSemanticsAction(SemanticsActions.SetProgress) { val _ = it(-6f) }
        onNodeWithTag(MixerTestTags.number(0)).performClick()
        onNodeWithTag(MixerTestTags.name(0)).performClick()
        assertEquals(listOf("solo(t1)", "mute(t1)", "gain(t1,−6.0dB)", "settled", "select(t1)", "select(t1)"), calls)
    }

    @Test
    fun theSelectedStripMarksItsNumberAndName() = runComposeUiTest {
        setStrip(selected = true)
        onNodeWithTag(MixerTestTags.number(0)).assertIsSelected()
        onNodeWithTag(MixerTestTags.name(0)).assertIsSelected()
    }

    @Test
    fun anUnselectedStripIsNot() = runComposeUiTest {
        setStrip(selected = false)
        onNodeWithTag(MixerTestTags.number(0)).assertIsNotSelected()
    }

    /** Feature 012, User Story 4 (T076): Solo lights in lavender, Mute dimly, as the design table says. */
    @Test
    fun soloLightsLavenderAndMuteDimly() = runComposeUiTest {
        var lavender = Color.Unspecified
        setStrip(strip.copy(soloed = true, muted = true), capture = { lavender = TembraTheme.colors.primary })
        val solo = onNodeWithTag(MixerTestTags.solo(0)).captureToImage().toPixelMap()
        val mute = onNodeWithTag(MixerTestTags.mute(0)).captureToImage().toPixelMap()
        val soloFill = solo[2, solo.height / 2]
        val muteFill = mute[2, mute.height / 2]
        assertTrue(abs(soloFill.red - lavender.red) < 0.1f && abs(soloFill.green - lavender.green) < 0.1f && abs(soloFill.blue - lavender.blue) < 0.1f, "Solo's fill $soloFill is not the lavender $lavender")
        // The dim M is the lavender at about a third of Solo's opacity: a node's own capture keeps that alpha on iOS and
        // composites it on Android, so both fills are laid over black before their brightness is compared.
        val soloLit = soloFill.compositeOver(Color.Black).luminance()
        val muteLit = muteFill.compositeOver(Color.Black).luminance()
        assertTrue(muteLit < soloLit * 0.5f, "Mute's fill $muteFill ($muteLit) is not dimmer than Solo's $soloFill ($soloLit)")
        onNodeWithTag(MixerTestTags.solo(0)).assertIsOn()
        onNodeWithTag(MixerTestTags.mute(0)).assertIsOn()
    }

    /** Feature 012 (spec FR-028; T076): "M" and "O" on any focused control of the strip toggle this track; declared per lane. */
    @Test
    fun mAndOOnTheFocusedStripToggleItsTrack() = runComposeUiTest {
        setStrip()
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        onNodeWithTag(MixerTestTags.fader(0)).requestFocus()
        onNodeWithTag(MixerTestTags.fader(0)).performKeyInput { pressKey(Key.M) }
        onNodeWithTag(MixerTestTags.fader(0)).performKeyInput { pressKey(Key.O) }
        assertEquals(listOf("mute(t1)", "solo(t1)"), calls)
    }

    /** The strip is one focus group: Tab walks Solo, Mute, then the fader (contracts/mixer-ui.md "Keyboard"); declared per lane. */
    @Test
    fun tabWalksSoloMuteThenTheFader() = runComposeUiTest {
        setStrip()
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        onNodeWithTag(MixerTestTags.solo(0)).requestFocus()
        onNodeWithTag(MixerTestTags.solo(0)).assertIsFocused()
        onNodeWithTag(MixerTestTags.solo(0)).performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag(MixerTestTags.mute(0)).assertIsFocused()
        onNodeWithTag(MixerTestTags.mute(0)).performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag(MixerTestTags.fader(0)).assertIsFocused()
        // The fader's Up arrow reaches the strip's gain (0.5 dB) and settles the step.
        onNodeWithTag(MixerTestTags.fader(0)).performKeyInput { pressKey(Key.DirectionUp) }
        assertEquals(listOf("gain(t1,−2.5dB)", "settled"), calls)
    }

    /** Spec FR-028 (T087): the arrows, Page and Home on Solo or Mute reach the strip's own fader and pan through the catalogue's Mixer scope. */
    @Test
    fun theStripsKeysReachItsFaderAndPanFromTheToggles() = runComposeUiTest {
        setStrip()
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        onNodeWithTag(MixerTestTags.solo(0)).requestFocus()
        onNodeWithTag(MixerTestTags.solo(0)).performKeyInput { pressKey(Key.DirectionUp) }
        onNodeWithTag(MixerTestTags.solo(0)).performKeyInput { pressKey(Key.PageDown) }
        onNodeWithTag(MixerTestTags.mute(0)).requestFocus()
        onNodeWithTag(MixerTestTags.mute(0)).performKeyInput { pressKey(Key.MoveHome) }
        onNodeWithTag(MixerTestTags.mute(0)).performKeyInput { pressKey(Key.DirectionRight) }
        // Each key reads the strip's state as shown (−3 dB, centre): one settled gesture each.
        assertEquals(
            listOf("gain(t1,−2.5dB)", "settled", "gain(t1,−9.0dB)", "settled", "gain(t1,${GainDb.Unity.readout})", "settled", "pan(t1,${Pan(1).readout})", "panSettled"),
            calls,
        )
    }

    /** Feature 011's secondary click on the strip (spec FR-012 there; T084): the track menu opens at the pointer; the click selects nothing. */
    @Test
    fun aSecondaryClickOpensTheTrackMenuAtThePointer() = runComposeUiTest {
        setStrip()
        val scale = density.density
        val local = Offset(30f * scale, 150f * scale)
        onNodeWithTag(MixerTestTags.strip(0)).performMouseInput { rightClick(local) }
        waitForIdle()
        val click = onNodeWithTag(MixerTestTags.strip(0)).fetchSemanticsNode().positionOnScreen + local
        val menu = onNodeWithTag(TimelineTestTags.TRACK_MENU).fetchSemanticsNode()
        val topLeft = menu.positionOnScreen
        val bottomRight = topLeft + Offset(menu.size.width.toFloat(), menu.size.height.toFloat())
        val slack = 24f * scale
        val nearX = abs(topLeft.x - click.x) <= slack || abs(bottomRight.x - click.x) <= slack
        val nearY = abs(topLeft.y - click.y) <= slack || abs(bottomRight.y - click.y) <= slack
        assertTrue(nearX && nearY, "the menu ($topLeft – $bottomRight px) is not at the pointer $click px")
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_MOVE_UP").assertExists()
        assertTrue(calls.none { it.startsWith("select") }, "the secondary click selected the track: $calls")
    }

    /** Feature 013 (spec FR-057; T082, T121): the strip's track menu offers "Effects" after "Track settings", reading the rack's count. */
    @Test
    fun theStripsMenuOffersEffectsAfterTrackSettings() = runComposeUiTest {
        setStrip(strip = strip.copy(effectCount = 3))
        onNodeWithTag(MixerTestTags.strip(0)).performMouseInput { rightClick(Offset(30f * density, 150f * density)) }
        waitForIdle()
        val settings = onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_SETTINGS").getUnclippedBoundsInRoot()
        val effects = onNodeWithTag("timeline.track.menu.effects").assertTextEquals("Effects · 3").getUnclippedBoundsInRoot()
        assertTrue(effects.top >= settings.bottom - 1.dp, "\"Effects\" $effects is not after \"Track settings\" $settings")
        onNodeWithTag(EffectsTestTags.TRACK_MENU_EFFECTS).performClick()
        assertEquals(listOf("effects(t1)"), calls)
    }

    /** Feature 014 (spec FR-009, FR-011; T063): a drum track's strip is a strip as any, and its menu is the drum track's. */
    @Test
    fun aDrumTracksStripIsAStripWithTheDrumTracksMenu() = runComposeUiTest {
        setStrip(strip = strip.copy(drum = true, effectCount = 2), form = StripForm.Full, height = 520.dp)
        onNodeWithTag(MixerTestTags.fader(0)).assertExists()
        onNodeWithTag(MixerTestTags.meter(0)).assertContentDescriptionEquals(MixerCopy.level)
        onNodeWithTag(MixerTestTags.vu(0)).assertExists()
        onNodeWithTag(MixerTestTags.pan(0)).assertExists()
        onNodeWithTag(MixerTestTags.solo(0)).assertExists()
        onNodeWithTag(MixerTestTags.mute(0)).assertExists()
        onNodeWithTag(MixerTestTags.strip(0)).performMouseInput { rightClick(Offset(30f * density, 150f * density)) }
        waitForIdle()
        onNodeWithTag("timeline.track.menu.effects").assertTextEquals("Effects · 2")
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.addAudio").assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_ADD_PATTERN).assertIsEnabled()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_PADS).assertTextEquals("Drum sequencer").performClick()
        assertEquals(listOf("pads(t1)"), calls)
    }

    /** An empty rack reads plain "Effects" (spec FR-057). */
    @Test
    fun theStripsMenuReadsEffectsForAnEmptyRack() = runComposeUiTest {
        setStrip()
        onNodeWithTag(MixerTestTags.strip(0)).performMouseInput { rightClick(Offset(30f * density, 150f * density)) }
        waitForIdle()
        onNodeWithTag(EffectsTestTags.TRACK_MENU_EFFECTS).assertTextEquals("Effects")
    }
}
