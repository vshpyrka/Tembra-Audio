import XCTest

/// The metrics every journey collects (contracts/metric-catalogue.md): wall clock, CPU, memory, the catalogue sections
/// the journey exercises as `XCTOSSignpostMetric(subsystem: "audio.tembra", category: "ui", name:)`, and the
/// animation signpost of the tempo change for the frame-health family. Section names are the signpost names of
/// `app/shared/engine/perf-catalogue.txt`. Every measurement runs `iterationCount` iterations.
enum Metrics {
    /// Twenty, as a round needs (the collector refuses any other count), unless the runner's environment asks for
    /// fewer (`TEST_RUNNER_TEMBRA_PERF_ITERATIONS=1 xcodebuild test-without-building …`): a driver check of a journey by
    /// hand, or a part of a journey that `orchestrate_ios` runs in parts because its twenty iterations do not end inside
    /// a test's hour on the iPhone 14 (`JOURNEY_PARTS`; the parts' measurements are joined into one journey of twenty).
    static let iterationCount: Int = {
        guard let text = ProcessInfo.processInfo.environment["TEMBRA_PERF_ITERATIONS"], let count = Int(text), count > 0 else { return 20 }
        return count
    }()
    static let subsystem = "audio.tembra"

    static var options: XCTMeasureOptions {
        let options = XCTMeasureOptions()
        options.iterationCount = iterationCount
        options.invocationOptions = [.manuallyStart, .manuallyStop]
        return options
    }

    static let tunerSections = ["tuner.load", "tuner.modeSwitch", "tuner.frame"]
    static let metronomeSections = ["metronome.load", "metronome.tempoChange"]
    /// Feature 009 (contracts/perf-instrumentation.md): the timeline journey's sections; the engine's own are emitted
    /// from C++ under the "engine" category. The master pop-up's (design iteration D1) has no interval where the bar is
    /// wide enough for the inline slider.
    static let timelineSections = ["timeline.projectOpen", "timeline.waveform", "transport.play", "transport.seek",
                                   "timeline.zoom", "timeline.scroll", "timeline.clipSplit", "timeline.playheadFrame",
                                   "transport.masterPopup"]
    static let timelineEngineSections = ["engine.prime", "engine.loadClip", "engine.stretch"]
    static let stressTimelineSections = ["timeline.scroll", "timeline.playheadFrame", "transport.play"]
    /// Feature 011 (contracts/perf-instrumentation.md): the window changes, the right-click menu and the destination chords,
    /// with the metronome and the timeline they run over. An iPhone has no keys to press: its chords' section stays empty.
    static let windowingSections = ["shell.windowRelayout", "timeline.contextMenu", "shell.shortcutNavigate", "metronome.load",
                                    "timeline.projectOpen", "transport.play"]

    /// Feature 010 (contracts/perf-instrumentation.md): the recording journey's sections; `engine.takeAlignment` is the C++ one.
    static let recordingSections = ["timeline.arm", "transport.recordStart", "transport.countIn", "timeline.takeFrame",
                                    "transport.recordStop", "timeline.monitorToggle", "timeline.waveform", "transport.play",
                                    "timeline.playheadFrame", "timeline.projectSave"]
    static let recordingEngineSections = ["engine.takeAlignment"]
    /// Feature 012 (contracts/perf-instrumentation.md): the mixer's sections and the timeline ones the journey plays over;
    /// `engine.panApply` is the C++ one.
    static let mixerSections = ["timeline.mixerOpen", "timeline.mixerClose", "timeline.mixerFrame", "timeline.faderDrag",
                                "timeline.panTurn", "transport.masterDrag", "transport.play", "timeline.playheadFrame",
                                "timeline.projectSave"]
    static let mixerEngineSections = ["engine.panApply"]
    /// Feature 013 (contracts/perf-instrumentation.md): the effects' seven sections on the Timeline's screens and the
    /// timeline ones the journey plays over; `engine.settingApply` is the C++ one. `engine.rackProcess` is the host
    /// timing test's alone: the callback never traces.
    static let effectsSections = ["timeline.rackOpen", "timeline.masterRackOpen", "timeline.effectAdd", "timeline.curveDrag",
                                  "timeline.knobDrag", "timeline.curveGlide", "timeline.cardMove", "transport.play",
                                  "timeline.playheadFrame", "timeline.projectSave"]
    /// Its load phase (name `effectsLoad`) opens the load project and one rack and drags one handle.
    static let effectsLoadSections = ["timeline.rackOpen", "timeline.curveDrag", "timeline.projectOpen", "transport.play",
                                      "timeline.playheadFrame", "timeline.projectSave"]
    static let effectsEngineSections = ["engine.settingApply"]
    /// Feature 014 (contracts/perf-instrumentation.md "Required sections"): the pads family's, the two drum intervals
    /// that end at the engine's word (`engine.padToSound`, `engine.editToSound`: opened and closed by the app's Kotlin,
    /// so recorded under "ui" with the rest), the pattern clip's draw on the Timeline, and the timeline ones the journey
    /// plays over. `pads.formChange` shows only on the iPad, where the grid form does; `engine.patternRender` is the host
    /// timing test's alone: the callback never traces, so the journey has no engine section of its own.
    static let padsSections = ["pads.open", "pads.stepToggle", "pads.stepPaint", "pads.stepFrame", "pads.kitChange",
                               "pads.formChange", "timeline.patternClipDraw", "engine.padToSound", "engine.editToSound",
                               "transport.play", "timeline.playheadFrame", "timeline.projectSave"]
    /// Its load phase (name `padsLoad`) opens the load project and Pads and paints one row.
    static let padsLoadSections = ["pads.open", "pads.stepPaint", "pads.stepFrame", "engine.editToSound",
                                   "timeline.projectOpen", "transport.play", "timeline.projectSave"]

    static func section(_ name: String) -> XCTOSSignpostMetric {
        section(name, category: "ui")
    }

    /// A section under another category: the engine's C++ sections are recorded under "engine".
    static func section(_ name: String, category: String) -> XCTOSSignpostMetric {
        XCTOSSignpostMetric(subsystem: subsystem, category: category, name: name)
    }

    static func journey(_ name: String, app: XCUIApplication) -> [XCTMetric] {
        var metrics: [XCTMetric] = [XCTClockMetric(), XCTCPUMetric(application: app), XCTMemoryMetric(application: app)]
        metrics += sections(of: name).map { section($0) }
        metrics += engineSections(of: name).map { section($0, category: "engine") }
        return metrics
    }

    static func sections(of journey: String) -> [String] {
        switch journey {
        case "tuner": return tunerSections
        case "metronome": return metronomeSections
        case "timeline": return timelineSections
        case "recording": return recordingSections
        case "stress": return tunerSections + metronomeSections + stressTimelineSections + ["timeline.mixerFrame"]
        case "windowing": return windowingSections
        case "mixer": return mixerSections
        case "effects": return effectsSections
        case "effectsLoad": return effectsLoadSections
        case "pads": return padsSections
        case "padsLoad": return padsLoadSections
        default: return []
        }
    }

    static func engineSections(of journey: String) -> [String] {
        switch journey {
        case "timeline": return timelineEngineSections
        case "recording": return recordingEngineSections
        case "mixer": return mixerEngineSections
        case "effects", "effectsLoad": return effectsEngineSections
        default: return []
        }
    }
}
