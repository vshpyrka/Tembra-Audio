package audio.tembra.ui.tuner

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import audio.tembra.core.tuner.GuitarStringCount
import audio.tembra.core.tuner.Instrument
import audio.tembra.core.tuner.TunerMode
import audio.tembra.core.tuner.TuningPresets
import audio.tembra.engine.AudioState
import audio.tembra.engine.PitchSnapshot
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.designsystem.largeFonts
import audio.tembra.ui.platform.MicrophonePermissionStatus
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Layouts, overlap, keyboard order, targets, semantics and reduce motion (spec FR-023 to FR-027; User Story 6). */
@OptIn(ExperimentalTestApi::class)
class TunerScreenLayoutTest {

    private val telemetry = ScriptedTelemetry()
    private var inputModeManager: InputModeManager? = null
    private var fontScale = 1f
    private var pixelDensity = 1f
    private var pillTextWidth = 0f

    private val zeroScale = object : MotionDurationScale {
        override val scaleFactor: Float get() = 0f
    }

    private val autoListen = TunerUiState(loaded = true, microphone = MicrophonePermissionStatus.Granted, audio = AudioState.Listening)
    private val byEarSeven = TunerUiState(
        loaded = true,
        microphone = MicrophonePermissionStatus.Granted,
        mode = TunerMode.ByEar,
        guitarStrings = GuitarStringCount.Seven,
        preset = TuningPresets.byId("guitar7-standard")!!,
        presets = TuningPresets.forInstrument(Instrument.Guitar, GuitarStringCount.Seven),
    )
    private val byEarCello = byEarSeven.copy(
        instrument = Instrument.Cello,
        preset = TuningPresets.byId("cello-standard")!!,
        presets = TuningPresets.forInstrument(Instrument.Cello, null),
    )

    /** A Pixel 6 Pro held sideways, less the status bar and the shell's former top bar (quickstart §8). */
    private val phoneLandscape = DpSize(892.dp, 330.dp)

    private val stateHolder = mutableStateOf(TunerUiState())
    private val layoutHolder = mutableStateOf(TunerLayout.Stacked)
    private val scaleHolder = mutableStateOf<Float?>(null)
    private val sizeHolder = mutableStateOf<DpSize?>(null)
    private var composed = false

    /** Composes once per test and re-configures through state; the frame loop is stepped by hand. */
    private fun ComposeUiTest.setScreen(state: TunerUiState, layout: TunerLayout, scale: Float? = null, size: DpSize? = null) {
        stateHolder.value = state
        layoutHolder.value = layout
        scaleHolder.value = scale
        sizeHolder.value = size
        if (!composed) {
            composed = true
            mainClock.autoAdvance = false
            setContent {
                inputModeManager = LocalInputModeManager.current
                TembraTheme {
                    val current by stateHolder
                    val currentLayout by layoutHolder
                    val fonts by scaleHolder
                    val window by sizeHolder
                    val content: @androidx.compose.runtime.Composable () -> Unit = {
                        fontScale = LocalDensity.current.fontScale
                        pixelDensity = LocalDensity.current.density
                        pillTextWidth = rememberTextMeasurer().measure(TunerCopy.inTune.uppercase(), TembraTheme.typography.labelSmall).size.width.toFloat()
                        val sized = window
                        Box(modifier = if (sized != null) Modifier.requiredSize(sized) else Modifier) {
                            TunerScreenContent(state = current, callbacks = TunerCallbacks.None, telemetry = telemetry, layout = currentLayout)
                        }
                    }
                    val f = fonts
                    if (f == null) content() else CompositionLocalProvider(LocalDensity provides largeFonts(f)) { content() }
                }
            }
        }
        repeat(3) { mainClock.advanceTimeByFrame() }
        // The string cards travel to their places when the strings change; the bounds are those they settle at.
        mainClock.advanceTimeBy(TembraMotion().standardDuration.toLong())
        repeat(2) { mainClock.advanceTimeByFrame() }
    }

    private fun ComposeUiTest.bounds(tag: String): DpRect = onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun DpRect.intersects(other: DpRect): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    private fun DpRect.contains(other: DpRect, tolerance: Dp = 0.5.dp): Boolean =
        other.left >= left - tolerance && other.right <= right + tolerance && other.top >= top - tolerance && other.bottom <= bottom + tolerance

