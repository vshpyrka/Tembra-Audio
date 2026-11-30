import XCTest

/// The effects journey's audio-health readings (feature 013, contracts/perf-instrumentation.md: the counters are read
/// in both phases). The app writes one `engine-health.json`, which after a measured run holds what the last
/// health-writing test left, so the pipeline runs each test of this class alone after the measured run
/// (`-only-testing`) and pulls the file after it: one unmeasured pass of the phase, which taps "write engine health"
/// while the phase's project still plays. The measured run skips this class (`-skip-testing`); the pipeline reads
/// nothing from its result bundle but the pass or fail. No preflight: a pass refuses nothing.
final class EffectsHealthPass: XCTestCase {
    private let journey = EffectsJourney(writesHealth: true)
    private let app = XCUIApplication()

    private func launch(_ arguments: [String] = []) {
        continueAfterFailure = false
        app.launchArguments = ["-perf"] + arguments
        app.terminate()
        app.launch()
        app.waitForAnchor(Anchors.startRoot)
    }

    /// A pass that failed stopped where it stood: what it left on the demo is cleared after the class's last test, as
    /// in `EffectsPerfTests`.
    override func tearDown() {
        journey.noteIfUnfinished()
        super.tearDown()
    }

    override class func tearDown() {
        EffectsJourney.leaveUnfinished()
        super.tearDown()
    }

    func testEffectsPhase() {
        launch()
        journey.run(app)
    }

    func testEffectsLoadPhase() {
        launch([EffectsJourney.loadArgument])
        XCTAssertTrue(journey.loadProjectIsBuilt(app), "the load project's card '\(Anchors.projectsCardEffectsLoad)' did not appear")
        journey.runLoad(app)
        journey.reopenDemo(app)
    }
}
