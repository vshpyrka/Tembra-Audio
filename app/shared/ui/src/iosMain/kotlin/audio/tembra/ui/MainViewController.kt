package audio.tembra.ui

import androidx.compose.ui.util.enableTraceOSLog
import androidx.compose.ui.window.ComposeUIViewController
import audio.tembra.engine.perf.PerfBuild
import audio.tembra.ui.devtools.DeveloperViewRequest
import audio.tembra.ui.metronome.MetronomeDebugRequest
import audio.tembra.ui.pads.IosDrumSequencerShown
import audio.tembra.ui.projects.AutomationLoadProjectRequest
import audio.tembra.ui.projects.EffectsLoadProjectRequest
import audio.tembra.ui.projects.PadsLoadProjectRequest
import audio.tembra.ui.projects.ProjectsSeedRequest
import audio.tembra.ui.projects.StressProjectRequest
import audio.tembra.ui.tuner.TunerNoiseGateRequest
import audio.tembra.ui.tuner.TunerTestSignalRequest
import dev.zacsweers.metro.createGraph
import platform.Foundation.NSURL
import platform.UIKit.UIViewController

private val appGraph: IosAppGraph = createGraph<IosAppGraph>()

/**
 * Entry point called from the Swift shell
 * (`MainViewControllerKt.MainViewController(developerView:tunerTestSignal:tunerNoiseGate:metronomeSyncopation:)`);
 * [developerView] is the value of the `--tembra-developer-view=` launch argument (feature 002, spec FR-022),
 * [tunerTestSignal] of `--tembra-tuner-test-signal=` (feature 003, spec FR-032), [tunerNoiseGate] of
 * `--tembra-tuner-noise-gate=` (feature 006, spec FR-023) and [metronomeSyncopation] of
 * `--tembra-metronome-syncopation=` (feature 004, spec FR-037) and [projectsSeed] of `--tembra-projects-seed=`
 * (feature 009, T121), [stressTracks] of `--tembra-stress-tracks=` (feature 012), [effectsLoad] of
 * `--tembra-effects-load=` (feature 013, the effects journey's load project), [padsLoad] of `--tembra-pads-load=`
 * (feature 014, the pads journey's load project) and [automationLoad] of `--tembra-automation-load=` (feature 015, the
 * automation journey's load project). The Swift side reads them only in Debug, the last three also in Perf.
 */
@Suppress("FunctionName", "unused")
fun MainViewController(
    developerView: String? = null,
    tunerTestSignal: String? = null,
    tunerNoiseGate: String? = null,
    metronomeSyncopation: String? = null,
    projectsSeed: String? = null,
    stressTracks: String? = null,
    effectsLoad: String? = null,
    padsLoad: String? = null,
    automationLoad: String? = null,
): UIViewController =
    ComposeUIViewController(configure = {
        // Measurement builds (feature 007, FR-016): Compose's own frame phases become os_signpost intervals.
        if (PerfBuild.PERF_ENABLED) enableTraceOSLog()
    }) {
        App(
            appGraph = appGraph,
            drumSequencerShown = IosDrumSequencerShown,
            developerView = DeveloperViewRequest.parse(developerView),
            tunerTestSignal = TunerTestSignalRequest.parse(tunerTestSignal),
            tunerNoiseGate = TunerNoiseGateRequest.parse(tunerNoiseGate),
            metronomeDebug = MetronomeDebugRequest.parse(metronomeSyncopation),
            projectsSeed = ProjectsSeedRequest.parse(projectsSeed),
            stressProject = StressProjectRequest.parse(stressTracks),
            effectsLoadProject = EffectsLoadProjectRequest.parse(effectsLoad),
            padsLoadProject = PadsLoadProjectRequest.parse(padsLoad),
            automationLoadProject = AutomationLoadProjectRequest.parse(automationLoad),
        )
    }

/** The shell's `.onOpenURL`: a file opened with the app from the Files app becomes a new project (feature 011, FR-026a). */
fun openFile(url: NSURL) = appGraph.iosOpenedFiles.open(url)
