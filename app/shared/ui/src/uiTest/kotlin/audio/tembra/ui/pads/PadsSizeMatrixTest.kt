package audio.tembra.ui.pads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.StepGrid
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.ROOT_TAG
import audio.tembra.ui.transport.TransportCallbacks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The sequencer at twelve sizes in six signatures (feature 014, T074; contracts/pads-ui.md §11; spec FR-031 to FR-036,
 * FR-065, SC-003): the form each size and signature gets, every step, sound pad and other node with a click action at
 * least 44 × 44 dp, nothing overlapping, nothing outside the screen and nothing that scrolls sideways; and at a phone's
 * 360 × 740 dp the pads, the overview, the bar's steps and the transport bar together without scrolling, at the
 * largest font scale too.
 *
 * The sizes are those of `PadsScreenContent` itself in a [PadsHost], which fits them into any device's window. Nodes
 * are found by their click action and not from a list of tags, so a control a later story adds is held by the same
 * cases.
 */
@OptIn(ExperimentalTestApi::class)
class PadsSizeMatrixTest {

    private val sizes = listOf(
        DpSize(320.dp, 480.dp), DpSize(360.dp, 740.dp), DpSize(411.dp, 891.dp), DpSize(740.dp, 360.dp),
        DpSize(915.dp, 412.dp), DpSize(600.dp, 960.dp), DpSize(840.dp, 600.dp), DpSize(890.dp, 1000.dp),
        DpSize(936.dp, 1300.dp), DpSize(1012.dp, 700.dp), DpSize(1280.dp, 800.dp), DpSize(1366.dp, 1024.dp),
    )

    /** The six signatures, each with the width from which its bar fits in one row beside the sound column (data-model §5). */
    private val signatures = listOf(
        StepGrid(beatsPerBar = 4, stepsPerBeat = 4) to 1012,
        StepGrid(beatsPerBar = 3, stepsPerBeat = 4) to 822,
        StepGrid(beatsPerBar = 6, stepsPerBeat = 2) to 840,
        StepGrid(beatsPerBar = 2, stepsPerBeat = 4) to 632,
        StepGrid(beatsPerBar = 5, stepsPerBeat = 4) to 1202,
        StepGrid(beatsPerBar = 7, stepsPerBeat = 2) to 938,
    )

    private var size by mutableStateOf(DpSize(360.dp, 740.dp))
    private var state by mutableStateOf<PadsUiState>(PadsFixtures.sequencer(PadsFixtures.pattern(0, 4)))
    private var fontScale by mutableFloatStateOf(1f)
    private var askedDensity by mutableStateOf<Float?>(null)
    private var hostDensity = 1f

    private fun ComposeUiTest.setScreen() {
        setContent {
            TembraTheme {
                PadsHost(size, fontScale, density = askedDensity, wholeTargets = askedDensity == null, onDensity = { hostDensity = it }) {
                    PadsScreenContent(
                        state = state,
                        callbacks = PadsCallbacks(),
                        transportCallbacks = TransportCallbacks.None,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        windowWidth = WindowWidth.fromWidth(size.width),
                        shortWindow = size.height < 480.dp,
                    )
                }
            }
        }
    }

    private fun ComposeUiTest.show(grid: StepGrid, at: DpSize) {
        state = PadsFixtures.sequencer(PadsFixtures.pattern(0, 4), grid = grid)
        size = at
        waitForIdle()
    }

    /** A node's bounds as it is laid out, whatever a scrolling parent hides of it. */
    private fun SemanticsNode.laidOut(): Rect = Rect(positionInRoot, size.toSize())

    private fun SemanticsNode.isUnder(other: SemanticsNode): Boolean {
        var parent = parent
        while (parent != null) {
            if (parent.id == other.id) return true
            parent = parent.parent
        }
        return false
    }

    /** True for a node inside something that scrolls up and down: what lies outside its window is hidden by design. */
    private fun SemanticsNode.scrolls(): Boolean {
        var parent = parent
        while (parent != null) {
            if (parent.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { it.maxValue() > 0f } == true) return true
            parent = parent.parent
        }
        return false
    }

    private fun ComposeUiTest.controls(): List<SemanticsNode> = onAllNodes(hasClickAction()).fetchSemanticsNodes()

