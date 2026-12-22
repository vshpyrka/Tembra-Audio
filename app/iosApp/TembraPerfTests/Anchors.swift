import XCTest

/// The perf anchors as XCUITest sees them: every `testTag` of `PerfAnchors` (shared/ui) reaches the accessibility
/// identifier of its element (Compose Multiplatform maps `testTag` to `accessibilityIdentifier`). The values mirror
/// `PerfAnchors` exactly; a tag that changes there changes here.
enum Anchors {
    static let startRoot = "screen.timeline"
    static let navTuner = "nav.item.tuner"
    static let navMetronome = "nav.item.metronome"
    static let tunerRoot = "screen.tuner"
    static let tunerModeAutoListen = "tuner.mode.autoListen"
    static let tunerModeByEar = "tuner.mode.byEar"
    static let tunerNoteReadout = "tuner.meter"
    static let metronomeRoot = "screen.metronome"
    static let metronomeStartStop = "metronome.play"
    static let metronomeTempoUp = "metronome.dial.up"
    static let metronomeTempoDown = "metronome.dial.down"
    static let metronomeTempoReadout = "metronome.tempoReadout"
    static let devtoolsWriteHealth = "devtools.writeHealth"

    // Feature 009 (contracts/perf-instrumentation.md).
    static let navProjects = "nav.item.projects"
    static let projectsRoot = "screen.projects"
    static let projectsSearch = "projects.search"
    static let projectsCardDemo = "projects.card.demo"
    static let navTimeline = "nav.item.timeline"
    static let timelineRoot = "screen.timeline"
    static let timelineAddTrack = "timeline.toolbar.addTrack"
    static let timelineSplit = "timeline.toolbar.split"
    static let timelineUndo = "timeline.toolbar.undo"
    static let timelineRuler = "timeline.ruler"
    static let timelineLaneFirst = "timeline.lane.0"
    static let timelineClipFirst = "timeline.clip.first"
    static let timelineTrackMenuFirst = "timeline.track.menu.0"
    static let timelineTrackSettings = "timeline.track.menu.settings"
    static let timelineSettingsClose = "timeline.settings.close"
    static let transportPlay = "transport.play"
    static let transportSkipStart = "transport.skipStart"
    static let transportMetronome = "transport.metronome"
    static let transportReadout = "transport.readout"
    static let dialogStopAndLeaveConfirm = "dialog.stopAndLeave.confirm"

    // Feature 009's design iteration D1 (T146): the phone bar's speaker button, its pop-up's slider, the overview strip
    // and its window.
    static let transportMasterButton = "transport.master.button"
    static let transportMaster = "transport.master"
    static let timelineOverview = "timeline.overview"
    static let timelineOverviewWindow = "timeline.overview.window"

    // Feature 009's step 8e (clips follow the project tempo): the toolbar's tempo pill (read as "Tempo <bpm> beats per
    // minute"), its dialog's steppers and Done button.
    static let timelineTempo = "timeline.toolbar.tempo"
    static let timelineTempoUp = "timeline.tempo.up"
    static let timelineTempoDown = "timeline.tempo.down"
    static let timelineTempoDone = "timeline.tempo.done"

    // Feature 010 (timeline recording, contracts/perf-instrumentation.md).
    static let timelineTrackArmFirst = "timeline.track.arm.0"
    static let timelineTrackMeterFirst = "timeline.track.meter.0"
    static let timelineTrackRecordFirst = "timeline.track.record.0"
    static let timelineTrackClipFirst = "timeline.track.clip.0"
    static let transportRecord = "transport.record"
    static let timelineMonitor = "timeline.toolbar.monitor"
    static let timelineOverflowMonitor = "timeline.toolbar.overflow.monitor"
    static let timelineMetronomeSheet = "timeline.metronomeSheet"
    static let timelineMetronomeSwitch = "timeline.metronomeSheet.switch"
    static let metronomeCountIn = "metronome.sheet.countIn"
    static let timelineClipTake = "timeline.clip.take"
    static let snackbarMicrophoneSettings = "snackbar.microphone.settings"
    static let dialogStopRecordingConfirm = "dialog.stopRecording.confirm"

