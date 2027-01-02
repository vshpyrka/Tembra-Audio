package audio.tembra.ui.timeline

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.height
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.Pan
import audio.tembra.core.project.TrackId
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.MENU_ADD_AUDIO
import audio.tembra.ui.timeline.components.MENU_ADD_PATTERN
import audio.tembra.ui.timeline.components.MENU_DELETE
import audio.tembra.ui.timeline.components.MENU_EFFECTS
import audio.tembra.ui.timeline.components.MENU_MOVE_DOWN
import audio.tembra.ui.timeline.components.MENU_MOVE_UP
import audio.tembra.ui.timeline.components.MENU_PADS
import audio.tembra.ui.timeline.components.MENU_SETTINGS
import audio.tembra.ui.timeline.components.TrackHeader
import audio.tembra.ui.timeline.components.TrackHeaderCompact
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.math.abs

/** The two track headers (contracts/timeline-screen.md; T092): semantics, the M/S toggles, the menu's availability. */
@OptIn(ExperimentalTestApi::class)
class TrackHeaderTest {

    private val track = TrackUi(
        id = TrackId("t2"), name = "Track 2", label = InstrumentLabel.Guitar, colorIndex = 1, gainDb = GainDb(-2.4f),
        muted = true, soloed = false, audible = false, clips = persistentListOf(),
    )
    private val calls = mutableListOf<String>()

    /** The open menu as the row that owns it holds it (feature 011: hoisted above the two header forms). */
    private var menuOpen by mutableStateOf(false)

    private fun ComposeUiTest.setCompact(
        isFirst: Boolean = true,
        isLast: Boolean = false,
        item: TrackUi = track,
        narrow: Boolean = false,
        nameStart: Dp = 0.dp,
        width: Dp? = null,
        canOpenPads: Boolean = true,
    ) {
        setContent {
            TembraTheme {
                TrackHeaderCompact(
                    modifier = when {
                        width != null -> Modifier.requiredWidth(width)
                        narrow -> Modifier.requiredWidth(360.dp)
                        else -> Modifier
                    },
                    onArm = { calls += "arm($it)" },
                    track = item, index = 1, selected = true, isFirst = isFirst, isLast = isLast,
                    onSelect = { calls += "select" }, onMute = { calls += "mute($it)" }, onSolo = { calls += "solo($it)" },
                    onSettings = { calls += "settings" }, onEffects = { calls += "effects" }, onAddAudio = { calls += "addAudio" }, onMoveUp = { calls += "up" },
                    onMoveDown = { calls += "down" }, onDelete = { calls += "delete" },
                    menuOpen = menuOpen, onMenuOpen = { menuOpen = it },
                    nameStart = nameStart,
                    onPads = { calls += "pads" }, onAddPattern = { calls += "addPattern" }, canOpenPads = canOpenPads,
                )
            }
        }
    }

    private fun ComposeUiTest.setExpanded(item: TrackUi = track, inputTelemetry: InputTelemetry? = null) {
        setContent {
            TembraTheme {
                TrackHeader(
                    onArm = { calls += "arm($it)" },
                    inputTelemetry = inputTelemetry,
                    track = item, index = 1, selected = false, expanded = false, isFirst = false, isLast = true,
                    onSelect = { calls += "select" }, onMute = { calls += "mute($it)" }, onSolo = { calls += "solo($it)" },
                    onGain = { calls += "gain(${it.readout})" }, onExpand = { calls += "expand($it)" },
                    onSettings = { calls += "settings" }, onEffects = { calls += "effects" }, onAddAudio = { calls += "addAudio" }, onMoveUp = { calls += "up" },
                    onMoveDown = { calls += "down" }, onDelete = { calls += "delete" },
                    menuOpen = menuOpen, onMenuOpen = { menuOpen = it },
                    modifier = Modifier.height(96.dp),
                    onPads = { calls += "pads" }, onAddPattern = { calls += "addPattern" },
                )
            }
        }
    }

