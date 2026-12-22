package audio.tembra.core.project

import audio.tembra.core.drums.DrumFixtures.drumTrack
import audio.tembra.core.drums.DrumFixtures.drumTrackId
import audio.tembra.core.drums.DrumFixtures.patternClip
import audio.tembra.core.drums.DrumFixtures.patternId
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.ProjectFixtures.clip
import audio.tembra.core.project.ProjectFixtures.clipId
import audio.tembra.core.project.ProjectFixtures.project
import audio.tembra.core.project.ProjectFixtures.track
import audio.tembra.core.project.ProjectFixtures.trackId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The derived values that read both kinds of clip (feature 014; data-model §1.10; spec FR-074). */
class ProjectDerivedDrumsTest {

    /** An audio track with the 64-beat loop from beat 4, Drums with patterns 1 (beats 0–8) and 2 (beats 72–80), an empty Drums 2. */
    private val project: Project = project(
        track(1, clip(1, 4.0)),
        drumTrack(1, patternClip(1, start = 0.0, length = 8.0), patternClip(2, start = 72.0, length = 8.0, name = "Pattern 9")),
        drumTrack(2),
    )

    @Test
    fun aTrackWithDrumsIsADrumTrack() {
        assertEquals(listOf(false, true, true), project.tracks.map { it.isDrum })
        assertEquals(listOf(drumTrackId(1), drumTrackId(2)), project.drumTracks.map { it.id })
        assertTrue(project.hasDrums)
        assertFalse(project(track(1)).hasDrums)
        assertFalse(ProjectFixtures.empty.hasDrums)
    }

    @Test
    fun theSpansOfATrackCoverBothKinds() {
        assertEquals(listOf(ClipSpan(clipId(1), Beats(4.0), Beats(68.0))), project.spans(project.tracks[0]))
        assertEquals(
            listOf(ClipSpan(patternId(1), Beats(0.0), Beats(8.0)), ClipSpan(patternId(2), Beats(72.0), Beats(80.0))),
            project.spans(project.tracks[1]),
        )
        assertEquals(emptyList(), project.spans(project.tracks[2]))
    }

    @Test
    fun aSpanIsFreeWhenNoClipCrossesItAndTheFirstFreeStartSkipsWhatIsInTheWay() {
        val spans = project.spans(project.tracks[1])
        assertTrue(spanIsFree(spans, start = 8.0, length = 64.0))
        assertFalse(spanIsFree(spans, start = 7.0, length = 2.0))
        assertFalse(spanIsFree(spans, start = 70.0, length = 4.0))
        assertTrue(spanIsFree(emptyList(), start = 0.0, length = 4.0))
        assertEquals(8.0, firstFreeStart(spans, requested = 2.0, length = 4.0))
        assertEquals(80.0, firstFreeStart(spans, requested = 2.0, length = 65.0))
        assertEquals(20.0, firstFreeStart(spans, requested = 20.0, length = 4.0))
    }

    @Test
    fun clipsOfBothKindsAreFoundAndCountedApart() {
        assertEquals(patternId(2), project.findPatternClip(patternId(2))?.id)
        assertNull(project.findPatternClip(clipId(1)))
        assertNull(project.findClip(patternId(1)))
        assertEquals(trackId(1), project.trackOf(clipId(1))?.id)
        assertEquals(drumTrackId(1), project.trackOf(patternId(2))?.id)
        assertNull(project.trackOf(ClipId("nope")))
        assertEquals(1, project.clipCount)
        assertEquals(2, project.patternClipCount)
    }

    @Test
    fun theProjectsLengthIsTheEndOfItsLastClipOfEitherKind() {
        assertEquals(Beats(80.0), project.lengthBeats)
        val audioLast = project(track(1, clip(1, 40.0)), drumTrack(1, patternClip(1, start = 0.0, length = 8.0)))
        assertEquals(Beats(104.0), audioLast.lengthBeats)
        assertEquals(Beats(8.0), project(drumTrack(1, patternClip(1, start = 0.0, length = 8.0))).lengthBeats)
        assertEquals(Beats.Zero, project(drumTrack(1)).lengthBeats)
        assertEquals(40.0, project.lengthSeconds)
    }

    @Test
    fun theNextNamesCountPastTheHighestInUse() {
        assertEquals("Drums 3", project.nextDrumTrackName())
        assertEquals("Pattern 10", project.nextPatternName())
        assertEquals("Drums", ProjectFixtures.empty.nextDrumTrackName())
        assertEquals("Pattern 1", ProjectFixtures.empty.nextPatternName())
        assertEquals("Drums", project(track(1, name = "Drums 4")).nextDrumTrackName())
        assertEquals("Drums 5", project(track(1, name = "Drums 4"), track(2, name = "Drums")).nextDrumTrackName())
    }

    @Test
    fun theGridIsTheSignatures() {
        assertEquals(StepGrid.of(TimeSignature.FourFour), project.stepGrid)
        assertEquals(14, project.copy(timeSignature = TimeSignature.SevenEight).stepGrid.stepsPerBar)
    }
}
