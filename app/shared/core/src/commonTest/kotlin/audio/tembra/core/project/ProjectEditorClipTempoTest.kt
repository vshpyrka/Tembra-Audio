package audio.tembra.core.project

import audio.tembra.core.metronome.Tempo
import audio.tembra.core.project.ProjectFixtures.clip
import audio.tembra.core.project.ProjectFixtures.clipId
import audio.tembra.core.project.ProjectFixtures.project
import audio.tembra.core.project.ProjectFixtures.track
import audio.tembra.core.project.ProjectFixtures.trackId
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Clips follow the project tempo (contracts/clip-tempo.md). The fixtures' loop is 32 s of 48 kHz audio: 64 beats at
 * its clip tempo of 120 BPM, 24 000 frames per beat there.
 */
class ProjectEditorClipTempoTest {

    private fun applied(result: EditResult): Project = assertIs<EditResult.Applied>(result).project

    private fun rejected(result: EditResult): EditRejection = assertIs<EditResult.Rejected>(result).reason

    private fun assertClose(expected: Double, actual: Double) = assertTrue(abs(expected - actual) < 1e-6, "expected $expected, was $actual")

    @Test
    fun aClipThatFollowsKeepsItsLengthInBeatsAtEveryProjectTempo() {
        val base = project(track(1, clip(1, 0.0)))
        for (bpm in listOf(40, 90, 120, 160, 240)) {
            val project = applied(ProjectEditor.apply(base, SetTempo(Tempo(bpm))))
            assertClose(64.0, project.clipLengthBeats(project.findClip(clipId(1))!!).value)
            assertClose(64.0, project.lengthBeats.value)
        }
    }

    @Test
    fun aClipWithTheSwitchOffKeepsItsOwnSpeed() {
        val base = project(track(1, clip(1, 0.0, followsTempo = false)))
        val faster = applied(ProjectEditor.apply(base, SetTempo(Tempo(240))))
        assertClose(128.0, faster.clipLengthBeats(faster.findClip(clipId(1))!!).value)
        assertEquals(faster.tempoMap, faster.clipTempoMap(faster.findClip(clipId(1))!!))
    }

    @Test
    fun theClipTempoMapIsTheClipsOwnWhileItFollowsAndTheProjectsOtherwise() {
        val project = project(track(1, clip(1, 0.0, tempo = Tempo(100)), clip(2, 70.0, tempo = Tempo(100), followsTempo = false)), tempo = Tempo(150))
        assertEquals(Tempo(100), project.clipTempoMap(project.findClip(clipId(1))!!).tempo)
        assertEquals(Tempo(150), project.clipTempoMap(project.findClip(clipId(2))!!).tempo)
    }

    @Test
    fun theSwitchChangesOnlyTheFlagAndOffThenOnRestoresTheClip() {
        val base = applied(ProjectEditor.apply(project(track(1, clip(1, 4.0, tempo = Tempo(100)))), SetTempo(Tempo(160))))
        val off = applied(ProjectEditor.apply(base, SetFollowsTempo(clipId(1), false)))
        assertEquals(base.findClip(clipId(1))!!.copy(followsTempo = false), off.findClip(clipId(1)))
        assertEquals(Tempo(100), off.findClip(clipId(1))!!.tempo)
        assertEquals(base, applied(ProjectEditor.apply(off, SetFollowsTempo(clipId(1), true))))
    }

    @Test
    fun theSwitchOnAnUnknownClipIsRejectedAndMayCreateAnOverlap() {
        assertEquals(EditRejection.UnknownClip(clipId(9)), rejected(ProjectEditor.apply(project(track(1, clip(1, 0.0))), SetFollowsTempo(clipId(9), false))))
        val twoHalves = project(track(1, clip(1, 0.0, length = 768_000), clip(2, 32.0, offset = 768_000, length = 768_000)), tempo = Tempo(240))
        val off = applied(ProjectEditor.apply(twoHalves, SetFollowsTempo(clipId(1), false)))
        assertEquals(twoHalves.tracks[0].clips.map { it.startBeats }, off.tracks[0].clips.map { it.startBeats })
        assertTrue(off.clipEndBeats(off.findClip(clipId(1))!!).value > 32.0, "the first half now runs on past the second's start")
    }

    @Test
    fun aSplitCutsTheAudioAtTheBeatInTheClipsOwnTempo() {
        val project = project(track(1, clip(1, 0.0, tempo = Tempo(120))), tempo = Tempo(240))
        val after = applied(ProjectEditor.apply(project, SplitClip(clipId(1), Beats(32.0), ClipId("l"), ClipId("r"))))
        val (left, right) = after.tracks[0].clips
        assertEquals(768_000L, left.lengthFrames)
        assertEquals(768_000L, right.offsetFrames)
        assertEquals(768_000L, right.lengthFrames)
        assertClose(32.0, right.startBeats.value)
        assertClose(64.0, after.clipEndBeats(right).value)
    }

