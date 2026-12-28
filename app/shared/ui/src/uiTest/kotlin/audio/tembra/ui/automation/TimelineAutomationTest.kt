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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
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
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.MasterVolumeScale
import audio.tembra.core.automation.PanScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.Beats
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.Pan
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import audio.tembra.core.timeline.LaneLayout
import audio.tembra.core.timeline.RowGeometry
import audio.tembra.core.timeline.RowKind
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.designsystem.KnobDefaults
import audio.tembra.ui.drop.DropZone
import audio.tembra.ui.mixer.MixerAnchors
import audio.tembra.ui.mixer.MixerHeight
import audio.tembra.ui.mixer.MixerTestTags
import audio.tembra.ui.mixer.MixerUi
import audio.tembra.ui.mixer.StripForm
import audio.tembra.ui.mixer.StripUi
import audio.tembra.ui.navigation.LayoutMode
import audio.tembra.ui.pads.PadsHost
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.AutomationTelemetry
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
import audio.tembra.ui.timeline.components.MASTER_ROW_TAG
import audio.tembra.ui.timeline.components.TrackList
import audio.tembra.ui.timeline.components.dropZoneAt
import audio.tembra.ui.timeline.showTimelineMessage
import audio.tembra.ui.transport.ROOT_TAG
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CompletableDeferred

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
 *
 * And of any setting of a row (T088; §5, §6, §9; spec FR-010 to FR-012, FR-038, FR-040, FR-062), over a project the
 * cases hold as the session holds the open one ([setProject]): the rows, their lanes and the lists of their settings
 * are mapped from it as the ViewModel maps them, a setting chosen in a list is the one the store has the lane show,
 * and a tap on a line is the editor's edit. The header's button opens the list and the chosen setting takes the lane,
 * an effect's knob through its effect's own list; a lane opens again on the setting it showed last; the list answers
 * while a take runs; a request to show a setting opens its lane while playback runs on; and the strip's pan knob
 * follows the pan's curve as the project plays.
 *
 * And of the hand that takes a setting over (§5, §10, §11; spec FR-038, FR-041, FR-042, FR-044): the notice of a
 * hand-over with "Turn on" and that of a cleared curve with "Undo", each under its own tag and reported with its own
 * notice, the second taken down when its offer has passed; and while a take runs the lane's switch and a control's
 * "Turn automation off" still answer and "Clear automation" does not.
 *
 * And of the Master row (§2, §9; spec FR-005, FR-006, FR-009, FR-057): the overflow's entry in every window and in a
 * project without tracks, the row it opens after the last track, titled "Master" and with nothing of a track, in the
 * three arrangements; the entry's words while the row is open and afterwards; the row brought into view; its growth
 * from no height and its way back; that it is no track for a clip's drag, a dropped file or the selection; and that
 * a small window counts it as a lane. The entry's command does to the store what the controller's `showMaster` does.
 *
 * And of a wide window and of one that changes (§2, §5; spec FR-005, FR-024, FR-053, FR-054): three lanes open at once
 * beside the pinned headers; a lane's controls in the header column under its track's header, with the point bar
 * under them while a point is selected, and the Master row's likewise; a window that is wide and short, which has the
 * short strip and no column; the open lane scrolling and zooming with the clips; a point's drag under which the
 * window is resized across 600 dp and across 840 dp, folded and turned, which goes on or ends as one step while the
 * lane stays open on its setting with its selection; and the lanes a window closes when it drops under 600 dp. A
 * dragged point stands in the state where its drag puts it, and the view scrolls and zooms there, as the controller
 * and the ViewModel have them.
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

    /** The theme's primary, which the dot on a "…" button and the lit part of a knob's arc are drawn in, and the rest of the arc's track. */
    private var primary = Color.Unspecified
    private var arcTrack = Color.Unspecified

    /** A message the content shows through its host, as the stateful screen does, and what came of each. */
    private val said = mutableStateOf<TimelineMessage?>(null)
    private val results = mutableListOf<SnackbarResult>()

    /** The notices whose action was taken, the settings a switch asked to turn off or on, and those "Clear automation" named, in their order. */
    private val acted = mutableListOf<AutomationNotice>()
    private val switched = mutableListOf<Pair<AutomationTarget, Boolean>>()
    private val cleared = mutableListOf<AutomationTarget>()

    /** The transport's commands the screen gave: playback is left alone while there is none (spec FR-010). */
    private val transportCalls = mutableListOf<String>()

    /** The tracks a tap on a header selected, by their ids: the Master row's title selects none (spec FR-006). */
    private val selected = mutableListOf<String>()

    /** The lanes box's height as the screen measured it, which the mixer sheet's heights come from. */
    private var lanesHeight = 0.dp

    /** What a point's drag asked for, in its order: each move ([MOVE]) and each end of a step ([SETTLE]); and the points of each move. */
    private val order = mutableListOf<String>()
    private val dragged = mutableListOf<List<AutomationPoint>>()

    /** What a gesture asked of the timeline's view: the pixels it scrolled by and the factors it zoomed by. */
    private val scrolled = mutableListOf<Double>()
    private val zoomed = mutableListOf<Double>()

    /** The density a case asks its windows to be shown at ([setWindow]); null for the device's own, lowered where a window does not fit its screen. */
    private var askedDensity: Float? = null

    /** The drums' row, the reverb on its rack, and the settings of the row that the cases choose among. */
    private val drumsRow = RackTarget.Track(drumsId)
    private val reverbId = EffectId("fx1")
    private val drumsVolume = AutomationTarget.TrackVolume(drumsId)
    private val drumsPan = AutomationTarget.TrackPan(drumsId)
    private val reverbMix = AutomationTarget.EffectKnob(drumsRow, reverbId, SettingKey("mix"))
    private val reverbDecay = AutomationTarget.EffectKnob(drumsRow, reverbId, SettingKey("decay"))

    /**
     * A project for the rows [drums] and [bass]: the drums with a reverb, a volume curve that holds 0 dB between its
     * two points, the second past the clip that lies under the lane, and a pan that stands half left without a curve,
     * clear of the centre, where the line of the pan's default lies; the bass as a track is made.
     */
    private val mix: Project = Project.new(ProjectId("p1"), "Automation")
        .copy(
            tracks = persistentListOf(
                Track.new(drumsId, "Drums", 0).copy(pan = Pan(HALF_LEFT), effects = EffectRack(chain = persistentListOf(Effect(reverbId, settings = ReverbSettings())))),
                Track.new(bassId, "Bass", 2),
            ),
        )
        .withAutomation(drumsVolume, curveOf(CURVE_FROM to LOUD_DB, CURVE_TO to LOUD_DB))

    /** The open project, held as the session holds it: an edit replaces it. Null in the cases whose rows are made by hand. */
    private var document: Project? = null

    /** The settings a tap on a lane's line added a point to, in their order. */
    private val addedTo = mutableListOf<AutomationTarget>()

    /** Where the script of a case that plays a curve has the listener, in beats; the case moves it between frames. */
    private var heard = 0.0
    private val scripted = ScriptedTransportTelemetry {
        TransportSnapshot().apply {
            playing = true
            positionBeats = heard
            audiblePositionSeconds = heard / BEATS_PER_SECOND
            sampleRate = 48000
        }
    }
    private val snapshot = TransportSnapshot()

    /** The curves' values at the place the script has the listener at a frame, as the session hands them to the controls. */
    private val curveValues = AutomationTelemetry(project = { document }) { frameNanos ->
        scripted.read(frameNanos, snapshot)
        snapshot.positionBeats
    }

    private val callbacks = TimelineCallbacks.None.copy(
        onViewportMeasured = { width, density, leadIn -> screen.value = screen.value.copy(viewport = screen.value.viewport.remeasured(width, density, leadIn)) },
        // The view scrolls and zooms as the ViewModel has it, and what a gesture asked for is counted.
        onScrollBy = { px ->
            scrolled += px
            screen.value = screen.value.copy(viewport = screen.value.viewport.scrollBy(px))
        },
        onZoomAround = { centreX, factor ->
            zoomed += factor
            screen.value = screen.value.copy(viewport = screen.value.viewport.zoomAround(centreX, factor))
        },
        // Counted apart from the rest, as the transport's commands are.
        onSelectTrack = { selected += it.value },
        onSelectClip = { _, clip -> calls += "select(${clip.value})" },
        onClipDragStart = { moves += "lift(${it.value})" },
        onClipDrag = { id, _, tracks -> moves += "drag(${id.value},$tracks)" },
        onClipDragEnd = { moves += "end" },
        onClipDragCancel = { moves += "cancel" },
        // The window's layout reaches the store when the lanes are measured under it, as the ViewModel passes it on; the
        // rows follow when the store closes a lane for it. The box's height is kept for the mixer sheet's heights.
        onLanesMeasured = { layout, height ->
            lanesHeight = height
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
        // The transport's commands are counted apart from the rest: a case that leaves playback alone finds none.
        onPlayPause = { transportCalls += "playPause" },
        onSkipToStart = { transportCalls += "skipToStart" },
        onStepBar = { transportCalls += "stepBar" },
        onSeek = { transportCalls += "seek" },
        onScrubStart = { transportCalls += "scrub" },
    )

    /**
     * The lane opens and closes in the store and a point is selected in the state, as the controller's commands do.
     * Over an open project ([setProject]) a setting chosen in a lane's list is the one the store has the lane show
     * from then on, and a tap on a line is the editor's edit; Snap and the selection of the new point are the
     * controller's own, and its test's.
     */
    private val automation = AutomationCallbacks.None.copy(
        onOpenLane = { owner ->
            calls += "open"
            setLane(owner, open = true)
        },
        onCloseLane = { owner ->
            calls += "close"
            setLane(owner, open = false)
        },
        // The overflow's entry: the master's lane opens, or closes when it is open, as the controller's `showMaster` has it.
        onShowMaster = {
            calls += "master"
            setLane(RackTarget.Master, open = RackTarget.Master !in store.states.value.lanes)
        },
        onChooseSetting = { owner, target ->
            calls += "choose"
            store.update { it.showing(owner, target) }
            showLanes()
        },
        onAddPoint = { target, beats -> addPoint(target, beats) },
        onSelect = { target, first, count -> setSelection(PointSelection(target, first, count)) },
        onClearSelection = { setSelection(null) },
        // A dragged point stands where its drag puts it, and the drag's moves and the end of its step are counted in
        // their order; what holds a point by its neighbours and by Snap is the controller's own, and its test's.
        onMovePoints = { target, first, points ->
            order += MOVE
            dragged += points
            movePoints(target, first, points)
        },
        onSettle = { order += SETTLE },
        onArm = { _, armed -> calls += "arm($armed)" },
        onSetOn = { target, on -> switched += target to on },
        onClear = { cleared += it },
        onNoticeAction = { acted += it },
    )

    /** [owner]'s lane opened or closed in the store, and the rows as the store then has them: in a small window another lane closes for it. */
    private fun setLane(owner: RackTarget, open: Boolean) {
        store.update { if (open) it.opened(owner) else it.closed(owner) }
        showLanes()
    }

    /**
     * The rows with the lanes the store holds, as the ViewModel maps them: from the open project where a case has one
     * ([over]); among rows that are made by hand an open lane keeps what it shows, and a new one is on the volume, the
     * Master row's on the master volume.
     */
    private fun showLanes() {
        val project = document
        if (project != null) {
            screen.value = screen.value.over(project)
            return
        }
        val open = store.states.value.lanes
        screen.value = screen.value.copy(
            tracks = screen.value.tracks.map { track -> track.copy(lane = if (RackTarget.Track(track.id) in open) track.lane ?: laneOf(track) else null) }.toPersistentList(),
            masterLane = if (RackTarget.Master in open) screen.value.masterLane ?: masterLane() else null,
        )
    }

    /**
     * This state with its rows and the mixer's strips as the ViewModel maps them from [project] and the store
     * (`AutomationUiMapper`, `StripUi.forProject`): each open lane on the setting the store has it show, with the list
     * of its row's settings; the values on show; and the number of a row's curves. The Master row's lane and the number
     * of the master's curves are mapped as a track's are. A take that runs locks the lanes (spec FR-038). The clips and
     * the rest of the screen stay as they stand.
     */
    private fun TimelineUiState.over(project: Project): TimelineUiState {
        val view = store.state(project)
        return copy(
            tracks = tracks.map { row ->
                val track = project.tracks.firstOrNull { it.id == row.id } ?: return@map row
                val owner = RackTarget.Track(track.id)
                row.copy(
                    gainDb = AutomationUiMapper.shown(project, AutomationTarget.TrackVolume(track.id), positionBeats)?.let { GainDb.clamped(it) } ?: track.gainDb,
                    pan = AutomationUiMapper.shown(project, AutomationTarget.TrackPan(track.id), positionBeats)?.let { Pan(it.roundToInt()) } ?: track.pan,
                    effectCount = track.effects.chain.size,
                    automationCount = AutomationUiMapper.count(project, owner),
                    lane = AutomationUiMapper.lane(project, view, owner, positionBeats, locked = takeRunning),
                    volume = AutomationUiMapper.control(project, view, AutomationTarget.TrackVolume(track.id)),
                )
            }.toPersistentList(),
            mixer = mixer.copy(strips = StripUi.forProject(project, armedTrack = null, automation = view, position = positionBeats)),
            masterLane = AutomationUiMapper.lane(project, view, RackTarget.Master, positionBeats, locked = takeRunning),
            masterAutomationCount = AutomationUiMapper.count(project, RackTarget.Master),
        )
    }

    /** A point at [beats] on the line of [target] in the open project, as the editor adds it (spec FR-019), and the rows as they then are. */
    private fun addPoint(target: AutomationTarget, beats: Beats) {
        val project = document ?: return
        val edited = ProjectEditor.apply(project, AddAutomationPoint(target, beats)) as? EditResult.Applied ?: return
        addedTo += target
        document = edited.project
        showLanes()
    }

    /**
     * What the ViewModel does with the request that waits in the store once the Timeline is in front
     * (`TimelineViewModel.showAutomation`; spec FR-010): the row's lane open on the setting, the request taken down
     * and the row to bring into view. Nothing of it is a command to the transport.
     */
    private fun showRequested() {
        val project = document ?: return
        val request = store.state(project).request ?: return
        val owner = request.target.owner
        store.update { it.opened(owner).showing(owner, request.target).copy(request = null) }
        screen.value = screen.value.over(project).copy(revealRow = owner)
    }

    /** The selected points in the lane that shows their setting, and in no other. */
    private fun setSelection(selection: PointSelection?) {
        screen.value = screen.value.copy(
            tracks = screen.value.tracks.map { track -> track.copy(lane = track.lane?.let { lane -> lane.copy(selection = selection?.takeIf { it.target == lane.target }) }) }.toPersistentList(),
        )
    }

    /** The points from [first] on of the line of [target] replaced by [points], in the lane that shows the setting, among rows that are made by hand. */
    private fun movePoints(target: AutomationTarget, first: Int, points: List<AutomationPoint>) {
        fun moved(lane: LaneUi): LaneUi {
            val line = lane.curve
            if (lane.target != target || line == null) return lane
            return lane.copy(curve = line.copy(points = line.points.mapIndexed { index, point -> points.getOrNull(index - first) ?: point }.toPersistentList()))
        }
        screen.value = screen.value.copy(
            tracks = screen.value.tracks.map { track -> track.copy(lane = track.lane?.let { moved(it) }) }.toPersistentList(),
            masterLane = screen.value.masterLane?.let { moved(it) },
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

    /** The Master row's lane on the master volume, which has no curve yet and stands at feature 009's default. */
    private fun masterLane() = LaneUi(
        owner = RackTarget.Master,
        target = AutomationTarget.MasterVolume,
        title = AutomationCopy.masterVolume,
        ownerName = MASTER,
        curve = null,
        scale = MasterVolumeScale,
        plain = MasterVolumeScale.default,
        on = false,
    )

    /** The drums' lane on the pan, whose one point stands half left and is selected. */
    private fun panLane(): LaneUi = laneOf(drums).copy(
        target = drumsPan,
        title = AutomationCopy.pan,
        curve = curveOf(DRAG_BEAT to HALF_LEFT.toFloat()),
        scale = PanScale,
        on = true,
        selection = PointSelection(drumsPan, 0),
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

    /**
     * The screen in a phone's window; the clock is the test's, since a playing project never comes to rest. [transport]
     * is a script of the case's own for the playhead, and [values] what the controls of the settings that follow a
     * curve read while the project plays.
     */
    private fun ComposeUiTest.setScreen(
        state: TimelineUiState,
        reduceMotion: Boolean = false,
        transport: ScriptedTransportTelemetry? = null,
        values: AutomationTelemetry? = null,
    ) {
        screen.value = state
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                densityScale = LocalDensity.current.density
                primary = TembraTheme.colors.primary
                arcTrack = TembraTheme.colors.outlineVariant
                val motion = if (reduceMotion) TembraTheme.motion.copy(reduceMotion = true) else TembraTheme.motion
                val snackbars = remember { SnackbarHostState() }
                LaunchedEffect(said.value) {
                    val message = said.value ?: return@LaunchedEffect
                    val result = snackbars.showTimelineMessage(message)
                    results += result
                    // A notice's action is handed on with the notice, as the stateful screen has the ViewModel do.
                    if (result == SnackbarResult.ActionPerformed && message is TimelineMessage.Automation) automation.onNoticeAction(message.notice)
                }
                CompositionLocalProvider(LocalTembraMotion provides motion) {
                    Box(Modifier.requiredSize(WINDOW_WIDTH, WINDOW_HEIGHT).testTag(WINDOW)) {
                        TimelineScreenContent(
                            state = screen.value,
                            callbacks = callbacks,
                            telemetry = transport ?: if (state.isPlaying) telemetry else ScriptedTransportTelemetry.stopped(0.0),
                            layout = TimelineLayout.Compact,
                            snackbarHostState = snackbars,
                            automation = automation,
                            values = values,
                        )
                    }
                }
            }
        }
        settle()
    }

    /**
     * The screen over [project] as the open one: the rows and the strips of [shown] are mapped from it as the
     * ViewModel maps them ([over]), and with [lane] the drums' lane is open in the store, as a user left it. From then
     * on the callbacks keep the rows to the project and the store.
     */
    private fun ComposeUiTest.setProject(
        project: Project,
        shown: TimelineUiState = state(drums, bass),
        lane: Boolean = true,
        transport: ScriptedTransportTelemetry? = null,
        values: AutomationTelemetry? = null,
    ) {
        document = project
        // The store holds a project from the first time it is read for it: a lane opened before that is another project's.
        store.state(project)
        if (lane) store.update { it.opened(drumsRow) }
        setScreen(shown.over(project), transport = transport, values = values)
    }

    /**
     * The mixer sheet at its full height over the lanes, as the ViewModel holds it open: its heights from the lanes
     * box, and a strip for each track of [project], whose pan knob is on show at that height. While a take runs the
     * strips are locked, as the ViewModel maps them (feature 010, spec FR-018; spec FR-038).
     */
    private fun ComposeUiTest.openMixer(project: Project) {
        assertTrue(lanesHeight > 0.dp, "the lanes box was not measured")
        val anchors = MixerAnchors.of(TimelineLayout.Compact, lanesHeight)
        val sheet = MixerUi(
            open = true,
            height = MixerHeight.Full,
            form = StripForm.of(MixerHeight.Full, anchors.full.value),
            anchors = anchors,
            canReorder = !screen.value.takeRunning,
        )
        screen.value = screen.value.copy(mixer = sheet).over(project)
        settle()
    }

    /**
     * The mixer sheet at its half height over the lanes' foot, as "Show automation" leaves it (spec FR-010), in a
     * window where the lanes above it have the room of a row with its lane open.
     */
    private fun ComposeUiTest.openMixerAtHalfHeight() {
        assertTrue(lanesHeight > 0.dp, "the lanes box was not measured")
        val anchors = MixerAnchors.of(TimelineLayout.Compact, lanesHeight)
        assertTrue(lanesHeight - anchors.half >= OPEN_ROW, "the window has no room for an open row above the sheet: ${lanesHeight - anchors.half}")
        screen.value = screen.value.copy(
            mixer = MixerUi(open = true, height = MixerHeight.Half, form = StripForm.of(MixerHeight.Half, anchors.half.value), anchors = anchors),
        )
        settle()
    }

    /**
     * The screen in a window of [size], arranged as `TimelineScreen` arranges it there: the layout from the window's
     * width and height, and the arrangement of a row with a lane from that layout and the height. Where the device's
     * screen is smaller than the window (a phone's upright screen under a window that lies sideways) the host lowers the
     * density until the window fits, so that everything in it is on the screen and takes a touch; the sizes in dp, which
     * the layout's rules count with, stay what they are. [window] and [fonts] change it afterwards. A case that has
     * asked for a density ([askedDensity]) has every window that fits at it shown at it, so that a change of window
     * is no change of density.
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
                PadsHost(shown, fontScale = fonts.value, density = askedDensity, onDensity = { densityScale = it }) {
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

    /** A dp, or [pixels] of the window's pixels where that is more: in a window whose density is under 1 a pixel is more than a dp. */
    private fun slack(pixels: Int = 1): Dp = maxOf(1f, pixels / densityScale).dp

    /**
     * As [assertDp], in a window of any density and for a place that is the sum of parts rounded to whole pixels each:
     * off by no more than [slack] of [pixels].
     */
    private fun assertNear(expected: Dp, actual: Dp, what: String, pixels: Int = 1) {
        val most = slack(pixels)
        assertTrue(abs((expected - actual).value) <= most.value, "$what: expected $expected, was $actual, to within $most")
    }

    private fun ComposeUiTest.openMenu(index: Int) {
        onNodeWithTag(TimelineTestTags.trackMenu(index)).performClick()
        settle()
    }

    private fun ComposeUiTest.chooseAutomation(index: Int) {
        openMenu(index)
        onNodeWithTag(AutomationTestTags.TRACK_MENU_ENTRY).performClick()
        settle()
    }

    /** The toolbar's overflow, opened from its button. */
    private fun ComposeUiTest.openOverflow() {
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        settle()
    }

    /**
     * The entry for the master's lane, chosen in the open overflow by its action, as the toolbar's own test chooses a
     * row: a short window's menu scrolls, and the row need not lie in what it shows. The menu has left before the case
     * goes on, so that the entry read next is the next menu's.
     */
    private fun ComposeUiTest.chooseOverflowEntry() {
        onNodeWithTag(AutomationTestTags.OVERFLOW_MASTER).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertTheListHasGone(AutomationTestTags.OVERFLOW_MASTER)
    }

    /** "Master automation" or "Hide master automation", chosen as a user chooses it: in the toolbar's overflow. */
    private fun ComposeUiTest.chooseMasterAutomation() {
        openOverflow()
        chooseOverflowEntry()
    }

    /** The Master row's title: the one text "Master" in the row, in its header or, held sideways, at the head of the lane's strip. */
    private fun ComposeUiTest.masterTitle() = onNode(hasText(MASTER) and hasAnyAncestor(hasTestTag(MASTER_ROW_TAG)), useUnmergedTree = true)

    /** The Master row's height as the list has laid it out: what the row has grown to, whatever its content measures. */
    private fun ComposeUiTest.masterRowHeight(): Dp = bounds(MASTER_ROW_TAG).let { it.bottom - it.top }

    /** That the Master row lies whole inside the list, where the window shows it. */
    private fun ComposeUiTest.assertTheMasterRowIsInView() {
        val row = bounds(MASTER_ROW_TAG)
        val list = bounds(TimelineTestTags.TRACK_LIST)
        assertTrue(row.top >= list.top - EDGE && row.bottom <= list.bottom + EDGE, "the Master row ($row) is not whole in the list ($list)")
    }

    /**
     * The list of the lane in row [row], opened from its header's button, and the rows tagged [path] pressed one after
     * the other: a setting, or an effect and then one of its settings in the list that takes the first one's place.
     */
    private fun ComposeUiTest.chooseSetting(row: Int, vararg path: String) {
        onNodeWithTag(AutomationTestTags.setting(row)).performClick()
        settle()
        for (entry in path) {
            onNodeWithTag(entry).performClick()
            settle()
        }
    }

    /**
     * The list has closed and the row tagged [row] has left with it. A menu leaves by its own short transition, which
     * the clock this file holds still takes frame by frame.
     */
    private fun ComposeUiTest.assertTheListHasGone(row: String) {
        var frames = 0
        while (shows(row) && frames < MOST_FRAMES) {
            mainClock.advanceTimeByFrame()
            frames++
        }
        waitForIdle()
        assertFalse(shows(row), "the list's row $row is still on show $frames frames after a setting was chosen")
    }

    /**
     * The notice whose action is tagged [action] has left the snackbar. A snackbar leaves by its own short transition,
     * which the clock this file holds still takes frame by frame.
     */
    private fun ComposeUiTest.assertTheNoticeHasGone(action: String) {
        var frames = 0
        while (shows(action) && frames < MOST_FRAMES) {
            mainClock.advanceTimeByFrame()
            frames++
        }
        waitForIdle()
        assertFalse(shows(action), "the notice's action $action is still on show $frames frames after it was to leave")
    }

    /** The screen while a take runs on the drums, as the ViewModel has it then. */
    private fun duringATake(): TimelineUiState = state(drums.copy(armed = true), bass).copy(
        takeRunning = true,
        liveTake = LiveTakeUi(trackId = drumsId, clipName = "Take 1", startBeats = Beats(8.0), overview = null, framesCaptured = 96_000, sampleRate = 48_000),
    )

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

    /** A tap in the Master row's lane, where [beats] lies and [travel] of the way up the setting's travel, as [tapLane] taps a track's. */
    private fun ComposeUiTest.tapMasterLane(beats: Double, travel: Float) {
        onNodeWithTag(AutomationTestTags.LANE_MASTER).performTouchInput {
            val inset = LANE_INSET.value * densityScale
            val foot = height - inset
            click(Offset(xOf(beats).value * densityScale, foot - travel * (foot - inset)))
        }
        settle()
    }

    /**
     * A finger comes down on the point at [beats] and [travel] in the open lane of row [row] and takes it toward the
     * lane's start: one move past the touch slop of either platform, which is counted in the screen's own pixels
     * whatever the window's density is, and one more. The finger stays down.
     */
    private fun ComposeUiTest.beginDrag(row: Int, beats: Double, travel: Float) {
        onNodeWithTag(AutomationTestTags.lane(row)).performTouchInput {
            val inset = LANE_INSET.value * densityScale
            val foot = height - inset
            down(Offset(xOf(beats).value * densityScale, foot - travel * (foot - inset)))
            moveBy(Offset(-(viewConfiguration.touchSlop + 2f), 0f))
            moveBy(Offset(-1f, 0f))
        }
        mainClock.advanceTimeByFrame()
        waitForIdle()
    }

    /**
     * Spec FR-054: the drums' lane, open on the pan with its one point selected, in a window of [from]; a finger takes
     * the point along the lane and is still down when the window becomes [to]. Whatever the window does to the row,
     * the lane stays open on the pan with its point selected, the point stands where the finger's last move put it,
     * and the drag is one step: its moves, with those that follow where the drag goes on, then one end of the step,
     * and no move after it. With [beside] the bass's lane is open too, opened before the drums'.
     *
     * Both windows are shown at one density, lower than any device's own, so that the window alone changes. At the
     * device's density a window that does not fit the screen is shown at a lower one, and a change of density lays
     * everything out anew and ends a drag by itself.
     */
    private fun ComposeUiTest.assertTheLaneAndItsDragOutliveTheWindow(from: DpSize, to: DpSize, beside: Boolean = false) {
        askedDensity = ONE_DENSITY
        val bassRow = RackTarget.Track(bassId)
        // The store holds what the screen shows, as the controller leaves it: the lanes in the order they were opened,
        // the drums' on the pan, and the pan's point selected.
        store.update { view -> (if (beside) view.opened(bassRow) else view).opened(drumsRow).showing(drumsRow, drumsPan).copy(selection = PointSelection(drumsPan, 0)) }
        setWindow(state(drums.copy(automationCount = 1, lane = panLane()), if (beside) bass.copy(lane = laneOf(bass)) else bass), from)
        val density = densityScale
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertExists()

        beginDrag(0, DRAG_BEAT, PanScale.travelOf(HALF_LEFT.toFloat()))
        assertTrue(dragged.size >= 2 && SETTLE !in order, "the case's own ground: a drag of the point is under way in $from, was $order")
        val held = checkNotNull(screen.value.tracks[0].lane?.curve).points.single()
        assertTrue(held.beats.value < DRAG_BEAT, "the case's own ground: the drag has taken the point toward the lane's start, to $held")

        window.value = to
        settle()

        assertEquals(density, densityScale, "the case's own ground: $from and $to are shown at one density")
        // The lane is open on its setting with its selection, in the store and on the screen.
        assertTrue(drumsRow in store.states.value.lanes, "the window closed the lane of the drag: ${store.states.value.lanes}")
        assertEquals(drumsPan, store.states.value.settingOf(drumsRow), "the setting the store has the lane show")
        assertEquals(PointSelection(drumsPan, 0), store.states.value.selection, "the selection the store holds after the window changed")
        onNodeWithTag(AutomationTestTags.lane(0)).assertContentDescriptionContains(AutomationCopy.lane("Drums", AutomationCopy.pan, points = 1, on = true, unused = false), substring = true)
        onNodeWithTag(AutomationTestTags.setting(0)).assertContentDescriptionContains(AutomationCopy.pan, substring = true)
        assertEquals(PointSelection(drumsPan, 0), screen.value.tracks[0].lane?.selection, "the selection after the window changed")
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertExists()
        // The window moved no point, and closed the step once at the most.
        assertEquals(held, screen.value.tracks[0].lane?.curve?.points?.single(), "the point's value and its place after the window changed")
        assertTrue(order.count { it == SETTLE } <= 1, "the window closed the drag's step more than once: $order")

        // The finger moves on and lifts. Where the drag went on these are its last move and its end; where the window
        // ended it they are nothing: either way the step was closed once, and no point moved after it.
        onNodeWithTag(WINDOW).performTouchInput {
            moveBy(Offset(-1f, 0f))
            up()
        }
        mainClock.advanceTimeByFrame()
        waitForIdle()
        assertEquals(1, order.count { it == SETTLE }, "the drag is one step, closed once: $order")
        assertEquals(SETTLE, order.last(), "a point moved after its step was closed: $order")
        assertTrue(calls.isEmpty(), "a command opened or closed a lane, or selected a clip: $calls")
    }

    /**
     * The open lane of the first row and the clip of the second stand where the view of now has them: the readout of
     * the lane's selected point over its point at [FAR_BEAT], and the clip from the project's start over its eight
     * beats, both counted from the lanes' common start. The readout is laid out by its point and the clip by its
     * beats, so each says where its row draws the view.
     */
    private fun ComposeUiTest.assertTheLaneAndTheClipsStandByTheView(at: String) {
        val lane = bounds(AutomationTestTags.lane(0))
        val clips = bounds(TimelineTestTags.lane(1))
        assertNear(clips.left, lane.left, "$at: the automation lane and the clips' lane begin at one place")
        val readout = onNodeWithTag(LANE_READOUT).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertNear(xOf(FAR_BEAT), (readout.left + readout.right) / 2 - lane.left, "$at: the middle of the selected point's readout, over its point", pixels = 2)
        val clip = bounds(TimelineTestTags.clip(1))
        assertNear(xOf(0.0), clip.left - clips.left, "$at: the second row's clip, from the project's start", pixels = 2)
        assertNear(xOf(8.0) - xOf(0.0), clip.right - clip.left, "$at: the clip's eight beats", pixels = 2)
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

    /**
     * How much of a stretch of the first row's automation lane is drawn as a line, in the row of pixels at [travel] of
     * the setting's travel: all of it for a curve's line, about half for the dashed line of a setting without a curve,
     * next to none of it where no line lies. The stretch, from [from] to [to] in beats, lies past the clip that is
     * drawn dimmed under the lane. A line is drawing alone, so it is read from the pixels: the curve's colour and the
     * dashed line's are light, and the lane's ground, its grid and a curve's tint are dark.
     */
    private fun ComposeUiTest.lineShare(travel: Float, from: Double = LINE_FROM, to: Double = LINE_TO): Float {
        val map = onNodeWithTag(AutomationTestTags.lane(0)).captureToImage().toPixelMap()
        val inset = LANE_INSET.value * densityScale
        val foot = map.height - inset
        val y = (foot - travel * (foot - inset)).roundToInt().coerceIn(0, map.height - 1)
        val left = (xOf(from).value * densityScale).roundToInt().coerceIn(0, map.width - 1)
        val right = (xOf(to).value * densityScale).roundToInt().coerceIn(left, map.width - 1)
        val light = (left..right).count { x ->
            val seen = map[x, y]
            (seen.red + seen.green + seen.blue) / 3f > LIGHT
        }
        return light.toFloat() / (right - left + 1)
    }

    /** Whether a point is drawn in the first row's automation lane where [beats] and [travel] meet: the middle of its disc, read as a line is. */
    private fun ComposeUiTest.pointDrawn(beats: Double, travel: Float): Boolean = lineShare(travel, from = beats, to = beats) == 1f

    /**
     * Whether the arc of the first strip's pan knob is lit [travel] of the way from full left to full right: a probe on
     * the arc's centre line, as `LiveControlTest` reads a knob. The arc is lit from the centre to the pointer, so at
     * the centre no part of it is.
     */
    private fun ComposeUiTest.panLitAt(travel: Float): Boolean {
        val map = onNodeWithTag(MixerTestTags.pan(0)).captureToImage().toPixelMap()
        val radius = minOf(map.width, map.height) / 2f - KnobDefaults.ArcStroke.value * densityScale
        val angle = (ARC_START + ARC_SWEEP * travel) * PI / 180.0
        val x = (map.width / 2f + radius * cos(angle).toFloat()).roundToInt().coerceIn(0, map.width - 1)
        val y = (map.height / 2f + radius * sin(angle).toFloat()).roundToInt().coerceIn(0, map.height - 1)
        val seen = map[x, y]
        return distance(seen, primary) < distance(seen, arcTrack)
    }

    /** The script's listener at [beats], and the frames in which the controls are drawn there. */
    private fun ComposeUiTest.listenAt(beats: Double) {
        heard = beats
        repeat(2) { mainClock.advanceTimeByFrame() }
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
        // The last row grows at the list's foot after it was asked for: the list has followed it, and all of it is in view.
        assertTrue(bottom(AutomationTestTags.lane(8)) <= bottom(TimelineTestTags.TRACK_LIST) + EDGE, "the row's lane (to ${bottom(AutomationTestTags.lane(8))}) runs below the list (${bottom(TimelineTestTags.TRACK_LIST)})")

        // A row that is in view whole is left where it is.
        val top = top(TimelineTestTags.header(8))
        screen.value = screen.value.copy(revealRow = RackTarget.Track(last.id))
        settle()
        assertEquals(listOf("revealed", "revealed"), calls)
        assertDp(top, top(TimelineTestTags.header(8)), "the row that was in view")
    }

    /**
     * Spec FR-010: "Show automation" from the mixer leaves its sheet at half height over the list's foot. The row to
     * show is brought into view above the sheet, the last track's too: the list's foot makes room for what the sheet
     * lies over.
     */
    @Test
    fun withTheMixerAtHalfHeightTheLastTracksRowToShowIsBroughtClearOfTheSheet() = runComposeUiTest {
        val many = (1..5).map { drums.copy(id = TrackId("m$it"), name = "Track $it") }
        setScreen(state(*many.toTypedArray()))
        openMixerAtHalfHeight()

        val last = many.last()
        screen.value = screen.value.copy(
            tracks = screen.value.tracks.map { if (it.id == last.id) it.copy(lane = laneOf(it)) else it }.toPersistentList(),
            revealRow = RackTarget.Track(last.id),
        )
        settle()

        assertEquals(listOf("revealed"), calls)
        val sheet = top(MixerTestTags.HANDLE)
        assertTrue(top(TimelineTestTags.header(4)) >= top(TimelineTestTags.TRACK_LIST) - EDGE, "the row's header lies above the list")
        assertTrue(bottom(AutomationTestTags.lane(4)) <= sheet + EDGE, "the mixer's sheet (from $sheet) lies over the row's lane (to ${bottom(AutomationTestTags.lane(4))})")
    }

    /**
     * The list is the finger's while a finger holds it: a row asked for then is not scrolled to against the finger,
     * and the request is answered all the same, so that the row can be asked for again when the finger has gone.
     */
    @Test
    fun aFingerOnTheListKeepsItFromTheRowToShowAndTheRequestIsAnswered() = runComposeUiTest {
        val many = (1..9).map { drums.copy(id = TrackId("m$it"), name = "Track $it") }
        setScreen(state(*many.toTypedArray()))
        val before = top(TimelineTestTags.header(1))

        // A drag that holds the list: past the slop, and not lifted.
        onNodeWithTag(TimelineTestTags.header(1)).performTouchInput {
            down(center)
            moveBy(Offset(0f, -(viewConfiguration.touchSlop + 1f)))
            moveBy(Offset(0f, -20f * densityScale))
        }
        mainClock.advanceTimeByFrame()
        waitForIdle()
        val held = top(TimelineTestTags.header(1))
        assertTrue(held < before - EDGE, "the finger has not moved the list (from $before to $held)")

        val last = many.last()
        screen.value = screen.value.copy(
            tracks = screen.value.tracks.map { if (it.id == last.id) it.copy(lane = laneOf(it)) else it }.toPersistentList(),
            revealRow = RackTarget.Track(last.id),
        )
        settle()

        assertEquals(listOf("revealed"), calls.filterNot { it.startsWith("select") }, "the request was not answered once: $calls")
        assertDp(held, top(TimelineTestTags.header(1)), "the list under the finger")

        // The finger gone, the row asked for again is brought into view.
        onNodeWithTag(TimelineTestTags.header(1)).performTouchInput { up() }
        settle()
        screen.value = screen.value.copy(revealRow = RackTarget.Track(last.id))
        settle()
        assertEquals(listOf("revealed", "revealed"), calls.filterNot { it.startsWith("select") })
        onNodeWithTag(AutomationTestTags.lane(8)).assertIsDisplayed()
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

    /**
     * Spec FR-005, FR-054: three lanes that are open beside the pinned headers stay open while the window is 600 dp
     * wide or more, and when it drops under 600 dp all but the one opened last close. What the small window closed
     * stays closed when the window is wide again.
     */
    @Test
    fun whenAWideWindowDropsUnder600DpAllLanesButTheOneOpenedLastClose() = runComposeUiTest {
        setWindow(state(drums, bass, beat), HIGH_DESK)
        chooseAutomation(1)
        chooseAutomation(2)
        chooseAutomation(0)
        for (row in 0..2) onNodeWithTag(AutomationTestTags.lane(row)).assertExists()

        // Narrower, and still 600 dp: the lanes leave the header column for their strips, and every one stays.
        window.value = NARROWEST_ROOMY
        settle()
        assertEquals(3, store.states.value.lanes.size, "a window of $NARROWEST_ROOMY closed a lane: ${store.states.value.lanes}")
        for (row in 0..2) onNodeWithTag(AutomationTestTags.lane(row)).assertExists()

        window.value = PHONE
        settle()

        assertEquals(listOf("open", "open", "open"), calls, "the window closed the lanes, no command did")
        assertEquals(listOf<RackTarget>(drumsRow), store.states.value.lanes.toList(), "the lanes the small window leaves open")
        onNodeWithTag(AutomationTestTags.lane(0)).assertExists()
        onNodeWithTag(AutomationTestTags.lane(1)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.lane(2)).assertDoesNotExist()
        assertNear(OPEN_ROW, rowHeight(0), "the lane opened last keeps its row")
        assertNear(CLOSED_ROW, rowHeight(1), "the second row is closed")

        window.value = HIGH_DESK
        settle()
        onNodeWithTag(AutomationTestTags.lane(0)).assertExists()
        onNodeWithTag(AutomationTestTags.lane(1)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.lane(2)).assertDoesNotExist()
    }

    // --- The header column (FR-005, FR-024, FR-053; contracts/automation-ui.md §2) ---------------------------------------

    /** Spec FR-005: in a window at least 840 dp wide and 480 dp tall three tracks have their lanes open at once, each beside the header column and as tall as its row. */
    @Test
    fun besideThePinnedHeadersThreeTracksHaveTheirLanesOpenAtOnce() = runComposeUiTest {
        setWindow(state(drums, bass, beat), HIGH_DESK)

        for (row in 0..2) chooseAutomation(row)

        assertEquals(listOf("open", "open", "open"), calls, "a lane was closed for another")
        assertEquals(3, store.states.value.lanes.size, "the lanes the store holds open: ${store.states.value.lanes}")
        val frame = bounds(WINDOW)
        for (row in 0..2) {
            val header = bounds(TimelineTestTags.header(row))
            val lane = onNodeWithTag(AutomationTestTags.lane(row)).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertNear(OPEN_ROW, lane.bottom - lane.top, "row $row: the lane, as tall as the row")
            assertNear(header.top, lane.top, "row $row: the lane begins at the row's top")
            assertNear(HEADER_COLUMN, lane.left - frame.left, "row $row: the lane begins where the header column ends")
            onNodeWithTag(AutomationTestTags.setting(row)).assertIsDisplayed()
            onNodeWithTag(AutomationTestTags.close(row)).assertIsDisplayed()
        }
        assertNear(OPEN_ROW, rowHeight(0), "the first row")
        assertNear(OPEN_ROW, rowHeight(1), "the second row")
        assertTrue(bottom(AutomationTestTags.lane(2)) <= top(ROOT_TAG) + slack(), "the third lane ends above the transport bar")
    }

    /**
     * contracts/automation-ui.md §2, spec FR-024, FR-053: beside the pinned headers the lane's controls stand in the
     * header column of 200 dp under the track's header of 96 dp, the setting button in a row of 44 dp and the controls
     * in another, beside a lane of 272 dp. While a point is selected the point bar stands under the controls in two
     * rows of 44 dp and takes the place of none of them, and the row is as tall with the bar as without it.
     */
    @Test
    fun besideThePinnedHeadersTheLanesControlsStandUnderTheTracksHeaderAndThePointBarUnderThem() = runComposeUiTest {
        val lane = laneOf(drums).copy(curve = curveOf(POINT_BEAT to QUIET_DB), on = true)
        setWindow(state(drums.copy(automationCount = 1, lane = lane), bass), DESK)
        val controls = listOf(AutomationTestTags.setting(0), AutomationTestTags.switch(0), AutomationTestTags.record(0), AutomationTestTags.menu(0), AutomationTestTags.close(0))
        val bar = listOf(AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_RAISE, AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE)
        val frame = bounds(WINDOW)
        val header = bounds(TimelineTestTags.header(0))
        val plot = bounds(AutomationTestTags.lane(0))
        // The column's rows are rounded to whole pixels each, so a part's place may be off by a pixel for each row above it.
        val most = slack(COLUMN_ROUNDING)

        // A whole touch target in the column's row [row] under the track's header, the rows counted from 0.
        fun assertStandsInRow(tag: String, row: Int) {
            val at = onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(at.right - at.left >= TARGET - slack() && at.bottom - at.top >= TARGET - slack(), "$tag is ${at.right - at.left} × ${at.bottom - at.top}")
            assertTrue(at.left >= header.left - most && at.right <= header.right + most, "$tag ($at) leaves the header column, ${header.left} to ${header.right}")
            assertTrue(
                at.top >= header.bottom + TARGET * row - most && at.bottom <= header.bottom + TARGET * (row + 1) + most,
                "$tag ($at) leaves row $row of the column under the track's header, which ends at ${header.bottom}",
            )
        }

        assertNear(frame.left, header.left, "the track's header begins at the window's edge")
        assertNear(HEADER_COLUMN, header.right - header.left, "the track's header, as wide as the column")
        assertNear(RowGeometry.ROW_COLUMN.dp, header.bottom - header.top, "the track's header")
        assertNear(header.right, plot.left, "the lane begins where the header column ends")
        assertNear(header.top, plot.top, "the lane begins at the row's top")
        assertNear(OPEN_ROW, plot.bottom - plot.top, "the lane, as tall as the row")
        assertNear(OPEN_ROW, rowHeight(0), "the row with its lane")
        assertStandsInRow(controls.first(), 0)
        for (tag in controls.drop(1)) assertStandsInRow(tag, 1)
        for ((before, after) in controls.drop(1).zipWithNext()) {
            assertTrue(bounds(before).right <= bounds(after).left + slack(), "$before (${bounds(before)}) runs under $after (${bounds(after)})")
        }
        for (tag in bar + AutomationTestTags.BAR_READOUT) onNodeWithTag(tag).assertDoesNotExist()
        val places = controls.map { bounds(it).edges() }
        val nextRow = top(TimelineTestTags.header(1))

        // A tap on the curve's one point selects it: the bar stands under the controls, which stay where they are.
        tapLane(0, POINT_BEAT, VolumeScale.travelOf(QUIET_DB))

        assertEquals(PointSelection(lane.target, 0), screen.value.tracks[0].lane?.selection, "the tap selected the point")
        assertEquals(places, controls.map { bounds(it).edges() }, "the setting button or a control moved for the point bar")
        assertStandsInRow(AutomationTestTags.BAR_LOWER, 2)
        assertStandsInRow(AutomationTestTags.BAR_RAISE, 2)
        assertStandsInRow(AutomationTestTags.BAR_EARLIER, 3)
        assertStandsInRow(AutomationTestTags.BAR_LATER, 3)
        assertStandsInRow(AutomationTestTags.BAR_DELETE, 3)
        val lower = bounds(AutomationTestTags.BAR_LOWER)
        val raise = bounds(AutomationTestTags.BAR_RAISE)
        val earlier = bounds(AutomationTestTags.BAR_EARLIER)
        val later = bounds(AutomationTestTags.BAR_LATER)
        val delete = bounds(AutomationTestTags.BAR_DELETE)
        // "−" and "+" at the column's two edges with the readout between them; "Earlier" and "Later" from its start, Delete at its end.
        assertNear(header.left, lower.left, "\"−\" stands at the column's start")
        assertNear(header.right, raise.right, "\"+\" stands at the column's end")
        val readout = bounds(AutomationTestTags.BAR_READOUT)
        assertTrue(readout.right - readout.left > 0.dp, "the readout of a volume's point is left out of the column's bar")
        assertTrue(
            readout.left >= lower.right - slack() && readout.right <= raise.left + slack() && readout.top >= lower.top - slack() && readout.bottom <= lower.bottom + slack(),
            "the readout ($readout) leaves its place between \"−\" ($lower) and \"+\" ($raise)",
        )
        assertNear(header.left, earlier.left, "\"Earlier\" stands at the column's start")
        assertNear(earlier.right, later.left, "\"Later\" stands beside \"Earlier\"")
        assertNear(header.right, delete.right, "Delete stands at the column's end")
        assertTrue(later.right <= delete.left + slack(), "\"Later\" ($later) runs under Delete ($delete)")
        // The row is as tall with the bar as without it: the bar ends inside the row, and nothing beside it has moved.
        assertEquals(nextRow, top(TimelineTestTags.header(1)), "the next row moved for the point bar")
        for (tag in listOf(AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE)) {
            assertTrue(bottom(tag) <= nextRow + slack(), "$tag (${bounds(tag)}) runs under the next row, which begins at $nextRow")
        }
        assertEquals(plot.edges(), bounds(AutomationTestTags.lane(0)).edges(), "the lane moved or changed its size for the point bar")

        // A tap away from the line and its point clears the selection: the bar leaves, and nothing else moves.
        tapLane(0, AWAY_BEAT, NEAR_THE_TOP)

        assertNull(screen.value.tracks[0].lane?.selection, "the tap cleared the selection")
        for (tag in bar + AutomationTestTags.BAR_READOUT) onNodeWithTag(tag).assertDoesNotExist()
        assertEquals(places, controls.map { bounds(it).edges() }, "the setting button or a control moved when the point bar left")
        assertEquals(nextRow, top(TimelineTestTags.header(1)), "the next row moved when the point bar left")
    }

    /**
     * The Master row holds to a track's arrangement (contracts/automation-ui.md §2; spec FR-006, FR-024): beside the
     * pinned headers its point bar stands in the header column under its lane's controls, inside the row, and the row
     * is as tall without the bar.
     */
    @Test
    fun besideThePinnedHeadersTheMasterRowsPointBarStandsUnderItsLanesControls() = runComposeUiTest {
        val lane = masterLane().copy(curve = curveOf(POINT_BEAT to MasterVolumeScale.default), on = true, selection = PointSelection(AutomationTarget.MasterVolume, 0))
        store.update { it.opened(RackTarget.Master) }
        setWindow(state(drums).copy(masterLane = lane), DESK)
        val controls = listOf(AutomationTestTags.setting(1), AutomationTestTags.switch(1), AutomationTestTags.record(1), AutomationTestTags.menu(1), AutomationTestTags.close(1))
        val bar = listOf(AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_RAISE, AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE)
        val most = slack(COLUMN_ROUNDING)
        val row = bounds(MASTER_ROW_TAG)
        val plot = bounds(AutomationTestTags.LANE_MASTER)
        val title = row.top + RowGeometry.ROW_COLUMN.dp
        assertNear(RowGeometry.height(RowKind.MasterLane, LaneLayout.Column).dp, row.bottom - row.top, "the Master row")
        assertNear(HEADER_COLUMN, plot.left - row.left, "the lane begins where the header column ends")
        assertTheMasterRowIsInView()
        for (tag in controls) {
            val at = onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(at.right <= plot.left + most && at.top >= title - most && at.bottom <= title + TARGET * 2 + most, "$tag ($at) is not in the two rows under the title, from $title")
        }
        for (tag in bar) {
            val at = onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(at.right - at.left >= TARGET - slack() && at.bottom - at.top >= TARGET - slack(), "$tag is ${at.right - at.left} × ${at.bottom - at.top}")
            assertTrue(at.left >= row.left - most && at.right <= plot.left + most, "$tag ($at) leaves the header column, which ends at ${plot.left}")
            assertTrue(at.top >= title + TARGET * 2 - most && at.bottom <= row.bottom + slack(), "$tag ($at) is not under the controls and inside the row ($row)")
        }
        val places = controls.map { bounds(it).edges() }
        val height = masterRowHeight()

        // Without the selection the bar leaves, and the row and its controls are as they were.
        screen.value = screen.value.copy(masterLane = lane.copy(selection = null))
        settle()
        for (tag in bar) onNodeWithTag(tag).assertDoesNotExist()
        assertEquals(places, controls.map { bounds(it).edges() }, "the Master row's setting button or a control moved when the point bar left")
        assertEquals(height, masterRowHeight(), "the Master row's height without the point bar")
    }

    // --- A window that is wide and short (FR-053) ----------------------------------------------------------------------

    /**
     * Spec FR-053: the header column is for a window at least 840 dp wide and 480 dp tall. A window 900 dp wide and
     * 420 dp tall has the short arrangement: the lane's strip in the place of the track's, led by the track's name,
     * over a lane of 112 dp that begins at the window's edge, and a point bar that takes the controls' place in the
     * strip and does not stand under them.
     */
    @Test
    fun aWindowThatIsWideAndShorterThan480DpHasTheShortStripAndNoHeaderColumn() = runComposeUiTest {
        val lane = laneOf(drums).copy(curve = curveOf(POINT_BEAT to QUIET_DB), on = true)
        setWindow(state(drums.copy(automationCount = 1, lane = lane), bass), WIDE_AND_SHORT)
        val controls = listOf(AutomationTestTags.switch(0), AutomationTestTags.record(0), AutomationTestTags.menu(0), AutomationTestTags.close(0))
        val bar = listOf(AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_RAISE, AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE)
        val frame = bounds(WINDOW)
        val row = RowGeometry.height(RowKind.TrackWithLane, LaneLayout.Short).dp
        assertEquals(48.dp + 112.dp, row)
        assertNear(row, firstRowHeight(), "the row with its lane, 48 + 112 dp")
        val plot = bounds(AutomationTestTags.lane(0))
        assertNear(112.dp, plot.bottom - plot.top, "the lane")
        assertNear(top(TimelineTestTags.TRACK_LIST) + 48.dp, plot.top, "the lane's strip alone lies above the lane")
        // No header column stands before the lane, and none of its parts under a header.
        assertNear(frame.left, plot.left, "the lane begins at the window's edge")
        assertNear(frame.right - frame.left, plot.right - plot.left, "the lane, as wide as the window")
        onNodeWithTag(TimelineTestTags.header(0)).assertDoesNotExist()
        assertTrue(shows(AutomationTestTags.track(0)), "the lane's strip does not lead with the track's name")
        for (tag in controls + AutomationTestTags.setting(0)) {
            val at = onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(at.bottom <= plot.top + slack(), "$tag ($at) is not in the strip above the lane, which begins at ${plot.top}")
        }
        assertTrue(plot.bottom <= top(ROOT_TAG) + slack(), "the lane ($plot) ends above the transport bar")

        tapLane(0, POINT_BEAT, VolumeScale.travelOf(QUIET_DB))

        assertEquals(PointSelection(lane.target, 0), screen.value.tracks[0].lane?.selection, "the tap selected the point")
        for (tag in controls) onNodeWithTag(tag).assertDoesNotExist()
        for (tag in bar) {
            val at = onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(at.bottom <= plot.top + slack(), "$tag ($at) is not in the strip above the lane, which begins at ${plot.top}")
        }
        assertNear(row, firstRowHeight(), "the row with the point bar in its strip")
    }

    /** The Master row holds to it (spec FR-006, FR-053): in a window 900 dp wide and 420 dp tall it is its lane's strip, led by "Master", over a lane of 112 dp from the window's edge. */
    @Test
    fun aWindowThatIsWideAndShorterThan480DpGivesTheMasterRowTheShortStripToo() = runComposeUiTest {
        store.update { it.opened(RackTarget.Master) }
        setWindow(state().copy(masterLane = masterLane()), WIDE_AND_SHORT)
        val row = bounds(MASTER_ROW_TAG)
        val plot = bounds(AutomationTestTags.LANE_MASTER)
        assertNear(RowGeometry.height(RowKind.MasterLane, LaneLayout.Short).dp, row.bottom - row.top, "the Master row, 48 + 112 dp")
        assertNear(112.dp, plot.bottom - plot.top, "the lane")
        assertNear(row.top + 48.dp, plot.top, "the lane's strip alone lies above the lane")
        assertNear(row.left, plot.left, "the lane begins at the row's start: no header column stands before it")
        // The name is the text under the strip's tag for it; the row's number is the one after the last track's, which is 0 in a project without tracks.
        val tagged = hasTestTag(AutomationTestTags.track(0))
        val name = onNode(hasText(MASTER) and (tagged or hasAnyAncestor(tagged)), useUnmergedTree = true).getUnclippedBoundsInRoot()
        val setting = onNodeWithTag(AutomationTestTags.setting(0)).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(name.right <= setting.left + slack(), "\"Master\" ($name) stands before the setting's name ($setting)")
        assertTrue(setting.bottom <= plot.top + slack(), "the setting button ($setting) is not in the strip above the lane, which begins at ${plot.top}")
        assertTheMasterRowIsInView()
    }

    // --- The view under an open lane (FR-017, FR-053) ------------------------------------------------------------------

    /**
     * Beside the pinned headers the open lane scrolls with the clips: a finger that drags the lane along, away from
     * its line and its point, scrolls the timeline, and the lane's point and the next row's clip stand where the
     * scrolled view has them.
     */
    @Test
    fun besideThePinnedHeadersTheOpenLaneScrollsWithTheClips() = runComposeUiTest {
        val lane = laneOf(drums).copy(curve = curveOf(FAR_BEAT to QUIET_DB), on = true, selection = PointSelection(drumsVolume, 0))
        setWindow(state(drums.copy(automationCount = 1, lane = lane), bass), DESK)
        assertTheLaneAndTheClipsStandByTheView("at rest")
        val rest = screen.value.viewport.scrollBeats.value

        // Toward the lane's start at the lane's mid-height: the first move passes the touch slop, the second scrolls.
        onNodeWithTag(AutomationTestTags.lane(0)).performTouchInput {
            down(Offset(width * 0.8f, height * 0.5f))
            moveBy(Offset(-(viewConfiguration.touchSlop + 2f), 0f))
            moveBy(Offset(-SCROLLED.value * densityScale, 0f))
            up()
        }
        settle()

        assertTrue(scrolled.sum() > 0.0, "the drag on the open lane scrolled nothing: $scrolled")
        assertTrue(screen.value.viewport.scrollBeats.value > rest, "the view stands at ${screen.value.viewport.scrollBeats}, where it stood at rest")
        assertTrue(dragged.isEmpty() && calls.isEmpty(), "the scroll moved a point or gave a command: $order, $calls")
        assertEquals(PointSelection(drumsVolume, 0), screen.value.tracks[0].lane?.selection, "the selection after the scroll")
        assertTheLaneAndTheClipsStandByTheView("after the scroll")
    }

    /**
     * Beside the pinned headers the open lane zooms with the clips: two fingers that close on the lane zoom the
     * timeline out, and the lane's point and the next row's clip stand where the zoomed view has them. The fingers
     * begin near the lane's two ends, so that their closing passes the touch slop of either platform also where the
     * window is shown at a low density.
     */
    @Test
    fun besideThePinnedHeadersTheOpenLaneZoomsWithTheClips() = runComposeUiTest {
        val lane = laneOf(drums).copy(curve = curveOf(FAR_BEAT to QUIET_DB), on = true, selection = PointSelection(drumsVolume, 0))
        setWindow(state(drums.copy(automationCount = 1, lane = lane), bass), DESK)
        assertTheLaneAndTheClipsStandByTheView("at rest")
        val rest = screen.value.viewport.pixelsPerBeat

        onNodeWithTag(AutomationTestTags.lane(0)).performTouchInput {
            val y = height * 0.5f
            pinch(start0 = Offset(width * 0.05f, y), end0 = Offset(width * 0.35f, y), start1 = Offset(width * 0.95f, y), end1 = Offset(width * 0.65f, y))
        }
        settle()

        assertTrue(zoomed.isNotEmpty(), "the pinch on the open lane zoomed nothing")
        assertTrue(screen.value.viewport.pixelsPerBeat < rest, "the view has ${screen.value.viewport.pixelsPerBeat} dp a beat, and had $rest before the fingers closed")
        assertTrue(dragged.isEmpty() && calls.isEmpty(), "the pinch moved a point or gave a command: $order, $calls")
        assertEquals(PointSelection(drumsVolume, 0), screen.value.tracks[0].lane?.selection, "the selection after the pinch")
        assertTheLaneAndTheClipsStandByTheView("after the pinch")
    }

    // --- A window that changes under a drag (FR-054) -------------------------------------------------------------------

    /** Across 600 dp: both windows have the lane's strip under the track's, and the smaller takes one lane at a time. */
    @Test
    fun aDragUnderWhichTheWindowIsResizedAcross600DpIsOneStepAndTheLaneStaysAsItWas() = runComposeUiTest {
        assertTheLaneAndItsDragOutliveTheWindow(from = ROOMY, to = PHONE)
    }

    /** Across 840 dp: the lane's controls go from their strip into the header column, and the lane to the column's side. */
    @Test
    fun aDragUnderWhichTheWindowIsResizedAcross840DpIsOneStepAndTheLaneStaysAsItWas() = runComposeUiTest {
        assertTheLaneAndItsDragOutliveTheWindow(from = ROOMY, to = UNFOLDED)
    }

    /**
     * A fold: from the inner screen, with its header column and two lanes open, to the outer one, which takes one
     * lane at a time. The lane of the drag was opened last and stays; the other closes.
     */
    @Test
    fun aDragUnderWhichTheDeviceIsFoldedIsOneStepAndItsLaneIsTheOneThatStays() = runComposeUiTest {
        assertTheLaneAndItsDragOutliveTheWindow(from = UNFOLDED, to = PHONE, beside = true)

        assertEquals(listOf<RackTarget>(drumsRow), store.states.value.lanes.toList(), "the lanes the outer screen leaves open")
        onNodeWithTag(AutomationTestTags.lane(1)).assertDoesNotExist()
        assertNear(CLOSED_ROW, bottom(TimelineTestTags.lane(1)) - top(TimelineTestTags.header(1)), "the other row is closed")
    }

    /** A rotation: from the short arrangement of a phone held sideways to the strips of the phone held upright. */
    @Test
    fun aDragUnderWhichThePhoneIsTurnedIsOneStepAndTheLaneStaysAsItWas() = runComposeUiTest {
        assertTheLaneAndItsDragOutliveTheWindow(from = SIDEWAYS, to = PHONE)
    }

    // --- The point bar in the strip (§2) -------------------------------------------------------------------------------

    /** contracts/automation-ui.md §2: while points are selected the point bar takes the place of everything after the setting button. */
    @Test
    fun whileAPointIsSelectedThePointBarStandsInTheControlsPlace() = runComposeUiTest {
        val lane = laneOf(drums).copy(curve = curveOf(POINT_BEAT to QUIET_DB), on = true)
        setWindow(state(drums.copy(automationCount = 1, lane = lane), bass), PHONE)
        val bar = listOf(AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_RAISE, AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE)
        val controls = listOf(AutomationTestTags.switch(0), AutomationTestTags.record(0), AutomationTestTags.menu(0), AutomationTestTags.close(0))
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
        val controls = listOf(AutomationTestTags.setting(0), AutomationTestTags.switch(0), AutomationTestTags.record(0), AutomationTestTags.menu(0), AutomationTestTags.close(0))
            .map { it to bounds(it) }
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

    // --- Any setting of the row (FR-010 to FR-012, FR-038, FR-040, FR-062) ---------------------------------------------

    /**
     * Spec FR-011, FR-012, FR-014: the header's button opens the list, and the setting chosen there takes the lane. The
     * volume's curve leaves the lane and stays the project's; the pan, which has no curve, is a dashed line at its
     * present value; the button names the pan with that value; and the row is as tall as it was and stands where it
     * stood.
     */
    @Test
    fun aSettingChosenInTheListTakesTheLaneFromTheCurveThatWasShown() = runComposeUiTest {
        setProject(mix)
        val volumeRow = VolumeScale.travelOf(LOUD_DB)
        val panRow = PanScale.travelOf(HALF_LEFT.toFloat())
        onNodeWithTag(AutomationTestTags.lane(0)).assertContentDescriptionContains(AutomationCopy.lane("Drums", AutomationCopy.volume, points = 2, on = true, unused = false), substring = true)
        assertTrue(lineShare(volumeRow) > WHOLE, "the volume's curve is no line between its two points: ${lineShare(volumeRow)} of its row is drawn")
        assertTrue(pointDrawn(CURVE_TO, volumeRow), "the volume curve's second point is not drawn")
        assertTrue(lineShare(panRow) < BARE, "a line lies where the pan's will lie: ${lineShare(panRow)} of its row is drawn")
        val header = bounds(TimelineTestTags.header(0)).edges()
        val lane = bounds(AutomationTestTags.lane(0)).edges()
        onNodeWithTag(AutomationTestTags.listEntry(ROW_PAN)).assertDoesNotExist()

        onNodeWithTag(AutomationTestTags.setting(0)).performClick()
        settle()
        onNodeWithTag(AutomationTestTags.listEntry(ROW_VOLUME)).assertExists()
        onNodeWithTag(AutomationTestTags.listEffect(0)).assertExists()
        onNodeWithTag(AutomationTestTags.listEntry(ROW_PAN)).performClick()
        settle()

        assertEquals(listOf("choose"), calls)
        assertTheListHasGone(AutomationTestTags.listEntry(ROW_PAN))
        onNodeWithTag(AutomationTestTags.setting(0)).assertContentDescriptionContains(AutomationCopy.settingButton(AutomationCopy.pan, PanScale.format(HALF_LEFT.toFloat())), substring = true)
        onNodeWithTag(AutomationTestTags.lane(0)).assertContentDescriptionContains(AutomationCopy.lane("Drums", AutomationCopy.pan, points = 0, on = false, unused = false), substring = true)
        onNodeWithText(AutomationCopy.emptyLane).assertExists()
        val dashes = lineShare(panRow)
        assertTrue(dashes > DASHED_LEAST && dashes < DASHED_MOST, "the pan's present value is no dashed line: $dashes of its row is drawn")
        assertTrue(lineShare(volumeRow) < BARE, "the volume's curve is still drawn in the lane: ${lineShare(volumeRow)} of its row")
        assertFalse(pointDrawn(CURVE_TO, volumeRow), "a point of the volume's curve is still drawn in the lane")
        assertDp(OPEN_ROW, rowHeight(0), "the row with its lane")
        assertEquals(header, bounds(TimelineTestTags.header(0)).edges(), "the row has moved")
        assertEquals(lane, bounds(AutomationTestTags.lane(0)).edges(), "the lane has moved or changed its size")
        assertSame(mix, document, "choosing what a lane shows changed the project")
    }

    /**
     * Spec FR-012, FR-019: an effect's row in the list opens that effect's settings in the list's place, the knob
     * chosen there takes the lane under its effect's name, and a tap on its line adds a point to that knob's curve and
     * to no other setting's.
     */
    @Test
    fun anEffectsKnobIsChosenThroughItsEffectsOwnListAndATapOnItsLineAddsItsPoint() = runComposeUiTest {
        setProject(mix)

        chooseSetting(0, AutomationTestTags.listEffect(0), AutomationTestTags.listEntry(ROW_REVERB_MIX))

        assertEquals(listOf("choose"), calls)
        assertTheListHasGone(AutomationTestTags.listEntry(ROW_REVERB_MIX))
        onNodeWithTag(AutomationTestTags.setting(0)).assertContentDescriptionContains(REVERB_MIX, substring = true)
        onNodeWithTag(AutomationTestTags.lane(0)).assertContentDescriptionContains(AutomationCopy.lane("Drums", REVERB_MIX, points = 0, on = false, unused = false), substring = true)
        val shown = assertNotNull(screen.value.tracks[0].lane, "the drums' lane is closed")
        assertEquals<AutomationTarget>(reverbMix, shown.target, "the lane shows another setting than the reverb's mix")

        // On the dashed line of the mix's present value.
        tapLane(0, TAP_BEAT, shown.scale.travelOf(shown.plain))

        assertEquals(listOf<AutomationTarget>(reverbMix), addedTo, "the tap added a point to another setting, or to none")
        val edited = assertNotNull(document)
        val curve = assertNotNull(edited.automation(reverbMix), "the reverb's mix has no curve")
        assertEquals(1, curve.points.size, "the mix's curve holds ${curve.points}")
        assertTrue(abs(curve.points[0].beats.value - TAP_BEAT) < NEAR_BEATS, "the point stands at beat ${curve.points[0].beats.value}, the tap was at beat $TAP_BEAT")
        assertEquals(mix.automation(drumsVolume), edited.automation(drumsVolume), "the volume's curve has changed")
        assertNull(edited.automation(drumsPan), "the pan has a curve")
        assertNull(edited.automation(reverbDecay), "the reverb's decay has a curve")
        onNodeWithTag(AutomationTestTags.lane(0)).assertContentDescriptionContains(AutomationCopy.lane("Drums", REVERB_MIX, points = 1, on = true, unused = false), substring = true)
        onNodeWithText(AutomationCopy.emptyLane).assertDoesNotExist()
    }

    /**
     * Spec FR-040: while the project plays, the strip's pan knob stands where the pan's curve has it at the place the
     * listener is, frame by frame: full left at the curve's start, at the centre half way, full right at its end. The
     * strip's own value is composed once, for the start, so what turns the knob is the curve at the script's place.
     */
    @Test
    fun aPanCurveFromFullLeftToFullRightTurnsTheStripsPanKnobAsTheProjectPlays() = runComposeUiTest {
        val sweep = mix.withAutomation(drumsPan, curveOf(0.0 to -FULL, SWEEP_BEATS to FULL))
        setProject(sweep, shown = state(drums, bass, playing = true), lane = false, transport = scripted, values = curveValues)
        openMixer(sweep)
        onNodeWithTag(MixerTestTags.pan(0)).assertIsDisplayed()

        listenAt(0.0)
        assertTrue(panLitAt(NEAR_LEFT) && panLitAt(LEFT_OF_CENTRE), "at the curve's start the knob does not stand full left")
        assertFalse(panLitAt(RIGHT_OF_CENTRE) || panLitAt(NEAR_RIGHT), "at the curve's start the knob is lit toward the right")

        listenAt(SWEEP_BEATS / 2)
        assertFalse(panLitAt(NEAR_LEFT) || panLitAt(LEFT_OF_CENTRE), "half way along the curve the knob is still turned to the left")
        assertFalse(panLitAt(RIGHT_OF_CENTRE) || panLitAt(NEAR_RIGHT), "half way along the curve the knob is turned to the right")

        listenAt(SWEEP_BEATS)
        assertTrue(panLitAt(RIGHT_OF_CENTRE) && panLitAt(NEAR_RIGHT), "at the curve's end the knob does not stand full right")
        assertFalse(panLitAt(NEAR_LEFT) || panLitAt(LEFT_OF_CENTRE), "at the curve's end the knob is lit toward the left")
        assertTrue(scripted.reads > 0, "the script of the listener's place was never read")
    }

    /**
     * Spec FR-010: a request to show the reverb's Decay, as "Show automation" on that knob leaves it in the store, is
     * acted on while the project plays: the lane opens on the reverb's Decay with its row brought into view, and
     * playback runs on untouched. The way from a control's own menu, on the screen it stands on, to the Timeline is
     * held where the app's screens are composed together (`ShowAutomationTest`); here the screen is given what the
     * ViewModel makes of the request.
     */
    @Test
    fun aRequestToShowTheReverbsDecayOpensTheLaneOnItWhilePlaybackRunsOn() = runComposeUiTest {
        setProject(mix, shown = state(drums, bass, playing = true), lane = false)
        onNodeWithTag(AutomationTestTags.lane(0)).assertDoesNotExist()
        val before = telemetry.reads

        store.update { it.copy(request = ShowRequest(reverbDecay)) }
        showRequested()
        settle()

        // That the request is taken down is the ViewModel's (`TimelineViewModelAutomationTest`): here the helper stands in for it.
        assertEquals(listOf("revealed"), calls)
        onNodeWithTag(AutomationTestTags.setting(0)).assertIsDisplayed().assertContentDescriptionContains(REVERB_DECAY, substring = true)
        onNodeWithTag(AutomationTestTags.lane(0)).assertIsDisplayed().assertContentDescriptionContains(AutomationCopy.lane("Drums", REVERB_DECAY, points = 0, on = false, unused = false), substring = true)
        assertDp(OPEN_ROW, rowHeight(0), "the row with its lane")
        // Playback: the screen gave the transport no command, and the playhead was drawn on through the opening and is drawn on after it.
        assertTrue(transportCalls.isEmpty(), "showing a setting touched the transport: $transportCalls")
        val opened = telemetry.reads
        val openedAt = telemetry.lastFrameNanos
        assertTrue(opened > before, "the playhead was not drawn while the lane opened: $before, $opened")
        mainClock.advanceTimeBy(200)
        // A capture has the pending frame drawn; the time it was read with tells that the frames went on by themselves.
        val _ = onNodeWithTag(TimelineTestTags.lane(1)).captureToImage()
        assertTrue(telemetry.reads > opened, "the playhead is not drawn on after the lane has opened")
        assertTrue(telemetry.lastFrameNanos > openedAt, "the playhead is drawn with an old frame's time: $openedAt, ${telemetry.lastFrameNanos}")
    }

    /**
     * Spec FR-062: the setting a row's lane showed last is the one it opens on next, and that is each row's own. Closed
     * on the pan and opened again from the track's menu, the drums' lane shows the pan; the bass's, opened for the
     * first time, shows its volume; and the drums' is on the pan still after that.
     */
    @Test
    fun aLaneOpensAgainOnTheSettingItShowedLastAndAnotherRowsOpensOnItsVolume() = runComposeUiTest {
        setProject(mix)
        chooseSetting(0, AutomationTestTags.listEntry(ROW_PAN))
        onNodeWithTag(AutomationTestTags.close(0)).performClick()
        settle()
        onNodeWithTag(AutomationTestTags.lane(0)).assertDoesNotExist()

        chooseAutomation(0)

        onNodeWithTag(AutomationTestTags.setting(0)).assertContentDescriptionContains(AutomationCopy.pan, substring = true)
        onNodeWithTag(AutomationTestTags.lane(0)).assertContentDescriptionContains("Drums, Pan automation", substring = true)

        // The window takes one lane at a time (spec FR-005): the drums' closes for the bass's, which was never open.
        chooseAutomation(1)

        onNodeWithTag(AutomationTestTags.lane(0)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.setting(1)).assertContentDescriptionContains(AutomationCopy.volume, substring = true)
        onNodeWithTag(AutomationTestTags.lane(1)).assertContentDescriptionContains("Bass, Volume automation", substring = true)

        chooseAutomation(0)

        onNodeWithTag(AutomationTestTags.lane(1)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.setting(0)).assertContentDescriptionContains(AutomationCopy.pan, substring = true)
        onNodeWithTag(AutomationTestTags.lane(0)).assertContentDescriptionContains("Drums, Pan automation", substring = true)
        assertEquals(listOf("choose", "close", "open", "open", "open"), calls)
    }

    /**
     * Spec FR-038: while a take runs the header's button still opens the list and the setting chosen there is shown,
     * as a lane still opens and closes; the lane stays locked on the setting it then shows, so a tap on its line adds
     * nothing.
     */
    @Test
    fun whileATakeRunsTheListStillOpensAndTheChosenSettingIsShown() = runComposeUiTest {
        val take = state(drums.copy(armed = true), bass).copy(
            takeRunning = true,
            liveTake = LiveTakeUi(trackId = drumsId, clipName = "Take 1", startBeats = Beats(8.0), overview = null, framesCaptured = 96_000, sampleRate = 48_000),
        )
        setProject(mix, shown = take)
        onNodeWithTag(AutomationTestTags.record(0)).assertIsNotEnabled()

        chooseSetting(0, AutomationTestTags.listEntry(ROW_PAN))

        assertEquals(listOf("choose"), calls)
        assertTheListHasGone(AutomationTestTags.listEntry(ROW_PAN))
        onNodeWithTag(AutomationTestTags.setting(0)).assertContentDescriptionContains(AutomationCopy.pan, substring = true)
        onNodeWithTag(AutomationTestTags.lane(0)).assertContentDescriptionContains(AutomationCopy.lane("Drums", AutomationCopy.pan, points = 0, on = false, unused = false), substring = true)
        // On the dashed line of the pan's present value, where a tap adds a point at any other time.
        val shown = assertNotNull(screen.value.tracks[0].lane, "the drums' lane is closed")
        tapLane(0, TAP_BEAT, shown.scale.travelOf(shown.plain))
        assertTrue(addedTo.isEmpty(), "a point was added while a take runs: $addedTo")
        onNodeWithTag(AutomationTestTags.record(0)).assertIsNotEnabled()
    }

    // --- The hand still wins (FR-038, FR-041, FR-042, FR-044) -----------------------------------------------------------

    /** A notice the session posted, in the words the session gives it over the open project of these cases. */
    private fun posted(notice: AutomationNotice, passed: (suspend () -> Unit)? = null) =
        TimelineMessage.Automation(notice, AutomationCopy.notice(notice, mix), posted = true, passed = passed)

    /** [message] in the screen's snackbar, and the frames in which it comes up. */
    private fun ComposeUiTest.say(message: TimelineMessage) {
        said.value = message
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
    }

    /** Spec FR-041: the hand that took a setting over is named in the screen's snackbar, and "Turn on" answers to a tag of its own and is reported with the notice. */
    @Test
    fun aHandOverIsSaidWithTurnOnUnderItsOwnTagAndTurnOnReportsItsNotice() = runComposeUiTest {
        setScreen(state(drums, bass))
        val notice = AutomationNotice.HandedOver(persistentListOf(drumsVolume), step = 3)
        say(posted(notice))

        onNodeWithText(HANDED_OVER).assertExists()
        onNodeWithTag(TimelineTestTags.DENIED_ACTION).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.NOTICE_SHOW).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.NOTICE_TURN_ON).assertTextEquals(AutomationCopy.turnOnAction).performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(SnackbarResult.ActionPerformed), results)
        assertEquals(listOf<AutomationNotice>(notice), acted)
    }

    /**
     * Spec FR-041: "Turn on" is good whatever was said and done since the hand-over. Another notice takes the
     * snackbar in between and its own action is reported with it; the hand-over, on show again, still offers "Turn
     * on", and reports the notice it had, its step included.
     *
     * This host shows each message it is told at once, in the place of the one on show; the Timeline's screen shows
     * its messages one after another (feature 010, FR-020). What the case holds is the same either way: an action is
     * reported with the notice of the message it was offered by.
     */
    @Test
    fun turnOnReportsItsHandOverAlsoAfterAnotherMessageWasShownInBetween() = runComposeUiTest {
        setScreen(state(drums, bass))
        val handOver = AutomationNotice.HandedOver(persistentListOf(drumsVolume), step = 3)
        val pass = AutomationNotice.Recorded(persistentListOf(drumsPan), Beats(2.0), Beats(6.0), step = 4)
        say(posted(handOver))
        onNodeWithTag(AutomationTestTags.NOTICE_TURN_ON).assertExists()

        // The pass's notice takes the hand-over's place, and "Show" is the pass's.
        say(posted(pass))
        assertTheNoticeHasGone(AutomationTestTags.NOTICE_TURN_ON)
        onNodeWithTag(AutomationTestTags.NOTICE_SHOW).assertTextEquals(AutomationCopy.show).performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf<AutomationNotice>(pass), acted)
        assertTheNoticeHasGone(AutomationTestTags.NOTICE_SHOW)

        say(posted(handOver))
        onNodeWithText(HANDED_OVER).assertExists()
        onNodeWithTag(AutomationTestTags.NOTICE_TURN_ON).assertTextEquals(AutomationCopy.turnOnAction).performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(pass, handOver), acted)
        assertEquals(listOf(SnackbarResult.ActionPerformed, SnackbarResult.ActionPerformed), results)
    }

    /** Spec FR-044: a cleared curve is said with "Undo" under a tag of its own, and "Undo" is reported with the notice. */
    @Test
    fun aClearedCurveIsSaidWithUndoUnderItsOwnTagAndUndoReportsItsNotice() = runComposeUiTest {
        setScreen(state(drums, bass))
        val notice = AutomationNotice.Cleared(drumsVolume, step = 5)
        say(posted(notice, passed = { CompletableDeferred<Unit>().await() }))

        onNodeWithText(AutomationCopy.cleared).assertExists()
        onNodeWithTag(TimelineTestTags.DENIED_ACTION).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.NOTICE_TURN_ON).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.NOTICE_UNDO).assertTextEquals(AutomationCopy.undo).performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(SnackbarResult.ActionPerformed), results)
        assertEquals(listOf<AutomationNotice>(notice), acted)
    }

    /**
     * Spec FR-044: "Undo" is good while the removal is the project's latest step. When another step is, the offer has
     * passed: the notice is taken down and nothing is reported, since the toolbar's Undo serves from then on.
     */
    @Test
    fun aClearedCurvesNoticeIsTakenDownWhenItsOfferHasPassed() = runComposeUiTest {
        setScreen(state(drums, bass))
        val notice = AutomationNotice.Cleared(drumsVolume, step = 5)
        val gate = CompletableDeferred<Unit>()
        say(posted(notice, passed = { gate.await() }))
        onNodeWithText(AutomationCopy.cleared).assertExists()
        onNodeWithTag(AutomationTestTags.NOTICE_UNDO).assertTextEquals(AutomationCopy.undo)

        gate.complete(Unit)
        assertTheNoticeHasGone(AutomationTestTags.NOTICE_UNDO)
        onNodeWithText(AutomationCopy.cleared).assertDoesNotExist()
        assertEquals(listOf(SnackbarResult.Dismissed), results, "a notice whose offer passed reported its action")
        assertTrue(acted.isEmpty(), "a notice whose offer passed was acted on: $acted")
    }

    /**
     * Spec FR-038: while a count-in or a take runs a setting's automation is still switched off and on in the lane's
     * header, and no curve is cleared: the menu opens, and "Clear automation" is listed and unavailable.
     */
    @Test
    fun whileATakeRunsTheLanesSwitchStillAnswersAndClearAutomationDoesNot() = runComposeUiTest {
        setProject(mix, shown = duringATake())
        onNodeWithTag(AutomationTestTags.record(0)).assertIsNotEnabled()

        onNodeWithTag(AutomationTestTags.switch(0)).assertIsEnabled().performClick()
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(drumsVolume to false), switched)

        onNodeWithTag(AutomationTestTags.menu(0)).assertContentDescriptionEquals(AutomationCopy.more).performClick()
        settle()
        onNodeWithTag(AutomationTestTags.laneMenuEntry(ENTRY_CLEAR)).assertTextEquals(AutomationCopy.clearAutomation).assertIsNotEnabled().performClick()
        settle()
        assertTrue(cleared.isEmpty(), "a curve was cleared while a take runs: $cleared")
    }

    /**
     * Spec FR-038: the same in a control's menu, on the mixer's strip of the track whose volume follows its curve:
     * "Turn automation off" answers while the take runs, and "Clear automation" is listed and unavailable.
     */
    @Test
    fun whileATakeRunsAControlsMenuStillTurnsAutomationOffAndClearsNothing() = runComposeUiTest {
        setProject(mix, shown = duringATake(), lane = false)
        openMixer(mix)
        onNodeWithTag(MixerTestTags.fader(0)).assertIsDisplayed().performMouseInput { rightClick(center) }
        settle()

        onNodeWithTag(AutomationTestTags.controlMenuEntry(ENTRY_SWITCH)).assertTextEquals(AutomationCopy.turnOff).assertIsEnabled()
        onNodeWithTag(AutomationTestTags.controlMenuEntry(ENTRY_CLEAR)).assertTextEquals(AutomationCopy.clearAutomation).assertIsNotEnabled().performClick()
        settle()
        assertTrue(cleared.isEmpty(), "a curve was cleared while a take runs: $cleared")

        onNodeWithTag(AutomationTestTags.controlMenuEntry(ENTRY_SWITCH)).performClick()
        settle()
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(drumsVolume to false), switched)
    }

    // --- The Master row (FR-005, FR-006, FR-009, FR-057) -----------------------------------------------------------------

    /**
     * Spec FR-009: the toolbar's overflow offers "Master automation" under its tag in every window, a phone's, the same
     * phone's held sideways, a tablet's and one with the header column; choosing it there opens the Master row, and
     * the entry then reads "Hide master automation" and closes it.
     */
    @Test
    fun theOverflowOffersMasterAutomationInEveryWindowAndItOpensAndClosesTheMasterRow() = runComposeUiTest {
        setWindow(state(drums, bass), PHONE)

        val windows = listOf(PHONE, SIDEWAYS, ROOMY, DESK)
        for (size in windows) {
            window.value = size
            settle()

            openOverflow()
            onNodeWithTag(AutomationTestTags.OVERFLOW_MASTER).assertTextEquals(AutomationCopy.masterAutomation).assertIsEnabled()
            chooseOverflowEntry()
            assertTrue(shows(AutomationTestTags.LANE_MASTER), "in a window of $size the entry opened no Master row")
            assertTheMasterRowIsInView()

            openOverflow()
            onNodeWithTag(AutomationTestTags.OVERFLOW_MASTER).assertTextEquals(AutomationCopy.hideMasterAutomation)
            chooseOverflowEntry()
            assertFalse(shows(MASTER_ROW_TAG), "in a window of $size the entry left the Master row open")
        }

        assertEquals(List(windows.size * 2) { "master" }, calls)
    }

    /**
     * Spec FR-009 and the story's sixth scenario: a project without tracks offers the entry all the same. The Master
     * row then stands at the list's top, where the invitation to add a track stood, and the invitation is back when
     * the row has closed.
     */
    @Test
    fun withoutTracksTheMasterRowStandsInTheInvitationsPlaceAndGivesItBack() = runComposeUiTest {
        setScreen(state())
        onNodeWithTag(TimelineTestTags.EMPTY).assertExists()

        chooseMasterAutomation()

        assertEquals(listOf("master"), calls)
        onNodeWithTag(TimelineTestTags.EMPTY).assertDoesNotExist()
        masterTitle().assertIsDisplayed()
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertIsDisplayed()
        assertDp(top(TimelineTestTags.TRACK_LIST), top(MASTER_ROW_TAG), "the Master row is the list's first")
        assertDp(OPEN_ROW, masterRowHeight(), "the Master row")

        // The row is the first of the list, so its strip's parts carry the number 0.
        onNodeWithTag(AutomationTestTags.close(0)).performClick()
        settle()

        assertEquals(listOf("master", "close"), calls)
        onNodeWithTag(MASTER_ROW_TAG).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.TRACK_LIST).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.EMPTY).assertExists()
    }

    /**
     * Spec FR-006, contracts/automation-ui.md §2: the Master row stands after the last track and is laid out as a
     * track's row with its lane open: "Master" where a track's name stands, the lane's strip under it with the number
     * of the row after the last track, and the lane, under the master's own tag. It has nothing of a track: no header
     * to select, no mute, no solo and no menu.
     */
    @Test
    fun choosingMasterAutomationAddsARowTitledMasterAfterTheLastTrack() = runComposeUiTest {
        // The last track without an instrument's chip, so that its name is the one text of its header.
        setScreen(state(drums, bass.copy(label = null)))
        onNodeWithTag(MASTER_ROW_TAG).assertDoesNotExist()

        chooseMasterAutomation()

        assertEquals(listOf("master"), calls)
        val row = bounds(MASTER_ROW_TAG)
        assertDp(top(TimelineTestTags.header(1)) + CLOSED_ROW, row.top, "the Master row begins where the last track's row ends")
        assertDp(OPEN_ROW, row.bottom - row.top, "the Master row, as tall as a track's row with its lane")
        val title = masterTitle().assertIsDisplayed().getUnclippedBoundsInRoot()
        val strip = RowGeometry.HEADER_STRIP.dp
        assertTrue(title.top >= row.top - EDGE && title.bottom <= row.top + strip + EDGE, "the title ($title) is not in the row's first strip, from ${row.top}")
        // The title stands where a track's name stands: past the place of the track's colour and past 0:00, clear of the playhead at rest.
        val tracksHeader = hasTestTag(TimelineTestTags.header(1))
        val name = onNode(hasText("Bass") and (tracksHeader or hasAnyAncestor(tracksHeader)), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertDp(name.left, title.left, "the title begins where a track's name begins")
        val controls = listOf(AutomationTestTags.setting(2), AutomationTestTags.switch(2), AutomationTestTags.record(2), AutomationTestTags.menu(2), AutomationTestTags.close(2))
        for (tag in controls) {
            val at = onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(at.top >= row.top + strip - EDGE && at.bottom <= row.top + strip + RowGeometry.LANE_STRIP.dp + EDGE, "$tag ($at) is not in the lane's strip under the title")
        }
        val lane = bounds(AutomationTestTags.LANE_MASTER)
        assertDp(LANE, lane.bottom - lane.top, "the lane")
        assertDp(row.bottom, lane.bottom, "the lane ends the row")
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertIsDisplayed()
            .assertContentDescriptionContains(AutomationCopy.lane(MASTER, AutomationCopy.masterVolume, points = 0, on = false, unused = false), substring = true)
        // The lane is the master's and no track's, and the row has nothing of a track's header.
        onNodeWithTag(AutomationTestTags.lane(2)).assertDoesNotExist()
        for (tag in listOf(TimelineTestTags.header(2), TimelineTestTags.mute(2), TimelineTestTags.solo(2), TimelineTestTags.trackMenu(2))) {
            onNodeWithTag(tag).assertDoesNotExist()
        }
        // The tracks above it are as they were.
        assertDp(CLOSED_ROW, rowHeight(0), "the first track's row")
        onNodeWithTag(TimelineTestTags.mute(1)).assertExists()
    }

    /**
     * Spec FR-009, contracts/automation-ui.md §9: the row the entry opens lies below the last track, which is below
     * what the window shows when the tracks are many. The list follows the row as it grows and ends on it, whole.
     */
    @Test
    fun theMasterRowIsBroughtIntoViewBelowMoreTracksThanTheWindowShows() = runComposeUiTest {
        val many = (1..9).map { drums.copy(id = TrackId("m$it"), name = "Track $it") }
        setScreen(state(*many.toTypedArray()))
        onNodeWithTag(TimelineTestTags.header(8)).assertDoesNotExist()

        chooseMasterAutomation()

        masterTitle().assertIsDisplayed()
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertIsDisplayed()
        assertDp(OPEN_ROW, masterRowHeight(), "the Master row")
        assertTheMasterRowIsInView()
        assertDp(top(TimelineTestTags.header(8)) + CLOSED_ROW, top(MASTER_ROW_TAG), "the Master row follows the last track's")
        assertEquals(listOf("master"), calls, "bringing the row into view gave a command")
    }

    /**
     * Spec FR-010: a request to show a setting of the master brings the Master row into view from wherever the list
     * stood, and the list says when it has. A Master row that is open when the Timeline comes in front leaves the
     * list at its top: only a request and an opening move it.
     */
    @Test
    fun theMasterRowOfASettingToShowIsBroughtIntoView() = runComposeUiTest {
        val many = (1..9).map { drums.copy(id = TrackId("m$it"), name = "Track $it") }
        setScreen(state(*many.toTypedArray()).copy(masterLane = masterLane()))
        onNodeWithTag(TimelineTestTags.header(0)).assertIsDisplayed()
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertDoesNotExist()

        // What the ViewModel does when it acts on the request: the master's lane on the setting, and the row to bring into view.
        screen.value = screen.value.copy(revealRow = RackTarget.Master)
        settle()

        assertEquals(listOf("revealed"), calls)
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertIsDisplayed()
        onNodeWithTag(AutomationTestTags.record(9)).assertIsDisplayed()
        assertTheMasterRowIsInView()

        // A row that is in view whole is left where it is.
        val top = top(MASTER_ROW_TAG)
        screen.value = screen.value.copy(revealRow = RackTarget.Master)
        settle()
        assertEquals(listOf("revealed", "revealed"), calls)
        assertDp(top, top(MASTER_ROW_TAG), "the row that was in view")
    }

    /**
     * The request as the ViewModel makes it (spec FR-010; Phase 9 review R7): the master's lane and the row to bring
     * into view arrive in one state for a row that is closed, so the list is asked for the row while it has no height
     * yet, and follows it as it grows. One report, and the row whole in view at its height.
     */
    @Test
    fun aClosedMasterRowAskedForWithItsLaneInOneStateIsFollowedIntoView() = runComposeUiTest {
        val many = (1..9).map { drums.copy(id = TrackId("m$it"), name = "Track $it") }
        setScreen(state(*many.toTypedArray()))
        onNodeWithTag(TimelineTestTags.header(0)).assertIsDisplayed()

        screen.value = screen.value.copy(masterLane = masterLane(), revealRow = RackTarget.Master)
        settle()

        assertEquals(listOf("revealed"), calls)
        assertDp(OPEN_ROW, masterRowHeight(), "the Master row")
        assertTheMasterRowIsInView()
    }

    /**
     * The story's fifth scenario (spec FR-010): "Show automation" on the master's fader opens the Master row "and the
     * mixer does not cover it". The row is the list's last and the sheet stays at half height over the list's foot: the
     * foot makes room for the sheet, and the row is brought into view above it.
     */
    @Test
    fun withTheMixerAtHalfHeightTheMasterRowToShowIsBroughtClearOfTheSheet() = runComposeUiTest {
        val many = (1..5).map { drums.copy(id = TrackId("m$it"), name = "Track $it") }
        setScreen(state(*many.toTypedArray()))
        openMixerAtHalfHeight()

        // What the ViewModel does when it acts on the request: the master's lane on the setting, and the row to bring into view.
        screen.value = screen.value.copy(masterLane = masterLane(), revealRow = RackTarget.Master)
        settle()

        assertEquals(listOf("revealed"), calls)
        val row = bounds(MASTER_ROW_TAG)
        val sheet = top(MixerTestTags.HANDLE)
        assertDp(OPEN_ROW, row.bottom - row.top, "the Master row")
        assertTrue(row.top >= top(TimelineTestTags.TRACK_LIST) - EDGE, "the Master row ($row) lies above the list")
        assertTrue(row.bottom <= sheet + EDGE, "the mixer's sheet (from $sheet) lies over the Master row ($row)")
    }

    /**
     * Spec FR-009 and the story's first four scenarios: the entry reads "Master automation" for a master without a
     * curve; a tap on the line of the open row's lane adds a point to the master volume's curve; the entry reads
     * "Hide master automation" while the row is open; Close, named so too, removes the row; and the entry then counts
     * the master's one curve.
     */
    @Test
    fun theEntryReadsHideMasterAutomationWhileTheRowIsOpenAndCountsTheMastersCurvesAfterwards() = runComposeUiTest {
        setProject(mix, lane = false)
        openOverflow()
        onNodeWithTag(AutomationTestTags.OVERFLOW_MASTER).assertTextEquals(AutomationCopy.masterAutomation)
        chooseOverflowEntry()
        val shown = assertNotNull(screen.value.masterLane, "the master's lane is closed")
        assertEquals<AutomationTarget>(AutomationTarget.MasterVolume, shown.target, "the Master row opens on another setting than the master volume")
        onNodeWithTag(AutomationTestTags.LANE_MASTER)
            .assertContentDescriptionContains(AutomationCopy.lane(MASTER, AutomationCopy.masterVolume, points = 0, on = false, unused = false), substring = true)

        // On the dashed line of the master volume's present value.
        tapMasterLane(TAP_BEAT, shown.scale.travelOf(shown.plain))

        assertEquals(listOf<AutomationTarget>(AutomationTarget.MasterVolume), addedTo, "the tap added a point to another setting, or to none")
        onNodeWithTag(AutomationTestTags.LANE_MASTER)
            .assertContentDescriptionContains(AutomationCopy.lane(MASTER, AutomationCopy.masterVolume, points = 1, on = true, unused = false), substring = true)
        assertEquals(mix.automation(drumsVolume), assertNotNull(document).automation(drumsVolume), "a track's curve has changed")
        openOverflow()
        onNodeWithTag(AutomationTestTags.OVERFLOW_MASTER).assertTextEquals(AutomationCopy.hideMasterAutomation)
        chooseOverflowEntry()
        onNodeWithTag(MASTER_ROW_TAG).assertDoesNotExist()

        // Opened again and closed by the row's own Close, which is named as the entry is.
        chooseMasterAutomation()
        onNodeWithTag(AutomationTestTags.close(2)).assertContentDescriptionEquals(AutomationCopy.hideMasterAutomation).performClick()
        settle()

        assertEquals(listOf("master", "master", "master", "close"), calls)
        onNodeWithTag(MASTER_ROW_TAG).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertDoesNotExist()
        openOverflow()
        onNodeWithTag(AutomationTestTags.OVERFLOW_MASTER).assertTextEquals("${AutomationCopy.masterAutomation} · 1")
    }

    /** Spec FR-057: the Master row opens by growing from no height to its own over the standard duration, the rows above it where they were. */
    @Test
    fun theMasterRowGrowsFromNoHeightOverTheStandardDuration() = runComposeUiTest {
        setScreen(state(drums, bass))
        val above = top(TimelineTestTags.header(1))

        setLane(RackTarget.Master, open = true)
        repeat(3) { mainClock.advanceTimeByFrame() }

        val early = masterRowHeight()
        // From no height, not from a closed row's: three frames in it is lower than a track's closed row.
        assertTrue(early < CLOSED_ROW, "three frames in, the row is on its way from no height: $early")
        assertTrue(shows(AutomationTestTags.LANE_MASTER), "the row grows over bare ground: its lane is not composed")
        settle()
        assertDp(OPEN_ROW, masterRowHeight(), "and arrives")
        assertDp(above, top(TimelineTestTags.header(1)), "the rows above the Master row")
    }

    @Test
    fun underReduceMotionTheMasterRowIsWholeOnTheNextFrameAndGoneOnTheNext() = runComposeUiTest {
        setScreen(state(drums, bass), reduceMotion = true)

        setLane(RackTarget.Master, open = true)
        repeat(3) { mainClock.advanceTimeByFrame() }

        assertDp(OPEN_ROW, masterRowHeight(), "the Master row, at once")

        setLane(RackTarget.Master, open = false)
        repeat(3) { mainClock.advanceTimeByFrame() }

        assertFalse(shows(MASTER_ROW_TAG), "the Master row is still in the list")
    }

    /**
     * `compose-animations`: what leaves stays composed until its transition has ended. While the Master row closes,
     * its title, its strip and its lane are still on show in what is left of the row and no command comes of them;
     * when the row has shrunk to nothing it has left the list.
     */
    @Test
    fun whileTheMasterRowClosesItsLaneStaysOnShowAndTakesNothing() = runComposeUiTest {
        setScreen(state(drums, bass))
        chooseMasterAutomation()

        setLane(RackTarget.Master, open = false)
        repeat(3) { mainClock.advanceTimeByFrame() }

        // Its title's strip and the lane's are still inside what is left of the row.
        val midway = masterRowHeight()
        assertTrue(midway > RowGeometry.HEADER_STRIP.dp + RowGeometry.LANE_STRIP.dp && midway < OPEN_ROW + 1.dp, "three frames in, the row is on its way: $midway")
        masterTitle().assertExists()
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertExists()
        onNodeWithTag(AutomationTestTags.setting(2)).assertExists()
        onNodeWithTag(AutomationTestTags.close(2)).performClick()
        assertEquals(listOf("master"), calls, "the leaving strip's Close was taken as a command")

        settle()
        onNodeWithTag(MASTER_ROW_TAG).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.setting(2)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.close(2)).assertDoesNotExist()
    }

    /**
     * Spec FR-006: the Master row is no track. A clip dragged down from the last track's row over the master's lane
     * has crossed no row: by the rows' heights alone it would be counted as one row down.
     */
    @Test
    fun aClipDraggedDownOverTheMasterRowStaysOnTheLastTrack() = runComposeUiTest {
        setScreen(state(drums, bass).copy(masterLane = masterLane()))

        onNodeWithTag(TimelineTestTags.clip(1)).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(0f, 0f))
            moveBy(Offset(0f, 120f * densityScale))
            moveBy(Offset(0f, 130f * densityScale))
            up()
        }
        settle()

        assertEquals("lift(c2)", moves.first(), "the long press lifted the clip: $moves")
        assertEquals("drag(c2,0)", moves[moves.lastIndex - 1], "no row down: $moves")
        assertEquals("end", moves.last())
    }

    /**
     * Spec FR-006 (feature 011, FR-026): a file dropped over the Master row is dropped below the tracks, where it
     * becomes a new track, as it was before the row was there.
     */
    @Test
    fun aDropOverTheMasterRowIsADropBelowTheTracks() = runComposeUiTest {
        val listState = LazyListState()
        screen.value = state(drums, bass).copy(masterLane = masterLane())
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

        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertExists()
        assertDp(OPEN_ROW, masterRowHeight(), "a Master row that is open when the list is first shown has its height at once")
        assertEquals(DropZone.TrackLane(bassId), zoneAt(CLOSED_ROW * 2 - 2.dp))
        assertEquals(DropZone.TimelineSpace, zoneAt(CLOSED_ROW * 2 + 2.dp), "at the Master row's top")
        assertEquals(DropZone.TimelineSpace, zoneAt(CLOSED_ROW * 2 + 200.dp), "inside the master's lane")
        assertEquals(DropZone.TimelineSpace, zoneAt(CLOSED_ROW * 2 + OPEN_ROW + 20.dp), "below the Master row")
    }

    /** Spec FR-006: nothing of the Master row selects. A tap on a track's header selects the track; one on the Master row's title selects nothing and is no command. */
    @Test
    fun aTapOnTheMasterRowsTitleSelectsNothing() = runComposeUiTest {
        setScreen(state(drums, bass).copy(masterLane = masterLane()))
        onNodeWithTag(TimelineTestTags.header(1)).performClick()
        settle()
        assertEquals(listOf("t2"), selected, "a tap on a track's header selects its track")

        masterTitle().performClick()
        settle()

        assertEquals(listOf("t2"), selected, "a tap on the Master row's title selected a track")
        assertTrue(calls.isEmpty(), "a tap on the Master row's title gave a command: $calls")
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertExists()
    }

    /**
     * Spec FR-005: a window that takes one lane at a time counts the Master row as a lane. Opening it closes a
     * track's lane, and opening a track's lane closes it; the window's rule closes them, no command does.
     */
    @Test
    fun inAPhonesWindowTheMasterRowAndATracksLaneCloseEachOther() = runComposeUiTest {
        setWindow(state(drums, bass), PHONE)
        chooseAutomation(0)
        onNodeWithTag(AutomationTestTags.lane(0)).assertExists()

        chooseMasterAutomation()

        assertEquals(listOf("open", "master"), calls, "the track's lane is closed by the window's rule and by no command")
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertExists()
        onNodeWithTag(AutomationTestTags.lane(0)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.setting(0)).assertDoesNotExist()
        assertDp(CLOSED_ROW, rowHeight(0), "the first row, closed again")
        assertDp(OPEN_ROW, masterRowHeight(), "the Master row")

        chooseAutomation(1)

        assertEquals(listOf("open", "master", "open"), calls, "the Master row is closed by the window's rule and by no command")
        onNodeWithTag(AutomationTestTags.lane(1)).assertExists()
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertDoesNotExist()
        onNodeWithTag(MASTER_ROW_TAG).assertDoesNotExist()
        assertDp(OPEN_ROW, bottom(AutomationTestTags.lane(1)) - top(TimelineTestTags.header(1)), "the second row with its lane")
    }

    /** Spec FR-005: in a window at least 600 dp wide and 480 dp tall the Master row and a track's lane are open together. */
    @Test
    fun inAWindowWithTheRoomTheMasterRowAndATracksLaneStayOpenTogether() = runComposeUiTest {
        setWindow(state(drums, bass), ROOMY)
        chooseAutomation(0)

        chooseMasterAutomation()

        assertEquals(listOf("open", "master"), calls)
        onNodeWithTag(AutomationTestTags.lane(0)).assertExists()
        onNodeWithTag(AutomationTestTags.LANE_MASTER).assertExists()
        assertDp(OPEN_ROW, masterRowHeight(), "the Master row")
        assertDp(OPEN_ROW, rowHeight(0), "the first row keeps its lane")
    }

    /**
     * Spec FR-053, contracts/automation-ui.md §2: in a window shorter than 480 dp the Master row is the lane's strip,
     * led by "Master" as a track's is by its name, over a lane of 112 dp, whole in view above the transport bar.
     */
    @Test
    fun heldSidewaysTheMasterRowIsItsStripLedByMasterOverItsLane() = runComposeUiTest {
        setWindow(state(drums, bass), SIDEWAYS)

        chooseMasterAutomation()

        val height = RowGeometry.height(RowKind.MasterLane, LaneLayout.Short).dp
        assertEquals(48.dp + 112.dp, height)
        val row = bounds(MASTER_ROW_TAG)
        assertDp(height, row.bottom - row.top, "the Master row, 48 + 112 dp")
        val lane = bounds(AutomationTestTags.LANE_MASTER)
        assertDp(112.dp, lane.bottom - lane.top, "the lane")
        assertDp(row.top + 48.dp, lane.top, "the lane's strip alone lies above the lane")
        // The name is the text under the strip's tag for it, on the text itself or on what holds it; the row's number is the one after the last track's.
        val tagged = hasTestTag(AutomationTestTags.track(2))
        val name = onNode(hasText(MASTER) and (tagged or hasAnyAncestor(tagged)), useUnmergedTree = true).getUnclippedBoundsInRoot()
        val setting = bounds(AutomationTestTags.setting(2))
        assertTrue(name.right <= setting.left + EDGE, "\"Master\" ($name) stands before the setting's name ($setting)")
        assertTrue(name.top >= row.top - EDGE && name.bottom <= lane.top + EDGE, "\"Master\" ($name) is not in the strip above the lane (${lane.top})")
        assertTheMasterRowIsInView()
        assertTrue(row.bottom <= top(ROOT_TAG) + EDGE, "the Master row ($row) ends under the transport bar")
    }

    /**
     * contracts/automation-ui.md §2: beside the pinned headers the Master row's title stands in the header column, in
     * the 96 dp of a track's header, over the lane's controls, and the lane takes the row's whole height beside them.
     */
    @Test
    fun besideThePinnedHeadersTheMasterRowsTitleStandsOverTheLanesControls() = runComposeUiTest {
        setWindow(state(drums, bass), DESK)

        chooseMasterAutomation()

        val height = RowGeometry.height(RowKind.MasterLane, LaneLayout.Column).dp
        val row = bounds(MASTER_ROW_TAG)
        assertDp(height, row.bottom - row.top, "the Master row")
        assertDp(top(TimelineTestTags.header(1)) + RowGeometry.ROW_COLUMN.dp, row.top, "the Master row begins where the last track's row ends")
        val lane = bounds(AutomationTestTags.LANE_MASTER)
        assertDp(height, lane.bottom - lane.top, "the lane, as tall as the row")
        assertDp(HEADER_COLUMN, lane.left - row.left, "the lane begins where the header column ends")
        val title = masterTitle().assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(title.right <= lane.left + EDGE, "the title ($title) is not in the header column, which ends at ${lane.left}")
        assertTrue(title.top >= row.top - EDGE && title.bottom <= row.top + RowGeometry.ROW_COLUMN.dp + EDGE, "the title ($title) is not in the place of a track's header, from ${row.top}")
        for (tag in listOf(AutomationTestTags.setting(2), AutomationTestTags.switch(2), AutomationTestTags.record(2), AutomationTestTags.menu(2), AutomationTestTags.close(2))) {
            val at = onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(at.top >= row.top + RowGeometry.ROW_COLUMN.dp - EDGE && at.right <= lane.left + EDGE, "$tag ($at) is not in the header column under the title")
        }
        for (tag in listOf(TimelineTestTags.header(2), TimelineTestTags.mute(2), TimelineTestTags.solo(2), TimelineTestTags.trackMenu(2))) {
            onNodeWithTag(tag).assertDoesNotExist()
        }
        assertTheMasterRowIsInView()
    }

    private fun distance(a: Color, b: Color): Float = maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))

    private fun DpRect.edges(): List<Dp> = listOf(left, top, right, bottom)

    private companion object {
        const val WINDOW = "window"

        /** A pass's notice as the session words it: what was written, and on which track. */
        const val RECORDED = "Recorded: Volume, Drums"

        /** A hand-over's notice as the session words it: the setting a hand took over, and its track. */
        const val HANDED_OVER = "Automation off: Volume, Drums"

        /** The entries of the lane's menu and of a control's that the cases read, by their keys. */
        const val ENTRY_SWITCH = "switch"
        const val ENTRY_CLEAR = "clear"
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

        /**
         * And the windows of the header column's cases: one tall enough for three rows with their lanes, the narrowest
         * that still takes any number of lanes, as tall, one that is wide enough for the column and too short for it,
         * and a fold's inner screen, as tall as its outer one ([PHONE]).
         */
        val HIGH_DESK = DpSize(900.dp, 1100.dp)
        val NARROWEST_ROOMY = DpSize(600.dp, 1100.dp)
        val WIDE_AND_SHORT = DpSize(900.dp, 420.dp)
        val UNFOLDED = DpSize(900.dp, 740.dp)

        /**
         * The density of the cases whose window changes under a finger: under that of every device's screen at the
         * widest of their windows, and one at which each side of each of those windows is a whole number of pixels, so
         * that the host keeps it for all of them.
         */
        const val ONE_DENSITY = 0.4f

        /** A drag's move and the end of its step, as the cases count them. */
        const val MOVE = "move"
        const val SETTLE = "settle"

        /** Where the dragged point stands: far enough into the lane for a move of the touch slop toward its start, and in a phone's window after any lead-in. */
        const val DRAG_BEAT = 5.0

        /** A point past the next row's clip, far enough from the lane's edges for its readout to stand over it while the view scrolls and zooms. */
        const val FAR_BEAT = 12.0

        /** How far the finger goes on after the touch slop in the case that scrolls: three beats at the view's 20 dp a beat. */
        val SCROLLED = 60.dp

        /** What a place under the header column's four rows may be off by, in pixels: each row is rounded to whole pixels by itself. */
        const val COLUMN_ROUNDING = 3

        /** The readout of the selected point in the first row's lane. */
        val LANE_READOUT = "${AutomationTestTags.lane(0)}.readout"

        /** A track's strip and its lane; and with the lane's strip and the automation lane in the lane's place. */
        val CLOSED_ROW = 56.dp + 88.dp
        val LANE = 168.dp
        val OPEN_ROW = 56.dp + 48.dp + LANE

        /** The Master row's name: its title, and a screen reader's word for its lane. */
        const val MASTER = "Master"

        /** The column of the pinned headers (`headerColumnWidth`). */
        val HEADER_COLUMN = 200.dp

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

        /** The drums' pan in the open project, in percent: half left. */
        const val HALF_LEFT = -50

        /** The gain the drums' volume curve holds, seven tenths of the way up the fader's travel, and the beats of its two points. */
        const val LOUD_DB = 0f
        const val CURVE_FROM = 4.0
        const val CURVE_TO = 14.0

        /** The stretch of a lane that is read for a line: past the clip that lies under the lane, between the volume curve's two points and clear of their discs. */
        const val LINE_FROM = 9.0
        const val LINE_TO = 13.0

        /** A line's pixels are lighter than this and what a lane draws around a line darker, as the mean of the three channels. */
        const val LIGHT = 0.5f

        /** A whole line covers its row, a dashed one about half of it, its dashes and its gaps being 4 dp each, and a row without a line has next to nothing. */
        const val WHOLE = 0.9f
        const val DASHED_LEAST = 0.3f
        const val DASHED_MOST = 0.7f
        const val BARE = 0.05f

        /** The rows of a lane's list that the cases press, by their keys. */
        const val ROW_VOLUME = "volume"
        const val ROW_PAN = "pan"
        const val ROW_REVERB_MIX = "effect.0.mix"

        /** The reverb's two knobs as a lane's header names them, each with its effect. */
        const val REVERB_MIX = "Reverb · Mix"
        const val REVERB_DECAY = "Reverb · Decay"

        /** Where a tap adds a point, and how far from it the point may stand after the rounding to whole pixels. */
        const val TAP_BEAT = 12.0
        const val NEAR_BEATS = 0.1

        /** The pan's two ends in percent, and the beats over which the sweep goes from one to the other. */
        const val FULL = 100f
        const val SWEEP_BEATS = 16.0

        /** The tempo of the script that a case moves by hand: 120 beats a minute. */
        const val BEATS_PER_SECOND = 2.0

        /** The knob's arc, as `Knob` draws it: from 135° over three quarters of a turn. */
        const val ARC_START = 135f
        const val ARC_SWEEP = 270f

        /**
         * Where the pan knob's arc is probed along its travel: near each end, and on each side of the centre, clear of
         * the pointer and the arc's round end there and of the automation mark in the knob's top corner.
         */
        const val NEAR_LEFT = 0.06f
        const val LEFT_OF_CENTRE = 0.43f
        const val RIGHT_OF_CENTRE = 0.57f
        const val NEAR_RIGHT = 0.94f
    }
}
