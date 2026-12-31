package audio.tembra.ui.metronome

import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import audio.tembra.core.metronome.AccentPattern
import audio.tembra.core.metronome.BeatLevel
import audio.tembra.ui.designsystem.approximately
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.isCloserTo
import audio.tembra.ui.designsystem.luminance
import audio.tembra.ui.metronome.components.AccentCell
import audio.tembra.ui.metronome.components.AccentCells
import audio.tembra.ui.metronome.components.MetronomeDefaults
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The beat cells (contracts/design-system-additions.md, research R7): labels, semantics, the draw-phase light, the glow and the bar heights. */
@OptIn(ExperimentalTestApi::class)
class AccentCellsTest {

    private val zeroScale = object : MotionDurationScale {
        override val scaleFactor: Float get() = 0f
    }

    private val acccPattern = AccentPattern(listOf(BeatLevel.Accent, BeatLevel.Click, BeatLevel.Click, BeatLevel.Click))
    private val cycled = mutableListOf<Int>()
    private var secondary = Color.Unspecified
    private var surfaceContainer = Color.Unspecified
    private var pixelDensity = 1f

    private fun ComposeUiTest.setCells(telemetry: BeatTelemetry, running: Boolean = true, pattern: AccentPattern = acccPattern, currentBeat: Int = -1) {
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                secondary = TembraTheme.colors.secondary
                surfaceContainer = TembraTheme.colors.surfaceContainer
                pixelDensity = LocalDensity.current.density
                Box(Modifier.width(320.dp)) {
                    AccentCells(pattern = pattern, running = running, currentBeat = currentBeat, telemetry = telemetry, onCycle = { cycled += it })
                }
            }
        }
        repeat(2) { mainClock.advanceTimeByFrame() }
    }

    private fun ComposeUiTest.barBox(beat: Int): ImageBitmap = onNodeWithTag("metronome.cell.$beat.bar", useUnmergedTree = true).captureToImage()

    /** The 3 × 3 block at the middle of the bar box's top edge, where the lit outline is drawn. */
    private fun ComposeUiTest.topEdge(beat: Int): Color {
        val image = barBox(beat)
        return image.averageColorAt(image.width / 2, 1)
    }

    /** Beside the bar, in the box's padding at mid-height: only a glow tints it. */
    private fun ComposeUiTest.besideTheBar(beat: Int): Color {
        val image = barBox(beat)
        val x = (MetronomeDefaults.BarBoxPadding.value * pixelDensity / 2).roundToInt()
        return image.averageColorAt(x, image.height / 2)
    }

    private fun Color.pinkness(): Float = red - green

    /**
     * The cells share the row's whole pixels, so a gap that is no whole number of them (4 dp at 450 dpi are 11.25 px) must
     * not push the last one onto a second row (2026-12-31: 3/4 on a 1080 px wide phone at 450 dpi).
     */
    @Test
    fun theCellsKeepOneRowAtEveryDensityWhereEachHas44dp() = runComposeUiTest {
        var density by mutableFloatStateOf(1f)
        var pattern by mutableStateOf(acccPattern)
        var widthPx by mutableIntStateOf(320)
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalDensity provides Density(density)) {
                    Layout(content = {
                        AccentCells(pattern = pattern, running = false, currentBeat = -1, telemetry = ScriptedBeatTelemetry(), onCycle = {}, gap = 4.dp)
                    }) { measurables, _ ->
                        val cells = measurables.single().measure(Constraints(maxWidth = widthPx))
                        layout(cells.width, cells.height) { cells.place(0, 0) }
                    }
                }
            }
        }
        for (dpi in listOf(213, 260, 420, 450, 560)) for (beats in 2..7) {
            density = dpi / 160f
            pattern = AccentPattern(List(beats) { BeatLevel.Click })
            // As many neighbouring widths as there are cells: every remainder their share of the row can leave.
            for (extra in 0 until beats) {
                widthPx = (340 * density).roundToInt() + extra
                repeat(2) { mainClock.advanceTimeByFrame() }
                val tops = (1..beats).map { onNodeWithTag("metronome.cell.$it").fetchSemanticsNode().positionInRoot.y }
                assertEquals(1, tops.distinct().size, "$beats cells in $widthPx px at $dpi dpi: $tops")
            }
        }
    }

    @Test
    fun rendersOneCellPerBeatWithLabelsAndSemantics() = runComposeUiTest {
        setCells(ScriptedBeatTelemetry())
        val levels = listOf("Accent", "Click", "Click", "Click")
        for (beat in 1..4) {
            onNodeWithTag("metronome.cell.$beat")
                .assertContentDescriptionEquals("Beat $beat")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, levels[beat - 1]))
                .assertWidthIsAtLeast(44.dp)
                .assertHeightIsAtLeast(44.dp)
            // The drawn label is there, but out of the accessibility tree: the state already names the level.
            onNodeWithTag("metronome.cell.$beat.label", useUnmergedTree = true).assertExists()
            onNodeWithTag("metronome.cell.$beat").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Text))
        }
        onNodeWithTag("metronome.cell.5").assertDoesNotExist()
    }

    /** The 10 Hz sample names the playing cell to accessibility; the light itself stays in the draw phase. */
    @Test
    fun theCurrentBeatIsAnnouncedAsPlaying() = runComposeUiTest {
        setCells(ScriptedBeatTelemetry(), currentBeat = 2)
        onNodeWithTag("metronome.cell.3").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Click, playing"))
        onNodeWithTag("metronome.cell.1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Accent"))
        onNodeWithTag("metronome.cell.2").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Click"))
    }

    /** Hover raises the cell's card and keyboard focus draws the `primary` ring (injected interaction source). */
    @Test
    fun hoverAndFocusShowOnACell() = runComposeUiTest {
        val source = MutableInteractionSource()
        var primary = Color.Unspecified
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                primary = TembraTheme.colors.primary
                pixelDensity = LocalDensity.current.density
                Box(Modifier.width(80.dp)) {
                    AccentCell(index = 1, level = BeatLevel.Click, lit = { false }, playing = false, onClick = {}, interactionSource = source, testTag = "cell")
                }
            }
        }
        repeat(2) { mainClock.advanceTimeByFrame() }
        // Inside the cell's padding, clear of the bar box: the card's own fill.
        fun card(): Color {
            val image = onNodeWithTag("cell").captureToImage()
            return image.averageColorAt((MetronomeDefaults.CellPadding.value * pixelDensity / 2).roundToInt(), image.height - (MetronomeDefaults.CellPadding.value * pixelDensity / 2).roundToInt() - 2 * pixelDensity.roundToInt(), radius = 0)
        }
        fun edge(): Color {
            val image = onNodeWithTag("cell").captureToImage()
            return image.averageColorAt(image.width / 2, pixelDensity.roundToInt() / 2, radius = 0)
        }
        val restCard = card()
        val restEdge = edge()
        runOnIdle { source.tryEmit(HoverInteraction.Enter()) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        val hoverCard = card()
        assertTrue(hoverCard.luminance() > restCard.luminance() + 0.005f, "hover did not raise the card: $restCard -> $hoverCard")
        runOnIdle { source.tryEmit(FocusInteraction.Focus()) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        val focusEdge = edge()
        assertTrue(focusEdge.isCloserTo(primary, restEdge), "focus drew no primary ring: $restEdge -> $focusEdge")
    }

    @Test
    fun theScriptedBeatIsOutlined() = runComposeUiTest {
        setCells(ScriptedBeatTelemetry(litBeat = 1))
        mainClock.advanceTimeByFrame()
        val lit = topEdge(2)
        assertTrue(lit.isCloserTo(secondary, surfaceContainer), "cell 2 is not outlined: $lit")
        val other = topEdge(1)
        assertFalse(other.isCloserTo(secondary, surfaceContainer), "cell 1 is outlined: $other")
        assertFalse(topEdge(3).isCloserTo(secondary, surfaceContainer), "cell 3 is outlined")
    }

    @Test
    fun nothingIsReadOrLitWhileStopped() = runComposeUiTest {
        val telemetry = ScriptedBeatTelemetry(litBeat = 1)
        setCells(telemetry, running = false)
        mainClock.advanceTimeByFrame()
        assertEquals(0, telemetry.calls)
        for (beat in 1..4) assertFalse(topEdge(beat).isCloserTo(secondary, surfaceContainer), "cell $beat is outlined while stopped")
    }

    /** Widths whose pixel rounding once pushed the fourth cell onto a second row (found on the iPhone 17 simulator). */
    @Test
    fun fourBeatsStayInOneRowAtAnyWidth() = runComposeUiTest {
        var width by mutableStateOf(331.dp)
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                Box(Modifier.width(width)) {
                    AccentCells(pattern = acccPattern, running = false, currentBeat = -1, telemetry = ScriptedBeatTelemetry(), onCycle = {})
                }
            }
        }
        for (candidate in listOf(331.dp, 337.3.dp, 346.dp, 353.7.dp, 354.dp, 369.dp, 402.dp)) {
            width = candidate
            repeat(2) { mainClock.advanceTimeByFrame() }
            val tops = (1..4).map { onNodeWithTag("metronome.cell.$it").getUnclippedBoundsInRoot().top }
            assertTrue(tops.all { it == tops.first() }, "at $candidate the cells are not in one row: $tops")
        }
    }

    /**
     * One row whenever every cell keeps 44 dp (design iteration D1, spec FR-028): at the Pixel 6 Pro's 363 dp card width
     * 7/8 stays in one row of 44 dp cells too narrow for "ACCENT", so no cell draws its label and the bar alone shows
     * the level; 5/4 and 4/4 cells are wide enough and keep their labels.
     */
    @Test
    fun cellsKeepOneRowAndDropTheirLabelsWhenTooNarrowForThem() = runComposeUiTest {
        var beats by mutableStateOf(7)
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                Box(Modifier.width(363.dp)) {
                    val pattern = AccentPattern(List(beats) { if (it == 0) BeatLevel.Accent else BeatLevel.Click })
                    AccentCells(pattern = pattern, running = false, currentBeat = -1, telemetry = ScriptedBeatTelemetry(), onCycle = {})
                }
            }
        }
        for ((count, labelled) in listOf(7 to false, 5 to true, 4 to true)) {
            beats = count
            repeat(2) { mainClock.advanceTimeByFrame() }
            val cells = (1..count).map { onNodeWithTag("metronome.cell.$it").getUnclippedBoundsInRoot() }
            assertEquals(1, cells.map { it.top }.distinct().size, "$count cells at 363 dp: rows at ${cells.map { it.top }}")
            for (cell in cells) assertTrue(cell.width >= 44.dp - 0.5.dp, "$count cells at 363 dp: a cell is ${cell.width}")
            for (n in 1..count) {
                val label = onNodeWithTag("metronome.cell.$n.label", useUnmergedTree = true)
                if (labelled) label.assertExists() else label.assertDoesNotExist()
            }
            // The level is still announced without the drawn label.
            onNodeWithTag("metronome.cell.1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Accent"))
        }
    }

    /**
     * A phone's landscape settings column (about 200 dp inside its card) cannot hold seven 44 dp cells in one row, so
     * the cells wrap as before: three with a whole "ACCENT" label per row, 7/8 in three rows (3 + 3 + 1).
     */
    @Test
    fun aNarrowColumnWrapsIntoAsManyRowsAsTheLabelsNeed() = runComposeUiTest {
        mainClock.autoAdvance = false
        var labelWidth = 0.dp
        setContent {
            TembraTheme {
                // The widest label at its full size, as the row measures it.
                val measurer = rememberTextMeasurer()
                val style = TembraTheme.typographyExtras.microLabel.copy(fontWeight = FontWeight.Bold)
                val density = LocalDensity.current
                labelWidth = with(density) { measurer.measure("ACCENT", style).size.width.toDp() }
                Box(Modifier.width(200.dp)) {
                    val pattern = AccentPattern(List(7) { if (it == 0) BeatLevel.Accent else BeatLevel.Click })
                    AccentCells(pattern = pattern, running = false, currentBeat = -1, telemetry = ScriptedBeatTelemetry(), onCycle = {})
                }
            }
        }
        repeat(2) { mainClock.advanceTimeByFrame() }
        val cell = onNodeWithTag("metronome.cell.1").getUnclippedBoundsInRoot()
        val room = cell.width - MetronomeDefaults.CellPadding * 2
        assertTrue(room >= labelWidth - 0.5.dp, "a ${cell.width} cell leaves $room for ACCENT, which needs $labelWidth")
        val tops = (1..7).map { onNodeWithTag("metronome.cell.$it").getUnclippedBoundsInRoot().top }
        assertEquals(3, tops.distinct().size, "7 cells at 200 dp: rows at $tops")
        val text = onNodeWithTag("metronome.cell.1.label", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(text.left >= cell.left && text.right <= cell.right, "ACCENT ($text) leaves its cell ($cell)")
    }

    @Test
    fun clickingACellCyclesIt() = runComposeUiTest {
        setCells(ScriptedBeatTelemetry())
        onNodeWithTag("metronome.cell.3").performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(2), cycled)
    }

    @Test
    fun theAccentBarGlowsInSecondary() = runComposeUiTest {
        setCells(ScriptedBeatTelemetry())
        val accent = besideTheBar(1)
        val click = besideTheBar(2)
        assertTrue(accent.pinkness() > click.pinkness() + 0.03f, "no secondary glow beside the Accent bar: $accent against $click")
    }

    @Test
    fun theGlowIsStaticUnderReduceMotion() = runComposeUiTest(effectContext = zeroScale) {
        setCells(ScriptedBeatTelemetry())
        val before = besideTheBar(1)
        mainClock.advanceTimeBy(1000)
        val after = besideTheBar(1)
        assertTrue(before.approximately(after, 0.01f) && abs(before.alpha - after.alpha) < 0.01f, "the glow changed under reduce motion: $before -> $after")
    }

    @Test
    fun barHeightsFollowTheLevel() = runComposeUiTest {
        setCells(ScriptedBeatTelemetry(), pattern = AccentPattern(listOf(BeatLevel.Accent, BeatLevel.Click, BeatLevel.Sub, BeatLevel.Click)))
        fun ratio(beat: Int): Float {
            val box = onNodeWithTag("metronome.cell.$beat.bar", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val bar = onNodeWithTag("metronome.cell.$beat.level", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val inner = (box.bottom - box.top) - MetronomeDefaults.BarBoxPadding * 2
            return (bar.bottom - bar.top) / inner
        }
        assertTrue(ratio(1) >= 0.9f, "Accent bar ${ratio(1)}")
        assertTrue(ratio(2) >= 0.55f, "Click bar ${ratio(2)}")
        assertTrue(ratio(3) <= 0.5f, "Sub bar ${ratio(3)}")
    }
}
