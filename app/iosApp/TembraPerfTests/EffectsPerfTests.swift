import XCTest

/// The effects journey (feature 013, contracts/perf-instrumentation.md "Journey `effects`"), one test per phase; the
/// pipeline records the second as `effects-load`.
final class EffectsPerfTests: PerfJourneyTestCase {
    /// The phase `effects`: the ten steps on the demo project.
    func testEffectsJourney() {
        measureJourney("effects") { EffectsJourney().run($0) }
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
        let journey = EffectsJourney()
        guard journey.loadProjectIsBuilt(app) else {
            if app.anchor(Anchors.devtoolsWriteHealth).exists {
                XCTFail("the load project's card '\(Anchors.projectsCardEffectsLoad)' did not appear: this measurement build did not build the project from \(EffectsJourney.loadArgument)")
                return
            }
            throw XCTSkip("this build builds no load project (no measurement build): the load phase is not measured")
        }
        measure(metrics: Metrics.journey("effectsLoad", app: app), options: Metrics.options) {
            launchWarm()
            startMeasuring()
            journey.runLoad(app)
            stopMeasuring()
            journey.reopenDemo(app)
        }
    }
}
