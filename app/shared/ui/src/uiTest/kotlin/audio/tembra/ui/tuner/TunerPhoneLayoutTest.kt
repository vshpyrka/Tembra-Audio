package audio.tembra.ui.tuner

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width as widthModifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import audio.tembra.core.tuner.Instrument
import audio.tembra.core.tuner.NoiseGate
import audio.tembra.core.tuner.Note
import audio.tembra.core.tuner.PitchDirection
import audio.tembra.core.tuner.TunerMode
import audio.tembra.core.tuner.TuningPresets
import audio.tembra.engine.AudioState
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.platform.MicrophonePermissionStatus
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The phone form of the tuner: the instrument icons, the one mode button, the pill in the Auto Listen card, the By Ear card's one row of string count, preset and loop icon at the card's top, with no pill. */
@OptIn(ExperimentalTestApi::class)
class TunerPhoneLayoutTest {

    private val telemetry = ScriptedTelemetry()
    private var callbacks = TunerCallbacks.None

    private val listening = TunerUiState(loaded = true, microphone = MicrophonePermissionStatus.Granted, audio = AudioState.Listening)
    private val byEar = TunerUiState(loaded = true, microphone = MicrophonePermissionStatus.Granted, mode = TunerMode.ByEar)
    private val cello = byEar.copy(instrument = Instrument.Cello, preset = TuningPresets.byId("cello-standard")!!, presets = TuningPresets.forInstrument(Instrument.Cello, null))

    private fun ComposeUiTest.setScreen(initial: TunerUiState, width: Dp? = null): (TunerUiState) -> Unit {
        var state by mutableStateOf(initial)
        setContent {
            TembraTheme {
                Box(modifier = if (width == null) Modifier else Modifier.widthModifier(width)) {
                    TunerScreenContent(state = state, callbacks = callbacks, telemetry = telemetry, layout = TunerLayout.Phone)
                }
            }
        }
        return { next -> state = next; waitForIdle() }
    }

    private fun ComposeUiTest.bounds(tag: String): DpRect = onNodeWithTag(tag).getUnclippedBoundsInRoot()

    @Test
    fun theInstrumentsAreIconsAnnouncedByName() = runComposeUiTest {
        setScreen(listening)
        for ((tag, name) in listOf("tuner.instrument.guitar" to "Guitar", "tuner.instrument.cello" to "Cello")) {
            onNodeWithTag("$tag.surface", useUnmergedTree = true).assertExists()
            onNodeWithTag(tag).assertContentDescriptionEquals(name)
            onAllNodes(hasText(name), useUnmergedTree = true).assertCountEquals(0)
        }
    }

    @Test
    fun theInstrumentAndModeShareOneRowOnANarrowPhone() = runComposeUiTest {
        val update = setScreen(listening, width = 360.dp)
        for ((state, mode) in listOf(listening to "tuner.mode.byEar", byEar to "tuner.mode.autoListen")) {
            update(state)
            val instrument = bounds("tuner.instrument")
            val button = bounds(mode)
            assertTrue(instrument.right <= button.left, "the instrument selector $instrument runs into the mode button $button")
            assertTrue(instrument.top < button.bottom && button.top < instrument.bottom, "$instrument and $button are not on one row")
        }
    }

    @Test
    fun theIconsSelectTheInstrument() = runComposeUiTest {
        var picked: Instrument? = null
        callbacks = TunerCallbacks.None.copy(onInstrument = { picked = it })
        setScreen(listening)
        onNodeWithTag("tuner.instrument.guitar").assertIsSelected()
        onNodeWithTag("tuner.instrument.cello").performClick()
        assertEquals(Instrument.Cello, picked)
    }

    @Test
    fun oneModeButtonSwitchesToTheOtherMode() = runComposeUiTest {
        var picked: TunerMode? = null
        callbacks = TunerCallbacks.None.copy(onMode = { picked = it })
        val update = setScreen(listening)
        onNodeWithTag("tuner.mode.autoListen").assertDoesNotExist()
        onNodeWithTag("tuner.mode.byEar").performClick()
        assertEquals(TunerMode.ByEar, picked)
        update(byEar)
        onNodeWithTag("tuner.mode.byEar").assertDoesNotExist()
        onNodeWithTag("tuner.mode.autoListen").performClick()
        assertEquals(TunerMode.AutoListen, picked)
    }

