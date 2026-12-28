package audio.tembra.ui.timeline.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import audio.tembra.core.timeline.LaneLayout
import audio.tembra.core.timeline.RowGeometry
import audio.tembra.core.timeline.RowKind
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.automation.AutomationLane
import audio.tembra.ui.automation.LaneColumn
import audio.tembra.ui.automation.LaneStrip
import audio.tembra.ui.automation.LaneUi
import audio.tembra.ui.automation.WritingSource
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.TimelineLayout
import audio.tembra.ui.timeline.TimelineUiState

/**
 * The Master row as the track list shows it (feature 015, spec FR-006, FR-057): the lane it has on show, whether the
 * row is closing over that lane, and how far it has grown. The list has a Master row for as long as [lane] is not
 * null, which is from the moment the master's lane opens until the row has shrunk to nothing after it closed.
 */
@Stable
internal class MasterRowState(
    /** The lane on show: the master's, or, while the row closes, the one it had. Null while the list has no Master row. */
    val lane: LaneUi?,
    /** True while the row shrinks over a lane that has closed: the lane and its strip are drawn and no command comes of them. */
    val closing: Boolean,
    /** How far the row has grown, from 0, no height, to 1, its own height. Read where the row is measured, never in composition. */
    val growth: State<Float>,
)

/**
 * The Master row's state for [lane], the master's open lane or null (feature 015, spec FR-057): one transition runs
 * the row's height over the standard duration, complete on the next frame under reduce motion, and the lane that has
 * closed stays on show until the row has shrunk over it (`compose-animations`: what leaves stays composed until its
 * transition has ended). A lane that is open when this is first called has its row at its height at once.
 *
 * Remembered above the list and not in the row: the row is an item of a lazy list, composed only while it is in
 * view, and whoever decides what stands in the list's place asks whether a Master row is on show.
 */
@Composable
internal fun rememberMasterRow(lane: LaneUi?): MasterRowState {
    val motion = TembraTheme.motion
    val transition = updateTransition(targetState = lane != null, label = "masterRow")
    val growth = transition.animateFloat(
        transitionSpec = { tween(motion.effectiveDuration, easing = motion.standardEasing) },
        label = "masterRowGrowth",
    ) { open -> if (open) 1f else 0f }
    // The lane the row had last, for the frames in which the row closes over it. The transition's ends are read here,
    // its frames are not.
    val last = remember { LastLane() }
    lane?.let { last.lane = it }
    val closing = lane == null && (transition.currentState || transition.isRunning)
    val shown = lane ?: last.lane?.takeIf { closing }
    return remember(shown, closing, growth) { MasterRowState(shown, closing, growth) }
}

/**
 * The Master row (feature 015, spec FR-006; contracts/automation-ui.md §2): the last row of the track list while the
 * master's lane is open, laid out as a track's row with its lane open and as tall as `RowGeometry` says for
 * [laneLayout]. Beside the pinned headers its title stands in the header column, in the place of a track's header,
 * over the lane's controls, with the lane beside them; in a narrower window the title is a strip of a track's header
 * strip's height, over the lane's strip and the lane; and in a window shorter than 480 dp ([LaneLayout.Short]) the
 * lane's strip alone stands over the lane and leads with the row's name. The title is [lane]'s owner's name, "Master",
 * in the type and the colour of a track's name and where a track's name stands; the header has nothing else, since
 * the master is no track: no selection, no mute, no solo, no menu. No clips lie under the lane; the lane's ground and
 * grid are the timeline's, and the box that holds the lane carries the timeline's scroll and zoom, which take what
 * the lane leaves.
 *
 * [index] is the row's number for the tags of the lane's strip: the number of tracks, the row after the last track.
 * The row is as tall as [growth] has it, from no height to its own (spec FR-057); the value is read where the row is
 * measured, so a frame of the transition lays the list out again and composes nothing. While the row is [closing]
 * its lane and its strip are drawn as they were and take nothing.
 */