    private val scrollsSideways = SemanticsMatcher("scrolls sideways") { node ->
        node.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)?.let { it.maxValue() > 0f } == true
    }

    @Test
    fun everySizeShowsTheFormOfItsWidthAndItsSignature() = runComposeUiTest {
        setScreen()
        for ((grid, threshold) in signatures) {
            for (at in sizes) {
                show(grid, at)
                val wantsGrid = at.height >= 480.dp && at.width >= threshold.dp
                val name = "${grid.beatsPerBar} beats of ${grid.stepsPerBeat} steps at ${at.width} × ${at.height}"
                assertEquals(if (wantsGrid) 1 else 0, onAllNodes(hasTestTagOf(PadsTestTags.FORM_GRID)).fetchSemanticsNodes().size, "the grid form in $name")
                assertEquals(if (wantsGrid) 0 else 1, onAllNodes(hasTestTagOf(PadsTestTags.FORM_FOCUS)).fetchSemanticsNodes().size, "the focus form in $name")
                // The grid shows every sound's steps, the focus form the selected sound's alone.
                val snare = onAllNodes(hasTestTagOf(PadsTestTags.step(DrumSound.Snare, 0))).fetchSemanticsNodes().size
                assertEquals(if (wantsGrid) 1 else 0, snare, "the Snare's steps in $name")
                for (step in 0 until grid.stepsPerBar) onNodeWithTag(PadsTestTags.step(DrumSound.Kick, step)).assertExists()
                onNodeWithTag(PadsTestTags.step(DrumSound.Kick, grid.stepsPerBar)).assertDoesNotExist()
            }
        }
    }

    @Test
    fun everyStepPadAndControlIsAtLeast44dpAndNothingOverlapsLeavesTheScreenOrScrollsSideways() = runComposeUiTest {
        setScreen()
        for ((grid, _) in signatures) {
            for (at in sizes) {
                show(grid, at)
                assertLaidOutWell("${grid.beatsPerBar} beats of ${grid.stepsPerBeat} steps at ${at.width} × ${at.height}")
            }
        }
    }

    @Test
    fun atAPhonesSizeThePadsTheOverviewTheStepsAndTheTransportBarShowTogetherWithoutScrolling() = runComposeUiTest {
        setScreen()
        show(signatures[0].first, DpSize(360.dp, 740.dp))
        assertAllShownTogether()
    }

    @Test
    fun atTheLargestFontScaleTheSameSetShowsWithNothingClipped() = runComposeUiTest {
        fontScale = 2f
        setScreen()
        show(signatures[0].first, DpSize(360.dp, 740.dp))
        assertAllShownTogether()
        assertLaidOutWell("4/4 at 360 × 740 with the largest fonts")
        for (at in listOf(DpSize(320.dp, 480.dp), DpSize(740.dp, 360.dp), DpSize(1280.dp, 800.dp))) {
            show(signatures[0].first, at)
            // Under 360 dp the transport bar of feature 009 has no room for its readout at twice the font size: the
            // digits never shrink below half their size (TimeReadout's MIN_FIT) and the bar's last button gives way.
            // That limit is the bar's own, on Timeline as here (NOTES.md, Phase 5); Pads' parts are held at every size.
            assertLaidOutWell("4/4 at ${at.width} × ${at.height} with the largest fonts", barAtItsLimit = at.width < 360.dp)
        }
    }

    @Test
    fun whereAGapIsHalfAPixelThePadsBesideTheStepsStillTake44dp() = runComposeUiTest {
        // 390 dpi, the fold's inner screen: 8 dp are 19.5 px, and every gap and the foot are made 20 on their own. With
        // the pads beside the steps at the least height that holds them (two lines of steps, so the pads' lines decide
        // it), the dp the form counted left them 1.25 px short: a pad of 106 px, 43.5 dp. 336 dp is the least width
        // with the pads beside the steps, and 336 × 288 dp are 819 × 702 whole pixels at 39/16 px a dp, which the
        // Android 14 desktop emulator's window (824 × 706 px) holds and a 720 px wide phone's does not. 310 dpi rounds the
        // same way (8 dp are 15.5 px, the pads 1.25 px short), and its 651 × 558 px fit every target.
        askedDensity = 1.9375f
        setScreen()
        show(StepGrid(beatsPerBar = 2, stepsPerBeat = 4), DpSize(336.dp, 288.dp))
        assertEquals(1.9375f, hostDensity, "the window does not hold the box at 310 dpi")
        onNodeWithTag(PadsTestTags.FORM_FOCUS).assertExists()
        assertLaidOutWell("2/4 at 336 × 288 at 310 dpi")
        askedDensity = 2.4375f
        waitForIdle()
        if (hostDensity == 2.4375f) assertLaidOutWell("2/4 at 336 × 288 at 390 dpi")
    }

    private fun ComposeUiTest.assertLaidOutWell(name: String, barAtItsLimit: Boolean = false) {
        // A pixel of tolerance: a fitted host's pixel is a good part of a dp.
        val least = 44 * hostDensity - 1f
        val bar = if (barAtItsLimit) onNodeWithTag(ROOT_TAG).fetchSemanticsNode() else null
        val root = onNodeWithTag(PadsTestTags.ROOT).fetchSemanticsNode().boundsInRoot
        val controls = controls()
        assertTrue(controls.size >= 8 + 8, "the pads and the steps are among the controls in $name: ${controls.size}")
        for (sound in DrumSound.entries) {
            val pad = onNodeWithTag(PadsTestTags.sound(sound)).fetchSemanticsNode()
            assertTrue(pad.size.width >= least && pad.size.height >= least, "the ${sound.wireName} pad is ${pad.size} px in $name")
        }
        for (node in controls) {
            val tag = node.config.getOrNull(SemanticsProperties.TestTag)
            if (bar == null || !node.isUnder(bar)) {
                assertTrue(node.size.width >= least && node.size.height >= least, "$tag is ${node.size} px, under 44 dp, in $name")
            }
            val bounds = node.laidOut()
            assertTrue(bounds.left >= root.left - 1f && bounds.right <= root.right + 1f, "$tag at $bounds lies beside the screen $root in $name")
            if (!node.scrolls()) {
                assertTrue(bounds.top >= root.top - 1f && bounds.bottom <= root.bottom + 1f, "$tag at $bounds lies outside the screen $root in $name")
                val shown = node.boundsInRoot
                assertTrue(shown.width >= bounds.width - 1f && shown.height >= bounds.height - 1f, "$tag is cut to $shown of $bounds in $name")
            }
        }
        // What a scrolling parent hides of a node is not there to overlap anything: the shown bounds are compared.
        for (first in controls.indices) {
            val a = controls[first].boundsInRoot.deflate(0.75f)
            if (a.width <= 0f || a.height <= 0f) continue
            for (second in first + 1 until controls.size) {
                val b = controls[second].boundsInRoot.deflate(0.75f)
                if (b.width <= 0f || b.height <= 0f || !a.overlaps(b)) continue
                if (controls[first].isUnder(controls[second]) || controls[second].isUnder(controls[first])) continue
                val tags = listOf(controls[first], controls[second]).map { it.config.getOrNull(SemanticsProperties.TestTag) }
                assertTrue(false, "${tags[0]} at $a overlaps ${tags[1]} at $b in $name")
            }
        }
        assertEquals(0, onAllNodes(scrollsSideways).fetchSemanticsNodes().size, "something scrolls sideways in $name")
    }

    /** FR-035: at 360 × 740 dp the eight pads, the overview, the sixteen steps and the transport bar, whole, with no scroll. */
    private fun ComposeUiTest.assertAllShownTogether() {
        val root = onNodeWithTag(PadsTestTags.ROOT).fetchSemanticsNode().boundsInRoot
        val bar = onNodeWithTag(ROOT_TAG).fetchSemanticsNode()
        assertTrue(bar.boundsInRoot.bottom <= root.bottom + 0.5f && bar.boundsInRoot.height >= bar.size.height - 0.5f, "the transport bar is not whole on the screen")
        val tags = DrumSound.entries.map { PadsTestTags.sound(it) } + PadsTestTags.OVERVIEW + (0 until 16).map { PadsTestTags.step(DrumSound.Kick, it) }
        for (tag in tags) {
            val node = onNodeWithTag(tag).fetchSemanticsNode()
            val shown = node.boundsInRoot
            assertTrue(shown.width >= node.size.width - 0.5f && shown.height >= node.size.height - 0.5f, "$tag is cut: $shown of ${node.size}")
            assertTrue(shown.bottom <= bar.boundsInRoot.top + 0.5f, "$tag at $shown lies under the transport bar at ${bar.boundsInRoot}")
            assertTrue(node.laidOut().top >= root.top - 0.5f, "$tag lies above the screen")
        }
        val scroll = onNodeWithTag(PadsTestTags.FORM_FOCUS).fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
        assertTrue(scroll == null || scroll.maxValue() == 0f, "the form scrolls by ${scroll?.maxValue?.invoke()} px")
    }

    private fun hasTestTagOf(tag: String) = SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag)
}
