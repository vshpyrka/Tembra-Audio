package audio.tembra.ui.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.TrackId
import audio.tembra.engine.MixSnapshot
import audio.tembra.ui.designsystem.Fader
import audio.tembra.ui.designsystem.Knob
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.designsystem.onSecondaryClick
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.effects.EffectCard
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.effects.RackCallbacks
import audio.tembra.ui.effects.RackFixtures
import audio.tembra.ui.effects.RackLayout
import audio.tembra.ui.mixer.MasterStrip
import audio.tembra.ui.mixer.MasterUi
import audio.tembra.ui.mixer.MeterFeed
import audio.tembra.ui.mixer.MixerLevelMirror
import audio.tembra.ui.mixer.MixerStrip
import audio.tembra.ui.mixer.MixerTestTags
import audio.tembra.ui.mixer.StripForm
import audio.tembra.ui.mixer.StripUi
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.timeline.components.MENU_SETTINGS
import audio.tembra.ui.tracksettings.GainSlider
import audio.tembra.ui.transport.MASTER_POPUP_TAG
import audio.tembra.ui.transport.TransportBar
import audio.tembra.ui.transport.TransportCallbacks
import audio.tembra.ui.transport.TransportUiState
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentMapOf

/**
 * `ControlMenu` around a fader, a knob and a slider (feature 015, T065; contracts/automation-ui.md §10; spec FR-008,
 * FR-031, FR-038, FR-039): the menu a held touch and a secondary click open, what a moving finger does to it, the
 * regions through which a strip or a card hands a secondary press to the control under it, the ring of an armed
 * setting, and the grip an armed control reports. The control under the wrapper is the real one, called as it is
 * called without automation: what it does with a finger is part of what is held here.
 *
 * And of a setting with a curve (spec FR-038, FR-039, FR-041, FR-042, FR-044): the menu's switch, which reads what a
 * press does, and "Clear automation", neither of them listed for a setting without a curve and the second
 * unavailable while a take runs; the mark that is a ring while the setting does not follow its curve; and the touch
 * held still for the menu, which reports no value and so is no hand that takes the setting over.
 *
 * And of the master volume's two controls (spec FR-006, FR-008, FR-010): the fader of the mixer's master strip and the
 * transport bar's slider, inline in the wide bar and in the speaker button's pop-up in a phone's, each in its own menu
 * as a track's fader is. "Show automation" asks for the master volume, and the pop-up closes for what it asked for.
 */
@OptIn(ExperimentalTestApi::class)
class ControlMenuTest {

    private enum class Kind { FADER, KNOB, SLIDER }

    private val target: AutomationTarget = AutomationTarget.TrackVolume(TrackId("t1"))
    private val calls = mutableListOf<String>()
    private val callbacks = AutomationCallbacks.None.copy(
        onShow = { calls += "show($it)" },
        onArm = { setting, armed -> calls += "arm($setting, $armed)" },
        onSetOn = { setting, on -> calls += "setOn($setting, $on)" },
        onClear = { calls += "clear($it)" },
        onGrip = { calls += "grip($it)" },
        onRelease = { calls += "release($it)" },
    )

    private var kind by mutableStateOf(Kind.FADER)
    private var automation by mutableStateOf(ControlAutomationUi(target))
    private var playing by mutableStateOf(false)
    private var locked by mutableStateOf(false)

    /** The control's own value, as its caller would hold it, and how often the control reported one. */
    private var value by mutableFloatStateOf(0.5f)
    private var moves = 0

    private var longPress = 0L
    private var slop = 0f
    private var record = Color.Unspecified
    private var pixelDensity: Density = Density(1f)

    /** One control of [of] in its wrapper; [inOwner] puts it in an owner that takes every secondary press, as a strip does. */
    private fun ComposeUiTest.setControl(of: Kind, inOwner: Boolean = false) {
        kind = of
        setContent {
            TembraTheme {
                longPress = LocalViewConfiguration.current.longPressTimeoutMillis
                slop = LocalViewConfiguration.current.touchSlop
                record = TembraTheme.daw.record
                pixelDensity = LocalDensity.current
                Box(Modifier.size(280.dp, 420.dp).background(TembraTheme.colors.surface).padding(24.dp)) {
                    if (inOwner) {
                        val regions = rememberControlMenuRegions()
                        CompositionLocalProvider(LocalControlMenuRegions provides regions) {
                            Column(Modifier.testTag(OWNER).controlMenuRegions(regions).onSecondaryClick(Unit, regions) { calls += "owner" }) {
                                Box(Modifier.size(160.dp, 48.dp).testTag(ELSEWHERE))
                                Wrapped()
                            }
                        }
                    } else {
                        Wrapped()
                    }
                }
            }
        }
        waitForIdle()
    }

    /** The control of [kind] in its wrapper: each kind is a subtree of its own, so nothing one remembered is the next one's. */
    @Composable
    private fun Wrapped() = key(kind) {
        ControlMenu(automation = automation, callbacks = callbacks, modifier = Modifier.testTag(WRAPPER), playing = playing, locked = locked) {
            when (kind) {
                Kind.FADER -> Fader(
                    value = value,
                    onValue = {
                        value = it
                        moves++
                    },
                    onSettled = {},
                    description = "Volume",
                    readout = "",
                    modifier = Modifier.height(260.dp),
                    testTag = CONTROL,
                    section = null,
                )
                Kind.KNOB -> Knob(
                    travel = value,
                    onTravel = {
                        value = it
                        moves++
                    },
                    onSettled = {},
                    description = "Tone",
                    readout = "",
                    testTag = CONTROL,
                )
                Kind.SLIDER -> GainSlider(
                    gain = GainDb(value * SLIDER_DB),
                    onGain = {
                        value = it.value / SLIDER_DB
                        moves++
                    },
                    modifier = Modifier.width(220.dp),
                    testTag = CONTROL,
                )
            }
        }
    }

