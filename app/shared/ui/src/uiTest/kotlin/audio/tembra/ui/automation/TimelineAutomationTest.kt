package audio.tembra.ui.automation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.TrackId
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.drop.DropZone
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.LiveTakeUi
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.FakeOverviews
import audio.tembra.ui.timeline.PatternClipFixtures
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.timeline.Selection
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.TimelineLayout
import audio.tembra.ui.timeline.TimelineMessage
import audio.tembra.ui.timeline.TimelineScreenContent
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.timeline.TimelineUiState
import audio.tembra.ui.timeline.TrackUi
import audio.tembra.ui.timeline.components.TrackList
import audio.tembra.ui.timeline.components.dropZoneAt
import audio.tembra.ui.timeline.showTimelineMessage
import audio.tembra.ui.transport.ROOT_TAG
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * A track's automation lane on the Timeline (feature 015, T051; contracts/automation-ui.md §2, §9; spec FR-004,
 * FR-007, FR-017, FR-053, FR-057) in a phone's window of 411 × 891 dp: the menu's entry, the row that grows, the clips
 * dimmed under the lane and out of reach, what stays in view, the way back, the growth under reduce motion, and the
 * rows a dragged clip and a drop land on below an open lane; and of a recorded pass (T067; §9, §11, spec FR-010,
 * FR-031, FR-036, FR-038): the notice with "Show" under its own tag, "Record moves" in the lane's header and its lock
 * while a take runs, and the row a request to show a setting brings into view. The screen is given plain state, as it
 * is in the app: the callbacks here do to it what the ViewModel does.
 */
@OptIn(ExperimentalTestApi::class)
class TimelineAutomationTest {

    private val drumsId = TrackId("t1")
    private val bassId = TrackId("t2")
    private val beatId = PatternClipFixtures.drumTrackId
    private val calls = mutableListOf<String>()
    private val moves = mutableListOf<String>()
    private val screen = mutableStateOf(TimelineUiState())
    private var densityScale = 1f

    /** A message the content shows through its host, as the stateful screen does, and what came of each. */
    private val said = mutableStateOf<TimelineMessage?>(null)
    private val results = mutableListOf<SnackbarResult>()

    private val callbacks = TimelineCallbacks.None.copy(
        onViewportMeasured = { width, density, leadIn -> screen.value = screen.value.copy(viewport = screen.value.viewport.remeasured(width, density, leadIn)) },
        onSelectClip = { _, clip -> calls += "select(${clip.value})" },
        onClipDragStart = { moves += "lift(${it.value})" },
        onClipDrag = { id, _, tracks -> moves += "drag(${id.value},$tracks)" },
        onClipDragEnd = { moves += "end" },
        onClipDragCancel = { moves += "cancel" },
        onOpenPattern = { calls += "openPattern(${it.value})" },
        onDuplicateClip = { calls += "duplicate(${it.value})" },
        onHandleDragStart = { calls += "handle(${it.value})" },
        onSplit = { calls += "split" },
        // The list has brought the row into view: the ViewModel takes the request down.
        onRowRevealed = {
            calls += "revealed"
            screen.value = screen.value.copy(revealRow = null)
        },
    )

    /** The lane opens and closes in the state, as the controller's commands do through the store. */
    private val automation = AutomationCallbacks.None.copy(
        onOpenLane = { owner ->
            calls += "open"
            setLane(owner, open = true)
        },
        onCloseLane = { owner ->
            calls += "close"
            setLane(owner, open = false)
        },
        onArm = { _, armed -> calls += "arm($armed)" },
    )

    private fun setLane(owner: RackTarget, open: Boolean) {
        screen.value = screen.value.copy(
            tracks = screen.value.tracks.map { track -> if (RackTarget.Track(track.id) == owner) track.copy(lane = if (open) laneOf(track) else null) else track }.toPersistentList(),
        )
    }

