import XCTest

/// The pads journey's audio-health readings (feature 014, contracts/perf-instrumentation.md: the drums' three counters,
/// late hits, inexact passages and voices, are read in both phases), as `EffectsHealthPass` reads feature 013's. The
/// app writes one `engine-health.json`, which after a measured run holds what the last health-writing test left, so the
/// pipeline runs each test of this class alone after the measured run (`-only-testing`) and pulls the file after it:
/// one unmeasured pass of the phase, which taps "write engine health" while the phase's project still plays. The
/// measured run skips this class (`-skip-testing`). No preflight: a pass refuses nothing.
final class PadsHealthPass: XCTestCase {
    private let journey = PadsJourney(writesHealth: true)
    private let app = XCUIApplication()

    private func launch(_ arguments: [String] = []) {
        continueAfterFailure = false
        app.launchArguments = ["-perf"] + arguments
        app.terminate()
        app.launch()
        app.waitForAnchor(Anchors.startRoot)
    }

    /// A pass that failed stopped where it stood: the drum track it left on the demo is removed after the class's last
    /// test, as in `PadsPerfTests`.
    override func tearDown() {
        journey.noteIfUnfinished()
        super.tearDown()
    }

    override class func tearDown() {
        PadsJourney.leaveUnfinished()
        super.tearDown()
    }

    func testPadsPhase() {
        launch()
        journey.run(app)
    }

    func testPadsLoadPhase() {
        launch([PadsJourney.loadArgument])
        XCTAssertTrue(journey.loadProjectIsBuilt(app), "the load project's card '\(PadsJourney.loadCard)' did not appear")
        journey.runLoad(app)
        journey.reopenDemo(app)
    }
}
