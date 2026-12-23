package audio.tembra.ui.timeline

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import audio.tembra.core.project.TrackId
import audio.tembra.ui.navigation.rememberLayoutMode
import audio.tembra.ui.perf.ReportFirstContentDrawn
import audio.tembra.ui.tracksettings.SettingsSection
import dev.zacsweers.metrox.viewmodel.metroViewModel

/**
 * The Timeline destination's wiring (contracts/timeline-screen.md; Constitution II): the ViewModel from the Metro
 * graph, the layout from the screen's own size and the window's layout mode, the one-shot messages into the
 * snackbar, visibility and the save flush on dispose. Track settings open inline on expanded windows and as the
 * nested entry elsewhere ([onOpenTrackSettings], spec FR-041): the ViewModel decides by the layout it was last told and
 * asks for the nested entry through its one-shot requests, which this wiring hands to the shell (feature 013, the
 * menu's "Effects" and the key "E" included). First content is reported once every visible overview is drawn
 * (feature 007).
 *
 * The open form moves with the window across 840 dp (spec FR-042; feature 013, FR-006). Shrinking, the Timeline is on
 * show: it collapses its inline row and asks the shell for the screen. Growing, the screen is on top and the Timeline
 * is not composed, so the shell closes the screen and names the track here as [inlineTrackSettings]; the Timeline
 * expands it and answers [onInlineTrackSettingsTaken].
 *
 * The arrangement of a row with an open automation lane comes from the layout and the screen's height (feature 015,
 * spec FR-053; contracts/automation-ui.md §2): the short one in a window under 480 dp tall, whatever its width.
 */
