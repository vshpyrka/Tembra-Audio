import XCTest

/// The effects journey (feature 013, contracts/perf-instrumentation.md "Journey `effects`"), one test per phase; the
/// pipeline records the second as `effects-load`.
final class EffectsPerfTests: PerfJourneyTestCase {
    /// One journey per test (XCTest makes an instance of the class for each): it knows what its passes left behind.
    private let journey = EffectsJourney()

    /// A failed assertion stops a test where it stands (`continueAfterFailure` is false), and a stopped test drives the
    /// app no further, not from its `tearDown` either: the journey is noted here and what its broken pass left on the
    /// demo is cleared after the class's last test, for the classes that follow (`EffectsJourney.leaveUnfinished`).
    override func tearDown() {
        journey.noteIfUnfinished()
        super.tearDown()
    }

    override class func tearDown() {
        EffectsJourney.leaveUnfinished()
        super.tearDown()
    }

    /// The phase `effects`: the ten steps on the demo project. Before each pass's measurement the journey puts the demo
    /// as it needs it, which after a good pass is nothing.
    func testEffectsJourney() {
        measure(metrics: Metrics.journey("effects", app: app), options: Metrics.options) {
            launchWarm()
            journey.prepare(app)
            startMeasuring()
            journey.run(app)
            stopMeasuring()
        }
    }

    /// The phase `effects-load`: thirty seconds of the 26-effect load project with a rack open and one handle dragged.
    /// The launch carries the argument that makes a measurement build build the project (once per install); the first
    /// launch waits for its card, so the import is in no iteration. A build that shows no card and has the measurement
    /// build's developer control did not read the argument, which fails the test; a build without that control (a
    /// Release baseline, which builds no load project) skips it. After each iteration's measurement the demo is opened
    /// again, so the tests that follow, the cold launches among them, start on the project every journey starts on.
    func testEffectsLoadJourney() throws {
        app.launchArguments += [EffectsJourney.loadArgument]
        launchWarm()
        guard journey.loadProjectIsBuilt(app) else {
            if app.anchor(Anchors.devtoolsWriteHealth).exists {
                XCTFail("the load project's card '\(Anchors.projectsCardEffectsLoad)' did not appear: this measurement build did not build the project from \(EffectsJourney.loadArgument)")
                return
            }
            throw XCTSkip("this build builds no load project (no measurement build): the load phase is not measured")
        }
        measure(metrics: Metrics.journey("effectsLoad", app: app), options: Metrics.options) {
            launchWarm()
            journey.prepareLoad(app)
            startMeasuring()
            journey.runLoad(app)
            stopMeasuring()
            journey.reopenDemo(app)
        }
    }
}