    @Test
    fun theInstrumentsStayWhereTheyAreWhenTheModeButtonChanges() = runComposeUiTest {
        val update = setScreen(listening)
        val before = bounds("tuner.instrument.guitar")
        update(byEar)
        assertEquals(before, bounds("tuner.instrument.guitar"))
    }

    @Test
    fun thePillSitsInTheTopRightOfTheMeterCardAboveTheMeter() = runComposeUiTest {
        setScreen(listening)
        val card = bounds("tuner.autoListen")
        val pill = bounds("tuner.pill")
        val meter = bounds("tuner.meter")
        assertTrue(pill.left >= card.left && pill.right <= card.right && pill.top >= card.top, "the pill $pill is outside the card $card")
        assertTrue(card.right - pill.right < card.width / 4, "the pill $pill is not at the card's right $card")
        assertTrue(pill.top - card.top < card.height / 4, "the pill $pill is not at the card's top $card")
        assertTrue(pill.bottom <= meter.top, "the pill $pill is not above the meter $meter")
    }

    @Test
    fun theMeterDoesNotMoveWhenTheMicrophoneStartsListening() = runComposeUiTest {
        val update = setScreen(listening.copy(audio = AudioState.Idle))
        onNodeWithTag("tuner.pill").assertDoesNotExist()
        val before = bounds("tuner.meter")
        update(listening)
        onNodeWithTag("tuner.pill").assertExists()
        assertEquals(before, bounds("tuner.meter"))
    }

    @Test
    fun theStringCountIsDrawnAsNumbersAndAnnouncedAsBefore() = runComposeUiTest {
        setScreen(byEar)
        for (count in listOf("6", "7")) {
            onNode(hasText(count) and hasAnyAncestor(hasTestTag("tuner.strings.$count")), useUnmergedTree = true).assertExists()
        }
        onAllNodes(hasText("6-String"), useUnmergedTree = true).assertCountEquals(0)
        onNodeWithTag("tuner.strings.6").assertContentDescriptionEquals("6-String").assertIsSelected()
        onNodeWithTag("tuner.strings.7").assertContentDescriptionEquals("7-String")
    }

    @Test
    fun theStringCountThePickerAndTheLoopShareOneRowAboveTheCards() = runComposeUiTest {
        setScreen(byEar)
        val strings = bounds("tuner.strings")
        val picker = bounds("tuner.preset.picker")
        val loop = bounds("tuner.loop")
        val firstCard = bounds("tuner.card.VI")
        assertTrue(strings.right <= picker.left + 0.5.dp, "the picker $picker is not right of the string count $strings")
        assertTrue(picker.right <= loop.left + 0.5.dp, "the loop icon $loop is not right of the picker $picker")
        assertTrue(abs(centreY(strings) - centreY(picker)) <= 1f, "the string count $strings and the picker $picker are not in one row")
        assertTrue(abs(centreY(loop) - centreY(picker)) <= 1f, "the loop icon $loop and the picker $picker are not in one row")
        assertTrue(firstCard.top >= maxOf(strings.bottom, picker.bottom, loop.bottom) - 0.5.dp, "the cards $firstCard are not under the row $strings, $picker, $loop")
    }

    @Test
    fun theCelloHasNoStringCountAndItsPickerAndLoopShareOneRow() = runComposeUiTest {
        setScreen(cello)
        onNodeWithTag("tuner.strings").assertDoesNotExist()
        onNodeWithTag("tuner.loop").assertExists()
        val loop = bounds("tuner.loop")
        val picker = bounds("tuner.preset.picker")
        assertTrue(picker.right <= loop.left + 0.5.dp, "the loop icon $loop is not right of the picker $picker")
        assertTrue(abs(centreY(loop) - centreY(picker)) <= 1f, "the loop icon $loop and the picker $picker are not in one row")
    }

    @Test
    fun switchingToCelloKeepsTheControlsRowsHeight() = runComposeUiTest {
        val update = setScreen(byEar, width = 390.dp)
        val guitarPicker = bounds("tuner.preset.picker")
        val guitarCards = bounds("tuner.card.VI").top
        val heights = "strings ${bounds("tuner.strings").height}, picker ${guitarPicker.height}, loop ${bounds("tuner.loop").height}"
        update(cello)
        val celloPicker = bounds("tuner.preset.picker")
        val celloCards = bounds("tuner.card.IV").top
        assertEquals(guitarPicker.top, celloPicker.top, "the picker moved from $guitarPicker to $celloPicker ($heights)")
        assertEquals(guitarCards, celloCards, "the cards moved from $guitarCards to $celloCards ($heights)")
    }

