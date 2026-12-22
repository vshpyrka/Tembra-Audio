package audio.tembra.ui.pads

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.components.TempoDialog
import audio.tembra.ui.transport.MetronomeSheetHost
import audio.tembra.ui.transport.TransportCallbacks
import dev.zacsweers.metrox.viewmodel.metroViewModel

/**
 * The Pads destination (feature 014, contracts/pads-ui.md §2; spec FR-001): the drum sequencer of the open project.
 * This is the wiring and nothing below it sees a ViewModel: it obtains the entry-scoped [PadsViewModel], tells it
 * while the screen is on show, collects its state, builds the two holders of callbacks once, and hosts what lies over
 * the content: the metronome sheet behind the transport bar's button, Timeline's tempo dialog behind the tempo pill,
 * and the snackbar, which shows the state's message (the overload notice among them) and reports it shown, acted on
 * and gone. The window's width bucket and its short-height line come from the window's size class, as the Tuner reads
 * them. [onOpenProjects] is the empty state's "Open Projects".
 */
@Composable
fun PadsScreen(
    modifier: Modifier = Modifier,
    onOpenProjects: () -> Unit = {},
    viewModel: PadsViewModel = metroViewModel(),
) {
    DisposableEffect(viewModel) {
        viewModel.screenVisible(true)
        onDispose { viewModel.screenVisible(false) }
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val windowWidth = WindowWidth.from(windowSizeClass)
    val shortWindow = !windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)

    val snackbarHostState = remember { SnackbarHostState() }
    val message = state.message
    LaunchedEffect(viewModel, snackbarHostState, message) {
        if (message == null) return@LaunchedEffect
        viewModel.messageShown()
        // A newer message restarts this effect, which takes the one on show down.
        // A message with an action stays long enough to be acted on.
        val duration = if (message.action != null) SnackbarDuration.Long else SnackbarDuration.Short
        when (snackbarHostState.showSnackbar(message.text, actionLabel = message.action, duration = duration)) {
            SnackbarResult.ActionPerformed -> viewModel.messageAction()
            SnackbarResult.Dismissed -> viewModel.messageDismissed()
        }
    }

    var metronomeSheetOpen by rememberSaveable { mutableStateOf(false) }
    var tempoDialogOpen by rememberSaveable { mutableStateOf(false) }
    val metronomeUi by viewModel.metronomeUi.collectAsStateWithLifecycle()
    val openProjects by rememberUpdatedState(onOpenProjects)
    val callbacks = remember(viewModel) {
        PadsCallbacks(
            onOpenProjects = { openProjects() },
            onAddDrumTrack = viewModel::addDrumTrack,
            onAddPattern = viewModel::addPattern,
            onStepTap = viewModel::stepTap,
            onPaintStart = viewModel::paintStart,
            onPaint = viewModel::paint,
            onPaintEnd = viewModel::paintEnd,
            onStepLevel = viewModel::stepLevel,
            onSoundPress = viewModel::soundPress,
            onSoundMute = viewModel::toggleMute,
            onSoundSolo = viewModel::toggleSolo,
            onSoundGain = viewModel::setSoundGain,
            onSoundGainEnd = viewModel::soundGainEnd,
            onFill = viewModel::fill,
            onClearSound = viewModel::clearSound,
            onSelectPattern = viewModel::selectPattern,
            onDuplicate = viewModel::duplicatePattern,
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onTempo = { tempoDialogOpen = true },
            onKit = viewModel::chooseKit,
            onMode = viewModel::mode,
            onSwing = viewModel::setSwing,
            onSwingEnd = viewModel::swingEnd,
            onLoop = viewModel::loop,
            onFollow = viewModel::follow,
            onPatternLength = viewModel::setPatternLength,
            onBeat = viewModel::chooseBeat,
            onShorter = viewModel::shorter,
            onLonger = viewModel::longer,
            onClearPattern = viewModel::clearPattern,
            onBar = viewModel::showBar,
            onCursorMove = viewModel::moveCursor,
            onCursorEnd = viewModel::cursorToEnd,
            onNeighbourSound = viewModel::neighbourSound,
            onMessageAction = viewModel::messageAction,
            onMessageDismissed = viewModel::messageDismissed,
        )
    }
    val transportCallbacks = remember(viewModel) {
        TransportCallbacks(
            onPlayPause = viewModel::playPause,
            onSkipToStart = viewModel::skipToStart,
            onStepBar = viewModel::stepBar,
            onMasterVolume = viewModel::setMasterVolume,
            onMetronomeToggle = viewModel::toggleMetronome,
            onMetronomeSettings = { metronomeSheetOpen = true },
        )
    }
    PadsScreenContent(
        state = state,
        callbacks = callbacks,
        transportCallbacks = transportCallbacks,
        telemetry = viewModel.telemetry,
        windowWidth = windowWidth,
        shortWindow = shortWindow,
        modifier = modifier,
        snackbarHostState = snackbarHostState,
    )
    val sequencer = state as? PadsUiState.Sequencer
    // The dialog belongs to the pattern on show: once there is none, it is closed and does not come back with the next one.
    LaunchedEffect(sequencer == null) {
        if (sequencer == null) tempoDialogOpen = false
    }
    if (tempoDialogOpen && sequencer != null) {
        val tapCaption by viewModel.tapCaption.collectAsStateWithLifecycle()
        TempoDialog(
            tempo = sequencer.tempo,
            tapCaption = tapCaption,
            onTempoDragging = viewModel::tempoDragging,
            onTempoCommit = viewModel::tempoCommit,
            onTapTempo = viewModel::tapTempo,
            onDismiss = { tempoDialogOpen = false },
        )
    }
    MetronomeSheetHost(
        open = metronomeSheetOpen,
        onDismiss = { metronomeSheetOpen = false },
        ui = metronomeUi,
        controller = viewModel.metronome,
        snackbarHostState = snackbarHostState,
    )
}
