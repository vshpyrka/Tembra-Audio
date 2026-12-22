package audio.tembra.ui.pads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.StepGrid
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.TransportCallbacks
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The grid form (feature 014, T075; contracts/pads-ui.md §5, §6.2; spec FR-033): eight rows in the kit's order, each
 * with its pad, the place for its controls and the bar's steps, under a header row that numbers the beats; the beats
 * set apart by a wider gap and by shading; the rows scrolling under the header where eight do not fit; and the
 * pointer's rules of a field of rows: a touch that moves up or down first scrolls and changes nothing, one that moves
 * along a row paints it.
 *
 * The screen is rendered whole in a [PadsHost] of a size that gives the grid, from a pattern the test holds; the
 * callbacks record what was asked and change the pattern as the session would.
 */
@OptIn(ExperimentalTestApi::class)
class PadsGridFormTest {

    private var pattern by mutableStateOf(Pattern.empty())
    private var grid by mutableStateOf(PadsFixtures.grid)
    private var selected by mutableStateOf(DrumSound.Kick)
    private var size by mutableStateOf(DpSize(1280.dp, 800.dp))
    private var hostDensity = 1f
    private val asked = mutableListOf<String>()
    private var ground = Color.Unspecified
    private var groundAlternate = Color.Unspecified

    private fun set(sound: DrumSound, step: Int, level: HitLevel?) {
        val address = StepAddress(sound, 0, step)
        pattern = if (level != null) pattern.with(address, level) else pattern.without(address)
    }

    private val callbacks = PadsCallbacks(
        onSoundPress = { asked += "press ${it.wireName}" },
        onStepTap = { sound, step ->
            asked += "tap ${sound.wireName} $step"
            set(sound, step, if (pattern[StepAddress(sound, 0, step)] == null) HitLevel.Normal else null)
        },
        onPaintStart = { asked += "paintStart" },
        onPaint = { sound, step, level, _ ->
            asked += "paint ${sound.wireName} $step ${level?.name}"
            set(sound, step, level)
        },
        onPaintEnd = { asked += "paintEnd" },
    )

    private fun ComposeUiTest.setScreen() {
        setContent {
            TembraTheme {
                ground = TembraTheme.daw.surfaceLevel1
                groundAlternate = TembraTheme.daw.canvasLevel0
                PadsHost(size, onDensity = { hostDensity = it }) {
                    PadsScreenContent(
                        state = PadsFixtures.sequencer(pattern, grid = grid, selected = selected),
                        callbacks = callbacks,
                        transportCallbacks = TransportCallbacks.None,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        windowWidth = WindowWidth.fromWidth(size.width),
                        shortWindow = size.height < 480.dp,
                    )
                }
            }
        }
    }

    private fun px(dp: Float): Float = dp * hostDensity

    private fun step(sound: DrumSound, step: Int) = PadsTestTags.step(sound, step)

    /** How far the rows have scrolled and how far they can, in pixels; null where they do not scroll. */
    private fun ComposeUiTest.rowsScroll(): Pair<Float, Float>? =
        onNodeWithTag(PadsTestTags.GRID_ROWS).fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { it.value() to it.maxValue() }

    // --- What the grid shows -------------------------------------------------------------------------------------------

