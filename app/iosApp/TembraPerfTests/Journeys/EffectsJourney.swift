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
/// carried `--tembra-effects-load=1`) from its card, play, open the first track's effects, open its equaliser and drag
/// the second node out and back for thirty seconds, pause. The drags return the node to where it stood, so the
/// document holds the same values after every iteration; `reopenDemo` then puts the demo back as the open project,
/// outside the measurement.
///
/// On a compact window one card is open at a time, so each added card is the open one; the journey waits for the
/// card's plot before it touches the card. The rack stands in a screen that scrolls (the track settings, the master's
/// screen; the track list around the inline row on an expanded window), so every control of a rack is brought inside
/// what shows (`reveal`) and then tapped or dragged at its place on the screen: a tap at a point costs no element
/// query, where each query of the Compose tree costs about a second on a phone.
struct EffectsJourney {
    /// The launch argument that makes a debug or measurement build build the load project (`ContentView.swift`).
    static let loadArgument = "--tembra-effects-load=1"

    /// With true, each phase taps the measurement build's "write engine health" control while its project still plays
    /// and fails without one: `EffectsHealthPass`, after which the pipeline pulls `engine-health.json`.
    var writesHealth = false

    func run(_ app: XCUIApplication) {
        // 1. Projects, the demo, play.
        openProject(app, Anchors.projectsCardDemo)
        // 2. The first track's "…" → "Effects".
        openTrackEffects(app)
        // The cards are addressed by place from 0: an effect an earlier, broken run left behind would shift them all.
        XCTAssertFalse(app.anchor(Anchors.effectsCard(0)).exists,
                       "the demo's first track already holds effects: the journey needs the demo as a fresh install leaves it")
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

        // 6. A Reverb: the ring's end out and back.
        addEffect(app, host, Self.reverb, place: 3)
        dragHandleAndBack(app, host, place: 3, handle: Self.decay, share: Self.decayShare)

        // 7. A Delay: its first echo across three note values and back; then the Delay up and down again.
        addEffect(app, host, Self.delay, place: 4)
        dragHandleAndBack(app, host, place: 4, handle: Self.time, share: -Self.threeNotesShare)
        host.tap(Anchors.effectsCardMenu(4))
        app.tapFound(Anchors.effectsCardMenuEntry(4, Self.moveUp))
        Self.settle()
        host.tap(Anchors.effectsCardMenu(3))
        app.tapFound(Anchors.effectsCardMenuEntry(3, Self.moveDown))
        Self.settle()

        // 8. Each effect off and on; the rack off and on.
        for place in 0..<Self.trackEffects { host.tap(Anchors.effectsCardOn(place), times: 2) }
        host.tap(Anchors.effectsRackOn, times: 2)

        // 9. Back; the mixer; "FX" on the master strip; a Compressor; Back; the mixer closed.
        closeTrackEffects(app, host)
        toggleMixer(app)
        app.findAnchor(Anchors.mixerSheet)
        // The master strip's "FX" button stands in the toggles' row: a tap on the handle raises a sheet that does not
        // show it yet, and the sheet goes back to that height before it closes, as in the mixer's journey.
        let raised = !app.anchor(Anchors.mixerMasterFx).waitForExistence(timeout: 1)
        if raised { app.tapFound(Anchors.mixerHandle); sleep(1) }
        app.tapFound(Anchors.mixerMasterFx)
        app.findAnchor(Anchors.masterEffectsRoot)
        app.findAnchor(Anchors.effectsSection)
        let master = Host(app)
        addEffect(app, master, Self.compressor, place: 0)
        app.tapFound(Anchors.masterEffectsClose)
        app.findAnchor(Anchors.timelineRoot)
        if app.anchor(Anchors.mixerSheet).waitForExistence(timeout: 1) {
            if raised, app.anchor(Anchors.mixerHandle).exists { app.tapFound(Anchors.mixerHandle); sleep(1) }
            toggleMixer(app)
            let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.anchor(Anchors.mixerSheet))
            XCTAssertEqual(XCTWaiter.wait(for: [gone], timeout: 5), .completed, "the mixer sheet did not close")
        }

