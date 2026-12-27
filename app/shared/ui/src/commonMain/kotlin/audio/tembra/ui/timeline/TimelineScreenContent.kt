package audio.tembra.ui.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import audio.tembra.core.project.Beats
import audio.tembra.core.project.TempoMap
import audio.tembra.core.timeline.LaneLayout
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.designsystem.FocusMemory
import audio.tembra.ui.designsystem.TaggedSnackbar
import audio.tembra.ui.designsystem.focusRestoringRoot
import audio.tembra.ui.drop.AudioDropState
import audio.tembra.ui.drop.DropCopy
import audio.tembra.ui.drop.DropHoverBanner
import audio.tembra.ui.drop.DropZone
import audio.tembra.ui.drop.audioDropTarget
import audio.tembra.ui.mixer.MixerSheet
import audio.tembra.ui.pads.LocalDrumSequencerShown
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.session.MixTelemetry
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.shortcuts.RegisterShortcuts
import audio.tembra.ui.shortcuts.ShortcutTargets
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.DeleteTrackDialog
import audio.tembra.ui.timeline.components.EmptyTimeline
import audio.tembra.ui.timeline.components.MetronomeSettingsSheet
import audio.tembra.ui.timeline.components.OverviewStrip
import audio.tembra.ui.timeline.components.OverviewStripDefaults
import audio.tembra.ui.timeline.components.PlayheadMask
import audio.tembra.ui.timeline.components.PlayheadOverlay
import audio.tembra.ui.timeline.components.SnapSheet
import audio.tembra.ui.timeline.components.TempoDialog
import audio.tembra.ui.timeline.components.TimelineRuler
import audio.tembra.ui.timeline.components.TimelineToolbar
import audio.tembra.ui.timeline.components.TrackList
import audio.tembra.ui.timeline.components.rememberMasterRow
import audio.tembra.ui.transport.TransportBar
import audio.tembra.ui.transport.TransportCallbacks

/**
 * The stateless Timeline (contracts/timeline-screen.md "Layouts"): toolbar (with the tempo pill at every width, spec
 * FR-036), pinned ruler, the track list under the playhead overlay, the overview strip unless the device hid it, and
 * the transport bar, arranged per [layout]. The ruler carries bars and time only (FR-013, D1): on expanded windows an
 * empty 200 dp slot over the header column makes its canvas start where the lanes do; elsewhere the canvas spans the
 * full width, as the lanes do, so ruler, playhead and clips share one scale (FR-017). The overview strip sits between
 * the lanes and the transport bar, under the lanes only on expanded windows, and inset on each side by the page margin
 * plus whatever part of the back-gesture zone still reaches it past that header column (FR-015; T151, T153); while
 * [TimelineUiState.overviewStripShown] is false it is not composed and takes no height. The root is tagged
 * `screen.timeline` with `stateDescription` "ready" once every visible overview is drawn
 * (contracts/perf-instrumentation.md), plus the 1 dp `screen.timeline.ready` marker the Android journey waits on.
 *
 * A row with an open automation lane is arranged per [laneLayout] (feature 015, spec FR-053;
 * contracts/automation-ui.md §2), which the screen derives from the layout and the window's height: a window shorter
 * than 480 dp has the short arrangement whatever its width.
 *
 * The toolbar's overflow opens and closes the Master row (feature 015, spec FR-006, FR-009), the track list's last
 * row while the master's lane is open. A project without tracks has it too: the list then stands where the
 * invitation to add a track stands, for as long as the row is on show. The transport bar's master volume shares the
 * screen's automation, as the rows' and the strips' controls do (spec FR-008).
 */
