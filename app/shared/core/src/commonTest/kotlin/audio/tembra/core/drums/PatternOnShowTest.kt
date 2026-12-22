package audio.tembra.core.drums

import audio.tembra.core.drums.DrumFixtures.drumTrack
import audio.tembra.core.drums.DrumFixtures.drumTrackId
import audio.tembra.core.drums.DrumFixtures.patternClip
import audio.tembra.core.drums.DrumFixtures.patternId
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.ProjectFixtures
import audio.tembra.core.project.SplitClip
import audio.tembra.core.project.TrackId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Which pattern the sequencer shows (spec FR-005, FR-010; data-model §9). */
class PatternOnShowTest {

    /** An audio track, then Drums with patterns 1 (bars 1–2) and 2 (bars 5–8), then Drums 2 with pattern 3 (bars 3–4). */
    private val project: Project = ProjectFixtures.project(
        ProjectFixtures.track(1),
        drumTrack(1, patternClip(1, start = 0.0, length = 8.0), patternClip(2, start = 16.0, length = 16.0)),
        drumTrack(2, patternClip(3, start = 8.0, length = 8.0)),
    )

    private fun shown(n: Int, track: Int, start: Double) = PatternOnShow.Shown(patternId(n), drumTrackId(track), Beats(start))

    private fun resolve(project: Project = this.project, request: PadsRequest? = null, last: PatternOnShow.Shown? = null, playhead: Double = 0.0): PatternOnShow =
        PatternOnShow.resolve(project, request, last, Beats(playhead))

    @Test
    fun aClipRequestWins() {
        assertEquals(shown(3, track = 2, start = 8.0), resolve(request = PadsRequest.Clip(patternId(3)), last = shown(1, 1, 0.0)))
        // A clip that is not there is no request: the last on show stays.
        assertEquals(shown(2, 1, 16.0), resolve(request = PadsRequest.Clip(ClipId("gone")), last = shown(2, 1, 16.0)))
    }

    @Test
    fun aTrackRequestTakesTheClipUnderThePlayheadThenTheNextThenTheLastBeforeIt() {
        val request = PadsRequest.Track(drumTrackId(1))
        assertEquals(shown(1, 1, 0.0), resolve(request = request, playhead = 3.0))
        assertEquals(shown(2, 1, 16.0), resolve(request = request, playhead = 20.0))
        // Between the two clips: the next after the playhead.
        assertEquals(shown(2, 1, 16.0), resolve(request = request, playhead = 10.0))
        // Behind the last: the last before it.
        assertEquals(shown(2, 1, 16.0), resolve(request = request, playhead = 80.0))
        // The request names the track, whatever was last on show.
        assertEquals(shown(3, 2, 8.0), resolve(request = PadsRequest.Track(drumTrackId(2)), last = shown(1, 1, 0.0), playhead = 0.0))
    }

    @Test
    fun aRequestedTrackWithoutAClipShowsItsOwnEmptyStateUntilItHoldsOne() {
        val empty = project.copy(tracks = project.tracks.adding(drumTrack(3)))
        val request = PadsRequest.Track(drumTrackId(3))
        assertEquals(PatternOnShow.NoPattern(drumTrackId(3)), resolve(empty, request = request, last = shown(1, 1, 0.0)))
        // Without the request the rule goes on to the steps that follow: the last on show.
        assertEquals(shown(1, 1, 0.0), resolve(empty, last = shown(1, 1, 0.0)))
        // A clip on that track ends the empty state and is shown.
        val filled = empty.copy(tracks = empty.tracks.replacingAt(3, drumTrack(3, patternClip(9, start = 4.0, length = 4.0))))
        assertEquals(shown(9, 3, 4.0), resolve(filled, request = request, last = shown(1, 1, 0.0)))
        // The track itself gone: resolved as without the request.
        assertEquals(shown(1, 1, 0.0), resolve(project, request = request, last = shown(1, 1, 0.0)))
        // A request for an audio track is none.
        assertEquals(shown(1, 1, 0.0), resolve(project, request = PadsRequest.Track(ProjectFixtures.trackId(1)), last = shown(1, 1, 0.0)))
    }

    @Test
    fun theLastOnShowStaysWhileItsClipExistsWhereverThePlayheadIs() {
        assertEquals(shown(2, 1, 16.0), resolve(last = shown(2, 1, 16.0), playhead = 2.0))
        // It reports the clip as it is now: moved to another track, another start.
        assertEquals(shown(3, 2, 8.0), resolve(last = PatternOnShow.Shown(patternId(3), drumTrackId(1), Beats(40.0)), playhead = 2.0))
    }

    @Test
    fun afterASplitTheHalfThatBeginsWhereItBeganIsShownAndTheUndoBringsTheClipBack() {
        val split = assertIs<EditResult.Applied>(ProjectEditor.apply(project, SplitClip(patternId(2), Beats(24.0), ClipId("left"), ClipId("right")))).project
        val last = shown(2, 1, 16.0)
        val afterSplit = resolve(split, last = last, playhead = 30.0)
        assertEquals(PatternOnShow.Shown(ClipId("left"), drumTrackId(1), Beats(16.0)), afterSplit)
        // Undo: the left half is gone and the clip that begins where it began is the original.
        assertEquals(shown(2, 1, 16.0), resolve(project, last = assertIs<PatternOnShow.Shown>(afterSplit), playhead = 30.0))
    }

    @Test
    fun withoutALastTheClipUnderThePlayheadOnTheUppermostDrumTrackThatHasOneThere() {
        assertEquals(shown(1, 1, 0.0), resolve(playhead = 4.0))
        // Drums has nothing at bar 3; Drums 2 has.
        assertEquals(shown(3, 2, 8.0), resolve(playhead = 9.0))
        // A last on show whose clip and place are gone falls through to the same step.
        assertEquals(shown(3, 2, 8.0), resolve(last = PatternOnShow.Shown(ClipId("gone"), drumTrackId(1), Beats(64.0)), playhead = 9.0))
    }

    @Test
    fun otherwiseTheEarliestClipOfTheUppermostDrumTrackThatHasAny() {
        assertEquals(shown(1, 1, 0.0), resolve(playhead = 200.0))
        val firstEmpty = ProjectFixtures.project(drumTrack(1), drumTrack(2, patternClip(3, start = 8.0, length = 8.0), patternClip(4, start = 32.0, length = 4.0)))
        assertEquals(shown(3, 2, 8.0), resolve(firstEmpty, playhead = 200.0))
    }

    @Test
    fun withoutAnyClipTheUppermostDrumTracksEmptyStateAndWithoutADrumTrackNone() {
        val noClips = ProjectFixtures.project(ProjectFixtures.track(1), drumTrack(2), drumTrack(1))
        assertEquals(PatternOnShow.NoPattern(drumTrackId(2)), resolve(noClips))
        assertEquals(PatternOnShow.NoPattern(drumTrackId(2)), resolve(noClips, last = shown(1, 1, 0.0)))
        assertEquals(PatternOnShow.NoDrumTrack, resolve(ProjectFixtures.project(ProjectFixtures.track(1))))
        assertEquals(PatternOnShow.NoDrumTrack, resolve(ProjectFixtures.empty, request = PadsRequest.Track(TrackId("nope"))))
    }
}