    /** The playhead at 0:00 must not cross the name: given a start past its usual place, the name begins there, the dot staying put. */
    @Test
    fun theCompactNameBeginsAtTheGivenStart() = runComposeUiTest {
        setCompact(nameStart = 54.dp)
        val header = onNodeWithTag(TimelineTestTags.header(1)).getUnclippedBoundsInRoot()
        // The unmerged tree: the header merges the name into its own node.
        val name = onNodeWithText("Track 2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(kotlin.math.abs((name.left - header.left - 54.dp).value) <= 1f, "the name starts ${name.left - header.left} in, not 54 dp")
    }

    /** With the name moved past 0:00 a phone's header still has room for it whole beside the chip (it used to give half the free width away). */
    @Test
    fun aMovedNameIsNotCutOffOnAPhone() = runComposeUiTest {
        setCompact(nameStart = 54.dp, width = 411.dp)
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText("Track 2", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { val _ = it(layouts) }
        val name = layouts.single()
        assertFalse(name.isLineEllipsized(0), "the name is cut off: ${name.size} wide against ${name.multiParagraph.width}, overflow ${name.didOverflowWidth}/${name.didOverflowHeight}")
    }

    @Test
    fun compactHeaderDescribesTheTrackAndIs56dp() = runComposeUiTest {
        setCompact()
        onNodeWithTag(TimelineTestTags.header(1))
            .assertContentDescriptionEquals("Track 2, Guitar, −2.4dB, muted")
            .assertHeightIsEqualTo(56.dp)
            .assertIsSelected()
        onNodeWithTag(TimelineTestTags.mute(1)).assertIsOn().assertContentDescriptionEquals("Mute")
        onNodeWithTag(TimelineTestTags.solo(1)).assertIsOff().assertContentDescriptionEquals("Solo")
    }

    @Test
    fun togglesAndTheRowReportTheirIntents() = runComposeUiTest {
        setCompact()
        onNodeWithTag(TimelineTestTags.mute(1)).performClick()
        onNodeWithTag(TimelineTestTags.solo(1)).performClick()
        // The centre of a narrow row lands on the buttons; the name area is at the left.
        onNodeWithTag(TimelineTestTags.header(1)).performTouchInput { click(Offset(24f, centerY)) }
        assertEquals(listOf("mute(false)", "solo(true)", "select"), calls)
    }

    @Test
    fun theMenuListsItsEntriesWithMoveUpUnavailableOnTheFirstTrack() = runComposeUiTest {
        setCompact(isFirst = true, isLast = false)
        onNodeWithTag(TimelineTestTags.trackMenu(1)).performClick()
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_MOVE_UP").assertIsNotEnabled()
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_MOVE_DOWN").assertIsEnabled()
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_SETTINGS").performClick()
        assertEquals(listOf("settings"), calls)
    }

    /** Feature 013 (spec FR-057; T082): "Effects" follows "Track settings" in the compact header's menu and reports the door. */
    @Test
    fun theCompactMenuOffersEffectsAfterTrackSettings() = runComposeUiTest {
        setCompact()
        onNodeWithTag(TimelineTestTags.trackMenu(1)).performClick()
        val settings = onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_SETTINGS").getUnclippedBoundsInRoot()
        val effects = onNodeWithTag("timeline.track.menu.effects").assertTextEquals("Effects").getUnclippedBoundsInRoot()
        val addAudio = onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_ADD_AUDIO").getUnclippedBoundsInRoot()
        assertTrue(effects.top >= settings.bottom - 1.dp && effects.bottom <= addAudio.top + 1.dp, "\"Effects\" $effects is not between $settings and $addAudio")
        onNodeWithTag(EffectsTestTags.TRACK_MENU_EFFECTS).performClick()
        assertEquals(listOf("effects"), calls)
    }

    /** Feature 013 (spec FR-057; T121): the entry reads the number of effects in the track's rack, in the expanded header's menu as well. */
    @Test
    fun theExpandedMenusEffectsEntryReadsTheRacksCount() = runComposeUiTest {
        setExpanded(item = track.copy(effectCount = 2))
        onNodeWithTag(TimelineTestTags.trackMenu(1)).performClick()
        val settings = onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_SETTINGS").getUnclippedBoundsInRoot()
        val effects = onNodeWithTag(EffectsTestTags.TRACK_MENU_EFFECTS).assertTextEquals("Effects · 2").getUnclippedBoundsInRoot()
        assertTrue(effects.top >= settings.bottom - 1.dp, "\"Effects\" $effects is not after \"Track settings\" $settings")
        onNodeWithTag(EffectsTestTags.TRACK_MENU_EFFECTS).performClick()
        assertEquals(listOf("effects"), calls)
    }

    /** Feature 012 (spec FR-007, FR-008; T068): the expanded header's second row reads the pan under the gain. */
    @Test
    fun expandedHeaderReadsThePanUnderTheGain() = runComposeUiTest {
        setExpanded(item = track.copy(pan = Pan(-35)))
        onNodeWithTag(TimelineTestTags.header(1)).assertContentDescriptionEquals("Track 2, Guitar, −2.4dB, L 35, muted")
        onNodeWithTag(TimelineTestTags.gain(1)).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "−2.4dB, L 35"))
        onNodeWithText("L 35", useUnmergedTree = true).assertExists()
        // 44 dp within the pixel the lane row's height rounds to: 43.4 dp on the Pixel 7 Pro's 2.625x screen (114 px).
        val height = onNodeWithTag(TimelineTestTags.gain(1)).assertWidthIsAtLeast(GAIN_READOUT_FLOOR).getUnclippedBoundsInRoot().height
        assertTrue(abs((height - 44.dp).value) <= 1f, "the readout is $height tall, not 44 dp within a pixel")
    }

