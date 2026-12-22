package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumKit
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/**
 * The controls row's rule (feature 014, T075; contracts/pads-ui.md §4; spec FR-029, FR-035), held with nine slots that
 * stand for the nine controls in FR-029's order, each a box of the width it declares: a window under 600 dp keeps
 * exactly the kit, the mode and Loop in the row and puts the rest in the overflow; a medium one keeps as many as fit
 * in that order; one of 840 dp or more shows every control, on a second line where one does not hold them. An
 * overflow entry acts at once where the control is a switch or an action, and opens a small sheet with the control
 * itself where it holds a value.
 *
 * The real controls take the slots' places story by story; their own cases join this class with them. The first is
 * Loop (T087; spec FR-053): a switch named "Loop" with the `Repeat` glyph beside it, in the row at every width. Then
 * the kit picker, the mode switch and the swing's stepper (T098; spec FR-045, FR-039, FR-050): the first two in the
 * row at every width, the swing in the row from where it fits and in the overflow's sheet under 600 dp.
 */
@OptIn(ExperimentalTestApi::class)
class PadsControlsTest {

    private class Stand(val id: String, val width: Dp, val compact: Boolean = false, val switch: Boolean = false, val action: Boolean = false)

    private val stands = listOf(
        Stand("kit", 104.dp, compact = true), Stand("mode", 112.dp, compact = true), Stand("loop", 44.dp, compact = true),
        Stand("swing", 132.dp), Stand("length", 104.dp), Stand("beats", 96.dp),
        Stand("placement", 232.dp), Stand("follow", 96.dp, switch = true), Stand("clear", 120.dp, action = true),
    )
    private val ids = stands.map { it.id }

    private var size by mutableStateOf(DpSize(360.dp, 740.dp))
    private var windowWidth by mutableStateOf(WindowWidth.Compact)
    private var followOn by mutableStateOf(false)
    private val asked = mutableListOf<String>()

    private fun slot(id: String) = "slot.$id"

    private fun slots() = stands.map { stand ->
        PadsControlSlot(
            id = stand.id,
            label = "The ${stand.id}",
            width = stand.width,
            compact = stand.compact,
            checked = if (stand.switch) followOn else null,
            onEntry = when {
                stand.switch -> { -> followOn = !followOn; asked += "switch ${stand.id}" }
                stand.action -> { -> asked += "act ${stand.id}" }
                else -> null
            },
            content = { Box(Modifier.size(stand.width, 44.dp).testTag(slot(stand.id))) },
        )
    }.toImmutableList()

    private fun ComposeUiTest.setSequencer(at: DpSize, width: WindowWidth) {
        size = at
        windowWidth = width
        setContent {
            TembraTheme {
                PadsHost(size) {
                    PadsSequencer(
                        state = PadsFixtures.sequencer(PadsFixtures.pattern(0, 4)),
                        callbacks = PadsCallbacks(),
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        windowWidth = windowWidth,
                        shortWindow = false,
                        controls = slots(),
                    )
                }
            }
        }
    }

    /** The slots that stand in the row, by their tags; every other slot is not composed at all. */
    private fun ComposeUiTest.assertInRow(expected: List<String>) {
        val row = boundsOf(PadsTestTags.CONTROLS)
        var before: Rect? = null
        for (id in ids) {
            if (id in expected) {
                val bounds = boundsOf(slot(id))
                assertTrue(bounds.left >= row.left - 0.5f && bounds.right <= row.right + 0.5f && bounds.top >= row.top - 0.5f && bounds.bottom <= row.bottom + 0.5f, "$id at $bounds lies outside the row $row")
                val previous = before
                if (previous != null) {
                    val sameLine = bounds.top < previous.bottom
                    assertTrue(if (sameLine) bounds.left >= previous.right else bounds.top >= previous.bottom, "$id at $bounds does not follow the control before it at $previous")
                }
                before = bounds
            } else {
                onNodeWithTag(slot(id)).assertDoesNotExist()
            }
        }
    }

    /** Opens the overflow and holds that it lists [expected], in that order, and nothing else of the nine. */
    private fun ComposeUiTest.assertOverflow(expected: List<String>) {
        onNodeWithTag(PadsTestTags.OVERFLOW).assertIsEnabled().performClick()
        onNodeWithTag(PadsTestTags.OVERFLOW_MENU).assertExists()
        var above = Float.NEGATIVE_INFINITY
        for (id in ids) {
            if (id in expected) {
                onNodeWithText("The $id").assertExists()
                val top = boundsOf(PadsTestTags.overflowEntry(id)).top
                assertTrue(top > above, "the entry of $id is not under the entry before it")
                above = top
            } else {
                onNodeWithTag(PadsTestTags.overflowEntry(id)).assertDoesNotExist()
            }
        }
    }

    private fun ComposeUiTest.lines(of: List<String>): Int = of.map { boundsOf(slot(it)).top }.distinct().size

