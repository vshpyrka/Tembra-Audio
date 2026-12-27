package audio.tembra.ui.timeline

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.GridSize
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.PrimaryModifier
import audio.tembra.ui.shortcuts.ShortcutPlatform
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.DawColors
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.TrackLane
import audio.tembra.ui.pads.LocalDrumSequencerShown
import androidx.compose.runtime.CompositionLocalProvider
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf

/**
 * A pattern clip on its lane (feature 014, T062; spec FR-017 to FR-020; contracts/pads-ui.md §10): what is drawn of
 * its pattern, what it says of itself, the tap that selects and the second tap that opens, its menu, the handle at the
 * selected clip's end and the three keys.
 */
@OptIn(ExperimentalTestApi::class)
class TimelinePatternClipTest {

    private val trackId = PatternClipFixtures.drumTrackId
    private val clip = PatternClipFixtures.clip()
    private val calls = mutableListOf<String>()
    private val scrolls = mutableListOf<Double>()
    private var densityScale = 1f
    private var menuClip by mutableStateOf<ClipId?>(null)

    /** 20 px a beat, so a sixteenth is 5 px and the two-bar clip ends at 160 px. */
    private val viewport = TimelineViewport(pixelsPerBeat = 20.0, scrollBeats = Beats.Zero, widthPx = 320.0, densityScale = 1.0, projectLengthBeats = Beats(16.0))

    private var inputModes: InputModeManager? = null

    private fun ComposeUiTest.setLane(
        track: TrackUi = PatternClipFixtures.drumTrack(clip),
        selection: Selection = Selection.None,
        port: TimelineViewport = viewport,
        canEditPatterns: Boolean = true,
        canSplit: Boolean = false,
        handleDrag: HandleDrag? = null,
        drumSequencer: Boolean = true,
    ) {
        setContent {
            TembraTheme {
                densityScale = LocalDensity.current.density
                inputModes = LocalInputModeManager.current
                CompositionLocalProvider(LocalDrumSequencerShown provides drumSequencer) {
                TrackLane(
                    track = track, index = 1, firstClipIndex = 0, viewport = port, selection = selection,
                    signature = TimeSignature.FourFour, height = 88.dp, grid = GridSize.Off,
                    onSelectClip = { calls += "select(${it.value})" }, onClearSelection = { calls += "clear" },
                    onScrollBy = { scrolls += it },
                    canSplit = canSplit,
                    onClipDragStart = { calls += "lift(${it.value})" },
                    onSplit = { calls += "split" }, onDeleteClip = { calls += "delete(${it.value})" },
                    menuClip = menuClip, onMenuClip = { menuClip = it },
                    onOpenPattern = { calls += "open(${it.value})" },
                    onDuplicateClip = { calls += "duplicate(${it.value})" },
                    onPatternLonger = { calls += "longer(${it.value})" },
                    onPatternShorter = { calls += "shorter(${it.value})" },
                    canEditPatterns = canEditPatterns,
                    handleDrag = handleDrag,
                    onHandleDragStart = { calls += "handleStart(${it.value})" },
                    onHandleDrag = { id, end -> calls += "handle(${id.value},${(end.value * 10).roundToInt() / 10.0})" },
                    onHandleDragEnd = { calls += "handleEnd" },
                    onHandleDragCancel = { calls += "handleCancel" },
                )
                }
            }
        }
    }

    private val first = TimelineTestTags.patternClip(0)

    // --- What it says and how it is opened (FR-018, FR-019) -----------------------------------------------------------------

    @Test
    fun aPatternClipSaysItsNameItsTrackItsBarAndItsLength() = runComposeUiTest {
        val second = PatternClipFixtures.clip(id = "p2", name = "Pattern 2", startBeats = 8.0, lengthBeats = 4.0)
        setLane(PatternClipFixtures.drumTrack(clip, second), selection = Selection.ClipSelected(trackId, second.id))
        assertEquals(PerfAnchors.TIMELINE_PATTERN_CLIP_FIRST, first)
        onNodeWithTag(first).assertContentDescriptionEquals("Pattern 1, pattern, Drums, bar 1, 2 bars").assertHasClickAction().assertIsNotSelected()
        onNodeWithTag(TimelineTestTags.patternClip(1)).assertContentDescriptionEquals("Pattern 2, pattern, Drums, bar 3, 1 bar").assertIsSelected()
        onNodeWithTag(TimelineTestTags.clip(0)).assertDoesNotExist()
    }