    @Test
    fun expandedHeaderIs200dpWithGainAndChevron() = runComposeUiTest {
        setExpanded()
        onNodeWithTag(TimelineTestTags.header(1)).assertWidthIsEqualTo(200.dp).assertContentDescriptionEquals("Track 2, Guitar, −2.4dB, muted")
        // The readout keeps the room its text needs beside the toggles and the chevron; the pan reads under it (feature 012,
        // spec FR-007), and the arm toggle sits on the first row, where the chip was.
        onNodeWithTag(TimelineTestTags.gain(1)).assertExists().assertWidthIsAtLeast(GAIN_READOUT_FLOOR)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "−2.4dB, C"))
        val arm = onNodeWithTag(TimelineTestTags.arm(1)).getBoundsInRoot()
        val gain = onNodeWithTag(TimelineTestTags.gain(1)).getBoundsInRoot()
        assertTrue(arm.bottom <= gain.top, "the arm toggle $arm is not on the row above the readout $gain")
        onNodeWithText("Guitar", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.chevron(1)).assertContentDescriptionEquals(TimelineCopy.trackSettings).performClick()
        onNodeWithTag(TimelineTestTags.trackMenu(1)).performClick()
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_MOVE_DOWN").assertIsNotEnabled()
        assertEquals(listOf("expand(true)"), calls)
    }

    @Test
    fun armedCompactRowShowsRecordInPlaceOfTheChipAt360dp() = runComposeUiTest {
        setCompact(item = track.copy(armed = true, recordHere = true), narrow = true)
        onNodeWithText("Guitar", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.record(1)).assertExists().assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
        onNodeWithText("Track 2").assertWidthIsAtLeast(72.dp)
        onNodeWithTag(TimelineTestTags.arm(1)).assertExists().assertIsOn()
    }

    @Test
    fun disarmedCompactRowOmitsTheChipAndHasNoRecord() = runComposeUiTest {
        setCompact(narrow = true)
        onNodeWithText("Guitar", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.header(1)).assertContentDescriptionEquals("Track 2, Guitar, −2.4dB, muted")
        onNodeWithTag(TimelineTestTags.record(1)).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.arm(1)).assertIsOff()
    }

    @Test
    fun armedButNotRecordHereOmitsTheChipAndHasNoRecord() = runComposeUiTest {
        setCompact(item = track.copy(armed = true, recordHere = false), narrow = true)
        onNodeWithText("Guitar", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.record(1)).assertDoesNotExist()
    }

    @Test
    fun compactArmToggleReportsItsIntent() = runComposeUiTest {
        setCompact()
        onNodeWithTag(TimelineTestTags.arm(1)).performClick()
        assertEquals(listOf("arm(true)"), calls)
    }

    @Test
    fun compactDescriptionEndsWithArmedWhenArmed() = runComposeUiTest {
        val armed = track.copy(armed = true, recordHere = true)
        setCompact(item = armed)
        val description = onNodeWithTag(TimelineTestTags.header(1)).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()
        assertTrue(description.endsWith("armed"), description)
    }

    /**
     * The 96 dp lane holds two 44 dp rows and the padding with nothing to spare, so a meter placed in the column's flow
     * is measured at 0 dp and never drawn (the iPad and Pixel Tablet captures of 2026-11-02): it must lie along the
     * header's bottom edge like the compact header's, visible and full height.
     */
    @Test
    fun expandedArmedHeaderShowsTheMeterAlongItsBottomEdge() = runComposeUiTest {
        setExpanded(item = track.copy(armed = true), inputTelemetry = InputTelemetry { _, _ -> })
        val header = onNodeWithTag(TimelineTestTags.header(1)).assertHeightIsEqualTo(96.dp).getBoundsInRoot()
        val meter = onNodeWithTag(TimelineTestTags.meter(1)).assertIsDisplayed().assertHeightIsEqualTo(4.dp).getBoundsInRoot()
        val gap = (header.bottom - meter.bottom).value
        assertTrue(gap in -0.5f..0.5f, "the meter's bottom is ${gap}dp above the header's bottom edge")
    }

    @Test
    fun expandedHeaderHasA36dpArmToggleThatReports() = runComposeUiTest {
        setExpanded()
        onNodeWithTag(TimelineTestTags.arm(1)).assertWidthIsEqualTo(36.dp).assertHeightIsEqualTo(36.dp).assertIsOff().performClick()
        assertEquals(listOf("arm(true)"), calls)
    }

    // --- A drum track's header (feature 014, spec FR-010, FR-011, FR-013; T063) ----------------------------------------

    private val drumTrack = track.copy(name = "Drums", label = InstrumentLabel.Drums, muted = false, audible = true, drum = true)

    @Test
    fun aDrumTracksCompactHeaderCarriesThePadsButtonInTheArmTogglesPlaceAndSize() = runComposeUiTest {
        setContent {
            TembraTheme {
                Column {
                    TrackHeaderCompact(
                        track = track, index = 0, selected = false, isFirst = true, isLast = false, onSelect = {}, onMute = {}, onSolo = {},
                        onSettings = {}, onAddAudio = {}, onMoveUp = {}, onMoveDown = {}, onDelete = {}, menuOpen = false, onMenuOpen = {},
                    )
                    TrackHeaderCompact(
                        track = drumTrack, index = 1, selected = false, isFirst = false, isLast = true, onSelect = {}, onMute = {}, onSolo = {},
                        onSettings = {}, onAddAudio = {}, onMoveUp = {}, onMoveDown = {}, onDelete = {}, menuOpen = false, onMenuOpen = {},
                        onPads = { calls += "pads" },
                    )
                }
            }
        }
        val arm = onNodeWithTag(TimelineTestTags.arm(0)).getUnclippedBoundsInRoot()
        onNodeWithTag(TimelineTestTags.arm(1)).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.pads(0)).assertDoesNotExist()
        val pads = onNodeWithTag(TimelineTestTags.pads(1)).assertContentDescriptionEquals("Open drum sequencer")
            .assertWidthIsEqualTo(44.dp).assertHeightIsEqualTo(44.dp).assertHasClickAction().assertIsEnabled().getUnclippedBoundsInRoot()
        assertEquals(arm.left, pads.left, "the button stands where the arm toggle stands")
        assertEquals(arm.right, pads.right)
        onNodeWithTag(TimelineTestTags.pads(1)).performClick()
        assertEquals(listOf("pads"), calls)
    }

    @Test
    fun aDrumTracksExpandedHeaderCarriesA36dpPadsButtonInTheArmTogglesPlace() = runComposeUiTest {
        setContent {
            TembraTheme {
                Column {
                    TrackHeader(
                        track = track, index = 0, selected = false, expanded = false, isFirst = true, isLast = false, onSelect = {}, onMute = {}, onSolo = {},
                        onGain = {}, onExpand = {}, onSettings = {}, onAddAudio = {}, onMoveUp = {}, onMoveDown = {}, onDelete = {},
                        menuOpen = false, onMenuOpen = {}, modifier = Modifier.height(96.dp),
                    )
                    TrackHeader(
                        track = drumTrack, index = 1, selected = false, expanded = false, isFirst = false, isLast = true, onSelect = {}, onMute = {}, onSolo = {},
                        onGain = {}, onExpand = {}, onSettings = {}, onAddAudio = {}, onMoveUp = {}, onMoveDown = {}, onDelete = {},
                        menuOpen = false, onMenuOpen = {}, modifier = Modifier.height(96.dp), onPads = { calls += "pads" },
                    )
                }
            }
        }
        val arm = onNodeWithTag(TimelineTestTags.arm(0)).getUnclippedBoundsInRoot()
        onNodeWithTag(TimelineTestTags.arm(1)).assertDoesNotExist()
        val pads = onNodeWithTag(TimelineTestTags.pads(1)).assertContentDescriptionEquals("Open drum sequencer")
            .assertWidthIsEqualTo(36.dp).assertHeightIsEqualTo(36.dp).assertHasClickAction().getUnclippedBoundsInRoot()
        assertEquals(arm.left, pads.left, "the button stands where the arm toggle stands")
        onNodeWithTag(TimelineTestTags.pads(1)).performClick()
        assertEquals(listOf("pads"), calls)
    }

    @Test
    fun aDrumTracksMenuHoldsTheSequencerAndAddPatternAndNoAddAudio() = runComposeUiTest {
        setCompact(isFirst = false, item = drumTrack)
        onNodeWithTag(TimelineTestTags.trackMenu(1)).performClick()
        val ids = listOf(MENU_SETTINGS, MENU_EFFECTS, MENU_PADS, MENU_ADD_PATTERN, MENU_MOVE_UP, MENU_MOVE_DOWN, MENU_DELETE)
        val tops = ids.map { onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$it").assertIsEnabled().getUnclippedBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "Track settings, Effects, Drum sequencer, Add pattern, Move up, Move down, Delete track")
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_ADD_AUDIO").assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_PADS).assertTextEquals("Drum sequencer").performClick()
        assertEquals(listOf("pads"), calls)
        onNodeWithTag(TimelineTestTags.trackMenu(1)).performClick()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_ADD_PATTERN).assertTextEquals("Add pattern").performClick()
        assertEquals(listOf("pads", "addPattern"), calls)
    }

    @Test
    fun anAudioTracksMenuKeepsAddAudioAndHasNoWayIntoTheSequencer() = runComposeUiTest {
        setCompact(isFirst = false)
        onNodeWithTag(TimelineTestTags.trackMenu(1)).performClick()
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.$MENU_ADD_AUDIO").assertExists()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_PADS).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_ADD_PATTERN).assertDoesNotExist()
    }

    @Test
    fun whileATakeRunsADrumTracksWaysIntoTheSequencerAreUnavailable() = runComposeUiTest {
        setCompact(isFirst = false, item = drumTrack, canOpenPads = false)
        onNodeWithTag(TimelineTestTags.pads(1)).assertIsNotEnabled()
        onNodeWithTag(TimelineTestTags.trackMenu(1)).performClick()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_PADS).assertIsNotEnabled()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_ADD_PATTERN).assertIsNotEnabled()
    }

    private companion object {
        /** The expanded header's gain readout is 56 dp wide (feature 012); a fractional density rounds a pixel off it (55.4 dp at 2.6×). */
        val GAIN_READOUT_FLOOR = 55.dp
    }
}