    /// The arm toggle, the meter and Record of track `index` (the recording journey's new track is the last one).
    static func timelineLane(_ index: Int) -> String { "timeline.lane.\(index)" }
    static func trackArm(_ index: Int) -> String { "timeline.track.arm.\(index)" }
    static func trackMeter(_ index: Int) -> String { "timeline.track.meter.\(index)" }
    static func trackClip(_ index: Int) -> String { "timeline.track.clip.\(index)" }
    static func trackRecord(_ index: Int) -> String { "timeline.track.record.\(index)" }
    // Feature 011 (contracts/perf-instrumentation.md, journey `windowing`): the first clip's menu and the shortcut sheet.
    static let timelineClipMenuFirst = "timeline.clip.first.menu"
    static let shortcutSheet = "shortcuts.sheet"

    // Feature 012 (contracts/perf-instrumentation.md, journey `mixer`): the Mixer button, the sheet, the first strip's
    // controls (strip i through the functions below), the master strip, the window button and the settings' pan slider.
    static let projectsCardStress = "projects.card.stressTracks"
    static let timelineOverflowButton = "timeline.toolbar.overflow.button"
    static let timelineMixer = "timeline.toolbar.mixer"
    static let timelineOverflowMixer = "timeline.toolbar.overflow.mixer"
    static let mixerSheet = "mixer.sheet"
    static let mixerHandle = "mixer.handle"
    static let mixerStrips = "mixer.strips"
    static let mixerStripFaderFirst = "mixer.strip.fader.0"
    static let mixerStripPanFirst = "mixer.strip.pan.0"
    static let mixerStripSoloFirst = "mixer.strip.solo.0"
    static let mixerStripMuteFirst = "mixer.strip.mute.0"
    static let mixerStripMeterFirst = "mixer.strip.meter.0"
    static let mixerStripClipFirst = "mixer.strip.clip.0"
    static let mixerStripNameFirst = "mixer.strip.name.0"
    static let mixerMasterFader = "mixer.master.fader"
    static let mixerMasterMeter = "mixer.master.meter"
    static let mixerMasterClip = "mixer.master.clip"
    static let mixerWindowOpen = "mixer.window.open"
    static let trackSettingsPan = "trackSettings.pan"

    /// The fader, pan knob, Solo, Mute, meter, clip latch and name of strip `index`.
    static func mixerFader(_ index: Int) -> String { "mixer.strip.fader.\(index)" }
    static func mixerPan(_ index: Int) -> String { "mixer.strip.pan.\(index)" }
    static func mixerSolo(_ index: Int) -> String { "mixer.strip.solo.\(index)" }
    static func mixerMute(_ index: Int) -> String { "mixer.strip.mute.\(index)" }
    static func mixerMeter(_ index: Int) -> String { "mixer.strip.meter.\(index)" }
    static func mixerClip(_ index: Int) -> String { "mixer.strip.clip.\(index)" }
    static func mixerName(_ index: Int) -> String { "mixer.strip.name.\(index)" }

    // Feature 013 (contracts/perf-instrumentation.md "Anchors", journeys `effects` and `effects-load`): the track menu's
    // "Effects" entry, the master strip's "FX" button, a rack's section with its switch, Undo, Redo and "Add effect",
    // the master's screen and its back button, the load project's card and the library's grid, and the settings
    // screen's root, where the rack of a track is hosted on a compact window (`timeline.settings.inline` on an
    // expanded one).
    static let timelineTrackEffects = "timeline.track.menu.effects"
    static let mixerMasterFx = "mixer.master.fx"
    static let effectsSection = "effects.section"
    static let effectsRackOn = "effects.rack.on"
    static let effectsUndo = "effects.undo"
    static let effectsRedo = "effects.redo"
    static let effectsAdd = "effects.add"
    static let masterEffectsRoot = "screen.masterEffects"
    static let masterEffectsClose = "masterEffects.close"
    static let projectsCardEffectsLoad = "projects.card.effectsLoad"
    static let projectsGrid = "projects.grid"
    static let trackSettingsRoot = "screen.trackSettings"
    static let trackSettingsInline = "timeline.settings.inline"

    // A rack's cards and their controls are addressed by place: `index` is the card's place in its rack from 0, `band`
    // an equaliser's band from 0, `type` the effect type's wire name (`distortion`, `eq`, `compressor`, `reverb`,
    // `delay`), `entry` a card menu row's id (`presets`, `moveUp`, `moveDown`, `reset`, `remove`), and `handle`,
    // `setting` and `choice` the DSP contract's names in lower camel case.

