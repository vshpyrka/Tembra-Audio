import XCTest

/// The pads journey (feature 014, contracts/perf-instrumentation.md "Journey `pads`", the same steps on both
/// platforms), in two phases that `PadsPerfTests` measures as two tests.
///
/// `run`, the phase `pads`, from the Timeline every journey starts on: (1) Projects, the demo, Pads, whose empty state
/// shows; (2) "Add drum track" (`pads.open`); (3) eight of the kick's steps, stopped, so each is heard
/// (`pads.stepToggle`); (4) the closed hat's pad (`engine.padToSound`) and its row painted from the first step to the
/// last (`pads.stepPaint`); (5) Play and eight passes of the repeat (`pads.stepFrame`); (6) four hits added and
/// removed while it plays (`engine.editToSound`); (7) each of the four kits (`pads.kitChange`); (8) Level, three hits
/// changed, Steps; (9) Swing to 50 % and back to 0, through the overflow on a phone; (10) "2 bars" and the two bar
/// chips; (11) a beat from Beats; (12) Loop off and on; (13) the Timeline while it plays (`timeline.patternClipDraw`),
/// the pattern clip's handle two bars shorter and back, the clip duplicated, the copy opened with a double tap
/// (`pads.open`); (14) pause, undo until the demo is as it was, the Timeline again. Where the device shows the grid
/// form (the iPad), the pass ends with one turn of the device and back (`pads.formChange`).
///
/// `runLoad`, the phase `pads-load`: the load project (`PadsLoadProject`, built by the launch that carried
/// `--tembra-pads-load=1`: feature 013's with four full drum tracks), Pads on its first drum track, Play, and for
/// thirty seconds the kick's row painted on and off every two seconds; pause. `reopenDemo` then undoes those strokes
/// and opens the demo again, outside the measurement.
///
/// XCUITest has no gesture through more than two points, so a row is painted one line of steps at a time: one stroke
/// where the form shows the bar's sixteen steps in one line, one per line where it wraps them. A pass that dies
/// half-way leaves a drum track on the demo, which every later journey would play: after a test that failed, its class
/// removes it (`noteIfUnfinished`, `leaveUnfinished`).
final class PadsJourney {
    /// The launch argument that makes a debug or measurement build build the load project (`ContentView.swift`).
    static let loadArgument = "--tembra-pads-load=1"
    /// `PadsLoadProject.ID`'s card.
    static let loadCard = "projects.card.padsLoad"

    /// With true, each phase taps the measurement build's "write engine health" control while its project still plays
    /// and fails without one: `PadsHealthPass`, after which the pipeline pulls `engine-health.json`.
    let writesHealth: Bool

    /// Whether the demo is known to stand as `run` needs it: after `prepare`, or a pass of this journey that ended well.
    private var demoReady = false
    /// The phase a pass has begun and not ended: what `leaveUnfinished` has to clear away.
    private var unfinished: Phase?

    private enum Phase { case demo, load }

    init(writesHealth: Bool = false) {
        self.writesHealth = writesHealth
    }

    // MARK: The phases