    /** Another kind of control in the same place, with the test's own value and counts as at the start. */
    private fun ComposeUiTest.change(to: Kind) {
        kind = to
        value = 0.5f
        moves = 0
        calls.clear()
        waitForIdle()
    }

    private fun ComposeUiTest.assertMenuOpen(what: String) {
        assertTrue(onAllNodesWithTagCount(SHOW) == 1 && onAllNodesWithTagCount(RECORD) == 1, "the control's menu is not open $what")
    }

    private fun ComposeUiTest.assertMenuClosed(what: String) {
        assertTrue(onAllNodesWithTagCount(SHOW) == 0 && onAllNodesWithTagCount(RECORD) == 0, "the control's menu is open $what")
    }

    private fun ComposeUiTest.onAllNodesWithTagCount(tag: String): Int = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    /** A finger goes down on the control's middle and stays there for the long-press time and a little more. */
    private fun ComposeUiTest.hold() {
        onNodeWithTag(CONTROL).performTouchInput { down(center) }
        mainClock.advanceTimeBy(longPress + HOLD_SLACK_MS)
        waitForIdle()
    }

    private fun ComposeUiTest.lift() {
        onNodeWithTag(CONTROL).performTouchInput { up() }
        waitForIdle()
    }

    // --- The held touch ------------------------------------------------------------------------------------------------

    @Test
    fun aTouchHeldStillOpensTheMenuOnAFaderAKnobAndASlider() = runComposeUiTest {
        setControl(Kind.FADER)
        for (each in Kind.entries) {
            change(each)
            assertMenuClosed("before any touch on the $kind")
            onNodeWithTag(CONTROL).performTouchInput { down(center) }
            mainClock.advanceTimeBy(longPress / 2)
            waitForIdle()
            assertMenuClosed("half the long-press time into a touch on the $kind")

            mainClock.advanceTimeBy(longPress / 2 + HOLD_SLACK_MS)
            waitForIdle()
            assertMenuOpen("after a touch held still on the $kind")
            onNodeWithTag(SHOW).assertTextEquals(AutomationCopy.showAutomation)
            onNodeWithTag(RECORD).assertTextEquals(AutomationCopy.recordMoves)

            lift()
            assertMenuOpen("after the held touch on the $kind lifted")
            onNodeWithTag(SHOW).performClick()
            waitForIdle()
            assertEquals(listOf("show($target)"), calls, "on the $kind")
            assertMenuClosed("after an entry was chosen on the $kind")
        }
    }