@Composable
internal fun TimelineScreenContent(
    state: TimelineUiState,
    callbacks: TimelineCallbacks,
    telemetry: TransportTelemetry,
    layout: TimelineLayout,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    inputTelemetry: InputTelemetry = InputTelemetry { _, _ -> },
    /** The mixer's meters (feature 012): the sheet reads it once per frame; silent by default for previews and tests. */
    mixTelemetry: MixTelemetry = MixTelemetry { _, _ -> },
    /** Automation's commands for the lanes and the controls' menus (feature 015, contracts/automation-ui.md §11): nothing by default. */
    automation: AutomationCallbacks = AutomationCallbacks.None,
    /** The values the curves give their settings (feature 015): a lane and a control read it once per frame; null leaves the stored values on show. */
    values: AutomationTelemetry? = null,
    /** How a row with an open lane is arranged (feature 015, spec FR-053): the [layout]'s own arrangement, or the short one where the window's height asks for it. */
    laneLayout: LaneLayout = layout.laneLayout,
) {
    val spacing = TembraTheme.spacing
    val daw = TembraTheme.daw
    val density = LocalDensity.current
    val tempoMap = TempoMap(state.tempo, state.timeSignature)
    val ready = state.isFirstContentReady
    val transportHeight = if (layout == TimelineLayout.Expanded) spacing.transportHeightExpanded else spacing.transportHeightCompact
    val headerColumn = if (layout.pinnedHeaders) spacing.headerColumnWidth else 0.dp
    val stripHeight = when {
        !state.overviewStripShown -> 0.dp
        layout == TimelineLayout.Compact || layout == TimelineLayout.Landscape -> OverviewStripDefaults.CompactHeight
        else -> OverviewStripDefaults.Height
    }
    // Keyboard shortcuts need a focused node: the root takes focus once the project is in, never again after (compose-focus-navigation).
    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(state.loaded) {
        if (state.loaded) rootFocus.requestFocus()
    }
    // Focus returns to the same track or control after a window change rebuilds the rows (feature 011, FR-007).
    val focusMemory = remember { FocusMemory() }
    val onLanesMeasured by rememberUpdatedState(callbacks.onLanesMeasured)
    val playheadMask = remember { PlayheadMask() }
    // The ⌘ chords' menu commands on iPad (feature 011, spec FR-018a) act on the state showing now.
    val currentState by rememberUpdatedState(state)
    val currentCallbacks by rememberUpdatedState(callbacks)
    val drumSequencer = LocalDrumSequencerShown.current
    val menuTargets = remember(drumSequencer) { TimelineKeyTargets({ currentState }, { currentCallbacks }, drumSequencer = { drumSequencer }) }
    RegisterShortcuts(ShortcutTargets(timeline = menuTargets))
    // The Master row (feature 015, spec FR-006, FR-057) is held here, above the list: in a project without tracks the
    // list takes the invitation's place for as long as the row is on show, the frames in which it closes included.
    val masterRow = rememberMasterRow(state.masterLane)
    // What the bar's master volume shares for its automation (feature 015, spec FR-008): its menu's commands, the
    // values it draws from while the project plays, and that no setting is armed while a count-in or a take runs.
    val controls = remember(automation, values, state.isPlaying, state.takeRunning) { ControlAutomation(automation, values, state.isPlaying, state.takeRunning) }
    val transportCallbacks = TransportCallbacks(
        onPlayPause = callbacks.onPlayPause,
        onSkipToStart = callbacks.onSkipToStart,
        onStepBar = callbacks.onStepBar,
        onMasterVolume = callbacks.onMasterVolume,
        onMetronomeToggle = callbacks.onMetronomeToggle,
        onMetronomeSettings = callbacks.onMetronomeSettings,
        onRecord = callbacks.onRecord,
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(daw.canvasLevel0)
            .testTag(TimelineTestTags.ROOT)
            .semantics { stateDescription = if (ready) READY else LOADING }
            .focusRestoringRoot(focusMemory)
            .focusRequester(rootFocus)
            .focusable()
            .timelineKeyHandling({ state }, callbacks),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // The mixer sheet takes the keyboard focus when it opens and hands it back to the Mixer button when it closes (T092).
            val mixerFocus = remember { FocusRequester() }
            TimelineToolbar(
                state = state,
                layout = layout,
                onAddTrack = callbacks.onAddTrack,
                onAddAudio = { callbacks.onAddAudio(null) },
                onAddAudioAsNewTrack = callbacks.onAddAudioAsNewTrack,
                onSplit = callbacks.onSplit,
                onUndo = callbacks.onUndo,
                onRedo = callbacks.onRedo,
                onTempo = { callbacks.onOpenSheet(TimelineSheet.TempoDialog) },
                onSnapSheet = { callbacks.onOpenSheet(TimelineSheet.GridMenu) },
                onOverviewStripShown = callbacks.onOverviewStripShown,
                onFullScreen = callbacks.onFullScreen,
                onMonitorToggle = callbacks.onMonitorToggle,
                onMixerToggle = callbacks.onMixerToggle,
                mixerFocusRequester = mixerFocus,
                onToggleFollowsTempo = { state.selectedClip?.let { callbacks.onSetFollowsTempo(it.id, !it.followsTempo) } },
                onAddDrumTrack = callbacks.onAddDrumTrack,
                onEditPattern = { state.selectedPatternClip?.let { callbacks.onOpenPattern(it.id) } },
                onDuplicatePattern = { state.selectedPatternClip?.let { callbacks.onDuplicateClip(it.id) } },
                onMasterAutomation = automation.onShowMaster,
            )
            TimelineRuler(
                viewport = state.viewport,
                tempoMap = tempoMap,
                playing = state.isPlaying,
                positionBeats = state.positionBeats,
                telemetry = telemetry,
                onSeek = callbacks.onSeek,
                onScrubStart = callbacks.onScrubStart,
                onScrub = callbacks.onScrub,
                onScrubEnd = callbacks.onScrubEnd,
                onZoomAround = callbacks.onZoomAround,
                onScrollBy = callbacks.onScrollBy,
                leftSlot = if (layout.pinnedHeaders) {
                    { Spacer(Modifier.width(spacing.headerColumnWidth)) }
                } else {
                    null
                },
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    // The lanes box's height sizes the mixer sheet's anchors (feature 012, spec FR-016, FR-021).
                    .onSizeChanged { size ->
                        val height = with(density) { size.height.toDp() }
                        onLanesMeasured(layout, height)
                    },
            ) {
                if (state.isEmpty && masterRow.lane == null) {
                    // An empty project takes dropped files as its first tracks, from the start (feature 011, FR-026).
                    val drops = remember { AudioDropState(zoneAt = { DropZone.TimelineSpace }, beatsAt = { Beats.Zero }) }
                    Box(modifier = Modifier.fillMaxSize().audioDropTarget(drops, callbacks.onDrop)) {
                        EmptyTimeline(
                            onAddTrack = callbacks.onAddTrack,
                            onAddAudio = callbacks.onAddAudioAsNewTrack,
                            onAddDrumTrack = callbacks.onAddDrumTrack,
                            canAddDrumTrack = state.canOpenPads,
                        )
                        if (drops.hover != null) DropHoverBanner(DropCopy.newTrack, Modifier.align(Alignment.TopCenter))
                    }
                } else {
                    TrackList(
                        state = state,
                        layout = layout,
                        callbacks = callbacks,
                        inputTelemetry = inputTelemetry,
                        playheadMask = playheadMask,
                        automation = automation,
                        values = values,
                        laneLayout = laneLayout,
                        masterRow = masterRow,
                    )
                }
                PlayheadOverlay(
                    viewport = state.viewport,
                    signature = state.timeSignature,
                    playing = state.isPlaying,
                    positionBeats = state.positionBeats,
                    telemetry = telemetry,
                    modifier = Modifier.fillMaxSize().padding(start = headerColumn),
                    mask = playheadMask,
                )
                // The mixer sheet slides up over the lanes, inside this box, so the strip and the transport bar stay in reach (feature 012, FR-016).
                MixerSheet(
                    ui = state.mixer,
                    callbacks = callbacks,
                    telemetry = mixTelemetry,
                    inputTelemetry = inputTelemetry,
                    layout = layout,
                    returnFocusTo = mixerFocus,
                    values = values,
                    playing = state.isPlaying,
                    automation = automation,
                )
            }
            if (state.overviewStripShown) {
                // The strip adds its own side inset to this: the page margin, plus the part of the back-gesture zone that
                // still reaches it. The header column is consumed as well as padded: the zone lies inside the 200 dp
                // column, so the strip starts the margin after it, not the margin plus the zone (T153).
                OverviewStrip(
                    viewport = state.viewport,
                    tracks = state.tracks,
                    playing = state.isPlaying,
                    positionBeats = state.positionBeats,
                    telemetry = telemetry,
                    onScrollTo = callbacks.onScrollTo,
                    onZoomTo = callbacks.onZoomTo,
                    onFit = callbacks.onFit,
                    modifier = Modifier.padding(start = headerColumn).consumeWindowInsets(PaddingValues(start = headerColumn)),
                    height = stripHeight,
                )
            }
            TransportBar(
                state = state.transport,
                callbacks = transportCallbacks,
                telemetry = telemetry,
                height = transportHeight,
                controls = controls,
            )
        }
        if (ready) Box(modifier = Modifier.size(1.dp).testTag(TimelineTestTags.READY_MARKER))
        val deleting = state.confirmDelete?.let { id -> state.tracks.firstOrNull { it.id == id } }
        if (deleting != null) {
            DeleteTrackDialog(trackName = deleting.name, onConfirm = callbacks.onConfirmDeleteTrack, onCancel = callbacks.onDismissDeleteTrack)
        }
        // Above the transport bar, the strip and, while it is open, the mixer sheet (feature 012, contracts/mixer-ui.md).
        val sheetHeight = if (state.mixer.open) state.mixer.sheetHeight else 0.dp
        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = transportHeight + stripHeight + sheetHeight)) { data ->
            // The action as a tagged button: the denied message's "Open settings" / "Allow" (feature 010, FR-020) is a journey
            // anchor, and a notice about automation brings the tag of its own action (feature 015): "Show", "Turn on".
            TaggedSnackbar(data, actionTag = TimelineTestTags.DENIED_ACTION)
        }
        when (state.sheet) {
            TimelineSheet.TempoDialog -> TempoDialog(
                tempo = state.tempo,
                tapCaption = state.tapCaption,
                onTempoDragging = callbacks.onTempoDragging,
                onTempoCommit = callbacks.onTempoCommit,
                onTapTempo = callbacks.onTapTempo,
                onDismiss = { callbacks.onOpenSheet(null) },
            )
            TimelineSheet.MetronomeSettings -> MetronomeSettingsSheet(
                on = state.metronomeOn,
                onToggle = callbacks.onMetronomeToggle,
                settings = state.metronomeSettings,
                tempo = state.tempo,
                signature = state.timeSignature,
                onTimeSignature = callbacks.onTimeSignature,
                onClickSound = callbacks.onClickSound,
                onImportCustomSound = callbacks.onImportCustomSound,
                onSubdivision = callbacks.onSubdivision,
                onCycleBeat = callbacks.onCycleBeat,
                onStyle = callbacks.onStyle,
                onDismiss = { callbacks.onOpenSheet(null) },
                countIn = state.countIn,
                countInEnabled = state.canEditCountIn,
                onCountIn = callbacks.onCountIn,
            )
            TimelineSheet.GridMenu -> SnapSheet(grid = state.grid, onGrid = callbacks.onGrid, onDismiss = { callbacks.onOpenSheet(null) })
            null -> Unit
        }
    }
}

internal const val READY = "ready"
internal const val LOADING = "loading"
