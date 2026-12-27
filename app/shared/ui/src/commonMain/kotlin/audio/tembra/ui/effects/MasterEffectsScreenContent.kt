package audio.tembra.ui.effects

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.designsystem.SnackbarHostInset
import audio.tembra.ui.designsystem.TaggedSnackbar
import audio.tembra.ui.designsystem.verticalScrollWithScrollbar
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.shortcuts.NestedTimelineAvailability
import audio.tembra.ui.shortcuts.NestedTimelineShortcuts
import audio.tembra.ui.shortcuts.nestedTimelineKeyHandling
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.tracksettings.TrackSettingsCopy
import audio.tembra.ui.transport.TransportBar
import audio.tembra.ui.transport.TransportButton
import audio.tembra.ui.transport.TransportCallbacks

/**
 * The master effects screen as plain content (feature 013, contracts/effects-ui.md "MasterEffectsScreen"; spec FR-004,
 * FR-005, FR-007, FR-063): the track settings screen's frame around the master's rack and nothing else. A header with
 * the back control and the rack's title, "Master"; the rack's section, whose own header reads "Effects" and carries Undo
 * and Redo, because Timeline's toolbar is not on show; the Timeline's transport bar at the bottom; the rack's messages
 * in [snackbarHostState] above the bar. The root answers the Timeline's chords for undo, redo, play and go-to-start
 * (spec FR-015). Root tag `screen.masterEffects`.
 *
 * The screen is the rack's host: the rack's layout comes from the screen's own size and is told through [onRackLayout]
 * when it is first known and whenever it changes, and a card with its plot beside its knobs fits between the header and
 * the transport bar. The section never scrolls by itself: the screen scrolls it, tells where it came to rest through
 * [onRackScroll], and [scrollState] is the wiring's, which opens the screen where it was left.
 *
 * Since feature 015 (contracts/automation-ui.md §10; spec FR-008, FR-039) the knobs of the cards and the bar's master
 * volume carry their marks and their own menus, with the commands of [automation]; the session's notices about
 * automation join the rack's messages in [snackbarHostState], each with the tag of its own action. Without
 * [automation] the screen is what it was before.
 */
@Composable
internal fun MasterEffectsScreenContent(
    state: MasterEffectsUiState,
    callbacks: RackCallbacks,
    transportCallbacks: TransportCallbacks,
    telemetry: TransportTelemetry,
    effectTelemetry: EffectTelemetry,
    spectrumTelemetry: SpectrumTelemetry,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRackLayout: (RackLayout) -> Unit = {},
    onRackScroll: (Int) -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    /** Automation's commands for the knobs' menus and the bar's master volume (feature 015); none, and the controls are what they were. */
    automation: AutomationCallbacks = AutomationCallbacks.None,
    /** The values the curves give their settings, read per frame by a knob of the rack and by the bar's slider (feature 015, spec FR-040). */
    automationValues: AutomationTelemetry? = null,
) {
    val spacing = TembraTheme.spacing
    val daw = TembraTheme.daw
    // What the rack's knobs and the bar's master volume share for their automation (feature 015).
    val controls = remember(automation, automationValues, state.transport.isPlaying, state.automationLocked) {
        ControlAutomation(automation, automationValues, state.transport.isPlaying, state.automationLocked)
    }
    // Undo, redo, play and go-to-start work here as on the Timeline, whose own keys are out of composition (FR-015).
    val shown by rememberUpdatedState(state)
    val transport by rememberUpdatedState(transportCallbacks)
    val rack by rememberUpdatedState(callbacks)
    val keys = remember {
        NestedTimelineShortcuts(
            state = { NestedTimelineAvailability(canUndo = shown.canUndo, canRedo = shown.canRedo, seekEnabled = shown.transport.seekEnabled) },
            onPlayPause = { transport.onPlayPause() },
            onSkipToStart = { transport.onSkipToStart() },
            onUndo = { rack.onUndo() },
            onRedo = { rack.onRedo() },
        )
    }
    BoxWithConstraints(modifier = modifier.fillMaxSize().background(daw.canvasLevel0).testTag(EffectsTestTags.MASTER_SCREEN).nestedTimelineKeyHandling(keys)) {
        val rackLayout = RackLayout.from(maxWidth, maxHeight)
        // What the rack scrolls in: the screen between its header row and the transport bar.
        val viewportHeight = (maxHeight - spacing.toolbarHeight - spacing.transportHeightCompact).coerceAtLeast(0.dp)
        val tellLayout by rememberUpdatedState(onRackLayout)
        LaunchedEffect(rackLayout) { tellLayout(rackLayout) }
        ScrollAtRestEffect(scrollState, onRackScroll)
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(spacing.toolbarHeight).padding(horizontal = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TransportButton(icon = TembraIcon.ArrowLeft, description = TrackSettingsCopy.back, onClick = onBack, testTag = EffectsTestTags.MASTER_CLOSE)
                Text(
                    text = state.rack.title,
                    style = TembraTheme.typography.titleLarge,
                    color = TembraTheme.colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = spacing.sm).testTag(EffectsTestTags.MASTER_TITLE),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScrollWithScrollbar(scrollState)
                    .padding(horizontal = spacing.pageMargin, vertical = spacing.md),
            ) {
                EffectRackSection(
                    rack = state.rack,
                    callbacks = callbacks,
                    telemetry = effectTelemetry,
                    spectrum = spectrumTelemetry,
                    layout = rackLayout,
                    showHistory = true,
                    viewportHeight = viewportHeight,
                    controls = controls,
                )
            }
            TransportBar(state = state.transport, callbacks = transportCallbacks, telemetry = telemetry, controls = controls)
        }
        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = spacing.transportHeightCompact)) { data ->
            // The action as a tagged button: a notice about automation brings the tag of its own action (feature 015),
            // "Turn on", "Show", "Undo". Inset as Material insets the snackbar it draws itself, so that the rack's
            // messages stand where they stood.
            TaggedSnackbar(data, modifier = Modifier.padding(SnackbarHostInset))
        }
    }
}
