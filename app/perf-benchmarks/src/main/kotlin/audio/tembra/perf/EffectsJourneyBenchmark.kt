package audio.tembra.perf

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.tracing.trace
import audio.tembra.perf.journeys.EffectsJourney
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The effects journey under frame, memory and section metrics (feature 013, contracts/perf-instrumentation.md
 * "Journey `effects`"), one test per phase; a warm launch precedes each measured iteration. A round runs the two tests
 * as two instrumentations (`-e class …EffectsJourneyBenchmark#effectsJourney`, then `#effectsLoadJourney`) and records
 * the second as `effects-load`.
 */
@RunWith(AndroidJUnit4::class)
class EffectsJourneyBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    private val journey = EffectsJourney()

    /** The phase `effects`: the ten steps on the demo project. */
    @Test
    fun effectsJourney() = benchmarkRule.measureRepeated(
        packageName = PerfMetrics.PACKAGE,
        metrics = PerfMetrics.journey("effects"),
        compilationMode = CompilationMode.Full(),
        startupMode = StartupMode.WARM,
        iterations = PerfMetrics.ITERATIONS,
        setupBlock = {
            pressHome()
            startActivityAndWait()
        },
    ) {
        trace("journey.effects") { journey.run(device) }
    }

    /**
     * The phase `effects-load`: thirty seconds of the 26-effect load project with a rack open and one handle dragged.
     * The launch carries the extra that makes a measurement build build the project (once per install); the set-up
     * waits for its card, so the import is not part of the first iteration, and skips the test in a build that builds
     * none (the release baseline). After the phase's trace section the demo is opened again, so the journeys that
     * follow start on the project every journey starts on.
     */
    @Test
    fun effectsLoadJourney() = benchmarkRule.measureRepeated(
        packageName = PerfMetrics.PACKAGE,
        metrics = PerfMetrics.journey("effectsLoad"),
        compilationMode = CompilationMode.Full(),
        startupMode = StartupMode.WARM,
        iterations = PerfMetrics.ITERATIONS,
        setupBlock = {
            pressHome()
            startActivityAndWait { it.putExtra(LOAD_EXTRA, "1") }
            assumeTrue("this build builds no load project (no measurement build): the load phase is not measured", journey.awaitLoadProject(device))
        },
    ) {
        trace("journey.effectsLoad") { journey.runLoad(device) }
        journey.reopenDemo(device)
    }

    private companion object {
        /** `MainActivity.EFFECTS_LOAD_EXTRA`: the load project of spec SC-005 on request, in debug and measurement builds. */
        const val LOAD_EXTRA = "tembra.effects.load"
    }
}