    private fun DpRect.middle(): Float = (top + bottom).value / 2

    /** The content areas the tablet survey measured (2026-10-16): 420 × 380, 560 × 480 and 772 × 511 dp windows. */
    private val pocketHosts = listOf(DpSize(420.dp, 212.dp), DpSize(560.dp, 312.dp), DpSize(708.dp, 407.dp))

    /** The Pocket form puts instrument and mode on one row without the pill, which only reports, on every short host. */
    @Test
    fun pocketPutsInstrumentAndModeOnOneRowWithoutThePill() = runComposeUiTest {
        for (host in pocketHosts) {
            setScreen(autoListen, TunerLayout.Pocket, size = host)
            val what = "${host.width} × ${host.height}"
            val instrument = bounds("tuner.instrument")
            val mode = bounds("tuner.mode")
            assertTrue(abs(instrument.middle() - mode.middle()) < 1f, "$what: instrument $instrument and mode $mode are not on one row")
            onNodeWithTag("tuner.pill").assertDoesNotExist()
        }
    }

    /**
     * The 772 × 511 dp window (407 dp of content beside the rail): the one selector row leaves the Auto Listen card the
     * compact meter's 243 dp, so the meter is whole under the selectors with the noise gate after it.
     */
    @Test
    fun pocketShowsTheWholeMeterUnderTheSelectorsIn772x511() = runComposeUiTest {
        setScreen(autoListen, TunerLayout.Pocket, size = pocketHosts.last())
        val screen = bounds("screen.tuner")
        val meter = bounds("tuner.meter")
        assertTrue(screen.contains(meter), "the meter $meter is not whole in the screen $screen")
        assertTrue(meter.top >= bounds("tuner.mode").bottom - 0.5.dp, "the meter is not under the selectors")
        assertTrue(bounds("tuner.noiseGate").top >= meter.bottom - 0.5.dp, "the noise gate is not under the meter")
    }

    /** By Ear in the Pocket form: the same one-row selectors over the By Ear card, which stays in the screen. */
    @Test
    fun pocketByEarKeepsTheOneRowSelectorsOverTheCard() = runComposeUiTest {
        setScreen(byEarSeven, TunerLayout.Pocket, size = pocketHosts.first())
        assertTrue(abs(bounds("tuner.instrument").middle() - bounds("tuner.mode").middle()) < 1f, "instrument and mode are not on one row")
        onNodeWithTag("tuner.pill").assertDoesNotExist()
        assertTrue(bounds("screen.tuner").contains(bounds("tuner.byEar")), "the By Ear card leaves the screen")
    }

    @Test
    fun oneSelectorRowWhenWide() = runComposeUiTest {
        // A wide window: on a 360 dp phone (OPPO CPH2239) the picker's 200 dp minimum wraps it below the string count.
        val wide = DpSize(830.dp, 740.dp)
        setScreen(autoListen, TunerLayout.Wide, size = wide)
        // The pill is in the Auto Listen card's top strip, so the row is instrument at the start and mode at the end.
        val tops = listOf("tuner.instrument", "tuner.mode").map { bounds(it) }
        for (b in tops) assertTrue(abs((b.top + b.bottom).value / 2 - (tops[0].top + tops[0].bottom).value / 2) < 1f, "selectors are not on one row: $tops")
        assertTrue(bounds("tuner.pill").top >= bounds("tuner.autoListen").top, "the pill is not in the Auto Listen card")
        setScreen(byEarSeven, TunerLayout.Wide, size = wide)
        val strings = bounds("tuner.strings")
        val picker = bounds("tuner.preset.picker")
        assertTrue(strings.right <= picker.left, "the string count $strings is not before the picker $picker")
        assertTrue(abs((strings.top + strings.bottom).value / 2 - (picker.top + picker.bottom).value / 2) < 1f, "the string count and the picker are not on one row")
    }

