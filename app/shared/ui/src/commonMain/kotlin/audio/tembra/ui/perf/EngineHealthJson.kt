package audio.tembra.ui.perf

import audio.tembra.engine.CaptureSnapshot
import audio.tembra.engine.perf.AudioHealth

/**
 * The `engine-health.json` the iOS collector pulls at the end of the stress journey
 * (contracts/engine-audio-health.md; the transport's three counters appended by feature 009, the capture's four by
 * feature 010, the mixer's two by feature 012, the effects' two by feature 013, the drums' three by feature 014,
 * automation's two by feature 015): schema 1, the journey, whether a stream was open, twenty-two counters (zeros with no
 * stream). The alignment and the monitoring delay come from [capture], the latencies in use, as `AudioHealthPublisher` derives them; both read 0 while nothing is armed. The
 * meter frames the sheet missed come from [meterFramesDropped] (`MeterFrameCounter`); the blocks the output guard
 * replaced come from the engine's health, and the overload notices a screen showed from [overloadNotices] (the
 * project session's count, spec FR-056 of feature 013). Written by hand: the file is twenty-two integers and the module
 * has no JSON dependency of its own.
 */
internal fun engineHealthJson(health: AudioHealth?, capture: CaptureSnapshot? = null, meterFramesDropped: Long = 0L, overloadNotices: Long = 0L): String {
    val h = health ?: AudioHealth(callbacks = 0, lastMicros = 0, maxMicros = 0, overBudget = 0, xruns = 0, realtime = false)
    val alignmentMs = if (capture != null && capture.armed && capture.sampleRate > 0) capture.alignmentFrames * 1000L / capture.sampleRate else 0L
    val monitorDelayMs = if (capture != null && capture.monitoring) (capture.inputLatencyNanos + capture.outputLatencyNanos) / NANOS_PER_MILLI else 0L
    return buildString {
        append("{\"schema\":1,\"journey\":\"stress\",\"stream_open\":").append(health != null)
        append(",\"health\":{\"callbacks\":").append(h.callbacks)
        append(",\"last_us\":").append(h.lastMicros)
        append(",\"max_us\":").append(h.maxMicros)
        append(",\"over_budget\":").append(h.overBudget)
        append(",\"xruns\":").append(h.xruns)
        append(",\"realtime\":").append(if (h.realtime) 1 else 0)
        append(",\"avg_us\":").append(h.avgMicros)
        append(",\"starvation\":").append(h.starvation)
        append(",\"clips_active\":").append(h.clipsActive)
        append(",\"input_overruns\":").append(h.inputOverruns)
        append(",\"record_backlog\":").append(h.recordBacklog)
        append(",\"take_alignment_ms\":").append(alignmentMs)
        append(",\"monitor_delay_ms\":").append(monitorDelayMs)
        append(",\"master_clips\":").append(h.masterClips)
        append(",\"meter_frames_dropped\":").append(if (health != null) meterFramesDropped else 0L)
        append(",\"broken_output\":").append(h.brokenOutput)
        append(",\"overload_notices\":").append(if (health != null) overloadNotices else 0L)
        append(",\"late_hits\":").append(h.lateHits)
        append(",\"inexact_passages\":").append(h.inexactPassages)
        append(",\"drum_voices\":").append(h.drumVoicesMax)
        append(",\"automation_late\":").append(h.automationLate)
        append(",\"automation_curves_max\":").append(h.automationCurvesMax)
        append("}}")
    }
}

private const val NANOS_PER_MILLI = 1_000_000L
