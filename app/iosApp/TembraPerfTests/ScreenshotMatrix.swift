import XCTest

/// The screenshot matrix of spec FR-062 on a simulator (feature 009, T125), driven through the same accessibility
/// identifiers as the journeys: one PNG per state into `TEMBRA_CAPTURE_DIR` (a simulator shares the Mac's file system),
/// named `<TEMBRA_CAPTURE_PREFIX>-<state>.png`; `TEMBRA_STATES` (comma separated) selects states, `TEMBRA_SEED` fills
/// the library. Not a performance test: no preflight, no `-perf`; skipped unless the directory is set.
final class ScreenshotMatrix: XCTestCase {
    private var app: XCUIApplication!
    private var dir: URL!
    private var prefix = "ios"
    private var states: Set<String>?

    override func setUpWithError() throws {
        try super.setUpWithError()
        continueAfterFailure = true
        let env = ProcessInfo.processInfo.environment
        guard let path = env["TEMBRA_CAPTURE_DIR"] else { throw XCTSkip("TEMBRA_CAPTURE_DIR is not set: the matrix runs only when asked for") }
        dir = URL(fileURLWithPath: path)
        prefix = env["TEMBRA_CAPTURE_PREFIX"] ?? "ios"
        if let list = env["TEMBRA_STATES"], !list.isEmpty { states = Set(list.split(separator: ",").map(String.init)) }
        app = XCUIApplication()
        if let seed = env["TEMBRA_SEED"], !seed.isEmpty { app.launchArguments = ["--tembra-projects-seed=\(seed)"] }
        app.launch()
        app.waitForAnchor(Anchors.startRoot)
    }

    private func want(_ state: String) -> Bool { states == nil || states!.contains(state) }