    @Test
    fun oneSelectorRowWhenStacked() = runComposeUiTest {
        setScreen(autoListen, TunerLayout.Stacked)
        // The pill moved into the Auto Listen card, so instrument and mode share one row.
        assertTrue(abs(bounds("tuner.mode").middle() - bounds("tuner.instrument").middle()) < 1f, "the mode selector is not on the instrument selector's row")
        assertTrue(bounds("tuner.instrument").right <= bounds("tuner.mode").left, "the instrument selector is not before the mode selector")
        setScreen(byEarSeven, TunerLayout.Stacked)
        assertTrue(bounds("tuner.strings").top >= bounds("tuner.mode").bottom, "the string count is not below the mode selector")
        assertTrue(bounds("tuner.preset.picker").top >= bounds("tuner.strings").top, "the picker is above the string count")
    }

    @Test
    fun stringCountBelongsToByEar() = runComposeUiTest {
        for ((layout, size) in listOf(TunerLayout.Stacked to null, TunerLayout.Wide to null, TunerLayout.Landscape to phoneLandscape)) {
            setScreen(autoListen, layout, size = size)
            onNodeWithTag("tuner.strings").assertDoesNotExist()
            setScreen(byEarSeven, layout, size = size)
            val strings = bounds("tuner.strings")
            val home = bounds(if (layout == TunerLayout.Landscape) "tuner.settings" else "tuner.byEar")
            assertTrue(strings.top >= home.top && strings.bottom <= home.bottom && strings.left >= home.left && strings.right <= home.right, "$layout: the string count $strings is outside $home")
            setScreen(byEarCello, layout, size = size)
            onNodeWithTag("tuner.strings").assertDoesNotExist()
        }
    }

    @Test
    fun meterCappedAt480AndCentred() = runComposeUiTest {
        setScreen(autoListen, TunerLayout.Wide)
        val meter = bounds("tuner.meter")
        val card = bounds("tuner.autoListen")
        assertTrue(meter.width <= 480.dp + 0.5.dp, "meter width ${meter.width}")
        val meterCentre = (meter.left + meter.right) / 2
        val cardCentre = (card.left + card.right) / 2
        assertTrue(abs((meterCentre - cardCentre).value) < 1f, "meter is not centred: $meterCentre vs $cardCentre")
    }

    @Test
    fun threeColumnsWhenWideTwoWhenStacked() = runComposeUiTest {
        // A wide window (the wide layout starts at 840 dp): a phone-width host would let the grid drop to two columns.
        setScreen(byEarSeven, TunerLayout.Wide, size = DpSize(830.dp, 740.dp))
        assertEquals(bounds("tuner.card.VII").top, bounds("tuner.card.VI").top)
        assertEquals(bounds("tuner.card.VII").top, bounds("tuner.card.V").top)
        assertTrue(bounds("tuner.card.IV").top > bounds("tuner.card.VII").bottom, "IV does not start the second row")
        setScreen(byEarSeven, TunerLayout.Stacked, size = null)
        assertEquals(bounds("tuner.card.VII").top, bounds("tuner.card.VI").top)
        assertTrue(bounds("tuner.card.V").top > bounds("tuner.card.VII").bottom, "stacked does not use two columns")
    }

    /** A large window (a foldable opened flat): the wide grid keeps its 576 dp cap, centred, with square cards. */
    @Test
    fun wideCardsAreSquareInACentredGrid() = runComposeUiTest {
        setScreen(byEarSeven, TunerLayout.Wide, size = DpSize(830.dp, 740.dp))
        val numerals = listOf("VII", "VI", "V", "IV", "III", "II", "I")
        val cards = numerals.map { bounds("tuner.card.$it") }
        for ((numeral, card) in numerals.zip(cards)) {
            assertTrue(abs((card.width - card.height).value) < 1f, "card $numeral is ${card.width} x ${card.height}, not square")
        }
        val gridLeft = cards.minOf { it.left }
        val gridRight = cards.maxOf { it.right }
        assertTrue(gridRight - gridLeft <= 576.dp + 1.dp, "the grid is ${gridRight - gridLeft} wide, over its 576 dp cap")
        val pane = bounds("tuner.byEar")
        assertTrue(abs(((gridLeft + gridRight) / 2 - (pane.left + pane.right) / 2).value) < 1f, "the grid is not centred in $pane")
        // Seven square cards are taller than the card, so that column scrolls from the top; the cello's four sit in
        // the card's vertical middle with the controls.
        setScreen(byEarCello, TunerLayout.Wide, size = DpSize(830.dp, 740.dp))
        val celloPane = bounds("tuner.byEar")
        val cello = listOf("IV", "III", "II", "I").map { bounds("tuner.card.$it") }
        val block = DpRect(cello.minOf { it.left }, bounds("tuner.preset.picker").top, cello.maxOf { it.right }, cello.maxOf { it.bottom })
        // The cello's four cards are two rows of two, centred under the controls.
        val (iv, iii, ii, i) = cello
        assertEquals(iv.top, iii.top)
        assertEquals(ii.top, i.top)
        assertTrue(ii.top > iv.bottom, "the cello does not use two rows of two")
        // Two rows need less height than the guitar's three, so the cello's cards are at least the guitar's size.
        assertTrue(iv.width >= cards.first().width - 0.5.dp, "the cello's cards (${iv.width}) are smaller than the guitar's (${cards.first().width})")
        assertTrue(abs(((block.left + block.right) / 2 - (celloPane.left + celloPane.right) / 2).value) < 1f, "the cello grid is not centred in $celloPane")
        // The row's tallest item is the untagged loop-tone box, a few dp above the picker's top: 8 dp of slack.
        assertTrue(abs(((block.top - celloPane.top) - (celloPane.bottom - block.bottom)).value) < 8f, "the By Ear block $block is not centred vertically in $celloPane")
    }

