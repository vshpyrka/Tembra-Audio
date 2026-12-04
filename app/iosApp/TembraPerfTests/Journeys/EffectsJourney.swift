import XCTest

/// The effects journey (feature 013, contracts/perf-instrumentation.md "Journey `effects`", the same steps on both
/// platforms), in two phases that `EffectsPerfTests` measures as two tests.
///
/// `run`, the phase `effects`: open Projects, open the demo from its card, play; the first track's "…" → "Effects"
/// (`timeline.rackOpen`); add a Distortion (`timeline.effectAdd`), turn its Drive knob up by 60 pt and back over a
/// second each way (`timeline.knobDrag`, `engine.settingApply`), tap Clip, then Tube (`timeline.curveGlide`); add a
/// Parametric EQ and drag its third node round a loop for two seconds (`timeline.curveDrag`; four drags of half a
/// second, XCUITest having no gesture through more than two points); add a Compressor and drag its threshold handle
/// left and back; add a Reverb and drag the ring's end out and back; add a Delay and drag its first echo across three
/// note values and back; move the Delay up and down again (`timeline.cardMove`); switch each effect off and on, then
/// the rack; Back; open the mixer, tap "FX" on the master strip (`timeline.masterRackOpen`), add a Compressor, Back,
/// close the mixer; undo until nothing is left (the document is the same across iterations); pause; skip to start.
///
/// `runLoad`, the phase `effects-load`: open the load project (eight tracks, 26 effects; built by the launch that
/// carried `--tembra-effects-load=1`) from its card, play, open the first track's effects, open its equaliser, pause,
/// skip to the start and play again (the loops are 31 s long, and a seek while playing would be counted as
/// starvation), drag the second node out and back for thirty seconds, pause. The drags return the node to where it
/// stood, so the document holds the same values after every iteration; `reopenDemo` then puts the demo back as the
/// open project, outside the measurement.
///
/// **Repeatable.** A pass that dies half-way leaves effects on the demo, and the cards are addressed by place. So each
/// phase first puts things as it needs them (`prepare`, `prepareLoad`): once per journey, before the first pass's
/// measurement starts, and again after a pass that did not end; and after a test that failed its class clears what
/// the pass left (`noteIfUnfinished`, `leaveUnfinished`), so the classes after it (the cold launches among them) find
/// the demo as a good pass leaves it. Every pass begins right after a launch, with the Timeline in front and nothing
/// over it.
///
/// **Taps wait for rest.** On a compact window one card is open at a time, so each added card is the open one; the
/// journey waits for the card's plot before it touches the card. The rack stands in a screen that scrolls (the track
/// settings, the master's screen; the track list around the inline row on an expanded window), so every control of a
/// rack is brought inside what shows (`reveal`) and then tapped or dragged at its place on the screen: a tap at a
/// point costs no element query. Every control is read at rest before it is touched, and a tap that opens or closes
/// something checks that it did (`tapFor`); see the note in `Anchors.swift`. The switches and chips are tapped at rest
/// and not read back: a reading costs a query each, and a switch that missed a tap costs the pass one undo step, not
/// its end state.
final class EffectsJourney {
    /// The launch argument that makes a debug or measurement build build the load project (`ContentView.swift`).
    static let loadArgument = "--tembra-effects-load=1"

    /// With true, each phase taps the measurement build's "write engine health" control while its project still plays
    /// and fails without one: `EffectsHealthPass`, after which the pipeline pulls `engine-health.json`.
    let writesHealth: Bool

    /// Whether the demo is known to stand as `run` needs it: after `prepare`, or a pass of this journey that ended well.
    private var demoReady = false
    /// The same for the load project and `runLoad`.
    private var loadReady = false
    /// The phase a pass has begun and not ended: what `leaveIfUnfinished` has to clear away.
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

        // 1. Projects, the demo, play.
        openFromLibrary(app, Anchors.projectsCardDemo)
        playFromStart(app)
        // 2. The first track's "…" → "Effects".
        openTrackEffects(app)
        let host = Host(app)