    @Test
    fun aTouchThatLiftsOrMovesBeforeTheTimeOpensNoMenu() = runComposeUiTest {
        setControl(Kind.FADER)
        onNodeWithTag(CONTROL).performTouchInput { down(center) }
        mainClock.advanceTimeBy(longPress / 2)
        lift()
        mainClock.advanceTimeBy(longPress)
        waitForIdle()
        assertMenuClosed("after a short touch")

        val before = value
        onNodeWithTag(CONTROL).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slop * 3)))
        }
        mainClock.advanceTimeBy(longPress + HOLD_SLACK_MS)
        waitForIdle()
        assertMenuClosed("under a finger that drags the fader")
        assertTrue(value != before && moves > 0, "the fader did not follow the finger: nothing is taken from the control")
        lift()
    }

    /**
     * Contracts/automation-ui.md §10: the held touch consumes nothing, so the control's own drag starts at its slop as
     * always. Held where the lane's test input gives the control the moves at all ([testInputReachesAControlUnderItsMenu]).
     */
    @Test
    fun aFingerThatMovesAfterTheMenuOpenedClosesItAndTheControlFollows() = runComposeUiTest {
        if (!testInputReachesAControlUnderItsMenu) return@runComposeUiTest // held by the walk of ScreenshotMatrix.swift on this lane
        setControl(Kind.FADER)
        for (each in listOf(Kind.FADER, Kind.KNOB)) {
            change(each)
            hold()
            assertMenuOpen("after the held touch on the $kind")
            assertEquals(0, moves, "the held touch moved the $kind")

            val before = value
            onNodeWithTag(CONTROL).performTouchInput {
                moveBy(Offset(0f, -(slop * 2)))
                moveBy(Offset(0f, -(slop * 2)))
            }
            waitForIdle()
            assertMenuClosed("under a finger that moved on the $kind")
            assertTrue(value != before && moves > 0, "the $kind did not follow the finger after its menu closed")
            lift()
            assertTrue(calls.isEmpty(), "a move chose an entry: $calls")
        }
    }

    /**
     * A touch that opened the menu and never moved is no tap on the control: a slider jumps to a tapped place, and
     * would do so under a menu its user only asked for. A short touch at the same place is the tap it always was.
     */
    @Test
    fun theLiftOfATouchThatOpenedTheMenuIsNoTapOnTheSlider() = runComposeUiTest {
        setControl(Kind.SLIDER)
        val before = value
        onNodeWithTag(CONTROL).performTouchInput { down(Offset(width * FAR_ALONG, centerY)) }
        mainClock.advanceTimeBy(longPress + HOLD_SLACK_MS)
        waitForIdle()
        assertMenuOpen("after a touch held still on the slider's track")
        lift()
        assertEquals(before, value, "the lift of the held touch moved the slider")
        assertEquals(0, moves, "the lift of the held touch was read as a tap")

        onNodeWithTag(SHOW).performClick()
        waitForIdle()
        onNodeWithTag(CONTROL).performTouchInput { click(Offset(width * FAR_ALONG, centerY)) }
        waitForIdle()
        assertTrue(moves > 0 && value != before, "a short touch on the slider's track is no longer a tap")
    }

    @Test
    fun whileTheSettingIsArmedAndTheProjectPlaysAHeldTouchOpensNoMenu() = runComposeUiTest {
        automation = ControlAutomationUi(target, armed = true)
        playing = true
        setControl(Kind.KNOB)
        hold()
        assertMenuClosed("under a hand that performs")
        lift()

        // Armed and stopped, and playing and not armed: the menu is the way to arm and to disarm.
        playing = false
        waitForIdle()
        hold()
        assertMenuOpen("on an armed control while the project is stopped")
        lift()
    }

    // --- The secondary click -------------------------------------------------------------------------------------------

    @Test
    fun aSecondaryClickOnAControlOutsideAStripOpensItsMenuAndMovesNothing() = runComposeUiTest {
        setControl(Kind.FADER)
        onNodeWithTag(CONTROL).performMouseInput { rightClick(center) }
        waitForIdle()
        assertMenuOpen("after a secondary click")
        assertEquals(0, moves, "the secondary click moved the fader")
    }

    /** Research R25: the owner keeps taking every secondary press in the initial pass and asks its regions first. */
    @Test
    fun insideAnOwnerThatTakesSecondaryPressesTheControlsMenuOpensOnTheControlAndTheOwnersElsewhere() = runComposeUiTest {
        setControl(Kind.KNOB, inOwner = true)
        onNodeWithTag(CONTROL).performMouseInput { rightClick(center) }
        waitForIdle()
        assertMenuOpen("after a secondary click on the control inside its owner")
        assertTrue(calls.isEmpty(), "the owner's menu opened with the control's: $calls")
        assertEquals(0, moves, "the secondary click turned the knob")

        onNodeWithTag(RECORD).performClick()
        waitForIdle()
        calls.clear()
        onNodeWithTag(ELSEWHERE).performMouseInput { rightClick(center) }
        waitForIdle()
        assertEquals(listOf("owner"), calls)
        assertMenuClosed("after a secondary click beside the control")
    }

    // --- Inside a real strip and a real card (research R25) --------------------------------------------------------------

    /** The mixer's strip takes every secondary press itself; on its fader and its knob the press is that control's. */
    @Test
    fun insideAMixerStripASecondaryClickOnTheFaderOrTheKnobOpensItsMenuAndElsewhereTheStrips() = runComposeUiTest {
        val drums = TrackId("t1")
        val strip = StripUi(id = drums, index = 0, number = 1, name = "Drums", colorIndex = 0, gainDb = GainDb(-3f), pan = Pan.Centre, muted = false, soloed = false, audible = true)
        setContent {
            TembraTheme {
                val feed = MeterFeed(
                    levels = remember { MixSnapshot() },
                    tick = rememberFrameTick(active = true),
                    mirror = remember { MixerLevelMirror() },
                    inputTelemetry = remember { InputTelemetry { _, _ -> } },
                )
                Box(Modifier.height(520.dp)) {
                    MixerStrip(strip = strip, form = StripForm.Full, selected = false, callbacks = TimelineCallbacks.None, feed = feed, automation = callbacks)
                }
            }
        }
        waitForIdle()
        val trackSettings = "${TimelineTestTags.TRACK_MENU}.$MENU_SETTINGS"

        onNodeWithTag(MixerTestTags.fader(0)).performMouseInput { rightClick(center) }
        waitForIdle()
        assertMenuOpen("after a secondary click on the strip's fader")
        assertEquals(0, onAllNodesWithTagCount(trackSettings), "the strip's menu opened with the fader's")
        onNodeWithTag(RECORD).performClick()
        waitForIdle()
        assertEquals(listOf("arm(${AutomationTarget.TrackVolume(drums)}, true)"), calls)

        calls.clear()
        onNodeWithTag(MixerTestTags.pan(0)).performMouseInput { rightClick(center) }
        waitForIdle()
        assertMenuOpen("after a secondary click on the strip's pan knob")
        assertEquals(0, onAllNodesWithTagCount(trackSettings), "the strip's menu opened with the knob's")
        onNodeWithTag(SHOW).performClick()
        waitForIdle()
        assertEquals(listOf("show(${AutomationTarget.TrackPan(drums)})"), calls)

        // Elsewhere on the strip, its name here, the strip's own menu opens as it did before (feature 011, spec FR-012).
        onNodeWithTag(MixerTestTags.name(0)).performMouseInput { rightClick(center) }
        waitForIdle()
        assertEquals(1, onAllNodesWithTagCount(trackSettings), "the strip's menu did not open on a secondary click beside its controls")
        assertMenuClosed("after a secondary click beside the strip's controls")
    }

    /** An effect's card takes every secondary press itself too; on a knob the press is the knob's. */
    @Test
    fun insideAnEffectsCardASecondaryClickOnAKnobOpensItsMenuAndElsewhereTheCards() = runComposeUiTest {
        val tone = AutomationTarget.EffectKnob(RackFixtures.Track, RackFixtures.id(0), SettingKey.of(DistortionSettings.Tone))
        val effect = RackFixtures.effect(0, EffectType.Distortion).copy(automation = persistentMapOf(tone.key to ControlAutomationUi(tone)))
        val adjusted = mutableListOf<EffectSettings>()
        setContent {
            TembraTheme {
                Box(Modifier.width(360.dp)) {
                    EffectCard(
                        effect = effect,
                        index = 0,
                        callbacks = RackCallbacks.None.copy(onAdjust = { _, settings -> adjusted += settings }),
                        telemetry = RackFixtures.NoTelemetry,
                        spectrum = RackFixtures.NoSpectrum,
                        layout = RackLayout.from(360.dp, 800.dp),
                        tempo = Tempo.Default,
                        signature = TimeSignature.Default,
                        owner = RackFixtures.OWNER,
                        controls = ControlAutomation(callbacks),
                    )
                }
            }
        }
        waitForIdle()
        val cardsEntry = EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_RESET)

        onNodeWithTag(EffectsTestTags.knob(0, "tone")).performMouseInput { rightClick(center) }
        waitForIdle()
        assertMenuOpen("after a secondary click on the card's Tone knob")
        assertEquals(0, onAllNodesWithTagCount(cardsEntry), "the card's menu opened with the knob's")
        assertTrue(adjusted.isEmpty(), "the secondary click turned the knob: $adjusted")
        onNodeWithTag(RECORD).performClick()
        waitForIdle()
        assertEquals(listOf("arm($tone, true)"), calls)

        // A knob whose setting the card names no automation for has no menu of its own: the card's opens, as before.
        onNodeWithTag(EffectsTestTags.knob(0, "drive")).performMouseInput { rightClick(center) }
        waitForIdle()
        assertEquals(1, onAllNodesWithTagCount(cardsEntry), "the card's menu did not open on a knob without a menu of its own")
        assertMenuClosed("after a secondary click on a knob without a menu of its own")
    }

    // --- "Record moves" ------------------------------------------------------------------------------------------------

    @Test
    fun recordMovesArmsAndIsTickedWhileArmed() = runComposeUiTest {
        setControl(Kind.KNOB)
        hold()
        lift()
        onNodeWithTag(RECORD).assertIsNotSelected()
        onNodeWithTag(RECORD).performClick()
        waitForIdle()
        assertEquals(listOf("arm($target, true)"), calls)

        automation = ControlAutomationUi(target, armed = true)
        calls.clear()
        waitForIdle()
        hold()
        lift()
        onNodeWithTag(RECORD).assertIsSelected()
        onNodeWithTag(RECORD).performClick()
        waitForIdle()
        assertTrue("arm($target, false)" in calls, "choosing it again did not disarm: $calls")
    }

    /** Spec FR-038: no setting is armed while a count-in or a take runs; "Show automation" stays. */
    @Test
    fun whileATakeRunsRecordMovesIsUnavailable() = runComposeUiTest {
        locked = true
        setControl(Kind.KNOB)
        hold()
        lift()
        onNodeWithTag(RECORD).assertIsNotEnabled()
        onNodeWithTag(RECORD).performClick()
        waitForIdle()
        assertTrue(calls.none { it.startsWith("arm") }, "a setting was armed during a take: $calls")
        onNodeWithTag(SHOW).performClick()
        waitForIdle()
        assertEquals(listOf("show($target)"), calls)
    }

    // --- The switch and "Clear automation" (FR-038, FR-042, FR-044) -------------------------------------------------------

    /** A setting that has a curve and follows it or not, as [on] says, with the mark it then carries. */
    private fun withCurve(on: Boolean) = ControlAutomationUi(target, mark = if (on) AutomationMark.On else AutomationMark.Off, hasCurve = true, on = on)

    /** Spec FR-042: the menu of a setting with a curve carries the switch, which reads what a press does and asks for the other state. */
    @Test
    fun aSettingWithACurveOffersItsSwitchAndClearAutomationAfterRecordMoves() = runComposeUiTest {
        automation = withCurve(on = true)
        setControl(Kind.KNOB)
        hold()
        lift()
        assertMenuOpen("after a held touch on a control whose setting has a curve")
        onNodeWithTag(SWITCH).assertTextEquals(AutomationCopy.turnOff).assertIsEnabled()
        onNodeWithTag(CLEAR).assertTextEquals(AutomationCopy.clearAutomation).assertIsEnabled()
        // One under the other: "Show automation", "Record moves", the switch, "Clear automation".
        val rows = listOf(SHOW, RECORD, SWITCH, CLEAR).map { it to onNodeWithTag(it).getUnclippedBoundsInRoot() }
        for ((above, below) in rows.zipWithNext()) {
            assertTrue(above.second.bottom <= below.second.top + EDGE, "${above.first} (${above.second.bottom}) does not stand above ${below.first} (${below.second.top})")
        }

        onNodeWithTag(SWITCH).performClick()
        waitForIdle()
        assertEquals(listOf("setOn($target, false)"), calls)
        assertMenuClosed("after the switch was chosen")
    }

    @Test
    fun theSwitchOfASettingThatDoesNotFollowItsCurveTurnsItOn() = runComposeUiTest {
        automation = withCurve(on = false)
        setControl(Kind.KNOB)
        hold()
        lift()
        onNodeWithTag(SWITCH).assertTextEquals(AutomationCopy.turnOn).assertIsEnabled().performClick()
        waitForIdle()
        assertEquals(listOf("setOn($target, true)"), calls)
        assertMenuClosed("after the switch was chosen")
    }

    /** Spec FR-044: "Clear automation" is reported with the control's setting, whether the setting follows its curve or not. */
    @Test
    fun clearAutomationIsReportedWithTheControlsSetting() = runComposeUiTest {
        automation = withCurve(on = false)
        setControl(Kind.KNOB)
        hold()
        lift()
        onNodeWithTag(CLEAR).assertTextEquals(AutomationCopy.clearAutomation).assertIsEnabled().performClick()
        waitForIdle()
        assertEquals(listOf("clear($target)"), calls)
        assertMenuClosed("after \"Clear automation\" was chosen")
    }

    /** A setting without a curve has nothing to switch and nothing to clear: its menu is the two entries alone. */
    @Test
    fun aSettingWithoutACurveOffersNeitherTheSwitchNorClearAutomation() = runComposeUiTest {
        setControl(Kind.KNOB)
        hold()
        lift()
        assertMenuOpen("after a held touch on a control whose setting has no curve")
        assertEquals(0, onAllNodesWithTagCount(SWITCH), "the switch of a setting without a curve")
        assertEquals(0, onAllNodesWithTagCount(CLEAR), "\"Clear automation\" of a setting without a curve")
    }

    /** Spec FR-038: while a count-in or a take runs no curve is cleared, and a setting is still switched off and on. */
    @Test
    fun whileATakeRunsTheSwitchKeepsWorkingAndClearAutomationIsUnavailable() = runComposeUiTest {
        automation = withCurve(on = true)
        locked = true
        setControl(Kind.KNOB)
        hold()
        lift()
        onNodeWithTag(CLEAR).assertTextEquals(AutomationCopy.clearAutomation).assertIsNotEnabled()
        onNodeWithTag(CLEAR).performClick()
        waitForIdle()
        assertTrue(calls.none { it.startsWith("clear") }, "a curve was cleared during a take: $calls")
        onNodeWithTag(SWITCH).assertTextEquals(AutomationCopy.turnOff).assertIsEnabled().performClick()
        waitForIdle()
        assertEquals(listOf("setOn($target, false)"), calls)
    }

    // --- The hand and the mark (FR-039, FR-041) ---------------------------------------------------------------------------

    /**
     * Spec FR-041: a hand that moves a control whose setting follows its curve takes the setting over. A touch held
     * still to ask for the menu is no such hand: on a fader, a knob and a slider it reports no value while it is held,
     * when it lifts or when an entry is chosen, also while the project plays. The touch lands away from the middle,
     * where a slider would jump to a tap.
     */
    @Test
    fun aTouchHeldStillOnAControlThatFollowsItsCurveReportsNoValue() = runComposeUiTest {
        automation = withCurve(on = true)
        playing = true
        setControl(Kind.FADER)
        for (each in Kind.entries) {
            change(each)
            val before = value
            onNodeWithTag(CONTROL).performTouchInput { down(Offset(width * FAR_ALONG, centerY)) }
            mainClock.advanceTimeBy(longPress + HOLD_SLACK_MS)
            waitForIdle()
            assertMenuOpen("after a touch held still on the $kind")
            assertEquals(0, moves, "the held touch reported a value on the $kind")

            lift()
            assertEquals(0, moves, "the lift of the held touch reported a value on the $kind")
            onNodeWithTag(SHOW).performClick()
            waitForIdle()
            assertEquals(0, moves, "choosing an entry reported a value on the $kind")
            assertEquals(before, value, "the $kind was moved by a touch that never moved")
            assertEquals(listOf("show($target)"), calls, "on the $kind")
        }
    }

    /**
     * Spec FR-039: a setting that keeps its curve and does not follow it, as after a hand took it over (FR-041), is
     * marked with a ring where one that follows its curve is marked with a dot. The middle of the mark is the control
     * as it is drawn without a mark under a ring, and is drawn over under a dot.
     */
    @Test
    fun whileItsAutomationIsOffAControlIsMarkedWithARingAndNotADot() = runComposeUiTest {
        setControl(Kind.FADER)
        val plain = onNodeWithTag(WRAPPER).captureToImage().toPixelMap()

        automation = withCurve(on = false)
        waitForIdle()
        val ring = drawnInTheCorner(plain, onNodeWithTag(WRAPPER).captureToImage().toPixelMap())
        assertTrue(ring.isNotEmpty(), "a control whose automation is off carries no mark")
        assertTrue(markMiddle() !in ring, "the mark of a control whose automation is off is filled: a dot, not a ring")

        automation = withCurve(on = true)
        waitForIdle()
        val dot = drawnInTheCorner(plain, onNodeWithTag(WRAPPER).captureToImage().toPixelMap())
        assertTrue(markMiddle() in dot, "the mark of a control that follows its curve is hollow")
    }

    /**
     * What a mark drew in the wrapper's top-start corner, where the mark stands with its inset around it: every pixel
     * of [marked] that differs from the same control's [plain] capture, as x to y.
     */
    private fun drawnInTheCorner(plain: PixelMap, marked: PixelMap): List<Pair<Int, Int>> {
        val corner = with(pixelDensity) { (AutomationMarkDefaults.Inset * 2 + AutomationMarkDefaults.Size).roundToPx() }
        val drawn = mutableListOf<Pair<Int, Int>>()
        for (y in 0 until minOf(corner, plain.height, marked.height)) {
            for (x in 0 until minOf(corner, plain.width, marked.width)) {
                if (marked[x, y].distanceTo(plain[x, y]) > MARK_TOLERANCE) drawn += x to y
            }
        }
        return drawn
    }

    /** The pixel at the middle of a mark in the top-start corner: inside a ring's line, and under a dot. */
    private fun markMiddle(): Pair<Int, Int> {
        val at = with(pixelDensity) { (AutomationMarkDefaults.Inset + AutomationMarkDefaults.Size / 2).toPx() }.roundToInt()
        return at to at
    }

    // --- The ring of an armed setting (FR-039) ---------------------------------------------------------------------------

    @Test
    fun anArmedControlIsRingedInTheRecordColourAndKeepsItsBounds() = runComposeUiTest {
        setControl(Kind.FADER)
        val control = onNodeWithTag(CONTROL).getUnclippedBoundsInRoot()
        val wrapper = onNodeWithTag(WRAPPER).getUnclippedBoundsInRoot()
        assertEquals(control, wrapper, "the wrapper is not its control's size")
        val plain = edgeOf(WRAPPER)

        automation = ControlAutomationUi(target, armed = true)
        waitForIdle()
        assertEquals(control, onNodeWithTag(CONTROL).getUnclippedBoundsInRoot(), "arming moved or resized the control")
        assertEquals(wrapper, onNodeWithTag(WRAPPER).getUnclippedBoundsInRoot(), "arming moved or resized the wrapper")
        val ringed = edgeOf(WRAPPER)
        assertTrue(ringed.distanceTo(record) < NEAR, "no ring in the record colour around an armed control: $ringed for $record")
        assertTrue(plain.distanceTo(record) > NEAR, "a control that is not armed is ringed: $plain")
    }

    /** The pixel in the middle of the node's top edge, a pixel in: on the ring's line, away from its rounded corners. */
    private fun ComposeUiTest.edgeOf(tag: String): Color {
        val pixels = onNodeWithTag(tag).captureToImage().toPixelMap()
        return pixels[pixels.width / 2, 1]
    }

    // --- The grip --------------------------------------------------------------------------------------------------------

    @Test
    fun anArmedControlReportsItsFirstPointerDownAndItsLastUpAndTakesNothing() = runComposeUiTest {
        automation = ControlAutomationUi(target, armed = true)
        playing = true
        setControl(Kind.FADER)
        val before = value

        onNodeWithTag(CONTROL).performTouchInput { down(0, center) }
        waitForIdle()
        assertEquals(listOf("grip($target)"), calls)

        onNodeWithTag(CONTROL).performTouchInput {
            moveBy(0, Offset(0f, -(slop * 2)))
            moveBy(0, Offset(0f, -(slop * 2)))
        }
        waitForIdle()
        assertTrue(value != before && moves > 0, "the grip watch took the finger from the fader")

        // A second finger joins and the first leaves: the control is still held.
        onNodeWithTag(CONTROL).performTouchInput { down(1, center + Offset(4f, 4f)) }
        onNodeWithTag(CONTROL).performTouchInput { up(0) }
        waitForIdle()
        assertEquals(listOf("grip($target)"), calls, "a second finger is no second grip, and the first one's lift no release")

        onNodeWithTag(CONTROL).performTouchInput { up(1) }
        waitForIdle()
        assertEquals(listOf("grip($target)", "release($target)"), calls)
    }

    /** A mouse grips with its primary button alone: its secondary button is the menu's, also on an armed control while the project plays. */
    @Test
    fun withAMouseAPrimaryPressOnAnArmedControlIsAGripAndASecondaryPressIsNone() = runComposeUiTest {
        automation = ControlAutomationUi(target, armed = true)
        playing = true
        setControl(Kind.FADER)

        onNodeWithTag(CONTROL).performMouseInput {
            moveTo(center)
            press()
        }
        waitForIdle()
        assertEquals(listOf("grip($target)"), calls)

        onNodeWithTag(CONTROL).performMouseInput { release() }
        waitForIdle()
        assertEquals(listOf("grip($target)", "release($target)"), calls)

        calls.clear()
        onNodeWithTag(CONTROL).performMouseInput { rightClick(center) }
        waitForIdle()
        // The press did reach the control: it opened the control's menu, and it was no grip.
        assertMenuOpen("after a secondary click on an armed control")
        assertTrue(calls.isEmpty(), "a secondary press on an armed control reported $calls")
    }

    @Test
    fun aControlThatIsNotArmedReportsNoGrip() = runComposeUiTest {
        setControl(Kind.KNOB)
        onNodeWithTag(CONTROL).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(slop * 3)))
            up()
        }
        waitForIdle()
        assertTrue(calls.isEmpty(), "a control that is not armed reported $calls")
        assertTrue(moves > 0, "the knob did not turn")
    }

    @Test
    fun aControlThatLeavesTheScreenUnderAHandReportsTheRelease() = runComposeUiTest {
        automation = ControlAutomationUi(target, armed = true)
        kind = Kind.KNOB
        var shown by mutableStateOf(true)
        setContent {
            TembraTheme {
                Box(Modifier.size(280.dp, 420.dp).padding(24.dp)) {
                    if (shown) Wrapped()
                }
            }
        }
        waitForIdle()
        onNodeWithTag(CONTROL).performTouchInput { down(center) }
        waitForIdle()
        assertEquals(listOf("grip($target)"), calls)

        shown = false
        waitForIdle()
        assertEquals(listOf("grip($target)", "release($target)"), calls)
        // The finger is still down, on a control that is gone: lifted, so that the test leaves no pointer behind.
        onRoot().performTouchInput { up() }
    }

    // --- The master's controls (FR-006, FR-008, FR-010) --------------------------------------------------------------------

    private val masterVolume: AutomationTarget = AutomationTarget.MasterVolume

    /** The volumes the master's control under test reported. */
    private val volumes = mutableListOf<Int>()

    /** The mixer's master strip as [master] gives it, with the test's commands for its fader's menu. */
    private fun ComposeUiTest.setMasterStrip(master: () -> MasterUi = { MasterUi() }) {
        setContent {
            TembraTheme {
                longPress = LocalViewConfiguration.current.longPressTimeoutMillis
                record = TembraTheme.daw.record
                val feed = MeterFeed(
                    levels = remember { MixSnapshot() },
                    tick = rememberFrameTick(active = true),
                    mirror = remember { MixerLevelMirror() },
                    inputTelemetry = remember { InputTelemetry { _, _ -> } },
                )
                val controls = remember { ControlAutomation(callbacks) }
                Box(Modifier.height(520.dp)) {
                    MasterStrip(master = master(), callbacks = TimelineCallbacks.None.copy(onMasterVolume = { volumes += it }), feed = feed, controls = controls)
                }
            }
        }
        waitForIdle()
    }

    /**
     * The transport bar, [width] wide, with the test's commands for its master volume's menu. Pinned to the window's top
     * start: a bar wider than a phone's window still has its master volume on screen, the speaker button's pop-up opens
     * below the bar, and a menu has the room to open below and to the right of the touch, as in the cases above.
     */
    private fun ComposeUiTest.setBar(width: Dp) {
        setContent {
            TembraTheme {
                longPress = LocalViewConfiguration.current.longPressTimeoutMillis
                val controls = remember { ControlAutomation(callbacks) }
                val intents = remember { TransportCallbacks.None.copy(onMasterVolume = { volumes += it }) }
                Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredWidth(width)) {
                    TransportBar(
                        state = TransportUiState(hasProject = true, master = ControlAutomationUi(masterVolume)),
                        callbacks = intents,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        controls = controls,
                    )
                }
            }
        }
        waitForIdle()
    }

    /** A finger goes down on the middle of the node tagged [tag], stays for the long-press time and a little more, and lifts. */
    private fun ComposeUiTest.holdAndLift(tag: String) {
        onNodeWithTag(tag).performTouchInput { down(center) }
        mainClock.advanceTimeBy(longPress + HOLD_SLACK_MS)
        waitForIdle()
        onNodeWithTag(tag).performTouchInput { up() }
        waitForIdle()
    }

    /**
     * The master's fader stands in its own menu as a track's fader does. The master strip takes no secondary press
     * itself, so its fader takes its own.
     */
    @Test
    fun theMasterStripsFaderOpensItsMenuAndShowAutomationAsksForTheMasterVolume() = runComposeUiTest {
        setMasterStrip()
        assertMenuClosed("before any touch on the master's fader")
        holdAndLift(MixerTestTags.MASTER_FADER)
        assertMenuOpen("after a touch held still on the master's fader")
        onNodeWithTag(SHOW).assertTextEquals(AutomationCopy.showAutomation)
        onNodeWithTag(SHOW).performClick()
        waitForIdle()
        assertEquals(listOf("show($masterVolume)"), calls)
        assertMenuClosed("after an entry was chosen on the master's fader")

        calls.clear()
        onNodeWithTag(MixerTestTags.MASTER_FADER).performMouseInput { rightClick(center) }
        waitForIdle()
        assertMenuOpen("after a secondary click on the master's fader")
        onNodeWithTag(RECORD).performClick()
        waitForIdle()
        assertEquals(listOf("arm($masterVolume, true)"), calls)
        assertTrue(volumes.isEmpty(), "asking for the fader's menu moved the master volume: $volumes")
    }

    /** Spec FR-039: armed, the master's fader is ringed in the record colour as a track's is, and nothing of it moves. */
    @Test
    fun theMastersArmedFaderIsRingedAndKeepsItsBounds() = runComposeUiTest {
        var master by mutableStateOf(MasterUi())
        setMasterStrip { master }
        val fader = onNodeWithTag(MixerTestTags.MASTER_FADER).getUnclippedBoundsInRoot()
        val plain = edgeOf(MixerTestTags.MASTER_FADER)

        master = MasterUi(volume = ControlAutomationUi(masterVolume, armed = true))
        waitForIdle()
        assertEquals(fader, onNodeWithTag(MixerTestTags.MASTER_FADER).getUnclippedBoundsInRoot(), "arming moved or resized the master's fader")
        val ringed = edgeOf(MixerTestTags.MASTER_FADER)
        assertTrue(ringed.distanceTo(record) < NEAR, "no ring in the record colour around the master's armed fader: $ringed for $record")
        assertTrue(plain.distanceTo(record) > NEAR, "a master's fader that is not armed is ringed: $plain")
    }

    /** From 600 dp the bar's slider is inline: a secondary click and a held touch open its menu, and neither sets a volume. */
    @Test
    fun theWideBarsSliderOpensItsMenuAndShowAutomationAsksForTheMasterVolume() = runComposeUiTest {
        setBar(WIDE_BAR)
        assertMenuClosed("before any touch on the bar's slider")
        onNodeWithTag(PerfAnchors.TRANSPORT_MASTER).performMouseInput { rightClick(center) }
        waitForIdle()
        assertMenuOpen("after a secondary click on the bar's slider")
        onNodeWithTag(RECORD).performClick()
        waitForIdle()
        assertEquals(listOf("arm($masterVolume, true)"), calls)

        calls.clear()
        holdAndLift(PerfAnchors.TRANSPORT_MASTER)
        assertMenuOpen("after a touch held still on the bar's slider")
        onNodeWithTag(SHOW).performClick()
        waitForIdle()
        assertEquals(listOf("show($masterVolume)"), calls)
        assertMenuClosed("after an entry was chosen on the bar's slider")
        assertTrue(volumes.isEmpty(), "asking for the slider's menu set a master volume: $volumes")
    }

    /**
     * A phone's bar has the slider in the speaker button's pop-up: a touch held still on it opens the same menu there,
     * and the pop-up closes when "Show automation" is chosen, since it would stand over the lane it asked for.
     */
    @Test
    fun inThePhoneBarsPopUpTheSliderOpensItsMenuAndShowAutomationClosesThePopUp() = runComposeUiTest {
        setBar(PHONE_BAR)
        onNodeWithTag(PerfAnchors.TRANSPORT_MASTER_BUTTON).performClick()
        waitForIdle()
        assertEquals(1, onAllNodesWithTagCount(MASTER_POPUP_TAG), "the speaker button opened no pop-up")

        holdAndLift(PerfAnchors.TRANSPORT_MASTER)
        assertMenuOpen("after a touch held still on the pop-up's slider")
        assertTrue(volumes.isEmpty(), "the held touch set a master volume: $volumes")
        assertEquals(1, onAllNodesWithTagCount(MASTER_POPUP_TAG), "the pop-up closed under its slider's menu")

        onNodeWithTag(SHOW).performClick()
        waitForIdle()
        assertEquals(listOf("show($masterVolume)"), calls)
        assertMenuClosed("after \"Show automation\" was chosen in the pop-up")
        assertEquals(0, onAllNodesWithTagCount(MASTER_POPUP_TAG), "the pop-up stayed open over the lane its menu asked for")
        assertTrue(volumes.isEmpty(), "choosing an entry set a master volume: $volumes")
    }

    /** "Record moves" is the way to a hand on the slider: the pop-up stays open for it. */
    @Test
    fun recordMovesChosenInThePopUpLeavesItOpen() = runComposeUiTest {
        setBar(PHONE_BAR)
        onNodeWithTag(PerfAnchors.TRANSPORT_MASTER_BUTTON).performClick()
        waitForIdle()
        holdAndLift(PerfAnchors.TRANSPORT_MASTER)
        onNodeWithTag(RECORD).performClick()
        waitForIdle()
        assertEquals(listOf("arm($masterVolume, true)"), calls)
        assertMenuClosed("after \"Record moves\" was chosen in the pop-up")
        assertEquals(1, onAllNodesWithTagCount(MASTER_POPUP_TAG), "the pop-up closed for an entry that asks for a hand on its slider")
    }

    private companion object {
        const val WRAPPER = "test.control.wrapper"
        const val CONTROL = "test.control"
        const val OWNER = "test.owner"
        const val ELSEWHERE = "test.owner.elsewhere"
        val SHOW = AutomationTestTags.controlMenuEntry("show")
        val RECORD = AutomationTestTags.controlMenuEntry("record")
        val SWITCH = AutomationTestTags.controlMenuEntry("switch")
        val CLEAR = AutomationTestTags.controlMenuEntry("clear")

        /** What a held touch waits beyond the long-press time before the menu is looked for. */
        const val HOLD_SLACK_MS = 100L

        /** How far along the slider's track a touch lands that is away from the handle of a value in the middle. */
        const val FAR_ALONG = 0.85f

        /** The slider's lowest value, which the test's 0…1 value is scaled by. */
        const val SLIDER_DB = -40f

        /** How near the record colour a pixel of the ring is, and how far from it one that is not. */
        const val NEAR = 0.2f

        /** Two captures of the same drawing agree to well within this distance in colour; a mark's pixels differ by more. */
        const val MARK_TOLERANCE = 0.1f

        /** What a row's edge may be off by after the layout's rounding to whole pixels. */
        val EDGE = 0.5.dp

        /** A phone's transport bar, whose master volume is the speaker button, and a bar wide enough for the inline slider. */
        val PHONE_BAR = 360.dp
        val WIDE_BAR = 640.dp
    }
}