@Composable
fun TimelineScreen(
    modifier: Modifier = Modifier,
    viewModel: TimelineViewModel = metroViewModel(),
    onOpenTrackSettings: (TrackId, SettingsSection) -> Unit = { _, _ -> },
    inlineTrackSettings: TrackId? = null,
    onInlineTrackSettingsTaken: () -> Unit = {},
    onOpenMasterEffects: () -> Unit = {},
    /** Shows the Pads destination (feature 014, spec FR-010, FR-018); what it is to show waits in the `PadsViewStore`. */
    onOpenPads: () -> Unit = {},
) {
    DisposableEffect(viewModel) {
        viewModel.screenVisible(true)
        onDispose {
            viewModel.screenVisible(false)
            viewModel.flushSave()
        }
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ReportFirstContentDrawn(state.isFirstContentReady)
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.messages.collect { message ->
            // A notice about automation is every front screen's to show: the one that takes it first shows it (feature 015).
            if (!viewModel.messageShown(message)) return@collect
            if (snackbarHostState.showTimelineMessage(message) == SnackbarResult.ActionPerformed) viewModel.messageAction(message)
        }
    }
    // "Show automation" and a notice's "Show" (feature 015, spec FR-010, FR-036): the request waits in the application's
    // store as state, whichever screen made it, and the Timeline acts on it while it is in front, which this effect is
    // the sign of. A screen above the Timeline has stepped back by then.
    LaunchedEffect(viewModel, state.showRequest) {
        state.showRequest?.let(viewModel::showAutomation)
    }
    // The doors that lead to a screen above the Timeline (feature 013): each request is handed to the shell once.
    val openTrackSettings by rememberUpdatedState(onOpenTrackSettings)
    val openMasterEffects by rememberUpdatedState(onOpenMasterEffects)
    LaunchedEffect(viewModel) {
        viewModel.nestedRequests.collect { request ->
            when (request) {
                is NestedScreenRequest.TrackSettings -> openTrackSettings(request.trackId, request.section)
                NestedScreenRequest.MasterEffects -> openMasterEffects()
            }
        }
    }
    // The ways into the drum sequencer (feature 014): each request is handed to the shell once, as the doors above are.
    val openPads by rememberUpdatedState(onOpenPads)
    LaunchedEffect(viewModel) {
        viewModel.padsRequests.collect { openPads() }
    }
    val layoutMode = rememberLayoutMode()
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val layout = TimelineLayout.from(maxWidth, maxHeight, layoutMode)
        // The ViewModel is not told: it hears the layout when the lanes box is measured under it, and its store takes
        // one lane at a time by that (spec FR-005).
        val laneLayout = layout.laneLayout(maxHeight)
        // The transport bar spans the screen: its width places Record and the monitor toggle (feature 010, spec FR-007).
        LaunchedEffect(maxWidth) { viewModel.barWidthMeasured(maxWidth) }
        // The hand-off across 840 dp (spec FR-042): the open form moves between the nested entry and the inline row;
        // the typed draft travels through the session, so nothing is lost either way.
        LaunchedEffect(layout.inlineSettings, inlineTrackSettings, state.expandedTrack) {
            if (inlineTrackSettings != null) {
                // From the settings screen (feature 013, spec FR-006): the shell closed it because the window grew and
                // names the track here. A window that shrank again on the way gets the screen back, as below.
                if (layout.inlineSettings) {
                    viewModel.expandTrack(inlineTrackSettings)
                } else {
                    onOpenTrackSettings(inlineTrackSettings, SettingsSection.Top)
                }
                onInlineTrackSettingsTaken()
            } else if (!layout.inlineSettings && state.expandedTrack != null) {
                val id = state.expandedTrack
                viewModel.expandTrack(null)
                // No door: the screen is shown where the track's rack was last scrolled to (feature 013, spec FR-007).
                if (id != null) onOpenTrackSettings(id, SettingsSection.Top)
            }
        }
        val callbacks = remember(viewModel) {
            TimelineCallbacks(
                onPlayPause = viewModel::playPause,
                onSkipToStart = viewModel::skipToStart,
                onStepBar = viewModel::stepBar,
                onSeek = viewModel::seek,
                onScrubStart = viewModel::scrubStart,
                onScrub = viewModel::scrub,
                onScrubEnd = viewModel::scrubEnd,
                onMasterVolume = viewModel::setMasterVolume,
                onMetronomeToggle = viewModel::toggleMetronome,
                onMetronomeSettings = { viewModel.openSheet(TimelineSheet.MetronomeSettings) },
                onViewportMeasured = viewModel::viewportMeasured,
                onZoomAround = viewModel::zoomAround,
                onZoomStep = viewModel::zoomStep,
                onScrollBy = viewModel::scrollBy,
                onScrollTo = viewModel::scrollTo,
                onZoomTo = viewModel::zoomTo,
                onFit = viewModel::fitProject,
                onOverviewStripShown = viewModel::setOverviewStripShown,
                onFullScreen = viewModel::setFullScreen,
                onGrid = viewModel::setGrid,
                onAddTrack = viewModel::addAudioTrack,
                onSelectTrack = viewModel::selectTrack,
                onToggleMute = viewModel::toggleMute,
                onToggleSolo = viewModel::toggleSolo,
                onGain = viewModel::setGain,
                onTrackSettings = viewModel::openTrackSettings,
                onMoveTrack = viewModel::moveTrack,
                onDeleteTrack = viewModel::requestDeleteTrack,
                onConfirmDeleteTrack = viewModel::confirmDeleteTrack,
                onDismissDeleteTrack = viewModel::dismissDeleteTrack,
                onAddAudio = viewModel::addAudio,
                onAddAudioAsNewTrack = viewModel::addAudioAsNewTrack,
                onDrop = viewModel::drop,
                onExpandTrack = viewModel::expandTrack,
                onSelectClip = viewModel::selectClip,
                onClearSelection = viewModel::clearSelection,
                onSplit = viewModel::split,
                onMoveClip = viewModel::moveClip,
                onDeleteClip = viewModel::deleteClip,
                onSetFollowsTempo = viewModel::setFollowsTempo,
                onClipDragStart = viewModel::clipDragStart,
                onClipDrag = viewModel::clipDrag,
                onClipDragEnd = viewModel::clipDragEnd,
                onClipDragCancel = viewModel::clipDragCancel,
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onOpenSheet = viewModel::openSheet,
                onTempoDragging = viewModel::tempoDragging,
                onTempoCommit = viewModel::tempoCommit,
                onTapTempo = viewModel::tapTempo,
                onTimeSignature = viewModel::setTimeSignature,
                onClickSound = viewModel::selectClickSound,
                onImportCustomSound = viewModel::importCustomSound,
                onSubdivision = viewModel::selectSubdivision,
                onCycleBeat = viewModel::cycleBeat,
                onStyle = viewModel::selectStyle,
                onArm = viewModel::arm,
                onRecord = viewModel::record,
                onResetClip = { viewModel.resetClip() },
                onMonitorToggle = viewModel::toggleMonitor,
                onCountIn = viewModel::setCountIn,
                onRequestMicrophone = viewModel::requestMicrophone,
                // The mixer (feature 012): every settled gesture closes the undo group the same way.
                onMixerToggle = viewModel::toggleMixer,
                onMixerHeight = viewModel::setMixerHeight,
                onOpenMixerWindow = viewModel::openMixerWindow,
                onPan = viewModel::setPan,
                onGainSettled = viewModel::gestureSettled,
                onPanSettled = viewModel::gestureSettled,
                onMasterSettled = viewModel::gestureSettled,
                onStripSelect = viewModel::selectTrack,
                onLanesMeasured = viewModel::lanesMeasured,
                onResetTrackClip = viewModel::resetTrackClip,
                onResetMasterClip = viewModel::resetMasterClip,
                // Effects (feature 013): the door to a track's rack and the inline row's messages.
                onTrackEffects = viewModel::openTrackEffects,
                onRackMessage = viewModel::rackMessage,
                onMasterEffects = viewModel::openMasterEffects,
                // Drum tracks (feature 014): the ways into the sequencer and a pattern clip's end.
                onAddDrumTrack = viewModel::addDrumTrack,
                onOpenPads = viewModel::openPads,
                onOpenPattern = viewModel::openPattern,
                onDuplicateClip = viewModel::duplicateClip,
                onAddPattern = viewModel::addPattern,
                onHandleDragStart = viewModel::handleDragStart,
                onHandleDrag = viewModel::handleDrag,
                onHandleDragEnd = viewModel::handleDragEnd,
                onHandleDragCancel = viewModel::handleDragCancel,
                onClipLonger = viewModel::clipLonger,
                onClipShorter = viewModel::clipShorter,
                onRowRevealed = viewModel::rowRevealed,
            )
        }
        TimelineScreenContent(
            state = state,
            callbacks = callbacks,
            telemetry = viewModel.telemetry,
            inputTelemetry = viewModel.inputTelemetry,
            mixTelemetry = viewModel.mixTelemetry,
            automation = viewModel.automation,
            values = viewModel.automationValues,
            layout = layout,
            snackbarHostState = snackbarHostState,
            modifier = Modifier.fillMaxSize(),
            laneLayout = laneLayout,
        )
    }
}