    private func shot(_ state: String) {
        sleep(1)
        let png = XCUIScreen.main.screenshot().pngRepresentation
        try? png.write(to: dir.appendingPathComponent("\(prefix)-\(state).png"))
        let attachment = XCTAttachment(data: png, uniformTypeIdentifier: "public.png") // a phone cannot write to the Mac's directory
        attachment.name = "\(prefix)-\(state)"
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func waitReady() {
        let root = app.waitForAnchor(Anchors.timelineRoot)
        let ready = NSPredicate(format: "value == %@", Anchors.timelineReadyState)
        _ = XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: ready, object: root)], timeout: 15)
    }

    private func openDemo() {
        app.tapAnchor(Anchors.navProjects)
        app.waitForAnchor(Anchors.projectsRoot)
        let demo = app.anchor(Anchors.projectsCardDemo)
        if !demo.waitForExistence(timeout: 2) { app.swipeUp() }
        demo.tap()
        waitReady()
    }

    private func dismiss() {
        // Menus and sheets live in their own windows: a relaunch is the one dismissal that works everywhere, and the
        // app reopens the same project.
        app.terminate(); app.launch(); app.waitForAnchor(Anchors.startRoot); waitReady()
    }

    /// Taps the element when it exists within [timeout]; a missing element skips the state instead of ending the run.
    @discardableResult
    private func tapIfPresent(_ tag: String, timeout: TimeInterval = 5) -> Bool {
        let element = app.anchor(tag)
        guard element.waitForExistence(timeout: timeout) else { print("ScreenshotMatrix: no \(tag)"); return false }
        element.tap(); return true
    }

    /// "+ Track", then "Audio track": the button opens a menu since feature 014 (spec FR-007).
    private func addAudioTrack() {
        if tapIfPresent(Anchors.timelineAddTrack) { tapIfPresent(Anchors.timelineAddTrackAudio, timeout: 2) }
        sleep(1)
    }

    /// Opens the toolbar's overflow menu and taps its row `timeline.toolbar.overflow.<row>`; false when either is missing.
    @discardableResult
    private func overflow(_ row: String) -> Bool {
        tapIfPresent("timeline.toolbar.overflow.button") && tapIfPresent("timeline.toolbar.overflow.\(row)")
    }

    /// Waits up to [timeout] for the element tagged [tag] to leave the tree; false when it is still there.
    private func waitGone(_ tag: String, timeout: TimeInterval = 5) -> Bool {
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.anchor(tag))
        return XCTWaiter.wait(for: [gone], timeout: timeout) == .completed
    }

    /// Presses the overview strip's centre and drags by ([dx], [dy]) points (up is negative and zooms in), through screen
    /// coordinates from the app's origin; false when there is no strip. A drag locks to its first direction, so a
    /// vertical zoom and a sideways scroll are separate presses.
    @discardableResult
    private func dragStrip(dx: CGFloat = 0, dy: CGFloat = 0) -> Bool {
        let strip = app.anchor(Anchors.timelineOverview)
        guard strip.exists else { print("ScreenshotMatrix: no overview strip"); return false }
        let frame = strip.frame
        let origin = app.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0))
        let start = origin.withOffset(CGVector(dx: frame.midX, dy: frame.midY))
        start.press(forDuration: 0.1, thenDragTo: start.withOffset(CGVector(dx: dx, dy: dy)))
        return true
    }

    /// Clips that follow the tempo (feature 009, D2): the demo at 160 BPM, where the pad's two halves must still meet, then
    /// playing across their join, then the selected clip's "Follow tempo" row. One undo puts the demo's tempo back.
    func testClipTempo() {
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        let length = app.anchor("timeline.clip.first").frame.width
        app.tapAnchor(Anchors.timelineTempo)
        app.waitForAnchor(Anchors.timelineTempoUp)
        for _ in 0..<36 { app.tapAnchor(Anchors.timelineTempoUp) }
        app.tapAnchor(Anchors.timelineTempoDone)
        XCTAssertTrue(waitGone(Anchors.timelineTempoDone))
        let pill = app.waitForAnchor(Anchors.timelineTempo).label
        XCTAssertTrue(pill.contains("160"), "the tempo pill reads '\(pill)'")
        let first = app.anchor("timeline.clip.3").frame
        let second = app.anchor("timeline.clip.4").frame
        XCTAssertEqual(first.maxX, second.minX, accuracy: 1.5, "the pad's halves do not meet")
        XCTAssertEqual(app.anchor("timeline.clip.first").frame.width, length, accuracy: 1.5, "a clip's length in beats changed")
        shot("clip-tempo-160")
        tapIfPresent(Anchors.transportPlay)
        XCTAssertTrue(waitReadout("label MATCHES '00:1[3-9].*'", timeout: 40), "playback did not pass the pads' join at 12 s")
        shot("clip-tempo-playing")
        app.pauseIfPlaying()
        app.tapAnchor("timeline.clip.first")
        if overflow("followTempo") == false { XCTFail("no Follow tempo row for the selected clip") }
        app.tapAnchor("timeline.toolbar.overflow.button")
        app.waitForAnchor("timeline.toolbar.overflow.followTempo")
        shot("clip-tempo-menu")
        tapIfPresent("timeline.toolbar.overflow.followTempo")
        for _ in 0..<3 { app.tapAnchor(Anchors.timelineUndo) }
        XCTAssertTrue(app.waitForAnchor(Anchors.timelineTempo).label.contains("124"), "the undo did not put the demo's tempo back")
    }

    func testMatrix() {
        waitReady()
        // Every state starts with the playhead at the start; the overview strip shows unless the device hid it (T151).
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        if want("demo-stopped") { shot("demo-stopped") }
        if want("overview-strip"), app.anchor(Anchors.timelineOverview).exists { shot("overview-strip") }
        if want("overflow-menu"), tapIfPresent("timeline.toolbar.overflow.button") {
            _ = app.anchor("timeline.toolbar.overflow.overviewStrip").waitForExistence(timeout: 5); shot("overflow-menu"); dismiss()
        }
        if want("strip-hidden"), app.anchor(Anchors.timelineOverview).waitForExistence(timeout: 2) {
            // The overflow's "Overview strip" hides the strip (a per-device preference, T151); shown again afterwards so
            // the states below keep it.
            if overflow("overviewStrip"), waitGone(Anchors.timelineOverview) { shot("strip-hidden") }
            if !app.anchor(Anchors.timelineOverview).exists, overflow("overviewStrip"), !app.anchor(Anchors.timelineOverview).waitForExistence(timeout: 5) {
                print("ScreenshotMatrix: the overview strip did not come back")
            }
        }
        if want("snap-sheet") {
            // Every width opens the snap sheet from the overflow menu's "Snap: <value>" row.
            if overflow("snap"), app.anchor("timeline.snapSheet").waitForExistence(timeout: 5) {
                shot("snap-sheet")
            }
            dismiss()
        }
        // Phones only: from 600 pt of bar width the slider is inline and there is no speaker button.
        if want("master-popup"), tapIfPresent(Anchors.transportMasterButton, timeout: 2) {
            if app.anchor("transport.master.popup").waitForExistence(timeout: 5) { shot("master-popup") }
            dismiss()
        }
        if want("demo-playing") {
            tapIfPresent(Anchors.transportPlay); sleep(6); shot("demo-playing")
            tapIfPresent(Anchors.transportPlay); tapIfPresent(Anchors.transportSkipStart)
        }
        if want("tempo-dialog"), tapIfPresent("timeline.toolbar.tempo") { _ = app.anchor("dialog.tempo").waitForExistence(timeout: 5); shot("tempo-dialog"); tapIfPresent("timeline.tempo.done") }
        if want("metronome-sheet") {
            app.anchor(Anchors.transportMetronome).tap()
            if app.anchor("timeline.metronomeSheet").waitForExistence(timeout: 5) { shot("metronome-sheet") }
            dismiss()
        }
        if want("settings-screen"), tapIfPresent(Anchors.timelineTrackMenuFirst), tapIfPresent(Anchors.timelineTrackSettings) {
            sleep(1); shot(app.anchor("timeline.settings.inline").exists ? "settings-inline" : "settings-screen")
            tapIfPresent(Anchors.timelineSettingsClose); waitReady()
        }
        if want("stop-and-leave"), tapIfPresent(Anchors.transportPlay) {
            sleep(1); tapIfPresent(Anchors.navTuner)
            if app.anchor("dialog.stopAndLeave").waitForExistence(timeout: 5) { shot("stop-and-leave"); tapIfPresent("dialog.stopAndLeave.cancel") }
            sleep(1); tapIfPresent(Anchors.transportPlay); tapIfPresent(Anchors.transportSkipStart)
        }
        if want("clip-selected"), tapIfPresent(Anchors.timelineClipFirst) { shot("clip-selected") }
        if want("split-result") {
            // The seek lands early on the ruler, inside the first clip.
            let ruler = app.anchor(Anchors.timelineRuler)
            if ruler.waitForExistence(timeout: 5) {
                ruler.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.5)).tap()
                if tapIfPresent(Anchors.timelineClipFirst), tapIfPresent(Anchors.timelineSplit) { shot("split-result"); tapIfPresent(Anchors.timelineUndo) }
            }
        }
        if want("zoom-widest") || want("zoom-closest") {
            // The strip zooms by a vertical drag from its centre (x2 per 60 pt, up zooms in), around the window's centre,
            // and a double tap fits the whole project. From the fit the closest level is at most 8 doublings (480 pt)
            // up; a second drag follows when the first left the window wider than its 24 pt minimum.
            tapIfPresent(Anchors.transportSkipStart, timeout: 2)
            let window = app.anchor(Anchors.timelineOverviewWindow)
            let strip = app.anchor(Anchors.timelineOverview)
            if want("zoom-closest"), window.waitForExistence(timeout: 2), strip.exists {
                let up = min(480, strip.frame.midY - 40)
                for _ in 0..<2 where window.frame.width > 24.5 { dragStrip(dy: -up); sleep(1) }
                // The window moves by the finger's distance: far enough left to stop at bar 1.
                dragStrip(dx: -strip.frame.width)
                tapIfPresent(Anchors.transportSkipStart); sleep(1)
                shot("zoom-closest")
            }
            if want("zoom-widest"), strip.exists {
                let centre = app.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0)).withOffset(CGVector(dx: strip.frame.midX, dy: strip.frame.midY))
                centre.doubleTap()
                let deadline = Date().addingTimeInterval(4)
                while window.frame.width < strip.frame.width - 4, Date() < deadline { Thread.sleep(forTimeInterval: 0.1) }
                sleep(1)
                shot("zoom-widest")
            }
        }
        if want("empty-project"), tapIfPresent(Anchors.navProjects) {
            app.waitForAnchor(Anchors.projectsRoot); if tapIfPresent("projects.new") { waitReady(); shot("empty-project") }
        }
        if want("library"), tapIfPresent(Anchors.navProjects) { app.waitForAnchor(Anchors.projectsRoot); sleep(1); shot("library") }
        if want("card-menu"), tapIfPresent(Anchors.navProjects) {
            app.waitForAnchor(Anchors.projectsRoot)
            let button = app.anchor("projects.card.demo.menu.button")
            if !button.waitForExistence(timeout: 2) { app.swipeUp() }
            if button.waitForExistence(timeout: 2) { button.tap(); sleep(1); shot("card-menu"); dismiss() }
            tapIfPresent(Anchors.navProjects); app.waitForAnchor(Anchors.projectsRoot)
        }
        if want("search-results"), tapIfPresent(Anchors.navProjects) {
            app.waitForAnchor(Anchors.projectsRoot)
            if tapIfPresent(Anchors.projectsSearch) { app.typeText("Seed"); sleep(1); shot("search-results"); tapIfPresent("projects.search.clear") }
        }
        if want("search-none"), tapIfPresent(Anchors.projectsSearch) { app.typeText("zzz"); sleep(1); shot("search-none"); tapIfPresent("projects.search.clear") }
        if want("landscape") {
            openDemo()
            XCUIDevice.shared.orientation = .landscapeLeft; sleep(2); shot("landscape")
            XCUIDevice.shared.orientation = .portrait; sleep(2)
        }
    }

    // MARK: Feature 010 (recording) states

    private let newTrack = RecordingJourney.demoTrackCount

    /// Demo project open with a track added and armed (the track from an earlier state is reused after a relaunch).
    @discardableResult
    private func armNewTrack() -> Bool {
        if !app.anchor(Anchors.trackArm(newTrack)).exists { addAudioTrack() }
        // The added track sits below the four demo tracks: scroll the lanes until it is in the tree and on screen.
        for _ in 0..<3 where !app.anchor(Anchors.trackArm(newTrack)).isHittable { app.anchor(Anchors.timelineLaneFirst).swipeUp(); sleep(1) }
        guard tapIfPresent(Anchors.trackArm(newTrack)) else { return false }
        PerfJourneyTestCase.answerMicrophoneAlertIfShown(timeout: 1)
        return app.anchor(Anchors.trackMeter(newTrack)).waitForExistence(timeout: 5)
    }

    private func pressRecord(_ index: Int) {
        let bar = app.anchor(Anchors.transportRecord)
        if bar.exists { bar.tap() } else { tapIfPresent(Anchors.trackRecord(index)) }
    }

    private func waitReadout(_ format: String, timeout: TimeInterval = 8) -> Bool {
        let readout = app.anchor(Anchors.transportReadout)
        return XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: format), object: readout)], timeout: timeout) == .completed
    }

    /// Stops a running take (Record again) and waits for the growing clip to go.
    private func stopTake(_ index: Int) {
        pressRecord(index)
        _ = waitGone(Anchors.timelineClipTake, timeout: 10)
    }

    func testRecordingStates() {
        let wanted = ["armedRest", "armedLoud", "armedClipped", "countIn", "recording", "takeDone", "takeOverClips", "monitorOn",
                      "monitorSuspended", "micDenied", "stopRecordingDialog", "sheetCountIn", "barRecord432", "largestFont"]
        guard wanted.contains(where: want) else { return }
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        if want("micDenied") && states == ["micDenied"] {
            // Run with the microphone revoked (simctl privacy): arming shows the denied snackbar; a system alert is declined.
            if !app.anchor(Anchors.trackArm(newTrack)).exists { addAudioTrack() }
            for _ in 0..<3 where !app.anchor(Anchors.trackArm(newTrack)).isHittable { app.anchor(Anchors.timelineLaneFirst).swipeUp(); sleep(1) }
            if tapIfPresent(Anchors.trackArm(newTrack)) {
                let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
                let deny = springboard.alerts.buttons["Don\u{2019}t Allow"].exists ? springboard.alerts.buttons["Don\u{2019}t Allow"] : springboard.alerts.buttons["Don't Allow"]
                if deny.waitForExistence(timeout: 2) { deny.tap() }
                let snack = app.anchor(Anchors.snackbarMicrophoneSettings)
                let text = app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Microphone access'")).firstMatch
                if snack.waitForExistence(timeout: 10) || text.exists { shot("micDenied") }
                else { print("ScreenshotMatrix: micDenied: no snackbar"); shot("micDenied-nosnackbar") }
            }
            return
        }
        let armed = armNewTrack()
        if !armed { print("ScreenshotMatrix: the track could not be armed") }
        // The simulator's input is the Mac's microphone: the three armed captures show whatever level the room gives.
        for state in ["armedRest", "armedLoud", "armedClipped"] where want(state) && armed { shot(state) }
        if want("barRecord432") {
            if app.anchor(Anchors.transportRecord).exists { shot("barRecord432") } else { print("ScreenshotMatrix: no transport.record in this width") }
        }
        if want("monitorOn") || want("monitorSuspended") {
            let monitor = app.anchor(Anchors.timelineMonitor).exists ? Anchors.timelineMonitor : Anchors.timelineOverflowMonitor
            let tapped = monitor == Anchors.timelineMonitor ? tapIfPresent(monitor, timeout: 2) : overflow("monitor")
            if tapped {
                sleep(1)
                if want("monitorOn") { shot("monitorOn") }
                if want("monitorSuspended") { shot("monitorSuspended") }
                // Toggle off again when it stayed on.
                if monitor == Anchors.timelineMonitor { tapIfPresent(monitor, timeout: 1) }
            }
            dismiss()
            armNewTrack()
        }
        if want("sheetCountIn") {
            app.anchor(Anchors.transportMetronome).tap()
            if app.anchor("timeline.metronomeSheet").waitForExistence(timeout: 5), app.anchor(Anchors.metronomeCountIn).waitForExistence(timeout: 3) {
                shot("sheetCountIn")
            } else if app.anchor("timeline.metronomeSheet").exists { print("ScreenshotMatrix: no count-in row"); shot("sheetCountIn-norow") }
            dismiss()
            armNewTrack()
        }
        if want("countIn") || want("recording") || want("takeDone") || want("stopRecordingDialog") {
            pressRecord(newTrack)
            if want("countIn"), waitReadout("label BEGINSWITH 'Count-in'", timeout: 5) { shot("countIn") }
            if app.anchor(Anchors.timelineClipTake).waitForExistence(timeout: 10) {
                sleep(3)
                if want("recording") { shot("recording") }
                if want("stopRecordingDialog") {
                    tapIfPresent(Anchors.navTuner)
                    if app.anchor("dialog.stopRecording").waitForExistence(timeout: 5) { shot("stopRecordingDialog"); tapIfPresent("dialog.stopRecording.cancel") }
                    sleep(1)
                }
                pressRecord(newTrack)
                _ = waitGone(Anchors.timelineClipTake, timeout: 10)
                _ = app.anchor(Anchors.trackClip(newTrack)).waitForExistence(timeout: 10)
                if want("takeDone") { shot("takeDone") }
            } else { print("ScreenshotMatrix: the growing take never appeared") }
        }
        if want("takeOverClips") {
            tapIfPresent(Anchors.transportSkipStart, timeout: 2)
            // Disarm the new track, arm the drums, move to about bar 3 and take a few seconds.
            tapIfPresent(Anchors.trackArm(newTrack), timeout: 2)
            for _ in 0..<6 where !app.anchor(Anchors.timelineTrackArmFirst).exists || !app.anchor(Anchors.timelineTrackArmFirst).isHittable { app.swipeDown(); sleep(1) }
            if tapIfPresent(Anchors.timelineTrackArmFirst) {
                let ruler = app.anchor(Anchors.timelineRuler)
                if ruler.waitForExistence(timeout: 5) { ruler.coordinate(withNormalizedOffset: CGVector(dx: 0.35, dy: 0.5)).tap() }
                pressRecord(0)
                if app.anchor(Anchors.timelineClipTake).waitForExistence(timeout: 10) {
                    sleep(4); stopTake(0); sleep(1); shot("takeOverClips")
                } else { print("ScreenshotMatrix: no take over clips") }
            }
        }
    }

    /// The armed compact row at the largest accessibility text size (launch argument; the app reads the content size category).
    func testLargestFont() {
        guard want("largestFont") else { return }
        app.terminate()
        app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch(); app.waitForAnchor(Anchors.startRoot)
        openDemo()
        if armNewTrack() { shot("largestFont") } else { print("ScreenshotMatrix: largestFont: could not arm"); shot("largestFont-unarmed") }
    }

    // MARK: Feature 012 (mixer) states

    /// Opens the mixer sheet from the toolbar's Mixer button or, on a compact toolbar, the overflow row; false when neither is there.
    @discardableResult
    private func openMixer() -> Bool {
        if app.anchor(Anchors.mixerSheet).exists { return true }
        let opened = app.anchor(Anchors.timelineMixer).exists ? tapIfPresent(Anchors.timelineMixer) : overflow("mixer")
        return opened && app.anchor(Anchors.mixerSheet).waitForExistence(timeout: 5)
    }

    /// The mixer states of spec FR-034 (quickstart §9): the sheet at its half and full heights, in landscape, the summed
    /// output clipped with the master's latch lit, an armed strip's input meter, the track settings' pan row.
    func testMixerStates() {
        let wanted = ["mixer-half", "mixer-full", "mixer-landscape", "mixer-clipped", "mixer-armed", "track-settings-pan"]
        guard wanted.contains(where: want) else { return }
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        if want("mixer-half") || want("mixer-full") || want("mixer-clipped") {
            if openMixer() {
                sleep(1)
                if want("mixer-half") { shot("mixer-half") }
                if want("mixer-full") || want("mixer-clipped") {
                    app.anchor(Anchors.mixerHandle).swipeUp(); sleep(1)
                    if want("mixer-full") { shot("mixer-full") }
                }
                if want("mixer-clipped") {
                    // Every visible strip's fader to the top (+6 dB) and the master to 100 %, then a few seconds of the
                    // demo: the summed output clips and the master's latch lights. The five gain edits are undone after.
                    var edits = 0
                    for index in 0..<4 where app.anchor(Anchors.mixerFader(index)).exists { app.anchor(Anchors.mixerFader(index)).swipeUp(); edits += 1 }
                    let master = app.anchor(Anchors.mixerMasterFader)
                    if master.exists { master.swipeUp(); edits += 1 }
                    tapIfPresent(Anchors.transportPlay); sleep(6)
                    shot("mixer-clipped")
                    tapIfPresent(Anchors.transportPlay); tapIfPresent(Anchors.transportSkipStart)
                    for _ in 0..<edits { tapIfPresent(Anchors.timelineUndo, timeout: 1) }
                }
                dismiss()
            } else { print("ScreenshotMatrix: the mixer did not open") }
        }
        if want("mixer-armed") {
            if armNewTrack(), openMixer() {
                // The new track's strip is the fifth: scroll the row to its end.
                sleep(1); app.anchor(Anchors.mixerStrips).swipeLeft(); sleep(1)
                shot("mixer-armed")
            } else { print("ScreenshotMatrix: mixer-armed: could not arm or open") }
            dismiss()
        }
        if want("track-settings-pan"), tapIfPresent(Anchors.timelineTrackMenuFirst), tapIfPresent(Anchors.timelineTrackSettings) {
            if !app.anchor(Anchors.trackSettingsPan).waitForExistence(timeout: 3) { app.swipeUp() }
            sleep(1); shot(app.anchor("timeline.settings.inline").exists ? "track-settings-pan-inline" : "track-settings-pan")
            tapIfPresent(Anchors.timelineSettingsClose); waitReady()
        }
        if want("mixer-landscape") {
            XCUIDevice.shared.orientation = .landscapeLeft; sleep(2)
            // Compose keeps the portrait accessibility frames after a rotation (the toolbar's hit point lands above the
            // screen), so the app is relaunched in landscape before the tap; it reopens the same project.
            dismiss()
            if openMixer() { sleep(1); shot("mixer-landscape") } else { print("ScreenshotMatrix: the mixer did not open in landscape") }
            XCUIDevice.shared.orientation = .portrait; sleep(2)
            dismiss()
        }
    }

    /// The half sheet at the largest accessibility text size (launch argument; the app reads the content size category).
    func testMixerLargestFont() {
        guard want("mixer-largestFont") else { return }
        app.terminate()
        app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch(); app.waitForAnchor(Anchors.startRoot)
        openDemo()
        if openMixer() { sleep(1); shot("mixer-largestFont") } else { print("ScreenshotMatrix: mixer-largestFont: the mixer did not open") }
    }

    // MARK: Feature 013 (effects) states

    /// The first track's menu → "Effects": the track's settings at their rack, a screen or (expanded windows) the inline row.
    @discardableResult
    private func openTrackEffects() -> Bool {
        guard tapIfPresent(Anchors.timelineTrackMenuFirst), tapIfPresent(Anchors.timelineTrackEffects) else { return false }
        let shown = app.anchor(Anchors.effectsSection).waitForExistence(timeout: 5)
        sleep(1)
        return shown
    }

    /// One drag along the left page margin, where no knob, handle or slider takes it: up to show what lies below, down
    /// to show what lies above. A rack scrolls with its host (the settings screen, the master's screen, the track list).
    private func scrollRack(up: Bool) {
        let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: up ? 0.65 : 0.35))
        let to = app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: up ? 0.35 : 0.65))
        from.press(forDuration: 0.05, thenDragTo: to, withVelocity: .slow, thenHoldForDuration: 0.2)
    }

    /// Scrolls the rack's host until the element tagged [tag] can be tapped; false when it never shows.
    private func bringIntoView(_ tag: String) -> Bool {
        let element = app.anchor(tag)
        guard element.waitForExistence(timeout: 5) else { print("ScreenshotMatrix: no \(tag)"); return false }
        for _ in 0..<5 where !element.isHittable { scrollRack(up: true) }
        for _ in 0..<10 where !element.isHittable { scrollRack(up: false) }
        return element.isHittable
    }

    /// "Add effect" → [type], then the new card's plot at [place] (the host brings the card into view once it has grown).
    @discardableResult
    private func addEffect(_ type: String, place: Int) -> Bool {
        guard bringIntoView(Anchors.effectsAdd), tapIfPresent(Anchors.effectsAdd), tapIfPresent(Anchors.effectsPicker(type)) else { return false }
        let shown = app.anchor(Anchors.effectsPlot(place)).waitForExistence(timeout: 5)
        sleep(1)
        return shown
    }

    /// Removes every effect of the rack on show through each card's menu, so the demo is left as it was: the captures
    /// relaunch the app, which empties the undo history.
    private func removeAllEffects() {
        for _ in 0..<8 where app.anchor(Anchors.effectsCardMenu(0)).waitForExistence(timeout: 2) {
            guard bringIntoView(Anchors.effectsCardMenu(0)), tapIfPresent(Anchors.effectsCardMenu(0)),
                  tapIfPresent(Anchors.effectsCardMenuEntry(0, "remove")) else { return }
            sleep(1)
        }
    }

    /// Back from a track's rack: the settings screen's back button or the inline row's collapse control.
    private func closeTrackEffects() {
        if bringIntoView(Anchors.timelineSettingsClose) { tapIfPresent(Anchors.timelineSettingsClose) }
        waitReady()
    }

    /// The effects states of spec FR-070 (feature 013, quickstart §12): the picker, each of the five effects' open card,
    /// the rack of five, the inline row on an expanded window, the master strip's "FX" button, the master's screen and
    /// a rack in landscape. Every effect the captures add is removed again.
    func testEffectsStates() {
        let cards = [("distortion", "effects-distortion"), ("eq", "effects-eq"), ("compressor", "effects-compressor"),
                     ("reverb", "effects-reverb"), ("delay", "effects-delay")]
        let wanted = cards.map { $0.1 } + ["effects-rack", "effects-picker", "effects-inline", "mixer-fx", "effects-master", "effects-landscape"]
        guard wanted.contains(where: want) else { return }
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        guard openTrackEffects() else { print("ScreenshotMatrix: the track's effects did not open"); return }
        if want("effects-picker"), bringIntoView(Anchors.effectsAdd), tapIfPresent(Anchors.effectsAdd) {
            if app.anchor(Anchors.effectsPicker("distortion")).waitForExistence(timeout: 5) { sleep(1); shot("effects-picker") }
        }
        for (place, card) in cards.enumerated() {
            // The open picker (the state above) is closed by choosing its first row; every other card opens it itself.
            let added: Bool
            if app.anchor(Anchors.effectsPicker(card.0)).exists {
                added = tapIfPresent(Anchors.effectsPicker(card.0)) && app.anchor(Anchors.effectsPlot(place)).waitForExistence(timeout: 5)
                sleep(1)
            } else {
                added = addEffect(card.0, place: place)
            }
            if !added { print("ScreenshotMatrix: no \(card.0) card") }
            if added, want(card.1) { shot(card.1) }
        }
        if want("effects-rack") || want("effects-inline") {
            // From the section's header down: five cards, one open on a compact window, all five on a wide one.
            _ = bringIntoView(Anchors.effectsRackOn)
            sleep(1)
            if want("effects-rack") { shot("effects-rack") }
            if want("effects-inline") {
                if app.anchor(Anchors.trackSettingsInline).exists { shot("effects-inline") } else { print("ScreenshotMatrix: effects-inline: this window shows the settings as a screen") }
            }
        }
        closeTrackEffects()
        if want("mixer-fx") || want("effects-master") {
            if openMixer() {
                // The "FX" button stands in the toggles' row: a half sheet that does not show it is raised.
                if !app.anchor(Anchors.mixerMasterFx).waitForExistence(timeout: 2) { app.anchor(Anchors.mixerHandle).swipeUp(); sleep(1) }
                if want("mixer-fx"), app.anchor(Anchors.mixerMasterFx).exists { shot("mixer-fx") }
                if want("effects-master"), tapIfPresent(Anchors.mixerMasterFx), app.anchor(Anchors.masterEffectsRoot).waitForExistence(timeout: 5) {
                    if addEffect("compressor", place: 0) { shot("effects-master") } else { shot("effects-master-empty") }
                    removeAllEffects()
                    tapIfPresent(Anchors.masterEffectsClose)
                }
            } else { print("ScreenshotMatrix: the mixer did not open") }
            dismiss()
        }
        if want("effects-landscape") {
            XCUIDevice.shared.orientation = .landscapeLeft; sleep(2)
            // Compose keeps the portrait accessibility frames after a rotation, so the app is relaunched in landscape.
            dismiss()
            if openTrackEffects() {
                // A short window shows one card open with its plot beside its knobs: the first card, opened if none is.
                if !app.anchor(Anchors.effectsPlot(0)).waitForExistence(timeout: 2), bringIntoView(Anchors.effectsCardHeader(0)) {
                    tapIfPresent(Anchors.effectsCardHeader(0)); sleep(1)
                }
                shot("effects-landscape")
            } else { print("ScreenshotMatrix: the track's effects did not open in landscape") }
            XCUIDevice.shared.orientation = .portrait; sleep(2)
            dismiss()
        }
        // The demo as it was: the first track's rack emptied again.
        if openTrackEffects() { removeAllEffects(); closeTrackEffects() }
    }

    /// A rack with an open card at the largest accessibility text size (launch argument; the app reads the content size category).
    func testEffectsLargestFont() {
        guard want("effects-largest-font") else { return }
        app.terminate()
        app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch(); app.waitForAnchor(Anchors.startRoot)
        openDemo()
        guard openTrackEffects() else { print("ScreenshotMatrix: effects-largest-font: the track's effects did not open"); return }
        if addEffect("eq", place: 0) { shot("effects-largest-font") } else { print("ScreenshotMatrix: effects-largest-font: no card"); shot("effects-largest-font-nocard") }
        removeAllEffects()
        closeTrackEffects()
    }

    /// The pictures of the playing sound (spec FR-073 to FR-075; feature 013, T179): the equaliser's spectrum behind its
    /// curve, the level coming into the compressor along its input axis, and the part of the distortion's curve the
    /// wave reaches, each on the demo's first track about three seconds into playback. One card at a time, alone in
    /// the rack; the equaliser's third node is raised first, so that the curve, its area and the band's readout are
    /// seen over the spectrum. Playback is stopped and every effect removed again.
    func testEffectsPlayingStates() {
        let cards = [("eq", "effects-eq-playing"), ("compressor", "effects-compressor-playing"), ("distortion", "effects-distortion-playing")]
        guard cards.map({ $0.1 }).contains(where: want) else { return }
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        guard openTrackEffects() else { print("ScreenshotMatrix: the track's effects did not open"); return }
        // Each card stands alone at the rack's first place: a rack that an earlier run left effects in is emptied first.
        removeAllEffects()
        for card in cards where want(card.1) {
            guard addEffect(card.0, place: 0) else { print("ScreenshotMatrix: no \(card.0) card"); removeAllEffects(); continue }
            if card.0 == "eq" {
                let node = app.anchor(Anchors.effectsHandle(0, "band3"))
                if node.waitForExistence(timeout: 2) {
                    let centre = node.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
                    centre.press(forDuration: 0.1, thenDragTo: centre.withOffset(CGVector(dx: 0, dy: -36)), withVelocity: .slow, thenHoldForDuration: 0.1)
                    sleep(1)
                } else { print("ScreenshotMatrix: \(card.1): no third node to raise") }
            }
            if tapIfPresent(Anchors.transportPlay) {
                sleep(2); shot(card.1)
                tapIfPresent(Anchors.transportPlay); tapIfPresent(Anchors.transportSkipStart)
            } else { print("ScreenshotMatrix: \(card.1): no transport to play with") }
            removeAllEffects()
        }
        closeTrackEffects()
    }

    // MARK: Feature 014 (Pads) states

    /// Feature 014's set (contracts/pads-ui.md §11, spec FR-072), asked for as `TEMBRA_STATES=pads` or by name;
    /// `padsLargestFont` is `testPadsLargestFont`'s.
    private static let padsStates = ["padsEmpty", "padsFocus", "padsFocusLandscape", "padsFocusLevel", "padsGrid", "padsFocusTablet",
                                     "padsTwoBars", "padsKitPicker", "padsBeats", "padsThreeFour", "padsSevenEight",
                                     "timelineDrumCompact", "timelineDrumExpanded"]

    private func wantPads(_ state: String) -> Bool { want(state) || states?.contains("pads") == true }

    /// A phone's window: its shorter side under 600 points.
    private var isPhone: Bool { min(app.frame.width, app.frame.height) < 600 }

    /// The control `tag`: in Pads' controls row where the window has the room for it, or in the sheet its overflow entry
    /// opens, which a tap on its scrim, above the sheet's title, closes after `use` (the pads journey's `withControl`).
    private func withPadsControl(_ id: String, _ tag: String, _ use: () -> Void) {
        if app.anchor("pads.control.\(id)").exists { use(); return }
        guard tapIfPresent(Anchors.padsOverflow), tapIfPresent("pads.overflow.\(id)"), app.anchor(tag).waitForExistence(timeout: 3) else {
            print("ScreenshotMatrix: no \(id) control"); return
        }
        use()
        let title = app.anchor("pads.overflowSheet.title")
        if title.exists {
            app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: title.frame.midX, dy: max(title.frame.minY / 2, 80))).tap()
            _ = waitGone("pads.overflowSheet")
        }
    }

    /// The project's time signature through the transport's metronome button and the sheet's signature menu (an
    /// undoable project edit); the sheet is left with a relaunch, which reopens the same project on the Timeline.
    private func projectSignature(_ id: String) {
        guard tapIfPresent(Anchors.transportMetronome), tapIfPresent("timeline.metronomeSheet.signature"),
              tapIfPresent("timeline.metronomeSheet.signature.\(id)") else { print("ScreenshotMatrix: the signature \(id) was not set"); return }
        dismiss()
    }

    /// Swipes the Timeline's track list up through its middle (a lane takes horizontal drags only; the strip, whose
    /// vertical drag zooms, is not touched) until `tag` lies on screen above the overview strip; false when it never does.
    @discardableResult
    private func revealInTrackList(_ tag: String) -> Bool {
        for _ in 0..<3 where !onScreenInTrackList(tag) { app.anchor("timeline.tracks").swipeUp(); sleep(1) }
        return onScreenInTrackList(tag)
    }

    /// Whether `tag` lies whole in the track list's part of the screen, above the overview strip that covers its end.
    private func onScreenInTrackList(_ tag: String) -> Bool {
        let tracks = app.anchor("timeline.tracks"), element = app.anchor(tag), strip = app.anchor(Anchors.timelineOverview)
        guard tracks.exists, element.exists else { return false }
        let bottom = strip.exists ? min(strip.frame.minY, tracks.frame.maxY) : tracks.frame.maxY
        return element.frame.minY >= tracks.frame.minY && element.frame.maxY <= bottom
    }

    /// Every drum track of the open project removed through its header's menu and the dialog's confirmation, so the
    /// demo is left as it was (a relaunch empties the undo history). The list is swiped to its end first, where a drum
    /// track is added.
    private func removeDrumTracks() {
        for _ in 0..<4 {
            for _ in 0..<3 where app.anchor("timeline.tracks").exists { app.anchor("timeline.tracks").swipeUp(); sleep(1) }
            guard let index = (0..<12).first(where: { onScreenInTrackList(Anchors.timelinePadsButton($0)) }) else { return }
            guard tapIfPresent("timeline.track.menu.\(index)"), tapIfPresent("timeline.track.menu.delete", timeout: 3),
                  tapIfPresent("dialog.deleteTrack.confirm", timeout: 3) else { print("ScreenshotMatrix: the drum track \(index) was not removed"); return }
            _ = waitGone("dialog.deleteTrack.confirm")
        }
    }

    /// Pads from the Timeline, with the demo's drum track on show; false when its steps never show.
    private func openPads() -> Bool {
        tapIfPresent(Anchors.navPads) && app.anchor(Anchors.padsSteps).waitForExistence(timeout: 5)
    }

    /// The Pads states of spec FR-072 (feature 014, T146), in an order that never shortens a pattern: Pads without a
    /// drum track, a drum track added; Beats with its menu open and its first beat chosen, which fills the pattern the
    /// later pictures show; the form the window shows (`padsFocus` on a phone, `padsFocusTablet` on a tablet held
    /// upright, `padsGrid` where the grid form shows, a tablet turned sideways for it) and, on a phone, Level; the kit
    /// picker; the project at 3/4 and 7/8, then 4/4 again; "2 bars" with its chips; a phone sideways; the Timeline with
    /// the pattern clip selected and its handle on show, at compact or expanded width. The drum track is removed again
    /// and the signature put back.
    func testPadsStates() {
        guard Self.padsStates.contains(where: wantPads) else { return }
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        removeDrumTracks()
        guard tapIfPresent(Anchors.navPads), app.anchor(Anchors.padsAddDrumTrack).waitForExistence(timeout: 5) else {
            print("ScreenshotMatrix: Pads did not show its empty state"); return
        }
        sleep(1)
        if wantPads("padsEmpty") { shot("padsEmpty") }
        guard tapIfPresent(Anchors.padsAddDrumTrack), app.anchor(Anchors.padsSteps).waitForExistence(timeout: 5) else {
            print("ScreenshotMatrix: no drum track was added"); return
        }
        withPadsControl("beats", Anchors.padsBeats) {
            guard tapIfPresent(Anchors.padsBeats), app.anchor(Anchors.padsBeat(0)).waitForExistence(timeout: 3) else { return }
            sleep(1)
            if wantPads("padsBeats") { shot("padsBeats") }
            tapIfPresent(Anchors.padsBeat(0))
            sleep(1)
        }
        let grid = app.anchor("pads.form.grid").exists
        let form = grid ? "padsGrid" : isPhone ? "padsFocus" : "padsFocusTablet"
        if wantPads(form) { shot(form) }
        // A tablet held upright shows the focus form; held sideways, the 13-inch one shows the grid. Relaunched in
        // landscape for the same reason as padsFocusLandscape below.
        if !grid, !isPhone, wantPads("padsGrid") {
            XCUIDevice.shared.orientation = .landscapeLeft; sleep(2)
            dismiss()
            if openPads(), app.anchor("pads.form.grid").waitForExistence(timeout: 3) { sleep(1); shot("padsGrid") }
            else { print("ScreenshotMatrix: padsGrid: no grid form in this window held sideways") }
            XCUIDevice.shared.orientation = .portrait; sleep(2)
            dismiss()
            guard openPads() else { print("ScreenshotMatrix: Pads did not show again"); return }
        }
        if !grid, isPhone, wantPads("padsFocusLevel"), tapIfPresent(Anchors.padsModeLevel) {
            sleep(1); shot("padsFocusLevel"); tapIfPresent(Anchors.padsModeSteps)
        }
        if wantPads("padsKitPicker"), tapIfPresent(Anchors.padsKit), app.anchor(Anchors.padsKitEntry("studio")).waitForExistence(timeout: 3) {
            sleep(1); shot("padsKitPicker")
            dismiss()
            guard openPads() else { print("ScreenshotMatrix: Pads did not show again"); return }
        }
        if wantPads("padsThreeFour") || wantPads("padsSevenEight") {
            for (id, state) in [("3-4", "padsThreeFour"), ("7-8", "padsSevenEight")] {
                projectSignature(id)
                if openPads(), wantPads(state) { shot(state) }
            }
            projectSignature("4-4")
            guard openPads() else { print("ScreenshotMatrix: Pads did not show again"); return }
        }
        withPadsControl("length", Anchors.padsLength) {
            guard tapIfPresent(Anchors.padsLength), tapIfPresent(Anchors.padsLengthEntry(2), timeout: 3) else { return }
            sleep(1)
        }
        if wantPads("padsTwoBars"), app.anchor(Anchors.padsBar(1)).waitForExistence(timeout: 3) { shot("padsTwoBars") }
        if isPhone, wantPads("padsFocusLandscape") {
            XCUIDevice.shared.orientation = .landscapeLeft; sleep(2)
            // Compose keeps the portrait accessibility frames after a rotation, so the app is relaunched in landscape.
            dismiss()
            if openPads() { shot("padsFocusLandscape") } else { print("ScreenshotMatrix: padsFocusLandscape: Pads did not show") }
            XCUIDevice.shared.orientation = .portrait; sleep(2)
            dismiss()
        }
        if wantPads("timelineDrumCompact") || wantPads("timelineDrumExpanded") {
            if !app.anchor(Anchors.timelineRoot).exists { tapIfPresent(Anchors.navTimeline); waitReady() }
            let clip = app.anchor(Anchors.timelinePatternClipFirst)
            if revealInTrackList(Anchors.timelinePatternClipFirst) {
                app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: clip.frame.midX, dy: clip.frame.midY)).tap()
                let width = app.frame.width
                let state = width < 600 ? "timelineDrumCompact" : width >= 840 ? "timelineDrumExpanded" : nil
                if let state, app.anchor(Anchors.timelinePatternHandle).waitForExistence(timeout: 3) { shot(state) }
                else { print("ScreenshotMatrix: no Timeline drum state for this window (\(Int(width)) pt wide, or no handle)") }
            } else { print("ScreenshotMatrix: the pattern clip did not come on screen") }
        }
        // The demo as it was.
        dismiss()
        removeDrumTracks()
    }

    /// The focus form (the grid on a wide window) at the largest accessibility text size (launch argument): a drum track
    /// of its own with the first beat, removed again.
    func testPadsLargestFont() {
        guard wantPads("padsLargestFont") else { return }
        app.terminate()
        app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch(); app.waitForAnchor(Anchors.startRoot)
        openDemo()
        removeDrumTracks()
        if tapIfPresent(Anchors.navPads), tapIfPresent(Anchors.padsAddDrumTrack), app.anchor(Anchors.padsSteps).waitForExistence(timeout: 5) {
            withPadsControl("beats", Anchors.padsBeats) {
                if tapIfPresent(Anchors.padsBeats) { tapIfPresent(Anchors.padsBeat(0), timeout: 3); sleep(1) }
            }
            shot("padsLargestFont")
        } else { print("ScreenshotMatrix: padsLargestFont: no drum track was added") }
        dismiss()
        removeDrumTracks()
    }

    // --- Feature 015: the walk of quickstart §5 and §6 (T061, T074) -----------------------------------------------------

    /// What the lane of row [row] says of itself ("Drums, Volume automation, 2 points, on"); empty when it is not on show.
    private func laneWords(_ row: Int) -> String {
        let lane = app.anchor(Anchors.automationLane(row))
        guard lane.exists else { return "" }
        return [lane.label, lane.value as? String ?? ""].filter { !$0.isEmpty }.joined(separator: " | ")
    }

    private func walked(_ step: String, _ what: String) { print("AutomationWalk: \(step): \(what)") }

    /// The fader's throw, 0 at the foot and 1 at the top, for a level as the app writes it ("+6.0dB", "−12.0dB", "−∞"):
    /// feature 012's taper, linear in decibels between its knots, which a volume lane's height follows.
    private func throwOf(level: String) -> CGFloat {
        let figure = level.replacingOccurrences(of: "−", with: "-").replacingOccurrences(of: "dB", with: "").trimmingCharacters(in: .whitespaces)
        guard let db = Double(figure) else { return 0 }
        let places: [Double] = [1.0, 0.7, 0.5, 0.2, 0.02]
        let levels: [Double] = [6, 0, -12, -40, -60]
        if db >= levels[0] { return 1 }
        for knot in 1..<levels.count where db >= levels[knot] {
            return CGFloat(places[knot] + (db - levels[knot]) / (levels[knot - 1] - levels[knot]) * (places[knot - 1] - places[knot]))
        }
        return CGFloat(places[places.count - 1])
    }

    /// Copies the newest of the files [candidates] names in the app's containers into the capture directory as
    /// `<prefix>-<name>`. A simulator's test runner shares the Mac's file system with the app, whose container lies
    /// beside the runner's own; on a device there is no such way and nothing is copied.
    private func keep(_ name: String, _ candidates: (URL) -> [URL]) {
        let files = FileManager.default
        let containers = URL(fileURLWithPath: NSHomeDirectory()).deletingLastPathComponent()
        var newest: URL?
        var saved = Date.distantPast
        for container in (try? files.contentsOfDirectory(at: containers, includingPropertiesForKeys: nil)) ?? [] {
            for file in candidates(container.appendingPathComponent("Documents")) {
                guard let date = (try? files.attributesOfItem(atPath: file.path))?[.modificationDate] as? Date, date > saved else { continue }
                newest = file
                saved = date
            }
        }
        guard let found = newest else { print("AutomationWalk: no file for \(name) beside the runner's container"); return }
        let copy = dir.appendingPathComponent("\(prefix)-\(name)")
        try? files.removeItem(at: copy)
        do { try files.copyItem(at: found, to: copy) } catch { print("AutomationWalk: \(name) was not copied: \(error)") }
    }

    /// The project file the app saved last.
    private func keepProjectFile(_ name: String) {
        keep(name) { documents in
            let projects = documents.appendingPathComponent("projects")
            return ((try? FileManager.default.contentsOfDirectory(at: projects, includingPropertiesForKeys: nil)) ?? []).map { $0.appendingPathComponent("project.json") }
        }
    }

    /// The engine's audio-health counters as they stand now, where the build has the measurement builds' developer
    /// control (`devtools.writeHealth`): two of these around a pass tell how the audio callback ran during it.
    private func keepEngineHealth(_ name: String) {
        let write = app.anchor(Anchors.devtoolsWriteHealth)
        guard write.exists else { return }
        write.tap(); usleep(400_000)
        keep(name) { [$0.appendingPathComponent("engine-health.json")] }
    }

    /// Every edit of the walk taken back, so the demo is left as it was (spec FR-064): the walk never leaves the
    /// project, so its edits are all in the history.
    private func undoAll() {
        let undo = app.anchor(Anchors.timelineUndo)
        guard undo.waitForExistence(timeout: 5) else { return }
        for _ in 0..<60 where undo.isEnabled { undo.tap(); usleep(300_000) }
    }

    /// Quickstart §5 and §6 on the demo project of a simulator, the app whole with its engine: a capture after each
    /// step and the lane's own words printed for the notes (`AutomationWalk: <step>: <words>`). Not a state of the
    /// matrix: it runs only when `TEMBRA_STATES` names `automationWalk`. The states of FR-063 are T140's.
    func testAutomationWalk() {
        guard states?.contains("automationWalk") == true else { return }
        #if !targetEnvironment(simulator)
        // The walk plays the project: on a phone that sounds and lights the room, and the owner's rule for a run on a
        // device is the lowest brightness and no sound. A simulator has neither a brightness nor volume buttons.
        UIScreen.main.brightness = 0
        for _ in 0..<16 { XCUIDevice.shared.press(.volumeDown) }
        #endif
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)

        // §5.1 The lane, from the track's menu.
        guard tapIfPresent(Anchors.timelineTrackMenuFirst), tapIfPresent(Anchors.timelineTrackMenuAutomation) else { walked("5.1", "no Automation entry in the track's menu"); return }
        let lane = app.anchor(Anchors.automationLane(0))
        guard lane.waitForExistence(timeout: 5) else { walked("5.1", "no lane"); return }
        sleep(1); walked("5.1", laneWords(0)); shot("walk-5-1-lane")

        // §5.2 Two taps on the line, which stands at the fader's level as the setting button reads it ("Volume, +6.0dB,
        // choose a setting"); the travel lies 12 pt inside the lane's top and foot.
        let frame = lane.frame
        let level = app.anchor(Anchors.automationSetting(0)).label.components(separatedBy: ", ").dropFirst().first ?? ""
        let lineY = frame.minY + 12 + (frame.height - 24) * (1 - throwOf(level: level))
        let first = app.screenPoint(frame.minX + frame.width * 0.15, lineY)
        let second = app.screenPoint(frame.minX + frame.width * 0.35, lineY)
        first.tap(); sleep(1); second.tap(); sleep(1)
        walked("5.2", laneWords(0)); shot("walk-5-2-two-points")

        // §5.3 The first point, selected with a tap and dragged to the bottom.
        first.tap(); sleep(1)
        first.press(forDuration: 0.15, thenDragTo: app.screenPoint(frame.minX + frame.width * 0.15, frame.maxY - 2), withVelocity: .slow, thenHoldForDuration: 0.3)
        sleep(1); walked("5.3", laneWords(0)); shot("walk-5-3-dragged")
        // A tap away from the line lets the selection go: while a point is selected the point bar stands in the place
        // of the switch and "Record moves" (Phase 5), which the steps below press. Before the mixer opens, which at
        // half height lies over the lane's foot on a short phone; and on the side of the lane the line is not on.
        let away = throwOf(level: level) < 0.5 ? frame.minY + 6 : frame.maxY - 6
        app.screenPoint(frame.minX + frame.width * 0.9, away).tap(); sleep(1)

        // §5.4 The mixer at half height, playing across the two points; then the fader by hand, and the switch.
        if openMixer() {
            let fader = app.anchor(Anchors.mixerFader(0))
            sleep(1); walked("5.4", "stopped, fader \(fader.value as? String ?? "?")"); shot("walk-5-4-mixer")
            tapIfPresent(Anchors.transportPlay); sleep(8)
            walked("5.4", "playing, fader \(fader.value as? String ?? "?")"); shot("walk-5-4-playing")
            app.pauseIfPlaying(); sleep(1)
            let throwOf = fader.frame
            app.screenPoint(throwOf.midX, throwOf.midY).press(forDuration: 0.1, thenDragTo: app.screenPoint(throwOf.midX, throwOf.midY - 30), withVelocity: .slow, thenHoldForDuration: 0.2)
            sleep(1); walked("5.4", "by hand, \(laneWords(0)), fader \(fader.value as? String ?? "?")"); shot("walk-5-4-by-hand")
            tapIfPresent(Anchors.automationSwitch(0)); sleep(1); walked("5.4", "switched on again, \(laneWords(0))")
        } else { walked("5.4", "the mixer did not open") }

        // §6.6 and §6.7 "Record moves" in the lane's header, then one steady sweep of the fader up its throw over two
        // bars of the demo (eight beats at 124 BPM) while the project plays: a line, which is written as a few points.
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        if tapIfPresent(Anchors.automationRecord(0)) {
            sleep(1); shot("walk-6-6-armed")
            tapIfPresent(Anchors.transportPlay); sleep(1)
            let fader = app.anchor(Anchors.mixerFader(0))
            let throwOf = fader.frame
            let from = app.screenPoint(throwOf.midX, throwOf.maxY - 10)
            let twoBars = 8.0 * 60.0 / 124.0
            keepEngineHealth("walk-6-6-health-before.json")
            from.press(forDuration: 0.1, thenDragTo: app.screenPoint(throwOf.midX, throwOf.minY + 10), withVelocity: XCUIGestureVelocity((throwOf.height - 20) / twoBars), thenHoldForDuration: 0.3)
            keepEngineHealth("walk-6-6-health-after.json")
            sleep(2); shot("walk-6-7-released")
            app.pauseIfPlaying()
            let show = app.anchor(Anchors.automationNoticeShow)
            let noticed = show.waitForExistence(timeout: 3)
            walked("6.6", "\(laneWords(0)), notice \(noticed)"); shot("walk-6-6-recorded")
            if noticed { show.tap(); sleep(2); walked("6.6", "after Show, \(laneWords(0))"); shot("walk-6-6-shown") }
        } else { walked("6.6", "no Record moves in the lane's header") }
        // The points the sweep was written as, for the notes: the project file as the app saved it after the pass.
        sleep(3); keepProjectFile("walk-6-6-project.json")

        // §6.1 to §6.3 A Distortion's Tone: the held touch, "Record moves", a turn while playing, the notice and "Show".
        if app.anchor(Anchors.mixerSheet).exists { tapIfPresent(Anchors.timelineMixer); sleep(1) }
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        if openTrackEffects(), addEffect("distortion", place: 0), bringIntoView(Anchors.effectsKnob(0, "tone")) {
            let knob = app.anchor(Anchors.effectsKnob(0, "tone"))
            // Spec FR-008 on the app whole (the simulator's test scene gives a control no moves under an open menu, so
            // `ControlMenuTest` cannot hold it there): a finger that moves after the menu opened closes it, and the
            // knob follows the finger.
            let rest = app.screenPoint(knob.frame.midX, knob.frame.midY)
            let turned = knob.value as? String ?? "?"
            rest.press(forDuration: 0.9, thenDragTo: rest.withOffset(CGVector(dx: 0, dy: -60)), withVelocity: .slow, thenHoldForDuration: 0.3)
            sleep(1)
            let leftOpen = app.anchor(Anchors.automationControlMenuEntry("show")).exists
            walked("6.1", "held, then moved: menu open \(leftOpen), Tone \(turned) -> \(knob.value as? String ?? "?")"); shot("walk-6-1-held-then-moved")
            if leftOpen { app.screenPoint(8, knob.frame.midY).tap(); sleep(1) }
            knob.press(forDuration: 0.9); sleep(1); shot("walk-6-1-menu")
            if tapIfPresent(Anchors.automationControlMenuEntry("record"), timeout: 2) {
                sleep(1); shot("walk-6-1-armed")
                tapIfPresent(Anchors.transportPlay); sleep(1)
                let centre = app.screenPoint(knob.frame.midX, knob.frame.midY)
                centre.press(forDuration: 0.1, thenDragTo: centre.withOffset(CGVector(dx: 0, dy: 70)), withVelocity: XCUIGestureVelocity(20), thenHoldForDuration: 0.3)
                sleep(1)
                app.pauseIfPlaying()
                let show = app.anchor(Anchors.automationNoticeShow)
                let noticed = show.waitForExistence(timeout: 3)
                walked("6.3", "Tone \(knob.value as? String ?? "?"), notice \(noticed)"); shot("walk-6-3-recorded")
                if noticed { show.tap(); waitReady(); sleep(2); walked("6.3", "after Show, \(laneWords(0))"); shot("walk-6-3-shown") }
            } else { walked("6.1", "the held touch opened no menu with Record moves") }
        } else { walked("6.1", "no Distortion with a Tone knob on show") }

        // The demo as it was: back on the Timeline, every edit undone.
        if !app.anchor(Anchors.timelineUndo).exists { closeTrackEffects() }
        undoAll()
        sleep(1); walked("end", "undone, lane \(laneWords(0).isEmpty ? "closed or empty" : laneWords(0))"); shot("walk-end-undone")
    }

    // --- Feature 015: the walk of quickstart §8 (T092) -------------------------------------------------------------------

    /// The height in the lane of row [row] at which a setting's line stands whose value lies at [travel] of its scale
    /// (0 at the foot, 1 at the top): the travel lies 12 pt inside the lane's top and foot.
    private func lineY(_ row: Int, travel: CGFloat) -> CGFloat {
        let frame = app.anchor(Anchors.automationLane(row)).frame
        return frame.minY + 12 + (frame.height - 24) * (1 - travel)
    }

    /// Opens the list of the lane of row 0 and chooses the row tagged [entry]; for a knob, [effect] is opened first.
    @discardableResult
    private func chooseSetting(_ entry: String, effect: Int? = nil) -> Bool {
        guard tapIfPresent(Anchors.automationSetting(0)) else { return false }
        if let place = effect {
            guard tapIfPresent(Anchors.automationListEffect(place)) else { return false }
            usleep(600_000)
        }
        let chosen = tapIfPresent(Anchors.automationListEntry(entry))
        sleep(1)
        return chosen
    }

    /// Two taps on the line of the lane of row 0, at [travel] of its scale, at [from] and [to] of the lane's width, and
    /// the second point dragged to the lane's top: a rise from the setting's value. With [fall] the first is dragged
    /// to the foot as well.
    private func drawRise(travel: CGFloat, from: CGFloat, to: CGFloat, fall: Bool = false) {
        let frame = app.anchor(Anchors.automationLane(0)).frame
        let y = lineY(0, travel: travel)
        let first = app.screenPoint(frame.minX + frame.width * from, y)
        let second = app.screenPoint(frame.minX + frame.width * to, y)
        first.tap(); sleep(1); second.tap(); sleep(1)
        second.press(forDuration: 0.15, thenDragTo: app.screenPoint(frame.minX + frame.width * to, frame.minY + 2), withVelocity: .slow, thenHoldForDuration: 0.3)
        sleep(1)
        if fall {
            first.tap(); sleep(1)
            first.press(forDuration: 0.15, thenDragTo: app.screenPoint(frame.minX + frame.width * from, frame.maxY - 2), withVelocity: .slow, thenHoldForDuration: 0.3)
            sleep(1)
        }
        // A tap away from the line lets the selection go, so the header's own controls are back.
        app.screenPoint(frame.minX + frame.width * 0.9, frame.maxY - 6).tap(); sleep(1)
    }

    /// Opens the card at [card] by its header unless [inside], a node of the open card, is composed already: the rack
    /// keeps one card open at a time.
    @discardableResult
    private func openCard(_ card: Int, showing inside: String) -> Bool {
        if app.anchor(inside).waitForExistence(timeout: 2) { return true }
        guard bringIntoView(Anchors.effectsCardHeader(card)), tapIfPresent(Anchors.effectsCardHeader(card)) else { return false }
        sleep(1)
        return app.anchor(inside).waitForExistence(timeout: 3)
    }

    /// A knob of the card at [card], its card opened first, brought into view.
    private func knob(_ card: Int, _ setting: String) -> XCUIElement? {
        let tag = Anchors.effectsKnob(card, setting)
        guard openCard(card, showing: tag) else { return nil }
        return bringIntoView(tag) ? app.anchor(tag) : nil
    }

    /// Quickstart §8 on the demo project of a simulator, the app whole with its engine: the list of a row's settings,
    /// a curve on the pan, on a reverb's Mix and on an equaliser's third band, the controls moving while the project
    /// plays, "Show automation" on a knob, and a setting its effect stops using. A capture after each step and the
    /// lane's own words printed for the notes. It runs only when `TEMBRA_STATES` names `automationWalkEffects`.
    func testAutomationWalkEffects() {
        guard states?.contains("automationWalkEffects") == true else { return }
        #if !targetEnvironment(simulator)
        UIScreen.main.brightness = 0
        for _ in 0..<16 { XCUIDevice.shared.press(.volumeDown) }
        #endif
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)

        // The first track's rack: a Reverb, then a Parametric EQ.
        guard openTrackEffects() else { walked("8.0", "the track's effects did not open"); return }
        removeAllEffects()
        guard addEffect("reverb", place: 0), addEffect("eq", place: 1) else { walked("8.0", "the two effects were not added"); return }
        closeTrackEffects()

        // §8.1 The lane and its list; the equaliser's twelve settings.
        guard tapIfPresent(Anchors.timelineTrackMenuFirst), tapIfPresent(Anchors.timelineTrackMenuAutomation),
              app.anchor(Anchors.automationLane(0)).waitForExistence(timeout: 5) else { walked("8.1", "no lane"); return }
        sleep(1)
        guard tapIfPresent(Anchors.automationSetting(0)) else { walked("8.1", "no setting button"); return }
        sleep(1)
        let rows = ["volume", "pan"].map { app.anchor(Anchors.automationListEntry($0)).exists }
        let racks = [0, 1].map { app.anchor(Anchors.automationListEffect($0)).label }
        walked("8.1", "list: volume \(rows[0]), pan \(rows[1]), effects \(racks)"); shot("walk-8-1-list")
        if tapIfPresent(Anchors.automationListEffect(1)) {
            sleep(1)
            let settings = (1...4).flatMap { band in ["frequency", "gain", "width"].map { "effect.1.band\(band).\($0)" } }
            let found = settings.filter { app.anchor(Anchors.automationListEntry($0)).exists }
            walked("8.1", "the equaliser lists \(found.count) of 12 settings, first \(app.anchor(Anchors.automationListEntry(settings[0])).label), last \(app.anchor(Anchors.automationListEntry(settings[11])).label)")
            shot("walk-8-1-equaliser")
            // §8.2 Band 3's Frequency, from the list that is open: 2.5 kHz lies at 0.7 of a scale from 20 Hz to 20 kHz.
            tapIfPresent(Anchors.automationListEntry("effect.1.band3.frequency")); sleep(1)
            walked("8.2", "chosen: \(laneWords(0))"); shot("walk-8-2-frequency-empty")
            drawRise(travel: 0.699, from: 0.14, to: 0.3)
            walked("8.2", "frequency: \(laneWords(0))"); shot("walk-8-2-frequency")
        } else { walked("8.1", "the equaliser's row did not open") }

        // §8.2 The pan, a sweep from the left to the right; the reverb's Mix, a rise from its 25 %.
        if chooseSetting("pan") {
            drawRise(travel: 0.5, from: 0.14, to: 0.3, fall: true)
            walked("8.2", "pan: \(laneWords(0))"); shot("walk-8-2-pan")
        } else { walked("8.2", "Pan was not chosen") }
        if chooseSetting("effect.0.mix", effect: 0) {
            drawRise(travel: 0.25, from: 0.14, to: 0.3)
            walked("8.2", "mix: \(laneWords(0))"); shot("walk-8-2-mix")
        } else { walked("8.2", "the reverb's Mix was not chosen") }
        if tapIfPresent(Anchors.automationSetting(0)) {
            sleep(1)
            let automated = (0..<4).map { app.anchor(Anchors.automationListEntry("automated.\($0)")) }.filter { $0.exists }.map { $0.label }
            walked("8.2", "under Automated: \(automated); pan reads \(app.anchor(Anchors.automationListEntry("pan")).label)"); shot("walk-8-2-automated")
            // The list is left by choosing the setting it already shows.
            tapIfPresent(Anchors.automationListEntry("automated.0")); sleep(1)
        }

        // §8.3 Playing with the track's effects open: the Mix knob, the equaliser's node and the knob of its band.
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        if openTrackEffects() {
            let mix = knob(0, "mix")
            let before = mix?.value as? String ?? "?"
            shot("walk-8-3-stopped")
            tapIfPresent(Anchors.transportPlay); sleep(4)
            let early = mix?.value as? String ?? "?"
            shot("walk-8-3-playing-mix")
            sleep(3)
            let late = mix?.value as? String ?? "?"
            walked("8.3", "Mix stopped \(before), playing \(early), three seconds on \(late), named \(mix?.label ?? "?")")
            app.pauseIfPlaying(); tapIfPresent(Anchors.transportSkipStart, timeout: 2)
            if openCard(1, showing: Anchors.effectsPlot(1)), bringIntoView(Anchors.effectsPlot(1)) {
                let node = app.anchor(Anchors.effectsHandle(1, "band3"))
                let stopped = node.frame.midX
                tapIfPresent(Anchors.transportPlay); sleep(4)
                let first = node.frame.midX
                shot("walk-8-3-playing-node")
                sleep(3)
                walked("8.3", "the third node stood at x \(Int(stopped)) stopped, \(Int(first)) playing, three seconds on at \(Int(node.frame.midX)), reads \(node.value as? String ?? "?"); the plot reads \(app.anchor(Anchors.effectsPlot(1)).label)")
            } else { walked("8.3", "the equaliser's plot did not come into view") }

            // §8.4 A finger held on the Decay knob, "Show automation", while the project plays on.
            app.keepPlaying()
            if let decay = knob(0, "decay") {
                decay.press(forDuration: 0.9); sleep(1); shot("walk-8-4-menu")
                if tapIfPresent(Anchors.automationControlMenuEntry("show"), timeout: 2) {
                    waitReady(); sleep(2)
                    let playing = app.anchor(Anchors.transportPlay).label == "Pause"
                    walked("8.4", "after Show automation: \(laneWords(0)); still playing \(playing)"); shot("walk-8-4-shown")
                } else { walked("8.4", "the held touch opened no menu with Show automation") }
            } else { walked("8.4", "no Decay knob on show") }
            app.pauseIfPlaying()
        } else { walked("8.3", "the track's effects did not open") }
        if !app.anchor(Anchors.timelineUndo).exists { closeTrackEffects() }

        // §8.5 Band 3's Gain with a point, then the band made a cut: its lane turns grey and says why.
        if chooseSetting("effect.1.band3.gain", effect: 1) {
            let frame = app.anchor(Anchors.automationLane(0)).frame
            app.screenPoint(frame.minX + frame.width * 0.3, lineY(0, travel: 0.5)).tap(); sleep(1)
            app.screenPoint(frame.minX + frame.width * 0.9, frame.maxY - 6).tap(); sleep(1)
            walked("8.5", "gain, the band a bell: \(laneWords(0))"); shot("walk-8-5-gain")
            if openTrackEffects(), openCard(1, showing: Anchors.effectsBand(1, 2)), bringIntoView(Anchors.effectsBand(1, 2)), tapIfPresent(Anchors.effectsBand(1, 2)),
               bringIntoView(Anchors.effectsChip(1, "highCut")), tapIfPresent(Anchors.effectsChip(1, "highCut")) {
                sleep(1); shot("walk-8-5-cut-card")
                closeTrackEffects(); sleep(1)
                walked("8.5", "gain, the band a cut: \(laneWords(0))"); shot("walk-8-5-not-in-use")
            } else { walked("8.5", "band 3 was not made a cut") }
        } else { walked("8.5", "band 3's Gain was not chosen") }

        // The demo as it was: every edit undone, the two effects with them.
        if !app.anchor(Anchors.timelineUndo).exists { closeTrackEffects() }
        undoAll()
        sleep(1); walked("end", "undone, lane \(laneWords(0).isEmpty ? "closed or empty" : laneWords(0))"); shot("walk-8-end-undone")
    }

    // --- Feature 015: the walk of quickstart §9 (T100) -------------------------------------------------------------------

    /// Chooses the preset at [preset] of the card at [card] from the card's menu: 0 is "Default".
    @discardableResult
    private func choosePreset(_ card: Int, _ preset: Int) -> Bool {
        guard bringIntoView(Anchors.effectsCardMenu(card)), tapIfPresent(Anchors.effectsCardMenu(card)),
              tapIfPresent(Anchors.effectsCardMenuEntry(card, "presets")), tapIfPresent(Anchors.effectsCardPreset(card, preset)) else { return false }
        sleep(1)
        return true
    }

    /// Quickstart §9 on the demo project, the app whole with its engine: a fader moved by hand over its curve and the
    /// notice's "Turn on", a move undone, the lane's switch while the project plays, two presets on an effect whose
    /// Mix has a curve, and "Clear automation" with its "Undo". A capture after each step and the lane's own words
    /// printed for the notes. It runs only when `TEMBRA_STATES` names `automationWalkHandOver`.
    func testAutomationWalkHandOver() {
        guard states?.contains("automationWalkHandOver") == true else { return }
        #if !targetEnvironment(simulator)
        UIScreen.main.brightness = 0
        for _ in 0..<16 { XCUIDevice.shared.press(.volumeDown) }
        #endif
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)

        // A volume curve on the first track: from the foot up to the top, as §5 draws it.
        guard tapIfPresent(Anchors.timelineTrackMenuFirst), tapIfPresent(Anchors.timelineTrackMenuAutomation),
              app.anchor(Anchors.automationLane(0)).waitForExistence(timeout: 5) else { walked("9.0", "no lane"); return }
        sleep(1)
        let level = app.anchor(Anchors.automationSetting(0)).label.components(separatedBy: ", ").dropFirst().first ?? ""
        drawRise(travel: throwOf(level: level), from: 0.14, to: 0.3, fall: true)
        walked("9.0", "curve: \(laneWords(0))"); shot("walk-9-0-curve")

        // §9.1 Playing, the fader moved by hand: it stays, the notice offers "Turn on", the lane says that it is off.
        guard openMixer() else { walked("9.1", "the mixer did not open"); return }
        let fader = app.anchor(Anchors.mixerFader(0))
        sleep(1)
        let stopped = fader.value as? String ?? "?"
        let rail = fader.frame
        let middle = app.screenPoint(rail.midX, rail.midY)
        tapIfPresent(Anchors.transportPlay); sleep(2)
        middle.press(forDuration: 0.1, thenDragTo: middle.withOffset(CGVector(dx: 0, dy: -30)), withVelocity: .slow, thenHoldForDuration: 0.2)
        let left = fader.value as? String ?? "?"
        let turnOn = app.anchor(Anchors.automationNoticeTurnOn)
        let noticed = turnOn.waitForExistence(timeout: 3)
        sleep(2)
        walked("9.1", "stopped \(stopped), left at \(left), two seconds on \(fader.value as? String ?? "?"), Turn on offered \(noticed), \(laneWords(0))")
        shot("walk-9-1-by-hand")

        // §9.2 "Turn on": the fader glides to the curve, which stands at its top by now.
        if noticed {
            turnOn.tap(); usleep(120_000)
            let onTheWay = fader.value as? String ?? "?"
            shot("walk-9-2-gliding"); sleep(1)
            walked("9.2", "just after Turn on \(onTheWay), a second on \(fader.value as? String ?? "?"), \(laneWords(0))"); shot("walk-9-2-turned-on")
        }
        app.pauseIfPlaying(); sleep(1)

        // §9.3 The fader moved again, and one Undo: the value and the switch come back together.
        let before = fader.value as? String ?? "?"
        middle.press(forDuration: 0.1, thenDragTo: middle.withOffset(CGVector(dx: 0, dy: 40)), withVelocity: .slow, thenHoldForDuration: 0.2)
        sleep(1)
        let moved = "\(fader.value as? String ?? "?"), \(laneWords(0))"
        shot("walk-9-3-moved")
        tapIfPresent(Anchors.timelineUndo); sleep(1)
        walked("9.3", "before \(before); moved \(moved); after one Undo \(fader.value as? String ?? "?"), \(laneWords(0))"); shot("walk-9-3-undone")

        // §9.4 The lane's switch off and on while the project plays (the listening step: no click either way; the
        // engine's health is kept before and after for the notes).
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        tapIfPresent(Anchors.transportPlay); sleep(2)
        keepEngineHealth("walk-9-4-health-before.json")
        tapIfPresent(Anchors.automationSwitch(0)); sleep(1)
        let off = "\(laneWords(0)), fader \(fader.value as? String ?? "?")"
        shot("walk-9-4-off")
        tapIfPresent(Anchors.automationSwitch(0)); sleep(1)
        keepEngineHealth("walk-9-4-health-after.json")
        walked("9.4", "off: \(off); on again: \(laneWords(0)), fader \(fader.value as? String ?? "?")"); shot("walk-9-4-on")
        app.pauseIfPlaying(); sleep(1)

        // §9.5 A Distortion whose Mix has a curve, from its 100 % down to the foot. "Tape Glue" asks for the Mix that is
        // on show at the start, and Mix keeps its automation; "Warm Tube" asks for 80 %, and Mix is handed over.
        if app.anchor(Anchors.mixerSheet).exists { tapIfPresent(Anchors.timelineMixer); sleep(1) }
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        if openTrackEffects(), addEffect("distortion", place: 0) {
            closeTrackEffects()
            if chooseSetting("effect.0.mix", effect: 0) {
                let frame = app.anchor(Anchors.automationLane(0)).frame
                let top = lineY(0, travel: 1)
                let first = app.screenPoint(frame.minX + frame.width * 0.14, top)
                let second = app.screenPoint(frame.minX + frame.width * 0.3, top)
                first.tap(); sleep(1); second.tap(); sleep(1)
                second.press(forDuration: 0.15, thenDragTo: app.screenPoint(frame.minX + frame.width * 0.3, frame.maxY - 2), withVelocity: .slow, thenHoldForDuration: 0.3)
                sleep(1)
                // A tap away from the line, which lies at the foot from the second point on, lets the selection go.
                app.screenPoint(frame.minX + frame.width * 0.9, frame.minY + 6).tap(); sleep(1)
                walked("9.5", "mix: \(laneWords(0))"); shot("walk-9-5-mix")
                for (preset, name) in [(2, "Tape Glue"), (1, "Warm Tube")] {
                    guard openTrackEffects(), choosePreset(0, preset) else { walked("9.5", "\(name) was not chosen"); continue }
                    let handedOver = app.anchor(Anchors.automationNoticeTurnOn).waitForExistence(timeout: 2)
                    let mix = knob(0, "mix")?.value as? String ?? "?"
                    shot("walk-9-5-\(name.lowercased().replacingOccurrences(of: " ", with: "-"))")
                    closeTrackEffects(); sleep(1)
                    walked("9.5", "\(name): Mix \(mix), Turn on offered \(handedOver), \(laneWords(0))")
                }
                shot("walk-9-5-lane")
            } else { walked("9.5", "the Distortion's Mix was not chosen") }
        } else { walked("9.5", "no Distortion was added") }

        // §9.6 "Clear automation" in the lane's menu: the curve is gone, and "Undo" brings it back.
        if tapIfPresent(Anchors.automationMenu(0)), tapIfPresent(Anchors.automationLaneMenuEntry("clear")) {
            let undo = app.anchor(Anchors.automationNoticeUndo)
            let offered = undo.waitForExistence(timeout: 3)
            sleep(1); walked("9.6", "cleared: \(laneWords(0)), Undo offered \(offered)"); shot("walk-9-6-cleared")
            if offered { undo.tap(); sleep(1); walked("9.6", "after Undo: \(laneWords(0))"); shot("walk-9-6-undone") }
        } else { walked("9.6", "no Clear automation in the lane's menu") }

        // The demo as it was: every edit undone.
        if !app.anchor(Anchors.timelineUndo).exists { closeTrackEffects() }
        undoAll()
        sleep(1); walked("end", "undone, lane \(laneWords(0).isEmpty ? "closed or empty" : laneWords(0))"); shot("walk-end-undone")
    }

    // --- Feature 015: the walk of quickstart §10 (T107) ------------------------------------------------------------------

    /// The place in the lane of row 0 at [across] of its width and at the height [y].
    private func lanePoint(_ across: CGFloat, _ y: CGFloat) -> XCUICoordinate {
        let frame = app.anchor(Anchors.automationLane(0)).frame
        return app.screenPoint(frame.minX + frame.width * across, y)
    }

    /// A short press at [from] and a slow drag to [to]: a selected point's drag, or a bend handle's.
    private func drag(_ from: XCUICoordinate, _ to: XCUICoordinate) {
        from.press(forDuration: 0.15, thenDragTo: to, withVelocity: .slow, thenHoldForDuration: 0.3)
        sleep(1)
    }

    /// The value the lane's setting button reads ("−12.0dB"): the curve's at the playhead.
    private func settingValue() -> String {
        app.anchor(Anchors.automationSetting(0)).label.components(separatedBy: ", ").dropFirst().first ?? "?"
    }

    /// Quickstart §10 on the demo project, the app whole with its engine: a rise bent both ways and made straight by a
    /// double tap, a point added on the bent line, a point dragged onto its neighbour, a stretch marked by a held touch
    /// and its three points lowered, deleted and brought back, and "Select all" with four steps down. A point and a
    /// bend handle have no node of their own yet, so the walk goes by places in the lane; a capture after each step,
    /// the lane's own words printed and the project's file kept for the notes. It runs only when `TEMBRA_STATES` names
    /// `automationWalkShape`.
    func testAutomationWalkShape() {
        guard states?.contains("automationWalkShape") == true else { return }
        #if !targetEnvironment(simulator)
        UIScreen.main.brightness = 0
        for _ in 0..<16 { XCUIDevice.shared.press(.volumeDown) }
        #endif
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        guard tapIfPresent(Anchors.timelineTrackMenuFirst), tapIfPresent(Anchors.timelineTrackMenuAutomation),
              app.anchor(Anchors.automationLane(0)).waitForExistence(timeout: 5) else { walked("10.0", "no lane"); return }
        sleep(1)
        let frame = app.anchor(Anchors.automationLane(0)).frame
        let line = lineY(0, travel: throwOf(level: settingValue()))
        let low = lineY(0, travel: 0.35)
        let top = lineY(0, travel: 1)
        // Clear of the screen's leading edge, which is the system's to go back with, and both before the demo's end:
        // the playhead stops there, and §10.3 plays across the second point's place.
        let from: CGFloat = 0.2, to: CGFloat = 0.46
        let away = lanePoint(0.9, frame.maxY - 6)

        // A rise over four bars: a point on the line dragged down, a second on the flat line dragged to the top.
        lanePoint(from, line).tap(); sleep(1)
        drag(lanePoint(from, line), lanePoint(from, low))
        lanePoint(to, low).tap(); sleep(1)
        drag(lanePoint(to, low), lanePoint(to, frame.minY + 2))
        walked("10.0", "rise: \(laneWords(0)), at the start \(settingValue())"); shot("walk-10-0-rise")

        // §10.1 The bend handle beside the selected point: up, down, and a double tap makes the stretch straight.
        let mid = (from + to) / 2
        let handle = (low + top) / 2
        drag(lanePoint(mid, handle), lanePoint(mid, handle - 36))
        shot("walk-10-1-bowed-up"); sleep(3); keepProjectFile("walk-10-1-bowed-up.json")
        drag(lanePoint(mid, handle - 36), lanePoint(mid, handle + 36))
        shot("walk-10-1-bowed-down"); sleep(3); keepProjectFile("walk-10-1-bowed-down.json")
        lanePoint(mid, handle + 36).doubleTap(); sleep(1)
        walked("10.1", "after the two bends and the double tap: \(laneWords(0))")
        shot("walk-10-1-straight"); sleep(3); keepProjectFile("walk-10-1-straight.json")

        // §10.2 A tap on the bent line: the new point lands on the curve, a quarter of the way along the stretch.
        drag(lanePoint(mid, handle), lanePoint(mid, handle - 30))
        let quarter = from + (to - from) * 0.25
        let onTheBend = low + (top - low) * 0.25 - 10
        lanePoint(quarter, onTheBend).tap(); sleep(1)
        walked("10.2", "a tap on the bent line: \(laneWords(0))")
        shot("walk-10-2-point-on-the-bend"); sleep(3); keepProjectFile("walk-10-2-point-on-the-bend.json")

        // §10.3 The new point dragged past its neighbour: the two share the place (the listening step: a sudden change
        // without a click).
        drag(lanePoint(quarter, onTheBend), lanePoint(to + 0.08, onTheBend))
        walked("10.3", "dragged onto its neighbour: \(laneWords(0))")
        shot("walk-10-3-shared-place"); sleep(3); keepProjectFile("walk-10-3-shared-place.json")
        // The playhead goes to a little before the shared place by a tap on the ruler, which shares the lane's scale,
        // and the project plays from there across it: the readout says from where to where.
        let ruler = app.anchor(Anchors.timelineRuler)
        let readout = app.anchor(Anchors.transportReadout)
        func place() -> String { [readout.label, readout.value as? String ?? ""].filter { !$0.isEmpty }.joined(separator: " | ") }
        if ruler.waitForExistence(timeout: 5) {
            ruler.coordinate(withNormalizedOffset: CGVector(dx: to - 0.04, dy: 0.5)).tap(); sleep(1)
        }
        let playedFrom = place()
        tapIfPresent(Anchors.transportPlay); sleep(6)
        app.pauseIfPlaying(); sleep(1)
        walked("10.3", "played across it, from \(playedFrom) to \(place()): \(laneWords(0))")
        tapIfPresent(Anchors.transportSkipStart, timeout: 2); sleep(1)
        tapIfPresent(Anchors.timelineUndo); sleep(1)
        away.tap(); sleep(1)
        walked("10.3", "the drag undone: \(laneWords(0))")

        // §10.4 A finger held on bare lane and dragged over the three points: they are marked and move as one.
        let bar = app.anchor(Anchors.automationBarDelete)
        lanePoint(from - 0.08, top + 8).press(forDuration: 0.9, thenDragTo: lanePoint(to + 0.08, top + 8), withVelocity: .slow, thenHoldForDuration: 0.3)
        sleep(1)
        let marked = bar.exists ? bar.label : "no point bar"
        shot("walk-10-4-marked")
        let before = settingValue()
        for _ in 0..<2 { tapIfPresent(Anchors.automationBarLower, timeout: 2); usleep(300_000) }
        sleep(1)
        walked("10.4", "marked: \(marked); the first point \(before), two steps down \(settingValue())"); shot("walk-10-4-lowered")
        tapIfPresent(Anchors.automationBarDelete, timeout: 2); sleep(1)
        let deleted = laneWords(0)
        shot("walk-10-4-deleted")
        tapIfPresent(Anchors.timelineUndo); sleep(1)
        walked("10.4", "deleted: \(deleted); undone: \(laneWords(0))"); shot("walk-10-4-undone")
        away.tap(); sleep(1)

        // §10.5 "Select all", then four steps down: the whole curve keeps its shape.
        if tapIfPresent(Anchors.automationMenu(0)), tapIfPresent(Anchors.automationLaneMenuEntry("selectAll")) {
            sleep(1)
            let all = bar.exists ? bar.label : "no point bar"
            let start = settingValue()
            for _ in 0..<4 { tapIfPresent(Anchors.automationBarLower, timeout: 2); usleep(300_000) }
            sleep(1)
            walked("10.5", "Select all: \(all); the first point \(start), four steps down \(settingValue())")
            shot("walk-10-5-all-lowered"); sleep(3); keepProjectFile("walk-10-5-all-lowered.json")
            // "−" held until nothing steps any more: the lowest point stands at the foot and the whole curve with it.
            app.anchor(Anchors.automationBarLower).press(forDuration: 10)
            sleep(1)
            let foot = settingValue()
            tapIfPresent(Anchors.automationBarLower, timeout: 2); sleep(1)
            walked("10.5", "\"−\" held for ten seconds: the first point \(foot); one more step: \(settingValue())")
            shot("walk-10-5-at-the-foot"); sleep(3); keepProjectFile("walk-10-5-at-the-foot.json")
        } else { walked("10.5", "no Select all in the lane's menu") }

        // The demo as it was: every edit undone.
        away.tap(); sleep(1)
        undoAll()
        sleep(1); walked("end", "undone, lane \(laneWords(0).isEmpty ? "closed or empty" : laneWords(0))"); shot("walk-end-undone")
    }

    // --- Feature 015: the walk of quickstart §11 (T113) ------------------------------------------------------------------

    /// The Master row's lane in its own words, as `laneWords` gives a track's.
    private func masterWords() -> String {
        let lane = app.anchor(Anchors.automationLaneMaster)
        guard lane.exists else { return "" }
        return [lane.label, lane.value as? String ?? ""].filter { !$0.isEmpty }.joined(separator: " | ")
    }

    /// The row number the Master row's strip is tagged with, the number of tracks: the first row whose setting button
    /// is composed, which is the master's while no track has a lane open.
    private func masterStripRow() -> Int? { (0..<12).first { app.anchor(Anchors.automationSetting($0)).exists } }

    /// Quickstart §11 on the demo project, the app whole with its engine: "Master automation" in the toolbar's menu, a
    /// fall to nothing over the last four bars, the project played to its end with the mixer open, "Show automation"
    /// from a held touch on the master's fader, the lane closed, and the app started again on the saved project. The
    /// last step clears the master's curve, so the demo is left without one. It runs only when `TEMBRA_STATES` names
    /// `automationWalkMaster`.
    func testAutomationWalkMaster() {
        guard states?.contains("automationWalkMaster") == true else { return }
        #if !targetEnvironment(simulator)
        UIScreen.main.brightness = 0
        for _ in 0..<16 { XCUIDevice.shared.press(.volumeDown) }
        #endif
        openDemo()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        let lane = app.anchor(Anchors.automationLaneMaster)
        let fader = app.anchor(Anchors.mixerMasterFader)
        let readout = app.anchor(Anchors.transportReadout)
        let ruler = app.anchor(Anchors.timelineRuler)
        func place() -> String { [readout.label, readout.value as? String ?? ""].filter { !$0.isEmpty }.joined(separator: " | ") }
        func faderWords() -> String { fader.exists ? [fader.label, fader.value as? String ?? ""].filter { !$0.isEmpty }.joined(separator: " | ") : "no master fader" }
        // The demo at the zoom it opens with on a phone: the lane and the ruler hold beat b at this part of their width.
        func across(_ beat: CGFloat) -> CGFloat { 0.0799 + 0.00717 * beat }
        func closeMixer() { if app.anchor(Anchors.mixerSheet).exists { tapIfPresent(Anchors.timelineMixer); sleep(1) } }

        // §11.1 "Master automation" in the toolbar's menu: a Master row after the last track, its lane on the master volume.
        guard overflow("masterAutomation"), lane.waitForExistence(timeout: 5) else { walked("11.1", "no Master row"); return }
        sleep(1)
        guard let row = masterStripRow() else { walked("11.1", "the Master row has no strip"); return }
        let setting = app.anchor(Anchors.automationSetting(row))
        walked("11.1", "row \(row): \(masterWords()); its setting: \(setting.label); in view \(lane.isHittable)")
        shot("walk-11-1-master-row")

        // §11.2 A fall to nothing over the last four bars (beats 48 to 64 of the demo's 64), from the volume as it stands.
        let frame = lane.frame
        let percent = Double(setting.label.components(separatedBy: ", ").dropFirst().first?.filter { $0.isNumber } ?? "") ?? 100
        let y = frame.minY + 12 + (frame.height - 24) * (1 - CGFloat(percent) / 100)
        let first = app.screenPoint(frame.minX + frame.width * across(48), y)
        let second = app.screenPoint(frame.minX + frame.width * across(63.5), y)
        first.tap(); sleep(1); second.tap(); sleep(1)
        second.press(forDuration: 0.15, thenDragTo: app.screenPoint(frame.minX + frame.width * across(63.5), frame.maxY - 2), withVelocity: .slow, thenHoldForDuration: 0.3)
        sleep(1)
        // A tap away from the line, which lies at the volume before the first point and at the foot after the second.
        app.screenPoint(frame.minX + frame.width * across(20), (y + frame.maxY) / 2).tap(); sleep(1)
        walked("11.2", "fall drawn: \(masterWords())"); shot("walk-11-2-fall"); sleep(3); keepProjectFile("walk-11-2-fall.json")

        // Played from a little before the fall to the end with the mixer open (the listening step: the song fades to
        // silence): the master's fader falls with the curve.
        if ruler.waitForExistence(timeout: 5) { ruler.coordinate(withNormalizedOffset: CGVector(dx: across(45), dy: 0.5)).tap(); sleep(1) }
        let playedFrom = place()
        guard openMixer() else { walked("11.2", "the mixer did not open"); return }
        sleep(1)
        let stopped = faderWords()
        tapIfPresent(Anchors.transportPlay); sleep(5)
        let midway = "\(faderWords()) at \(place())"
        shot("walk-11-2-fading")
        let late = "\(faderWords()) at \(place())"
        sleep(5)
        // The project has played to its end by now and the transport has stopped by itself.
        let after = "\(faderWords()) at \(place())"
        app.pauseIfPlaying(); sleep(1)
        walked("11.2", "played from \(playedFrom): the master fader stopped \(stopped); five seconds on \(midway); after the capture \(late); after the end \(after)")
        shot("walk-11-2-after-the-end")

        // §11.3 A finger held on the master's fader, "Show automation": the row is in view. The lane is closed first,
        // so the entry has a row to open and to bring into view.
        closeMixer()
        tapIfPresent(Anchors.automationClose(row)); _ = waitGone(Anchors.automationLaneMaster); sleep(1)
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        if openMixer() {
            sleep(1)
            fader.press(forDuration: 0.9)
            let show = app.anchor(Anchors.automationControlMenuEntry("show"))
            let offered = show.waitForExistence(timeout: 3)
            shot("walk-11-3-menu")
            if offered { show.tap(); sleep(2) }
            let sheet = app.anchor(Anchors.mixerSheet)
            // The row is in view where its lane ends above the sheet that stays open at half height.
            let clear = lane.exists && (!sheet.exists || lane.frame.maxY <= sheet.frame.minY + 1)
            let rowWords = lane.exists ? "its lane from \(Int(lane.frame.minY)) to \(Int(lane.frame.maxY)) pt" : "not there"
            let over = sheet.exists ? "open from \(Int(sheet.frame.minY)) pt" : "closed"
            walked("11.3", "Show automation offered \(offered); after it the mixer is \(over), the Master row \(rowWords), \(clear ? "clear of the sheet" : "behind the sheet"): \(masterWords())")
            shot("walk-11-3-shown")
        } else { walked("11.3", "the mixer did not open") }

        // §11.4 The lane closed: the row leaves. The app started again on the saved project: the fade is the project's,
        // the row is the view's and is not shown.
        closeMixer()
        tapIfPresent(Anchors.automationClose(row))
        let left = waitGone(Anchors.automationLaneMaster)
        walked("11.4", "closed: the Master row \(left ? "left" : "is still there")"); shot("walk-11-4-closed")
        sleep(3)
        dismiss()
        sleep(1)
        let shownAgain = lane.exists
        if ruler.waitForExistence(timeout: 5) { ruler.coordinate(withNormalizedOffset: CGVector(dx: across(58), dy: 0.5)).tap(); sleep(1) }
        let inTheFall = place()
        if openMixer() {
            sleep(1)
            let stoppedThere = faderWords()
            tapIfPresent(Anchors.transportPlay); sleep(2)
            let playing = faderWords()
            app.pauseIfPlaying(); sleep(1)
            walked("11.4", "started again: a Master row shown \(shownAgain); at \(inTheFall) the master fader reads \(stoppedThere), two seconds of playing on \(playing)")
            shot("walk-11-4-reopened")
        } else { walked("11.4", "started again: a Master row shown \(shownAgain); the mixer did not open") }

        // The demo without the walk's curve: "Clear automation" in the Master row's menu, and the lane closed.
        closeMixer()
        tapIfPresent(Anchors.transportSkipStart, timeout: 2)
        if overflow("masterAutomation"), lane.waitForExistence(timeout: 5), let again = masterStripRow(),
           tapIfPresent(Anchors.automationMenu(again)), tapIfPresent(Anchors.automationLaneMenuEntry("clear")) {
            sleep(1)
            let cleared = masterWords()
            tapIfPresent(Anchors.automationClose(again)); _ = waitGone(Anchors.automationLaneMaster)
            walked("end", "cleared: \(cleared); the Master row \(lane.exists ? "is still there" : "left")")
        } else { walked("end", "the master's curve was not cleared") }
        sleep(3); shot("walk-11-end")
    }

    /// The curve toolkit's gallery (contracts/curve-toolkit.md §C, tag `devtools.curveGallery`): a developer view, so a
    /// Debug build only; a build that does not show it is skipped.
    func testCurveGallery() {
        guard want("curve-gallery") else { return }
        app.terminate()
        app.launchArguments = ["--tembra-developer-view=curve-gallery"]
        app.launch()
        let gallery = app.anchor("devtools.curveGallery")
        guard gallery.waitForExistence(timeout: 10) else {
            print("ScreenshotMatrix: curve-gallery: this build shows no gallery (a Debug build has it)"); return
        }
        sleep(1); shot("curve-gallery")
        // The page "Bend" (feature 015) is the gallery's last: the gallery is scrolled until its plot is whole in the window.
        let bend = app.anchor("devtools.curveGallery.bend")
        let window = app.windows.firstMatch.frame
        var tries = 0
        while tries < 16, !(bend.exists && bend.frame.minY > window.minY + 60 && bend.frame.maxY < window.maxY - 40) {
            gallery.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7))
                .press(forDuration: 0.05, thenDragTo: gallery.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35)))
            tries += 1
        }
        if bend.exists {
            sleep(1); shot("curve-gallery-bend")
            // Its handle dragged up: the stretch bowed.
            let handle = app.anchor("devtools.curveGallery.bend.handle")
            if handle.exists {
                handle.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
                    .press(forDuration: 0.1, thenDragTo: bend.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)))
                sleep(1); shot("curve-gallery-bend-bowed")
            }
        } else { print("ScreenshotMatrix: curve-gallery-bend: the page was not reached") }
    }
}
