package audio.tembra.ui.timeline.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.windowInsetsStartWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.TrackId
import audio.tembra.core.timeline.LaneLayout
import audio.tembra.core.timeline.RowGeometry
import audio.tembra.core.timeline.RowKind
import audio.tembra.core.timeline.Snap
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.designsystem.ScrollbarAdapter
import audio.tembra.ui.designsystem.tembraScrollbar
import audio.tembra.ui.drop.AudioDropState
import audio.tembra.ui.drop.DropCopy
import audio.tembra.ui.drop.DropHoverBanner
import audio.tembra.ui.drop.DropPreview
import audio.tembra.ui.drop.DropZone
import audio.tembra.ui.drop.audioDropTarget
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.TimelineLayout
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.timeline.TimelineUiState
import audio.tembra.ui.timeline.TrackUi
import audio.tembra.ui.tracksettings.TrackSettingsInlineRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * The vertically scrolling list of [TrackRow]s (spec FR-016; contracts/timeline-screen.md): keyed by track id so a
 * reorder moves rows instead of rebuilding them. Its lane width (the list minus the pinned header column) is reported
 * through [TimelineCallbacks.onViewportMeasured] whenever it changes, once both the list's width and the back-gesture
 * zone have been measured (a report earlier than that carried the minimum lead-in and the lanes jumped left for a frame
 * on every return to the Timeline), which is what the viewport maps beats to, with the lead-in before 0:00: at least
 * `timelineLeadInMin`, and a page margin past whatever part of the system's back-gesture zone reaches the lanes, so the playhead's chip at the start lies clear of a back swipe. Beside a rail or the expanded
 * layout's header column no zone is left, and the minimum is what remains. A track just added is selected (009 FR-019)
 * and lands below the visible rows on a phone: the list scrolls it into view, so its arm toggle is at hand (feature
 * 010, FR-008; the recording journey arms it right after "+ Track").
 *
 * A row with an open automation lane is taller than the others (feature 015, spec FR-053), so the rows' heights are
 * added up in one place, `RowGeometry`, for the window's arrangement of such a row ([laneLayout]): a clip dragged up or
 * down asks it which track lies under the pointer.
 *
 * While the master's lane is open the list ends with the Master row ([masterRow]; spec FR-006, FR-009), keyed apart
 * from the tracks and counted among the rows' heights. It is no track: a clip dragged down over it stays on the last
 * track, and a file dropped on it is dropped below the rows. A row that opens is followed as it grows, so that it
 * ends in view, and a request to show a setting of the master brings it into view as it does a track's row.
 *
 * The mixer's sheet lies over the list's foot while it is open (feature 012, spec FR-016). The list's foot makes room
 * for it, so that the last rows, which the sheet would otherwise cover wherever the list stood, can be brought into
 * view above a sheet at half height (feature 015, spec FR-010 and the master's fifth scenario: "the mixer does not
 * cover it"); a row is in view when it is whole above the sheet.
 */
@Composable
internal fun TrackList(
    state: TimelineUiState,
    layout: TimelineLayout,
    callbacks: TimelineCallbacks,
    modifier: Modifier = Modifier,
    inputTelemetry: InputTelemetry = InputTelemetry { _, _ -> },
    playheadMask: PlayheadMask? = null,
    /** Automation's commands for the rows' lanes and the menus' "Automation" (feature 015). */
    automation: AutomationCallbacks = AutomationCallbacks.None,
    /** The values the curves give their settings, read per frame by the lanes; null in previews and tests without a session. */
    values: AutomationTelemetry? = null,
    /** The list's scroll and its rows as they are laid out; a caller that asks where a row lies gives its own. */
    listState: LazyListState = rememberLazyListState(),
    /** How a row with an open lane is arranged (feature 015, spec FR-053): the [layout]'s own arrangement, or the short one where the window's height asks for it. */
    laneLayout: LaneLayout = layout.laneLayout,
    /** The Master row as the list shows it (feature 015, spec FR-006, FR-057): the caller's where it asks what stands in the list's place, else the list's own. */
    masterRow: MasterRowState = rememberMasterRow(state.masterLane),
) {
    val density = LocalDensity.current
    val headerWidthPx = if (layout.pinnedHeaders) with(density) { TembraTheme.spacing.headerColumnWidth.toPx() } else 0f
    val onMeasured by rememberUpdatedState(callbacks.onViewportMeasured)
    val leadInMinPx = with(density) { TembraTheme.spacing.timelineLeadInMin.toPx() }
    val leadInClearancePx = with(density) { TembraTheme.spacing.pageMargin.toPx() }
    // The two measurements arrive from two nodes in the same layout pass, either first: the report waits for both (the
    // zone is -1 until its spacer has been measured), so no report carries a lead-in made with the zone still unknown,
    // which moved the clips and the playhead left for one frame and back. Where the headers are pinned the zone is not
    // part of the lead-in and nothing waits for it.
    var listWidthPx by remember { mutableFloatStateOf(0f) }
    var gestureZonePx by remember { mutableIntStateOf(-1) }
    val lastReport = remember { LastReport() }
    val reportMeasured = {
        if (listWidthPx > 0f && (layout.pinnedHeaders || gestureZonePx >= 0)) {
            val leadInPx = if (layout.pinnedHeaders) leadInMinPx else maxOf(leadInMinPx, gestureZonePx.coerceAtLeast(0) + leadInClearancePx)
            val widthPx = (listWidthPx - headerWidthPx).toDouble()
            // Called after every layout pass of either node: only a changed value is a report.
            if (lastReport.differs(widthPx, density.density.toDouble(), leadInPx.toDouble())) onMeasured(widthPx, density.density.toDouble(), leadInPx.toDouble())
        }
    }
    val report by rememberUpdatedState(reportMeasured)
    val firstClipIndices = remember(state.tracks) {
        var running = 0
        state.tracks.map { track -> running.also { running += track.clips.size } }
    }
    val firstPatternIndices = remember(state.tracks) {
        var running = 0
        state.tracks.map { track -> running.also { running += track.patternClips.size } }
    }
    // The rows as they are laid out (feature 015): made again when a lane opens or closes, a track comes or goes or the
    // window takes another arrangement, not when anything else of a track changes. The Master row is the last of them
    // for as long as it is on show, the frames in which it closes included.
    val masterShown = masterRow.lane != null
    val trackKinds = state.tracks.map { if (it.lane != null) RowKind.TrackWithLane else RowKind.Track }
    val rowKinds = if (masterShown) trackKinds + RowKind.MasterLane else trackKinds
    val geometry = remember(rowKinds, laneLayout) { RowGeometry(rowKinds, laneLayout) }
    val lastTrack = state.tracks.lastIndex
    val selectedTrack = state.selection.trackIdOrNull
    // What the mixer's sheet lies over, from the list's foot up: nothing while the sheet is closed.
    val covered = if (state.mixer.open) state.mixer.sheetHeight else 0.dp
    var knownTracks by remember { mutableIntStateOf(state.tracks.size) }
    LaunchedEffect(state.tracks.size) {
        val grew = state.tracks.size > knownTracks
        knownTracks = state.tracks.size
        // An instant scroll, not an animated one: a tap on the new track's header during the animation is cancelled
        // when the row slides out from under the finger (the recording journey lost its arm tap once in 49 runs).
        if (grew && selectedTrack != null && state.tracks.lastOrNull()?.id == selectedTrack) listState.scrollToItem(state.tracks.lastIndex)
    }
    // A track selected out of view (a mixer strip's number or name, feature 012 spec FR-023) scrolls its lane into view;
    // a header tap selects a visible row and moves nothing.
    LaunchedEffect(selectedTrack) {
        val index = state.tracks.indexOfFirst { it.id == selectedTrack }
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.animateScrollToItem(index)
    }
    // "Effects" in a track's menu and the key "E" ask for that track's inline settings with the rack in view (feature
    // 013, spec FR-058): the list first brings the track's row into composition where it lies out of view, at once, as
    // for a new track; the row then brings its section into the list's view. Keyed by the request, which is new each time.
    LaunchedEffect(state.expandedSection) {
        if (state.expandedSection == 0 || !layout.inlineSettings) return@LaunchedEffect
        val index = state.tracks.indexOfFirst { it.id == state.expandedTrack }
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.scrollToItem(index)
    }
    // "Show automation" and a notice's "Show" (feature 015, spec FR-010): the row whose lane is to be shown is brought
    // into view, at once as a new track's is: left where the whole row is in view at the height it will have with its
    // lane open, else put at the list's top, or as far up as the list goes. In view is above the mixer's sheet, which
    // "Show automation" leaves at half height over the list's foot. The lane opens with the request and the row grows
    // to its height over the frames that follow: at the list's foot "as far up as the list goes" rises with the row,
    // so the list follows it until it has the height it is to have, or is to have it no longer. Reported when done, so
    // that the same row can be asked for again. The Master row is the row after the last track.
    val onRowRevealed by rememberUpdatedState(callbacks.onRowRevealed)
    val rowHeights by rememberUpdatedState(geometry)
    LaunchedEffect(state.revealRow) {
        val row = state.revealRow ?: return@LaunchedEffect
        val index = when (row) {
            is RackTarget.Track -> state.tracks.indexOfFirst { it.id == row.id }
            RackTarget.Master -> if (masterShown) state.tracks.size else -1
        }
        if (index >= 0) {
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == index }
            val height = with(density) { geometry.height(index).dp.toPx() }
            val clearEnd = info.viewportEndOffset - with(density) { covered.toPx() }
            val inView = item != null && item.offset >= info.viewportStartOffset && item.offset + height <= clearEnd
            if (!inView) {
                try {
                    var since = Long.MIN_VALUE
                    do {
                        listState.scrollToItem(index)
                        val size = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size
                        // The height the row is to have now, to the pixel, as the row rounds it: a lane closed in these
                        // frames, or a track gone, ends the follow. An item that holds more than its row (the inline
                        // settings under an open track) has that height at once: its row then grows into the room the
                        // settings had, which is in view.
                        val wanted = if (index < rowHeights.size) with(density) { rowHeights.height(index).dp.roundToPx() } else 0
                        var grown = size == null || size >= wanted
                        if (!grown) {
                            val now = withFrameNanos { it }
                            if (since == Long.MIN_VALUE) since = now
                            // A row that for a reason not foreseen here never comes to that height is not followed for ever.
                            grown = now - since > FOLLOW_LIMIT_NANOS
                        }
                    } while (!grown)
                } catch (_: CancellationException) {
                    // A finger on the list takes it from the follow, which ends there; the effect's own end is passed on.
                    currentCoroutineContext().ensureActive()
                }
            }
        }
        onRowRevealed()
    }
    // The Master row opens after the last track, which is below what the window shows when the tracks are many
    // (feature 015, spec FR-009): the list follows the row frame by frame as it grows, so that an opening ends with
    // the row in view. Only an opening is followed: a row that is open when the list is first shown leaves the list
    // where it stands, and so does one that closes.
    val masterOpen = masterShown && !masterRow.closing
    val masterIndex by rememberUpdatedState(state.tracks.size)
    val masterSeen = remember { MasterRowSeen(masterOpen) }
    LaunchedEffect(masterOpen) {
        val opened = masterOpen && !masterSeen.open
        masterSeen.open = masterOpen
        if (!opened) return@LaunchedEffect
        do {
            listState.scrollToItem(masterIndex)
            val grown = masterRow.growth.value >= 1f
            if (!grown) withFrameNanos { }
        } while (!grown)
    }
    val onScrollBy by rememberUpdatedState(callbacks.onScrollBy)
    // Files dropped on a track's row join that track, below the rows they become new tracks (feature 011, FR-026): the
    // zone is the row under the pointer, the beat the snapped one under it. Where the platform does not say where the
    // drag is (iOS), the space at the playhead.
    val currentState by rememberUpdatedState(state)
    val drops = remember(listState, headerWidthPx) {
        AudioDropState(
            zoneAt = { position -> dropZoneAt(position?.y, listState.layoutInfo.visibleItemsInfo, currentState.tracks) },
            beatsAt = { position ->
                val now = currentState
                // Without a position (iOS, research R12 follow-up) the files go where the playhead stands.
                val beats = position?.let { now.viewport.beatsAt((it.x - headerWidthPx).toDouble().coerceAtLeast(0.0)) } ?: now.positionBeats
                Snap.snap(beats, now.grid, now.timeSignature).coerceAtLeastZero()
            },
        )
    }
    Box(modifier = modifier.fillMaxSize().audioDropTarget(drops, callbacks.onDrop)) {
        LazyColumn(
            state = listState,
            // Room at the foot for what the mixer's sheet lies over: the last rows scroll up clear of it.
            contentPadding = PaddingValues(bottom = covered),
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size -> listWidthPx = size.width.toFloat() }
                // After the layout pass, where the spacer below has been measured whatever its width (see there).
                .onGloballyPositioned { report() }
                .testTag(TimelineTestTags.TRACK_LIST)
                // Scrollbars while a mouse or trackpad scrolls (feature 011, spec FR-014a): the tracks, and time along the foot.
                .tembraScrollbar(ScrollbarAdapter(listState), Orientation.Vertical)
                .tembraScrollbar(TimelineScrollbarAdapter(state.viewport, state.lengthBeats, headerWidthPx) { onScrollBy(it.toDouble()) }, Orientation.Horizontal),
        ) {
            itemsIndexed(state.tracks, key = { _, track -> track.id.value }) { index, track ->
                TrackRow(
                    track = track,
                    index = index,
                    firstClipIndex = firstClipIndices[index],
                    state = state,
                    layout = layout,
                    callbacks = callbacks,
                    inputTelemetry = inputTelemetry,
                    firstPatternIndex = firstPatternIndices[index],
                    automation = automation,
                    values = values,
                    // A clip is lifted from this row: the pointer is taken to have stood at the row's middle, as it was
                    // while every row had one height. The Master row is no track (feature 015, spec FR-006): a pointer
                    // over it, as one below the rows, is taken to be over the last track.
                    rowsCrossed = remember(geometry, index, density, lastTrack) {
                        { dyPx: Float -> geometry.rowNear(geometry.top(index) + geometry.height(index) / 2f + dyPx / density.density).coerceAtMost(lastTrack) - index }
                    },
                    laneLayout = laneLayout,
                )
                // The expanded layout's inline settings under the open track (spec FR-041); the chevron collapses it. The
                // playhead leaves the form out (feature 011): the form reports where it is, and clears it when it goes.
                if (layout.inlineSettings && state.expandedTrack == track.id) {
                    if (playheadMask != null) DisposableEffect(playheadMask) { onDispose { playheadMask.hole = null } }
                    // The form takes the lanes' area only (spec FR-042 as amended): the header column keeps its own surface and
                    // runs on beside it, empty. The form is not inside anything that scrolls sideways, so it stays on the
                    // visible lanes whatever the lanes' scroll and zoom.
                    Box(Modifier.fillMaxWidth().background(TembraTheme.daw.surfaceLevel1)) {
                        TrackSettingsInlineRow(
                            trackId = track.id,
                            onCollapse = { callbacks.onExpandTrack(null) },
                            modifier = Modifier.padding(start = TembraTheme.spacing.headerColumnWidth).then(
                                if (playheadMask != null) Modifier.onGloballyPositioned { playheadMask.hole = it.boundsInRoot() } else Modifier,
                            ),
                            section = state.expandedSection,
                            onMessage = callbacks.onRackMessage,
                            onOpenPads = { callbacks.onOpenPads(track.id) },
                        )
                    }
                }
            }
            // The Master row (feature 015, spec FR-006): after the last track while the master's lane is on show.
            masterRow.lane?.let { lane ->
                // A content type of its own: the list hands it no composition a track's row has left.
                item(key = MASTER_ROW_KEY, contentType = RowKind.MasterLane) {
                    MasterRow(
                        lane = lane,
                        closing = masterRow.closing,
                        growth = masterRow.growth,
                        index = state.tracks.size,
                        state = state,
                        layout = layout,
                        callbacks = callbacks,
                        automation = automation,
                        values = values,
                        laneLayout = laneLayout,
                    )
                }
            }
        }
        // The back-gesture zone's reach past what the ancestors consumed; takes no height and carries no semantics.
        Spacer(
            // The zone is measured by a layout modifier outside the insets' width modifier, which on iOS never measured what lay
            // inside it when the zone is 0, so no callback there ever ran. It records the zone only: inside one layout pass the
            // first measure can read 0 before the real zone (Android), and a report made from it is the jump this guards
            // against. The reports are made after the pass, from the list's callback above and from this node's (a zone that
            // changes while the list does not, a rotation).
            Modifier.onGloballyPositioned { report() }
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    gestureZonePx = placeable.width
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                .windowInsetsStartWidth(WindowInsets.systemGestures),
        )
        drops.hover?.let { hover -> DropHoverBanner(hoverText(hover.preview, state), Modifier.align(Alignment.TopCenter)) }
    }
}

