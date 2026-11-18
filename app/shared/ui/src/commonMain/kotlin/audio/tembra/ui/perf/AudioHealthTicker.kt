package audio.tembra.ui.perf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import audio.tembra.engine.AudioEngine
import audio.tembra.engine.perf.AudioHealthPublisher
import audio.tembra.engine.perf.PerfBuild
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.session.ProjectSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Reads the engine's audio health once per second while the root composition lives. In every build the reading goes
 * to the project session, which watches it for the under-runs of racks the device cannot keep up with (feature 013,
 * spec FR-056): the session launches nothing of its own for that. In measurement builds the counters are also
 * published through the facade (feature 007, spec FR-015), with the meter frames the mixer sheet missed
 * ([meterFrames], feature 012) and the overload notices the session counted (feature 013). The named launch site of
 * both: a `LaunchedEffect` keyed by the engine and the session, owned by the root wiring composable, cancelled with it.
 */
@Composable
fun AudioHealthTicker(engine: AudioEngine, session: ProjectSession, meterFrames: MeterFrameCounter = MeterFrameCounter.shared) {
    LaunchedEffect(engine, session) {
        while (isActive) {
            audioHealthTick(engine, session, meterFrames)
            delay(TICK_MILLIS)
        }
    }
}

/**
 * One tick of [AudioHealthTicker], apart from its loop so that it is tested without a composition: the session sees
 * the reading first, so a notice it counts on this tick is in the counters published with it.
 */
internal fun audioHealthTick(engine: AudioEngine, session: ProjectSession, meterFrames: MeterFrameCounter) {
    session.audioHealthRead(engine.audioHealth())
    if (PerfBuild.PERF_ENABLED) AudioHealthPublisher.publish(engine, PerfTrace, meterFrames.dropped, session.overloadNotices)
}

private const val TICK_MILLIS = 1_000L
