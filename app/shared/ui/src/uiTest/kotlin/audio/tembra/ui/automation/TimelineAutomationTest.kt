package audio.tembra.ui.automation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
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
import audio.tembra.core.timeline.LaneLayout
import audio.tembra.core.timeline.RowGeometry
import audio.tembra.core.timeline.RowKind
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.drop.DropZone
import audio.tembra.ui.navigation.LayoutMode
import audio.tembra.ui.pads.PadsHost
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
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
 *
 * And of a finger on a phone (T079; §2, §9; spec FR-005, FR-007, FR-053, FR-054), in windows of the cases' own choosing
 * ([setWindow]): one lane at a time where the window is small, the point bar in the controls' place while a point is
 * selected, the phone held sideways with the lane's strip in the track's place, the dot on a track's "…" button, and
 * the lane's height at twice the font size. Which lanes are open is the store's to say there, with its own rule for a
 * small window: the callbacks tell it the window's layout and open and close in it, as the ViewModel and the
 * controller do.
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

    /** The lanes that are open, held as the app holds them: the store's own rule says what a small window lets stay open (spec FR-005). */
    private val store = AutomationViewStore()

    /** The window of a case that chooses its own ([setWindow]) and its font scale; a case changes them as a user's window changes. */
    private val window = mutableStateOf(PHONE)
    private val fonts = mutableStateOf(1f)

    /** The theme's primary, which the dot on a "…" button is drawn in. */
    private var primary = Color.Unspecified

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
        // The window's layout reaches the store when the lanes are measured under it, as the ViewModel passes it on; the
        // rows follow when the store closes a lane for it.
        onLanesMeasured = { layout, _ ->
            val before = store.states.value.lanes
            store.takeOneLane(layout.oneLaneAtATime)
            if (store.states.value.lanes != before) showLanes()
        },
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

    /** The lane opens and closes in the store and a point is selected in the state, as the controller's commands do. */
    private val automation = AutomationCallbacks.None.copy(
        onOpenLane = { owner ->
            calls += "open"
            setLane(owner, open = true)
        },
        onCloseLane = { owner ->
            calls += "close"
            setLane(owner, open = false)
        },
        onSelect = { target, first, count -> setSelection(PointSelection(target, first, count)) },
        onClearSelection = { setSelection(null) },
        onArm = { _, armed -> calls += "arm($armed)" },
    )

    /** [owner]'s lane opened or closed in the store, and the rows as the store then has them: in a small window another lane closes for it. */
    private fun setLane(owner: RackTarget, open: Boolean) {
        store.update { if (open) it.opened(owner) else it.closed(owner) }
        showLanes()
    }

    /** The rows with the lanes the store holds, as the ViewModel maps them: an open lane keeps what it shows, a new one is on the volume. */
    private fun showLanes() {
        val open = store.states.value.lanes
        screen.value = screen.value.copy(
            tracks = screen.value.tracks.map { track -> track.copy(lane = if (RackTarget.Track(track.id) in open) track.lane ?: laneOf(track) else null) }.toPersistentList(),
        )
    }

    /** The selected points in the lane that shows their setting, and in no other. */
    private fun setSelection(selection: PointSelection?) {
        screen.value = screen.value.copy(
            tracks = screen.value.tracks.map { track -> track.copy(lane = track.lane?.let { lane -> lane.copy(selection = selection?.takeIf { it.target == lane.target }) }) }.toPersistentList(),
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

    /** Other tracks in the screen as it stands, its measured view kept. */
    private fun showTracks(vararg tracks: TrackUi) {
        screen.value = screen.value.copy(tracks = tracks.toList().toPersistentList())
    }

    private fun curveOf(vararg points: Pair<Double, Float>): AutomationCurve =
        AutomationCurve(on = true, points = points.map { (beats, value) -> AutomationPoint(Beats(beats), value) }.toPersistentList())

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

    /**
     * The screen in a window of [size], arranged as `TimelineScreen` arranges it there: the layout from the window's
     * width and height, and the arrangement of a row with a lane from that layout and the height. Where the device's
     * screen is smaller than the window (a phone's upright screen under a window that lies sideways) the host lowers the
     * density until the window fits, so that everything in it is on the screen and takes a touch; the sizes in dp, which
     * the layout's rules count with, stay what they are. [window] and [fonts] change it afterwards.
     */
    private fun ComposeUiTest.setWindow(state: TimelineUiState, size: DpSize, fontScale: Float = 1f) {
        screen.value = state
        window.value = size
        fonts.value = fontScale
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                primary = TembraTheme.colors.primary
                val snackbars = remember { SnackbarHostState() }
                val shown = window.value
                PadsHost(shown, fontScale = fonts.value, onDensity = { densityScale = it }) {
                    // The frame's form decides the layout on the iPhone Duo's end rail only.
                    val layout = TimelineLayout.from(shown.width, shown.height, LayoutMode.BottomBar)
                    Box(Modifier.fillMaxSize().testTag(WINDOW)) {
                        TimelineScreenContent(
                            state = screen.value,
                            callbacks = callbacks,
                            telemetry = ScriptedTransportTelemetry.stopped(0.0),
                            layout = layout,
                            snackbarHostState = snackbars,
                            automation = automation,
                            laneLayout = layout.laneLayout(shown.height),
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

    private fun ComposeUiTest.bounds(tag: String): DpRect = onNodeWithTag(tag).getUnclippedBoundsInRoot()

    /** Whether a node tagged [tag] is composed, with a node of its own or merged into another's. */
    private fun ComposeUiTest.shows(tag: String): Boolean = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.top(tag: String): Dp = onNodeWithTag(tag).getUnclippedBoundsInRoot().top

    private fun ComposeUiTest.bottom(tag: String): Dp = onNodeWithTag(tag).getUnclippedBoundsInRoot().bottom

    /** The height of the row [index]: from its header's top to the next row's. */
    private fun ComposeUiTest.rowHeight(index: Int): Dp = top(TimelineTestTags.header(index + 1)) - top(TimelineTestTags.header(index))

    /**
     * The height of the first row, from the list's top to the second row's header: for a row that shows no header of
     * its own, as in a short window, where the lane's strip stands in its place.
     */
    private fun ComposeUiTest.firstRowHeight(): Dp = top(TimelineTestTags.header(1)) - top(TimelineTestTags.TRACK_LIST)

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

    /**
     * A tap in the open lane of row [row], where [beats] lies and [travel] of the way up the setting's travel, which
     * stands 12 dp inside the lane's top and its foot.
     */
    private fun ComposeUiTest.tapLane(row: Int, beats: Double, travel: Float) {
        onNodeWithTag(AutomationTestTags.lane(row)).performTouchInput {
            val inset = LANE_INSET.value * densityScale
            val foot = height - inset
            click(Offset(xOf(beats).value * densityScale, foot - travel * (foot - inset)))
        }
        settle()
    }

    /**
     * True when the "…" button of row [index] is drawn with the dot of FR-007: the middle of the mark's place in the
     * button's top end corner is the theme's primary. The dot is drawing alone and says nothing to a screen reader, so
     * it is read from the pixels, as the marks on the controls are (`LiveControlTest`).
     */
    private fun ComposeUiTest.dotOn(index: Int): Boolean {
        val pixels = onNodeWithTag(TimelineTestTags.trackMenu(index)).captureToImage().toPixelMap()
        val fromEdge = (AutomationMarkDefaults.Inset + AutomationMarkDefaults.Size / 2).value * densityScale
        val seen = pixels[(pixels.width - fromEdge).roundToInt().coerceIn(0, pixels.width - 1), fromEdge.roundToInt().coerceIn(0, pixels.height - 1)]
        return distance(seen, primary) < DOT_TOLERANCE
    }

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

    // --- One lane at a time (FR-005, FR-054) ---------------------------------------------------------------------------

    /** Spec FR-005: in a window narrower than 600 dp one lane is open at a time. The lanes are opened as a user opens them, from the tracks' menus. */
    @Test
    fun inAPhonesWindowOpeningASecondTracksLaneClosesTheFirst() = runComposeUiTest {
        setWindow(state(drums, bass, beat), PHONE)
        chooseAutomation(0)
        onNodeWithTag(AutomationTestTags.lane(0)).assertExists()

        chooseAutomation(1)

        assertEquals(listOf("open", "open"), calls, "the first lane is closed by the window's rule and by no command")
        onNodeWithTag(AutomationTestTags.lane(1)).assertExists()
        onNodeWithTag(AutomationTestTags.lane(0)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.setting(0)).assertDoesNotExist()
        assertDp(CLOSED_ROW, rowHeight(0), "the first row, closed again")
        assertDp(OPEN_ROW, rowHeight(1), "the second row with its lane")
        // The first track's clips are in reach again, as they are in a row that was closed by hand.
        onNodeWithTag(TimelineTestTags.clip(0)).assertExists().performClick()
        assertEquals("select(c1)", calls.last())
    }

    /** Spec FR-005: in a window at least 600 dp wide and 480 dp tall any number of lanes may be open. */
    @Test
    fun inAWindowWithTheRoomBothLanesStayOpen() = runComposeUiTest {
        setWindow(state(drums, bass, beat), ROOMY)
        chooseAutomation(0)

        chooseAutomation(1)

        assertEquals(listOf("open", "open"), calls)
        onNodeWithTag(AutomationTestTags.lane(0)).assertExists()
        onNodeWithTag(AutomationTestTags.lane(1)).assertExists()
        assertDp(OPEN_ROW, rowHeight(0), "the first row keeps its lane")
        assertDp(OPEN_ROW, bottom(AutomationTestTags.lane(1)) - top(TimelineTestTags.header(1)), "and the second has its own")
    }

    /** Spec FR-005, FR-054: when a window becomes too small for the lanes that are open, the one opened last stays open and the others close. */
    @Test
    fun whenTheWindowBecomesSmallTheLaneOpenedLastStaysOpen() = runComposeUiTest {
        setWindow(state(drums, bass, beat), ROOMY)
        chooseAutomation(1)
        chooseAutomation(0)
        onNodeWithTag(AutomationTestTags.lane(1)).assertExists()

        window.value = PHONE
        settle()

        assertEquals(listOf("open", "open"), calls, "the window closed a lane, no command did")
        onNodeWithTag(AutomationTestTags.lane(0)).assertExists()
        onNodeWithTag(AutomationTestTags.lane(1)).assertDoesNotExist()
        assertDp(OPEN_ROW, rowHeight(0), "the lane opened last keeps its row")
        assertDp(CLOSED_ROW, rowHeight(1), "the other row is closed")
    }

    // --- The point bar in the strip (§2) -------------------------------------------------------------------------------

    /** contracts/automation-ui.md §2: while points are selected the point bar takes the place of everything after the setting button. */
    @Test
    fun whileAPointIsSelectedThePointBarStandsInTheControlsPlace() = runComposeUiTest {
        val lane = laneOf(drums).copy(curve = curveOf(POINT_BEAT to QUIET_DB), on = true)
        setWindow(state(drums.copy(automationCount = 1, lane = lane), bass), PHONE)
        val bar = listOf(AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_RAISE, AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE)
        val controls = listOf(AutomationTestTags.switch(0), AutomationTestTags.record(0), AutomationTestTags.close(0))
        for (tag in bar) onNodeWithTag(tag).assertDoesNotExist()
        for (tag in controls) onNodeWithTag(tag).assertExists()

        // A tap on the curve's one point selects it.
        tapLane(0, POINT_BEAT, VolumeScale.travelOf(QUIET_DB))

        assertEquals(PointSelection(lane.target, 0), screen.value.tracks[0].lane?.selection, "the tap selected the point")
        onNodeWithTag(AutomationTestTags.setting(0)).assertExists()
        for (tag in bar) onNodeWithTag(tag).assertExists()
        for (tag in controls) onNodeWithTag(tag).assertDoesNotExist()
        assertDp(OPEN_ROW, rowHeight(0), "the row is as tall with the bar as with the controls")

        // A tap away from the line and its point clears the selection: the controls are back.
        tapLane(0, AWAY_BEAT, NEAR_THE_TOP)

        assertNull(screen.value.tracks[0].lane?.selection, "the tap cleared the selection")
        for (tag in bar) onNodeWithTag(tag).assertDoesNotExist()
        for (tag in controls) onNodeWithTag(tag).assertExists()
    }

    // --- A phone held sideways (FR-053) --------------------------------------------------------------------------------

    /**
     * Spec FR-053, contracts/automation-ui.md §2: in a window shorter than 480 dp the lane's strip takes the place of the
     * track's header strip and leads with the track's name, over a lane of 112 dp, so that the ruler, the strip, the
     * lane and the transport bar are in view together; every control of the strip keeps its 44 dp.
     */
    @Test
    fun heldSidewaysTheLanesStripStandsInTheTracksPlaceWithEverythingInView() = runComposeUiTest {
        setWindow(state(drums.copy(lane = laneOf(drums)), bass, beat), SIDEWAYS)

        val row = RowGeometry.height(RowKind.TrackWithLane, LaneLayout.Short).dp
        assertEquals(48.dp + 112.dp, row)
        assertDp(row, firstRowHeight(), "the row with its lane, 48 + 112 dp")
        val lane = bounds(AutomationTestTags.lane(0))
        assertDp(112.dp, lane.bottom - lane.top, "the lane")
        assertDp(top(TimelineTestTags.TRACK_LIST) + 48.dp, lane.top, "the lane's strip alone lies above the lane")
        // The track's own strip is not shown; the lane's stands there, the track's name before the setting's. The next row keeps its header.
        onNodeWithTag(TimelineTestTags.header(0)).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.header(1)).assertExists()
        // The name is the text under the strip's tag for it, on the text itself or on what holds it.
        val tagged = hasTestTag(AutomationTestTags.track(0))
        val name = onNode(hasText("Drums") and (tagged or hasAnyAncestor(tagged)), useUnmergedTree = true).getUnclippedBoundsInRoot()
        val controls = listOf(AutomationTestTags.setting(0), AutomationTestTags.switch(0), AutomationTestTags.record(0), AutomationTestTags.close(0)).map { it to bounds(it) }
        val frame = bounds(WINDOW)
        assertTrue(name.left >= frame.left - EDGE && name.right <= controls.first().second.left + EDGE, "the track's name ($name) stands before the setting's (${controls.first().second})")
        assertTrue(name.right - name.left > 8.dp, "the track's name has no size in a strip that has room for it ($name)")
        // The ruler, the strip, the lane and the transport bar, one under the other inside the window.
        val ruler = bounds(TimelineTestTags.RULER)
        val bar = bounds(ROOT_TAG)
        assertTrue(ruler.top >= frame.top - EDGE && ruler.bottom <= top(TimelineTestTags.TRACK_LIST) + EDGE, "the ruler ($ruler) above the rows, in a window from ${frame.top}")
        assertTrue(lane.bottom <= bar.top + EDGE, "the lane ($lane) ends above the transport bar ($bar)")
        assertTrue(bar.bottom <= frame.bottom + EDGE, "the transport bar ($bar) is in the window ($frame)")
        // Every control keeps its 44 dp, in the strip and in the window, each beside the last.
        for ((tag, at) in controls) {
            assertTrue(at.right - at.left >= TARGET - HALF && at.bottom - at.top >= TARGET - HALF, "$tag is ${at.right - at.left} × ${at.bottom - at.top}")
            assertTrue(at.top >= ruler.bottom - EDGE && at.bottom <= lane.top + EDGE, "$tag ($at) leaves the strip between the ruler (${ruler.bottom}) and the lane (${lane.top})")
            assertTrue(at.left >= frame.left - EDGE && at.right <= frame.right + EDGE, "$tag ($at) leaves the window ($frame)")
        }
        for ((before, after) in controls.zipWithNext()) {
            assertTrue(before.second.right <= after.second.left + EDGE, "${before.first} (${before.second}) runs under ${after.first} (${after.second})")
        }
    }

    /**
     * The two strips change places within the row's one transition (spec FR-057): from the first frame of the opening
     * the lane's strip stands at the row's top and the track's does not, the lane's stays for as long as the row closes
     * over it, and no frame has both or neither.
     */
    @Test
    fun heldSidewaysOneStripStandsAtTheRowsTopInEveryFrameOfTheTransition() = runComposeUiTest {
        setWindow(state(drums, bass, beat), SIDEWAYS)
        val owner = RackTarget.Track(drumsId)
        val closed = RowGeometry.height(RowKind.Track, LaneLayout.Short).dp
        val open = RowGeometry.height(RowKind.TrackWithLane, LaneLayout.Short).dp
        assertDp(closed, firstRowHeight(), "the closed row")
        assertTrue(shows(TimelineTestTags.header(0)) && !shows(AutomationTestTags.track(0)), "a closed row has the track's own strip")

        // Every frame until the row has its height, the last one included, in which the strips could change places.
        setLane(owner, open = true)
        var frame = 0
        do {
            mainClock.advanceTimeByFrame()
            frame += 1
            assertTrue(shows(AutomationTestTags.track(0)) && !shows(TimelineTestTags.header(0)), "frame $frame of the opening: the lane's strip alone stands at the row's top")
            val height = firstRowHeight()
            assertTrue(height >= closed - EDGE && height <= open + EDGE, "frame $frame of the opening: the row is $height tall")
        } while (height < open - EDGE && frame < MOST_FRAMES)
        assertTrue(frame < MOST_FRAMES, "the row had not opened after $MOST_FRAMES frames")
        settle()
        assertDp(open, firstRowHeight(), "the row with its lane")

        setLane(owner, open = false)
        frame = 0
        do {
            mainClock.advanceTimeByFrame()
            frame += 1
            val lanes = shows(AutomationTestTags.track(0))
            val tracks = shows(TimelineTestTags.header(0))
            assertTrue(lanes != tracks, "frame $frame of the closing: ${if (lanes) "both strips stand" else "no strip stands"} at the row's top")
            val closing = firstRowHeight() > closed + EDGE
            if (closing) assertTrue(lanes, "frame $frame of the closing: the lane's strip stays until the row has closed over it")
        } while (closing && frame < MOST_FRAMES)
        assertTrue(frame < MOST_FRAMES, "the row had not closed after $MOST_FRAMES frames")
        settle()
        assertDp(closed, firstRowHeight(), "the row closed again")
        assertTrue(shows(TimelineTestTags.header(0)) && !shows(AutomationTestTags.track(0)), "the closed row has the track's own strip again")
    }

    /** Spec FR-005: a window shorter than 480 dp takes one lane at a time, whatever its width. */
    @Test
    fun heldSidewaysOpeningASecondTracksLaneClosesTheFirst() = runComposeUiTest {
        setWindow(state(drums, bass, beat), SIDEWAYS)
        // The second track's first: its header is in view above the transport bar only while the first row is closed.
        chooseAutomation(1)
        onNodeWithTag(AutomationTestTags.lane(1)).assertExists()
        onNodeWithTag(TimelineTestTags.header(1)).assertDoesNotExist()

        chooseAutomation(0)

        assertEquals(listOf("open", "open"), calls)
        onNodeWithTag(AutomationTestTags.lane(0)).assertExists()
        onNodeWithTag(AutomationTestTags.lane(1)).assertDoesNotExist()
        assertDp(RowGeometry.height(RowKind.TrackWithLane, LaneLayout.Short).dp, firstRowHeight(), "the row with the lane opened last")
        // The other row has its own strip again.
        onNodeWithTag(TimelineTestTags.header(1)).assertExists()
        assertFalse(shows(AutomationTestTags.track(1)), "the closed row still leads with the lane's strip")
    }

    // --- The dot on the "…" button (FR-007) ----------------------------------------------------------------------------

    /**
     * Spec FR-007: a track with curves carries a dot on its "…" button while its lane is closed, in the header's strip
     * and in the header column alike, and its menu's entry counts the curves. The dot is drawn inside the button: the
     * button and what stands beside it lie where they lie without it.
     */
    @Test
    fun aTrackWithCurvesCarriesADotOnItsMenuButtonWhileItsLaneIsClosed() = runComposeUiTest {
        val automated = drums.copy(automationCount = 2)
        setWindow(state(automated, bass), PHONE)
        val parts = listOf(TimelineTestTags.header(0), TimelineTestTags.mute(0), TimelineTestTags.solo(0), TimelineTestTags.arm(0), TimelineTestTags.trackMenu(0))
        for (size in listOf(PHONE, DESK)) {
            window.value = size
            showTracks(automated, bass)
            settle()
            assertTrue(dotOn(0), "$size: a track with two curves and a closed lane carries no dot")
            assertFalse(dotOn(1), "$size: a track without curves carries a dot")
            val marked = parts.map { bounds(it).edges() }

            // With the lane open the automation is on show: the dot has nothing to point at.
            showTracks(automated.copy(lane = laneOf(drums)), bass)
            settle()
            assertFalse(dotOn(0), "$size: the dot stays while the track's lane is open")

            // Without curves: no dot, and nothing of the header has moved or changed its size for it.
            showTracks(drums, bass)
            settle()
            assertFalse(dotOn(0), "$size: a track without curves carries a dot")
            assertEquals(marked, parts.map { bounds(it).edges() }, "$size: the dot moved or resized the button or its neighbours")
        }

        // The menu says what the dot stands for, and is the way to the lane and back.
        showTracks(automated, bass)
        settle()
        openMenu(0)
        onNodeWithTag(AutomationTestTags.TRACK_MENU_ENTRY).assertTextEquals("Automation · 2").performClick()
        settle()
        onNodeWithTag(AutomationTestTags.lane(0)).assertExists()
        openMenu(0)
        onNodeWithTag(AutomationTestTags.TRACK_MENU_ENTRY).assertTextEquals("Hide automation").performClick()
        settle()
        onNodeWithTag(AutomationTestTags.lane(0)).assertDoesNotExist()
        openMenu(1)
        onNodeWithTag(AutomationTestTags.TRACK_MENU_ENTRY).assertTextEquals("Automation")
    }

    // --- The font (FR-053) ---------------------------------------------------------------------------------------------

    /** Spec FR-053: a lane does not grow taller with the font. In each arrangement the row with its lane and the lane are as tall at twice the font size. */
    @Test
    fun aRowWithItsLaneIsNoTallerAtTwiceTheFontSize() = runComposeUiTest {
        setWindow(state(drums.copy(lane = laneOf(drums)), bass, beat), PHONE)
        // The lane's foot is the row's in every arrangement, and it is measured where a larger font leaves the next row no room in the window.
        fun rowWithLane(): Dp = bottom(AutomationTestTags.lane(0)) - top(TimelineTestTags.TRACK_LIST)
        fun laneAlone(): Dp = bottom(AutomationTestTags.lane(0)) - top(AutomationTestTags.lane(0))
        for ((size, arrangement) in listOf(PHONE to LaneLayout.Strip, SIDEWAYS to LaneLayout.Short, DESK to LaneLayout.Column)) {
            val row = RowGeometry.height(RowKind.TrackWithLane, arrangement).dp
            val lane = RowGeometry.laneHeight(arrangement).dp
            window.value = size
            fonts.value = 1f
            settle()
            assertDp(row, rowWithLane(), "$arrangement: the row with its lane")
            assertDp(lane, laneAlone(), "$arrangement: the lane")

            fonts.value = 2f
            settle()
            assertDp(row, rowWithLane(), "$arrangement at twice the font size: the row with its lane")
            assertDp(lane, laneAlone(), "$arrangement at twice the font size: the lane")
        }
    }

    private fun distance(a: Color, b: Color): Float = maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))

    private fun DpRect.edges(): List<Dp> = listOf(left, top, right, bottom)

    private companion object {
        const val WINDOW = "window"

        /** A pass's notice as the session words it: what was written, and on which track. */
        const val RECORDED = "Recorded: Volume, Drums"
        val WINDOW_WIDTH = 411.dp
        val WINDOW_HEIGHT = 891.dp

        /**
         * The windows of the cases that choose their own: a small phone held upright and the same phone held sideways,
         * each taking one lane at a time; a window with the room for any number of lanes under their tracks' strips; and
         * one wide enough for the header column.
         */
        val PHONE = DpSize(360.dp, 740.dp)
        val SIDEWAYS = DpSize(740.dp, 360.dp)
        val ROOMY = DpSize(700.dp, 740.dp)
        val DESK = DpSize(900.dp, 600.dp)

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

        /** A point low in the lane, a fifth of the way up the fader's travel, and where a tap is far from it and from its line. */
        const val POINT_BEAT = 4.0
        const val QUIET_DB = -40f
        const val AWAY_BEAT = 10.0
        const val NEAR_THE_TOP = 0.9f

        /** The setting's travel stands this far inside the lane's top and its foot (`automationLaneInset`). */
        val LANE_INSET = 12.dp

        /** A control's touch area; what a size may be short of it and what an edge may be off by after the rounding to whole pixels. */
        val TARGET = 44.dp
        val HALF = 0.5.dp
        val EDGE = 1.dp

        /** The most frames a row's transition is given before a case says that it did not end. */
        const val MOST_FRAMES = 120

        /** The dot's middle is the theme's primary to within this, in each channel. */
        const val DOT_TOLERANCE = 0.08f
    }
}
