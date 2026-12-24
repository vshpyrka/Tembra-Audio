package audio.tembra.ui.tracksettings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import audio.tembra.core.effects.EffectId
import audio.tembra.core.project.TrackId
import audio.tembra.ui.effects.RackLayout
import audio.tembra.ui.effects.RackMessage
import audio.tembra.ui.effects.WatchPlayingSound
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.transport.TransportButton
import dev.zacsweers.metrox.viewmodel.metroViewModel

/**
 * The wiring of the expanded layout's inline settings under a track's row, over the lanes' area only (spec FR-041): the ViewModel from the
 * Metro graph, opened on [trackId] and visible while the row is composed; a deleted track collapses it. The ViewModel
 * is the Timeline entry's and serves each track's row in turn: the row shows its state only once it is this track's.
 *
 * [section] is the Timeline's request to show the "Effects" section (`TimelineUiState.expandedSection`; feature 013,
 * spec FR-058): 0 for a row opened at its top, otherwise a value that is new each time the row is opened through
 * "Effects" or the key "E". A new value opens the ViewModel through that door, once: the row remembers the request it
 * answered, so a row that scrolls out of the track list and back is not brought into view a second time.
 *
 * The row has no snackbar of its own: its rack's messages go to [onMessage], which is the Timeline's host (research
 * R22), all but the overload notice, which the Timeline shows by itself. Each card that shows the playing sound holds a
 * reading slot for as long ([WatchPlayingSound]).
 */
@Composable
internal fun TrackSettingsInlineRow(
    trackId: TrackId,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
    section: Int = 0,
    onMessage: (RackMessage) -> Unit = {},
    /** A drum track's kit row (feature 014, spec FR-011): the Timeline, on show around the row, opens the sequencer on the track. */
    onOpenPads: () -> Unit = {},
    viewModel: TrackSettingsViewModel = metroViewModel(),
) {
    DisposableEffect(viewModel, trackId) {
        viewModel.open(trackId)
        viewModel.screenVisible(true)
        onDispose { viewModel.screenVisible(false) }
    }
    // After the effect above, and apart from it: a second request for the row that is open must not hide and show it.
    var answered by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(viewModel, trackId, section) {
        if (section != 0 && section != answered) {
            answered = section
            viewModel.open(trackId, SettingsSection.Effects)
        }
    }
    // Every row is served by the one ViewModel, which still holds the track of the row before this one until the effect
    // above has pointed it here; its state says so a frame later. Until then the row shows a form of its own track with
    // nothing in it and no rack yet: never the other track's fields and cards, its cards' reading slots, the
    // "rack open" mark on that rack, or its "closed" (a track deleted from the row before would collapse this one). The
    // request for the section is kept as it stands, so the form still tells a new one from the one it found.
    val latest by viewModel.uiState.collectAsStateWithLifecycle()
    val state = if (latest.trackId == trackId) latest else TrackSettingsUiState(trackId = trackId, rack = null, showSection = latest.showSection)
    LaunchedEffect(state.closed) {
        if (state.closed) onCollapse()
    }
    val forward by rememberUpdatedState(onMessage)
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            when (message) {
                is RackMessage.Removed, is RackMessage.Undone, is RackMessage.Redone -> forward(message)
                // The Timeline, which is on show wherever this row is, shows the overload notice itself (once per project,
                // spec FR-056): the row's copy of it is dropped.
                RackMessage.Overloaded -> Unit
            }
        }
    }
    val watch: (EffectId) -> Unit = remember(viewModel) { viewModel::watchEffect }
    val unwatch: (EffectId) -> Unit = remember(viewModel) { viewModel::unwatchEffect }
    WatchPlayingSound(state.rack, watch, unwatch)
    val openPads by rememberUpdatedState(onOpenPads)
    val callbacks = remember(viewModel) { trackSettingsCallbacks(viewModel, onOpenPads = { openPads() }) }
    TrackSettingsInlineContent(
        state = state,
        callbacks = callbacks,
        onCollapse = onCollapse,
        modifier = modifier,
        effectTelemetry = viewModel.effectTelemetry,
        spectrumTelemetry = viewModel.spectrumTelemetry,
        automationValues = viewModel.automationValues,
    )
}

/**
 * The inline settings as plain content: the collapse control, then the same form as the nested screen. Tagged
 * `timeline.settings.inline`.
 *
 * The row is the rack's host here (feature 013, contracts/effects-ui.md "Layout rules"): the rack's layout comes from
 * the form's own width, which is the lanes' width (Timeline's content less the header column, which the form leaves
 * uncovered), so the two columns of cards follow the form and not the window (013 FR-063), and is told through
 * [TrackSettingsCallbacks.onRackLayout]. The inline form exists only on the Timeline's expanded layout, a window at
 * least 480 dp tall, so its height never asks for the plot beside the knobs. Undo and Redo are the Timeline toolbar's,
 * in view above the row. Each new [TrackSettingsUiState.showSection] brings the section into the view of whatever
 * scrolls the row, the track list: all of it where it fits, its header at the top where it does not.
 */
@Composable
internal fun TrackSettingsInlineContent(
    state: TrackSettingsUiState,
    callbacks: TrackSettingsCallbacks,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
    effectTelemetry: EffectTelemetry = EffectTelemetry { _, _ -> },
    spectrumTelemetry: SpectrumTelemetry = SpectrumTelemetry.None,
    /** The values the curves give their settings, read per frame by the form's sliders and the knobs and plots of the rack (feature 015, spec FR-040). */
    automationValues: AutomationTelemetry? = null,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth().background(TembraTheme.daw.surfaceLevel1).testTag(TrackSettingsTestTags.INLINE)) {
        val rackLayout = RackLayout.from(width = maxWidth, height = Dp.Infinity)
        val onRackLayout by rememberUpdatedState(callbacks.onRackLayout)
        LaunchedEffect(rackLayout) { onRackLayout(rackLayout) }
        val sectionInView = remember { BringIntoViewRequester() }
        // The request the row last answered: the one it found when it was first composed, which was for an earlier row
        // (the ViewModel serves every row in turn), and kept while the row is scrolled out of the list and back.
        var sectionShown by rememberSaveable { mutableIntStateOf(state.showSection) }
        val hasRack = state.rack != null
        LaunchedEffect(state.showSection, hasRack) {
            val request = state.showSection
            if (request == sectionShown || !hasRack) return@LaunchedEffect
            // A frame, so the section is measured where it stands before the track list is asked to scroll to it.
            withFrameNanos { }
            sectionInView.bringIntoView()
            sectionShown = request
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = TembraTheme.spacing.xs), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TransportButton(icon = TembraIcon.ExpandLess, description = TrackSettingsCopy.collapse, onClick = onCollapse, testTag = TrackSettingsTestTags.CLOSE)
            }
            TrackSettingsForm(
                state = state,
                callbacks = callbacks,
                rackLayout = rackLayout,
                effectTelemetry = effectTelemetry,
                spectrumTelemetry = spectrumTelemetry,
                sectionModifier = Modifier.bringIntoViewRequester(sectionInView),
                automationValues = automationValues,
            )
        }
    }
}
