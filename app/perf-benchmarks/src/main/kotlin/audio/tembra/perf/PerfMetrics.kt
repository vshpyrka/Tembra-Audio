@file:OptIn(ExperimentalMetricApi::class)

package audio.tembra.perf

import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.Metric
import androidx.benchmark.macro.TraceSectionMetric

/**
 * The metrics every journey benchmark collects (contracts/metric-catalogue.md): frame timing, memory (peak RSS anon,
 * last heap size), the journey's own trace section (`journey.<name>`, emitted by the test process, hence not
 * target-package only) and the catalogue sections the journey exercises (`TraceSectionMetric(name, Sum)`).
 * Section names are the signpost names of `app/shared/engine/perf-catalogue.txt`.
 */
object PerfMetrics {
    const val PACKAGE = "com.tembraaudio"
    const val ITERATIONS = 20

    private val tunerSections = listOf("tuner.load", "tuner.modeSwitch", "tuner.frame")
    private val metronomeSections = listOf("metronome.load", "metronome.tempoChange")
    // Feature 009 (contracts/perf-instrumentation.md): the twelve sections the timeline journey exercises; the master
    // pop-up's (design iteration D1) reads 0 where the bar is wide enough for the inline slider.
    private val timelineSections = listOf(
        "timeline.projectOpen", "timeline.waveform", "transport.play", "transport.seek", "timeline.zoom", "timeline.scroll",
        "timeline.clipSplit", "timeline.playheadFrame", "engine.prime", "engine.loadClip", "engine.stretch", "transport.masterPopup",
    )
    // Feature 010 (contracts/perf-instrumentation.md): the recording sections and the timeline ones the journey shares.
    private val recordingSections = listOf(
        "timeline.arm", "transport.recordStart", "transport.countIn", "timeline.takeFrame", "transport.recordStop",
        "timeline.monitorToggle", "engine.takeAlignment", "timeline.waveform", "transport.play", "timeline.playheadFrame",
        "timeline.projectSave",
    )
    // Feature 011 (contracts/perf-instrumentation.md): the window changes, the right-click menu and the destination chords,
    // with the metronome and the timeline they run over.
    private val windowingSections = listOf(
        "shell.windowRelayout", "timeline.contextMenu", "shell.shortcutNavigate", "metronome.load", "timeline.projectOpen", "transport.play",
    )
    // Feature 012 (contracts/perf-instrumentation.md): the mixer's sections and the timeline ones the journey plays over.
    private val mixerSections = listOf(
        "timeline.mixerOpen", "timeline.mixerClose", "timeline.mixerFrame", "timeline.faderDrag", "timeline.panTurn",
        "transport.masterDrag", "engine.panApply", "transport.play", "timeline.playheadFrame", "timeline.projectSave",
    )
    // Feature 013 (contracts/perf-instrumentation.md): the effects' sections (the seven on the Timeline's screens and
    // the engine's setting apply) and the timeline ones the journey plays over. `engine.rackProcess` is the host timing
    // test's alone: the callback never traces.
    private val effectsSections = listOf(
        "timeline.rackOpen", "timeline.masterRackOpen", "timeline.effectAdd", "timeline.curveDrag", "timeline.knobDrag",
        "timeline.curveGlide", "timeline.cardMove", "engine.settingApply", "transport.play", "timeline.playheadFrame",
        "timeline.projectSave",
    )
    // Its load phase (name `effectsLoad`, trace `journey.effectsLoad`) opens the load project and one rack and drags one handle.
    private val effectsLoadSections = listOf(
        "timeline.rackOpen", "timeline.curveDrag", "engine.settingApply", "timeline.projectOpen", "transport.play",
        "timeline.playheadFrame", "timeline.projectSave",
    )
    // Feature 014 (contracts/perf-instrumentation.md "Required sections"): the pads family's, the engine's two that end
    // at its word (opened in the app, closed by its acknowledgement), the pattern clip's draw on the Timeline, and the
    // timeline ones the journey plays over. `pads.formChange` shows only where the device offers the grid form;
    // `engine.patternRender` is the host timing test's alone: the callback never traces.
    private val padsSections = listOf(
        "pads.open", "pads.stepToggle", "pads.stepPaint", "pads.stepFrame", "pads.kitChange", "pads.formChange",
        "timeline.patternClipDraw", "engine.padToSound", "engine.editToSound", "transport.play", "timeline.playheadFrame",
        "timeline.projectSave",
    )
    // Its load phase (name `padsLoad`, trace `journey.padsLoad`) opens the load project and Pads and paints one row.
    private val padsLoadSections = listOf(
        "pads.open", "pads.stepPaint", "pads.stepFrame", "engine.editToSound", "timeline.projectOpen", "transport.play",
        "timeline.projectSave",
    )
    private val stressSections = tunerSections + metronomeSections + listOf("timeline.scroll", "timeline.playheadFrame", "transport.play", "timeline.mixerFrame")

    fun journey(name: String): List<Metric> = listOf(
        FrameTimingMetric(),
        MemoryUsageMetric(MemoryUsageMetric.Mode.Max, listOf(MemoryUsageMetric.SubMetric.RssAnon)),
        MemoryUsageMetric(MemoryUsageMetric.Mode.Last, listOf(MemoryUsageMetric.SubMetric.RssAnon)),
        TraceSectionMetric("journey.$name", TraceSectionMetric.Mode.Sum, targetPackageOnly = false),
    ) + sectionsOf(name).map { TraceSectionMetric(it, TraceSectionMetric.Mode.Sum) }

    private fun sectionsOf(name: String): List<String> = when (name) {
        "tuner" -> tunerSections
        "metronome" -> metronomeSections
        "timeline" -> timelineSections
        "recording" -> recordingSections
        "stress" -> stressSections
        "windowing" -> windowingSections
        "mixer" -> mixerSections
        "effects" -> effectsSections
        "effectsLoad" -> effectsLoadSections
        "pads" -> padsSections
        "padsLoad" -> padsLoadSections
        else -> emptyList()
    }
}