    /** Runs [from] to [to] at 390 dp, stopped 100 ms into the motion; hands back the two states' bounds of the picker and the mid-way ones. */
    private fun ComposeUiTest.travelling(from: TunerUiState, to: TunerUiState, midway: () -> Unit = {}): Triple<DpRect, DpRect, DpRect> {
        var state by mutableStateOf(from)
        setContent {
            TembraTheme {
                Box(modifier = Modifier.widthModifier(390.dp)) {
                    TunerScreenContent(state = state, callbacks = callbacks, telemetry = telemetry, layout = TunerLayout.Phone)
                }
            }
        }
        waitForIdle()
        val before = bounds("tuner.preset.picker")
        mainClock.autoAdvance = false
        state = to
        mainClock.advanceTimeBy(100)
        val between = bounds("tuner.preset.picker")
        midway()
        mainClock.autoAdvance = true
        waitForIdle()
        return Triple(before, between, bounds("tuner.preset.picker"))
    }

    @Test
    fun switchingToCelloGlidesThePickerToItsNewPlace() = runComposeUiTest {
        val (from, between, to) = travelling(byEar, cello) { onNodeWithTag("tuner.strings").assertDoesNotExist() }
        assertTrue(to.left < between.left && between.left < from.left, "the picker's left did not glide: $from, $between, $to")
        assertTrue(from.width < between.width && between.width < to.width, "the picker's width did not glide: $from, $between, $to")
        assertEquals(from.top, to.top, "the picker changed rows: $from, $to")
        assertEquals(from.top, between.top, "the picker left its row on the way: $from, $between")
    }

    @Test
    fun switchingToGuitarGlidesThePickerBackAndShowsTheStringCount() = runComposeUiTest {
        val (from, between, to) = travelling(cello, byEar) { onNodeWithTag("tuner.strings").assertExists() }
        assertTrue(from.left < between.left && between.left < to.left, "the picker's left did not glide: $from, $between, $to")
        assertTrue(to.width < between.width && between.width < from.width, "the picker's width did not glide: $from, $between, $to")
        assertTrue(bounds("tuner.strings").right <= to.left + 0.5.dp, "the picker $to is not right of the string count ${bounds("tuner.strings")}")
    }

