package audio.tembra.ui.pads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepAddress
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.ROOT_TAG as TRANSPORT_ROOT
import audio.tembra.ui.transport.TransportCallbacks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A pattern longer than one bar, shown one bar at a time (feature 014, T107; contracts/pads-ui.md §4, §5, §9; spec
 * FR-034, FR-035): the bar chips "1", "2" (to "4") above the transport bar in both forms and none for one bar, the bar
 * on show selected and chosen by a tap, the sounding bar's chip outlined from the telemetry in the frames that draw it,
 * the steps named within their bar, and Follow, which turns the bar on show to the sounding one once a bar and never
 * while a pointer is down on the steps.
 *
 * The tempo is 120: a 4/4 bar lasts two seconds, so a scripted position in seconds names its bar.
 */
@OptIn(ExperimentalTestApi::class)
class PadsBarsTest {

    private var size by mutableStateOf(DpSize(360.dp, 740.dp))
    private var bars by mutableIntStateOf(2)
    private var barOnShow by mutableIntStateOf(0)
    private var follow by mutableStateOf(false)
    private var seconds = 0.1
    private var playhead = Color.Unspecified
    private var hostDensity = 1f
    private val asked = mutableListOf<Int>()

    /** A pattern of [bars] bars with a kick on the first step of every bar and a snare on step 5 of the second. */
    private fun pattern(bars: Int): Pattern = (0 until bars).fold(Pattern.empty(bars)) { pattern, bar ->
        pattern.with(StepAddress(DrumSound.Kick, bar, 0), HitLevel.Normal)
    }.let { if (bars > 1) it.with(StepAddress(DrumSound.Snare, 1, 4), HitLevel.Accent) else it }

    private fun ComposeUiTest.setScreen(playing: Boolean = false, windowWidth: WindowWidth = WindowWidth.Compact) {
        val telemetry: TransportTelemetry = if (playing) PadsFixtures.playingAt { seconds } else ScriptedTransportTelemetry.stopped(0.0)
        setContent {
            TembraTheme {
                playhead = TembraTheme.daw.playhead
                PadsHost(size, onDensity = { hostDensity = it }) {
                    val pattern = pattern(bars)
                    val state = PadsFixtures.sequencer(pattern, bar = barOnShow.coerceAtMost(bars - 1), playing = playing).copy(follow = follow)
                    val callbacks = remember {
                        PadsCallbacks(onBar = { bar ->
                            asked += bar
                            barOnShow = bar
                        })
                    }
                    PadsScreenContent(
                        state = state,
                        callbacks = callbacks,
                        transportCallbacks = TransportCallbacks.None,
                        telemetry = telemetry,
                        windowWidth = windowWidth,
                        shortWindow = size.height < 480.dp,
                    )
                }
            }
        }
    }

    private fun chip(bar: Int) = PadsTestTags.bar(bar)

    // --- The chips ---------------------------------------------------------------------------------------------------

    @Test
    fun aPatternOfOneBarHasNoChipsAndLongerOnesHaveOneForEachBar() = runComposeUiTest {
        bars = 1
        setScreen()
        onNodeWithTag(chip(0)).assertDoesNotExist()
        for (count in listOf(2, 4)) {
            bars = count
            waitForIdle()
            for (bar in 0 until count) {
                onNodeWithTag(chip(bar)).assertIsDisplayed().assertTextEquals("${bar + 1}")
            }
            onNodeWithTag(chip(count)).assertDoesNotExist()
        }
    }

    @Test
    fun theChipsStandAboveTheTransportBarInBothFormsWithTheBarOnShowSelected() = runComposeUiTest {
        bars = 4
        barOnShow = 2
        setScreen()
        for (at in listOf(DpSize(360.dp, 740.dp), DpSize(1280.dp, 800.dp))) {
            size = at
            waitForIdle()
            val transport = boundsOf(TRANSPORT_ROOT)
            val steps = boundsOf(PadsTestTags.STEPS)
            for (bar in 0 until 4) {
                val bounds = boundsOf(chip(bar))
                assertTrue(bounds.bottom <= transport.top + 0.5f, "chip ${bar + 1} at $bounds is not above the transport bar at $transport in $at")
                assertTrue(bounds.top >= steps.bottom - 0.5f, "chip ${bar + 1} at $bounds is not under the steps at $steps in $at")
                assertTrue(bounds.width >= 44 * hostDensity - 1f && bounds.height >= 44 * hostDensity - 1f, "chip ${bar + 1} is ${bounds.size} px, under 44 dp")
                onNodeWithTag(chip(bar)).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            }
            onNodeWithTag(chip(2)).assertIsSelected()
            onNodeWithTag(chip(0)).assertIsNotSelected()
        }
    }