    /// The picker's row of one effect type.
    static func effectsPicker(_ type: String) -> String { "effects.picker.\(type)" }
    static func effectsCard(_ index: Int) -> String { "effects.card.\(index)" }
    /// The card's header row, which opens and collapses it.
    static func effectsCardHeader(_ index: Int) -> String { "effects.card.header.\(index)" }
    /// The effect's own switch.
    static func effectsCardOn(_ index: Int) -> String { "effects.card.on.\(index)" }
    /// The button that opens the card's menu; a row of the open menu is `effectsCardMenuEntry`.
    static func effectsCardMenu(_ index: Int) -> String { "effects.card.menu.\(index)" }
    static func effectsCardMenuEntry(_ index: Int, _ entry: String) -> String { "effects.card.menu.\(index).\(entry)" }
    /// A row of the list "Presets" opens in the card menu's place: the type's preset `preset`, from 0 ("Default").
    static func effectsCardPreset(_ index: Int, _ preset: Int) -> String { "effects.card.presets.\(index).\(preset)" }
    /// The card's plot: the journeys wait for it before they touch the card.
    static func effectsPlot(_ index: Int) -> String { "effects.plot.\(index)" }
    static func effectsHandle(_ index: Int, _ handle: String) -> String { "effects.handle.\(index).\(handle)" }
    static func effectsKnob(_ index: Int, _ setting: String) -> String { "effects.knob.\(index).\(setting)" }
    static func effectsChip(_ index: Int, _ choice: String) -> String { "effects.chip.\(index).\(choice)" }
    /// An equaliser band's row under the plot, and that band's switch.
    static func effectsBand(_ index: Int, _ band: Int) -> String { "effects.band.\(index).\(band)" }
    static func effectsBandOn(_ index: Int, _ band: Int) -> String { "effects.band.on.\(index).\(band)" }
    /// A compressor's gain-reduction meter.
    static func effectsReduction(_ index: Int) -> String { "effects.reduction.\(index)" }

    // Feature 014 (contracts/perf-instrumentation.md "Anchors", journeys `pads` and `pads-load`): the Pads item and
    // screen, its empty states, toolbar and controls, and on Timeline the "+ Track" menu, a drum track's menu entries,
    // the first pattern clip with its handle and the overflow's entries for a pattern clip.
    static let navPads = "nav.item.pads"
    static let padsRoot = "screen.pads"
    static let padsOpenProjects = "pads.empty.openProjects"
    static let padsAddDrumTrack = "pads.empty.addDrumTrack"
    static let padsAddPattern = "pads.empty.addPattern"
    static let padsPicker = "pads.toolbar.picker"
    static let padsPickerAdd = "pads.picker.addPattern"
    static let padsPickerDuplicate = "pads.picker.duplicate"
    static let padsUndo = "pads.toolbar.undo"
    static let padsRedo = "pads.toolbar.redo"
    static let padsTempo = "pads.toolbar.tempo"
    static let padsOverflow = "pads.toolbar.overflow"
    static let padsKit = "pads.kit"
    static let padsModeSteps = "pads.mode.steps"
    static let padsModeLevel = "pads.mode.level"
    static let padsLoop = "pads.loop"
    static let padsFollow = "pads.follow"
    static let padsSwing = "pads.swing"
    static let padsLength = "pads.length"
    static let padsBeats = "pads.beats"
    static let padsClear = "pads.clearPattern"
    static let padsPlacement = "pads.placement"
    static let padsPlacementShorter = "pads.placement.shorter"
    static let padsPlacementLonger = "pads.placement.longer"
    static let padsOverview = "pads.overview"
    static let padsSteps = "pads.steps"
    static let timelineAddTrackAudio = "timeline.addTrack.audio"
    static let timelineAddTrackDrum = "timeline.addTrack.drum"
    static let timelineTrackMenuPads = "timeline.track.menu.pads"
    static let timelineTrackMenuAddPattern = "timeline.track.menu.addPattern"
    static let timelinePatternClipFirst = "timeline.patternClip.first"
    static let timelinePatternHandle = "timeline.patternClip.handle"
    static let timelineOverflowEditPattern = "timeline.toolbar.overflow.editPattern"
    static let timelineOverflowDuplicate = "timeline.toolbar.overflow.duplicate"

