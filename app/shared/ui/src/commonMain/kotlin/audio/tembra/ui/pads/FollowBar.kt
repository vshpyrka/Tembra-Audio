package audio.tembra.ui.pads

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import audio.tembra.engine.TransportSnapshot
import audio.tembra.ui.designsystem.LocalFrameTicksPaused
import audio.tembra.ui.session.TransportTelemetry

/**
 * Follow (feature 014, contracts/pads-ui.md §6.2; spec FR-034; plan, Complexity Tracking 5): while [follow] is on and
 * the project is [playing], an effect reads the sounding bar of the pattern on show from [telemetry] once a frame and
 * asks for it through [onBar] when it changed, never while a pointer is down on the steps ([presses]); a bar that began
 * meanwhile is asked for once the last pointer lifts. It starts from [barOnShow], so turning Follow on shows the
 * sounding bar at once and a bar chosen while Follow is on stays until the next bar sounds.
 *
 * The one reader of the playhead that is not a draw lambda (`compose-state-and-effects`): the bar on show is state, it
 * decides which steps are composed, which chip is selected and what a screen reader names, so it is written once a
 * bar from an effect keyed by what starts and stops it, and never from the frame being drawn (`compose-performance`).
 */
@Composable
internal fun FollowBar(
    follow: Boolean,
    playing: Boolean,
    barOnShow: Int,
    timing: PatternTiming,
    telemetry: TransportTelemetry,
    presses: StepFieldPresses,
    onBar: (Int) -> Unit,
) {
    val currentTiming by rememberUpdatedState(timing)
    val currentBar by rememberUpdatedState(barOnShow)
    val currentOnBar by rememberUpdatedState(onBar)
    // Content drawn ahead holds its ticks still, and so does Follow: it asks the window for no frame of its own.
    val paused = LocalFrameTicksPaused.current
    LaunchedEffect(follow, playing, paused, telemetry, presses) {
        if (!follow || !playing || paused) return@LaunchedEffect
        val snapshot = TransportSnapshot()
        var asked = currentBar
        // The frame clock of endless animations, as the frame tick's: a test pauses and steps it like any other.
        while (true) {
            withInfiniteAnimationFrameNanos { frame ->
                telemetry.read(frame, snapshot)
                if (snapshot.playing && presses.down == 0) {
                    val sounding = currentTiming.stepAt(currentTiming.audibleBeats(snapshot))
                    if (!sounding.isNone && sounding.bar != asked) {
                        asked = sounding.bar
                        currentOnBar(sounding.bar)
                    }
                }
            }
        }
    }
}
