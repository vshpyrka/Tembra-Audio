package audio.tembra.android

import audio.tembra.engine.perf.PerfBuild
import audio.tembra.ui.pads.drumSequencerShown

/**
 * Whether this Android build shows the drum sequencer (feature 014; hidden from release builds since 2026-12-25 while
 * the owner tests it by hand): debug and measurement builds show it. Both windows and the system shortcut list read it.
 */
internal val AndroidDrumSequencerShown: Boolean = drumSequencerShown(debugBuild = BuildConfig.DEBUG, measurementBuild = PerfBuild.PERF_ENABLED)
