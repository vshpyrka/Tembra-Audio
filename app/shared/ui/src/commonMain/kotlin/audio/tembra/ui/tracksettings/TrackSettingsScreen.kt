package audio.tembra.ui.tracksettings

import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import audio.tembra.core.effects.EffectId
import audio.tembra.core.project.TrackId
import audio.tembra.ui.automation.showAutomationNotices
import audio.tembra.ui.effects.WatchPlayingSound
import audio.tembra.ui.effects.showRackMessage
import audio.tembra.ui.transport.MetronomeSheetHost
import audio.tembra.ui.transport.TransportCallbacks
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.flow.collectLatest

/**
 * The nested track-settings entry's wiring (contracts/timeline-screen.md): the ViewModel from the Metro graph (one per
 * entry store), opened on [trackId], visible while composed; a track that no longer exists pops the entry.
 *
 * [section] is the door the entry was opened through (feature 013, spec FR-058). Through "Effects" the ViewModel asks
 * the section into view; without a door (the hand-off from the inline form) the screen starts where the track's rack
 * was last scrolled to (FR-007), which is the top after "Track settings", whose door forgot that offset. The wiring
 * also owns what the rack needs from its host: the ViewModel's messages into the screen's snackbar, and a reading slot
 * for each card that shows the playing sound ([WatchPlayingSound]).
 */
@Composable
fun TrackSettingsScreen(
    trackId: TrackId,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    section: SettingsSection = SettingsSection.Top,
    /** Shows the Pads destination (feature 014, spec FR-011): called once the kit row has left the track for the sequencer. */
    onOpenPads: () -> Unit = {},
    viewModel: TrackSettingsViewModel = metroViewModel(),
) {
    DisposableEffect(viewModel, trackId, section) {
        viewModel.open(trackId, section)
        viewModel.screenVisible(true)
        onDispose { viewModel.screenVisible(false) }
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.closed) {
        if (state.closed) onBack()
    }
    // "Show automation" on one of the form's controls and a notice's "Show" (feature 015, spec FR-010, FR-036): the
    // request waits in the application's store, and this screen steps back so that the Timeline, in front again, acts on it.
    LaunchedEffect(state.showRequested) {
        if (state.showRequested) onBack()
    }
    // The form's scroll begins anew once the state shows the track, which is a frame after the effect above pointed the
    // ViewModel at it: only then is the offset read that track's rack's, and the form long enough to be scrolled to it.
    val shown = state.trackId == trackId
    val scrollState = key(shown) {
        rememberScrollState(initial = if (shown && section == SettingsSection.Top) viewModel.rackScroll else 0)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.messages.collectLatest { message ->
            snackbarHostState.showRackMessage(message, viewModel.messageText(message), viewModel::overloadNoticeShown)
        }
    }
    // The session's notices about automation while this screen is in front (feature 015): "Recorded: Tone, Track 1" with "Show".
    LaunchedEffect(viewModel, snackbarHostState) {
        snackbarHostState.showAutomationNotices(viewModel.automationNotices, viewModel::automationNoticeShown, viewModel.automation.onNoticeAction)
    }
    val watch: (EffectId) -> Unit = remember(viewModel) { viewModel::watchEffect }
    val unwatch: (EffectId) -> Unit = remember(viewModel) { viewModel::unwatchEffect }
    WatchPlayingSound(state.rack, watch, unwatch)
    val openPads by rememberUpdatedState(onOpenPads)
    val callbacks = remember(viewModel) {
        // The kit row: the ViewModel leaves the track for the sequencer, then the shell shows it. A direct call, not a
        // one-shot flow: the row that was tapped is on this screen, so the request has its taker.
        trackSettingsCallbacks(viewModel, onOpenPads = { if (viewModel.leaveForPads()) openPads() })
    }
    // The transport bar's metronome button opens the metronome settings sheet, as on the Timeline.
    var metronomeSheetOpen by rememberSaveable { mutableStateOf(false) }
    val metronomeUi by viewModel.metronomeUi.collectAsStateWithLifecycle()
    val transportCallbacks = remember(viewModel) {
        TransportCallbacks(
            onPlayPause = viewModel::playPause,
            onSkipToStart = viewModel::skipToStart,
            onStepBar = viewModel::stepBar,
            onMasterVolume = viewModel::setMasterVolume,
            onMetronomeToggle = viewModel::toggleMetronome,
            onMetronomeSettings = { metronomeSheetOpen = true },
            onRecord = viewModel::record,
        )
    }
    TrackSettingsScreenContent(
        state = state,
        callbacks = callbacks,
        transportCallbacks = transportCallbacks,
        telemetry = viewModel.telemetry,
        onBack = onBack,
        modifier = modifier,
        effectTelemetry = viewModel.effectTelemetry,
        spectrumTelemetry = viewModel.spectrumTelemetry,
        scrollState = scrollState,
        snackbarHostState = snackbarHostState,
        automationValues = viewModel.automationValues,
    )
    MetronomeSheetHost(
        open = metronomeSheetOpen,
        onDismiss = { metronomeSheetOpen = false },
        ui = metronomeUi,
        controller = viewModel.metronome,
        snackbarHostState = snackbarHostState,
    )
}

/** The form's intents bound to [viewModel], shared with the inline row; the way to the sequencer is the host's ([onOpenPads]). */
internal fun trackSettingsCallbacks(viewModel: TrackSettingsViewModel, onOpenPads: () -> Unit = {}): TrackSettingsCallbacks = TrackSettingsCallbacks(
    onName = viewModel::editName,
    onNameCommit = viewModel::commitName,
    onLabel = viewModel::setLabel,
    onGain = viewModel::setGain,
    onMute = viewModel::setMuted,
    onSolo = viewModel::setSoloed,
    onDelete = viewModel::requestDelete,
    onConfirmDelete = viewModel::confirmDelete,
    onDismissDelete = viewModel::dismissDelete,
    onPan = viewModel::setPan,
    onPanSettled = viewModel::panSettled,
    rack = viewModel.rackCallbacks,
    onRackLayout = viewModel::rackLayout,
    onRackScroll = viewModel::rackScrolled,
    onOpenPads = onOpenPads,
    automation = viewModel.automation,
)