    /** A lane on the track's volume, which has no curve yet. */
    private fun laneOf(track: TrackUi) = LaneUi(
        owner = RackTarget.Track(track.id),
        target = AutomationTarget.TrackVolume(track.id),
        title = AutomationCopy.volume,
        ownerName = track.name,
        curve = null,
        scale = VolumeScale,
        plain = 0f,
        on = false,
        colorIndex = track.colorIndex,
    )

    private val drums = TrackUi(
        id = drumsId, name = "Drums", label = InstrumentLabel.Drums, colorIndex = 0, gainDb = GainDb.Unity, muted = false, soloed = false, audible = true,
        clips = persistentListOf(FakeOverviews.clip("c1", "drums", 0.0, 8.0, withOverview = false)),
    )
    private val bass = TrackUi(
        id = bassId, name = "Bass", label = InstrumentLabel.Bass, colorIndex = 2, gainDb = GainDb.Unity, muted = false, soloed = false, audible = true,
        clips = persistentListOf(FakeOverviews.clip("c2", "bass", 0.0, 8.0, withOverview = false)),
    )
    private val beat = PatternClipFixtures.drumTrack(PatternClipFixtures.clip(), name = "Beat", colorIndex = 4)

    /** 20 dp a beat from the start: the eight-beat clips are 160 dp wide after the lead-in. */
    private fun state(vararg tracks: TrackUi, playing: Boolean = false): TimelineUiState = TimelineUiState(
        loaded = true,
        projectName = "Automation",
        tempo = Tempo(120),
        timeSignature = TimeSignature.FourFour,
        tracks = tracks.toList().toPersistentList(),
        lengthBeats = Beats(16.0),
        lengthSeconds = 8.0,
        viewport = TimelineViewport(pixelsPerBeat = 20.0, scrollBeats = Beats.Zero, widthPx = 411.0, densityScale = 1.0, projectLengthBeats = Beats(16.0)),
        isFirstContentReady = true,
        playback = if (playing) PlaybackState.Playing else PlaybackState.Stopped(Beats.Zero),
    )

    private val telemetry = ScriptedTransportTelemetry.playing(0.0, beatsPerSecond = 2.0)

