package audio.tembra.ui.mixer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.automation.AutomationCallbacks
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.designsystem.FocusMemory
import audio.tembra.ui.designsystem.TaggedSnackbar
import audio.tembra.ui.designsystem.focusRestoringRoot
import audio.tembra.ui.perf.MeterFrameCounter
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.session.MixTelemetry
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.transport.TransportButton

/**
 * The mixer filling a window of its own (feature 012, spec FR-021a; contracts/mixer-ui.md): the strip row and the pinned
 * master in the full form (the dial drops below 480 dp of window height, the knob below 292, as in the sheet), over the
 * same telemetry read once per frame at the root (research R6) and its own focus-restoring root. `paneTitle` "Mixer",
 * tag `mixer.window`.
 *
 * A slim header tops the window in every state (free-form and full screen), since the window may have no caption bar
 * and no taskbar: [TembraIcon.ArrowBack] "Back to Timeline" and the title "Mixer". The back button and Escape call
 * [onClose]; its height comes off the window's before the strips pick their form. No selection: the timeline's selection stays in its window.
 */
@Composable
internal fun MixerWindowContent(
    state: MixerWindowUiState,
    callbacks: TimelineCallbacks,
    telemetry: MixTelemetry,
    inputTelemetry: InputTelemetry,
    modifier: Modifier = Modifier,
    onClose: () -> Unit = {},
    /**
     * The values of the settings that follow a curve, and whether the project plays (feature 015, spec FR-040): a
     * strip's fader is drawn from them while it plays. Without them every strip is what it was before.
     */
    values: AutomationTelemetry? = null,
    playing: Boolean = false,
    /** The commands of the strips' own menus on the fader and the knob, of the master fader's, and their grips (feature 015, spec FR-008, FR-032). */
    automation: AutomationCallbacks = AutomationCallbacks.None,
    /** Where the window shows the session's notices about automation (feature 015, spec FR-036): "Recorded: Volume, Track 1". */
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val feed = rememberMeterFeed(active = state.open, strips = state.strips, inputTelemetry = inputTelemetry)
    val focusMemory = remember { FocusMemory() }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(daw.surfaceLevel2)
            // The window draws edge to edge: its content keeps clear of the status bar, the cutout and the gesture bar
            // (spec FR-026), so the header's back button is never under the clock; the strips get the height left.
            .windowInsetsPadding(WindowInsets.safeDrawing)
            // Escape leaves the window as the back button does; the window's own back gesture is the host's.
            .onPreviewKeyEvent { event ->
                if (event.key != Key.Escape) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) onClose()
                true
            }
            .focusRestoringRoot(focusMemory)
            .testTag(MixerTestTags.WINDOW)
            .semantics { paneTitle = MixerCopy.mixer }
            // One frame of the window: the one telemetry read, then every strip's draw (contracts/perf-instrumentation.md).
            .drawWithContent {
                PerfTrace.section(PerfSection.TIMELINE_MIXER_FRAME) {
                    val frameNanos = feed.tick.longValue
                    telemetry.read(frameNanos, feed.levels)
                    MeterFrameCounter.shared.frame(frameNanos)
                    drawContent()
                }
            },
    ) {
        // The header takes its height off the window's before the strips choose their form, so nothing clips.
        val form = StripForm.of(MixerHeight.Full, (maxHeight - spacing.touchTargetMin).value)
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(spacing.touchTargetMin).padding(horizontal = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TransportButton(icon = TembraIcon.ArrowBack, description = MixerCopy.backToTimeline, onClick = onClose, testTag = MixerTestTags.WINDOW_BACK)
                Text(
                    text = MixerCopy.mixer,
                    style = TembraTheme.typography.titleMedium,
                    color = TembraTheme.colors.onSurface,
                    modifier = Modifier.padding(start = spacing.xs).semantics { heading() },
                )
            }
            Row(modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = spacing.sm)) {
                MixerStripRow(
                    strips = state.strips,
                    form = form,
                    selectedIndex = null,
                    callbacks = callbacks,
                    feed = feed,
                    modifier = Modifier.weight(1f),
                    canReorder = state.canReorder,
                    values = values,
                    playing = playing,
                    automation = automation,
                )
                // The master's fader shares what the strips' controls do for their automation (feature 015, spec FR-008): no
                // setting is armed while a count-in or a take runs, which is also when the tracks keep their order.
                val masterControls = remember(automation, values, playing, state.canReorder) { ControlAutomation(automation, values, playing, locked = !state.canReorder) }
                MasterStrip(master = state.master, callbacks = callbacks, feed = feed, modifier = Modifier.padding(end = spacing.pageMargin), controls = masterControls)
            }
        }
        // Over the strips' foot, as a screen's messages are; nothing of the window is laid out for it.
        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter)) { data -> TaggedSnackbar(data) }
    }
}
