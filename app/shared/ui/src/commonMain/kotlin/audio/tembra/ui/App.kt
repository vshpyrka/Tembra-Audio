package audio.tembra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import audio.tembra.engine.TestSignal
import audio.tembra.engine.perf.PerfBuild
import audio.tembra.ui.devtools.DeveloperViewRequest
import audio.tembra.ui.di.AppGraph
import audio.tembra.ui.di.prebuiltForScreens
import audio.tembra.ui.drop.LocalDroppedFilesReader
import audio.tembra.ui.metronome.LocalMetronomeDebug
import audio.tembra.ui.metronome.MetronomeDebugRequest
import audio.tembra.ui.navigation.DestinationsDrawnAhead
import audio.tembra.ui.navigation.NavigationShell
import audio.tembra.ui.perf.AudioHealthTicker
import audio.tembra.ui.perf.AudioHealthWriteButton
import audio.tembra.ui.perf.anchorRoot
import audio.tembra.ui.pads.LocalDrumSequencerShown
import audio.tembra.ui.projects.AutomationLoadProjectRequest
import audio.tembra.ui.projects.ProjectsSeedRequest
import audio.tembra.ui.projects.EffectsLoadProjectRequest
import audio.tembra.ui.projects.PadsLoadProjectRequest
import audio.tembra.ui.projects.StressProjectRequest
import audio.tembra.ui.session.AppLifecycleObserver
import audio.tembra.ui.session.AppStartup
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WarmUpText
import audio.tembra.ui.tuner.LocalTunerNoiseGate
import audio.tembra.ui.tuner.LocalTunerTestSignal
import audio.tembra.ui.tuner.TunerNoiseGateRequest
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/**
 * Root composable hosted by both platform shells. [developerView] (feature 002, spec FR-022), [tunerTestSignal]
 * (feature 003, spec FR-032), [tunerNoiseGate] (feature 006, spec FR-023) and [metronomeDebug] (feature 004, spec
 * FR-037) and [projectsSeed] (feature 009, T121) are set only by debug builds from their launch arguments; [stressProject]
 * (feature 012, the stress journey's 24-track project), [effectsLoadProject] (feature 013, the effects journey's
 * 26-effect load project), [padsLoadProject] (feature 014, the pads journey's load project with four drum tracks) and
 * [automationLoadProject] (feature 015, the automation journey's load project with 33 curves) by debug and
 * measurement builds. [drumSequencerShown] says whether the drum sequencer of feature 014 shows
 * ([audio.tembra.ui.pads.drumSequencerShown]: hidden from release builds since 2026-12-25). The root carries [anchorRoot] so the benchmark
 * journeys can reach the perf anchors (feature 007). The first composition starts the project session once
 * ([AppStartup]) and installs the lifecycle observer that saves on backgrounding (feature 009, spec FR-046).
 */
@Composable
fun App(
    appGraph: AppGraph,
    drumSequencerShown: Boolean,
    developerView: DeveloperViewRequest = DeveloperViewRequest(null),
    tunerTestSignal: TestSignal? = null,
    tunerNoiseGate: TunerNoiseGateRequest? = null,
    metronomeDebug: MetronomeDebugRequest? = null,
    projectsSeed: ProjectsSeedRequest? = null,
    stressProject: StressProjectRequest? = null,
    effectsLoadProject: EffectsLoadProjectRequest? = null,
    padsLoadProject: PadsLoadProjectRequest? = null,
    automationLoadProject: AutomationLoadProjectRequest? = null,
) {
    LaunchedEffect(appGraph) { appGraph.appStartup.start() }
    // A debug seed (T121) fills the library once; it runs on the session scope, so a recreated activity never repeats it.
    LaunchedEffect(appGraph, projectsSeed) { if (projectsSeed != null) appGraph.projectsSeeder.seed(projectsSeed) }
    LaunchedEffect(appGraph, stressProject) { if (stressProject != null) appGraph.stressProjectSeeder.seed(stressProject) }
    LaunchedEffect(appGraph, effectsLoadProject) { if (effectsLoadProject != null) appGraph.effectsLoadProjectSeeder.seed() }
    LaunchedEffect(appGraph, padsLoadProject) { if (padsLoadProject != null) appGraph.padsLoadProjectSeeder.seed() }
    LaunchedEffect(appGraph, automationLoadProject) { if (automationLoadProject != null) appGraph.automationLoadProjectSeeder.seed() }
    AppLifecycleObserver(appGraph.projectSession)
    CompositionLocalProvider(
        LocalMetroViewModelFactory provides appGraph.metroViewModelFactory,
        LocalTunerTestSignal provides tunerTestSignal,
        LocalTunerNoiseGate provides tunerNoiseGate?.gate,
        LocalMetronomeDebug provides metronomeDebug,
        LocalDroppedFilesReader provides appGraph.droppedFilesReader,
        LocalDrumSequencerShown provides drumSequencerShown,
    ) {
        // The objects the screens' ViewModels are built from, built off the main thread once the first frame is up, so
        // the frame that opens a screen does not build them (AppGraph.prebuiltForScreens).
        LaunchedEffect(appGraph) {
            withFrameNanos { }
            withContext(Dispatchers.IO) { appGraph.prebuiltForScreens() }
        }
        TembraTheme {
            Box(Modifier.anchorRoot()) {
                // After launch, first the text is laid out and then the Tuner and the Metronome are drawn once ahead
                // (DestinationsDrawnAhead), while the start screen is idle; beneath everything, so nothing of it is seen
                // or touched.
                var textWarm by remember { mutableStateOf(false) }
                if (textWarm) DestinationsDrawnAhead()
                AppContent(developerView) { NavigationShell() }
                WarmUpText(onWarm = { textWarm = true })
                // The one-second read of the engine's health, in every build since feature 013: the session watches it for
                // racks the device cannot keep up with (spec FR-056); only measurement builds publish its counters.
                AudioHealthTicker(appGraph.audioEngine, appGraph.projectSession)
                // Measurement builds only (feature 007): the stress journey's "write engine health" control;
                // PERF_ENABLED is a compile-time constant, so release builds do not carry it.
                if (PerfBuild.PERF_ENABLED) {
                    AudioHealthWriteButton(
                        engine = appGraph.audioEngine,
                        modifier = Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeDrawing),
                        overloadNotices = { appGraph.projectSession.overloadNotices },
                    )
                }
            }
        }
    }
}