    @Test
    fun aCompactWindowKeepsTheKitTheModeAndLoopAndPutsTheRestInTheOverflow() = runComposeUiTest {
        setSequencer(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        assertInRow(listOf("kit", "mode", "loop"))
        assertEquals(1, lines(listOf("kit", "mode", "loop")), "FR-035's three stand on one line at 360 dp")
        assertOverflow(listOf("swing", "length", "beats", "placement", "follow", "clear"))
    }

    @Test
    fun atTheWidestCompactWindowTheSetIsTheSame() = runComposeUiTest {
        // 599 dp would hold more; FR-035 names the set, it does not count the room.
        setSequencer(DpSize(599.dp, 740.dp), WindowWidth.Compact)
        assertInRow(listOf("kit", "mode", "loop"))
        assertOverflow(listOf("swing", "length", "beats", "placement", "follow", "clear"))
    }

    @Test
    fun aMediumWindowKeepsAsManyAsFitInOrder() = runComposeUiTest {
        // 504 dp of content beside the rail: 472 between the margins hold the first four (104 + 112 + 44 + 132 and three gaps of 8).
        setSequencer(DpSize(504.dp, 800.dp), WindowWidth.Medium)
        assertInRow(listOf("kit", "mode", "loop", "swing"))
        assertEquals(1, lines(listOf("kit", "mode", "loop", "swing")))
        assertOverflow(listOf("length", "beats", "placement", "follow", "clear"))
    }

    @Test
    fun aWiderMediumWindowKeepsMore() = runComposeUiTest {
        // 743 dp of content: 711 between the margins hold six (632 with their gaps); the placement's 232 do not fit.
        setSequencer(DpSize(743.dp, 800.dp), WindowWidth.Medium)
        assertInRow(listOf("kit", "mode", "loop", "swing", "length", "beats"))
        assertEquals(1, lines(listOf("kit", "mode", "loop", "swing", "length", "beats")))
        assertOverflow(listOf("placement", "follow", "clear"))
    }

    @Test
    fun anExpandedWindowShowsEveryControlOnTwoLinesWhereOneDoesNotHoldThem() = runComposeUiTest {
        // 840 dp of window leave 744 beside the rail.
        setSequencer(DpSize(744.dp, 800.dp), WindowWidth.Expanded)
        assertInRow(ids)
        assertEquals(2, lines(ids), "nine controls of 1 104 dp in 712 dp")
        assertEquals(boundsOf(slot("kit")).left, boundsOf(slot("placement")).left, "the second line begins where the first does")
        // Nothing is left for the overflow.
        onNodeWithTag(PadsTestTags.OVERFLOW).assertIsNotEnabled()
    }

    @Test
    fun aWideExpandedWindowHoldsThemOnOneLine() = runComposeUiTest {
        setSequencer(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        assertInRow(ids)
        assertEquals(1, lines(ids))
        onNodeWithTag(PadsTestTags.OVERFLOW).assertIsNotEnabled()
        // The row takes its room from the form, which still gets the grid at this width.
        onNodeWithTag(PadsTestTags.FORM_GRID).assertExists()
    }

    @Test
    fun theWindowsClassMovesTheControlsBetweenTheRowAndTheOverflow() = runComposeUiTest {
        setSequencer(DpSize(744.dp, 800.dp), WindowWidth.Expanded)
        assertInRow(ids)
        size = DpSize(504.dp, 800.dp)
        windowWidth = WindowWidth.Medium
        waitForIdle()
        assertInRow(listOf("kit", "mode", "loop", "swing"))
        size = DpSize(360.dp, 740.dp)
        windowWidth = WindowWidth.Compact
        waitForIdle()
        assertInRow(listOf("kit", "mode", "loop"))
    }

    @Test
    fun anOverflowEntryOfAControlThatHoldsAValueOpensASheetWithThatControl() = runComposeUiTest {
        setSequencer(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
        onNodeWithTag(PadsTestTags.overflowEntry("swing")).performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.OVERFLOW_MENU).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET).assertExists()
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET_TITLE).assertTextEquals("The swing")
        // The same control, now in the sheet; in the row it is still absent.
        onNodeWithTag(slot("swing")).assertExists()
        assertTrue(boundsOf(slot("swing")).top > boundsOf(PadsTestTags.CONTROLS).bottom, "the control stands in the row, not in the sheet")
        assertEquals(emptyList(), asked)
    }