    // Feature 014: the families by name or place (`sound` and `kit` are wire names, places count from 0).
    static func padsSound(_ sound: String) -> String { "pads.sound.\(sound)" }
    static func padsSoundMute(_ sound: String) -> String { "pads.sound.mute.\(sound)" }
    static func padsSoundSolo(_ sound: String) -> String { "pads.sound.solo.\(sound)" }
    static func padsSoundLevel(_ sound: String) -> String { "pads.sound.level.\(sound)" }
    static func padsSoundMenu(_ sound: String) -> String { "pads.sound.menu.\(sound)" }
    static func padsSoundMenuEntry(_ sound: String, _ entry: String) -> String { "pads.sound.menu.\(sound).\(entry)" }
    static func padsStep(_ sound: String, _ step: Int) -> String { "pads.step.\(sound).\(step)" }
    static func padsStepMenuEntry(_ entry: String) -> String { "pads.step.menu.\(entry)" }
    static func padsBar(_ bar: Int) -> String { "pads.bar.\(bar)" }
    static func padsKitEntry(_ kit: String) -> String { "pads.kit.\(kit)" }
    static func padsLengthEntry(_ bars: Int) -> String { "pads.length.\(bars)" }
    static func padsBeat(_ index: Int) -> String { "pads.beats.\(index)" }
    static func padsPickerEntry(_ index: Int) -> String { "pads.picker.\(index)" }
    static func timelinePadsButton(_ track: Int) -> String { "timeline.track.pads.\(track)" }
    static func timelinePatternClip(_ index: Int) -> String { "timeline.patternClip.\(index)" }
    static func timelinePatternMenuEntry(_ entry: String) -> String { "timeline.patternClip.menu.\(entry)" }

    // Feature 015 (automation, contracts/automation-ui.md §13, journey `automation`): the track menu's entry and the
    // overflow's entry for the master, the Master row's lane, the point bar's buttons and the notices' actions.
    static let timelineTrackMenuAutomation = "timeline.track.menu.automation"
    static let timelineOverflowMasterAutomation = "timeline.toolbar.overflow.masterAutomation"
    static let automationLaneMaster = "automation.lane.master"
    static let automationBarLower = "automation.bar.lower"
    static let automationBarRaise = "automation.bar.raise"
    static let automationBarEarlier = "automation.bar.earlier"
    static let automationBarLater = "automation.bar.later"
    static let automationBarDelete = "automation.bar.delete"
    static let automationNoticeShow = "automation.notice.show"
    static let automationNoticeTurnOn = "automation.notice.turnOn"
    static let automationNoticeUndo = "automation.notice.undo"

    // Feature 015: the families by row, place or name (rows and places count from 0; a list's row is `volume`, `pan`
    // or `effect.<n>.<setting>`; the menus' rows are `selectAll`, `clear`, `addPoint` and `show`, `record`, `switch`,
    // `clear`).
    static func automationLane(_ row: Int) -> String { "automation.lane.\(row)" }
    static func automationSetting(_ row: Int) -> String { "automation.lane.\(row).setting" }
    static func automationSwitch(_ row: Int) -> String { "automation.lane.\(row).switch" }
    static func automationRecord(_ row: Int) -> String { "automation.lane.\(row).record" }
    static func automationMenu(_ row: Int) -> String { "automation.lane.\(row).menu" }
    static func automationClose(_ row: Int) -> String { "automation.lane.\(row).close" }
    static func automationLaneMenuEntry(_ entry: String) -> String { "automation.lane.menu.\(entry)" }
    static func automationListEntry(_ key: String) -> String { "automation.list.\(key)" }
    static func automationListEffect(_ index: Int) -> String { "automation.list.effect.\(index)" }
    static func automationPoint(_ row: Int, _ index: Int) -> String { "automation.lane.\(row).point.\(index)" }
    static func automationBend(_ row: Int, _ index: Int) -> String { "automation.lane.\(row).bend.\(index)" }
    static func automationControlMenuEntry(_ entry: String) -> String { "automation.control.menu.\(entry)" }

    /// The `screen.timeline` value once every visible overview is built; "loading" before (not an anchor of its own).
    static let timelineReadyState = "ready"

    /// Generous for a cold process on a cool phone.
    static let timeout: TimeInterval = 10

    /// Between two readings of a frame that must agree for a control to count as at rest (a reading itself takes
    /// longer than a frame of the app's 300 ms motion).
    static let stillPause: TimeInterval = 0.1

