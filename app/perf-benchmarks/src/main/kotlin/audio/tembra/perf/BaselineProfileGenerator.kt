package audio.tembra.perf

import android.os.Build
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import audio.tembra.perf.journeys.EffectsJourney
import audio.tembra.perf.journeys.MetronomeJourney
import audio.tembra.perf.journeys.MixerJourney
import audio.tembra.perf.journeys.PadsJourney
import audio.tembra.perf.journeys.RecordingJourney
import audio.tembra.perf.journeys.StressJourney
import audio.tembra.perf.journeys.TimelineJourney
import audio.tembra.perf.journeys.TunerJourney
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the app's baseline profile and startup profile from the pipeline's journeys (feature 008, D2; spec
 * FR-001/FR-002). Run only by `uv run tracepulse profile generate --device <id>`, which runs the plugin's
 * `:androidApp:generateBaselineProfile` task; the plugin filters the instrumentation to `BaselineProfileRule` tests
 * (`androidx.benchmark.enabledRules=BaselineProfile`), so the `MacrobenchmarkRule` classes stay out, and a round
 * never runs this class: `tracepulse run` starts one `am instrument -e class <journey class>` per journey.
 *
 * One `collect` per test, because the plugin finds a test's profile files through the per-test output message
 * (`additionaltestoutput.benchmark.message_<class>.<method>.txt`), which a second `collect` in the same test
 * overwrites (the first generation on 2026-10-12 lost its startup profile that way). [startup] collects the
 * cold-start path with `includeInStartupProfile = true` (what R8 lays out together, `startup-prof.txt`);
 * [journeys] collects the three journeys without it. `collect` keeps the rule's own `maxIterations` (15) and
 * `stableIterations` (3): it repeats until three consecutive iterations add no new rule, which is the "merged over
 * repetitions" the spec requires and makes regeneration on an unchanged app differ only in order and timing-reached
 * code. `collect` fails the test by itself when no rule was collected, so no assertion is written here.
 *
 * The plugin's task installs the app itself (and uninstalls it afterwards), so unlike a round, where the pipeline's
 * install step grants the microphone, the generator grants `RECORD_AUDIO` before collecting: without it the tuner
 * opens under the permission dialog and its anchor is never found (the second generation on 2026-10-12). On Android
 * 13+ it grants `POST_NOTIFICATIONS` too: the metronome asks for it on its first Play, and the dialog hid
 * `metronome.dial.up` from the metronome journey (2026-10-16).
 *
 * A journey added to the pipeline is registered in [journeys] (and in [ProfileComparisonBenchmark]) once more; the
 * journey definition itself stays single (spec FR-002).
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Before
    fun grantPermissions() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.executeShellCommand("pm grant ${PerfMetrics.PACKAGE} android.permission.RECORD_AUDIO")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            device.executeShellCommand("pm grant ${PerfMetrics.PACKAGE} android.permission.POST_NOTIFICATIONS")
        }
    }

    @Test
    fun startup() = rule.collect(packageName = PerfMetrics.PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
    }

    @Test
    fun journeys() = rule.collect(packageName = PerfMetrics.PACKAGE, includeInStartupProfile = false) {
        pressHome()
        startActivityAndWait()
        TunerJourney().run(device)
        MetronomeJourney().run(device)
        TimelineJourney().run(device)
        RecordingJourney().run(device)
        MixerJourney().run(device)
        // Feature 013: the effects journey's first phase (the racks, the five plots, their handles and knobs); its load
        // phase runs the same code paths on a project a debug or measurement build alone can build. A new journey each
        // time: it first removes what a collection that was cut short left on the demo's racks.
        EffectsJourney().run(device)
        // Feature 014: the pads journey's first phase (the step field, painting, the kits, the forms, the pattern clip
        // on the Timeline); its load phase plays the same code on a project only a debug or measurement build builds. A
        // new journey: it first removes a drum track that a collection cut short left on the demo.
        PadsJourney().run(device)
        StressJourney().run(device)
    }
}
