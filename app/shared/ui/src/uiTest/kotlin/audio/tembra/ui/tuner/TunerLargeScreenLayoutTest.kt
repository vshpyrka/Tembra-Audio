package audio.tembra.ui.tuner

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import audio.tembra.core.tuner.TunerMode
import audio.tembra.engine.AudioState
import audio.tembra.ui.designsystem.largeFonts
import audio.tembra.ui.platform.MicrophonePermissionStatus
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The stacked and wide forms of the tuner take the phone's two touches: the audio-state pill in a strip across the
 * Auto Listen card's top (so the selector bar is instrument and mode only), and the mode card that fades in over the
 * one it replaces instead of being swapped.
 */
@OptIn(ExperimentalTestApi::class)
class TunerLargeScreenLayoutTest {

    private val telemetry = ScriptedTelemetry()
    private val callbacks = TunerCallbacks.None

    private val listening = TunerUiState(loaded = true, microphone = MicrophonePermissionStatus.Granted, audio = AudioState.Listening)
    private val byEar = TunerUiState(loaded = true, microphone = MicrophonePermissionStatus.Granted, mode = TunerMode.ByEar)

    private val stacked = DpSize(700.dp, 1000.dp)
    private val wide = DpSize(1200.dp, 900.dp)

    private fun ComposeUiTest.setScreen(
        initial: TunerUiState,
        layout: TunerLayout,
        size: DpSize,
        fontScale: Float? = null,
        reduceMotion: Boolean = false,
    ): (TunerUiState) -> Unit {
        var state by mutableStateOf(initial)
        setContent {
            TembraTheme {
                val motion = if (reduceMotion) TembraTheme.motion.copy(reduceMotion = true) else TembraTheme.motion
                CompositionLocalProvider(
                    LocalTembraMotion provides motion,
                    LocalDensity provides (if (fontScale == null) LocalDensity.current else largeFonts(fontScale)),
                ) {
                    Box(modifier = Modifier.requiredSize(size)) {
                        TunerScreenContent(state = state, callbacks = callbacks, telemetry = telemetry, layout = layout)
                    }
                }
            }
        }
        waitForIdle()
        return { next -> state = next; waitForIdle() }
    }

