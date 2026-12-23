package audio.tembra.ui.navigation

import audio.tembra.data.projects.FakeDrumKitSource
import audio.tembra.ui.pads.PadsViewModel
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.session.RecordingController
import audio.tembra.ui.platform.MicrophonePermissionStatus
import audio.tembra.ui.platform.FakeMicrophonePermission
import audio.tembra.ui.platform.FakeAudioRouteMonitor
import androidx.lifecycle.ViewModel
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.engine.perf.AudioHealth
import audio.tembra.ui.effects.MasterEffectsViewModel
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.platform.FakeAudioFilePicker
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.platform.FakeWindowControls
import audio.tembra.ui.platform.FakeBackgroundPlaybackHost
import audio.tembra.ui.projects.LibraryViewStateHolder
import audio.tembra.ui.projects.ProjectsViewModel
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.timeline.TimelineViewModel
import audio.tembra.ui.tracksettings.TrackSettingsViewModel
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.MetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.ViewModelAssistedFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlin.reflect.KClass
import audio.tembra.ui.automation.AutomationViewStore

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
            MasterEffectsViewModel::class to { MasterEffectsViewModel(session, rackStore, preferences) },
            PadsViewModel::class to { PadsViewModel(session, padsStore, preferences) },
            ProjectsViewModel::class to { ProjectsViewModel(repository, session, holder) },
        )

    override val assistedFactoryProviders: Map<KClass<out ViewModel>, () -> ViewModelAssistedFactory>
        get() = emptyMap()

    override val manualAssistedFactoryProviders: Map<KClass<out ManualViewModelAssistedFactory>, () -> ManualViewModelAssistedFactory>
        get() = emptyMap()
}
