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
        if !app.anchor(Anchors.trackArm(newTrack)).exists { tapIfPresent(Anchors.timelineAddTrack); sleep(1) }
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
            if !app.anchor(Anchors.trackArm(newTrack)).exists { tapIfPresent(Anchors.timelineAddTrack); sleep(1) }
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

    /// The curve toolkit's gallery (contracts/curve-toolkit.md §C, tag `devtools.curveGallery`): a developer view, so a
    /// Debug build only; a build that does not show it is skipped.
    func testCurveGallery() {
        guard want("curve-gallery") else { return }
        app.terminate()
        app.launchArguments = ["--tembra-developer-view=curve-gallery"]
        app.launch()
        if app.anchor("devtools.curveGallery").waitForExistence(timeout: 10) { sleep(1); shot("curve-gallery") }
        else { print("ScreenshotMatrix: curve-gallery: this build shows no gallery (a Debug build has it)") }
    }
}
