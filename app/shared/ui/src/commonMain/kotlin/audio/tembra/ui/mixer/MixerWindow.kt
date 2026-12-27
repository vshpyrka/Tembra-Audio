package audio.tembra.ui.mixer

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import audio.tembra.ui.automation.showAutomationNotices
import audio.tembra.ui.di.AppGraph
import audio.tembra.ui.pads.LocalDrumSequencerShown
import audio.tembra.ui.perf.anchorRoot
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCallbacks
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.delay

/**
 * The mixer window's root for a platform host (feature 012, spec FR-021a, research R10): the graph's ViewModel factory
 * and the theme around [MixerWindowScreen], the way `App` roots the main window, with the perf anchor root so the
 * journeys and the adb drivers reach the window's controls by tag. Android's `MixerWindowActivity` sets this as its
 * content and finishes on [onProjectGone]. [onClose] is the header's back button and Escape: the host closes the window and
 * brings the timeline's forward (iOS has no mixer window). [drumSequencerShown] is the main window's: hidden, a drum
 * strip's menu offers no way into the sequencer.
 */
@Composable
fun MixerWindow(appGraph: AppGraph, drumSequencerShown: Boolean, modifier: Modifier = Modifier, onProjectGone: () -> Unit = {}, onClose: () -> Unit = {}) {
    CompositionLocalProvider(LocalMetroViewModelFactory provides appGraph.metroViewModelFactory, LocalDrumSequencerShown provides drumSequencerShown) {
        TembraTheme {
            Box(Modifier.anchorRoot()) { MixerWindowScreen(onProjectGone = onProjectGone, onClose = onClose, modifier = modifier) }
        }
    }
}

/**
 * The window's screen: the ViewModel's state and its edits as the strips' callbacks; the rest of the timeline's
 * callbacks are absent here. [onProjectGone] fires once the session has had no project for [PROJECT_GONE_MILLIS]: a
 * project switch passes through an empty state for a moment, which the delay lets by.
 */
@Composable
internal fun MixerWindowScreen(onProjectGone: () -> Unit, modifier: Modifier = Modifier, onClose: () -> Unit = {}, viewModel: MixerWindowViewModel = metroViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnProjectGone by rememberUpdatedState(onProjectGone)
    LaunchedEffect(state.open) {
        if (!state.open) {
            delay(PROJECT_GONE_MILLIS)
            currentOnProjectGone()
        }
    }
    // The session's notices about automation (feature 015, spec FR-036): the window shows one unless the main window took it.
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel, snackbarHostState) {
        snackbarHostState.showAutomationNotices(viewModel.automationNotices, viewModel::automationNoticeShown, viewModel.automation.onNoticeAction)
    }
    val callbacks = remember(viewModel) {
        TimelineCallbacks.None.copy(
            onToggleMute = viewModel::toggleMute,
            onToggleSolo = viewModel::toggleSolo,
            onGain = viewModel::setGain,
            onPan = viewModel::setPan,
            onMasterVolume = viewModel::setMasterVolume,
            onGainSettled = viewModel::gestureSettled,
            onPanSettled = viewModel::gestureSettled,
            onMasterSettled = viewModel::gestureSettled,
            onResetTrackClip = viewModel::resetTrackClip,
            onResetMasterClip = viewModel::resetMasterClip,
            // The one door this window has (feature 013, spec FR-059): the main window comes forward on the master's effects.
            onMasterEffects = viewModel::openMasterEffects,
        )
    }
    MixerWindowContent(
        state = state,
        callbacks = callbacks,
        telemetry = viewModel.mixTelemetry,
        inputTelemetry = viewModel.inputTelemetry,
        modifier = modifier,
        onClose = onClose,
        values = viewModel.automationValues,
        playing = state.playing,
        automation = viewModel.automation,
        snackbarHostState = snackbarHostState,
    )
}

/** How long the session may be without a project before the window takes it as closed (a switch reopens within a frame or two). */
private const val PROJECT_GONE_MILLIS = 300L
