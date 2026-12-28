package audio.tembra.android

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import audio.tembra.ui.App
import audio.tembra.ui.devtools.DeveloperViewRequest
import audio.tembra.ui.metronome.MetronomeDebugRequest
import audio.tembra.engine.perf.PerfBuild
import audio.tembra.ui.projects.AutomationLoadProjectRequest
import audio.tembra.ui.projects.EffectsLoadProjectRequest
import audio.tembra.ui.projects.PadsLoadProjectRequest
import audio.tembra.ui.projects.ProjectsSeedRequest
import audio.tembra.ui.projects.StressProjectRequest
import audio.tembra.ui.shortcuts.systemShortcutGroups
import audio.tembra.ui.platform.ProvideLaidOutWindowSize
import audio.tembra.ui.platform.dispatchEscapeAsBack
import audio.tembra.ui.platform.enableEdgeToEdgeOverDarkContent
import audio.tembra.ui.tuner.TunerNoiseGateRequest
import audio.tembra.ui.tuner.TunerTestSignalRequest

class MainActivity : ComponentActivity() {
    private lateinit var appGraph: AndroidAppGraph

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdgeOverDarkContent()
        super.onCreate(savedInstanceState)
        appGraph = (application as TembraApplication).appGraph
        // The microphone prompt is launched through this activity (feature 003, research R6); registered before setContent.
        val host = appGraph.microphonePermissionHost
        val launcher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> host.onResult(granted) }
        host.attach(this, launcher)
        // Audio files (the timeline's imports, the metronome's custom click sound) are picked through this activity's
        // document pickers (feature 009, contracts/project-storage.md): one document, or several in picker order.
        val pickerHost = appGraph.audioFilePickerHost
        pickerHost.attach(
            this,
            one =registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pickerHost.onResult(uri) },
            many = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> pickerHost.onResult(uris) },
        )
        // The notifications prompt for the metronome's "Running" notification (Android 13+, contracts/background-playback.md).
        val notificationHost = appGraph.notificationPermissionHost
        notificationHost.attach(this, registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> notificationHost.onResult(granted) })
        // Full screen from the Timeline's menu in a desktop window (feature 011, research R21).
        appGraph.androidWindowControls.attach(this)
        // Drops request their permissions through this activity; "open with" intents arrive here (feature 011, R12, R22).
        // A recreated activity carries the intent it was started with: it was delivered then.
        appGraph.androidDroppedFilesReader.attach(this)
        if (savedInstanceState == null) appGraph.androidOpenedFiles.deliver(intent)
        // The mixer window's "FX" brings this window forward with a request for the master effects screen (feature 013,
        // spec FR-059); it arrives here when the activity had to be created for it.
        appGraph.androidWindowCapabilities.deliver(intent)
        // Debug builds accept the "tembra.developer.view" extra (feature 002, spec FR-022), the "tembra.tuner.testSignal"
        // extra (feature 003, spec FR-032), the "tembra.tuner.noiseGate" extra (feature 006, spec FR-023) and the
        // "tembra.metronome.syncopation" extra (feature 004, spec FR-037); the shrinker removes these branches from
        // release.
        val request = if (BuildConfig.DEBUG) {
            DeveloperViewRequest.parse(intent.getStringExtra("tembra.developer.view"))
        } else {
            DeveloperViewRequest(null)
        }
        val testSignal = if (BuildConfig.DEBUG) TunerTestSignalRequest.parse(intent.getStringExtra("tembra.tuner.testSignal")) else null
        val noiseGate = if (BuildConfig.DEBUG) TunerNoiseGateRequest.parse(intent.getStringExtra("tembra.tuner.noiseGate")) else null
        val metronomeDebug = if (BuildConfig.DEBUG) {
            MetronomeDebugRequest.parse(intent.getStringExtra("tembra.metronome.syncopation"))
        } else {
            null
        }
        // "tembra.projects.seed" fills the library for the SC-010 timing (feature 009, T121).
        val projectsSeed = if (BuildConfig.DEBUG) ProjectsSeedRequest.parse(intent.getStringExtra("tembra.projects.seed")) else null
        // "tembra.stress.tracks" builds the stress journey's 24-track project; the measurement build runs that journey (feature 012).
        val stressProject = if (BuildConfig.DEBUG || PerfBuild.PERF_ENABLED) StressProjectRequest.parse(intent.getStringExtra("tembra.stress.tracks")) else null
        // "tembra.effects.load" builds the effects journey's load project, eight tracks with 26 effects (feature 013, spec SC-005).
        val effectsLoadProject = if (BuildConfig.DEBUG || PerfBuild.PERF_ENABLED) EffectsLoadProjectRequest.parse(effectsLoadExtra()) else null
        // "tembra.pads.load" builds the pads journey's load project, feature 013's with four full drum tracks (feature 014, SC-008).
        val padsLoadProject = if (BuildConfig.DEBUG || PerfBuild.PERF_ENABLED) PadsLoadProjectRequest.parse(numberExtra(PADS_LOAD_EXTRA)) else null
        // "tembra.automation.load" builds the automation journey's load project, feature 013's with 33 curves (feature 015, SC-007).
        val automationLoadProject = if (BuildConfig.DEBUG || PerfBuild.PERF_ENABLED) AutomationLoadProjectRequest.parse(numberExtra(AUTOMATION_LOAD_EXTRA)) else null
        setContent {
            // This activity rotates in place (configChanges), which leaves Compose's window size one rotation behind on some
            // devices (API 28 and 30 seen); the wrapper hands every adaptive layout the laid-out window instead.
            ProvideLaidOutWindowSize {
                App(appGraph = appGraph, drumSequencerShown = AndroidDrumSequencerShown, developerView = request, tunerTestSignal = testSignal, tunerNoiseGate = noiseGate, metronomeDebug = metronomeDebug, projectsSeed = projectsSeed, stressProject = stressProject, effectsLoadProject = effectsLoadProject, padsLoadProject = padsLoadProject, automationLoadProject = automationLoadProject)
            }
        }
    }

    // The load project's extra as text, whether it was given as a string (`--es tembra.effects.load 1`) or as a number (`--ei`).
    private fun effectsLoadExtra(): String? = numberExtra(EFFECTS_LOAD_EXTRA)

    // An extra as text, whether it was given as a string (`--es <name> 1`) or as a number (`--ei <name> 1`).
    private fun numberExtra(name: String): String? = intent.getStringExtra(name) ?: intent.getIntExtra(name, 0).takeIf { it != 0 }?.toString()

    // One task, one activity (singleTask): files opened while the app runs arrive here (feature 011, research R22).
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        appGraph.androidOpenedFiles.deliver(intent)
        appGraph.androidWindowCapabilities.deliver(intent)
    }

    // Window changes reach the activity without recreating it (configChanges): the full-screen item follows the mode.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        appGraph.androidWindowControls.refresh()
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        appGraph.androidWindowControls.onMultiWindowModeChanged()
    }

    // A hardware keyboard's Escape goes back like the back key (desktop windowing), before Compose can consume it.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = dispatchEscapeAsBack(event) || super.dispatchKeyEvent(event)

    // Meta+/ lists the app's shortcuts, from the same catalogue as the in-app sheet (feature 011, spec FR-022).
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data.addAll(systemShortcutGroups(AndroidDrumSequencerShown))
    }

    // The graph's hosts outlive this activity: each lets go of it here. Each detach names the activity, because a finishing
    // window's onDestroy can run after the next window's onCreate, and must leave that window's launchers in place.
    override fun onDestroy() {
        appGraph.microphonePermissionHost.detach(this)
        appGraph.audioFilePickerHost.detach(this)
        appGraph.notificationPermissionHost.detach(this)
        appGraph.androidWindowControls.detach(this)
        appGraph.androidDroppedFilesReader.detach(this)
        // The timeline window closing for good closes the mixer's window with it (feature 012, spec FR-021a): the console has
        // no project view of its own to stay for.
        if (isFinishing) appGraph.androidWindowCapabilities.closeMixerWindow()
        super.onDestroy()
    }

    private companion object {
        /** The extra that asks a debug or measurement build for the effects journey's load project (feature 013). */
        const val EFFECTS_LOAD_EXTRA = "tembra.effects.load"

        /** The extra that asks a debug or measurement build for the pads journey's load project (feature 014). */
        const val PADS_LOAD_EXTRA = "tembra.pads.load"

        /** The extra that asks a debug or measurement build for the automation journey's load project (feature 015). */
        const val AUTOMATION_LOAD_EXTRA = "tembra.automation.load"
    }
}