    /**
     * A shorter large window (the fold at 852 x 697 dp less the shell): the seven cards shrink, still square, so the
     * whole grid fits without scrolling.
     */
    @Test
    fun aShorterWideWindowFitsAllSevenCards() = runComposeUiTest {
        setScreen(byEarSeven, TunerLayout.Wide, size = DpSize(776.dp, 560.dp))
        val pane = bounds("tuner.byEar")
        val cards = listOf("VII", "VI", "V", "IV", "III", "II", "I").map { bounds("tuner.card.$it") }
        for (card in cards) {
            assertTrue(card.bottom <= pane.bottom + 0.5.dp && card.top >= pane.top - 0.5.dp, "card $card is outside the card $pane")
            assertTrue(abs((card.width - card.height).value) < 1f, "card $card is not square")
            assertTrue(card.width >= 128.dp - 0.5.dp, "card $card is under the 128 dp minimum")
        }
        assertTrue(cards.first().width < 186.dp, "the cards did not shrink to fit (${cards.first().width})")
    }

    @Test
    fun landscapeStacksTheSelectorsBesideTheContent() = runComposeUiTest {
        setScreen(autoListen, TunerLayout.Landscape, size = phoneLandscape)
        val settings = bounds("tuner.settings")
        val card = bounds("tuner.autoListen")
        assertTrue(settings.right <= card.left, "the settings column $settings is not left of the card $card")
        assertTrue(settings.width >= 224.dp - 0.5.dp && settings.width <= 280.dp + 0.5.dp, "settings width ${settings.width}")
        assertTrue(bounds("tuner.pill").top < bounds("tuner.instrument").top, "the pill is not in the column header")
        assertTrue(bounds("tuner.mode").top >= bounds("tuner.instrument").bottom, "mode is not below the instrument selector")
        for (tag in listOf("tuner.instrument", "tuner.mode")) {
            assertTrue(bounds(tag).right <= settings.right + 0.5.dp && bounds(tag).left >= settings.left - 0.5.dp, "$tag leaves the column")
        }
        setScreen(byEarSeven, TunerLayout.Landscape, size = phoneLandscape)
        assertTrue(bounds("tuner.strings").top >= bounds("tuner.mode").bottom, "the string count is not below the mode selector")
        assertTrue(bounds("tuner.preset.picker").top >= bounds("tuner.strings").bottom, "the picker is not below the string count")
        assertTrue(bounds("tuner.strings").right <= settings.right + 0.5.dp, "the string count leaves the column")
    }

    @Test
    fun landscapeMeterFitsWithoutScrolling() = runComposeUiTest {
        setScreen(autoListen, TunerLayout.Landscape, size = phoneLandscape)
        val meter = bounds("tuner.meter")
        val card = bounds("tuner.autoListen")
        assertTrue(meter.top >= card.top && meter.bottom <= card.bottom, "the meter $meter overflows the card $card")
        assertTrue(meter.width >= 200.dp - 0.5.dp, "meter width ${meter.width}")
        val meterCentre = (meter.top + meter.bottom) / 2
        val cardCentre = (card.top + card.bottom) / 2
        assertTrue(abs((meterCentre - cardCentre).value) < 1f, "meter is not vertically centred: $meterCentre vs $cardCentre")
    }

