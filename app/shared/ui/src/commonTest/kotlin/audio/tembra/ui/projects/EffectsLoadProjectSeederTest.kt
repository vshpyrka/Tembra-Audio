package audio.tembra.ui.projects

import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AudioAsset
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.AudioFormat
import audio.tembra.core.project.Beats
import audio.tembra.core.project.clipEndBeats
import audio.tembra.core.project.lengthSeconds
import audio.tembra.core.project.ClipTemplate
import audio.tembra.core.project.Project
import audio.tembra.core.project.effectCount
import audio.tembra.core.project.effectsSounding
import audio.tembra.core.project.rackTargets
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.FakeDemoAudioSource
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.projects.ImportResult
import audio.tembra.data.projects.ProjectValidator
import audio.tembra.ui.perf.PerfAnchors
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The load project's seeder (feature 013, spec SC-005; contracts/perf-instrumentation.md, phase `effects-load`; T149):
 * after the startup it builds, once and under a fixed id, a project of eight tracks that each play one of the demo's
 * loops, with an equaliser and a compressor on every track, a reverb on tracks 1, 4 and 7, a delay on 2, 5 and 8, a
 * distortion on 3 and 6, and an equaliser and a compressor on the master: 26 effects. Seeding twice changes nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EffectsLoadProjectSeederTest {

    /** The demo's loops are 31 s at 48 kHz. */
    private companion object {
        const val LOOP_FRAMES = 31L * 48_000
    }

    private val loops = DemoProject.LOOPS.associate { it.name to it.name.encodeToByteArray() }

    /** What the repository answers for the import of the demo's loop [loop] (0…3): an asset under that loop's own content id. */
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
        val seeder = EffectsLoadProjectSeeder(repository, FakeDemoAudioSource(loops), scope, beforeStart)
        repeat(times) { seeder.seed() }
        runCurrent()
        scope.cancel()
        return assertNotNull(repository.saved[EffectsLoadProject.ID], "the load project was not saved")
    }

    @Test
    fun theProjectHasEightTracksEachPlayingADemoLoopFromTheStart() = runTest {
        var started = 0
        val repository = repository()
        val project = seeded(repository, beforeStart = { started++ })
        assertEquals(1, started, "the startup is awaited once")
        assertEquals(EffectsLoadProject.NAME, repository.library().first().entry(EffectsLoadProject.ID)?.name)
        assertEquals(PerfAnchors.PROJECTS_CARD_EFFECTS_LOAD, ProjectsTestTags.card(EffectsLoadProject.ID), "the journeys find the card by its fixed id")
        assertEquals(8, project.tracks.size)
        assertEquals(listOf("drums", "bass", "keys", "pad", "drums", "bass", "keys", "pad"), project.tracks.map { it.name })
        for (track in project.tracks) {
            assertEquals(2, track.clips.size, "each loop plays twice in a row on ${track.name}")
            val (first, second) = track.clips
            assertEquals(Beats.Zero, first.startBeats, "the clip of ${track.name}")
            assertEquals(project.clipEndBeats(first), second.startBeats, "the copy follows at once on ${track.name}")
            assertTrue(first.assetId in project.assets, "the clip of ${track.name} has its asset")
            assertEquals(first.assetId, second.assetId)
        }
        assertEquals(
            List(8) { "importAudio(effectsLoad, ${DemoProject.LOOPS[it % 4].fileName})" },
            repository.calls.filter { it.startsWith("importAudio") },
            "each loop is imported into the library as a chosen file is",
        )
    }

    @Test
    fun theRacksHoldTheTwentySixEffectsOfTheSuccessCriterion() = runTest {
        val project = seeded(repository())
        val eq = EffectType.ParametricEq
        val compressor = EffectType.Compressor
        assertEquals(
            listOf(
                listOf(eq, compressor, EffectType.Reverb),
                listOf(eq, compressor, EffectType.Delay),
                listOf(eq, compressor, EffectType.Distortion),
                listOf(eq, compressor, EffectType.Reverb),
                listOf(eq, compressor, EffectType.Delay),
                listOf(eq, compressor, EffectType.Distortion),
                listOf(eq, compressor, EffectType.Reverb),
                listOf(eq, compressor, EffectType.Delay),
            ),
            project.tracks.map { track -> track.effects.chain.map { it.type } },
        )
        assertEquals(listOf(eq, compressor), project.masterEffects.chain.map { it.type })
        assertEquals(26, project.rackTargets.sumOf { project.effectCount(it) })
        assertEquals(26, project.rackTargets.sumOf { project.effectsSounding(it) }, "every rack and every effect is on")
        // A flat equaliser passes the sound untouched and loads nothing: the project's equalisers shape it.
        val equalisers = project.rackTargets.flatMap { target -> project.racks(target) }.filter { it.type == eq }
        assertEquals(9, equalisers.size)
        for (equaliser in equalisers) assertNotEquals(EqSettings.Default, equaliser.settings)
        assertEquals(emptyList(), ProjectValidator.validate(project), "the document is one the app accepts")
    }

    @Test
    fun theProjectLastsLongerThanTheJourneysDrag() = runTest {
        val project = seeded(repository())
        assertTrue(project.lengthSeconds >= EffectsLoadProject.MIN_LENGTH_SECONDS, "length ${project.lengthSeconds} s")
    }

    /** A project built before each loop played twice (about 31 s) is replaced; the built one stays. */
    @Test
    fun aShortProjectFromAnEarlierBuildIsBuiltAgain() = runTest {
        val repository = repository()
        repository.create(EffectsLoadProject.NAME, EffectsLoadProject.ID)
        val project = seeded(repository)
        assertEquals(1, repository.calls.count { it == "delete(${EffectsLoadProject.ID.value})" })
        assertEquals(8, project.tracks.size)
        assertEquals(1, repository.library().first().entries.count { it.id == EffectsLoadProject.ID })
    }

    @Test
    fun seedingTwiceChangesNothing() = runTest {
        val repository = repository()
        val first = seeded(repository, times = 2)
        assertEquals(1, repository.calls.count { it.startsWith("create(") }, "a second call in the same launch builds nothing")
        // A later launch finds the project in the library.
        val again = seeded(repository)
        assertEquals(first, again)
        assertEquals(1, repository.calls.count { it.startsWith("create(") })
        assertEquals(1, repository.calls.count { it.startsWith("save(") })
        assertEquals(1, repository.library().first().entries.count { it.id == EffectsLoadProject.ID })
    }

    private fun Project.racks(target: RackTarget) = when (target) {
        is RackTarget.Track -> tracks.first { it.id == target.id }.effects.chain
        RackTarget.Master -> masterEffects.chain
    }
}
