package audio.tembra.ui.projects

import audio.tembra.core.automation.automatedTargets
import audio.tembra.core.project.AudioAsset
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.AudioFormat
import audio.tembra.core.project.ClipTemplate
import audio.tembra.core.project.Project
import audio.tembra.core.project.lengthSeconds
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.FakeDemoAudioSource
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.projects.ImportResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The seeder of feature 015's load project (contracts/perf-instrumentation.md "The load project"), held as
 * `EffectsLoadProjectSeederTest` holds feature 013's: after the startup it builds the project once under its fixed id,
 * from the demo's loops imported as chosen files; seeding twice, or in a later launch, changes nothing; with no seed
 * call nothing is built.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutomationLoadProjectSeederTest {

    /** The demo's loops are 31 s at 48 kHz. */
    private companion object {
        const val LOOP_FRAMES = 31L * 48_000
    }

    private val loops = DemoProject.LOOPS.associate { it.name to it.name.encodeToByteArray() }

    private fun accepted(loop: Int): ImportResult.Accepted {
        val fileName = DemoProject.LOOPS[loop].fileName
        val id = AudioAssetId("abcd"[loop].toString().repeat(64))
        val asset = AudioAsset(fileName, AudioFormat.Wav, channels = 1, sampleRate = 48_000, frames = LOOP_FRAMES, byteSize = 96_044)
        return ImportResult.Accepted(id, asset, ClipTemplate.forAsset(id, asset), true, "/fake/audio/$fileName", "/fake/cache/$fileName.peaks")
    }

    /** A repository that accepts the eight imports the seeder makes, the demo's four loops twice over. */
    private fun repository(): FakeProjectRepository = FakeProjectRepository().apply {
        repeat(EffectsLoadProject.TRACKS) { index -> importResults += accepted(index % DemoProject.LOOPS.size) }
    }

    private fun TestScope.seeded(repository: FakeProjectRepository, times: Int = 1, beforeStart: suspend () -> Unit = {}): Project {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val seeder = AutomationLoadProjectSeeder(repository, FakeDemoAudioSource(loops), scope, beforeStart)
        repeat(times) { seeder.seed() }
        runCurrent()
        scope.cancel()
        return assertNotNull(repository.saved[AutomationLoadProject.ID], "the load project was not saved")
    }

    @Test
    fun theProjectIsBuiltAfterTheStartupUnderItsFixedId() = runTest {
        var started = 0
        val repository = repository()
        val project = seeded(repository, beforeStart = { started++ })
        assertEquals(1, started, "the startup is awaited once")
        assertEquals(AutomationLoadProject.NAME, repository.library().first().entry(AutomationLoadProject.ID)?.name)
        assertEquals("projects.card.automationLoad", ProjectsTestTags.card(AutomationLoadProject.ID), "the journeys find the card by its fixed id")
        assertEquals(8, project.tracks.size)
        assertEquals(33, project.automatedTargets.size, "the curves are in the document that was saved")
        assertEquals(
            List(8) { "importAudio(automationLoad, ${DemoProject.LOOPS[it % 4].fileName})" },
            repository.calls.filter { it.startsWith("importAudio") },
            "each loop is imported into the library as a chosen file is",
        )
        assertTrue(project.lengthSeconds >= AutomationLoadProject.MIN_LENGTH_SECONDS, "length ${project.lengthSeconds} s")
    }

    @Test
    fun seedingTwiceOrInALaterLaunchChangesNothing() = runTest {
        val repository = repository()
        val first = seeded(repository, times = 2)
        assertEquals(1, repository.calls.count { it.startsWith("create(") }, "a second call in the same launch builds nothing")
        val again = seeded(repository)
        assertEquals(first, again)
        assertEquals(1, repository.calls.count { it.startsWith("create(") })
        assertEquals(1, repository.calls.count { it.startsWith("save(") })
        assertEquals(1, repository.library().first().entries.count { it.id == AutomationLoadProject.ID })
    }

    @Test
    fun aShortProjectFromAnEarlierBuildIsBuiltAgain() = runTest {
        val repository = repository()
        repository.create(AutomationLoadProject.NAME, AutomationLoadProject.ID)
        val project = seeded(repository)
        assertEquals(1, repository.calls.count { it == "delete(${AutomationLoadProject.ID.value})" })
        assertEquals(8, project.tracks.size)
        assertEquals(33, project.automatedTargets.size)
    }

    @Test
    fun withoutASeedNothingIsBuilt() = runTest {
        val repository = repository()
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        AutomationLoadProjectSeeder(repository, FakeDemoAudioSource(loops), scope)
        runCurrent()
        scope.cancel()
        assertNull(repository.saved[AutomationLoadProject.ID])
        assertEquals(emptyList(), repository.calls, "the seeder asks nothing of the library until it is asked to seed")
    }
}