    /** Runs [from] to [to] at 390 dp; at each of [moments] (ms into the motion) hands back the loop icon, the destination's first card and the picker, then the settled three. */
    private fun ComposeUiTest.rowDuringTheSwitch(from: TunerUiState, to: TunerUiState, firstCard: String, moments: List<Long>): List<Pair<String, List<DpRect>>> {
        var state by mutableStateOf(from)
        setContent {
            TembraTheme {
                Box(modifier = Modifier.widthModifier(390.dp)) {
                    TunerScreenContent(state = state, callbacks = callbacks, telemetry = telemetry, layout = TunerLayout.Phone)
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        state = to
        var elapsed = 0L
        val sampled = moments.map { moment ->
            mainClock.advanceTimeBy(moment - elapsed)
            elapsed = moment
            "$moment ms" to listOf(bounds("tuner.loop"), bounds(firstCard), bounds("tuner.preset.picker"))
        }
        mainClock.autoAdvance = true
        waitForIdle()
        val settled = listOf(bounds("tuner.loop"), bounds(firstCard), bounds("tuner.preset.picker"))
        return sampled + ("settled" to settled)
    }

    private fun assertTheRowHoldsStill(samples: List<Pair<String, List<DpRect>>>, checkCard: Boolean = true) {
        val settled = samples.last().second
        for ((moment, rects) in samples.dropLast(1)) {
            assertEquals(settled[0], rects[0], "at $moment the loop icon ${rects[0]} is not at its settled bounds ${settled[0]}")
            // The cards' own travel (the grid reflows from six to four) moves the cello's first card by itself: only the guitar's holds.
            if (checkCard) assertEquals(settled[1].top, rects[1].top, "at $moment the first card ${rects[1]} is not at its settled top ${settled[1]}")
            assertEquals(settled[2].top, rects[2].top, "at $moment the picker ${rects[2]} is not at its settled top ${settled[2]}")
        }
    }

    @Test
    fun theLoopIconAndTheCardsStayPutWhileSwitchingToCello() = runComposeUiTest {
        assertTheRowHoldsStill(rowDuringTheSwitch(byEar, cello, "tuner.card.IV", listOf(16, 50, 100, 200)), checkCard = false)
    }

    @Test
    fun theLoopIconAndTheCardsStayPutWhileSwitchingToGuitar() = runComposeUiTest {
        assertTheRowHoldsStill(rowDuringTheSwitch(cello, byEar, "tuner.card.VI", listOf(16, 50, 100, 200)))
    }

    @Test
    fun theLoopToggleReflectsAndCallsBack() = runComposeUiTest {
        var loop: Boolean? = null
        callbacks = TunerCallbacks.None.copy(onLoopTone = { loop = it })
        val update = setScreen(byEar)
        onNodeWithTag("tuner.loop").assertIsOn().assertContentDescriptionEquals("Loop Tone")
        onNodeWithTag("tuner.loop").performClick()
        assertEquals(false, loop)
        update(byEar.copy(loopTone = false))
        onNodeWithTag("tuner.loop").assertIsOff()
    }

    @Test
    fun theByEarCardShowsNoPillAndNothingMovesWhileATonePlays() = runComposeUiTest {
        val update = setScreen(byEar)
        val stringsBefore = bounds("tuner.strings")
        val pickerBefore = bounds("tuner.preset.picker")
        val loopBefore = bounds("tuner.loop")
        val cardBefore = bounds("tuner.card.VI")
        update(byEar.copy(audio = AudioState.Tone))
        onNodeWithTag("tuner.pill").assertDoesNotExist()
        assertEquals(stringsBefore, bounds("tuner.strings"))
        assertEquals(pickerBefore, bounds("tuner.preset.picker"))
        assertEquals(loopBefore, bounds("tuner.loop"))
        assertEquals(cardBefore, bounds("tuner.card.VI"))
    }

    @Test
    fun theControlsRowStartsAtTheCardsTop() = runComposeUiTest {
        setScreen(byEar)
        val card = bounds("tuner.byEar")
        assertTrue(bounds("tuner.loop").top - card.top <= 17.dp, "the loop icon ${bounds("tuner.loop")} is far below the card's top $card")
        assertTrue(bounds("tuner.strings").top - card.top <= 17.dp, "the string count ${bounds("tuner.strings")} is far below the card's top $card")
    }

    @Test
    fun theControlsRowFitsOnePhoneRowAt360Dp() = runComposeUiTest { assertOneControlsRowAt(360.dp) }

    @Test
    fun theControlsRowFitsOnePhoneRowAt390Dp() = runComposeUiTest { assertOneControlsRowAt(390.dp) }

    private fun ComposeUiTest.assertOneControlsRowAt(width: Dp) {
        setScreen(byEar, width)
        val strings = bounds("tuner.strings")
        val picker = bounds("tuner.preset.picker")
        val loop = bounds("tuner.loop")
        val card = bounds("tuner.byEar")
        assertTrue(abs(centreY(strings) - centreY(picker)) <= 1f, "at $width the string count $strings and the picker $picker are not in one row")
        assertTrue(abs(centreY(loop) - centreY(picker)) <= 1f, "at $width the loop icon $loop and the picker $picker are not in one row")
        assertTrue(strings.right <= picker.left + 0.5.dp, "at $width the picker $picker is not right of the string count $strings")
        assertTrue(picker.right <= loop.left + 0.5.dp, "at $width the loop icon $loop is not right of the picker $picker")
        assertTrue(loop.right <= card.right, "at $width the loop icon $loop is outside the card $card")
    }

    /** Shows [from] at 390 dp (with reduce motion when [reduceMotion]), settles, then switches to [to] with the clock paused and hands back the test's own state setter. */
    private fun ComposeUiTest.pausedSwitch(from: TunerUiState, reduceMotion: Boolean = false): (TunerUiState) -> Unit {
        var state by mutableStateOf(from)
        setContent {
            TembraTheme {
                val motion = if (reduceMotion) TembraTheme.motion.copy(reduceMotion = true) else TembraTheme.motion
                CompositionLocalProvider(LocalTembraMotion provides motion) {
                    Box(modifier = Modifier.widthModifier(390.dp)) {
                        TunerScreenContent(state = state, callbacks = callbacks, telemetry = telemetry, layout = TunerLayout.Phone)
                    }
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        return { next -> state = next }
    }

    private fun ComposeUiTest.presetNamesIn(summary: String) =
        onAllNodes(hasText(summary, substring = true) and hasAnyAncestor(hasTestTag("tuner.preset.picker")), useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun switchingToCelloCrossfadesThePresetName() = runComposeUiTest {
        val guitarName = byEar.preset.summary
        val celloName = cello.preset.summary
        val set = pausedSwitch(byEar)
        assertEquals(1, presetNamesIn(guitarName), "before the switch the guitar preset $guitarName is not alone in the picker")
        set(cello)
        mainClock.advanceTimeBy(100)
        assertEquals(1, presetNamesIn(guitarName), "at 100 ms the old preset $guitarName is gone from the picker")
        assertEquals(1, presetNamesIn(celloName), "at 100 ms the new preset $celloName is not in the picker")
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(0, presetNamesIn(guitarName), "settled, the old preset $guitarName is still in the picker")
        assertEquals(1, presetNamesIn(celloName), "settled, the new preset $celloName is not in the picker")
    }

    @Test
    fun theModeButtonGlidesInWidthAndKeepsItsRightEdge() = runComposeUiTest {
        // Settled: Auto Listen's button names By Ear, By Ear's names Auto Listen.
        val set = pausedSwitch(listening)
        val toByEar = bounds("tuner.mode.byEar")
        val instruments = bounds("tuner.instrument.guitar")
        set(byEar)
        mainClock.autoAdvance = true
        waitForIdle()
        val toAutoListen = bounds("tuner.mode.autoListen")
        assertEquals(instruments, bounds("tuner.instrument.guitar"), "the instruments moved between the settled modes")
        set(listening)
        waitForIdle()
        mainClock.autoAdvance = false
        set(byEar)
        mainClock.advanceTimeBy(100)
        val between = bounds("tuner.mode.autoListen")
        val low = minOf(toByEar.width, toAutoListen.width)
        val high = maxOf(toByEar.width, toAutoListen.width)
        assertTrue(between.width > low && between.width < high, "at 100 ms the button's width ${between.width} is not between the settled widths ${toByEar.width} (By Ear) and ${toAutoListen.width} (Auto Listen)")
        assertTrue(abs(between.right.value - toAutoListen.right.value) <= 0.5f, "at 100 ms the button's right edge ${between.right} is not its settled ${toAutoListen.right} ($between, $toAutoListen)")
        assertEquals(instruments, bounds("tuner.instrument.guitar"), "at 100 ms the guitar icon is not at its settled bounds")
    }

    @Test
    fun theModeCardsOverlapWhileSwitchingBothWays() = runComposeUiTest {
        val set = pausedSwitch(listening)
        for ((to, gone, stays) in listOf(Triple(byEar, "tuner.autoListen", "tuner.byEar"), Triple(listening, "tuner.byEar", "tuner.autoListen"))) {
            set(to)
            mainClock.advanceTimeBy(100)
            onNodeWithTag("tuner.autoListen").assertExists()
            onNodeWithTag("tuner.byEar").assertExists()
            assertEquals(bounds("tuner.autoListen"), bounds("tuner.byEar"), "at 100 ms the cards ${bounds("tuner.autoListen")} and ${bounds("tuner.byEar")} do not fill one box")
            mainClock.autoAdvance = true
            waitForIdle()
            onNodeWithTag(gone).assertDoesNotExist()
            onNodeWithTag(stays).assertExists()
            mainClock.autoAdvance = false
        }
    }

    @Test
    fun reducedMotionSwitchesTheModeCardAtOnce() = runComposeUiTest {
        val set = pausedSwitch(listening, reduceMotion = true)
        set(byEar)
        // One frame starts the zero-length transition and the next one retires the outgoing card.
        mainClock.advanceTimeBy(32)
        onNodeWithTag("tuner.byEar").assertExists()
        onNodeWithTag("tuner.autoListen").assertDoesNotExist()
    }

    @Test
    fun theLeavingAutoListenCardHoldsStillWhileByEarFadesIn() = runComposeUiTest {
        val set = pausedSwitch(listening)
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
                assertEquals(1, nodes, "at $moment ms $tag is gone from the leaving card (before ${before[tag]})")
                assertEquals(before[tag], bounds(tag), "at $moment ms $tag moved from ${before[tag]} to ${bounds(tag)}")
            }
        }
        mainClock.autoAdvance = true
        waitForIdle()
        for (tag in tags) onNodeWithTag(tag).assertDoesNotExist()
        onNodeWithTag("tuner.byEar").assertExists()
    }

    @Test
    fun theLeavingCardShowsTheStateJustBeforeTheSwitch() = runComposeUiTest {
        // Auto Listen is entered idle with the gate off, then starts listening with the gate moved: the card that leaves is the later one.
        val entered = listening.copy(audio = AudioState.Idle)
        val gated = listening.copy(noiseGate = NoiseGate.ofStep(NoiseGate.STEPS / 2))
        val set = pausedSwitch(entered)
        onNodeWithTag("tuner.pill").assertDoesNotExist()
        set(gated)
        mainClock.autoAdvance = true
        waitForIdle()
        mainClock.autoAdvance = false
        val pillBefore = bounds("tuner.pill")
        val gateInfo = ProgressBarRangeInfo(gated.noiseGate.step.toFloat(), 0f..NoiseGate.STEPS.toFloat(), NoiseGate.STEPS - 1)
        onNodeWithTag("tuner.noiseGate.slider").assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, gateInfo))
        set(gated.copy(mode = TunerMode.ByEar))
        var elapsed = 0L
        for (moment in listOf(16L, 32L, 48L, 100L)) {
            mainClock.advanceTimeBy(moment - elapsed)
            elapsed = moment
            if (moment == 32L) {
                set(gated.copy(mode = TunerMode.ByEar, audio = AudioState.Idle))
                continue
            }
            assertEquals(1, onAllNodes(hasTestTag("tuner.pill")).fetchSemanticsNodes().size, "at $moment ms the leaving card's pill is gone (before $pillBefore)")
            assertEquals(pillBefore, bounds("tuner.pill"), "at $moment ms the pill moved from $pillBefore to ${bounds("tuner.pill")}")
            val shown = onNodeWithTag("tuner.noiseGate.slider").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
            assertEquals(gateInfo, shown, "at $moment ms the leaving card's gate shows $shown, not its pre-switch $gateInfo")
        }
    }

    @Test
    fun aNewReadingDoesNotRestartTheModeCardTransition() = runComposeUiTest {
        val set = pausedSwitch(listening)
        val cardBefore = bounds("tuner.autoListen")
        val meterBefore = bounds("tuner.meter")
        val note = Note.parse("A2")
        set(listening.copy(reading = MeterReading(note, 4.0, PitchDirection.Sharp, false, note.frequencyHz() * 1.0023, note.frequencyHz())))
        mainClock.advanceTimeBy(16)
        onAllNodes(hasTestTag("tuner.autoListen")).assertCountEquals(1)
        onNodeWithTag("tuner.byEar").assertDoesNotExist()
        assertEquals(cardBefore, bounds("tuner.autoListen"), "a new reading moved the card")
        assertEquals(meterBefore, bounds("tuner.meter"), "a new reading moved the meter")
    }

    @Test
    fun theModeCardFadesInEvenly() = runComposeUiTest {
        val set = pausedSwitch(listening)
        // The By Ear card is sampled where the Auto Listen meter's centre will be.
        val meter = bounds("tuner.meter")
        fun sample(): Color {
            val image = onRoot().captureToImage()
            val root = onRoot().getBoundsInRoot()
            val scale = image.width / root.width.value
            val x = ((meter.left.value + meter.right.value) / 2 * scale).roundToInt()
            val y = ((meter.top.value + meter.bottom.value) / 2 * scale).roundToInt()
            return image.averageColorAt(x, y)
        }
        set(byEar)
        mainClock.autoAdvance = true
        waitForIdle()
        mainClock.autoAdvance = false
        val before = sample()
        set(listening)
        mainClock.advanceTimeBy(100)
        val mid = sample()
        mainClock.autoAdvance = true
        waitForIdle()
        val settled = sample()
        fun sum(c: Color) = c.red + c.green + c.blue
        val span = sum(settled) - sum(before)
        assertTrue(abs(span) > 0.05f, "the meter's centre $settled is too close to the By Ear card's $before to measure a fade")
        val progress = (sum(mid) - sum(before)) / span
        assertTrue(progress in 0.15f..0.50f, "at 100 ms the fade is $progress of the way (before $before, at 100 ms $mid, settled $settled)")
    }

    private fun centreY(rect: DpRect): Float = (rect.top.value + rect.bottom.value) / 2
}
