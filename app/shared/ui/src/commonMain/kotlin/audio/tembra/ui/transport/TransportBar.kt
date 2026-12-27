package audio.tembra.ui.transport

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.metronome.components.PlayPauseButton
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme

/**
 * The transport bar (contracts/timeline-screen.md; the arranger tablet bar): on `surface_level1` with the
 * `surface_level2_border` seam above, [height] tall, the master volume at the start, skip-to-start, one bar back,
 * the metronome's play/pause button (tagged `transport.play`), one bar forward, the time readout and the metronome
 * toggle. Stateless: [state] and [callbacks] come from the owning screen, [telemetry] feeds the readout per frame.
 * On a tablet or desktop window the controls stay together, centred in the bar.
 * The master volume follows the bar's own width (spec FR-007, D1 2026-10-26): from [MasterInlineFrom] the slider is
 * inline with its percentage ([MasterVolumeInline]); narrower it is a speaker button that opens the slider in a pop-up
 * above the bar ([MasterVolumeButton]). Narrower than [ReadoutStacksBelow] (a phone in portrait) the readout stacks
 * its two values so that every control keeps its target and nothing overlaps (spec FR-004 names all seven, left to
 * right).
 *
 * The master volume's slider, in either form, is the volume's control as every fader and slider of a setting is
 * (feature 015, spec FR-008, FR-039, FR-040): where the screen gives [TransportUiState.master] and [controls] it stands
 * in its own menu, carries the volume's mark and the ring of an armed volume, and follows the volume's curve while the
 * project plays. A bar that is given neither is what it was.
 */
@Composable
internal fun TransportBar(
    state: TransportUiState,
    callbacks: TransportCallbacks,
    telemetry: TransportTelemetry,
    modifier: Modifier = Modifier,
    height: Dp = TembraTheme.spacing.transportHeightCompact,
    /** What the bar's master volume shares for its automation (feature 015): its menu's commands, its live value, the two facts of the moment. */
    controls: ControlAutomation = ControlAutomation.None,
) {
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val enabled = state.transportEnabled
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val masterInline = maxWidth >= MasterInlineFrom
        // A phone in portrait: tighter gaps and the stacked readout, so the seven controls fit.
        val recordInBar = maxWidth >= RecordInBarFrom
        val narrow = maxWidth < (if (recordInBar) ReadoutStacksBelowWithRecord else ReadoutStacksBelow)
        val sidePadding = if (narrow) spacing.xs else spacing.sm
        val gap = if (narrow) NarrowGap else spacing.xs
        val masterMin = if (masterInline) rememberMasterInlineMinWidth() else spacing.touchTargetMin
        // What is left for the readout once the master volume's floor and the five targets have theirs (a doubled font
        // shrinks to it). The readout carries no weight: it is measured at its own width.
        // With Record in the bar: one more target and one more gap (eight controls, seven gaps).
        val targets = if (recordInBar) 5 else 4
        val gaps = if (recordInBar) 7 else 6
        val readoutMax = maxWidth - sidePadding * 2 - gap * gaps - masterMin - spacing.touchTargetMin * targets - PlayDiameter
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .background(daw.surfaceLevel1)
                .padding(horizontal = sidePadding)
                .testTag(ROOT_TAG),
            // From a tablet's width up the controls stay together in the middle of the bar, the slider at its own width
            // (its weight does not fill) with the free space split either side. A phone's bar has only the speaker button
            // and spreads the room evenly between the seven (the budget above keeps every gap at least [gap]).
            horizontalArrangement = if (masterInline) Arrangement.spacedBy(gap, Alignment.CenterHorizontally) else Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (masterInline) {
                MasterVolumeInline(
                    percent = state.masterVolume,
                    onVolume = callbacks.onMasterVolume,
                    modifier = Modifier.weight(1f, fill = false),
                    automation = state.master,
                    controls = controls,
                )
            } else {
                MasterVolumeButton(
                    percent = state.masterVolume,
                    onVolume = callbacks.onMasterVolume,
                    // The button is centred in the bar: from its top to the bar's, then the card's own gap above the bar.
                    popupClearance = (height - spacing.touchTargetMin) / 2 + spacing.sm,
                    automation = state.master,
                    controls = controls,
                )
            }
            TransportButton(
                icon = TembraIcon.SkipPrevious,
                description = TransportCopy.skipToStart,
                onClick = callbacks.onSkipToStart,
                enabled = enabled && state.seekEnabled,
                testTag = PerfAnchors.TRANSPORT_SKIP_START,
            )
            TransportButton(
                icon = TembraIcon.FastRewind,
                description = TransportCopy.stepBack,
                onClick = { callbacks.onStepBar(-1) },
                enabled = enabled && state.seekEnabled,
                testTag = STEP_BACK_TAG,
            )
            PlayPauseButton(
                running = state.isPlaying,
                onToggle = callbacks.onPlayPause,
                diameter = PlayDiameter,
                testTag = PerfAnchors.TRANSPORT_PLAY,
                startDescription = TransportCopy.play,
                stopDescription = TransportCopy.pause,
            )
            TransportButton(
                icon = TembraIcon.FastForward,
                description = TransportCopy.stepForward,
                onClick = { callbacks.onStepBar(1) },
                enabled = enabled && state.seekEnabled,
                testTag = STEP_FORWARD_TAG,
            )
            if (recordInBar) {
                RecordButton(
                    state = state.record,
                    onRecord = callbacks.onRecord,
                    countInBeatsLeft = state.countInBeatsLeft,
                    enabled = enabled,
                    telemetry = telemetry,
                )
            }
            TimeReadout(
                positionSeconds = state.positionSeconds,
                lengthSeconds = state.lengthSeconds,
                playing = state.isPlaying,
                telemetry = telemetry,
                stacked = narrow,
                maxWidth = readoutMax,
                countInBeatsLeft = state.countInBeatsLeft,
            )
            MetronomeButton(
                on = state.metronomeOn,
                onSettings = callbacks.onMetronomeSettings,
                enabled = enabled,
            )
        }
    }
}

/** From this bar width the master slider is inline; narrower, a speaker button opens it in a pop-up (spec FR-007, D1). */
private val MasterInlineFrom = 600.dp
/** Below this width the one-line readout (about 150 dp) no longer fits beside the master volume and the five targets. */
private val ReadoutStacksBelow = 520.dp
/** From this bar width the Record button joins the bar (feature 010, FR-007); narrower, the armed track's header has it. */
private val RecordInBarFrom = 432.dp
/** With Record in the bar the one-line readout needs 600 dp (the master slider goes inline there too). */
private val ReadoutStacksBelowWithRecord = 600.dp
/** The narrow bar's gap: 4 + 6 × 2 + 44 speaker + 3 × 44 + 48 + 44 + a 56 dp stacked readout fit 360 dp. */
private val NarrowGap = 2.dp

internal const val ROOT_TAG = "transport.bar"
internal const val STEP_BACK_TAG = "transport.stepBack"
internal const val STEP_FORWARD_TAG = "transport.stepForward"

/** The play button inside a 64 dp bar: 48 dp, the landscape metronome block's smallest size. */
private val PlayDiameter = 48.dp