/**
 * The zone a drop at the height [y] of the list falls in (feature 011, spec FR-026): the track whose row lies there,
 * by the [rows] as the list has laid them out, so a row made taller by its automation lane (feature 015) or followed
 * by its inline settings takes the drops over all of it. Files over a drum track's row are dropped on empty space,
 * since a drum track holds no audio (feature 014, spec FR-012), as are files below the rows, files over the Master
 * row, which is no track and whose key is no track's (feature 015, spec FR-006), and a drop whose place the platform
 * does not say ([y] null).
 */
internal fun dropZoneAt(y: Float?, rows: List<LazyListItemInfo>, tracks: List<TrackUi>): DropZone {
    val row = y?.let { rows.firstOrNull { item -> it >= item.offset && it < item.offset + item.size } }
    // The Master row first, by its own key: what it is, not what its key fails to be.
    if (row == null || row.key == MASTER_ROW_KEY) return DropZone.TimelineSpace
    val track = tracks.firstOrNull { it.id.value == row.key }
    return if (track == null || track.drum) DropZone.TimelineSpace else DropZone.TrackLane(track.id)
}

/** What the hover banner says: "Add to Drums at bar 5", "New track" (feature 011, spec FR-026). */
private fun hoverText(preview: DropPreview, state: TimelineUiState): String = when (preview) {
    is DropPreview.AddToTrack -> DropCopy.addToTrack(state.tracks.firstOrNull { it.id == preview.trackId }?.name.orEmpty(), preview, state.timeSignature)
    is DropPreview.NewTracks -> DropCopy.newTrack
    DropPreview.NewProject -> DropCopy.newProject
}

/** Whether the Master row was open when the list last looked, so that only a row that opens is followed; plain, since nothing is drawn from a write to it. */
private class MasterRowSeen(var open: Boolean)

/** The Master row's key in the list: a number, which no track's key is, the tracks being keyed by their ids' text. */
private const val MASTER_ROW_KEY = -1

/** The longest a row asked into view is followed while it grows: well over the standard duration of its growth. */
private const val FOLLOW_LIMIT_NANOS = 1_000_000_000L

/** The values of the last report to [TimelineCallbacks.onViewportMeasured], so a pass that changes none reports nothing. */
private class LastReport {
    private var widthPx = Double.NaN
    private var density = Double.NaN
    private var leadInPx = Double.NaN

    fun differs(widthPx: Double, density: Double, leadInPx: Double): Boolean {
        if (widthPx == this.widthPx && density == this.density && leadInPx == this.leadInPx) return false
        this.widthPx = widthPx
        this.density = density
        this.leadInPx = leadInPx
        return true
    }
}