    @Test
    fun landscapeCardsFillTwoRows() = runComposeUiTest {
        setScreen(byEarSeven, TunerLayout.Landscape, size = phoneLandscape)
        val card = bounds("tuner.byEar")
        for (numeral in listOf("VI", "V", "IV")) assertEquals(bounds("tuner.card.VII").top, bounds("tuner.card.$numeral").top, "$numeral is not on the first row")
        assertTrue(bounds("tuner.card.III").top > bounds("tuner.card.VII").bottom, "III does not start the second row")
        assertTrue(bounds("tuner.card.I").bottom <= card.bottom + 0.5.dp, "the last card ${bounds("tuner.card.I")} leaves the card $card")
        assertTrue(bounds("tuner.card.VII").height >= 128.dp - 0.5.dp, "cards are shorter than the landscape minimum")
        assertTrue(bounds("tuner.preset.picker").right <= card.left, "the picker is not in the settings column")
        assertTrue(bounds("tuner.loop").right <= card.left, "the toggle is not in the settings column")
        setScreen(byEarCello, TunerLayout.Landscape, size = phoneLandscape)
        assertEquals(bounds("tuner.card.IV").top, bounds("tuner.card.III").top)
        assertTrue(bounds("tuner.card.II").top > bounds("tuner.card.IV").bottom, "the cello does not use two columns")
    }

    @Test
    fun nothingOverlaps() = runComposeUiTest {
        for ((layout, size) in listOf(TunerLayout.Stacked to null, TunerLayout.Wide to null, TunerLayout.Landscape to phoneLandscape)) {
            for (scale in listOf(null, 2f)) {
                setScreen(autoListen, layout, scale, size)
                val nodes = listOf("tuner.instrument", "tuner.pill", "tuner.mode", "tuner.meter").map { it to bounds(it) }
                for (i in nodes.indices) for (j in i + 1 until nodes.size) {
                    assertTrue(!nodes[i].second.intersects(nodes[j].second), "$layout/$scale: ${nodes[i].first} overlaps ${nodes[j].first}")
                }
                setScreen(byEarSeven, layout, scale, size)
                val cards = byEarSeven.strings.map { "tuner.card.${it.numeral}" to bounds("tuner.card.${it.numeral}") } +
                    listOf("tuner.strings", "tuner.preset.picker", "tuner.loop", "tuner.mode", "tuner.instrument").map { it to bounds(it) }
                for (i in cards.indices) for (j in i + 1 until cards.size) {
                    assertTrue(!cards[i].second.intersects(cards[j].second), "$layout/$scale: ${cards[i].first} overlaps ${cards[j].first}")
                }
            }
        }
    }

    @Test
    fun keyboardOrderFollowsReading() = runComposeUiTest {
        setScreen(byEarSeven, TunerLayout.Stacked)
        if (!enterKeyboardMode(inputModeManager)) return@runComposeUiTest
        val expected = listOf(
            "tuner.instrument.cello", "tuner.mode.autoListen", "tuner.mode.byEar", "tuner.strings.6", "tuner.strings.7",
            "tuner.preset.picker", "tuner.loop", "tuner.card.VII.audition", "tuner.card.VI.audition",
        )
        for ((layout, size) in listOf(TunerLayout.Stacked to null, TunerLayout.Landscape to phoneLandscape)) {
            setScreen(byEarSeven, layout, size = size)
            onNodeWithTag("tuner.instrument.guitar").requestFocus()
            onNodeWithTag("tuner.instrument.guitar").assertIsFocused()
            for (tag in expected) {
                onNode(isFocused()).performKeyInput { pressKey(Key.Tab) }
                repeat(2) { mainClock.advanceTimeByFrame() }
                onNodeWithTag(tag).assertIsFocused()
            }
        }
    }

