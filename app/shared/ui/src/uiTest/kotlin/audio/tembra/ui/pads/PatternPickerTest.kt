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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.TrackId
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The pattern picker (feature 014, T107; contracts/pads-ui.md §4; spec FR-023, FR-024, FR-030): the toolbar's pill names
 * the pattern on show, with its track's name before it where the project has more than one drum track, and opens a
 * list of the project's pattern clips, grouped by drum track in time order and the one on show checked, then
 * "Add pattern" and "Duplicate". A pattern chosen is asked for; the two actions are unavailable while nothing is
 * editable, and a pattern can still be shown then.
 */
@OptIn(ExperimentalTestApi::class)
class PatternPickerTest {

    private val drums = TrackId("drums")
    private val drums2 = TrackId("drums-2")
    private val one = PatternGroupUi(
        drums,
        "Drums",
        persistentListOf(
            PatternEntryUi(ClipId("pattern-1"), "Pattern 1 · bars 1–4", shown = true),
            PatternEntryUi(ClipId("pattern-2"), "Pattern 2 · bars 5–8", shown = false),
        ),
    )
    private val two = PatternGroupUi(drums2, "Drums 2", persistentListOf(PatternEntryUi(ClipId("pattern-3"), "Pattern 3 · bars 1–2", shown = false)))

    private var groups by mutableStateOf<ImmutableList<PatternGroupUi>>(persistentListOf(one))
    private var trackName by mutableStateOf<String?>(null)
    private var editable by mutableStateOf(true)
    private val chosen = mutableListOf<ClipId>()
    private var adds = 0
    private var duplicates = 0

    private fun ComposeUiTest.setScreen() {
        setContent {
            TembraTheme {
                PadsHost(DpSize(360.dp, 740.dp)) {
                    val callbacks = remember {
                        PadsCallbacks(onSelectPattern = { chosen += it }, onAddPattern = { adds++ }, onDuplicate = { duplicates++ })
                    }
                    PadsSequencer(
                        state = PadsFixtures.sequencer(editable = editable, trackName = trackName).copy(patterns = groups),
                        callbacks = callbacks,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        windowWidth = WindowWidth.Compact,
                        shortWindow = false,
                    )
                }
            }
        }
    }

    private fun ComposeUiTest.open() {
        onNodeWithTag(PadsTestTags.PICKER).performClick()
        waitForIdle()
    }

    @Test
    fun thePillNamesThePatternOnShowAndOpensItsListThenAddAndDuplicate() = runComposeUiTest {
        setScreen()
        // The pill's text is its look; assistive technology reads its name, which carries the same words.
        onNodeWithTag(PadsTestTags.PICKER).assertContentDescriptionEquals("Pattern: Pattern 1").assertIsEnabled()
        open()
        val rows = listOf(PadsTestTags.pickerEntry(0), PadsTestTags.pickerEntry(1), PadsTestTags.PICKER_ADD, PadsTestTags.PICKER_DUPLICATE)
        for ((row, text) in rows.zip(listOf("Pattern 1 · bars 1–4", "Pattern 2 · bars 5–8", "Add pattern", "Duplicate"))) onNodeWithTag(row).assertTextEquals(text)
        val tops = rows.map { boundsOf(it).top }
        assertEquals(tops.sorted(), tops, "the rows are not in their order")
        onNodeWithTag(PadsTestTags.pickerEntry(0) + ".check", useUnmergedTree = true).assertExists()
        onNodeWithTag(PadsTestTags.pickerEntry(1) + ".check", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.pickerTrack(0)).assertDoesNotExist() // one drum track needs no heading
    }

    @Test
    fun aPatternChosenIsAskedForAndAddAndDuplicateAskForTheirs() = runComposeUiTest {
        setScreen()
        open()
        onNodeWithTag(PadsTestTags.pickerEntry(1)).performClick()
        waitForIdle()
        assertEquals(listOf(ClipId("pattern-2")), chosen)
        onNodeWithTag(PadsTestTags.pickerEntry(1)).assertDoesNotExist() // the list closed
        open()
        onNodeWithTag(PadsTestTags.PICKER_ADD).performClick()
        open()
        onNodeWithTag(PadsTestTags.PICKER_DUPLICATE).performClick()
        waitForIdle()
        assertEquals(1, adds)
        assertEquals(1, duplicates)
    }

    @Test
    fun withTwoDrumTracksEachIsNamedAboveItsPatternsAndThePillNamesTheTrack() = runComposeUiTest {
        groups = persistentListOf(one, two)
        trackName = "Drums"
        setScreen()
        onNodeWithTag(PadsTestTags.PICKER).assertContentDescriptionEquals("Pattern: Drums · Pattern 1")
        open()
        val rows = listOf(
            PadsTestTags.pickerTrack(0), PadsTestTags.pickerEntry(0), PadsTestTags.pickerEntry(1),
            PadsTestTags.pickerTrack(1), PadsTestTags.pickerEntry(2), PadsTestTags.PICKER_ADD, PadsTestTags.PICKER_DUPLICATE,
        )
        val texts = listOf("Drums", "Pattern 1 · bars 1–4", "Pattern 2 · bars 5–8", "Drums 2", "Pattern 3 · bars 1–2", "Add pattern", "Duplicate")
        for ((row, text) in rows.zip(texts)) onNodeWithTag(row).assertTextEquals(text)
        val tops = rows.map { boundsOf(it).top }
        assertEquals(tops.sorted(), tops, "the rows are not in their order")
        onNodeWithTag(PadsTestTags.pickerTrack(0)).assertIsNotEnabled() // a heading, not a choice
        onNodeWithTag(PadsTestTags.pickerEntry(2)).performClick()
        waitForIdle()
        assertEquals(listOf(ClipId("pattern-3")), chosen)
    }

    @Test
    fun whileNothingIsEditableAddAndDuplicateAreUnavailableAndAPatternCanStillBeShown() = runComposeUiTest {
        editable = false
        setScreen()
        open()
        onNodeWithTag(PadsTestTags.PICKER_ADD).assertIsNotEnabled()
        onNodeWithTag(PadsTestTags.PICKER_DUPLICATE).assertIsNotEnabled()
        onNodeWithTag(PadsTestTags.pickerEntry(1)).assertIsEnabled().performClick()
        waitForIdle()
        assertEquals(listOf(ClipId("pattern-2")), chosen)
        assertTrue(adds == 0 && duplicates == 0)
    }
}
