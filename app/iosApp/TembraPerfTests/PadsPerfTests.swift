import XCTest

/// The pads journey (feature 014, contracts/perf-instrumentation.md "Journey `pads`"), one test per phase; the pipeline
/// records the second as `pads-load`.
final class PadsPerfTests: PerfJourneyTestCase {
    /// One journey per test (XCTest makes an instance of the class for each): it knows what its passes left behind.
    private let journey = PadsJourney()

    /// A failed assertion stops a test where it stands: the journey is noted here and the drum track its broken pass
    /// left on the demo is removed after the class's last test, for the classes that follow (`PadsJourney.leaveUnfinished`).
    override func tearDown() {
        journey.noteIfUnfinished()
        super.tearDown()
    }

    override class func tearDown() {
        PadsJourney.leaveUnfinished()
        super.tearDown()
    }

    /// The phase `pads`: the fourteen steps on the demo project. Before the first pass's measurement the journey puts
    /// the demo as it needs it, which after a good pass is nothing.
    ///
    /// Twenty passes do not end inside the hour `TembraPerf.xctestplan` gives a test: on the iPhone 14 (2026-12-15) a
    /// pass took 130 s and XCTest read its signposts for 70 s more after each (as after the mixer journey's: both keep a
    /// section open on every frame for a minute and more), 202 s an iteration, about 72 minutes in all with the first
    /// launch. `orchestrate_ios` therefore runs this test in two parts of ten iterations (`JOURNEY_PARTS`), one after
    /// the other, and joins their measurements.
    func testPads() {
        measure(metrics: Metrics.journey("pads", app: app), options: Metrics.options) {
            launchWarm()
            journey.prepare(app)
            startMeasuring()
            journey.run(app)
            stopMeasuring()
        }
    }

    /// The phase `pads-load`: thirty seconds of the load project playing on Pads while the kick's row is painted on and
    /// off. The launch carries the argument that makes a measurement build build the project (once per install); the
    /// first launch waits for its card, so the import is in no iteration. A build that shows no card and has the
    /// measurement build's developer control did not read the argument, which fails the test; a build without that
    /// control (a Release baseline) skips it. After each iteration's measurement the strokes are undone and the demo
    /// opened again.
    func testPadsLoad() throws {
        app.launchArguments += [PadsJourney.loadArgument]
        launchWarm()
        guard journey.loadProjectIsBuilt(app) else {
            if app.anchor(Anchors.devtoolsWriteHealth).exists {
                XCTFail("the load project's card '\(PadsJourney.loadCard)' did not appear: this measurement build did not build the project from \(PadsJourney.loadArgument)")
                return
            }
            throw XCTSkip("this build builds no load project (no measurement build): the load phase is not measured")
        }
        measure(metrics: Metrics.journey("padsLoad", app: app), options: Metrics.options) {
            launchWarm()
            startMeasuring()
            journey.runLoad(app)
            stopMeasuring()
            journey.reopenDemo(app)
        }
    }
}