    @Test
    fun theHalvesOfASplitKeepTheClipsTempoAndSwitch() {
        for (follows in listOf(true, false)) {
            val project = project(track(1, clip(1, 0.0, tempo = Tempo(100), followsTempo = follows)))
            val after = applied(ProjectEditor.apply(project, SplitClip(clipId(1), Beats(10.0), ClipId("l"), ClipId("r"))))
            assertEquals(listOf(Tempo(100), Tempo(100)), after.tracks[0].clips.map { it.tempo })
            assertEquals(listOf(follows, follows), after.tracks[0].clips.map { it.followsTempo })
        }
    }

    @Test
    fun aSplitOfAClipThatDoesNotFollowKeepsTheOldArithmetic() {
        val project = project(track(1, clip(1, 0.0, tempo = Tempo(120), followsTempo = false)), tempo = Tempo(240))
        val after = applied(ProjectEditor.apply(project, SplitClip(clipId(1), Beats(32.0), ClipId("l"), ClipId("r"))))
        assertEquals(384_000L, after.tracks[0].clips[0].lengthFrames)
    }

    @Test
    fun theSplitEdgeIsMeasuredInTimelineSeconds() {
        // At 240 BPM 0.01 s is 0.04 beats; at the clip's 120 BPM the same 0.03 beats would be 0.015 s.
        val project = project(track(1, clip(1, 0.0, tempo = Tempo(120))), tempo = Tempo(240))
        assertEquals(EditRejection.SplitTooCloseToEdge, rejected(ProjectEditor.apply(project, SplitClip(clipId(1), Beats(0.03)))))
        assertEquals(EditRejection.SplitTooCloseToEdge, rejected(ProjectEditor.apply(project, SplitClip(clipId(1), Beats(63.97)))))
        assertIs<EditResult.Applied>(ProjectEditor.apply(project, SplitClip(clipId(1), Beats(0.05))))
    }

    private val takeAssetId = AudioAssetId("c".repeat(64))

    private fun takeOf(trackId: TrackId, start: Double, frames: Long) = RecordTake(
        trackId = trackId,
        assetId = takeAssetId,
        asset = AudioAsset(fileName = "Take 1.wav", format = AudioFormat.Wav, channels = 1, sampleRate = 48000, frames = frames, byteSize = frames * 3 + 44),
        clipId = ClipId("take"),
        clip = ClipTemplate(assetId = takeAssetId, name = "Take 1", offsetFrames = 0, lengthFrames = frames),
        startBeats = Beats(start),
    )

    @Test
    fun aTakeOverAClipAtAnotherTempoLeavesTheRightAudioInTheRightPlaceAndIsNewAtTheProjectsTempo() {
        // The clip was made at 100 BPM (0.6 s a beat, 28 800 frames), the project now runs at 120; the take is 0.5 s =
        // 1 beat.
        val project = project(track(1, clip(1, 0.0, tempo = Tempo(100))), tempo = Tempo(120))
        val after = applied(ProjectEditor.apply(project, takeOf(trackId(1), start = 10.0, frames = 24_000)))
        val (left, take, right) = after.tracks[0].clips
        assertEquals(clipId(1), left.id)
        assertEquals(288_000L, left.lengthFrames)
        assertEquals(Tempo(100), left.tempo)
        assertTrue(left.followsTempo)
        assertEquals(Tempo(120), take.tempo)
        assertTrue(take.followsTempo)
        assertClose(11.0, after.clipEndBeats(take).value)
        assertEquals(ClipId("take-after-clip-1"), right.id)
        assertClose(11.0, right.startBeats.value)
        assertEquals(316_800L, right.offsetFrames)
        assertEquals(1_536_000L, right.offsetFrames + right.lengthFrames)
        assertEquals(Tempo(100), right.tempo)
        assertClose(1_536_000.0 / 28_800.0, after.clipEndBeats(right).value)
        for ((a, b) in after.tracks[0].clips.zipWithNext()) assertTrue(after.clipEndBeats(a).value <= b.startBeats.value + 1e-9)
    }

    @Test
    fun aTakeOverAClipThatDoesNotFollowUsesTheProjectsTempo() {
        val project = project(track(1, clip(1, 0.0, tempo = Tempo(100), followsTempo = false)), tempo = Tempo(120))
        val after = applied(ProjectEditor.apply(project, takeOf(trackId(1), start = 10.0, frames = 24_000)))
        assertEquals(240_000L, after.tracks[0].clips[0].lengthFrames)
        assertFalse(after.tracks[0].clips[0].followsTempo)
    }
}
