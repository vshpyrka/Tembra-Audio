package audio.tembra.perf

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.tracing.trace
import audio.tembra.perf.journeys.PadsJourney
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The pads journey under frame, memory and section metrics (feature 014, contracts/perf-instrumentation.md "Journey
 * `pads`"), one test per phase; a warm launch precedes each measured iteration. A round runs the two tests as two
 * instrumentations (`-e class …PadsJourneyBenchmark#padsJourney`, then `#padsLoadJourney`) and records the second as
 * `pads-load`.
 */
@RunWith(AndroidJUnit4::class)
class PadsJourneyBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    private val journey = PadsJourney()

    /** The phase `pads`: the fourteen steps on the demo project. */
    @Test
    fun padsJourney() = benchmarkRule.measureRepeated(
        packageName = PerfMetrics.PACKAGE,
        metrics = PerfMetrics.journey("pads"),
        compilationMode = CompilationMode.Full(),
        startupMode = StartupMode.WARM,
        iterations = PerfMetrics.ITERATIONS,
        setupBlock = {
            pressHome()
            startActivityAndWait()
        },
    ) {
        trace("journey.pads") { journey.run(device) }
    }

    /**
     * The phase `pads-load`: thirty seconds of the load project playing on Pads while the kick's row is painted on and
     * off. The launch carries the extra that makes a measurement build build the project (once per install); the
     * set-up waits for its card, so the import is not part of the first iteration, and skips the test in a build that
     * builds none (the release baseline). After the phase's trace section the strokes are undone and the demo opened
     * again, so the journeys that follow start on the project every journey starts on.
     */
    @Test
    fun padsLoadJourney() = benchmarkRule.measureRepeated(
        packageName = PerfMetrics.PACKAGE,
        metrics = PerfMetrics.journey("padsLoad"),
        compilationMode = CompilationMode.Full(),
        startupMode = StartupMode.WARM,
        iterations = PerfMetrics.ITERATIONS,
        setupBlock = {
            pressHome()
            startActivityAndWait { it.putExtra(LOAD_EXTRA, "1") }
            assumeTrue("this build builds no load project (no measurement build): the load phase is not measured", journey.awaitLoadProject(device))
        },
    ) {
        trace("journey.padsLoad") { journey.runLoad(device) }
        journey.reopenDemo(device)
    }

    private companion object {
        /** `MainActivity.PADS_LOAD_EXTRA`: the load project of spec SC-008 on request, in debug and measurement builds. */
        const val LOAD_EXTRA = "tembra.pads.load"
    }
}