    @Test
    fun aTapSelectsAtOnce() = runComposeUiTest {
        setLane()
        onNodeWithTag(first).performClick()
        assertEquals(listOf("select(p1)"), calls)
    }

    @Test
    fun aSecondTapWithinTheDoubleTapTimeOpensThePattern() = runComposeUiTest {
        setLane()
        onNodeWithTag(first).performTouchInput {
            click()
            advanceEventTime(100)
            click()
        }
        assertEquals(listOf("select(p1)", "open(p1)"), calls)
    }

    @Test
    fun aSecondTapAfterTheDoubleTapTimeOnlySelects() = runComposeUiTest {
        setLane()
        onNodeWithTag(first).performTouchInput {
            click()
            advanceEventTime(viewConfiguration.doubleTapTimeoutMillis + 100)
            click()
        }
        assertEquals(listOf("select(p1)", "select(p1)"), calls)
    }

    @Test
    fun aDoubleClickOpensThePattern() = runComposeUiTest {
        setLane()
        onNodeWithTag(first).performMouseInput { doubleClick() }
        assertEquals(listOf("select(p1)", "open(p1)"), calls)
    }

    @Test
    fun enterOnTheFocusedClipSelectsIt() = runComposeUiTest {
        // A keyboard reaches the clip by Tab, and Enter is then the clip's click: a key's, which selects as a tap does.
        setLane()
        if (!enterKeyboardMode(inputModes)) return@runComposeUiTest
        onNodeWithTag(first).requestFocus()
        onNodeWithTag(first).performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("select(p1)"), calls)
    }

    @Test
    fun enterOnTheFocusedSelectedClipOpensThePattern() = runComposeUiTest {
        // FR-018: Enter while it is selected opens it, also where the clip itself has the focus and takes the key.
        setLane(selection = Selection.ClipSelected(trackId, clip.id))
        if (!enterKeyboardMode(inputModes)) return@runComposeUiTest
        onNodeWithTag(first).requestFocus()
        onNodeWithTag(first).performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("open(p1)"), calls)
    }

    @Test
    fun whileATakeRunsEnterOnTheFocusedSelectedClipOnlySelectsIt() = runComposeUiTest {
        setLane(selection = Selection.ClipSelected(trackId, clip.id), canEditPatterns = false)
        if (!enterKeyboardMode(inputModes)) return@runComposeUiTest
        onNodeWithTag(first).requestFocus()
        onNodeWithTag(first).performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("select(p1)"), calls)
    }

    @Test
    fun aSecondaryClickOpensEditPatternSplitAndDelete() = runComposeUiTest {
        setLane()
        onNodeWithTag(first).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        assertEquals(listOf("select(p1)"), calls, "the secondary press selected the clip")
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("split")).assertIsNotEnabled()
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("delete")).assertIsEnabled()
        onNodeWithTag("${TimelineTestTags.PATTERN_MENU}.followTempo").assertDoesNotExist()
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("edit")).assertIsEnabled().performClick()
        assertEquals(listOf("select(p1)", "open(p1)"), calls)
    }

    @Test
    fun theMenusDuplicateAsksForACopyOfTheClip() = runComposeUiTest {
        setLane()
        onNodeWithTag(first).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("duplicate")).assertTextEquals("Duplicate").assertIsEnabled().performClick()
        assertEquals(listOf("select(p1)", "duplicate(p1)"), calls)
    }

    @Test
    fun theMenusRowsAreEditPatternDuplicateSplitAndDeleteInThatOrder() = runComposeUiTest {
        setLane()
        onNodeWithTag(first).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        val tops = listOf("edit", "duplicate", "split", "delete").map { onNodeWithTag(PerfAnchors.timelinePatternMenuEntry(it)).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun theScissorsCutASelectedPatternClipFromItsMenu() = runComposeUiTest {
        setLane(selection = Selection.ClipSelected(trackId, clip.id), canSplit = true)
        onNodeWithTag(first).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("split")).assertIsEnabled().performClick()
        assertEquals(listOf("select(p1)", "split"), calls)
    }

    /**
     * Spec FR-067 (T123; contracts/pads-ui.md §9): what the menu and the handle offer is offered to assistive technology
     * too, as the clip's actions: "Edit pattern", "Duplicate", "Longer by one bar", "Shorter by one bar" and "Delete".
     */
    @Test
    fun aPatternClipOffersItsFiveActionsToAssistiveTechnology() = runComposeUiTest {
        setLane()
        val actions = onNodeWithTag(first).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Edit pattern", "Duplicate", "Longer by one bar", "Shorter by one bar", "Delete"), actions.map { it.label })
        for (action in actions) runOnIdle { assertTrue(action.action(), "${action.label} was not taken") }
        assertEquals(listOf("open(p1)", "duplicate(p1)", "longer(p1)", "shorter(p1)", "delete(p1)"), calls)
    }

    // --- The drum sequencer hidden (release builds, the owner's decision of 2026-12-25): the clip opens nothing ----------

    @Test
    fun withTheSequencerHiddenADoubleClickOnlySelects() = runComposeUiTest {
        setLane(drumSequencer = false)
        onNodeWithTag(first).performMouseInput { doubleClick() }
        assertEquals(listOf("select(p1)", "select(p1)"), calls)
    }

    @Test
    fun withTheSequencerHiddenEnterOnTheFocusedSelectedClipOnlySelectsIt() = runComposeUiTest {
        setLane(selection = Selection.ClipSelected(trackId, clip.id), drumSequencer = false)
        if (!enterKeyboardMode(inputModes)) return@runComposeUiTest
        onNodeWithTag(first).requestFocus()
        onNodeWithTag(first).performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("select(p1)"), calls)
    }

    @Test
    fun withTheSequencerHiddenTheMenuHasNoEditPattern() = runComposeUiTest {
        setLane(drumSequencer = false)
        onNodeWithTag(first).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("edit")).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("duplicate")).assertIsEnabled()
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("delete")).assertIsEnabled()
    }

    @Test
    fun withTheSequencerHiddenAssistiveTechnologyIsOfferedTheOtherFourActions() = runComposeUiTest {
        setLane(drumSequencer = false)
        val actions = onNodeWithTag(first).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Duplicate", "Longer by one bar", "Shorter by one bar", "Delete"), actions.map { it.label })
    }

    @Test
    fun whileATakeRunsThePatternClipOffersNoAction() = runComposeUiTest {
        setLane(canEditPatterns = false)
        assertTrue(SemanticsActions.CustomActions !in onNodeWithTag(first).fetchSemanticsNode().config, "a take runs: nothing is offered")
    }

    @Test
    fun theMenusDeleteRemovesTheClip() = runComposeUiTest {
        setLane()
        onNodeWithTag(first).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("delete")).performClick()
        assertEquals(listOf("select(p1)", "delete(p1)"), calls)
    }

    @Test
    fun whileATakeRunsTheClipOpensNothingAndShowsNoHandle() = runComposeUiTest {
        setLane(selection = Selection.ClipSelected(trackId, clip.id), canEditPatterns = false)
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).assertDoesNotExist()
        onNodeWithTag(first).performMouseInput { doubleClick() }
        assertEquals(listOf("select(p1)", "select(p1)"), calls)
        onNodeWithTag(first).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("edit")).assertIsNotEnabled()
        onNodeWithTag(PerfAnchors.timelinePatternMenuEntry("delete")).assertIsNotEnabled()
    }

    // --- The handle (FR-020) -----------------------------------------------------------------------------------------------------

    @Test
    fun theSelectedClipCarriesAHandleWith44DpToTouchCentredOnItsEnd() = runComposeUiTest {
        setLane(selection = Selection.ClipSelected(trackId, clip.id))
        assertEquals(PerfAnchors.TIMELINE_PATTERN_HANDLE, TimelineTestTags.PATTERN_HANDLE)
        val handle = onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).getUnclippedBoundsInRoot()
        val lane = onNodeWithTag(TimelineTestTags.lane(1)).getUnclippedBoundsInRoot()
        assertEquals(44f, (handle.right - handle.left).value, 0.5f)
        assertEquals(88f, (handle.bottom - handle.top).value, 0.5f)
        val centre = ((handle.left + handle.right) / 2 - lane.left).value
        assertEquals(160f / densityScale, centre, 0.75f, "the end of the clip, eight beats at 20 px")
    }

    @Test
    fun aClipThatIsNotSelectedHasNoHandle() = runComposeUiTest {
        setLane()
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).assertDoesNotExist()
    }

    @Test
    fun theHandleOfAClipBetweenBarLinesSitsAtItsOwnEnd() = runComposeUiTest {
        val odd = PatternClipFixtures.clip(startBeats = 2.0, lengthBeats = 4.0)
        setLane(PatternClipFixtures.drumTrack(odd), selection = Selection.ClipSelected(trackId, odd.id))
        val handle = onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).getUnclippedBoundsInRoot()
        val lane = onNodeWithTag(TimelineTestTags.lane(1)).getUnclippedBoundsInRoot()
        assertEquals(120f / densityScale, ((handle.left + handle.right) / 2 - lane.left).value, 0.75f)
    }

    @Test
    fun whileItIsDraggedTheHandleSitsWhereTheDragHasTheEnd() = runComposeUiTest {
        setLane(selection = Selection.ClipSelected(trackId, clip.id), handleDrag = HandleDrag(clip.id, Beats(12.0)))
        val handle = onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).getUnclippedBoundsInRoot()
        val lane = onNodeWithTag(TimelineTestTags.lane(1)).getUnclippedBoundsInRoot()
        assertEquals(240f / densityScale, ((handle.left + handle.right) / 2 - lane.left).value, 0.75f)
    }

    @Test
    fun theHandlesDragReportsTheEndItWantsAndNeverScrollsTheLane() = runComposeUiTest {
        setLane(selection = Selection.ClipSelected(trackId, clip.id))
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).performTouchInput {
            down(center)
            moveBy(Offset(-30f, 0f))
            moveBy(Offset(-30f, 0f))
            up()
        }
        assertEquals("handleStart(p1)", calls.first(), "$calls")
        assertEquals("handleEnd", calls.last(), "$calls")
        assertEquals("handle(p1,5.0)", calls[calls.lastIndex - 1], "60 px left of the end at 20 px a beat: $calls")
        assertTrue(calls.none { it.startsWith("select") || it.startsWith("lift") || it == "clear" }, "the handle's drag is no tap and no lift: $calls")
        assertTrue(scrolls.isEmpty(), "the lane stays under the drag: $scrolls")
    }

    @Test
    fun aMouseDragsTheHandleTheSameWay() = runComposeUiTest {
        setLane(selection = Selection.ClipSelected(trackId, clip.id))
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).performMouseInput {
            moveTo(center)
            press()
            // 40 px to 200 px of the 320 px the viewport shows: clear of the 24 dp edge zone at every density the lanes run on.
            moveBy(Offset(20f, 0f))
            moveBy(Offset(20f, 0f))
            release()
        }
        assertEquals("handleStart(p1)", calls.first(), "$calls")
        assertEquals("handle(p1,10.0)", calls[calls.lastIndex - 1], "$calls")
        assertEquals("handleEnd", calls.last(), "$calls")
        assertTrue(scrolls.isEmpty(), "$scrolls")
    }

    @Test
    fun pastTheLanesEdgeTheTimelineFollowsTheDrag() = runComposeUiTest {
        setLane(selection = Selection.ClipSelected(trackId, clip.id))
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).performTouchInput {
            down(center)
            moveBy(Offset(80f, 0f))
            moveBy(Offset(76f, 0f)) // 316 px of the 320 px the viewport shows
            up()
        }
        assertTrue(scrolls.isNotEmpty() && scrolls.all { it > 0.0 }, "the lane scrolls on towards the end: $scrolls")
        assertEquals("handleEnd", calls.last(), "$calls")
    }

    // --- The miniature (FR-017) --------------------------------------------------------------------------------------------------

    /**
     * 40 px a beat, a clip from the second beat for two bars: the one-bar pattern is 160 px long, starts at 40 px and
     * repeats at 200 px; its hits lie right of anything the caption band draws.
     */
    private val wide = TimelineViewport(pixelsPerBeat = 40.0, scrollBeats = Beats.Zero, widthPx = 640.0, densityScale = 1.0, projectLengthBeats = Beats(16.0))
    private val lowest = DrumSound.entries.last()
    private val marked = PatternClipFixtures.clip(
        name = "",
        startBeats = 1.0,
        pattern = PatternClipFixtures.pattern(
            Triple(DrumSound.Kick, 8, HitLevel.Accent),
            Triple(lowest, 12, HitLevel.Normal),
            Triple(DrumSound.Kick, 14, HitLevel.Soft),
        ),
    )

    private fun ComposeUiTest.lanePixels(): PixelMap = onNodeWithTag(TimelineTestTags.lane(1)).captureToImage().toPixelMap()

    /** The rows of column [x] that differ from the same rows of [emptyX], a column of the clip that holds no hit. */
    private fun PixelMap.marksAt(x: Int, emptyX: Int): List<Int> = (0 until height).filter { y -> this[x, y].distanceTo(this[emptyX, y]) > 0.04f }

    @Test
    fun everyHitIsAMarkInItsSoundsRowAndEveryRepetitionShowsThemAgain() = runComposeUiTest {
        setLane(PatternClipFixtures.drumTrack(marked), port = wide)
        val pixels = lanePixels()
        val tint = DawColors.Default.trackTints[0]
        // Step n of the first repetition begins at 40 + 10 n px; step 10 holds no hit.
        val empty = 145
        val kick = pixels.marksAt(125, empty)
        val low = pixels.marksAt(165, empty)
        val soft = pixels.marksAt(185, empty)
        assertTrue(kick.isNotEmpty() && low.isNotEmpty() && soft.isNotEmpty(), "three hits, three marks: $kick, $low, $soft")
        assertTrue(kick.max() < low.min(), "the kit's first sound lies above its last: $kick, $low")
        assertTrue(pixels[125, kick[kick.size / 2]].distanceTo(tint) < 0.04f, "an Accent is drawn in the track's colour, opaque")
        assertTrue(soft.size < kick.size, "an Accent is taller than a Soft: ${kick.size} against ${soft.size}")
        assertTrue(abs(soft.first() - kick.first()) <= kick.size, "the Soft kick lies in the kick's row: $soft, $kick")
        assertTrue(pixels[185, soft[soft.size / 2]].distanceTo(tint) > 0.1f, "a Soft is fainter than the colour itself")
        assertEquals(kick, pixels.marksAt(125 + 160, empty + 160), "the second repetition shows the kick again")
        assertTrue(pixels.marksAt(135, empty).isEmpty(), "a step without a hit carries no mark")
    }

    @Test
    fun aThinDividerStandsWhereEveryRepetitionBegins() = runComposeUiTest {
        setLane(PatternClipFixtures.drumTrack(marked), port = wide)
        val pixels = lanePixels()
        val empty = 145
        val divider = pixels.marksAt(200, empty)
        val kick = pixels.marksAt(125, empty)
        val low = pixels.marksAt(165, empty)
        assertTrue(divider.isNotEmpty(), "a divider at 200 px, where the pattern begins again")
        assertTrue(divider.min() <= kick.min() && divider.max() >= low.max(), "from the first sound's row to the last: $divider, $kick, $low")
        assertTrue(pixels.marksAt(203, empty).isEmpty(), "and it is thin")
        assertTrue(pixels.marksAt(120, empty).isEmpty(), "none inside a repetition")
    }

    @Test
    fun whereAStepIsNarrowerThanThreePixelsTheMarksMergeIntoColumns() = runComposeUiTest {
        // 8 px a beat: a sixteenth is 2 px, so two steps share a column of 4 px. The kick sits on step 8 alone.
        val narrow = TimelineViewport(pixelsPerBeat = 8.0, scrollBeats = Beats.Zero, widthPx = 320.0, densityScale = 1.0, projectLengthBeats = Beats(64.0))
        val one = PatternClipFixtures.clip(name = "", startBeats = 0.0, lengthBeats = 32.0, pattern = PatternClipFixtures.pattern(Triple(lowest, 8, HitLevel.Accent)))
        setLane(PatternClipFixtures.drumTrack(one), port = narrow)
        val pixels = lanePixels()
        // Read in the fourth repetition, which begins at 96 px: the first lies under the caption's glyph, whose own
        // pixels differ from column to column.
        val repetition = 96
        val empty = repetition + 27 // steps 12 and 13
        assertTrue(pixels.marksAt(repetition + 17, empty).isNotEmpty(), "step 8's own pixels")
        assertTrue(pixels.marksAt(repetition + 18, empty).isNotEmpty(), "and step 9's: the two are one column")
        assertTrue(pixels.marksAt(repetition + 23, empty).isEmpty(), "the next column holds no hit")
        assertTrue(pixels.marksAt(repetition + 13, empty).isEmpty(), "nor does the column before")
    }

    @Test
    fun aPadsGlyphStandsBeforeTheNameInTheCaptionBand() = runComposeUiTest {
        var caption = androidx.compose.ui.graphics.Color.Unspecified
        setContent {
            TembraTheme {
                caption = TembraTheme.colors.onSurface
                TrackLane(
                    track = PatternClipFixtures.drumTrack(PatternClipFixtures.clip(name = "")), index = 1, firstClipIndex = 0, viewport = wide,
                    selection = Selection.None, signature = TimeSignature.FourFour, height = 88.dp, grid = GridSize.Off,
                    onSelectClip = {}, onClearSelection = {},
                )
            }
        }
        val pixels = lanePixels()
        // The band lies in the lane's upper half; a clip without a name draws nothing else in the caption's colour.
        val glyph = (0 until pixels.height / 2).sumOf { y -> (0 until 120).count { x -> pixels[x, y].distanceTo(caption) < 0.2f } }
        assertTrue(glyph > 8, "the glyph's pixels in the caption's colour at the clip's start: $glyph")
    }

    // --- The keys (FR-018, FR-020) -------------------------------------------------------------------------------------------------

    private var manager: InputModeManager? = null
    private var state = TimelineUiState(
        loaded = true, tracks = persistentListOf(PatternClipFixtures.drumTrack(clip)), timeSignature = TimeSignature.FourFour,
        selection = Selection.ClipSelected(trackId, clip.id),
    )
    private val callbacks = TimelineCallbacks.None.copy(
        onOpenPattern = { calls += "open(${it.value})" }, onClipLonger = { calls += "longer" }, onClipShorter = { calls += "shorter" },
        onDeleteClip = { calls += "delete(${it.value})" }, onDuplicateClip = { calls += "duplicate(${it.value})" },
    )

    /** Composes the key-handling root, enters keyboard mode and focuses it; false when this lane declares no keyboard mode. */
    private fun ComposeUiTest.setRoot(): Boolean {
        setContent {
            TembraTheme {
                manager = LocalInputModeManager.current
                CompositionLocalProvider(LocalShortcutPlatform provides ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false)) {
                    Box(Modifier.size(200.dp).testTag("root").focusable().timelineKeyHandling({ state }, callbacks))
                }
            }
        }
        if (!enterKeyboardMode(manager)) return false
        onNodeWithTag("root").requestFocus()
        return true
    }

    private fun ComposeUiTest.press(key: Key) = onNodeWithTag("root").performKeyInput { pressKey(key) }

    @Test
    fun enterOpensTheSelectedPatternAndTheBracketsMoveItsEnd() = runComposeUiTest {
        if (!setRoot()) return@runComposeUiTest
        press(Key.Enter)
        press(Key.RightBracket)
        press(Key.LeftBracket)
        press(Key.Delete)
        assertEquals(listOf("open(p1)", "longer", "shorter", "delete(p1)"), calls)
    }

    /** Spec FR-023 (T123): the primary modifier with D duplicates the selected pattern clip; D alone does nothing. */
    @Test
    fun thePrimaryModifierWithDDuplicatesTheSelectedPatternClip() = runComposeUiTest {
        if (!setRoot()) return@runComposeUiTest
        press(Key.D)
        onNodeWithTag("root").performKeyInput {
            keyDown(Key.CtrlLeft)
            pressKey(Key.D)
            keyUp(Key.CtrlLeft)
        }
        assertEquals(listOf("duplicate(p1)"), calls)
    }

    @Test
    fun withoutASelectedPatternClipTheThreeKeysDoNothing() = runComposeUiTest {
        state = state.copy(selection = Selection.TrackSelected(trackId))
        if (!setRoot()) return@runComposeUiTest
        press(Key.Enter)
        press(Key.RightBracket)
        press(Key.LeftBracket)
        onNodeWithTag("root").performKeyInput {
            keyDown(Key.CtrlLeft)
            pressKey(Key.D)
            keyUp(Key.CtrlLeft)
        }
        assertTrue(calls.isEmpty(), "$calls")
    }

    @Test
    fun whileATakeRunsTheThreeKeysDoNothing() = runComposeUiTest {
        state = state.copy(takeRunning = true)
        if (!setRoot()) return@runComposeUiTest
        press(Key.Enter)
        press(Key.RightBracket)
        press(Key.LeftBracket)
        press(Key.Delete)
        assertTrue(calls.isEmpty(), "$calls")
    }
}