    @Test
    fun aChipsTapAsksForItsBarAndTheStepsAreNamedWithinTheBar() = runComposeUiTest {
        bars = 2
        setScreen()
        onNodeWithTag(PadsTestTags.step(DrumSound.Kick, 4)).assertContentDescriptionEquals("Kick, bar 1, step 5 of 16")
        onNodeWithTag(chip(1)).performClick()
        waitForIdle()
        assertEquals(listOf(1), asked)
        onNodeWithTag(chip(1)).assertIsSelected()
        onNodeWithTag(PadsTestTags.step(DrumSound.Kick, 4)).assertContentDescriptionEquals("Kick, bar 2, step 5 of 16")
        onNodeWithTag(chip(1)).performClick()
        waitForIdle()
        assertEquals(listOf(1), asked, "the bar on show is not asked for again")
    }

    @Test
    fun theSoundingBarsChipIsOutlinedFromTheTelemetryInTheFramesThatDrawIt() = runComposeUiTest {
        bars = 2
        mainClock.autoAdvance = false
        setScreen(playing = true)
        val dp = hostDensity
        fun outlined(bar: Int) = outlinedIn(onRoot().captureToImage(), PadsTestTags.barSurface(bar), playhead, dp, useUnmergedTree = true)
        seconds = 0.6 // bar 1
        mainClock.advanceTimeByFrame()
        assertTrue(outlined(0), "the first bar sounds")
        assertFalse(outlined(1))
        seconds = 2.6 // bar 2
        mainClock.advanceTimeByFrame()
        assertFalse(outlined(0))
        assertTrue(outlined(1), "the second bar sounds")
        onNodeWithTag(chip(0)).assertIsSelected() // the bar on show stays: Follow is off
        assertEquals(emptyList(), asked)
    }

    @Test
    fun atAPhonesSizeTheChipsThePadsTheOverviewTheStepsAndTheTransportBarAreAllOnShow() = runComposeUiTest {
        bars = 2
        setScreen()
        val root = boundsOf(PadsTestTags.ROOT)
        val visible = buildList {
            add(PadsTestTags.OVERVIEW)
            add(TRANSPORT_ROOT)
            for (sound in DrumSound.entries) add(PadsTestTags.sound(sound))
            for (step in 0 until 16) add(PadsTestTags.step(DrumSound.Kick, step))
            add(chip(0))
            add(chip(1))
        }
        for (tag in visible) {
            val bounds = boundsOf(tag)
            assertTrue(bounds.top >= root.top - 0.5f && bounds.bottom <= root.bottom + 0.5f, "$tag at $bounds lies outside $root")
            onNodeWithTag(tag).assertIsDisplayed()
        }
    }

    // --- Follow ------------------------------------------------------------------------------------------------------

    @Test
    fun withFollowOnTheBarOnShowTurnsWithTheSoundOnceABar() = runComposeUiTest {
        bars = 4
        follow = true
        mainClock.autoAdvance = false
        setScreen(playing = true)
        seconds = 0.6
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(emptyList(), asked, "the sounding bar is on show")
        seconds = 2.6
        repeat(3) { mainClock.advanceTimeByFrame() }
        seconds = 3.1
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(listOf(1), asked, "once a bar, not once a frame")
        onNodeWithTag(chip(1)).assertIsSelected()
    }

    @Test
    fun followTurnsNoBarWhileAPointerIsDownOnTheStepsAndCatchesUpWhenItLifts() = runComposeUiTest {
        bars = 4
        follow = true
        mainClock.autoAdvance = false
        setScreen(playing = true)
        seconds = 0.6
        repeat(2) { mainClock.advanceTimeByFrame() }
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput { down(stepCentre(6)) }
        seconds = 2.6
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(emptyList(), asked, "the finger is down on the steps")
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput { up() }
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertEquals(listOf(1), asked)
    }

    @Test
    fun withFollowOffNoBarIsAskedForAndTurnedOnItShowsTheSoundingBar() = runComposeUiTest {
        bars = 2
        mainClock.autoAdvance = false
        setScreen(playing = true)
        seconds = 2.6
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(emptyList(), asked, "Follow is off")
        follow = true
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(listOf(1), asked, "turned on, it shows the sounding bar")
    }
}