        // 10. Undo until nothing is left; pause; skip to start.
        undoAll(app)
        if writesHealth { writeHealth(app) }
        app.tapFound(Anchors.transportPlay)
        app.tapFound(Anchors.transportSkipStart)
    }

    func runLoad(_ app: XCUIApplication) {
        openProject(app, Anchors.projectsCardEffectsLoad)
        openTrackEffects(app)
        let host = Host(app)
        // The first track's rack is an equaliser, a compressor and a reverb; a compact window shows them collapsed.
        if !app.anchor(Anchors.effectsPlot(0)).waitForExistence(timeout: 1) {
            host.tap(Anchors.effectsCardHeader(0))
            app.findAnchor(Anchors.effectsPlot(0))
            Self.settle()
        }
        let reach = host.reveal(Anchors.effectsPlot(0)).width * Self.loadShare
        let node = host.reveal(Anchors.effectsHandle(0, Self.secondNode)).centre
        // The loops are 31 s long: from the start again, so that all eight sound for the whole of the drag.
        app.tapFound(Anchors.transportSkipStart)
        let until = Date().addingTimeInterval(Self.loadDragSeconds)
        while Date() < until {
            drag(app, from: node, by: CGVector(dx: reach, dy: 0), seconds: 0.5)
            drag(app, from: node.offset(dx: reach), by: CGVector(dx: -reach, dy: 0), seconds: 0.5)
        }
        if writesHealth { writeHealth(app) }
        app.tapFound(Anchors.transportPlay)
    }

    /// Whether the launch built the load project: opens Projects, waits for the project's card (the first launch after
    /// an install imports its eight loops) and returns to the Timeline, where every journey starts. Never part of a
    /// measurement.
    func loadProjectIsBuilt(_ app: XCUIApplication) -> Bool {
        app.tapFound(Anchors.navProjects)
        app.findAnchor(Anchors.projectsRoot)
        let card = app.anchor(Anchors.projectsCardEffectsLoad)
        var found = card.waitForExistence(timeout: Self.loadCardTimeout)
        if !found {
            // The grid composes the cards on screen only: one look below them before the answer is no.
            let grid = app.anchor(Anchors.projectsGrid)
            if grid.exists { grid.swipeUp(); found = card.waitForExistence(timeout: 2); grid.swipeDown() }
        }
        app.tapFound(Anchors.navTimeline)
        app.findAnchor(Anchors.timelineRoot)
        return found
    }

    /// The demo as the open project again, as every journey before this one left it: the app reopens the last project
    /// at launch, and the tests that follow (the cold launches among them) start on the demo. After the load phase's
    /// measurement.
    func reopenDemo(_ app: XCUIApplication) {
        if app.anchor(Anchors.effectsSection).exists {
            let host = Host(app)
            closeTrackEffects(app, host)
        }
        app.tapFound(Anchors.navProjects)
        app.findAnchor(Anchors.projectsRoot)
        app.tapProjectCard(Anchors.projectsCardDemo)
        waitReady(app)
    }

    // MARK: Steps

    /// Projects, the card `card`, the Timeline with its overviews built, then play from the start.
    private func openProject(_ app: XCUIApplication, _ card: String) {
        app.tapFound(Anchors.navProjects)
        app.findAnchor(Anchors.projectsRoot)
        app.tapProjectCard(card)
        waitReady(app)
        // From the start: the playhead stays where the last iteration paused, and a start in the project's last seconds is refused.
        app.tapFound(Anchors.transportSkipStart)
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
        app.tapFound(Anchors.timelineTrackMenuFirst)
        app.tapFound(Anchors.timelineTrackEffects)
        app.findAnchor(Anchors.effectsSection)
        Self.settle()
    }

    /// Back from a track's rack: the settings screen's back button, which stands above what scrolls, or the inline
    /// row's collapse control, which scrolls with the row.
    private func closeTrackEffects(_ app: XCUIApplication, _ host: Host) {
        if app.anchor(Anchors.trackSettingsRoot).exists {
            app.tapFound(Anchors.timelineSettingsClose)
        } else {
            host.tap(Anchors.timelineSettingsClose)
        }
        app.findAnchor(Anchors.timelineRoot)
    }

    /// "Add effect" → `type`; then the new card's plot at `place`, which its host brings into view once the card has grown.
    private func addEffect(_ app: XCUIApplication, _ host: Host, _ type: String, place: Int) {
        host.tap(Anchors.effectsAdd)
        app.tapFound(Anchors.effectsPicker(type))
        app.findAnchor(Anchors.effectsPlot(place))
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
        let moved = app.anchor(tag).frame.centre
        drag(app, from: moved, by: CGVector(dx: at.x - moved.x, dy: 0), seconds: 0.5)
    }

    /// The Mixer control sits in the toolbar on a wide bar and in the overflow menu on a compact one.
    private func toggleMixer(_ app: XCUIApplication) {
        let button = app.anchor(Anchors.timelineMixer)
        if button.exists {
            button.tap()
        } else {
            app.tapFound(Anchors.timelineOverflowButton)
            app.tapFound(Anchors.timelineOverflowMixer)
        }
    }

    /// Undo on the Timeline's toolbar until the button disables. The journey makes thirty-four steps (six adds, the
    /// knob's two turns, two chips, the node's four drags, three handles there and back, two moves, twelve switches):
    /// that many taps at the button's place, which cost no element query, then one look at the button, and further
    /// taps only while it is still available. A tap on the disabled button does nothing.
    private func undoAll(_ app: XCUIApplication) {
        let undo = app.findAnchor(Anchors.timelineUndo)
        let frame = undo.frame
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

        /// The frame of the anchor `tag` once all of it shows: the host is scrolled, by a held drag along its page
        /// margin (where no knob, handle or slider takes the drag), until the control's centre is as near the middle
        /// of what shows as the content allows. Fails the journey loudly when the control never shows.
        func reveal(_ tag: String, file: StaticString = #filePath, line: UInt = #line) -> CGRect {
            let element = app.findAnchor(tag, file: file, line: line)
            var frame = element.frame
            for _ in 0..<EffectsJourney.maxScrolls {
                if frame.minY >= top && frame.maxY <= bottom { return frame }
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
    private static let moveUp = "moveUp"
    private static let moveDown = "moveDown"
}

private extension CGRect {
    var centre: CGPoint { CGPoint(x: midX, y: midY) }
}

private extension CGPoint {
    func offset(dx: CGFloat = 0, dy: CGFloat = 0) -> CGPoint { CGPoint(x: x + dx, y: y + dy) }
}