    /**
     * Feature 006: the noise gate is the next stop after the mode selector in every form. In the stacked and wide
     * forms that is its place under the gauge (the gauge itself takes no focus); sideways it follows the mode
     * selector in the settings column.
     */
    @Test
    fun keyboardReachesTheNoiseGateAtItsPlace() = runComposeUiTest {
        setScreen(autoListen, TunerLayout.Stacked)
        if (!enterKeyboardMode(inputModeManager)) return@runComposeUiTest
        for ((layout, size) in listOf(TunerLayout.Stacked to null, TunerLayout.Wide to null, TunerLayout.Landscape to phoneLandscape)) {
            setScreen(autoListen, layout, size = size)
            onNodeWithTag("tuner.mode.byEar").requestFocus()
            onNodeWithTag("tuner.mode.byEar").assertIsFocused()
            onNode(isFocused()).performKeyInput { pressKey(Key.Tab) }
            repeat(2) { mainClock.advanceTimeByFrame() }
            onNodeWithTag("tuner.noiseGate.slider").assertIsFocused()
            val gate = bounds("tuner.noiseGate")
            if (layout == TunerLayout.Landscape) {
                assertTrue(gate.top >= bounds("tuner.mode").bottom, "$layout: the noise gate $gate is not after the mode selector")
            } else {
                assertTrue(gate.top >= bounds("tuner.meter").bottom, "$layout: the noise gate $gate is not after the gauge")
            }
        }
    }

    @Test
    fun allTargetsAtLeast44dp() = runComposeUiTest {
        for ((layout, size) in listOf(TunerLayout.Stacked to null, TunerLayout.Landscape to phoneLandscape)) {
            setScreen(byEarSeven, layout, size = size)
            val clickable = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)
            for (node in onAllNodes(clickable).fetchSemanticsNodes()) {
                val tag = node.config.getOrNull(SemanticsProperties.TestTag) ?: continue
                onNodeWithTag(tag).assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
            }
        }
    }

    @Test
    fun semantics() = runComposeUiTest {
        setScreen(byEarSeven, TunerLayout.Stacked)
        for (string in byEarSeven.strings) {
            onNodeWithTag("tuner.card.${string.numeral}.audition").assertContentDescriptionEquals("Audition ${string.note.name}")
        }
        onNodeWithTag("tuner.instrument.guitar").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        onNodeWithTag("tuner.instrument.guitar").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        onNodeWithTag("tuner.loop").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        setScreen(autoListen, TunerLayout.Stacked)
        onNodeWithTag("tuner.meter").assertContentDescriptionEquals("Tuner meter")
    }

    @Test
    fun reduceMotionStillMovesNeedle() = runComposeUiTest(effectContext = zeroScale) {
        telemetry.snapshot.copyFrom(PitchSnapshot().apply { hasPitch = true; frequencyHz = 83.36f })
        setScreen(autoListen, TunerLayout.Stacked)
        repeat(3) { mainClock.advanceTimeByFrame() }
        val sharp = onNodeWithTag("tuner.meter").captureToImage()
        val layout = MeterLayout(sharp.width.toFloat(), pixelDensity, fontScale)
        val probe = layout.toMeter(layout.geometry.needlePoint(20.0, 0.85f))
        val sharpBlock = sharp.averageColorAt(probe.first.roundToInt(), probe.second.roundToInt())
        val dotBefore = sharp.averageColorAt(layout.pillDotCenter(pillTextWidth).first.roundToInt(), layout.pillDotCenter(pillTextWidth).second.roundToInt())
        telemetry.snapshot.frequencyHz = 81.46f
        repeat(3) { mainClock.advanceTimeByFrame() }
        val flat = onNodeWithTag("tuner.meter").captureToImage()
        val flatBlock = flat.averageColorAt(probe.first.roundToInt(), probe.second.roundToInt())
        val dotAfter = flat.averageColorAt(layout.pillDotCenter(pillTextWidth).first.roundToInt(), layout.pillDotCenter(pillTextWidth).second.roundToInt())
        assertTrue(sharpBlock.red - flatBlock.red > 0.1f || sharpBlock.green - flatBlock.green > 0.1f, "needle did not move under reduce motion: $sharpBlock -> $flatBlock")
        assertTrue(abs(dotBefore.alpha - dotAfter.alpha) < 0.01f, "pill dot pulses under reduce motion")
    }
}