    /** The screen in a phone's window; the clock is the test's, since a playing project never comes to rest. */
    private fun ComposeUiTest.setScreen(state: TimelineUiState, reduceMotion: Boolean = false) {
        screen.value = state
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                densityScale = LocalDensity.current.density
                val motion = if (reduceMotion) TembraTheme.motion.copy(reduceMotion = true) else TembraTheme.motion
                val snackbars = remember { SnackbarHostState() }
                LaunchedEffect(said.value) {
                    val message = said.value ?: return@LaunchedEffect
                    results += snackbars.showTimelineMessage(message)
                }
                CompositionLocalProvider(LocalTembraMotion provides motion) {
                    Box(Modifier.requiredSize(WINDOW_WIDTH, WINDOW_HEIGHT).testTag(WINDOW)) {
                        TimelineScreenContent(
                            state = screen.value,
                            callbacks = callbacks,
                            telemetry = if (state.isPlaying) telemetry else ScriptedTransportTelemetry.stopped(0.0),
                            layout = TimelineLayout.Compact,
                            snackbarHostState = snackbars,
                            automation = automation,
                        )
                    }
                }
            }
        }
        settle()
    }

    /** Past the row's transition and a menu's, with the frames between drawn. */
    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(SETTLE_MS)
        waitForIdle()
    }

    private fun ComposeUiTest.top(tag: String): Dp = onNodeWithTag(tag).getUnclippedBoundsInRoot().top

    private fun ComposeUiTest.bottom(tag: String): Dp = onNodeWithTag(tag).getUnclippedBoundsInRoot().bottom

    /** The height of the row [index]: from its header's top to the next row's. */
    private fun ComposeUiTest.rowHeight(index: Int): Dp = top(TimelineTestTags.header(index + 1)) - top(TimelineTestTags.header(index))

    private fun assertDp(expected: Dp, actual: Dp, what: String) = assertTrue(abs((expected - actual).value) <= 1f, "$what: expected $expected, was $actual")

    private fun ComposeUiTest.openMenu(index: Int) {
        onNodeWithTag(TimelineTestTags.trackMenu(index)).performClick()
        settle()
    }

    private fun ComposeUiTest.chooseAutomation(index: Int) {
        openMenu(index)
        onNodeWithTag(AutomationTestTags.TRACK_MENU_ENTRY).performClick()
        settle()
    }

    /** Where [beats] lies in the lanes as they are measured, from their left. */
    private fun xOf(beats: Double): Dp = (screen.value.viewport.xOf(Beats(beats)) / densityScale).dp

    /** The colour of the first row's lane [x] dp from its left and [fromBottom] dp above its foot. */
    private fun ComposeUiTest.lanePixel(x: Dp, fromBottom: Dp): Color {
        val map = onNodeWithTag(TimelineTestTags.lane(0)).captureToImage().toPixelMap()
        return map[(x.value * densityScale).roundToInt().coerceIn(0, map.width - 1), (map.height - 1 - fromBottom.value * densityScale).roundToInt().coerceIn(0, map.height - 1)]
    }

    // --- The menu's entry (FR-007) -------------------------------------------------------------------------------------

    @Test
    fun theTrackMenuOffersAutomationAfterEffects() = runComposeUiTest {
        setScreen(state(drums, bass))
        openMenu(0)

        assertEquals(PerfAnchors.TIMELINE_TRACK_MENU_AUTOMATION, AutomationTestTags.TRACK_MENU_ENTRY)
        assertEquals("timeline.track.menu.automation", AutomationTestTags.TRACK_MENU_ENTRY)
        val effects = onNodeWithTag("${TimelineTestTags.TRACK_MENU}.effects").getUnclippedBoundsInRoot()
        val entry = onNodeWithTag(AutomationTestTags.TRACK_MENU_ENTRY).assertTextEquals("Automation").getUnclippedBoundsInRoot()
        val next = onNodeWithTag("${TimelineTestTags.TRACK_MENU}.addAudio").getUnclippedBoundsInRoot()
        // An entry's touch area reaches over its neighbours', so the order is read from the tops: one step of the
        // menu under "Effects" and one above the next entry, with nothing between.
        val step = entry.top - effects.top
        assertTrue(step > 0.dp, "\"Automation\" comes after \"Effects\": $effects, $entry")
        assertDp(step, next.top - entry.top, "and right before the track's own entries: $effects, $entry, $next")
    }

    @Test
    fun theEntryCountsTheTracksCurvesWhileTheLaneIsClosed() = runComposeUiTest {
        setScreen(state(drums.copy(automationCount = 2), bass))
        openMenu(0)

        onNodeWithTag(AutomationTestTags.TRACK_MENU_ENTRY).assertTextEquals("Automation · 2")
    }

    // --- The row with its lane (FR-004, FR-017, FR-053) ----------------------------------------------------------------

    @Test
    fun choosingItGrowsTheRowAndShowsTheLaneWithItsHeader() = runComposeUiTest {
        setScreen(state(drums, bass))
        assertDp(CLOSED_ROW, rowHeight(0), "a closed row")

        chooseAutomation(0)

        assertEquals(listOf("open"), calls)
        assertDp(OPEN_ROW, rowHeight(0), "the row with its lane, 56 + 48 + 168 dp")
        onNodeWithTag(AutomationTestTags.setting(0)).assertContentDescriptionContains("Volume", substring = true)
        onNodeWithTag(AutomationTestTags.close(0)).assertExists()
        onNodeWithTag(AutomationTestTags.lane(0)).assertContentDescriptionContains("Drums, Volume automation", substring = true)
        // The strip of the lane's controls lies between the track's strip and the lane.
        val strip = onNodeWithTag(AutomationTestTags.setting(0)).getUnclippedBoundsInRoot()
        val header = onNodeWithTag(TimelineTestTags.header(0)).getUnclippedBoundsInRoot()
        val lane = onNodeWithTag(AutomationTestTags.lane(0)).getUnclippedBoundsInRoot()
        assertTrue(strip.top >= header.bottom - 1.dp && strip.bottom <= lane.top + 1.dp, "header $header, strip $strip, lane $lane")
        assertDp(LANE, lane.bottom - lane.top, "the lane")
        // The other row keeps its height and its clip.
        onNodeWithTag(TimelineTestTags.clip(1)).assertExists()
        onNodeWithTag(AutomationTestTags.lane(1)).assertDoesNotExist()
    }

    @Test
    fun theClipsAreDrawnDimmedUnderTheLaneAndTakeNoTouch() = runComposeUiTest {
        setScreen(state(drums, bass))
        // Inside the clip, between the grid's lines, and beside it where only the lane's ground is.
        val inClip = xOf(IN_CLIP)
        val beside = xOf(BESIDE_CLIP)
        val clipBefore = lanePixel(inClip, PROBE_ABOVE_FOOT)
        val ground = lanePixel(beside, PROBE_ABOVE_FOOT)
        assertTrue(distance(clipBefore, ground) > 0.08f, "the probe is on the clip: clip $clipBefore, ground $ground")
        onNodeWithTag(TimelineTestTags.clip(0)).assertExists()

        chooseAutomation(0)

        val clipUnder = lanePixel(inClip, PROBE_ABOVE_FOOT)
        val wanted = Color(
            red = ground.red + (clipBefore.red - ground.red) * DIMMED,
            green = ground.green + (clipBefore.green - ground.green) * DIMMED,
            blue = ground.blue + (clipBefore.blue - ground.blue) * DIMMED,
        )
        assertTrue(distance(clipUnder, wanted) < 0.05f, "the clip at 35 %: was $clipBefore on $ground, wanted $wanted, drawn $clipUnder")
        // Nothing of the clip is there to touch, to focus or to open; the other track's clip is as it was.
        onNodeWithTag(TimelineTestTags.clip(0)).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.clip(1)).assertExists().performClick()
        assertEquals(listOf("open", "select(c2)"), calls)
    }

    @Test
    fun aDrumTracksPatternClipsAreOutOfReachUntilTheLaneIsClosed() = runComposeUiTest {
        setScreen(state(beat, bass).let { it.copy(selection = Selection.ClipSelected(beatId, beat.patternClips[0].id)) })
        onNodeWithTag(TimelineTestTags.patternClip(0)).assertExists()
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).assertExists()

        chooseAutomation(0)

        onNodeWithTag(TimelineTestTags.patternClip(0)).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).assertDoesNotExist()
        // A touch where the clip lies reaches the automation lane, and nothing of the clip answers.
        onNodeWithTag(AutomationTestTags.lane(0)).performTouchInput {
            down(Offset(60f * densityScale, height - 20f * densityScale))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(0f, 0f))
            up()
        }
        settle()
        assertTrue(moves.isEmpty(), "no clip was lifted: $moves")
        assertEquals(listOf("open"), calls.filterNot { it.startsWith("select") }, "nothing was opened, lengthened, duplicated or split: $calls")

        onNodeWithTag(AutomationTestTags.close(0)).performClick()
        settle()

        onNodeWithTag(TimelineTestTags.patternClip(0)).assertExists()
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).assertExists()
    }

    @Test
    fun aScriptedPlaybackRunsOnWhileTheLaneOpens() = runComposeUiTest {
        setScreen(state(drums, bass, playing = true))
        val before = telemetry.reads

        chooseAutomation(0)

        assertDp(OPEN_ROW, rowHeight(0), "the row with its lane")
        val opened = telemetry.reads
        val openedAt = telemetry.lastFrameNanos
        assertTrue(opened > before, "the playhead was drawn while the lane opened: $before, $opened")
        mainClock.advanceTimeBy(200)
        // A capture has the pending frame drawn; the time it was read with tells that the frames went on by themselves.
        val _ = onNodeWithTag(TimelineTestTags.lane(1)).captureToImage()
        assertTrue(telemetry.reads > opened, "and is drawn on after it")
        assertTrue(telemetry.lastFrameNanos > openedAt, "with the time of a later frame: $openedAt, ${telemetry.lastFrameNanos}")
    }

    // --- What stays in view (§9) ---------------------------------------------------------------------------------------

    @Test
    fun theRulerTheLaneWithBothStripsAndAnotherRowAreInViewAboveTheTransportBar() = runComposeUiTest {
        setScreen(state(drums, bass, beat))
        chooseAutomation(0)

        // Measured from the test's own window: on a screen smaller than it (an iPhone's 402 × 874) the window is centred
        // and begins above the screen's top.
        val bar = top(ROOT_TAG)
        assertTrue(bar <= bottom(WINDOW), "the transport bar is in the window: $bar of ${bottom(WINDOW)}")
        val ruler = onNodeWithTag(TimelineTestTags.RULER).getUnclippedBoundsInRoot()
        assertTrue(ruler.top >= top(WINDOW) && ruler.bottom <= top(TimelineTestTags.header(0)) + 1.dp, "the ruler above the rows: $ruler in a window from ${top(WINDOW)}, the first row at ${top(TimelineTestTags.header(0))}")
        assertTrue(bottom(TimelineTestTags.header(0)) <= top(AutomationTestTags.setting(0)) + 1.dp, "the track's strip above the lane's")
        assertTrue(bottom(AutomationTestTags.lane(0)) <= bar, "the open lane above the transport bar")
        // The next track's whole row: its strip and its lane.
        assertTrue(top(TimelineTestTags.header(1)) >= bottom(AutomationTestTags.lane(0)) - 1.dp)
        assertTrue(bottom(TimelineTestTags.lane(1)) <= bar, "another track's row is in view: ${bottom(TimelineTestTags.lane(1))} above $bar")
    }

    // --- The way back (FR-007) -----------------------------------------------------------------------------------------

    @Test
    fun theEntryReadsHideAutomationWhileTheLaneIsOpenAndClosesIt() = runComposeUiTest {
        setScreen(state(drums.copy(automationCount = 1), bass))
        chooseAutomation(0)
        openMenu(0)

        onNodeWithTag(AutomationTestTags.TRACK_MENU_ENTRY).assertTextEquals("Hide automation").performClick()
        settle()

        assertEquals(listOf("open", "close"), calls)
        assertDp(CLOSED_ROW, rowHeight(0), "the row closed again")
    }

    @Test
    fun closeReturnsTheRowToItsHeightWithItsClipsAsBefore() = runComposeUiTest {
        setScreen(state(drums, bass))
        val before = lanePixel(xOf(IN_CLIP), PROBE_ABOVE_FOOT)
        chooseAutomation(0)

        onNodeWithTag(AutomationTestTags.close(0)).performClick()
        settle()

        assertEquals(listOf("open", "close"), calls)
        assertDp(CLOSED_ROW, rowHeight(0), "the row closed again")
        onNodeWithTag(AutomationTestTags.lane(0)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.setting(0)).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.clip(0)).assertExists().performClick()
        assertEquals("select(c1)", calls.last())
        assertTrue(distance(before, lanePixel(xOf(IN_CLIP), PROBE_ABOVE_FOOT)) < 0.02f, "the clip is drawn as it was")
    }

    /**
     * `compose-animations`: what leaves stays composed until its transition has ended. While the row closes, its lane
     * and its strip are still on show in what is left of the row and no command comes of them; when the row has shrunk
     * they are gone.
     */
    @Test
    fun whileTheRowClosesItsLaneStaysOnShowAndTakesNothing() = runComposeUiTest {
        setScreen(state(drums, bass))
        chooseAutomation(0)

        setLane(RackTarget.Track(drumsId), open = false)
        repeat(4) { mainClock.advanceTimeByFrame() }

        val midway = rowHeight(0)
        assertTrue(midway > CLOSED_ROW + 20.dp && midway < OPEN_ROW + 1.dp, "four frames in, the row is on its way: $midway")
        onNodeWithTag(AutomationTestTags.lane(0)).assertExists()
        onNodeWithTag(AutomationTestTags.setting(0)).assertExists()
        onNodeWithTag(AutomationTestTags.close(0)).performClick()
        assertEquals(listOf("open"), calls, "the leaving strip's Close was taken as a command")

        settle()
        assertDp(CLOSED_ROW, rowHeight(0), "the row closed")
        onNodeWithTag(AutomationTestTags.lane(0)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.setting(0)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.close(0)).assertDoesNotExist()
    }

    // --- A recorded pass (FR-010, FR-031, FR-036, FR-038) ------------------------------------------------------------------

    /** Spec FR-036 d: the pass is named in the screen's snackbar, and its "Show" answers to a tag of its own. */
    @Test
    fun aRecordedPassIsSaidWithShowUnderItsOwnTag() = runComposeUiTest {
        setScreen(state(drums, bass))
        val notice = AutomationNotice.Recorded(persistentListOf(AutomationTarget.TrackVolume(drumsId)), Beats(2.0), Beats(6.0), step = 1)
        said.value = TimelineMessage.Automation(notice, RECORDED, posted = true)
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()

        onNodeWithText(RECORDED).assertExists()
        onNodeWithTag(TimelineTestTags.DENIED_ACTION).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.NOTICE_SHOW).assertTextEquals(AutomationCopy.show).performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(SnackbarResult.ActionPerformed), results)
    }

    /** A notice that offers nothing has no action, and a message of the Timeline's own keeps the Timeline's tag. */
    @Test
    fun aNoticeWithoutAnActionShowsNoneAndTheTimelinesOwnMessagesKeepTheirTag() = runComposeUiTest {
        setScreen(state(drums, bass))
        said.value = TimelineMessage.Automation(AutomationNotice.CurveFull(AutomationTarget.TrackVolume(drumsId)), "A curve holds at most 4,000 points")
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        onNodeWithText("A curve holds at most 4,000 points").assertExists()
        onNodeWithTag(AutomationTestTags.NOTICE_SHOW).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.DENIED_ACTION).assertDoesNotExist()
    }

    /** Spec FR-031: "Record moves" stands in the open lane's header and asks to arm the lane's setting, and to disarm it when it is armed. */
    @Test
    fun recordMovesInTheLanesHeaderArmsAndDisarmsItsSetting() = runComposeUiTest {
        setScreen(state(drums.copy(lane = laneOf(drums)), bass))
        onNodeWithTag(AutomationTestTags.record(0)).assertIsDisplayed().assertContentDescriptionEquals(AutomationCopy.recordMoves).performClick()
        assertEquals(listOf("arm(true)"), calls)

        screen.value = state(drums.copy(lane = laneOf(drums).copy(armed = true)), bass)
        settle()
        onNodeWithTag(AutomationTestTags.record(0)).assertContentDescriptionEquals(AutomationCopy.recordState(armed = true)).performClick()
        assertEquals(listOf("arm(true)", "arm(false)"), calls)
    }

    /**
     * Spec FR-038: while a count-in or a take runs "Record moves" is unavailable and a tap on the lane adds nothing;
     * the growing take is drawn in the row under the lane as any clip is, and the lane still closes.
     */
    @Test
    fun whileATakeRunsRecordMovesIsUnavailableAndTheLaneStillCloses() = runComposeUiTest {
        var added = 0
        val locked = automation.copy(onAddPoint = { _, _ -> added++ })
        screen.value = state(drums.copy(lane = laneOf(drums).copy(locked = true), armed = true), bass).copy(
            takeRunning = true,
            liveTake = LiveTakeUi(trackId = drumsId, clipName = "Take 1", startBeats = Beats(8.0), overview = null, framesCaptured = 96_000, sampleRate = 48_000),
        )
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                densityScale = LocalDensity.current.density
                Box(Modifier.requiredSize(WINDOW_WIDTH, WINDOW_HEIGHT).testTag(WINDOW)) {
                    TimelineScreenContent(
                        state = screen.value,
                        callbacks = callbacks,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        layout = TimelineLayout.Compact,
                        snackbarHostState = remember { SnackbarHostState() },
                        automation = locked,
                    )
                }
            }
        }
        settle()
        onNodeWithTag(AutomationTestTags.record(0)).assertIsNotEnabled().performClick()
        onNodeWithTag(AutomationTestTags.lane(0)).performTouchInput { click(center) }
        settle()
        assertEquals(0, added, "a point was added while a take runs")
        assertEquals(emptyList(), calls)
        // The take grows in the row's own lane, which the automation lane lies over.
        val take = onNodeWithTag(TimelineTestTags.TAKE_CLIP).assertExists().getUnclippedBoundsInRoot()
        val row = onNodeWithTag(TimelineTestTags.lane(0)).getUnclippedBoundsInRoot()
        assertTrue(take.top >= row.top - 1.dp && take.bottom <= row.bottom + 1.dp, "the take ($take) is not in its row's lane ($row)")

        onNodeWithTag(AutomationTestTags.close(0)).performClick()
        settle()
        assertEquals(listOf("close"), calls)
    }

    /** Spec FR-010: the row whose setting is to be shown is brought into view from wherever the list stood, and the list says when it has. */
    @Test
    fun theRowOfASettingToShowIsBroughtIntoView() = runComposeUiTest {
        val many = (1..9).map { drums.copy(id = TrackId("m$it"), name = "Track $it") }
        setScreen(state(*many.toTypedArray()))
        onNodeWithTag(TimelineTestTags.header(8)).assertDoesNotExist()

        // What the ViewModel does when it acts on the request: the lane open on the setting, and the row to bring into view.
        val last = many.last()
        screen.value = screen.value.copy(
            tracks = screen.value.tracks.map { if (it.id == last.id) it.copy(lane = laneOf(it)) else it }.toPersistentList(),
            revealRow = RackTarget.Track(last.id),
        )
        settle()

        assertEquals(listOf("revealed"), calls)
        onNodeWithTag(TimelineTestTags.header(8)).assertIsDisplayed()
        onNodeWithTag(AutomationTestTags.record(8)).assertIsDisplayed()
        onNodeWithTag(AutomationTestTags.lane(8)).assertIsDisplayed()

        // A row that is in view whole is left where it is.
        val top = top(TimelineTestTags.header(8))
        screen.value = screen.value.copy(revealRow = RackTarget.Track(last.id))
        settle()
        assertEquals(listOf("revealed", "revealed"), calls)
        assertDp(top, top(TimelineTestTags.header(8)), "the row that was in view")
    }

    // --- The transition (FR-057) -----------------------------------------------------------------------------------------

    @Test
    fun theRowGrowsOverTheStandardDuration() = runComposeUiTest {
        setScreen(state(drums, bass))

        setLane(RackTarget.Track(drumsId), open = true)
        repeat(3) { mainClock.advanceTimeByFrame() }

        val early = rowHeight(0)
        assertTrue(early > CLOSED_ROW - 1.dp && early < OPEN_ROW - 20.dp, "three frames in, the row is on its way: $early")
        settle()
        assertDp(OPEN_ROW, rowHeight(0), "and arrives")
    }

    @Test
    fun underReduceMotionTheGrowthIsCompleteOnTheNextFrame() = runComposeUiTest {
        setScreen(state(drums, bass), reduceMotion = true)

        setLane(RackTarget.Track(drumsId), open = true)
        repeat(3) { mainClock.advanceTimeByFrame() }

        assertDp(OPEN_ROW, rowHeight(0), "the row with its lane, at once")

        setLane(RackTarget.Track(drumsId), open = false)
        repeat(3) { mainClock.advanceTimeByFrame() }

        assertDp(CLOSED_ROW, rowHeight(0), "and closed at once")
    }

    // --- Rows of several heights (FR-053) --------------------------------------------------------------------------------

    @Test
    fun aClipDraggedUpOverAnOpenLaneLandsOnThatRow() = runComposeUiTest {
        // The drums' row is 272 dp with its lane. 250 dp up from the bass's row is the drums' row; by one row's pitch
        // of 144 dp it would be counted as two rows.
        setScreen(state(drums.copy(lane = laneOf(drums)), bass))

        onNodeWithTag(TimelineTestTags.clip(1)).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(0f, 0f))
            moveBy(Offset(0f, -120f * densityScale))
            moveBy(Offset(0f, -130f * densityScale))
            up()
        }
        settle()

        assertEquals("lift(c2)", moves.first(), "the long press lifted the clip: $moves")
        assertEquals("drag(c2,-1)", moves[moves.lastIndex - 1], "one row up: $moves")
        assertEquals("end", moves.last())
    }

    @Test
    fun aClipDraggedDownOntoARowWithAnOpenLaneLandsOnIt() = runComposeUiTest {
        // The bass's row is 272 dp with its lane: 250 dp down from the drums' row is still the bass's.
        setScreen(state(drums, bass.copy(lane = laneOf(bass)), beat))

        onNodeWithTag(TimelineTestTags.clip(0)).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(0f, 0f))
            moveBy(Offset(0f, 120f * densityScale))
            moveBy(Offset(0f, 130f * densityScale))
            up()
        }
        settle()

        assertEquals("lift(c1)", moves.first(), "the long press lifted the clip: $moves")
        assertEquals("drag(c1,1)", moves[moves.lastIndex - 1], "one row down: $moves")
    }

    @Test
    fun aDropLandsOnTheRowItIsOverBelowAnOpenLane() = runComposeUiTest {
        val listState = LazyListState()
        val tracks = state(drums.copy(lane = laneOf(drums)), bass, beat)
        screen.value = tracks
        setContent {
            TembraTheme {
                densityScale = LocalDensity.current.density
                Box(Modifier.requiredSize(WINDOW_WIDTH, WINDOW_HEIGHT)) {
                    TrackList(state = screen.value, layout = TimelineLayout.Compact, callbacks = callbacks, automation = automation, listState = listState)
                }
            }
        }
        waitForIdle()

        fun zoneAt(y: Dp) = dropZoneAt(y.value * densityScale, listState.layoutInfo.visibleItemsInfo, screen.value.tracks)

        // The drums' row takes drops over all of its 272 dp: its strip, the lane's strip and the lane.
        assertEquals(DropZone.TrackLane(drumsId), zoneAt(20.dp))
        assertEquals(DropZone.TrackLane(drumsId), zoneAt(200.dp), "inside the open lane, where a second row would be at one pitch")
        assertEquals(DropZone.TrackLane(drumsId), zoneAt(OPEN_ROW - 2.dp))
        assertEquals(DropZone.TrackLane(bassId), zoneAt(OPEN_ROW + 2.dp))
        assertEquals(DropZone.TrackLane(bassId), zoneAt(OPEN_ROW + CLOSED_ROW - 2.dp))
        // A drum track takes no audio, and below the rows is empty space.
        assertEquals(DropZone.TimelineSpace, zoneAt(OPEN_ROW + CLOSED_ROW + 20.dp))
        assertEquals(DropZone.TimelineSpace, zoneAt(OPEN_ROW + CLOSED_ROW * 2 + 20.dp))
        assertEquals(DropZone.TimelineSpace, dropZoneAt(null, listState.layoutInfo.visibleItemsInfo, screen.value.tracks))
    }

    private fun distance(a: Color, b: Color): Float = maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))

    private companion object {
        const val WINDOW = "window"

        /** A pass's notice as the session words it: what was written, and on which track. */
        const val RECORDED = "Recorded: Volume, Drums"
        val WINDOW_WIDTH = 411.dp
        val WINDOW_HEIGHT = 891.dp

        /** A track's strip and its lane; and with the lane's strip and the automation lane in the lane's place. */
        val CLOSED_ROW = 56.dp + 88.dp
        val LANE = 168.dp
        val OPEN_ROW = 56.dp + 48.dp + LANE

        /** How far above the lane's foot the clip is probed: inside its body, under the lowest label's line. */
        val PROBE_ABOVE_FOOT = 8.dp

        /** Beats inside the eight-beat clip and past its end, each between two lines of the finest grid. */
        const val IN_CLIP = 5.375
        const val BESIDE_CLIP = 11.375
        const val DIMMED = 0.35f
        const val SETTLE_MS = 700L
    }
}
