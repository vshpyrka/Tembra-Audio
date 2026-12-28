package audio.tembra.ui.timeline.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.TempoMap
import audio.tembra.core.timeline.LaneLayout
import audio.tembra.core.timeline.RowGeometry
import audio.tembra.core.timeline.RowKind
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.automation.AutomationLane
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.automation.LaneColumn
import audio.tembra.ui.automation.LaneStrip
import audio.tembra.ui.automation.LaneUi
import audio.tembra.ui.automation.WritingSource
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.session.LiveTakeUi
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.TimelineLayout
import audio.tembra.ui.timeline.TimelineUiState
import audio.tembra.ui.timeline.TrackUi

/**
 * One track as the list renders it (contracts/timeline-screen.md "Layouts"): on expanded windows the pinned
 * 200 dp [TrackHeader] beside the lane in one 96 dp row; elsewhere the 56 dp [TrackHeaderCompact] strip above an
 * 88 dp lane, as the phone design draws it. The header's intents are the track's; the lane's are the clips'.
 *
 * While the track's automation lane is open (feature 015, spec FR-004, FR-053; contracts/automation-ui.md §2) the row
 * is as tall as `RowGeometry` says for [laneLayout]: under the header strip the lane's own strip of controls and a
 * 168 dp lane; beside the header column a lane of the row's whole height with the controls under the track's header
 * and, while points are selected, the point bar in two rows under the controls;
 * and in a window shorter than 480 dp ([LaneLayout.Short]) the lane's strip in the place of the track's header strip,
 * led by the track's colour and name, over a lane of 112 dp, so that the ruler, the strip, the lane and the transport
 * bar are in view together on a phone held sideways. The clips are drawn dimmed under the [AutomationLane] and take no
 * touch; scrolling and zooming go on through the box that holds both. One transition runs the row's height and the
 * dimming together over the standard duration, and the rows below move with it; under reduce motion it is complete on
 * the next frame (spec FR-057). Its value is read where the row is measured and where the clips are drawn, so the
 * transition recomposes nothing.
 */
