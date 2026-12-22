package audio.tembra.engine.perf

/** The audio-health counters the telemetry drain publishes once per second in measurement builds (spec FR-015). */
enum class PerfCounter {
    AUDIO_CALLBACKS,
    AUDIO_LAST_US,
    AUDIO_MAX_US,
    AUDIO_OVER_BUDGET,
    AUDIO_XRUNS,
    AUDIO_REALTIME,
    // Feature 009: the transport's counters (contracts/engine-c-abi-v6.md health fields).
    AUDIO_AVG_US,
    AUDIO_STARVATION,
    AUDIO_CLIPS_ACTIVE,
    // Feature 010: the capture counters (contracts/engine-c-abi-v7.md health fields and the capture snapshot).
    AUDIO_INPUT_OVERRUNS,
    AUDIO_RECORD_BACKLOG,
    AUDIO_TAKE_ALIGNMENT_MS,
    AUDIO_MONITOR_DELAY_MS,
    // Feature 012: the master clamp (ABI revision 8's health field) and the meter frames the sheet's frame loop missed.
    AUDIO_MASTER_CLIPS,
    AUDIO_METER_FRAMES_DROPPED,
    // Feature 013: the blocks the renderer's finite guard replaced by silence (ABI revision 9's health field) and the
    // overload notices a screen showed (the session's count, spec FR-056).
    AUDIO_BROKEN_OUTPUT,
    AUDIO_OVERLOAD_NOTICES,
    // Feature 014: the hits that could not sound at their frame, the repeat's wraps without a matching head and the
    // largest count of drum voices, summed over the drum tracks, in one rendered block (ABI revision 12's health
    // fields).
    AUDIO_LATE_HITS,
    AUDIO_INEXACT_PASSAGES,
    AUDIO_DRUM_VOICES,
    // Feature 015: the sudden changes of sounding settings written more than a millisecond after their place and the
    // largest count of curves in a table the callback applied (ABI revision 13's health fields).
    AUDIO_AUTOMATION_LATE,
    AUDIO_AUTOMATION_CURVES_MAX,
}