        // 3. A Distortion: Drive up and back, Clip, then Tube.
        addEffect(app, host, Self.distortion, place: 0)
        // Both turns start on the knob, which stays where it is: a drag begun where the first one ended would start
        // above the dial, on the chips, and scroll the screen (the simulator's first run, 2026-11-23).
        let knob = host.reveal(Anchors.effectsKnob(0, Self.drive))
        drag(app, from: knob.centre, by: CGVector(dx: 0, dy: -Self.knobTurn), seconds: 1)
        drag(app, from: knob.centre, by: CGVector(dx: 0, dy: Self.knobTurn), seconds: 1)
        host.tap(Anchors.effectsChip(0, Self.clip))
        host.tap(Anchors.effectsChip(0, Self.tube))

        app.keepPlaying()
        // 4. A Parametric EQ: its third node round a loop for two seconds, back to where it stood.
        addEffect(app, host, Self.eq, place: 1)
        let node = host.reveal(Anchors.effectsHandle(1, Self.thirdNode)).centre
        let side = Self.loopSide
        drag(app, from: node, by: CGVector(dx: side, dy: 0), seconds: 0.5)
        drag(app, from: node.offset(dx: side), by: CGVector(dx: 0, dy: -side), seconds: 0.5)
        drag(app, from: node.offset(dx: side, dy: -side), by: CGVector(dx: -side, dy: 0), seconds: 0.5)
        drag(app, from: node.offset(dy: -side), by: CGVector(dx: 0, dy: side), seconds: 0.5)

        // 5. A Compressor: its threshold handle left and back.
        addEffect(app, host, Self.compressor, place: 2)
        dragHandleAndBack(app, host, place: 2, handle: Self.threshold, share: -Self.thresholdShare)

        app.keepPlaying()
        // 6. A Reverb: the ring's end out and back.
        addEffect(app, host, Self.reverb, place: 3)
        dragHandleAndBack(app, host, place: 3, handle: Self.decay, share: Self.decayShare)

        // 7. A Delay: its first echo across three note values and back; then the Delay up and down again.
        addEffect(app, host, Self.delay, place: 4)
        dragHandleAndBack(app, host, place: 4, handle: Self.time, share: -Self.threeNotesShare)
        chooseInCardMenu(app, host, place: 4, entry: Self.moveUp)
        chooseInCardMenu(app, host, place: 3, entry: Self.moveDown)

        app.keepPlaying()
        // 8. Each effect off and on; the rack off and on.
        for place in 0..<Self.trackEffects { host.tap(Anchors.effectsCardOn(place), times: 2) }
        host.tap(Anchors.effectsRackOn, times: 2)

        // 9. Back; the mixer; "FX" on the master strip; a Compressor; Back; the mixer closed. The "FX" button stands
        // in the toggles' row, which every form of the sheet shows, the half sheet a phone opens included: the sheet's
        // height is left alone (the mixer's journey raises it for the pan knob only).
        closeTrackEffects(app, host)
        toggleMixer(app, open: true)
        openMasterEffects(app)
        addEffect(app, Host(app), Self.compressor, place: 0)
        closeMasterEffects(app)
        closeMixerIfOpen(app)

        // 10. Undo until nothing is left; pause; skip to start.
        undoAll(app)
        if writesHealth { writeHealth(app) }
        pauseIfPlaying(app)
        app.tapFound(Anchors.transportSkipStart)