@Composable
internal fun TrackRow(
    track: TrackUi,
    index: Int,
    firstClipIndex: Int,
    state: TimelineUiState,
    layout: TimelineLayout,
    callbacks: TimelineCallbacks,
    modifier: Modifier = Modifier,
    inputTelemetry: InputTelemetry = InputTelemetry { _, _ -> },
    /** The index of the track's first pattern clip among every pattern clip of the project, for the clips' tags (feature 014). */
    firstPatternIndex: Int = 0,
    /** Automation's commands for the row's lane and the menu's "Automation" (feature 015). */
    automation: AutomationCallbacks = AutomationCallbacks.None,
    /** The values the curves give their settings, read per frame by the lane and its header; null in previews and tests without a session. */
    values: AutomationTelemetry? = null,
    /** How many rows a pointer has crossed that went the given pixels down from this row's middle: the list's answer; null where every row is as tall as this one. */
    rowsCrossed: ((dyPx: Float) -> Int)? = null,
    /** How the row is arranged while its lane is open (feature 015, spec FR-053): the [layout]'s own arrangement, or the short one where the window's height asks for it. */
    laneLayout: LaneLayout = layout.laneLayout,
) {
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val tempoMap = TempoMap(state.tempo, state.timeSignature)
    val liveTake = state.liveTake?.takeIf { it.trackId == track.id }
    val selected = state.selection.trackIdOrNull == track.id
    val isFirst = index == 0
    val isLast = index == state.tracks.lastIndex
    // One row's pitch: what a vertical drag divides by to count the tracks crossed where the list gives no answer.
    val rowPitch = if (layout.pinnedHeaders) spacing.laneHeightExpanded else HeaderHeight + spacing.laneHeightCompact
    // The open menus live here, above the two row forms, so a window crossing the expanded line keeps them open on the
    // same track or clip (feature 011, spec FR-007); saveable, so scrolling the row away and back keeps them too.
    var trackMenuOpen by rememberSaveable { mutableStateOf(false) }
    var clipMenu by rememberSaveable { mutableStateOf<String?>(null) }
    val menuClip = clipMenu?.let(::ClipId)
    val onMenuClip: (ClipId?) -> Unit = { clipMenu = it?.value }

    // The automation lane (feature 015). The transition's one value is kept as a State and read in the layout and the
    // draw phase only.
    val owner = remember(track.id) { RackTarget.Track(track.id) }
    val onAutomation: () -> Unit = { if (track.lane != null) automation.onCloseLane(owner) else automation.onOpenLane(owner) }
    val transition = updateTransition(targetState = track.lane != null, label = "automationLane")
    // What the row shows of its lane (`compose-animations`: what leaves stays composed until its transition has
    // ended): the lane the track has, and while the row closes the one it had, which stays on show and takes no
    // gesture until the row has shrunk over it. Without this the lane and its strip would go at the first frame and
    // the row shrink over bare ground. The transition's ends are read here, its frames are not.
    val last = remember { LastLane() }
    track.lane?.let { last.lane = it }
    val closing = track.lane == null && (transition.currentState || transition.isRunning)
    // The header's parts are drawn as they were while the row closes; the lane itself takes no gesture then.
    val header = track.lane ?: last.lane?.takeIf { closing }
    val lane = if (closing) header?.copy(locked = true) else header
    // A strip that is leaving says nothing more: its switch and its Close are drawn and no command comes of them.
    val laneCallbacks = if (closing) AutomationCallbacks.None else automation
    val growth = transition.animateFloat(
        transitionSpec = { tween(motion.effectiveDuration, easing = motion.standardEasing) },
        label = "automationLaneGrowth",
    ) { open -> if (open) 1f else 0f }
    val clipAlpha = remember(growth) { { 1f + (DIMMED_CLIP_ALPHA - 1f) * growth.value } }
    val closedHeight = RowGeometry.height(RowKind.Track, laneLayout).dp
    val openHeight = RowGeometry.height(RowKind.TrackWithLane, laneLayout).dp
    // The value the setting takes from its curve at the playhead, for the header's readout and the lane; a reader is
    // made once for the setting on show, never per frame.
    val live = remember(values, lane?.target, lane?.playing) { if (lane != null && lane.playing) values?.valueOf(lane.target) else null }
    // What a pass writes to the lane's setting (spec FR-035): asked only while the setting is armed and the project
    // plays, which is when its lane draws at every frame; a reader is made once for the setting on show.
    val recording = lane != null && lane.armed && state.isPlaying && !closing
    val writing = remember(values, lane?.target, recording) { if (lane != null && recording) values?.writingOf(lane.target) else null }
    // What the header's own control shares for its automation: the commands of its menu and its grip, the values it
    // draws from while the project plays, and that no setting is armed while a count-in or a take runs.
    val controls = remember(automation, values, state.isPlaying, state.takeRunning) { ControlAutomation(automation, values, state.isPlaying, state.takeRunning) }
    // One layout modifier for the row's life: made anew at each composition it would measure the row again at each.
    val grown = remember(closedHeight, openHeight, growth) { Modifier.grownHeight(closedHeight, openHeight, growth) }

    if (layout.pinnedHeaders) {
        Row(modifier = modifier.fillMaxWidth().then(grown).height(if (lane != null) openHeight else closedHeight)) {
            Column(modifier = Modifier.width(spacing.headerColumnWidth).fillMaxHeight().background(TembraTheme.daw.surfaceLevel1)) {
                TrackHeader(
                    track = track,
                    index = index,
                    selected = selected,
                    expanded = state.expandedTrack == track.id,
                    isFirst = isFirst,
                    isLast = isLast,
                    onSelect = { callbacks.onSelectTrack(track.id) },
                    onMute = { callbacks.onToggleMute(track.id) },
                    onSolo = { callbacks.onToggleSolo(track.id) },
                    onGain = { callbacks.onGain(track.id, it) },
                    onExpand = { callbacks.onExpandTrack(if (it) track.id else null) },
                    onSettings = { callbacks.onTrackSettings(track.id) },
                    onEffects = { callbacks.onTrackEffects(track.id) },
                    onAddAudio = { callbacks.onAddAudio(track.id) },
                    onMoveUp = { callbacks.onMoveTrack(track.id, -1) },
                    onMoveDown = { callbacks.onMoveTrack(track.id, 1) },
                    onDelete = { callbacks.onDeleteTrack(track.id) },
                    onArm = { callbacks.onArm(track.id) },
                    onPads = { callbacks.onOpenPads(track.id) },
                    onAddPattern = { callbacks.onAddPattern(track.id) },
                    canOpenPads = state.canOpenPads,
                    canReorder = state.canMoveOrDeleteTrack,
                    inputTelemetry = inputTelemetry,
                    onResetClip = { callbacks.onResetClip(track.id) },
                    onAutomation = onAutomation,
                    controls = controls,
                    menuOpen = trackMenuOpen,
                    onMenuOpen = { trackMenuOpen = it },
                    modifier = Modifier.height(spacing.laneHeightExpanded),
                )
                // The lane's controls stand under the track's header, in the column's own arrangement of them, and the
                // point bar under those while points are selected.
                if (header != null) {
                    LaneColumn(
                        lane = header,
                        row = index,
                        live = live,
                        callbacks = laneCallbacks,
                        modifier = Modifier.fillMaxWidth(),
                        playing = state.isPlaying,
                        signature = state.timeSignature,
                    )
                }
            }
            LaneArea(
                track = track,
                lane = lane,
                index = index,
                firstClipIndex = firstClipIndex,
                firstPatternIndex = firstPatternIndex,
                state = state,
                callbacks = callbacks,
                automation = automation,
                live = live,
                writing = writing,
                height = if (lane != null) openHeight else spacing.laneHeightExpanded,
                rowPitch = rowPitch,
                rowsCrossed = rowsCrossed,
                clipAlpha = clipAlpha,
                tempoMap = tempoMap,
                liveTake = liveTake,
                inputTelemetry = inputTelemetry,
                menuClip = menuClip,
                onMenuClip = onMenuClip,
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        // The short arrangement (spec FR-053): the lane's strip stands in the place of the track's own. Which of the two
        // is composed follows the lane on show alone, the frames in which the row closes over it included: the strips
        // change places in the frame the row begins to grow and in the one in which it has closed, so every frame has
        // one of them at the row's top and none has both. From the first frame of the transition to its last the
        // content is the open row's, and what the row has not grown to show of it is clipped, as in the other
        // arrangements.
        val inTracksPlace = laneLayout == LaneLayout.Short
        Column(modifier = modifier.fillMaxWidth().then(grown)) {
            if (header == null || !inTracksPlace) {
                TrackHeaderCompact(
                    track = track,
                    index = index,
                    selected = selected,
                    isFirst = isFirst,
                    isLast = isLast,
                    onSelect = { callbacks.onSelectTrack(track.id) },
                    onMute = { callbacks.onToggleMute(track.id) },
                    onSolo = { callbacks.onToggleSolo(track.id) },
                    onSettings = { callbacks.onTrackSettings(track.id) },
                    onEffects = { callbacks.onTrackEffects(track.id) },
                    onAddAudio = { callbacks.onAddAudio(track.id) },
                    onMoveUp = { callbacks.onMoveTrack(track.id, -1) },
                    onMoveDown = { callbacks.onMoveTrack(track.id, 1) },
                    onDelete = { callbacks.onDeleteTrack(track.id) },
                    onArm = { callbacks.onArm(track.id) },
                    onPads = { callbacks.onOpenPads(track.id) },
                    onAddPattern = { callbacks.onAddPattern(track.id) },
                    canOpenPads = state.canOpenPads,
                    onRecord = callbacks.onRecord,
                    recordState = state.recordPhase,
                    canReorder = state.canMoveOrDeleteTrack,
                    inputTelemetry = inputTelemetry,
                    onResetClip = { callbacks.onResetClip(track.id) },
                    onAutomation = onAutomation,
                    menuOpen = trackMenuOpen,
                    onMenuOpen = { trackMenuOpen = it },
                    // Just past 0:00, so the playhead at rest falls between the dot and the name.
                    nameStart = with(LocalDensity.current) { state.viewport.leadInPx.toFloat().toDp() } + spacing.sm,
                )
            }
            if (header != null) {
                LaneStrip(
                    lane = header,
                    row = index,
                    live = live,
                    callbacks = laneCallbacks,
                    modifier = Modifier.fillMaxWidth(),
                    playing = state.isPlaying,
                    signature = state.timeSignature,
                    leadsWithTrack = inTracksPlace,
                )
            }
            LaneArea(
                track = track,
                lane = lane,
                index = index,
                firstClipIndex = firstClipIndex,
                firstPatternIndex = firstPatternIndex,
                state = state,
                callbacks = callbacks,
                automation = automation,
                live = live,
                writing = writing,
                height = if (lane != null) RowGeometry.laneHeight(laneLayout).dp else spacing.laneHeightCompact,
                rowPitch = rowPitch,
                rowsCrossed = rowsCrossed,
                clipAlpha = clipAlpha,
                tempoMap = tempoMap,
                liveTake = liveTake,
                inputTelemetry = inputTelemetry,
                menuClip = menuClip,
                onMenuClip = onMenuClip,
            )
        }
    }
}

/**
 * The row's lane, [height] tall: the track's clips, and over them the automation lane while it is open (feature 015).
 * The clips' lane lies under the automation lane then and gets no pointer, so the box that holds both carries the
 * timeline's scroll and zoom, which take what the automation lane leaves.
 */
@Composable
private fun LaneArea(
    track: TrackUi,
    /** The lane on show over the clips: the track's, or the one it had while the row closes over it. */
    lane: LaneUi?,
    index: Int,
    firstClipIndex: Int,
    firstPatternIndex: Int,
    state: TimelineUiState,
    callbacks: TimelineCallbacks,
    automation: AutomationCallbacks,
    live: LiveValue?,
    /** What a pass is writing to the lane's setting, read in the lane's draw block; null while nothing can be. */
    writing: WritingSource?,
    height: Dp,
    rowPitch: Dp,
    rowsCrossed: ((dyPx: Float) -> Int)?,
    clipAlpha: () -> Float,
    tempoMap: TempoMap,
    liveTake: LiveTakeUi?,
    inputTelemetry: InputTelemetry,
    menuClip: ClipId?,
    onMenuClip: (ClipId?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gestures = if (lane != null) Modifier.viewportGestures(dragScrolls = true, onZoomAround = callbacks.onZoomAround, onScrollBy = callbacks.onScrollBy) else Modifier
    Box(modifier = modifier.fillMaxWidth().height(height).then(gestures)) {
        TrackLane(
            track = track,
            index = index,
            firstClipIndex = firstClipIndex,
            viewport = state.viewport,
            selection = state.selection,
            signature = state.timeSignature,
            grid = state.grid,
            height = height,
            onSelectClip = { callbacks.onSelectClip(track.id, it) },
            onClearSelection = callbacks.onClearSelection,
            onZoomAround = callbacks.onZoomAround,
            onScrollBy = callbacks.onScrollBy,
            drag = state.drag,
            rowPitch = rowPitch,
            canSplit = state.canSplit,
            onClipDragStart = callbacks.onClipDragStart,
            onClipDrag = callbacks.onClipDrag,
            onClipDragEnd = callbacks.onClipDragEnd,
            onClipDragCancel = callbacks.onClipDragCancel,
            onSplit = callbacks.onSplit,
            onDeleteClip = callbacks.onDeleteClip,
            canSetFollowsTempo = !state.takeRunning,
            onSetFollowsTempo = callbacks.onSetFollowsTempo,
            firstPatternIndex = firstPatternIndex,
            onOpenPattern = callbacks.onOpenPattern,
            onDuplicateClip = callbacks.onDuplicateClip,
            onPatternLonger = {
                callbacks.onSelectClip(track.id, it)
                callbacks.onClipLonger()
            },
            onPatternShorter = {
                callbacks.onSelectClip(track.id, it)
                callbacks.onClipShorter()
            },
            canEditPatterns = state.canOpenPads,
            handleDrag = state.handleDrag,
            onHandleDragStart = callbacks.onHandleDragStart,
            onHandleDrag = callbacks.onHandleDrag,
            onHandleDragEnd = callbacks.onHandleDragEnd,
            onHandleDragCancel = callbacks.onHandleDragCancel,
            menuClip = menuClip,
            onMenuClip = onMenuClip,
            tempoMap = tempoMap,
            liveTake = liveTake,
            inputTelemetry = inputTelemetry,
            // The clips are the track's own again from the moment its lane is asked to close.
            dimmed = track.lane != null,
            clipAlpha = clipAlpha,
            rowsCrossed = rowsCrossed,
        )
        if (lane != null) {
            // The lane draws nothing of the value at the playhead, which is its header's and moves ten times a second
            // while the project plays: without it the lane is the same from one of those to the next, and is skipped.
            val drawn = remember(lane) { lane.copy(value = lane.plain) }
            AutomationLane(
                lane = drawn,
                row = index,
                viewport = state.viewport,
                grid = state.grid,
                signature = state.timeSignature,
                live = live,
                writing = writing,
                callbacks = automation,
                modifier = Modifier.matchParentSize(),
                playing = state.isPlaying,
                onScrollBy = callbacks.onScrollBy,
            )
        }
    }
}

/** The lane a row had last, for the frames in which the row closes over it; plain, since nothing is drawn from a write to it. */
internal class LastLane {
    var lane: LaneUi? = null
}

/**
 * The row as tall as its transition has it (feature 015, spec FR-057): between [closed] and [open] by [growth], which
 * is read here, where the row is measured, so that a frame of the transition lays the list out again and composes
 * nothing. The content is measured at the height it wants and what the row has not yet grown to show is clipped.
 */
internal fun Modifier.grownHeight(closed: Dp, open: Dp, growth: State<Float>): Modifier = clipToBounds().layout { measurable, constraints ->
    val height = lerp(closed, open, growth.value).roundToPx()
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(placeable.width, height) { placeable.place(0, 0) }
}
