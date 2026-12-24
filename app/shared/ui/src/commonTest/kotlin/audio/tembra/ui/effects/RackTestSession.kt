package audio.tembra.ui.effects

import audio.tembra.core.project.Project
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.DemoProjectIds
import audio.tembra.data.projects.FakeDrumKitSource
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.projects.WaveformOverview
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.platform.FakeAudioRouteMonitor
import audio.tembra.ui.platform.FakeBackgroundPlaybackHost
import audio.tembra.ui.platform.FakeMicrophonePermission
import audio.tembra.ui.platform.MicrophonePermissionStatus
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.RecordingController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent

/**
 * The session over the fakes with one [project] to open, as the tests of the racks' state holders need it (feature
 * 013): the fake engine whose calls they read, a repository holding the project, and a session whose every coroutine,
 * the racks' bind included, runs on the test's [dispatcher], so virtual time is in charge. [close] ends the session's
 * scope; a test that arms a track calls it before it returns, because the recording mirror never idles while armed,
 * and so does one that may leave a card watched: an equaliser's spectrum is read thirty times a second for as long as
 * it is watched (feature 013, FR-073), and `runTest` waits for virtual time to run dry.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class RackTestSession(
    dispatcher: TestDispatcher,
    val project: Project = DemoProject.build(DemoProjectIds.fixed()),
) {
    val scope = CoroutineScope(SupervisorJob() + dispatcher)
    val engine = FakeAudioEngine()
    val repository = FakeProjectRepository(initial = listOf(project))

    /** The audio route: the built-in speaker until a test plugs headphones in, which is what lets monitoring sound. */
    val routes = FakeAudioRouteMonitor()
    /** What is armed for "Record moves", as the session's recorder and a controller that is given it read it. */
    val automation = AutomationViewStore()
    val session = ProjectSession(
        repository = repository,
        audio = engine,
        metronome = engine,
        effects = engine,
        drums = engine,
        automation = engine,
        kits = FakeDrumKitSource(),
        preferences = FakeMetronomePreferences(),
        host = FakeBackgroundPlaybackHost(),
        recording = RecordingController(
            audio = engine,
            permission = FakeMicrophonePermission(MicrophonePermissionStatus.Granted),
            routes = routes,
            host = FakeBackgroundPlaybackHost(),
            preferences = FakeTimelinePreferences(),
            repository = repository,
            scope = scope,
            clock = { 0L },
            tokens = { "take-1" },
            mirrorIntervalMs = 100,
        ),
        armed = automation,
        scope = scope,
        overviewReader = { WaveformOverview(channels = 1, frames = 512, completedBaseBuckets = 2, levels = emptyList()) },
        ioDispatcher = dispatcher,
        engineDispatcher = dispatcher,
        clock = dispatcher.scheduler.timeSource,
        endWatchIntervalMs = Long.MAX_VALUE, // the end-of-project watcher would keep virtual time from running dry
    )

    /** Starts the session and opens [project], bound to the fake engine. */
    suspend fun open(test: TestScope) {
        session.start()
        test.runCurrent()
        session.open(project.id)
        test.runCurrent()
    }

    /** Arms the project's first track, unless a track is armed, and presses Record: a count-in runs, which is a running take to every screen. */
    fun startTake(test: TestScope) {
        if (session.state.value.recording.armedTrack == null) session.arm(project.tracks.first().id)
        test.runCurrent()
        session.record()
        test.runCurrent()
        test.advanceTimeBy(TAKE_STARTS_MS)
        test.runCurrent()
    }

    fun close() = scope.cancel()

    private companion object {
        /** One tick of the recording mirror, after which the session's state carries the count-in. */
        const val TAKE_STARTS_MS = 101L
    }
}