    /// How long a tap's result may take before the tap counts as not having landed.
    static let resultTimeout: TimeInterval = 3
}

extension XCUIApplication {
    /// Pauses when the project still plays: the play button is named "Pause" then. Playback stops by itself at the end of
    /// the last clip and returns to where the run began, so a tap on Play meant as a pause would start it again.
    /// Starts the project again, from where the last run began, when the transport is on show and idle: playback stops by
    /// itself at the end of the last clip, and a journey whose steps outlast the project wants its edits to keep sounding.
    func keepPlaying() {
        let play = anchor(Anchors.transportPlay)
        guard play.exists, play.label != "Pause" else { return }
        play.tap()
        let deadline = Date().addingTimeInterval(Anchors.resultTimeout)
        while play.label != "Pause" && Date() < deadline { Thread.sleep(forTimeInterval: Anchors.stillPause) }
    }

    func pauseIfPlaying(file: StaticString = #filePath, line: UInt = #line) {
        let play = findAnchor(Anchors.transportPlay, file: file, line: line)
        if play.label == "Pause" { play.tap() }
    }

    /// The element behind an anchor, whatever its role (Compose nodes are generic `other` elements).
    func anchor(_ tag: String) -> XCUIElement {
        descendants(matching: .any).matching(identifier: tag).firstMatch
    }

    /// Waits for the anchor and fails the journey loudly when it never appears (spec US1 scenario 4).
    @discardableResult
    func waitForAnchor(_ tag: String, file: StaticString = #filePath, line: UInt = #line) -> XCUIElement {
        let element = anchor(tag)
        XCTAssertTrue(element.waitForExistence(timeout: Anchors.timeout), "perf anchor '\(tag)' not found", file: file, line: line)
        return element
    }

    func tapAnchor(_ tag: String, file: StaticString = #filePath, line: UInt = #line) {
        waitForAnchor(tag, file: file, line: line).tap()
    }