    func run(_ app: XCUIApplication) {
        prepare(app)
        demoReady = false
        unfinished = .demo

        // 1. Projects, the demo, Pads: no drum track yet.
        openFromLibrary(app, Anchors.projectsCardDemo)
        app.tapFor(Anchors.navPads, Anchors.padsAddDrumTrack)
        // 2. "Add drum track": the sequencer opens on its pattern.
        app.tapFor(Anchors.padsAddDrumTrack, Anchors.padsSteps)
        let grid = app.anchor(Self.formGrid).exists
        // 3. Eight of the kick's steps, stopped.
        showSound(app, Self.kick, grid: grid)
        for step in Self.kickSteps { app.tapAtRest(Anchors.padsStep(Self.kick, step)) }
        // 4. The closed hat's pad, then its row painted from the first step to the last.
        app.tapAtRest(Anchors.padsSound(Self.closedHat))
        showSound(app, Self.closedHat, grid: grid)
        paint(app, lines: lines(app, Self.closedHat))
        // 5. Play, and eight passes of the one-bar repeat.
        turnPlay(app, playing: true)
        Thread.sleep(forTimeInterval: Double(Self.passes) * barSeconds(app))
        // 6. While it plays: four hits added and removed again.
        let edited = grid ? Self.kick : Self.closedHat
        for _ in 0..<2 { for step in Self.editSteps { app.tapAtRest(Anchors.padsStep(edited, step)) } }
        // 7. Each of the four kits, the first one last.
        for kit in Self.kits {
            app.tapFor(Anchors.padsKit, Anchors.padsKitEntry(kit))
            app.tapFor(Anchors.padsKitEntry(kit), Anchors.padsKitEntry(kit), gone: true)
        }
        // 8. Level: three hits change level; Steps again.
        app.tapAtRest(Anchors.padsModeLevel)
        for step in Self.levelSteps { app.tapAtRest(Anchors.padsStep(Self.closedHat, step)) }
        app.tapAtRest(Anchors.padsModeSteps)
        // 9. Swing 50 % and back to 0.
        withControl(app, Self.swingId, Anchors.padsSwing) { swing50AndBack(app) }
        // 10. "2 bars", then the second bar's chip and the first's.
        withControl(app, Self.lengthId, Anchors.padsLength) {
            app.tapFor(Anchors.padsLength, Anchors.padsLengthEntry(2))
            app.tapFor(Anchors.padsLengthEntry(2), Anchors.padsLengthEntry(2), gone: true)
        }
        app.tapAtRest(Anchors.padsBar(1))
        app.tapAtRest(Anchors.padsBar(0))
        // 11. A beat.
        withControl(app, Self.beatsId, Anchors.padsBeats) {
            app.tapFor(Anchors.padsBeats, Anchors.padsBeat(Self.beat))
            app.tapFor(Anchors.padsBeat(Self.beat), Anchors.padsBeat(Self.beat), gone: true)
        }
        // 12. Loop off and on: the switch stands in the row of every window.
        for _ in 0..<2 { app.tapAtRest(Anchors.padsLoop) }
        // 13. The Timeline while it plays; the clip's handle; a copy, opened with a double tap.
        app.tapFor(Anchors.navTimeline, Anchors.timelineRoot)
        onTimeline(app)
        // 14. Pause; on the iPad one turn across the forms and back; undo everything; the Timeline.
        if writesHealth { writeHealth(app) }
        pauseIfPlaying(app)
        if grid { turnAcrossTheForms(app) }
        undoAll(app, Anchors.padsUndo)
        app.tapFor(Anchors.navTimeline, Anchors.timelineRoot)

        unfinished = nil
        demoReady = true
    }

    func runLoad(_ app: XCUIApplication) {
        unfinished = .load
        openFromLibrary(app, Self.loadCard)
        app.tapFor(Anchors.navPads, Anchors.padsSteps)
        let grid = app.anchor(Self.formGrid).exists
        showSound(app, Self.kick, grid: grid)
        // The steps stand where they are for the whole phase: read once, not before every stroke.
        let kick = lines(app, Self.kick)
        if app.anchor(Anchors.transportSkipStart).exists { app.tapAtRest(Anchors.transportSkipStart) }
        turnPlay(app, playing: true)
        let until = Date().addingTimeInterval(Self.loadSeconds)
        while Date() < until {
            let stroke = Date()
            paint(app, lines: kick)
            let rest = Self.loadStrokeSeconds - Date().timeIntervalSince(stroke)
            if rest > 0 { Thread.sleep(forTimeInterval: rest) }
        }
        if writesHealth { writeHealth(app) }
        pauseIfPlaying(app)
        unfinished = nil
    }

    /// Whether the launch built the load project: opens Projects, waits for the project's card (the first launch after
    /// an install imports its eight loops) and returns to the Timeline, where every journey starts. Never part of a
    /// measurement.
    func loadProjectIsBuilt(_ app: XCUIApplication) -> Bool {
        app.tapFor(Anchors.navProjects, Anchors.projectsRoot)
        let card = app.anchor(Self.loadCard)
        var found = card.waitForExistence(timeout: Self.loadCardTimeout)
        if !found {
            // The grid composes the cards on screen only: one look below them before the answer is no.
            let grid = app.anchor(Anchors.projectsGrid)
            if grid.exists { grid.swipeUp(); found = card.waitForExistence(timeout: 2); grid.swipeDown() }
        }
        app.tapFor(Anchors.navTimeline, Anchors.timelineRoot)
        return found
    }

