package audio.tembra.ui.pads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.toImmutableList

/**
 * The pattern's quick tools (feature 014, US7; contracts/pads-ui.md §4, §7; spec FR-058 to FR-060): "Beats", a menu of
 * the signature's beats; a sound's "Fill" with its three choices and "Clear"; and "Clear pattern", a button that acts
 * at once. Under 600 dp Beats and Clear pattern are entries of the toolbar's overflow. What they ask for is recorded;
 * the view model's test holds what it does to the pattern and the snackbar that follows a clear.
 */
@OptIn(ExperimentalTestApi::class)
class PadsToolsTest {

    private val fourFour = listOf("Rock", "Pop", "Hip-Hop", "House", "Funk", "Reggaeton", "Drum and Bass", "Ballad").map { BeatUi(it, it) }.toImmutableList()

    private var editable by mutableStateOf(true)
    private val beatsAsked = mutableListOf<String>()
    private val fills = mutableListOf<Pair<DrumSound, Int>>()
    private val cleared = mutableListOf<DrumSound>()
    private var patternClears = 0

    private fun ComposeUiTest.setSequencer(at: DpSize, width: WindowWidth, selected: DrumSound = DrumSound.Kick) {
        setContent {
            TembraTheme {
                PadsHost(at) {
                    val state = PadsFixtures.sequencer(PadsFixtures.pattern(0, 4), selected = selected, editable = editable)
                        .copy(beats = fourFour)
                    val callbacks = remember {
                        PadsCallbacks(
                            onBeat = { beatsAsked += it },
                            onFill = { sound, every -> fills += sound to every },
                            onClearSound = { cleared += it },
                            onClearPattern = { patternClears++ },
                        )
                    }
                    PadsSequencer(
                        state = state,
                        callbacks = callbacks,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        windowWidth = width,
                        shortWindow = false,
                        controls = rememberPatternControls(state, callbacks),
                    )
                }
            }
        }
    }

    // --- Beats (FR-058) ---------------------------------------------------------------------------------------------------

