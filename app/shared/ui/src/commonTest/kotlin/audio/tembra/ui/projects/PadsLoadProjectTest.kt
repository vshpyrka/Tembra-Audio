package audio.tembra.ui.projects

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.project.AudioAsset
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.AudioFormat
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipTemplate
import audio.tembra.core.project.Project
import audio.tembra.core.project.effectCount
import audio.tembra.core.project.isDrum
import audio.tembra.core.project.lengthBeats
import audio.tembra.core.project.rackTargets
import audio.tembra.core.project.stepGrid
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.projects.ImportResult
import audio.tembra.data.projects.ProjectValidator
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The load project of feature 014 (spec SC-008; contracts/document-and-session.md §6; T134): feature 013's load
 * project, unchanged, with four drum tracks appended, each one pattern clip from the start playing a four-bar pattern
 * with every step of every sound filled, built through the editor and accepted by the validator.
 */
class PadsLoadProjectTest {

    /** The demo's loops are 31 s at 48 kHz. */
    private companion object {
        const val LOOP_FRAMES = 31L * 48_000
    }

    /** The import of the demo's loop [loop] (0…3) as the repository answers it. */
    private fun accepted(loop: Int): ImportResult.Accepted {
        val fileName = DemoProject.LOOPS[loop].fileName
        val id = AudioAssetId("abcd"[loop].toString().repeat(64))
        val asset = AudioAsset(fileName, AudioFormat.Wav, channels = 1, sampleRate = 48_000, frames = LOOP_FRAMES, byteSize = 96_044)
        return ImportResult.Accepted(id, asset, ClipTemplate.forAsset(id, asset), true, "/fake/audio/$fileName", "/fake/cache/$fileName.peaks")
    }

    private val loops = List(EffectsLoadProject.TRACKS) { accepted(it % DemoProject.LOOPS.size) }

    private suspend fun empty(): Project = FakeProjectRepository().create(PadsLoadProject.NAME, PadsLoadProject.ID)

    @Test
    fun theEffectsLoadProjectIsKeptWholeAndFourDrumTracksFollowIt() = runTest {
        val empty = empty()
        val effects = assertNotNull(EffectsLoadProject.build(empty, loops))
        val project = assertNotNull(PadsLoadProject.build(empty, loops))
        assertEquals(12, project.tracks.size)
        // Each build draws its own ids; what the tracks hold is compared.
        assertEquals(effects.tracks.map { it.name }, project.tracks.take(8).map { it.name }, "the eight tracks come first, in their order")
        for ((built, kept) in project.tracks.take(8).zip(effects.tracks)) {
            assertEquals(kept.clips.map { it.assetId to it.startBeats }, built.clips.map { it.assetId to it.startBeats }, "the clips of ${kept.name}")
            assertEquals(kept.effects.chain.map { it.type to it.settings }, built.effects.chain.map { it.type to it.settings }, "the rack of ${kept.name}")
        }
        assertEquals(effects.masterEffects.chain.map { it.type to it.settings }, project.masterEffects.chain.map { it.type to it.settings })
        assertEquals(26, project.rackTargets.sumOf { project.effectCount(it) }, "the drum tracks' racks are empty")
        assertEquals(List(4) { true }, project.tracks.drop(8).map { it.isDrum })
        assertEquals(listOf("Drums", "Drums 2", "Drums 3", "Drums 4"), project.tracks.drop(8).map { it.name })
    }

    @Test
    fun everyDrumTrackPlaysAFourBarPatternWithEveryStepOfEverySoundFilled() = runTest {
        val project = assertNotNull(PadsLoadProject.build(empty(), loops))
        val grid = project.stepGrid
        assertEquals(16, grid.stepsPerBar, "the project is in 4/4")
        for (track in project.tracks.drop(8)) {
            val clips = assertNotNull(track.drums).patternClips
            assertEquals(1, clips.size, "one pattern clip on ${track.name}")
            val clip = clips.single()
            assertEquals(Beats.Zero, clip.startBeats)
            assertEquals(PadsLoadProject.BARS, clip.pattern.bars)
            assertEquals(DrumSound.entries.size * PadsLoadProject.BARS * grid.stepsPerBar, clip.pattern.hits.size, "512 hits on ${track.name}")
            for (bar in 0 until PadsLoadProject.BARS) {
                for (step in 0 until grid.stepsPerBar) {
                    for (sound in DrumSound.entries) assertTrue(StepAddress(sound, bar, step) in clip.pattern.hits, "$sound at $bar.$step")
                }
            }
            assertEquals(setOf(HitLevel.Soft, HitLevel.Normal, HitLevel.Accent), clip.pattern.hits.values.toSet(), "the levels take turns")
        }
    }

    @Test
    fun theDrumsPlayFromTheStartToTheEndOfTheAudioInWholeBars() = runTest {
        val empty = empty()
        val audioEnd = assertNotNull(EffectsLoadProject.build(empty, loops)).lengthBeats.value
        val project = assertNotNull(PadsLoadProject.build(empty, loops))
        val bar = project.stepGrid.barBeats
        for (track in project.tracks.drop(8)) {
            val clip = assertNotNull(track.drums).patternClips.single()
            val length = clip.lengthBeats.value
            assertEquals(0.0, length % bar, 1e-9, "a whole number of bars")
            assertTrue(length >= audioEnd && length < audioEnd + bar, "the clip of ${track.name} ends in the bar the audio ends in: $length for $audioEnd")
        }
    }

    @Test
    fun theDocumentIsOneTheAppAccepts() = runTest {
        val project = assertNotNull(PadsLoadProject.build(empty(), loops))
        assertEquals(emptyList(), ProjectValidator.validate(project))
    }
}
