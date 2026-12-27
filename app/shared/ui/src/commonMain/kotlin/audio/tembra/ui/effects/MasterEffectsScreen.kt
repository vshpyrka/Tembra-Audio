package audio.tembra.ui.effects

import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import audio.tembra.core.effects.EffectId
import audio.tembra.ui.automation.showAutomationNotices
import audio.tembra.ui.transport.MetronomeSheetHost
import audio.tembra.ui.transport.TransportCallbacks
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.flow.collectLatest

/**
 * The master effects entry's wiring (feature 013, contracts/effects-ui.md "MasterEffectsScreen"; spec FR-004, FR-005,
 * FR-007): the ViewModel from the Metro graph (one per entry store), visible while composed. Being shown or left
 * changes neither playback, the armed track nor a running take: the screen mirrors the session, as the track settings
 * screen does.
 *
 * The wiring owns what the rack needs from its host: the screen opens where the master's rack was last scrolled to
 * (the offset the racks' store keeps while the project is open); the ViewModel's messages go into the screen's
 * snackbar, a newer one taking the place of the one on show; each card that shows the playing sound holds a reading
 * slot ([WatchPlayingSound]). The
 * `timeline.masterRackOpen` section is the first draw of the section's header, which the section marks for the
 * master's rack itself.
 *
 * Since feature 015 (spec FR-010, FR-036, FR-041, FR-044) the screen shows the session's notices about automation
 * while it is in front, and steps back when a request to show a setting's curve waits in the application's store, as
 * the track settings screen does.
 */
@Composable
fun MasterEffectsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MasterEffectsViewModel = metroViewModel(),
) {
    DisposableEffect(viewModel) {
        viewModel.screenVisible(true)
        onDispose { viewModel.screenVisible(false) }
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // "Show automation" on a knob of the master's rack or on the bar's master volume, and a notice's "Show" (feature
    // 015, spec FR-010, FR-036): the request waits in the application's store, and this screen steps back so that the
    // Timeline, in front again, acts on it.
    LaunchedEffect(state.showRequested) {
        if (state.showRequested) onBack()
    }
    // Read once, as the screen composes: the master is the ViewModel's rack from its first moment.
    val scrollState = rememberScrollState(initial = viewModel.rackScroll)
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.messages.collectLatest { message ->
            snackbarHostState.showRackMessage(message, viewModel.messageText(message), viewModel::overloadNoticeShown)
        }
    }
    // The session's notices about automation while this screen is in front (feature 015): "Automation off: Threshold,
    // Master" with "Turn on".
    LaunchedEffect(viewModel, snackbarHostState) {
        snackbarHostState.showAutomationNotices(viewModel.automationNotices, viewModel::automationNoticeShown, viewModel.automation.onNoticeAction)
    }
    val watch: (EffectId) -> Unit = remember(viewModel) { viewModel::watchEffect }
    val unwatch: (EffectId) -> Unit = remember(viewModel) { viewModel::unwatchEffect }
    WatchPlayingSound(state.rack, watch, unwatch)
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
    MasterEffectsScreenContent(
        state = state,
        callbacks = viewModel.rackCallbacks,
        transportCallbacks = transportCallbacks,
        telemetry = viewModel.telemetry,
        effectTelemetry = viewModel.effectTelemetry,
        spectrumTelemetry = viewModel.spectrumTelemetry,
        onBack = onBack,
        modifier = modifier,
        onRackLayout = viewModel::rackLayout,
        onRackScroll = viewModel::rackScrolled,
        scrollState = scrollState,
        snackbarHostState = snackbarHostState,
        automation = viewModel.automation,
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