    /// After the load phase's measurement: its strokes undone (the history began when the load project opened) and the
    /// demo the open project again, as the tests that follow (the cold launches among them) expect.
    func reopenDemo(_ app: XCUIApplication) {
        if !app.anchor(Anchors.timelineRoot).exists { app.tapFor(Anchors.navTimeline, Anchors.timelineRoot) }
        pauseIfPlaying(app)
        undoAll(app, Anchors.timelineUndo)
        openFromLibrary(app, Anchors.projectsCardDemo)
    }

    // MARK: Before a first pass, after a failed one

    /// The demo as `run` needs it: open and stopped, with Pads showing its empty state. A drum track an earlier run left
    /// on the demo is removed through its track's menu, as a user would. `run` then opens the demo from its card again,
    /// and an open starts the undo history anew. Called right after a launch and before a pass's measurement starts;
    /// does nothing once the journey knows the demo stands so.
    func prepare(_ app: XCUIApplication) {
        if demoReady { return }
        app.findAnchor(Anchors.timelineRoot)
        openFromLibrary(app, Anchors.projectsCardDemo)
        pauseIfPlaying(app)
        removeDrumTracks(app)
        demoReady = true
    }

    /// The journeys whose test stopped inside a pass, until `leaveUnfinished` has cleared up after them.
    private static var left: [PadsJourney] = []

    /// From a test's `tearDown`: notes a journey whose pass did not end (see `EffectsJourney.noteIfUnfinished`).
    func noteIfUnfinished() {
        if unfinished != nil { Self.left.append(self) }
    }

    /// From a test class's `tearDown`, after its last test: for each journey noted, a launch puts the Timeline in front,
    /// and the demo is opened and cleared of the drum tracks a broken pass left on it. A launch starts the undo history
    /// anew, so they are removed through the tracks' menus.
    static func leaveUnfinished() {
        guard !left.isEmpty else { return }
        let app = XCUIApplication()
        app.launchArguments = ["-perf"]
        for journey in left {
            guard journey.unfinished != nil else { continue }
            journey.unfinished = nil
            journey.demoReady = false
            app.terminate()
            app.launch()
            app.findAnchor(Anchors.startRoot)
            journey.prepare(app)
        }
        left.removeAll()
    }

    /// Every drum track of the open project, removed from the Timeline through its menu's "Delete" and the dialog's
    /// confirmation; the drum tracks are the ones with a Pads button in their header. A drum track is added at the end of
    /// the list, which on a phone lies below the screen (the list composes it all the same, so its header exists there):
    /// the list is swiped to its end first, through its middle (a lane takes horizontal drags only, a clip moves only
    /// after a long press; the overview strip, whose vertical drag zooms, is never touched), and only a header that lies
    /// on screen above the strip is used. With none this is a look at the Timeline's headers.
    private func removeDrumTracks(_ app: XCUIApplication) {
        for _ in 0..<Self.maxDrumTracks {
            guard app.anchor(Self.trackList).exists else { return }
            for _ in 0..<Self.listSwipes { swipeTrackListUp(app) }
            guard let index = (0..<Self.maxTracks).first(where: { onScreenInTrackList(app, Anchors.timelinePadsButton($0)) }) else { return }
            NSLog("TembraJourney: removing the drum track an earlier pass left at %d", index)
            app.tapFor("\(Self.trackMenuPrefix)\(index)", Self.trackMenuDelete)
            app.tapFor(Self.trackMenuDelete, Self.deleteConfirm)
            app.tapFor(Self.deleteConfirm, Self.deleteConfirm, gone: true)
        }
    }

    /// The element tagged `tag` on screen in the Timeline's track list, above the overview strip: the list is swiped up
    /// until it is. The drum track a pass adds is the list's last, below the screen on a phone.
    private func revealInTrackList(_ app: XCUIApplication, _ tag: String) {
        for _ in 0..<Self.listSwipes where !onScreenInTrackList(app, tag) { swipeTrackListUp(app) }
    }

    /// Whether `tag` lies whole in the track list's part of the screen, above the overview strip that covers its end.
    private func onScreenInTrackList(_ app: XCUIApplication, _ tag: String) -> Bool {
        let tracks = app.anchor(Self.trackList)
        let element = app.anchor(tag)
        guard tracks.exists, element.exists else { return false }
        let strip = app.anchor(Anchors.timelineOverview)
        let bottom = strip.exists ? min(strip.frame.minY, tracks.frame.maxY) : tracks.frame.maxY
        return element.frame.minY >= tracks.frame.minY && element.frame.maxY <= bottom
    }

