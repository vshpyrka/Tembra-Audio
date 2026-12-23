package audio.tembra.ui.session

import audio.tembra.core.project.Project
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.DrumKitSource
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
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent

/**
 * The session over the fakes for the drum tests (feature 014): the fake engine whose calls they read, a repository
 * holding [projects], the kits' source, and a session whose every coroutine runs on the test's [dispatcher]. The
 * engine's blocking dispatcher is an [EngineTestDispatcher], which says which engine calls left the caller's thread
 * and can hold them back; [logged] takes the session's log lines and [messages] its one-shot messages. [close] ends
 * the session's scope: a test that starts a take calls it before it returns, because the recording mirror never idles.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class DrumsTestSession(
    dispatcher: TestDispatcher,
    vararg projects: Project,
    val kits: DrumKitSource = FakeDrumKitSource(),
    /** False when the screen under test takes the session's messages itself: a message goes to one collector. */
    private val collectMessages: Boolean = true,
    /** The view store whose armed settings the session's recorder reads (feature 015); a test with a store of its own passes it. */
    val armed: AutomationViewStore = AutomationViewStore(),
) {
    val scope = CoroutineScope(SupervisorJob() + dispatcher)
    val engine = FakeAudioEngine()
    val repository = FakeProjectRepository(initial = projects.toList())
    val engineDispatcher = EngineTestDispatcher(dispatcher, engine)
    val logged = mutableListOf<String>()
    val messages = mutableListOf<SessionMessage>()
    private val host = FakeBackgroundPlaybackHost()
    val session = ProjectSession(
        repository = repository,
        audio = engine,
        metronome = engine,
        effects = engine,
        drums = engine,
        automation = engine,
        kits = kits,
        preferences = FakeMetronomePreferences(),
        host = host,
        recording = RecordingController(
            audio = engine,
            permission = FakeMicrophonePermission(MicrophonePermissionStatus.Granted),
            routes = FakeAudioRouteMonitor(),
            host = host,
            preferences = FakeTimelinePreferences(),
            repository = repository,
            scope = scope,
            clock = { 0L },
            tokens = { "take-1" },
            mirrorIntervalMs = 100,
        ),
        armed = armed,
        scope = scope,
        overviewReader = { WaveformOverview(channels = 1, frames = 512, completedBaseBuckets = 2, levels = emptyList()) },
        ioDispatcher = dispatcher,
        engineDispatcher = engineDispatcher,
        clock = dispatcher.scheduler.timeSource,
        endWatchIntervalMs = Long.MAX_VALUE, // the end-of-project watcher would keep virtual time from running dry
        log = { logged += it },
    )

    /** Starts the session's observers and the collector of its messages. */
    fun start(test: TestScope) {
        session.start()
        if (collectMessages) scope.launch(CoroutineName("testMessages")) { session.messages.collect { messages += it } }
        test.runCurrent()
    }

    /** Starts the session, if it has not been, and opens [project], bound to the fake engine. */
    suspend fun open(test: TestScope, project: Project) {
        if (!started) {
            started = true
            start(test)
        }
        session.open(project.id)
        test.runCurrent()
    }

    private var started = false

    /** The engine's calls that carry the drums or the arrangement, in order, from call number [from] on. */
    fun drumCalls(from: Int = 0): List<String> = engine.calls.drop(from).filter { call -> DRUM_CALLS.any(call::startsWith) }

    /** The number of engine calls so far: what [drumCalls] takes to list only what follows. */
    fun mark(): Int = engine.calls.size

    /** The loads of kit sounds among the engine's calls. */
    fun loads(): List<String> = engine.calls.filter { it.startsWith("loadDrumSound") }

    /** Arms the audio track and presses Record: a count-in runs, which is a running take to every screen. */
    fun startTake(test: TestScope) {
        session.arm(DrumProjects.audioTrack)
        test.runCurrent()
        session.record()
        test.runCurrent()
        test.advanceTimeBy(TAKE_STARTS_MS)
        test.runCurrent()
    }

    fun close() = scope.cancel()

    private companion object {
        val DRUM_CALLS = listOf("setDrums", "setArrangement", "triggerDrum")

        /** One tick of the recording mirror, after which the session's state carries the count-in. */
        const val TAKE_STARTS_MS = 101L
    }
}