@Composable
internal fun MasterRow(
    lane: LaneUi,
    closing: Boolean,
    growth: State<Float>,
    index: Int,
    state: TimelineUiState,
    layout: TimelineLayout,
    callbacks: TimelineCallbacks,
    modifier: Modifier = Modifier,
    /** Automation's commands for the row's lane and its strip (feature 015). */
    automation: AutomationCallbacks = AutomationCallbacks.None,
    /** The values the curves give their settings, read per frame by the lane and its header; null in previews and tests without a session. */
    values: AutomationTelemetry? = null,
    /** How the row is arranged (spec FR-053): the [layout]'s own arrangement, or the short one where the window's height asks for it. */
    laneLayout: LaneLayout = layout.laneLayout,
) {
    val spacing = TembraTheme.spacing
    // The header's parts are drawn as they were while the row closes; the lane itself takes no gesture then, and a
    // strip that is leaving says nothing more.
    val shown = if (closing) lane.copy(locked = true) else lane
    val laneCallbacks = if (closing) AutomationCallbacks.None else automation
    // The value the setting takes from its curve at the playhead, for the header's readout and the lane; a reader is
    // made once for the setting on show, never per frame.
    val live = remember(values, lane.target, lane.playing) { if (lane.playing) values?.valueOf(lane.target) else null }
    // What a pass writes to the lane's setting (spec FR-035): asked only while the setting is armed and the project plays.
    val recording = lane.armed && state.isPlaying && !closing
    val writing = remember(values, lane.target, recording) { if (recording) values?.writingOf(lane.target) else null }
    val height = RowGeometry.height(RowKind.MasterLane, laneLayout).dp
    // One layout modifier for the row's life: made anew at each composition it would measure the row again at each.
    val grown = remember(height, growth) { Modifier.grownHeight(0.dp, height, growth) }
    // The tag stands before the grown height, so the row's bounds are what it has grown to.
    val root = modifier.fillMaxWidth().testTag(MASTER_ROW_TAG).then(grown)

    if (layout.pinnedHeaders) {
        Row(modifier = root.height(height)) {
            Column(modifier = Modifier.width(spacing.headerColumnWidth).fillMaxHeight().background(TembraTheme.daw.surfaceLevel1)) {
                // In the 96 dp of a track's header, on the row of a track's name and after the place of its colour.
                Box(modifier = Modifier.fillMaxWidth().height(spacing.laneHeightExpanded).padding(vertical = spacing.xs)) {
                    MasterTitle(
                        name = lane.ownerName,
                        start = spacing.sm + DotSize + spacing.sm,
                        modifier = Modifier.fillMaxWidth().height(spacing.touchTargetMin),
                    )
                }
                // The lane's controls stand under the title, in the column's own arrangement of them, and the point bar
                // under those while points are selected.
                LaneColumn(
                    lane = lane,
                    row = index,
                    live = live,
                    callbacks = laneCallbacks,
                    modifier = Modifier.fillMaxWidth(),
                    playing = state.isPlaying,
                    signature = state.timeSignature,
                )
            }
            MasterLaneArea(
                lane = shown,
                index = index,
                state = state,
                callbacks = callbacks,
                automation = automation,
                live = live,
                writing = writing,
                height = height,
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        // The short arrangement (spec FR-053) has no strip for the title: the lane's strip leads with the row's name.
        val short = laneLayout == LaneLayout.Short
        Column(modifier = root) {
            if (!short) {
                // Just past 0:00, as a track's name, so the playhead at rest does not cross the title.
                val pastStart = with(LocalDensity.current) { state.viewport.leadInPx.toFloat().toDp() } + spacing.sm
                MasterTitle(
                    name = lane.ownerName,
                    start = max(spacing.md + DotSize + spacing.xs * 2, pastStart),
                    modifier = Modifier.fillMaxWidth().height(HeaderHeight).background(TembraTheme.daw.surfaceLevel1),
                )
            }
            LaneStrip(
                lane = lane,
                row = index,
                live = live,
                callbacks = laneCallbacks,
                modifier = Modifier.fillMaxWidth(),
                playing = state.isPlaying,
                signature = state.timeSignature,
                leadsWithTrack = short,
            )
            MasterLaneArea(
                lane = shown,
                index = index,
                state = state,
                callbacks = callbacks,
                automation = automation,
                live = live,
                writing = writing,
                height = RowGeometry.laneHeight(laneLayout).dp,
            )
        }
    }
}

/**
 * The Master row's title: [name] alone, in the type and the colour of a track's name, [start] from the left edge of
 * what [modifier] sizes and centred in its height. It is text and no control: nothing of the Master row selects.
 */
@Composable
private fun MasterTitle(name: String, start: Dp, modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
        Text(
            text = name,
            style = TembraTheme.typography.labelLarge,
            color = TembraTheme.colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = start, end = TembraTheme.spacing.sm),
        )
    }
}

/**
 * The Master row's lane, [height] tall: the timeline's ground and grid, which a track's lane draws under its clips,
 * and over them the automation lane. The box carries the timeline's scroll and zoom, as a track's lane area does
 * while its lane is open.
 */
@Composable
private fun MasterLaneArea(
    /** The lane on show: the master's, or the one it had, locked, while the row closes over it. */
    lane: LaneUi,
    index: Int,
    state: TimelineUiState,
    callbacks: TimelineCallbacks,
    automation: AutomationCallbacks,
    live: LiveValue?,
    /** What a pass is writing to the lane's setting, read in the lane's draw block; null while nothing can be. */
    writing: WritingSource?,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val daw = TembraTheme.daw
    val ground = daw.canvasLevel0
    val barColor = daw.gridOverlayFaint
    val snapColor = daw.gridOverlay
    val viewport = state.viewport
    val grid = state.grid
    val signature = state.timeSignature
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .viewportGestures(dragScrolls = true, onZoomAround = callbacks.onZoomAround, onScrollBy = callbacks.onScrollBy),
    ) {
        // The ground, the bar lines and the grid's snap lines as a track's lane has them, by the same drawing (spec FR-018).
        Canvas(modifier = Modifier.fillMaxSize()) { drawLaneGround(viewport, grid, signature, ground, barColor, snapColor) }
        // The lane draws nothing of the value at the playhead, which is its header's and moves ten times a second
        // while the project plays: without it the lane is the same from one of those to the next, and is skipped.
        val drawn = remember(lane) { lane.copy(value = lane.plain) }
        AutomationLane(
            lane = drawn,
            row = index,
            viewport = viewport,
            grid = grid,
            signature = signature,
            live = live,
            writing = writing,
            callbacks = automation,
            modifier = Modifier.matchParentSize(),
            playing = state.isPlaying,
            onScrollBy = callbacks.onScrollBy,
        )
    }
}

/** The Master row's tag: the row as the list lays it out, which is as tall as it has grown. */
internal const val MASTER_ROW_TAG = "timeline.row.master"
