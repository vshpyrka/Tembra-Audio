package audio.tembra.ui.tracksettings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.designsystem.SnackbarHostInset
import audio.tembra.ui.designsystem.TaggedSnackbar
import audio.tembra.ui.designsystem.verticalScrollWithScrollbar
import audio.tembra.ui.effects.RackLayout
import audio.tembra.ui.effects.ScrollAtRestEffect
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.shortcuts.NestedTimelineAvailability
import audio.tembra.ui.shortcuts.NestedTimelineShortcuts
import audio.tembra.ui.shortcuts.nestedTimelineKeyHandling
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.transport.TransportBar
import audio.tembra.ui.transport.TransportButton
import audio.tembra.ui.transport.TransportCallbacks

/**
 * The nested track-settings entry on compact windows (contracts/timeline-screen.md): a header with the back control
 * and the track's name as the title, the form, and the transport bar at the bottom so playback stays in reach
 * (spec FR-041). Root tag `screen.trackSettings`.
 *
 * Since feature 013 the form's "Effects" section is the track's rack, and the screen is its host (contracts/
 * effects-ui.md "Layout rules"; spec FR-003, FR-007, FR-058, FR-063):
 * - the rack's layout comes from the screen's own size and is told through [TrackSettingsCallbacks.onRackLayout] when
 *   it is first known and whenever it changes; a card with its plot beside its knobs fits between the header and the
 *   transport bar;
 * - each new [TrackSettingsUiState.showSection] scrolls the form once, so that the section's header stands at the top
 *   of what is visible;
 * - where the form comes to rest is told through [TrackSettingsCallbacks.onRackScroll]; [scrollState] is the wiring's,
 *   which starts a screen shown without a door where its rack was left;
 * - the rack's messages are shown by [snackbarHostState], above the transport bar; Undo and Redo stand in the
 *   section's header, because Timeline's toolbar is not on show here, and the root answers the Timeline's chords for
 *   undo, redo, play and go-to-start (spec FR-015).
 */
@Composable
internal fun TrackSettingsScreenContent(
    state: TrackSettingsUiState,
    callbacks: TrackSettingsCallbacks,
    transportCallbacks: TransportCallbacks,
    telemetry: TransportTelemetry,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    effectTelemetry: EffectTelemetry = EffectTelemetry { _, _ -> },
    spectrumTelemetry: SpectrumTelemetry = SpectrumTelemetry.None,
    scrollState: ScrollState = rememberScrollState(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    /** The values the curves give their settings, read per frame by a knob of the rack (feature 015, spec FR-040). */
    automationValues: AutomationTelemetry? = null,
) {
    val spacing = TembraTheme.spacing
    val daw = TembraTheme.daw
    // What the bar's master volume shares for its automation (feature 015, spec FR-008), as the form's controls do.
    val barControls = remember(callbacks.automation, automationValues, state.playing, state.automationLocked) {
        ControlAutomation(callbacks.automation, automationValues, state.playing, state.automationLocked)
    }
    // Undo, redo, play and go-to-start work here as on the Timeline, whose own keys are out of composition (FR-015).
    val shown by rememberUpdatedState(state)
    val transport by rememberUpdatedState(transportCallbacks)
    val rack by rememberUpdatedState(callbacks.rack)
    val keys = remember {
        NestedTimelineShortcuts(
            state = { NestedTimelineAvailability(canUndo = shown.canUndo, canRedo = shown.canRedo, seekEnabled = shown.transport.seekEnabled) },
            onPlayPause = { transport.onPlayPause() },
            onSkipToStart = { transport.onSkipToStart() },
            onUndo = { rack.onUndo() },
            onRedo = { rack.onRedo() },
        )
    }
    BoxWithConstraints(modifier = modifier.fillMaxSize().background(daw.canvasLevel0).testTag(TrackSettingsTestTags.ROOT).nestedTimelineKeyHandling(keys)) {
        val rackLayout = RackLayout.from(maxWidth, maxHeight)
        // What the form scrolls in: the screen between its header row and the transport bar.
        val viewportHeight = (maxHeight - spacing.toolbarHeight - spacing.transportHeightCompact).coerceAtLeast(0.dp)
        val onRackLayout by rememberUpdatedState(callbacks.onRackLayout)
        LaunchedEffect(rackLayout) { onRackLayout(rackLayout) }
        ScrollAtRestEffect(scrollState, callbacks.onRackScroll)
        // Where the form's viewport and the section stand, written at placement and read by the request below.
        val viewport = remember { Ref<LayoutCoordinates>() }
        val section = remember { Ref<LayoutCoordinates>() }
        // The request the screen last answered: the one it found when it was first composed, before its door was named.
        var sectionShown by rememberSaveable { mutableIntStateOf(state.showSection) }
        val hasRack = state.rack != null
        LaunchedEffect(state.showSection, hasRack, scrollState) {
            val request = state.showSection
            if (request == sectionShown || !hasRack) return@LaunchedEffect
            // The section is placed by the frame that follows the composition that brought it.
            var top: Float? = null
            var frames = 0
            while (top == null && frames < SECTION_FRAMES) {
                withFrameNanos { }
                top = sectionTop(viewport, section)
                frames++
            }
            if (top != null) scrollState.scrollBy(top)
            sectionShown = request
        }
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(spacing.toolbarHeight).padding(horizontal = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TransportButton(icon = TembraIcon.ArrowLeft, description = TrackSettingsCopy.back, onClick = onBack, testTag = TrackSettingsTestTags.CLOSE)
                Text(
                    text = state.name,
                    style = TembraTheme.typography.titleLarge,
                    color = TembraTheme.colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = spacing.sm).testTag(TrackSettingsTestTags.TITLE),
                )
            }
            TrackSettingsForm(
                state = state,
                callbacks = callbacks,
                rackLayout = rackLayout,
                modifier = Modifier.weight(1f).onPlaced { viewport.value = it }.verticalScrollWithScrollbar(scrollState),
                effectTelemetry = effectTelemetry,
                spectrumTelemetry = spectrumTelemetry,
                showHistory = true,
                viewportHeight = viewportHeight,
                sectionModifier = Modifier.onPlaced { section.value = it },
                automationValues = automationValues,
            )
            TransportBar(state = state.transport, callbacks = transportCallbacks, telemetry = telemetry, controls = barControls)
        }
        // As Material draws it, with the action of a notice about automation under its own tag (feature 015): "Show".
        // Inset as Material insets the snackbar it draws itself, so that the rack's messages stand where they stood.
        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = spacing.transportHeightCompact)) { data ->
            TaggedSnackbar(data, modifier = Modifier.padding(SnackbarHostInset))
        }
    }
}

/** How far under the top of [viewport] the top of [section] stands now, in pixels; null until both are placed. */
private fun sectionTop(viewport: Ref<LayoutCoordinates>, section: Ref<LayoutCoordinates>): Float? {
    val outer = viewport.value?.takeIf { it.isAttached } ?: return null
    val inner = section.value?.takeIf { it.isAttached } ?: return null
    return outer.localPositionOf(inner, Offset.Zero).y
}

/** The frames a request waits for the section to be placed before it gives up. */
private const val SECTION_FRAMES = 3
