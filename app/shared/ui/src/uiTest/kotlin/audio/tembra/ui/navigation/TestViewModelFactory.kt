package audio.tembra.ui.navigation

import androidx.lifecycle.ViewModel
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.FakeDrumKitSource
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.engine.perf.AudioHealth
import audio.tembra.ui.automation.AutomationController
import audio.tembra.ui.automation.AutomationViewState
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.effects.MasterEffectsViewModel
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.pads.PadsViewModel
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.platform.FakeAudioFilePicker
import audio.tembra.ui.platform.FakeAudioRouteMonitor
import audio.tembra.ui.platform.FakeBackgroundPlaybackHost
import audio.tembra.ui.platform.FakeMicrophonePermission
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.platform.FakeWindowControls
import audio.tembra.ui.platform.MicrophonePermissionStatus
import audio.tembra.ui.projects.LibraryViewStateHolder
import audio.tembra.ui.projects.ProjectsViewModel
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.RecordingController
import audio.tembra.ui.timeline.TimelineViewModel
import audio.tembra.ui.tracksettings.TrackSettingsViewModel
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.MetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.ViewModelAssistedFactory
import kotlin.math.round
import kotlin.reflect.KClass
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The ViewModel factory a shell test installs in place of the Metro graph: the Timeline's ViewModel over the fakes,
 * with a session that is not started, so the destination composes with no project and no engine; a test that needs
 * content calls [openDemo] first.
 */
class TestViewModelFactory : MetroViewModelFactory() {
    private val engine = FakeAudioEngine()
    private val preferences = FakeMetronomePreferences()
    private val timelinePreferences = FakeTimelinePreferences()
    private val repository = FakeProjectRepository()
    private val holder = LibraryViewStateHolder()

    /** The racks' view state (feature 013): one for the factory's life, as the graph's is for the app's. */
    private val rackStore = RackViewStore()

    /** What Pads keeps between visits (feature 014): one for the factory's life, as the graph's is for the app's. */
    private val padsStore = PadsViewStore()

    /** One automation store for the factory's life, as the application's is (feature 015): a lane outlives the screens above Timeline. */
    private val automationStore = AutomationViewStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val session = ProjectSession(
        repository = repository,
        audio = engine,
        metronome = engine,
        effects = engine,
        drums = engine,
        automation = engine,
        kits = FakeDrumKitSource(),
        preferences = preferences,
        host = FakeBackgroundPlaybackHost(),
        recording = RecordingController(
            audio = engine,
            permission = FakeMicrophonePermission(MicrophonePermissionStatus.Granted),
            routes = FakeAudioRouteMonitor(),
            host = FakeBackgroundPlaybackHost(),
            preferences = timelinePreferences,
            repository = repository,
            scope = scope,
        ),
        armed = automationStore,
        scope = scope,
    )

    /** Starts the session and opens the fake repository's demo project, so the Timeline composes with its clips. */
    suspend fun openDemo() {
        session.start()
        session.open(repository.installDemo().id)
    }

    /** The project the session holds now; null until [openDemo] has brought it in. */
    val project: Project? get() = session.state.value.project

    /** Applies [edit] to the open project, as a screen's intent would; on the main thread, like every session call. */
    fun edit(edit: ProjectEdit) {
        session.edit(edit)
    }

    /** One step back in the open project's history; on the main thread. */
    fun undo() {
        session.undo()
    }

    /** What automation's view holds for the open project (feature 015): its lanes, its armed settings, a request to show a setting. */
    val automation: AutomationViewState? get() = project?.let(automationStore::state)

    /** Arms [target] for a pass, as "Record moves" does; on the main thread. */
    fun arm(target: AutomationTarget) {
        val open = project ?: return
        automationStore.state(open)
        automationStore.update { it.arming(target, armed = true) }
    }

    /** "Show automation" of [target], as a control's menu asks for it through its screen's controller; on the main thread. */
    fun showAutomation(target: AutomationTarget) = AutomationController(session, automationStore, scope).show(target)

    /** Puts the fake engine's playhead at [beats] of the open project, where the session's readers find it. */
    fun at(beats: Double) {
        val open = project ?: return
        val frames = round(beats * SECONDS_PER_MINUTE / open.tempo.bpm * SAMPLE_RATE).toLong()
        engine.nextTransport.sampleRate = SAMPLE_RATE
        engine.nextTransport.positionFrames = frames
        engine.nextTransport.positionBeats = beats
        engine.nextTransport.audiblePositionSeconds = frames.toDouble() / SAMPLE_RATE
    }

    /** The transport's Play and Pause, as a screen's intents; on the main thread. */
    fun play() = session.play()

    fun pause() = session.pause()

    /** Every call the engine has taken so far, in order: what a test reads to say that playback was left alone. */
    val engineCalls: List<String> get() = engine.calls.toList()

    /** True while the overload notice waits for a screen to show it (feature 013, spec FR-056). */
    val overloaded: Boolean get() = session.state.value.effectsOverloaded

    /**
     * The engine's health as the app reads it once a second, with [underRuns] under-runs so far; on the main thread.
     * Three more than the reading before, while an effect sounds, raise the overload notice (feature 013, spec FR-056).
     */
    fun audioHealth(underRuns: Int) {
        session.audioHealthRead(AudioHealth(callbacks = 1, lastMicros = 0, maxMicros = 0, overBudget = 0, xruns = underRuns, realtime = true))
    }

    override val viewModelProviders: Map<KClass<out ViewModel>, () -> ViewModel>
        get() = mapOf(
            TimelineViewModel::class to { TimelineViewModel(session, FakeAudioFilePicker(), preferences, timelinePreferences, FakeWindowControls(), FakeWindowCapabilities(), rackStore, padsStore, automationStore) },
            TrackSettingsViewModel::class to { TrackSettingsViewModel(session, rackStore, preferences, padsStore, automationStore) },
            MasterEffectsViewModel::class to { MasterEffectsViewModel(session, rackStore, preferences, automationStore) },
            PadsViewModel::class to { PadsViewModel(session, padsStore, preferences) },
            ProjectsViewModel::class to { ProjectsViewModel(repository, session, holder) },
        )

    override val assistedFactoryProviders: Map<KClass<out ViewModel>, () -> ViewModelAssistedFactory>
        get() = emptyMap()

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val SECONDS_PER_MINUTE = 60.0
    }

    override val manualAssistedFactoryProviders: Map<KClass<out ManualViewModelAssistedFactory>, () -> ManualViewModelAssistedFactory>
        get() = emptyMap()
}