    /** Like [setScreen], then pauses the clock so a switch to the next state can be stepped by hand. */
    private fun ComposeUiTest.pausedSwitch(from: TunerUiState, layout: TunerLayout, size: DpSize, reduceMotion: Boolean = false): (TunerUiState) -> Unit {
        var state by mutableStateOf(from)
        setContent {
            TembraTheme {
                val motion = if (reduceMotion) TembraTheme.motion.copy(reduceMotion = true) else TembraTheme.motion
                CompositionLocalProvider(LocalTembraMotion provides motion) {
                    Box(modifier = Modifier.requiredSize(size)) {
                        TunerScreenContent(state = state, callbacks = callbacks, telemetry = telemetry, layout = layout)
                    }
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        return { next -> state = next }
    }

    private fun ComposeUiTest.bounds(tag: String): DpRect = onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun DpRect.middle(): Float = (top.value + bottom.value) / 2

    private fun DpRect.intersects(other: DpRect): Boolean = left < other.right && other.left < right && top < other.bottom && other.top < bottom

    private fun ComposeUiTest.thePillSitsInTheTopRightOfTheMeterCardAboveTheMeter(layout: TunerLayout, size: DpSize) {
        setScreen(listening, layout, size)
        val card = bounds("tuner.autoListen")
        val pill = bounds("tuner.pill")
        val meter = bounds("tuner.meter")
        assertTrue(pill.left >= card.left && pill.right <= card.right && pill.top >= card.top, "$layout: the pill $pill is outside the card $card")
        assertTrue(card.right - pill.right < card.width / 4, "$layout: the pill $pill is not at the card's right $card")
        assertTrue(pill.top - card.top < card.height / 4, "$layout: the pill $pill is not at the card's top $card")
        assertTrue(pill.bottom <= meter.top, "$layout: the pill $pill is not above the meter $meter")
        val bar = bounds("tuner.mode")
        assertTrue(!pill.intersects(bar) && pill.top >= bar.bottom, "$layout: the pill $pill is in the selector bar ($bar)")
    }

    @Test
    fun thePillSitsInTheTopRightOfTheMeterCardAboveTheMeterStacked() = runComposeUiTest { thePillSitsInTheTopRightOfTheMeterCardAboveTheMeter(TunerLayout.Stacked, stacked) }

    @Test
    fun thePillSitsInTheTopRightOfTheMeterCardAboveTheMeterWide() = runComposeUiTest { thePillSitsInTheTopRightOfTheMeterCardAboveTheMeter(TunerLayout.Wide, wide) }

    private fun ComposeUiTest.theMeterDoesNotMoveWhenTheMicrophoneStartsListening(layout: TunerLayout, size: DpSize) {
        val update = setScreen(listening.copy(audio = AudioState.Idle), layout, size)
        onNodeWithTag("tuner.pill").assertDoesNotExist()
        val before = bounds("tuner.meter")
        update(listening)
        onNodeWithTag("tuner.pill").assertExists()
        assertEquals(before, bounds("tuner.meter"), "$layout: the meter moved")
    }

    @Test
    fun theMeterDoesNotMoveWhenTheMicrophoneStartsListeningStacked() = runComposeUiTest { theMeterDoesNotMoveWhenTheMicrophoneStartsListening(TunerLayout.Stacked, stacked) }

    @Test
    fun theMeterDoesNotMoveWhenTheMicrophoneStartsListeningWide() = runComposeUiTest { theMeterDoesNotMoveWhenTheMicrophoneStartsListening(TunerLayout.Wide, wide) }

    private fun ComposeUiTest.theByEarCardShowsNoPillWhileATonePlays(layout: TunerLayout, size: DpSize) {
        val update = setScreen(byEar, layout, size)
        val stringsBefore = bounds("tuner.strings")
        val cardBefore = bounds("tuner.card.VI")
        update(byEar.copy(audio = AudioState.Tone))
        onNodeWithTag("tuner.pill").assertDoesNotExist()
        assertEquals(stringsBefore, bounds("tuner.strings"), "$layout: the string count moved")
        assertEquals(cardBefore, bounds("tuner.card.VI"), "$layout: a string card moved")
    }

    @Test
    fun theByEarCardShowsNoPillWhileATonePlaysStacked() = runComposeUiTest { theByEarCardShowsNoPillWhileATonePlays(TunerLayout.Stacked, stacked) }

    @Test
    fun theByEarCardShowsNoPillWhileATonePlaysWide() = runComposeUiTest { theByEarCardShowsNoPillWhileATonePlays(TunerLayout.Wide, wide) }

    @Test
    fun theWideBarHoldsInstrumentAtTheStartAndModeAtTheEnd() = runComposeUiTest {
        setScreen(listening, TunerLayout.Wide, wide)
        val instrument = bounds("tuner.instrument")
        val mode = bounds("tuner.mode")
        assertTrue(abs(instrument.middle() - mode.middle()) < 1f, "instrument $instrument and mode $mode are not on one row")
        assertTrue(instrument.right <= mode.left, "instrument $instrument is not before mode $mode")
        assertTrue(bounds("tuner.autoListen").right - mode.right < 40.dp, "the mode control $mode is not at the row's end")
    }

    @Test
    fun stackedInstrumentAndModeShareOneRowAt600Dp() = runComposeUiTest {
        setScreen(listening, TunerLayout.Stacked, DpSize(600.dp, 1000.dp))
        val instrument = bounds("tuner.instrument")
        val mode = bounds("tuner.mode")
        assertTrue(abs(instrument.middle() - mode.middle()) < 1f, "instrument $instrument and mode $mode are not on one row")
        assertTrue(instrument.right <= mode.left, "instrument $instrument overlaps mode $mode")
    }

    @Test
    fun stackedBarWrapsWithoutOverlapAtTheLargestFont() = runComposeUiTest {
        setScreen(listening, TunerLayout.Stacked, DpSize(600.dp, 1000.dp), fontScale = 2f)
        assertTrue(!bounds("tuner.instrument").intersects(bounds("tuner.mode")), "instrument and mode overlap at font scale 2")
        assertTrue(!bounds("tuner.mode").intersects(bounds("tuner.autoListen")), "the bar overlaps the card at font scale 2")
    }

    private fun ComposeUiTest.theModeCardsOverlapWhileSwitchingBothWays(layout: TunerLayout, size: DpSize) {
        val set = pausedSwitch(listening, layout, size)
        for ((to, gone, stays) in listOf(Triple(byEar, "tuner.autoListen", "tuner.byEar"), Triple(listening, "tuner.byEar", "tuner.autoListen"))) {
            set(to)
            mainClock.advanceTimeBy(100)
            onNodeWithTag("tuner.autoListen").assertExists()
            onNodeWithTag("tuner.byEar").assertExists()
            assertEquals(bounds("tuner.autoListen"), bounds("tuner.byEar"), "$layout at 100 ms: the cards do not fill one box")
            mainClock.autoAdvance = true
            waitForIdle()
            onNodeWithTag(gone).assertDoesNotExist()
            onNodeWithTag(stays).assertExists()
            mainClock.autoAdvance = false
        }
    }

    @Test
    fun theModeCardsOverlapWhileSwitchingBothWaysStacked() = runComposeUiTest { theModeCardsOverlapWhileSwitchingBothWays(TunerLayout.Stacked, stacked) }

    @Test
    fun theModeCardsOverlapWhileSwitchingBothWaysWide() = runComposeUiTest { theModeCardsOverlapWhileSwitchingBothWays(TunerLayout.Wide, wide) }

    private fun ComposeUiTest.reducedMotionSwitchesTheModeCardAtOnce(layout: TunerLayout, size: DpSize) {
        val set = pausedSwitch(listening, layout, size, reduceMotion = true)
        set(byEar)
        // One frame starts the zero-length transition and the next one retires the outgoing card.
        mainClock.advanceTimeBy(32)
        onNodeWithTag("tuner.byEar").assertExists()
        onNodeWithTag("tuner.autoListen").assertDoesNotExist()
        mainClock.autoAdvance = true
    }

    @Test
    fun reducedMotionSwitchesTheModeCardAtOnceStacked() = runComposeUiTest { reducedMotionSwitchesTheModeCardAtOnce(TunerLayout.Stacked, stacked) }

    @Test
    fun reducedMotionSwitchesTheModeCardAtOnceWide() = runComposeUiTest { reducedMotionSwitchesTheModeCardAtOnce(TunerLayout.Wide, wide) }

    private fun ComposeUiTest.theLeavingAutoListenCardHoldsStillWhileByEarFadesIn(layout: TunerLayout, size: DpSize) {
        val set = pausedSwitch(listening, layout, size)
        val tags = listOf("tuner.noiseGate", "tuner.meter", "tuner.pill")
        val before = tags.associateWith { bounds(it) }
        set(listening.copy(mode = TunerMode.ByEar))
        var elapsed = 0L
        for (moment in listOf(16L, 32L, 48L, 100L, 200L)) {
            mainClock.advanceTimeBy(moment - elapsed)
            elapsed = moment
            if (moment == 32L) set(listening.copy(mode = TunerMode.ByEar, audio = AudioState.Idle))
            if (moment == 32L) continue
            for (tag in tags) {
                val nodes = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size
                assertEquals(1, nodes, "$layout at $moment ms $tag is gone from the leaving card (before ${before[tag]})")
                assertEquals(before[tag], bounds(tag), "$layout at $moment ms $tag moved from ${before[tag]} to ${bounds(tag)}")
            }
        }
        mainClock.autoAdvance = true
        waitForIdle()
        for (tag in tags) onNodeWithTag(tag).assertDoesNotExist()
        onNodeWithTag("tuner.byEar").assertExists()
        mainClock.autoAdvance = false
    }

    @Test
    fun theLeavingAutoListenCardHoldsStillWhileByEarFadesInStacked() = runComposeUiTest { theLeavingAutoListenCardHoldsStillWhileByEarFadesIn(TunerLayout.Stacked, stacked) }

    @Test
    fun theLeavingAutoListenCardHoldsStillWhileByEarFadesInWide() = runComposeUiTest { theLeavingAutoListenCardHoldsStillWhileByEarFadesIn(TunerLayout.Wide, wide) }
}