    /// One swipe up through the middle of the track list: a lane takes horizontal drags only and a clip moves only after
    /// a long press, so the list scrolls; the overview strip, whose vertical drag zooms, is never touched.
    private func swipeTrackListUp(_ app: XCUIApplication) {
        let tracks = app.anchor(Self.trackList)
        guard tracks.exists else { return }
        tracks.swipeUp()
        Self.settle()
    }

    // MARK: Steps

    /// Projects, the card `card`, the Timeline with its overviews built. An open starts the project's undo history anew.
    private func openFromLibrary(_ app: XCUIApplication, _ card: String) {
        app.tapFor(Anchors.navProjects, Anchors.projectsRoot)
        app.showProjectCard(card)
        app.tapFor(card, Anchors.projectsRoot, gone: true)
        let root = app.findAnchor(Anchors.timelineRoot)
        if root.value as? String == Anchors.timelineReadyState { return }
        let ready = NSPredicate(format: "value == %@", Anchors.timelineReadyState)
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: ready, object: root)], timeout: 10), .completed,
                       "the timeline's overviews were not ready within 10 s")
    }

    /// The steps of `sound` on show: the grid form shows every sound's row; the focus form shows the selected sound's,
    /// so its pad is tapped unless its steps already show (a tap on a pad also plays it).
    private func showSound(_ app: XCUIApplication, _ sound: String, grid: Bool) {
        if grid || app.anchor(Anchors.padsStep(sound, 0)).exists { return }
        app.tapFor(Anchors.padsSound(sound), Anchors.padsStep(sound, 0))
    }

    /// The frames of `sound`'s steps of the bar on show, gathered into the lines the form lays them out in.
    private func lines(_ app: XCUIApplication, _ sound: String) -> [[CGRect]] {
        var lines: [[CGRect]] = []
        for step in 0..<Self.stepsPerBar {
            let frame = app.frameAtRest(Anchors.padsStep(sound, step))
            if let last = lines.last?.last, abs(last.midY - frame.midY) < frame.height / 2 {
                lines[lines.count - 1].append(frame)
            } else {
                lines.append([frame])
            }
        }
        return lines
    }

    /// One stroke along each line, from its first step's centre to its last's: a paint (spec FR-038) that turns every
    /// step it crosses to what the first one became.
    private func paint(_ app: XCUIApplication, lines: [[CGRect]]) {
        for line in lines {
            guard let first = line.first, let last = line.last else { continue }
            drag(app, from: CGPoint(x: first.midX, y: first.midY), by: CGVector(dx: last.midX - first.midX, dy: last.midY - first.midY),
                 seconds: Self.strokeSeconds)
        }
    }

    /// The control `tag`: in the controls row where the window has the room for it, or in the sheet its overflow entry
    /// (`pads.overflow.<id>`) opens, which is closed again after `use` with a tap on its scrim, halfway between the
    /// screen's top and the sheet's title (a Material modal sheet: its tagged element reports the popup's whole window,
    /// so a point read from its frame lands in the status bar, where neither a tap nor a drag reaches the app).
    private func withControl(_ app: XCUIApplication, _ id: String, _ tag: String, _ use: () -> Void) {
        if app.anchor(Self.controlPrefix + id).exists {
            use()
            return
        }
        app.tapFor(Anchors.padsOverflow, Self.overflowEntryPrefix + id)
        app.tapFor(Self.overflowEntryPrefix + id, tag)
        use()
        let sheet = app.anchor(Self.overflowSheet)
        if sheet.exists {
            let title = app.frameAtRest(Self.overflowSheetTitle)
            app.screenPoint(title.midX, max(title.minY / 2, Self.belowStatusBar)).tap()
            let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: sheet)
            XCTAssertEqual(XCTWaiter.wait(for: [gone], timeout: Anchors.timeout), .completed, "the control's sheet did not close")
        }
    }

    /// The swing's stepper dragged 50 % to the right (2 pt a percent) and back again, a second each way: two undo steps.
    private func swing50AndBack(_ app: XCUIApplication) {
        let field = app.frameAtRest(Anchors.padsSwing)
        let from = CGPoint(x: field.midX - Self.swingDrag / 2, y: field.midY)
        drag(app, from: from, by: CGVector(dx: Self.swingDrag, dy: 0), seconds: 1)
        Self.settle()
        drag(app, from: from.offset(dx: Self.swingDrag), by: CGVector(dx: -Self.swingDrag, dy: 0), seconds: 1)
        Self.settle()
    }

    /// Step 13 on the Timeline, the project still playing: the first pattern clip selected, its handle dragged two bars
    /// to the left and back (the bar's width read from the clip's own: its name says its length in bars), the clip
    /// duplicated through the overflow, and the copy, or the first clip where the copy lies off screen, opened with a
    /// double tap, which shows Pads again.
    private func onTimeline(_ app: XCUIApplication) {
        revealInTrackList(app, Anchors.timelinePatternClipFirst)
        let clip = app.findAnchor(Anchors.timelinePatternClipFirst)
        let frame = app.frameAtRest(clip, Anchors.timelinePatternClipFirst)
        let bars = Self.bars(in: clip.label)
        app.screenPoint(frame.midX, frame.midY).tap()
        let handle = app.anchor(Anchors.timelinePatternHandle)
        if let bars, bars > 2, handle.waitForExistence(timeout: 1) {
            let barWidth = frame.width / CGFloat(bars)
            let start = app.frameAtRest(handle, Anchors.timelinePatternHandle)
            drag(app, from: CGPoint(x: start.midX, y: start.midY), by: CGVector(dx: -2 * barWidth, dy: 0), seconds: 1)
            let back = app.frameAtRest(handle, Anchors.timelinePatternHandle)
            drag(app, from: CGPoint(x: back.midX, y: back.midY), by: CGVector(dx: 2 * barWidth, dy: 0), seconds: 1)
        } else {
            NSLog("TembraJourney: the pattern clip's handle is not on show (%@): its drag is left out of this pass", clip.label)
        }
        app.tapFor(Anchors.timelineOverflowButton, Anchors.timelineOverflowDuplicate)
        app.tapFor(Anchors.timelineOverflowDuplicate, Anchors.timelineOverflowDuplicate, gone: true)
        let copy = app.anchor(Anchors.timelinePatternClip(1))
        if copy.waitForExistence(timeout: 1) && copy.isHittable {
            copy.doubleTap()
        } else {
            NSLog("TembraJourney: the copy lies off screen; the first clip is opened instead")
            clip.doubleTap()
        }
        app.findAnchor(Anchors.padsSteps)
    }

    /// The device turned once and back: the grid form gives way to the form the other orientation shows, then returns.
    private func turnAcrossTheForms(_ app: XCUIApplication) {
        let device = XCUIDevice.shared
        let held = device.orientation
        device.orientation = held.isLandscape ? .portrait : .landscapeLeft
        Self.settle()
        app.findAnchor(Anchors.padsRoot)
        device.orientation = held.isLandscape ? held : .portrait
        Self.settle()
    }

    /// Undo on `tag`'s toolbar until the button disables or goes (Pads shows its empty state once the drum track's
    /// addition is undone).
    private func undoAll(_ app: XCUIApplication, _ tag: String) {
        for _ in 0..<Self.maxUndoSteps {
            let undo = app.anchor(tag)
            guard undo.exists, undo.isEnabled else { return }
            undo.tap()
            Thread.sleep(forTimeInterval: 0.15)
        }
    }

    private func pauseIfPlaying(_ app: XCUIApplication) {
        let play = app.findAnchor(Anchors.transportPlay)
        if play.label == Self.pauseLabel { play.tap() }
    }

    /// A tap on the play button and the wait for it to say what the tap was for (see `EffectsJourney.turnPlay`).
    private func turnPlay(_ app: XCUIApplication, playing: Bool, file: StaticString = #filePath, line: UInt = #line) {
        let play = app.findAnchor(Anchors.transportPlay, file: file, line: line)
        play.tap()
        let deadline = Date().addingTimeInterval(Anchors.resultTimeout)
        while (play.label == Self.pauseLabel) != playing && Date() < deadline {
            Thread.sleep(forTimeInterval: Anchors.stillPause)
        }
        XCTAssertEqual(play.label == Self.pauseLabel, playing,
                       "the transport did not \(playing ? "start" : "pause") after a tap on its play button", file: file, line: line)
    }

    /// One bar at the tempo the toolbar shows (`pads.toolbar.tempo`, "124 BPM"), in 4/4; the demo's 124 when unread.
    private func barSeconds(_ app: XCUIApplication) -> TimeInterval {
        let tempo = app.anchor(Anchors.padsTempo)
        let text = tempo.exists ? tempo.label : ""
        let digits = text.split(whereSeparator: { !$0.isNumber }).compactMap { Int($0) }.first { (20...400).contains($0) }
        return 4 * 60 / Double(digits ?? Self.demoBpm)
    }

    /// The measurement build's developer control (`devtools.writeHealth`), while the phase's project still plays.
    private func writeHealth(_ app: XCUIApplication) {
        let control = app.anchor(Anchors.devtoolsWriteHealth)
        XCTAssertTrue(control.waitForExistence(timeout: 5), "no 'write engine health' control: not a measurement build")
        control.tap()
        Self.settle()
    }

    /// A press-and-drag from a screen point over about `seconds`.
    private func drag(_ app: XCUIApplication, from start: CGPoint, by offset: CGVector, seconds: TimeInterval) {
        let distance = max(abs(offset.dx), abs(offset.dy))
        guard distance >= 1 else { return }
        let velocity = XCUIGestureVelocity(rawValue: Double(distance / CGFloat(seconds)))
        let from = app.screenPoint(start.x, start.y)
        from.press(forDuration: 0.05, thenDragTo: from.withOffset(offset), withVelocity: velocity, thenHoldForDuration: 0)
    }

    /// The length a pattern clip's name gives: "…, bar 1, 16 bars".
    private static func bars(in label: String) -> Int? {
        guard let range = label.range(of: #"(\d+) bars"#, options: .regularExpression) else { return nil }
        return Int(label[range].split(separator: " ").first ?? "")
    }

    private static func settle() { Thread.sleep(forTimeInterval: 0.6) }

    private static let kick = "kick"
    private static let closedHat = "closedHat"
    private static let kickSteps = [0, 2, 4, 6, 8, 10, 12, 14]
    /// Off-beats of the kick in the grid form, of the full hat row in the focus form: added and removed, or the reverse.
    private static let editSteps = [1, 5, 9, 13]
    private static let levelSteps = [0, 4, 8]
    /// Each kit once, the one the drum track starts with last, so the pass leaves the kit as it found it.
    private static let kits = ["vintage", "electro", "lofi", "studio"]
    private static let beat = 0
    private static let stepsPerBar = 16
    private static let passes = 8
    private static let demoBpm = 124

    private static let swingId = "swing"
    private static let lengthId = "length"
    private static let beatsId = "beats"
    /// 2 pt a percent (`SwingStepper`): 50 %.
    private static let swingDrag: CGFloat = 100
    private static let strokeSeconds: TimeInterval = 0.4

    private static let loadSeconds: TimeInterval = 30
    /// A stroke on the kick's row every two seconds: on, off, on…
    private static let loadStrokeSeconds: TimeInterval = 2
    private static let loadCardTimeout: TimeInterval = 30

    private static let maxUndoSteps = 80
    private static let maxTracks = 12
    private static let maxDrumTracks = 4
    private static let pauseLabel = "Pause"

    /// The grid form's root (`PadsTestTags.FORM_GRID`).
    private static let formGrid = "pads.form.grid"
    /// A control's place in the controls row (`PadsTestTags.control`), its overflow entry and the entry's sheet.
    private static let controlPrefix = "pads.control."
    private static let overflowEntryPrefix = "pads.overflow."
    private static let overflowSheet = "pads.overflowSheet"
    private static let overflowSheetTitle = "pads.overflowSheet.title"
    /// Below a phone's status bar and the Dynamic Island, on the scrim above any sheet.
    private static let belowStatusBar: CGFloat = 80
    /// The track list (`TimelineTestTags.TRACK_LIST`), a header's menu button (`TimelineTestTags.trackMenu`), the menu's
    /// "Delete" (`TrackMenu.MENU_DELETE`) and the dialog's confirmation (`DeleteTrackDialog`).
    private static let trackList = "timeline.tracks"
    private static let trackMenuPrefix = "timeline.track.menu."
    private static let listSwipes = 3
    private static let trackMenuDelete = "timeline.track.menu.delete"
    private static let deleteConfirm = "dialog.deleteTrack.confirm"
}

private extension CGPoint {
    func offset(dx: CGFloat = 0, dy: CGFloat = 0) -> CGPoint { CGPoint(x: x + dx, y: y + dy) }
}