    /// Turns the metronome click on or off. The transport's metronome button opens the metronome settings sheet, where the
    /// click's switch is: tap the button, wait for the switch, tap it, drag the sheet down by its header and wait until it
    /// is gone. The drag starts in the header's row, at the switch's height and left of it, where the title and the row's
    /// room are: since the sheet opens fully expanded only (9f1998db), its tagged node spans the whole window, so a point
    /// near that node's top was the screen's top edge, where iOS pulled down the Notification Centre instead (feature 014,
    /// the iPhone 14 round of 2026-12-15).
    func toggleMetronomeClick(file: StaticString = #filePath, line: UInt = #line) {
        tapAnchor(Anchors.transportMetronome, file: file, line: line)
        let toggle = waitForAnchor(Anchors.timelineMetronomeSwitch, file: file, line: line)
        toggle.tap()
        let header = screenPoint(toggle.frame.minX - 60, toggle.frame.midY)
        header.press(forDuration: 0.05, thenDragTo: header.withOffset(CGVector(dx: 0, dy: 600)))
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: anchor(Anchors.timelineMetronomeSwitch))
        XCTAssertEqual(XCTWaiter.wait(for: [gone], timeout: Anchors.timeout), .completed, "the metronome settings sheet did not close", file: file, line: line)
    }

    /// A point in screen coordinates (an element's `frame`), reached from the app's origin rather than through an
    /// element: a tap or a drag there costs no element query.
    func screenPoint(_ x: CGFloat, _ y: CGFloat) -> XCUICoordinate {
        coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: x, dy: y))
    }

    /// Brings the Projects card `tag` on screen, swiping the grid to it when it is off screen: the grid composes only
    /// the cards on screen, and the load project of feature 013, edited last, sorts above the demo. A card the grid
    /// does not hold fails in the tap that follows. Used by the effects journey; the older journeys open the demo with
    /// `tapAnchor`, so their durations stay what they were.
    func showProjectCard(_ tag: String) {
        let card = anchor(tag)
        if !card.exists && !card.waitForExistence(timeout: 3) {
            let grid = anchor(Anchors.projectsGrid)
            for _ in 0..<4 where !card.exists { grid.swipeUp() }
            for _ in 0..<8 where !card.exists { grid.swipeDown() }
        }
    }

    /// The anchor's element, found at once when it is on screen and waited for otherwise: `waitForExistence` alone
    /// takes a second even for an element that is there (it looks after its first poll), which is most of what a tap
    /// costs on a Compose tree. Fails the journey loudly when the anchor never appears, as `waitForAnchor` does. The
    /// effects journey's; the older journeys keep `waitForAnchor`, so their durations stay what they were.
    @discardableResult
    func findAnchor(_ tag: String, file: StaticString = #filePath, line: UInt = #line) -> XCUIElement {
        let element = anchor(tag)
        if !element.exists {
            XCTAssertTrue(element.waitForExistence(timeout: Anchors.timeout), "perf anchor '\(tag)' not found", file: file, line: line)
        }
        return element
    }

    func tapFound(_ tag: String, file: StaticString = #filePath, line: UInt = #line) {
        findAnchor(tag, file: file, line: line).tap()
    }

    // Taps that follow an animation (the effects journey; the same care as `Anchors.kt`, where the Pixel 6 Pro showed
    // the fault on 2026-11-26). A control is reported from the first frame of the motion that brings it (the mixer
    // sheet sliding up with the master strip's "FX" button on it, a menu growing, a card travelling), and a touch on
    // a sheet that is still moving is taken by the sheet as a drag and never becomes a tap. The fault was not seen on
    // iOS, where the element queries between a toggle and the next tap take longer than the motion; but nothing in
    // this driver waited for the motion either. A finger waits for the thing to stand still; so do these.

    /// The frame of `element` once it stands still: two readings, `Anchors.stillPause` apart, that agree. `first` is a
    /// reading the caller already holds. Fails the journey loudly when the element never rests.
    func frameAtRest(_ element: XCUIElement, _ tag: String, first: CGRect? = nil,
                     file: StaticString = #filePath, line: UInt = #line) -> CGRect {
        var last = first ?? element.frame
        let deadline = Date().addingTimeInterval(Anchors.timeout)
        while Date() < deadline {
            Thread.sleep(forTimeInterval: Anchors.stillPause)
            let now = element.frame
            if now == last && !now.isEmpty { return now }
            last = now
        }
        XCTFail("perf anchor '\(tag)' did not come to rest within \(Anchors.timeout) s", file: file, line: line)
        return last
    }

    /// The anchor's frame once it is found and stands still.
    func frameAtRest(_ tag: String, file: StaticString = #filePath, line: UInt = #line) -> CGRect {
        frameAtRest(findAnchor(tag, file: file, line: line), tag, file: file, line: line)
    }

    /// A tap on the anchor once it stands still, at its place on the screen.
    func tapAtRest(_ tag: String, file: StaticString = #filePath, line: UInt = #line) {
        let frame = frameAtRest(tag, file: file, line: line)
        screenPoint(frame.midX, frame.midY).tap()
    }

    /// Taps `tag` once it stands still and waits for what the tap is for: the anchor `result` on show, or with `gone`
    /// no longer on show. The wait for rest is what makes the tap land. The second tap is for a first one that
    /// demonstrably did not: after `Anchors.resultTimeout` the result has not come and the control still stands
    /// there; it is made once, written to the log, and the journey fails loudly when the result does not follow it
    /// either. `place` gives the control's frame at rest where finding it takes more than a look (a rack's host
    /// scrolls to it).
    func tapFor(_ tag: String, _ result: String, gone: Bool = false, place: (() -> CGRect)? = nil,
                file: StaticString = #filePath, line: UInt = #line) {
        func tapOnce() {
            let frame = place?() ?? frameAtRest(tag, file: file, line: line)
            screenPoint(frame.midX, frame.midY).tap()
        }
        func arrived(within seconds: TimeInterval) -> Bool {
            let element = anchor(result)
            let deadline = Date().addingTimeInterval(seconds)
            repeat {
                if element.exists != gone { return true }
                Thread.sleep(forTimeInterval: Anchors.stillPause)
            } while Date() < deadline
            return false
        }
        tapOnce()
        if arrived(within: Anchors.resultTimeout) { return }
        if anchor(tag).exists {
            NSLog("TembraJourney: a tap on '%@' at rest did not land within %.0f s: tapping once more", tag, Anchors.resultTimeout)
            tapOnce()
            if arrived(within: Anchors.timeout) { return }
        }
        XCTFail("tapping perf anchor '\(tag)' did not \(gone ? "dismiss" : "bring") '\(result)'", file: file, line: line)
    }
}