    @Test
    fun theBeatsMenuListsTheSignaturesBeatsInOrderAndAsksForTheOneChosen() = runComposeUiTest {
        setSequencer(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.BEATS).assertContentDescriptionEquals("Beats").assertIsEnabled().performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.BEATS_MENU).assertExists()
        var above = Float.NEGATIVE_INFINITY
        for ((index, beat) in fourFour.withIndex()) {
            onNodeWithTag(PadsTestTags.beat(index)).assertTextEquals(beat.name)
            val top = boundsOf(PadsTestTags.beat(index)).top
            assertTrue(top > above, "${beat.name} is not under the beat before it")
            above = top
        }
        onNodeWithTag(PadsTestTags.beat(fourFour.size)).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.beat(2)).performClick()
        waitForIdle()
        assertEquals(listOf("Hip-Hop"), beatsAsked)
        onNodeWithTag(PadsTestTags.BEATS_MENU).assertDoesNotExist()
        onAllNodes(isDialog()).fetchSemanticsNodes().let { assertTrue(it.isEmpty(), "a beat is chosen without a question") }
    }

    // --- A sound's Fill and Clear (FR-059) ----------------------------------------------------------------------------

    @Test
    fun aSoundsMenuOffersFillWithItsThreeChoicesAndClearAndAsksForTheOneChosen() = runComposeUiTest {
        setSequencer(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        val menu = PadsTestTags.soundMenu(DrumSound.ClosedHat)
        onNodeWithTag(menu).assertIsEnabled().performClick()
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "fill")).assertTextEquals("Fill")
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "clear")).assertTextEquals("Clear")
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "level")).assertDoesNotExist()
        assertTrue(boundsOf(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "clear")).top > boundsOf(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "fill")).top)
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "fill")).performClick()
        waitForIdle()
        val choices = listOf("fill.1" to "Every step", "fill.2" to "Every 2nd step", "fill.4" to "Every 4th step")
        var above = Float.NEGATIVE_INFINITY
        for ((id, text) in choices) {
            onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, id)).assertTextEquals(text)
            val top = boundsOf(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, id)).top
            assertTrue(top > above, "$text is not under the choice before it")
            above = top
        }
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "clear")).assertDoesNotExist()
        assertTrue(fills.isEmpty(), "Fill alone asks for nothing")
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "fill.2")).performClick()
        waitForIdle()
        assertEquals(listOf(DrumSound.ClosedHat to 2), fills)
        onNodeWithTag(PadsTestTags.soundMenuList(DrumSound.ClosedHat)).assertDoesNotExist()

        // Opened again, the menu begins with its first page.
        onNodeWithTag(menu).performClick()
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "fill.2")).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "clear")).performClick()
        waitForIdle()
        assertEquals(listOf(DrumSound.ClosedHat), cleared)
        onAllNodes(isDialog()).fetchSemanticsNodes().let { assertTrue(it.isEmpty(), "Clear asks no question") }
    }

    @Test
    fun whereTheRowHasNoRoomForTheLevelTheMenuListsFillClearAndThenLevel() = runComposeUiTest {
        setSequencer(DpSize(320.dp, 640.dp), WindowWidth.Compact, selected = DrumSound.Snare)
        onNodeWithTag(PadsTestTags.soundMenu(DrumSound.Snare)).performClick()
        val order = listOf("fill" to "Fill", "clear" to "Clear", "level" to "Level…")
        var above = Float.NEGATIVE_INFINITY
        for ((id, text) in order) {
            onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.Snare, id)).assertTextEquals(text)
            val top = boundsOf(PadsTestTags.soundMenuEntry(DrumSound.Snare, id)).top
            assertTrue(top > above, "$text is not under the entry before it")
            above = top
        }
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.Snare, "fill")).performClick()
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.Snare, "fill.4")).performClick()
        waitForIdle()
        assertEquals(listOf(DrumSound.Snare to 4), fills)
    }

    // --- Clear pattern (FR-060) ---------------------------------------------------------------------------------------

    @Test
    fun clearPatternIsAButtonThatAsksAtOnceWithoutAQuestion() = runComposeUiTest {
        setSequencer(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.CLEAR).assertContentDescriptionEquals("Clear pattern").assertIsEnabled().performClick()
        waitForIdle()
        assertEquals(1, patternClears)
        onAllNodes(isDialog()).fetchSemanticsNodes().let { assertTrue(it.isEmpty(), "no question is asked") }
    }

    @Test
    fun whileNothingIsEditableTheToolsTakeNothing() = runComposeUiTest {
        editable = false
        setSequencer(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.BEATS).assertIsNotEnabled().performClick()
        onNodeWithTag(PadsTestTags.BEATS_MENU).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.CLEAR).assertIsNotEnabled().performClick()
        onNodeWithTag(PadsTestTags.soundMenu(DrumSound.Kick)).assertIsNotEnabled()
        waitForIdle()
        assertTrue(beatsAsked.isEmpty() && fills.isEmpty() && cleared.isEmpty() && patternClears == 0)
    }

    // --- Under 600 dp (FR-035) ----------------------------------------------------------------------------------------

    @Test
    fun under600dpBeatsAndClearPatternAreOverflowEntries() = runComposeUiTest {
        setSequencer(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.BEATS).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.CLEAR).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.overflowEntry("beats")).assertTextEquals("Beats")
        onNodeWithTag(PadsTestTags.overflowEntry("clearPattern")).assertTextEquals("Clear pattern")
        assertTrue(boundsOf(PadsTestTags.overflowEntry("clearPattern")).top > boundsOf(PadsTestTags.overflowEntry("beats")).top, "Clear pattern is the last of FR-029's order")
        onNodeWithTag(PadsTestTags.overflowEntry("clearPattern")).performClick()
        waitForIdle()
        assertEquals(1, patternClears, "the action's entry acts at once")
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET).assertDoesNotExist()

        onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
        onNodeWithTag(PadsTestTags.overflowEntry("beats")).performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET_TITLE).assertTextEquals("Beats")
        onNodeWithTag(PadsTestTags.BEATS).performClick()
        onNodeWithTag(PadsTestTags.beat(7)).assertTextEquals("Ballad").performClick()
        waitForIdle()
        assertEquals(listOf("Ballad"), beatsAsked)
    }

    @Test
    fun under600dpWhileNothingIsEditableTheClearPatternEntryIsUnavailable() = runComposeUiTest {
        editable = false
        setSequencer(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.overflowEntry("clearPattern")).assertIsNotEnabled().performClick()
        waitForIdle()
        assertEquals(0, patternClears)
    }
}