    @Test
    fun aSheetWhoseControlWentBackToTheRowDoesNotOpenAgainByItself() = runComposeUiTest {
        setSequencer(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
        onNodeWithTag(PadsTestTags.overflowEntry("swing")).performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET).assertExists()
        // The window widens: the control stands in the row, and nothing is left for a sheet.
        size = DpSize(744.dp, 800.dp)
        windowWidth = WindowWidth.Expanded
        waitForIdle()
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET).assertDoesNotExist()
        assertInRow(ids)
        // And narrows again: the control is the overflow's once more, its sheet stays closed.
        size = DpSize(360.dp, 740.dp)
        windowWidth = WindowWidth.Compact
        waitForIdle()
        assertInRow(listOf("kit", "mode", "loop"))
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET).assertDoesNotExist()
        onNodeWithTag(slot("swing")).assertDoesNotExist()
    }

    @Test
    fun anOverflowEntryOfASwitchTurnsItAtOnceAndShowsItsState() = runComposeUiTest {
        setSequencer(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
        // The check is a part of its row: the row is one node for assistive technology, so the check is read unmerged.
        onNodeWithTag(PadsTestTags.overflowEntry("follow") + ".check", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.overflowEntry("follow")).performClick()
        waitForIdle()
        assertEquals(listOf("switch follow"), asked)
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.OVERFLOW_MENU).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
        onNodeWithTag(PadsTestTags.overflowEntry("follow") + ".check", useUnmergedTree = true).assertExists()
    }

    @Test
    fun anOverflowEntryOfAnActionActsAtOnce() = runComposeUiTest {
        setSequencer(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
        onNodeWithTag(PadsTestTags.overflowEntry("clear")).performClick()
        waitForIdle()
        assertEquals(listOf("act clear"), asked)
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.OVERFLOW_MENU).assertDoesNotExist()
    }

    @Test
    fun withoutAControlTheRowTakesNoRoomAndTheOverflowIsUnavailable() = runComposeUiTest {
        // A sequencer given no control: the form begins under the toolbar.
        setContent {
            TembraTheme {
                PadsHost(DpSize(360.dp, 740.dp)) {
                    PadsSequencer(
                        state = PadsFixtures.sequencer(),
                        callbacks = PadsCallbacks(),
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        windowWidth = WindowWidth.Compact,
                        shortWindow = false,
                        controls = persistentListOf(),
                    )
                }
            }
        }
        onNodeWithTag(PadsTestTags.OVERFLOW).assertIsNotEnabled()
        assertTrue(boundsOf(PadsTestTags.FORM_FOCUS).top - boundsOf(PadsTestTags.TOOLBAR).bottom < 1f, "an empty controls row takes room")
    }

    // --- The real controls, as their stories build them ----------------------------------------------------------------

    private var loopOn by mutableStateOf(true)
    private val loops = mutableListOf<Boolean>()
    private var hostDensity = 1f
    private var kit by mutableStateOf(KitUi(PadsCopy.kitStudio, known = true, kit = DrumKit.Studio))
    private val kits = mutableListOf<DrumKit>()
    private var mode by mutableStateOf(PadsMode.Steps)
    private val modes = mutableListOf<PadsMode>()
    private var swing by mutableStateOf(0)
    private val swings = mutableListOf<Int>()
    private var swingEnds = 0
    private var editable by mutableStateOf(true)
    private var bars by mutableStateOf(1)
    private val lengths = mutableListOf<Int>()
    private var placement by mutableStateOf(PlacementUi(firstBar = 1, lastBar = 4, canShorten = true, canLengthen = false))
    private val placements = mutableListOf<String>()
    private var follow by mutableStateOf(false)
    private val follows = mutableListOf<Boolean>()
    private val beats = persistentListOf(BeatUi("Rock", "Rock"), BeatUi("Pop", "Pop"))

    /**
     * The sequencer with the controls the app gives it ([rememberPatternControls]). They show what the test holds, and
     * what they ask for is recorded and, for Loop, the mode and the swing, answered as the view model would.
     */
    private fun ComposeUiTest.setRealControls(at: DpSize, width: WindowWidth) {
        size = at
        windowWidth = width
        setContent {
            TembraTheme {
                PadsHost(size, onDensity = { hostDensity = it }) {
                    val state = PadsFixtures.sequencer(PadsFixtures.pattern(0, 4, bars = bars), editable = editable)
                        .copy(loop = loopOn, kit = kit, mode = mode, swing = swing, placement = placement, follow = follow, beats = beats)
                    val callbacks = remember {
                        PadsCallbacks(
                            onLoop = { loops += it; loopOn = it },
                            onKit = { kits += it },
                            onMode = { modes += it; mode = it },
                            onSwing = { swings += it; swing = it },
                            onSwingEnd = { swingEnds++ },
                            onPatternLength = { lengths += it; bars = it },
                            onShorter = { placements += "shorter" },
                            onLonger = { placements += "longer" },
                            onFollow = { follows += it; follow = it },
                        )
                    }
                    PadsSequencer(
                        state = state,
                        callbacks = callbacks,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        windowWidth = windowWidth,
                        shortWindow = false,
                        controls = rememberPatternControls(state, callbacks),
                    )
                }
            }
        }
    }

    @Test
    fun theLoopSwitchStandsInTheRowAtEveryWidthNamedLoopWithItsGlyph() = runComposeUiTest {
        setRealControls(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        for ((at, width) in listOf(
            DpSize(320.dp, 480.dp) to WindowWidth.Compact,
            DpSize(360.dp, 740.dp) to WindowWidth.Compact,
            DpSize(504.dp, 800.dp) to WindowWidth.Medium,
            DpSize(1184.dp, 800.dp) to WindowWidth.Expanded,
        )) {
            size = at
            windowWidth = width
            waitForIdle()
            val row = boundsOf(PadsTestTags.CONTROLS)
            val loop = boundsOf(PadsTestTags.LOOP)
            assertTrue(loop.left >= row.left && loop.right <= row.right && loop.top >= row.top && loop.bottom <= row.bottom, "Loop at $loop is not in the row $row at $at")
            assertTrue(loop.width >= 44 * hostDensity - 1f && loop.height >= 44 * hostDensity - 1f, "Loop is ${loop.size} px, under 44 dp, at $at")
            onNodeWithTag(PadsTestTags.LOOP)
                .assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
                .assertContentDescriptionEquals("Loop")
                .assertIsOn()
            // The glyph stands before the switch, inside the control.
            val glyph = boundsOf(PadsTestTags.LOOP_GLYPH, useUnmergedTree = true)
            assertTrue(glyph.width > 0f && glyph.right <= boundsOf(PadsTestTags.LOOP + ".track", useUnmergedTree = true).left, "the glyph at $glyph does not stand before the switch at $at")
        }
    }

    @Test
    fun theLoopSwitchAsksForTheOtherStateAndShowsTheOneItIsGiven() = runComposeUiTest {
        setRealControls(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.LOOP).assertIsOn().performClick()
        waitForIdle()
        assertEquals(listOf(false), loops)
        onNodeWithTag(PadsTestTags.LOOP).assertIsOff().performClick()
        waitForIdle()
        assertEquals(listOf(false, true), loops)
        onNodeWithTag(PadsTestTags.LOOP).assertIsOn()
    }

    @Test
    fun theLoopSlotIsOneOfACompactWindowsRowAndCarriesTheRepeatGlyphAndItsState() {
        val asked = mutableListOf<Boolean>()
        fun slot(loop: Boolean) = patternControls(PadsFixtures.sequencer().copy(loop = loop), PadsCallbacks(onLoop = { asked += it })).single { it.id == "loop" }
        val on = slot(loop = true)
        assertEquals("Loop", on.label)
        assertEquals(TembraIcon.Repeat, on.icon)
        assertTrue(on.compact, "a window under 600 dp keeps Loop in the row")
        assertEquals(true, on.checked)
        assertEquals(false, slot(loop = false).checked)
        // Should a row ever not hold it, its overflow entry switches it at once.
        on.onEntry?.invoke()
        slot(loop = false).onEntry?.invoke()
        assertEquals(listOf(false, true), asked)
    }

    // --- The kit picker (T098; spec FR-045, FR-063) --------------------------------------------------------------------

    private val kitRows = listOf(DrumKit.Studio to "Studio", DrumKit.Vintage to "Vintage", DrumKit.Electro to "Electro", DrumKit.LoFi to "Lo-Fi")

    @Test
    fun theKitMenuOffersTheFourWithTheTracksOwnCheckedAndAsksForTheOneChosen() = runComposeUiTest {
        setRealControls(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.KIT).assertIsDisplayed().assertIsEnabled().assertContentDescriptionEquals("Kit, Studio").performClick()
        onNodeWithTag(PadsTestTags.KIT_MENU).assertExists()
        var above = Float.NEGATIVE_INFINITY
        for ((entry, name) in kitRows) {
            val row = onNodeWithTag(PadsTestTags.kitEntry(entry)).assertTextEquals(name)
            if (entry == DrumKit.Studio) row.assertIsSelected() else row.assertIsNotSelected()
            val top = boundsOf(PadsTestTags.kitEntry(entry)).top
            assertTrue(top > above, "$name does not follow the kit before it")
            above = top
        }
        onNodeWithTag(PadsTestTags.KIT + ".unknown").assertDoesNotExist()
        onNodeWithTag(PadsTestTags.kitEntry(DrumKit.Electro)).performClick()
        waitForIdle()
        assertEquals(listOf(DrumKit.Electro), kits)
        onNodeWithTag(PadsTestTags.KIT_MENU).assertDoesNotExist()
        // The pill names what the state says, once it does.
        kit = KitUi(PadsCopy.kitElectro, known = true, kit = DrumKit.Electro)
        waitForIdle()
        onNodeWithTag(PadsTestTags.KIT).assertContentDescriptionEquals("Kit, Electro").performClick()
        onNodeWithTag(PadsTestTags.kitEntry(DrumKit.Electro)).assertIsSelected()
        onNodeWithTag(PadsTestTags.kitEntry(DrumKit.Studio)).assertIsNotSelected()
    }

    @Test
    fun aKitMenuThatClosedBecauseNothingWasEditableDoesNotComeBack() = runComposeUiTest {
        setRealControls(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.KIT).performClick()
        onNodeWithTag(PadsTestTags.KIT_MENU).assertExists()
        editable = false
        waitForIdle()
        onNodeWithTag(PadsTestTags.KIT_MENU).assertDoesNotExist()
        editable = true
        waitForIdle()
        onNodeWithTag(PadsTestTags.KIT_MENU).assertDoesNotExist()
        assertTrue(kits.isEmpty())
    }

    @Test
    fun aKitThisVersionDoesNotKnowIsNamedOnThePillAndListedDisabledAboveTheFour() = runComposeUiTest {
        kit = KitUi(PadsCopy.unknownKit("tape"), known = false, kit = null)
        setRealControls(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.KIT).assertContentDescriptionEquals("Kit, Unknown kit: tape").performClick()
        val unknown = PadsTestTags.KIT + ".unknown"
        onNodeWithTag(unknown).assertTextEquals("Unknown kit: tape").assertIsNotEnabled()
        assertTrue(boundsOf(unknown).bottom <= boundsOf(PadsTestTags.kitEntry(DrumKit.Studio)).top + 0.5f, "the unknown kit is not above the four")
        for ((entry, _) in kitRows) onNodeWithTag(PadsTestTags.kitEntry(entry)).assertIsEnabled().assertIsNotSelected()
        onNodeWithTag(PadsTestTags.kitEntry(DrumKit.Vintage)).performClick()
        waitForIdle()
        assertEquals(listOf(DrumKit.Vintage), kits)
    }

    // --- The mode switch (T098; spec FR-039) ---------------------------------------------------------------------------

    @Test
    fun theModeSwitchHasTheTwoSegmentsStepsAndLevelAndAsksForTheOther() = runComposeUiTest {
        setRealControls(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.MODE_STEPS).assertIsDisplayed().assertContentDescriptionEquals("Steps").assertIsSelected()
        onNodeWithTag(PadsTestTags.MODE_LEVEL).assertIsDisplayed().assertContentDescriptionEquals("Level").assertIsNotSelected().performClick()
        waitForIdle()
        assertEquals(listOf(PadsMode.Level), modes)
        onNodeWithTag(PadsTestTags.MODE_LEVEL).assertIsSelected().performClick()
        waitForIdle()
        assertEquals(listOf(PadsMode.Level), modes, "the selected segment asked again")
        onNodeWithTag(PadsTestTags.MODE_STEPS).assertIsNotSelected().performClick()
        waitForIdle()
        assertEquals(listOf(PadsMode.Level, PadsMode.Steps), modes)
    }

    @Test
    fun theKitTheModeAndLoopStandInACompactWindowsRowInThatOrderAndTheSwingDoesNot() = runComposeUiTest {
        setRealControls(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        val row = boundsOf(PadsTestTags.CONTROLS)
        val parts = listOf(PadsTestTags.KIT, PadsTestTags.MODE_STEPS, PadsTestTags.MODE_LEVEL, PadsTestTags.LOOP).map { boundsOf(it) }
        for (part in parts) assertTrue(part.left >= row.left - 0.5f && part.right <= row.right + 0.5f && part.top >= row.top - 0.5f && part.bottom <= row.bottom + 0.5f, "$part lies outside the row $row")
        for ((before, after) in parts.zipWithNext()) assertTrue(after.left >= before.right - 0.5f, "$after does not follow $before on the line")
        onNodeWithTag(PadsTestTags.SWING).assertDoesNotExist()
    }

    // --- The swing's stepper (T098; spec FR-050) -----------------------------------------------------------------------

    private fun ComposeUiTest.assertSwingReads(percent: Int) {
        onNodeWithTag(PadsTestTags.SWING)
            .assertTextEquals("Swing $percent %")
            .assertContentDescriptionEquals("Swing")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "$percent %"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(percent.toFloat(), 0f..100f, 0)))
    }

    @Test
    fun theSwingStepperStandsInAWideWindowsRowAndReadsSwingAndItsPercent() = runComposeUiTest {
        swing = 33
        setRealControls(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        val row = boundsOf(PadsTestTags.CONTROLS)
        val stepper = boundsOf(PadsTestTags.SWING)
        assertTrue(stepper.left >= boundsOf(PadsTestTags.LOOP).right && stepper.right <= row.right && stepper.top >= row.top && stepper.bottom <= row.bottom, "the stepper at $stepper is not in the row after Loop")
        assertTrue(stepper.height >= 44 * hostDensity - 1f, "the stepper is ${stepper.height} px high, under 44 dp")
        assertSwingReads(33)
        swing = 100
        waitForIdle()
        assertSwingReads(100)
    }

    @Test
    fun aDragAlongTheSwingStepperChangesItAsItGoesAndEndsOnce() = runComposeUiTest {
        setRealControls(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        // One percent for every 2 dp from where the drag began: 40 dp beyond the slop is 20.
        onNodeWithTag(PadsTestTags.SWING).performTouchInput {
            down(center)
            moveBy(Offset(viewConfiguration.touchSlop + 1f, 0f))
            repeat(8) { moveBy(Offset(5f * hostDensity, 0f)) }
            up()
        }
        waitForIdle()
        assertTrue(swings.size >= 8, "the drag reported $swings: not as it went")
        assertEquals(swings.sorted(), swings, "the values of one drag to the right do not rise")
        assertTrue(swings.last() in 20..21, "40 dp gave ${swings.last()} %")
        assertEquals(1, swingEnds, "one drag is one completed change")
        assertSwingReads(swings.last())
        // Far to the left and far to the right: held at 0 and at 100.
        onNodeWithTag(PadsTestTags.SWING).performTouchInput {
            down(center)
            moveBy(Offset(-300f * hostDensity, 0f))
            up()
        }
        waitForIdle()
        assertEquals(0, swings.last())
        onNodeWithTag(PadsTestTags.SWING).performTouchInput {
            down(center)
            moveBy(Offset(400f * hostDensity, 0f))
            up()
        }
        waitForIdle()
        assertEquals(100, swings.last())
        assertTrue(swings.all { it in 0..100 })
        assertEquals(3, swingEnds)
    }

    @Test
    fun theWheelTheArrowKeysAndADoubleTapMoveTheSwingEachACompletedChange() = runComposeUiTest {
        swing = 40
        setRealControls(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.SWING).performMouseInput {
            moveTo(center)
            scroll(-1f)
        }
        waitForIdle()
        assertEquals(listOf(41), swings, "one notch up is one percent more")
        onNodeWithTag(PadsTestTags.SWING).performMouseInput { scroll(1f) }
        waitForIdle()
        assertEquals(listOf(41, 40), swings)
        assertEquals(2, swingEnds)
        onNodeWithTag(PadsTestTags.SWING).requestFocus()
        for ((key, expected) in listOf(Key.DirectionRight to 41, Key.DirectionUp to 42, Key.DirectionLeft to 41, Key.DirectionDown to 40, Key.PageUp to 50, Key.PageDown to 40)) {
            onNodeWithTag(PadsTestTags.SWING).performKeyInput { pressKey(key) }
            waitForIdle()
            assertEquals(expected, swings.last(), "after $key")
        }
        assertEquals(8, swingEnds, "every key is a change of its own")
        onNodeWithTag(PadsTestTags.SWING).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(0, swings.last(), "a double tap returns the swing to 0")
        assertEquals(9, swingEnds)
        assertSwingReads(0)
        // At an end a step further asks for nothing.
        val asked = swings.size
        onNodeWithTag(PadsTestTags.SWING).performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        assertEquals(asked, swings.size, "below 0 was asked for")
        // Assistive technology sets a value in percent.
        onNodeWithTag(PadsTestTags.SWING).performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(66f)) }
        waitForIdle()
        assertEquals(66, swings.last())
    }

    @Test
    fun under600dpTheSwingIsAnOverflowEntryThatOpensASheetWithTheStepper() = runComposeUiTest {
        swing = 12
        setRealControls(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.SWING).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.OVERFLOW).assertIsEnabled().performClick()
        onNodeWithTag(PadsTestTags.overflowEntry("swing")).assertTextEquals("Swing").performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET).assertExists()
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET_TITLE).assertTextEquals("Swing")
        assertSwingReads(12)
        onNodeWithTag(PadsTestTags.SWING).performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(30f)) }
        waitForIdle()
        assertEquals(listOf(30), swings)
        assertEquals(1, swingEnds)
        assertSwingReads(30)
        // The kit, the mode and Loop are no entries: they stand in the row.
        onNodeWithTag(PadsTestTags.overflowEntry("kit")).assertDoesNotExist()
    }

    @Test
    fun whileNothingIsEditableTheKitAndTheSwingTakeNothingAndTheModeStillSwitches() = runComposeUiTest {
        editable = false
        swing = 25
        setRealControls(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.KIT).assertIsNotEnabled().performClick()
        onNodeWithTag(PadsTestTags.KIT_MENU).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.SWING).assertIsNotEnabled().performTouchInput { doubleClick() }
        onNodeWithTag(PadsTestTags.SWING).performTouchInput {
            down(center)
            moveBy(Offset(120f * hostDensity, 0f))
            up()
        }
        waitForIdle()
        assertTrue(kits.isEmpty() && swings.isEmpty() && swingEnds == 0, "a control that is not available asked for something")
        assertSwingReads(25)
        onNodeWithTag(PadsTestTags.MODE_LEVEL).performClick()
        waitForIdle()
        assertEquals(listOf(PadsMode.Level), modes)
    }

    // --- Pattern length, the placement and Follow (T107; spec FR-027, FR-030, FR-034) ---------------------------------

    @Test
    fun thePatternLengthMenuOffersOneTwoAndFourBarsWithTheCurrentCheckedAndAsksForTheOneChosen() = runComposeUiTest {
        setRealControls(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        // The pill's text is its look; assistive technology reads its name, which carries the same words.
        onNodeWithTag(PadsTestTags.LENGTH).assertContentDescriptionEquals("Pattern length, 1 bar").performClick()
        waitForIdle()
        var above = Float.NEGATIVE_INFINITY
        for ((bars, name) in listOf(1 to "1 bar", 2 to "2 bars", 4 to "4 bars")) {
            onNodeWithTag(PadsTestTags.lengthEntry(bars)).assertTextEquals(name)
            val top = boundsOf(PadsTestTags.lengthEntry(bars)).top
            assertTrue(top > above, "$name is out of order")
            above = top
        }
        onNodeWithTag(PadsTestTags.lengthEntry(1) + ".check", useUnmergedTree = true).assertExists()
        onNodeWithTag(PadsTestTags.lengthEntry(2) + ".check", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.lengthEntry(4)).performClick()
        waitForIdle()
        assertEquals(listOf(4), lengths)
        onNodeWithTag(PadsTestTags.LENGTH).assertContentDescriptionEquals("Pattern length, 4 bars")
    }

    @Test
    fun thePlacementSaysWhereTheClipLiesAndItsTwoButtonsAreNamedAndAskForOneBar() = runComposeUiTest {
        setRealControls(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.PLACEMENT, useUnmergedTree = true).assertTextEquals("On Timeline: bars 1–4")
        onNodeWithTag(PadsTestTags.PLACEMENT_SHORTER).assertContentDescriptionEquals("Shorter by one bar").assertIsEnabled().performClick()
        onNodeWithTag(PadsTestTags.PLACEMENT_LONGER).assertContentDescriptionEquals("Longer by one bar").assertIsNotEnabled().performClick()
        waitForIdle()
        assertEquals(listOf("shorter"), placements)
        for (tag in listOf(PadsTestTags.PLACEMENT_SHORTER, PadsTestTags.PLACEMENT_LONGER)) {
            val bounds = boundsOf(tag)
            assertTrue(bounds.width >= 44 * hostDensity - 1f && bounds.height >= 44 * hostDensity - 1f, "$tag is ${bounds.size} px, under 44 dp")
        }
        placement = PlacementUi(firstBar = 9, lastBar = 9, canShorten = false, canLengthen = true)
        waitForIdle()
        onNodeWithTag(PadsTestTags.PLACEMENT, useUnmergedTree = true).assertTextEquals("On Timeline: bar 9")
        onNodeWithTag(PadsTestTags.PLACEMENT_SHORTER).assertIsNotEnabled()
        onNodeWithTag(PadsTestTags.PLACEMENT_LONGER).assertIsEnabled().performClick()
        waitForIdle()
        assertEquals(listOf("shorter", "longer"), placements)
    }

    @Test
    fun followIsASwitchNamedFollowThatIsOffAtFirstAndAsksForTheOtherState() = runComposeUiTest {
        setRealControls(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.FOLLOW)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertContentDescriptionEquals("Follow")
            .assertIsOff()
            .performClick()
        waitForIdle()
        assertEquals(listOf(true), follows)
        onNodeWithTag(PadsTestTags.FOLLOW).assertIsOn()
    }

    @Test
    fun inAWideWindowTheControlsStandInFr029sOrder() = runComposeUiTest {
        setRealControls(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        val order = listOf(PadsTestTags.KIT, PadsTestTags.MODE_STEPS, PadsTestTags.LOOP, PadsTestTags.SWING, PadsTestTags.LENGTH, PadsTestTags.PLACEMENT_SHORTER, PadsTestTags.FOLLOW)
        val bounds = order.map { boundsOf(it) }
        for (index in 1 until bounds.size) {
            val before = bounds[index - 1]
            val now = bounds[index]
            assertTrue(now.left >= before.right || now.top >= before.bottom, "${order[index]} at $now does not follow ${order[index - 1]} at $before")
        }
    }

    @Test
    fun under600dpLengthPlacementAndFollowAreOverflowEntries() = runComposeUiTest {
        setRealControls(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        for (tag in listOf(PadsTestTags.LENGTH, PadsTestTags.PLACEMENT, PadsTestTags.FOLLOW)) onNodeWithTag(tag).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.overflowEntry("length")).assertTextEquals("Pattern length")
        onNodeWithTag(PadsTestTags.overflowEntry("placement")).assertTextEquals("On Timeline: bars 1–4")
        onNodeWithTag(PadsTestTags.overflowEntry("follow")).assertTextEquals("Follow")
        onNodeWithTag(PadsTestTags.overflowEntry("follow") + ".check", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.overflowEntry("follow")).performClick()
        waitForIdle()
        assertEquals(listOf(true), follows, "the switch's entry turns it at once")

        onNodeWithTag(PadsTestTags.OVERFLOW).performClick()
        onNodeWithTag(PadsTestTags.overflowEntry("placement")).performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.OVERFLOW_SHEET_TITLE).assertTextEquals("On Timeline: bars 1–4")
        onNodeWithTag(PadsTestTags.PLACEMENT_SHORTER).performClick()
        waitForIdle()
        assertEquals(listOf("shorter"), placements)
    }

    @Test
    fun whileNothingIsEditableLengthAndPlacementTakeNothingAndFollowStillSwitches() = runComposeUiTest {
        editable = false
        placement = PlacementUi(firstBar = 1, lastBar = 4, canShorten = true, canLengthen = true)
        setRealControls(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.LENGTH).assertIsNotEnabled().performClick()
        onNodeWithTag(PadsTestTags.lengthEntry(2)).assertDoesNotExist()
        onNodeWithTag(PadsTestTags.PLACEMENT_SHORTER).assertIsNotEnabled()
        onNodeWithTag(PadsTestTags.PLACEMENT_LONGER).assertIsNotEnabled()
        onNodeWithTag(PadsTestTags.FOLLOW).performClick()
        waitForIdle()
        assertTrue(lengths.isEmpty() && placements.isEmpty())
        assertEquals(listOf(true), follows)
    }

    // --- The real controls at the three widths (T116; spec FR-029, FR-035) -------------------------------------------

    /** The ids of the nine controls in FR-029's order, as `pads.overflow.<id>` and `pads.control.<id>` name them. */
    private val real = listOf("kit", "mode", "loop", "swing", "length", "beats", "placement", "follow", "clearPattern")

    /** What each control's overflow entry reads, with the placement of the clip at bars 1–4. */
    private val entries = mapOf(
        "kit" to "Kit", "mode" to "Mode", "loop" to "Loop", "swing" to "Swing", "length" to "Pattern length", "beats" to "Beats",
        "placement" to "On Timeline: bars 1–4", "follow" to "Follow", "clearPattern" to "Clear pattern",
    )

    /** Holds that the first [inRow] of [real] stand in the row, in order, and the others are the overflow's entries, in order. */
    private fun ComposeUiTest.assertRealSplit(inRow: Int) {
        val row = boundsOf(PadsTestTags.CONTROLS)
        var before: Rect? = null
        for (id in real.take(inRow)) {
            val bounds = boundsOf(PadsTestTags.control(id))
            assertTrue(bounds.left >= row.left - 0.5f && bounds.right <= row.right + 0.5f, "$id at $bounds lies outside the row $row")
            val previous = before
            if (previous != null) {
                val sameLine = bounds.top < previous.bottom
                assertTrue(if (sameLine) bounds.left >= previous.right else bounds.top >= previous.bottom, "$id at $bounds does not follow the control before it at $previous")
            }
            before = bounds
        }
        for (id in real.drop(inRow)) onNodeWithTag(PadsTestTags.control(id)).assertDoesNotExist()
        if (inRow == real.size) {
            onNodeWithTag(PadsTestTags.OVERFLOW).assertIsNotEnabled()
            return
        }
        onNodeWithTag(PadsTestTags.OVERFLOW).assertIsEnabled().performClick()
        waitForIdle()
        var above = Float.NEGATIVE_INFINITY
        for (id in real.drop(inRow)) {
            onNodeWithTag(PadsTestTags.overflowEntry(id)).assertTextEquals(entries.getValue(id))
            val top = boundsOf(PadsTestTags.overflowEntry(id)).top
            assertTrue(top > above, "the entry of $id is not under the entry before it")
            above = top
        }
        for (id in real.take(inRow)) onNodeWithTag(PadsTestTags.overflowEntry(id)).assertDoesNotExist()
    }

    @Test
    fun aCompactWindowsRowHoldsExactlyFr035sSetOfTheRealControls() = runComposeUiTest {
        setRealControls(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        assertRealSplit(3)
    }

    @Test
    fun theWidestCompactWindowsRowHoldsTheSameSetOfTheRealControls() = runComposeUiTest {
        setRealControls(DpSize(599.dp, 740.dp), WindowWidth.Compact)
        assertRealSplit(3)
    }

    @Test
    fun aMediumWindowsRowHoldsTheRealControlsTheirWidthsAllow() = runComposeUiTest {
        // 472 dp between the margins: the kit, the mode, Loop and the swing (104 + 112 + 64 + 132 and three gaps of 8).
        setRealControls(DpSize(504.dp, 800.dp), WindowWidth.Medium)
        assertRealSplit(4)
    }

    @Test
    fun aWiderMediumWindowsRowHoldsTheRealControlsUpToBeats() = runComposeUiTest {
        // 711 dp between the margins: six, up to Beats; the placement's 232 do not fit after them.
        setRealControls(DpSize(743.dp, 800.dp), WindowWidth.Medium)
        assertRealSplit(6)
    }

    @Test
    fun anExpandedWindowShowsEveryRealControlAt744dpOfContent() = runComposeUiTest {
        setRealControls(DpSize(744.dp, 800.dp), WindowWidth.Expanded)
        assertRealSplit(real.size)
        val root = onRoot().fetchSemanticsNode().boundsInRoot
        for (id in real) {
            val bounds = boundsOf(PadsTestTags.control(id))
            assertTrue(bounds.left >= root.left - 0.5f && bounds.right <= root.right + 0.5f && bounds.bottom <= root.bottom + 0.5f, "$id at $bounds is not in view in $root")
            onNodeWithTag(PadsTestTags.control(id)).assertIsDisplayed()
        }
    }

    @Test
    fun everyRealControlFitsTheWidthItDeclaresAtTheDefaultFonts() = runComposeUiTest {
        setRealControls(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        val declared = patternControls(PadsFixtures.sequencer().copy(beats = beats), PadsCallbacks()).associate { it.id to it.width }
        assertEquals(real, declared.keys.toList(), "the slots are FR-029's nine in its order")
        val wider = real.mapNotNull { id ->
            val width = boundsOf(PadsTestTags.control(id)).width
            val room = declared.getValue(id).value * hostDensity
            if (width <= room + 0.5f) null else "$id is ${width / hostDensity} dp wide and declares ${declared.getValue(id)}"
        }
        assertTrue(wider.isEmpty(), wider.joinToString("; "))
    }
}