        unfinished = nil
        demoReady = true
    }

    func runLoad(_ app: XCUIApplication) {
        prepareLoad(app)
        loadReady = false
        unfinished = .load

        openFromLibrary(app, Anchors.projectsCardEffectsLoad)
        playFromStart(app)
        openTrackEffects(app)
        let host = Host(app)
        // The first track's rack is an equaliser, a compressor and a reverb; a compact window shows them collapsed.
        if !app.anchor(Anchors.effectsPlot(0)).waitForExistence(timeout: 1) {
            host.tap(Anchors.effectsCardHeader(0), for: Anchors.effectsPlot(0))
            Self.settle()
        }
        let reach = host.reveal(Anchors.effectsPlot(0)).width * Self.loadShare
        let node = host.reveal(Anchors.effectsHandle(0, Self.secondNode)).centre
        // The loops are 31 s long: from the start again, so that all eight sound for the whole of the drag. Paused for
        // it: a seek while the project plays leaves every clip dry for the callbacks its reader needs to arrive at the
        // new place (feature 009's seek), and the starvation counter, which this phase exists to read at zero (SC-005),
        // counts each of them: 8 to 48 a pass on the Pixel 6 Pro (2026-11-29), all within a second of that seek and
        // none in the thirty seconds after it. A seek while stopped is primed before Play is answered.
        turnPlay(app, playing: false)
        app.tapFound(Anchors.transportSkipStart)
        turnPlay(app, playing: true)
        let until = Date().addingTimeInterval(Self.loadDragSeconds)
        while Date() < until {
            drag(app, from: node, by: CGVector(dx: reach, dy: 0), seconds: 0.5)
            drag(app, from: node.offset(dx: reach), by: CGVector(dx: -reach, dy: 0), seconds: 0.5)
        }
        if writesHealth { writeHealth(app) }
        pauseIfPlaying(app)

        unfinished = nil
        loadReady = true
    }

    /// Whether the launch built the load project: opens Projects, waits for the project's card (the first launch after
    /// an install imports its eight loops) and returns to the Timeline, where every journey starts. Never part of a
    /// measurement.
    func loadProjectIsBuilt(_ app: XCUIApplication) -> Bool {
        app.tapFor(Anchors.navProjects, Anchors.projectsRoot)
        let card = app.anchor(Anchors.projectsCardEffectsLoad)
        var found = card.waitForExistence(timeout: Self.loadCardTimeout)
        if !found {
            // The grid composes the cards on screen only: one look below them before the answer is no.
            let grid = app.anchor(Anchors.projectsGrid)
            if grid.exists { grid.swipeUp(); found = card.waitForExistence(timeout: 2); grid.swipeDown() }
        }
        app.tapFor(Anchors.navTimeline, Anchors.timelineRoot)
        return found
    }

    /// The demo as the open project again, as every journey before this one left it: the app reopens the last project
    /// at launch, and the tests that follow (the cold launches among them) start on the demo. After the load phase's
    /// measurement.
    func reopenDemo(_ app: XCUIApplication) {
        if app.anchor(Anchors.effectsSection).exists { closeTrackEffects(app, nil) }
        openFromLibrary(app, Anchors.projectsCardDemo)
    }

    // MARK: Before a first pass, after a failed one

    /// The demo as `run` needs it, whatever an earlier pass or an earlier run left behind: the demo open and stopped,
    /// no effect on its first track and none on the master. Each effect found is removed through its card's menu, as
    /// a user would. `run` then opens the demo from its card again, and an open starts the undo history anew, so these
    /// removals are not among what the pass undoes at its end. Called right after a launch and before a pass's
    /// measurement starts; does nothing once the journey knows the demo stands so.
    func prepare(_ app: XCUIApplication) {
        if demoReady { return }
        closeWhatALaunchKeeps(app)
        openFromLibrary(app, Anchors.projectsCardDemo)
        pauseIfPlaying(app)
        openTrackEffects(app)
        removeEveryEffect(app)
        closeTrackEffects(app, nil)
        toggleMixer(app, open: true)
        openMasterEffects(app)
        removeEveryEffect(app)
        closeMasterEffects(app)
        closeMixerIfOpen(app)
        demoReady = true
    }

    /// The load project as `runLoad` needs it: stopped, and the first track's equaliser at the preset the seeder gave
    /// it (`EffectsLoadProject`: the type's first after "Default"), which puts back a node that a drag cut short left
    /// off its place. Called right after a launch and before a pass's measurement starts.
    func prepareLoad(_ app: XCUIApplication) {
        if loadReady { return }
        closeWhatALaunchKeeps(app)
        openFromLibrary(app, Anchors.projectsCardEffectsLoad)
        pauseIfPlaying(app)
        openTrackEffects(app)
        let host = Host(app)
        host.tap(Anchors.effectsCardMenu(0), for: Anchors.effectsCardMenuEntry(0, Self.presets))
        app.tapFor(Anchors.effectsCardMenuEntry(0, Self.presets), Anchors.effectsCardPreset(0, Self.loadPreset))
        app.tapFor(Anchors.effectsCardPreset(0, Self.loadPreset), Anchors.effectsCardPreset(0, Self.loadPreset), gone: true)
        Self.settle()
        closeTrackEffects(app, host)
        loadReady = true
    }

    /// The journeys whose test stopped inside a pass, until `leaveUnfinished` has cleared up after them.
    private static var left: [EffectsJourney] = []

    /// From a test's `tearDown`: notes a journey whose pass did not end. A failed assertion stops a test where it
    /// stands, and XCTest lets a stopped test drive the app no further: the first event its `tearDown` sent, the
    /// app's termination, ended the `tearDown` (the simulator, 2026-11-26). So the clearing waits for the class's own
    /// `tearDown`, which belongs to no test.
    func noteIfUnfinished() {
        if unfinished != nil { Self.left.append(self) }
    }

    /// From a test class's `tearDown`, after its last test: for each journey noted, a launch puts the Timeline in
    /// front with nothing over it, whatever menu or screen the pass stopped on, and the phase's own preparation
    /// clears what the pass left, so the classes that follow find the demo as a good pass leaves it. A launch starts
    /// the undo history anew, so what was added is removed through the cards' menus.
    static func leaveUnfinished() {
        guard !left.isEmpty else { return }
        let app = XCUIApplication()
        app.launchArguments = ["-perf"]
        for journey in left {
            guard let phase = journey.unfinished else { continue }
            journey.unfinished = nil
            journey.demoReady = false
            journey.loadReady = false
            app.terminate()
            app.launch()
            app.findAnchor(Anchors.startRoot)
            switch phase {
            case .demo:
                journey.prepare(app)
            case .load:
                journey.prepareLoad(app)
                journey.openFromLibrary(app, Anchors.projectsCardDemo)
            }
        }
        left.removeAll()
    }

    /// What a launch brings back with the Timeline: the mixer sheet, when it was open. (A menu, a picker and the
    /// nested screens are gone with the process.)
    private func closeWhatALaunchKeeps(_ app: XCUIApplication) {
        app.findAnchor(Anchors.timelineRoot)
        closeMixerIfOpen(app)
    }

    /// Every effect of the rack on show, removed through its card's menu; the next card takes the first place.
    private func removeEveryEffect(_ app: XCUIApplication) {
        let host = Host(app)
        for removed in 0..<Self.maxEffects {
            guard app.anchor(Anchors.effectsCard(0)).exists else {
                if removed > 0 { NSLog("TembraJourney: removed %d effect(s) an earlier pass left on this rack", removed) }
                return
            }
            chooseInCardMenu(app, host, place: 0, entry: Self.remove)
        }
    }

    private func pauseIfPlaying(_ app: XCUIApplication) {
        let play = app.findAnchor(Anchors.transportPlay)
        if play.label == Self.pauseLabel { play.tap() }
    }

    /// A tap on the play button and the wait for it to say what the tap was for: it is named for what its next tap
    /// does, "Pause" while the project plays. Fails the journey loudly when the transport does not follow.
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

    // MARK: Steps

    /// Projects, the card `card`, the Timeline with its overviews built. An open starts the project's undo history anew.
    private func openFromLibrary(_ app: XCUIApplication, _ card: String) {
        app.tapFor(Anchors.navProjects, Anchors.projectsRoot)
        app.showProjectCard(card)
        app.tapFor(card, Anchors.projectsRoot, gone: true)
        waitReady(app)
    }

    /// From the start: the playhead stays where the last iteration paused, and a start in the project's last seconds is refused.
    private func playFromStart(_ app: XCUIApplication) {
        app.tapAtRest(Anchors.transportSkipStart)
        app.tapFound(Anchors.transportPlay)
    }

    private func waitReady(_ app: XCUIApplication) {
        let root = app.findAnchor(Anchors.timelineRoot)
        if root.value as? String == Anchors.timelineReadyState { return }
        let ready = NSPredicate(format: "value == %@", Anchors.timelineReadyState)
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: ready, object: root)], timeout: 10), .completed,
                       "the timeline's overviews were not ready within 10 s")
    }

    /// The first track's menu → "Effects": the track's settings at their rack, a screen or the inline row.
    private func openTrackEffects(_ app: XCUIApplication) {
        app.tapFor(Anchors.timelineTrackMenuFirst, Anchors.timelineTrackEffects)
        app.tapFor(Anchors.timelineTrackEffects, Anchors.effectsSection)
        Self.settle()
    }

    /// Back from a track's rack: the settings screen's back button, which stands above what scrolls, or the inline
    /// row's collapse control, which scrolls with the row (`host`, read here when the caller holds none).
    private func closeTrackEffects(_ app: XCUIApplication, _ host: Host?) {
        if app.anchor(Anchors.trackSettingsRoot).exists {
            app.tapFor(Anchors.timelineSettingsClose, Anchors.effectsSection, gone: true)
        } else {
            (host ?? Host(app)).tap(Anchors.timelineSettingsClose, for: Anchors.effectsSection, gone: true)
        }
        app.findAnchor(Anchors.timelineRoot)
    }

    /// "FX" on the master strip → the master's screen. The sheet has just slid up, or the Timeline has just come back
    /// from a nested screen: the button is tapped once it stands still.
    private func openMasterEffects(_ app: XCUIApplication) {
        app.tapFor(Anchors.mixerMasterFx, Anchors.masterEffectsRoot)
        app.findAnchor(Anchors.effectsSection)
        Self.settle()
    }

    private func closeMasterEffects(_ app: XCUIApplication) {
        app.tapFor(Anchors.masterEffectsClose, Anchors.masterEffectsRoot, gone: true)
        app.findAnchor(Anchors.timelineRoot)
    }

    /// "Add effect" → `type`; then the new card's plot at `place`, which its host brings into view once the card has grown.
    private func addEffect(_ app: XCUIApplication, _ host: Host, _ type: String, place: Int) {
        host.tap(Anchors.effectsAdd, for: Anchors.effectsPicker(type))
        app.tapFor(Anchors.effectsPicker(type), Anchors.effectsPlot(place))
        Self.settle()
    }

    /// The card's menu button at `place`, then the row `entry` of the menu it opens; the rack then moves or closes a card.
    private func chooseInCardMenu(_ app: XCUIApplication, _ host: Host, place: Int, entry: String) {
        let row = Anchors.effectsCardMenuEntry(place, entry)
        host.tap(Anchors.effectsCardMenu(place), for: row)
        app.tapFor(row, row, gone: true)
        Self.settle()
    }

    /// Drags the handle `handle` of the card at `place` sideways by `share` of its plot's width (negative to the left)
    /// over half a second, then back to where it stood over another: two gestures, so two undo steps. The handle is
    /// found again for the way back: one that rides its curve (the compressor's threshold on the knee) has moved up or
    /// down as well, farther than its 44 pt box reaches (the simulator's first run, 2026-11-23).
    private func dragHandleAndBack(_ app: XCUIApplication, _ host: Host, place: Int, handle: String, share: CGFloat) {
        let distance = host.reveal(Anchors.effectsPlot(place)).width * share
        let tag = Anchors.effectsHandle(place, handle)
        let at = host.reveal(tag).centre
        drag(app, from: at, by: CGVector(dx: distance, dy: 0), seconds: 0.5)
        let moved = app.frameAtRest(tag).centre
        drag(app, from: moved, by: CGVector(dx: at.x - moved.x, dy: 0), seconds: 0.5)
    }

    /// The Mixer control, in the toolbar on a wide bar and in the overflow menu on a compact one, tapped at rest (the
    /// Timeline may just have come back from a nested screen) until the sheet is `open` or gone.
    private func toggleMixer(_ app: XCUIApplication, open: Bool) {
        if app.anchor(Anchors.timelineMixer).exists {
            app.tapFor(Anchors.timelineMixer, Anchors.mixerSheet, gone: !open)
        } else {
            app.tapFor(Anchors.timelineOverflowButton, Anchors.timelineOverflowMixer)
            app.tapFor(Anchors.timelineOverflowMixer, Anchors.mixerSheet, gone: !open)
        }
    }

    private func closeMixerIfOpen(_ app: XCUIApplication) {
        let sheet = app.anchor(Anchors.mixerSheet)
        if sheet.exists || sheet.waitForExistence(timeout: 1) { toggleMixer(app, open: false) }
    }

    /// Undo on the Timeline's toolbar until the button disables. The journey makes thirty-four steps (six adds, the
    /// knob's two turns, two chips, the node's four drags, three handles there and back, two moves, twelve switches):
    /// that many taps at the button's place, which cost no element query, then one look at the button, and further
    /// taps only while it is still available. A tap on the disabled button does nothing.
    private func undoAll(_ app: XCUIApplication) {
        let undo = app.findAnchor(Anchors.timelineUndo)
        let frame = app.frameAtRest(undo, Anchors.timelineUndo)
        let point = app.screenPoint(frame.midX, frame.midY)
        for _ in 0..<Self.undoSteps {
            point.tap()
            Thread.sleep(forTimeInterval: 0.15)
        }
        for _ in 0..<Self.undoSteps where undo.exists && undo.isEnabled { point.tap() }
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

    /// The time a card takes to grow, close or travel to its place (the motion token's standard time) and its host to
    /// scroll to it, before frames are read.
    private static func settle() { Thread.sleep(forTimeInterval: 0.6) }

    // MARK: The rack's host

    /// What scrolls the rack on show, and where it shows it: between the screen's header row (the master's screen, the
    /// track settings screen) or the Timeline's ruler (the inline row) and the transport bar. Read once per screen.
    private struct Host {
        let app: XCUIApplication
        let top: CGFloat
        let bottom: CGFloat

        init(_ app: XCUIApplication) {
            self.app = app
            let above: XCUIElement
            if app.anchor(Anchors.masterEffectsRoot).exists {
                above = app.anchor(Anchors.masterEffectsClose)
            } else if app.anchor(Anchors.trackSettingsRoot).exists {
                above = app.anchor(Anchors.timelineSettingsClose)
            } else {
                above = app.anchor(Anchors.timelineRuler)
            }
            top = above.frame.maxY
            bottom = app.findAnchor(Anchors.transportPlay).frame.minY - EffectsJourney.barInset
        }

        /// The frame of the anchor `tag` once all of it shows and it stands still: the host is scrolled, by a held
        /// drag along its page margin (where no knob, handle or slider takes the drag), until the control's centre is
        /// as near the middle of what shows as the content allows; then the frame is read until two readings agree
        /// (a card may still be growing, closing or travelling). Fails the journey loudly when the control never shows.
        func reveal(_ tag: String, file: StaticString = #filePath, line: UInt = #line) -> CGRect {
            let element = app.findAnchor(tag, file: file, line: line)
            var frame = element.frame
            for _ in 0..<EffectsJourney.maxScrolls {
                if frame.minY >= top && frame.maxY <= bottom { break }
                let middle = (top + bottom) / 2
                let span = (bottom - top) * 0.7
                let wanted = max(-span, min(span, frame.midY - middle))
                // Past the touch slop, which moves nothing.
                let distance = wanted + (wanted < 0 ? -EffectsJourney.slop : EffectsJourney.slop)
                let from = app.screenPoint(EffectsJourney.marginX, middle + distance / 2)
                from.press(forDuration: 0.05, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -distance)),
                           withVelocity: XCUIGestureVelocity(rawValue: 600), thenHoldForDuration: 0.2)
                // A drag past the end of the content springs back when it is let go: the frame is read at rest (the
                // first run on the simulator tapped 29 pt off a button it had read while the screen was still settling).
                Thread.sleep(forTimeInterval: EffectsJourney.scrollRest)
                let moved = element.frame
                if abs(moved.midY - frame.midY) < 1 { frame = moved; break }
                frame = moved
            }
            frame = app.frameAtRest(element, tag, first: frame, file: file, line: line)
            XCTAssertTrue(frame.midY > top && frame.midY < bottom, "perf anchor '\(tag)' could not be scrolled into view", file: file, line: line)
            return frame
        }

        /// `reveal`, then `times` taps at the control's centre.
        func tap(_ tag: String, times: Int = 1, file: StaticString = #filePath, line: UInt = #line) {
            let centre = reveal(tag, file: file, line: line).centre
            let point = app.screenPoint(centre.x, centre.y)
            for index in 0..<times {
                if index > 0 { Thread.sleep(forTimeInterval: 0.3) }
                point.tap()
            }
        }

        /// `reveal`, a tap, and the wait for what the tap is for (`XCUIApplication.tapFor`).
        func tap(_ tag: String, for result: String, gone: Bool = false, file: StaticString = #filePath, line: UInt = #line) {
            app.tapFor(tag, result, gone: gone, place: { reveal(tag, file: file, line: line) }, file: file, line: line)
        }
    }

    // MARK: Values

    private static let knobTurn: CGFloat = 60
    private static let loopSide: CGFloat = 40
    /// A fifth of the plot's width: the threshold from −18 dB to about −30 dB.
    private static let thresholdShare: CGFloat = 0.2
    /// The ring's end from 1.8 s to about 3.5 s.
    private static let decayShare: CGFloat = 0.15
    /// From the quarter note past the dotted eighth and the quarter triplet to the eighth, in a project in 4/4.
    private static let threeNotesShare: CGFloat = 0.11
    private static let loadShare: CGFloat = 0.1
    private static let loadDragSeconds: TimeInterval = 30
    /// The first launch with the argument imports eight loops before the card shows.
    private static let loadCardTimeout: TimeInterval = 30
    /// The five effects a track's rack holds after step 7.
    private static let trackEffects = 5
    /// A rack holds eight effects.
    private static let maxEffects = 8
    /// The preset `EffectsLoadProject` gives its equalisers: the type's first after "Default".
    private static let loadPreset = 1
    /// The play button's name while the project plays (`TransportCopy.pause`).
    private static let pauseLabel = "Pause"
    private static let undoSteps = 34
    private static let maxScrolls = 6
    /// Inside the screens' 16 pt page margin.
    fileprivate static let marginX: CGFloat = 10
    /// The transport bar's own padding above its buttons.
    fileprivate static let barInset: CGFloat = 12
    fileprivate static let slop: CGFloat = 10
    fileprivate static let scrollRest: TimeInterval = 0.6

    // Wire names of the effect types, the handles and settings of contracts/effect-dsp.md, a card menu's rows.
    private static let distortion = "distortion"
    private static let eq = "eq"
    private static let compressor = "compressor"
    private static let reverb = "reverb"
    private static let delay = "delay"
    private static let drive = "drive"
    private static let clip = "clip"
    private static let tube = "tube"
    private static let thirdNode = "band3"
    private static let secondNode = "band2"
    private static let threshold = "threshold"
    private static let decay = "decay"
    private static let time = "time"
    private static let presets = "presets"
    private static let moveUp = "moveUp"
    private static let moveDown = "moveDown"
    private static let remove = "remove"
}

private extension CGRect {
    var centre: CGPoint { CGPoint(x: midX, y: midY) }
}

private extension CGPoint {
    func offset(dx: CGFloat = 0, dy: CGFloat = 0) -> CGPoint { CGPoint(x: x + dx, y: y + dy) }
}
