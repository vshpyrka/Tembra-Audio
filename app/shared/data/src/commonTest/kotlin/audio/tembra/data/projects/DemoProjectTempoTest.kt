package audio.tembra.data.projects

import audio.tembra.core.metronome.Tempo
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.SetFollowsTempo
import audio.tembra.core.project.SetTempo
import audio.tembra.core.project.clipEndBeats
import audio.tembra.core.project.lengthBeats
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Clips follow the project tempo (contracts/clip-tempo.md): the demo project keeps its shape at every tempo. */
class DemoProjectTempoTest {

    private val demo = DemoProject.build(DemoProjectIds.fixed())

    private fun at(bpm: Int, follow: Boolean = true) = assertIs<EditResult.Applied>(ProjectEditor.apply(demo, SetTempo(Tempo(bpm)))).project.let { project ->
        if (follow) {
            project
        } else {
            project.copy(tracks = project.tracks.map { track -> track.copy(clips = track.clips.map { it.copy(followsTempo = false) }.toPersistentList()) }.toPersistentList())
        }
    }

    @Test
    fun theDemoClipsAreMadeAt124AndFollowTheTempo() {
        val clips = demo.tracks.flatMap { it.clips }
        assertEquals(List(5) { Tempo(124) }, clips.map { it.tempo })
        assertTrue(clips.all { it.followsTempo })
    }

    @Test
    fun thePadHalvesMeetAtBeat32AndTheProjectIs64BeatsAtEveryTempo() {
        for (bpm in listOf(124, 160, 90, 240, 40)) {
            val project = at(bpm)
            val (first, second) = project.tracks[3].clips
            assertTrue(abs(project.clipEndBeats(first).value - 32.0) < 1e-3, "first half ends at 32 at $bpm")
            assertEquals(32.0, second.startBeats.value)
            assertTrue(abs(project.lengthBeats.value - 64.0) < 1e-3, "length at $bpm was ${project.lengthBeats.value}")
        }
    }

    @Test
    fun withTheSwitchOffTheOldBehaviourStays() {
        val project = at(160, follow = false)
        val (first, _) = project.tracks[3].clips
        // 30.97 s of audio at 160 BPM is about 82.6 beats: the halves overlap by about 9.3 beats at the half.
        assertTrue(abs(project.clipEndBeats(first).value - 41.3) < 0.1, "was ${project.clipEndBeats(first).value}")
        assertTrue(project.lengthBeats.value > 82.0)
    }

    @Test
    fun offThenOnRestoresTheClipExactly() {
        val first = demo.tracks[3].clips[0]
        val faster = at(160)
        val off = assertIs<EditResult.Applied>(ProjectEditor.apply(faster, SetFollowsTempo(first.id, false))).project
        assertEquals(first.copy(followsTempo = false), off.tracks[3].clips[0])
        val on = assertIs<EditResult.Applied>(ProjectEditor.apply(off, SetFollowsTempo(first.id, true))).project
        assertEquals(faster, on)
    }
}