    @Test
    fun eightRowsInTheKitsOrderEachHoldItsPadThePlaceForItsControlsAndTheBarsSteps() = runComposeUiTest {
        selected = DrumSound.Clap
        setScreen()
        onNodeWithTag(PadsTestTags.FORM_GRID).assertExists()
        onNodeWithTag(PadsTestTags.FORM_FOCUS).assertDoesNotExist()
        // The grid is the overview, and every row names its sound on its pad.
        onNodeWithTag(PadsTestTags.OVERVIEW).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.SOUND_NAME).assertDoesNotExist()
        var above = Float.NEGATIVE_INFINITY
        for (sound in DrumSound.entries) {
            val pad = boundsOf(PadsTestTags.sound(sound))
            val controls = boundsOf(PadsTestTags.soundControls(sound))
            val steps = (0 until 16).map { boundsOf(step(sound, it)) }
            assertTrue(pad.top >= above - 0.5f, "${sound.wireName} does not lie under the sound before it")
            above = pad.bottom
            assertTrue(abs(pad.width - px(96f)) <= 1f, "the ${sound.wireName} pad is ${pad.width} px wide, not 96 dp")
            assertTrue(pad.height >= px(44f) - 1f, "the ${sound.wireName} pad is ${pad.height} px high")
            assertTrue(controls.left >= pad.right - 0.5f && controls.width >= px(132f) - 1f, "the place for ${sound.wireName}'s controls is $controls beside $pad")
            assertTrue(steps[0].left >= controls.right - 0.5f, "${sound.wireName}'s steps begin under its controls")
            for (index in steps.indices) {
                assertTrue(abs(steps[index].top - steps[0].top) < 1f, "step ${index + 1} of ${sound.wireName} is not on its row's line")
                assertTrue(steps[index].width >= px(44f) - 1f && steps[index].height >= px(44f) - 1f, "step ${index + 1} of ${sound.wireName} is ${steps[index].size}")
                if (index > 0) assertTrue(steps[index].left >= steps[index - 1].right - 0.5f, "step ${index + 1} of ${sound.wireName} overlaps the step before")
            }
            assertTrue(abs(steps[0].center.y - pad.center.y) <= 1.5f, "${sound.wireName}'s steps do not lie beside its pad")
            val node = onNodeWithTag(PadsTestTags.sound(sound))
            if (sound == DrumSound.Clap) node.assertIsSelected() else node.assertIsNotSelected()
        }
    }

    @Test
    fun aHeaderRowNumbersTheBeatsOverTheirFirstSteps() = runComposeUiTest {
        setScreen()
        val header = boundsOf(PadsTestTags.GRID_HEADER)
        assertTrue(header.bottom <= boundsOf(step(DrumSound.Kick, 0)).top + 0.5f, "the header does not lie above the first row")
        for (beat in 0 until 4) {
            onNodeWithTag(PadsTestTags.gridBeat(beat)).assertTextEquals("${beat + 1}")
            val number = boundsOf(PadsTestTags.gridBeat(beat))
            val first = boundsOf(step(DrumSound.Kick, beat * 4))
            assertTrue(number.left >= first.left - 1f && number.left < first.right, "beat ${beat + 1}'s number at $number does not stand over its first step $first")
        }
        onNodeWithTag(PadsTestTags.gridBeat(4)).assertDoesNotExist()
        // Six eighths: six beats of two steps.
        grid = StepGrid(beatsPerBar = 6, stepsPerBeat = 2)
        waitForIdle()
        for (beat in 0 until 6) {
            onNodeWithTag(PadsTestTags.gridBeat(beat)).assertTextEquals("${beat + 1}")
            val number = boundsOf(PadsTestTags.gridBeat(beat))
            val first = boundsOf(step(DrumSound.Kick, beat * 2))
            assertTrue(number.left >= first.left - 1f && number.left < first.right, "beat ${beat + 1}'s number at $number does not stand over its first step $first")
        }
        onNodeWithTag(PadsTestTags.gridBeat(6)).assertDoesNotExist()
    }

    @Test
    fun inAWindowTallerThanEightRowsNeedTheRowsStandRightUnderTheHeader() = runComposeUiTest {
        // 1 400 dp of height give the rows far more than eight of the tallest (64 dp) need: what is left lies below
        // them, the beats' numbers stay over their steps.
        size = DpSize(1280.dp, 1400.dp)
        setScreen()
        val header = boundsOf(PadsTestTags.GRID_HEADER)
        val kick = boundsOf(step(DrumSound.Kick, 0))
        assertTrue(kick.top - header.bottom <= px(1f), "the first row lies ${kick.top - header.bottom} px under the header")
        assertTrue(boundsOf(PadsTestTags.sound(DrumSound.Kick)).top - header.bottom <= px(1f), "the first pad does not stand under the header")
        assertEquals(0f, rowsScroll()?.second ?: 0f, "eight rows that fit scroll")
    }

    @Test
    fun theBeatsAreSetApartByAWiderGapAndByShading() = runComposeUiTest {
        setScreen()
        val steps = (0 until 16).map { boundsOf(step(DrumSound.Snare, it)) }
        val within = steps[1].left - steps[0].right
        val between = steps[4].left - steps[3].right
        assertTrue(abs(within - px(2f)) <= 1f, "steps of one beat lie $within px apart, not 2 dp")
        assertTrue(abs(between - px(8f)) <= 1f, "two beats lie $between px apart, not 8 dp")
        assertTrue(abs((steps[8].left - steps[7].right) - between) <= 1f && abs((steps[12].left - steps[11].right) - between) <= 1f, "every beat is set apart alike")
        val image = onRoot().captureToImage()
        for (index in 0 until 16) {
            val expected = if ((index / 4) % 2 == 0) ground else groundAlternate
            val seen = colorIn(image, step(DrumSound.Snare, index), fx = 0.5f, fy = 0.5f)
            assertTrue(seen.distanceTo(expected) < 0.04f, "step ${index + 1} is drawn on $seen, not on its beat's ground $expected")
        }
        assertTrue(ground.distanceTo(groundAlternate) > 0.02f, "the two grounds are one colour")
    }

    @Test
    fun whereEightRowsDoNotFitTheyScrollUnderTheHeader() = runComposeUiTest {
        // Not a short window, and 388 dp between the toolbar and the transport bar: eight rows of 44 dp need 416.
        size = DpSize(1012.dp, 500.dp)
        setScreen()
        onNodeWithTag(PadsTestTags.FORM_GRID).assertExists()
        val range = rowsScroll()
        assertTrue(range != null && range.first == 0f && range.second > 0f, "the rows do not scroll: $range")
        val header = boundsOf(PadsTestTags.GRID_HEADER)
        val crash = onNodeWithTag(PadsTestTags.sound(DrumSound.Crash)).fetchSemanticsNode()
        assertTrue(crash.boundsInRoot.height < crash.size.height - 1f, "the last row is whole before any scroll: ${crash.boundsInRoot}")
        onNodeWithTag(PadsTestTags.sound(DrumSound.Crash)).performScrollTo()
        waitForIdle()
        val shown = onNodeWithTag(PadsTestTags.sound(DrumSound.Crash)).fetchSemanticsNode()
        assertTrue(shown.boundsInRoot.height >= shown.size.height - 1f, "the last row is not whole after the scroll: ${shown.boundsInRoot}")
        assertEquals(header, boundsOf(PadsTestTags.GRID_HEADER), "the header moved with the rows")
        val kick = onNodeWithTag(PadsTestTags.sound(DrumSound.Kick)).fetchSemanticsNode()
        assertTrue(kick.positionInRoot.y < header.bottom, "the first row did not go up under the header")
        assertTrue(kick.boundsInRoot.height <= 0f || kick.boundsInRoot.top >= header.bottom - 0.5f, "the first row shows over the header: ${kick.boundsInRoot}")
        // In a taller window nothing scrolls.
        size = DpSize(1012.dp, 700.dp)
        waitForIdle()
        val tall = rowsScroll()
        assertTrue(tall == null || tall.second == 0f, "the rows scroll with room for all eight: $tall")
    }

    // --- The pointer on a field of rows ------------------------------------------------------------------------------------

    @Test
    fun aTouchThatMovesUpOrDownFirstScrollsTheRowsAndChangesNothing() = runComposeUiTest {
        size = DpSize(1012.dp, 500.dp)
        setScreen()
        val from = stepCentre(2, DrumSound.OpenHat)
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(from)
            repeat(8) { moveBy(Offset(0f, -viewConfiguration.touchSlop)) }
            up()
        }
        waitForIdle()
        assertEquals(emptyList(), asked, "a touch that went up the rows changed a step")
        assertTrue(pattern.hits.isEmpty(), "the pattern changed: ${pattern.hits}")
        val range = rowsScroll()
        assertTrue(range != null && range.first > 0f, "the rows did not scroll: $range")
    }

    @Test
    fun aTouchThatMovesUpOrDownFirstChangesNothingWhereTheRowsDoNotScroll() = runComposeUiTest {
        setScreen()
        val from = stepCentre(2, DrumSound.OpenHat)
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(from)
            repeat(4) { moveBy(Offset(0f, -viewConfiguration.touchSlop)) }
            // Along the rows afterwards: the touch was given up, it paints nothing.
            repeat(4) { moveBy(Offset(viewConfiguration.touchSlop * 2, 0f)) }
            up()
        }
        waitForIdle()
        assertEquals(emptyList(), asked)
    }

    @Test
    fun aTouchThatMovesAlongARowPaintsThatRowAsOneGroup() = runComposeUiTest {
        setScreen()
        val from = stepCentre(1, DrumSound.Snare)
        val to = stepCentre(4, DrumSound.Snare)
        // Ends a row lower: a paint keeps to the row it began in.
        val below = stepCentre(4, DrumSound.Clap)
        onNodeWithTag(PadsTestTags.STEPS).performTouchInput {
            down(from)
            moveTo(to)
            moveTo(below)
            up()
        }
        waitForIdle()
        assertEquals(
            listOf("paintStart", "paint snare 1 Normal", "paint snare 2 Normal", "paint snare 3 Normal", "paint snare 4 Normal", "paintEnd"),
            asked,
        )
        assertEquals(setOf(1, 2, 3, 4), pattern.hits.keys.filter { it.sound == DrumSound.Snare }.map { it.step }.toSet())
        assertTrue(pattern.hits.keys.all { it.sound == DrumSound.Snare }, "another row changed: ${pattern.hits.keys}")
    }

    @Test
    fun aTapOnAStepOfAnyRowAsksForThatSoundAndStep() = runComposeUiTest {
        setScreen()
        onNodeWithTag(step(DrumSound.ClosedHat, 7)).performClick()
        onNodeWithTag(step(DrumSound.Crash, 15)).performClick()
        assertEquals(listOf("tap closedHat 7", "tap crash 15"), asked)
    }

    @Test
    fun aRowsPadPlaysAndSelectsAtThePress() = runComposeUiTest {
        setScreen()
        onNodeWithTag(PadsTestTags.sound(DrumSound.LowTom)).performTouchInput { down(center) }
        assertEquals(listOf("press lowTom"), asked)
        onNodeWithTag(PadsTestTags.sound(DrumSound.LowTom)).performTouchInput { up() }
    }
}
