package audio.tembra.ui.pads

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.PadsRequest
import audio.tembra.core.drums.PatternOnShow
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.TrackId
import audio.tembra.data.projects.PadsViewState
import audio.tembra.ui.timeline.Selection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The sequencer's view state between visits (feature 014, T047; data-model §4.2, §7): the open project's saved
 * conveniences, the pattern last on show, and the two hand-overs between Timeline and Pads, each taken once and never
 * part of what is saved.
 */
class PadsViewStoreTest {

    private val store = PadsViewStore()
    private val first = ProjectId("first")
    private val second = ProjectId("second")
    private val saved = PadsViewState(pattern = ClipId("p2"), sound = DrumSound.Snare, bar = 1, loop = false, follow = true)

    @Test
    fun theOpenProjectsStateIsLoadedOnceAndAnotherProjectReplacesIt() {
        assertEquals(PadsViewState(), store.state.value)
        store.open(first, saved)
        assertEquals(first, store.projectId)
        assertEquals(saved, store.state.value)

        store.update { it.copy(sound = DrumSound.Crash) }
        store.open(first, saved) // the same project, seen again: what the user changed since stays
        assertEquals(DrumSound.Crash, store.state.value.sound)

        store.shown(PatternOnShow.Shown(ClipId("p2"), TrackId("drums"), Beats(16.0)))
        store.open(second, PadsViewState())
        assertEquals(second, store.projectId)
        assertEquals(PadsViewState(), store.state.value)
        assertNull(store.lastShown, "another project's pattern is not this project's last")
    }

    @Test
    fun anUpdateReplacesTheStateAndAnEqualResultChangesNothing() {
        store.open(first, saved)
        val before = store.state.value
        store.update { it.copy(bar = 1) }
        assertEquals(before, store.state.value)
        store.update { it.copy(bar = 0, loop = true) }
        assertEquals(saved.copy(bar = 0, loop = true), store.state.value)
    }

    @Test
    fun thePatternOnShowIsRememberedWithItsTrackAndStartAndNamedInTheSavedState() {
        store.open(first, PadsViewState())
        val shown = PatternOnShow.Shown(ClipId("p1"), TrackId("drums"), Beats(32.0))
        store.shown(shown)
        assertEquals(shown, store.lastShown)
        assertEquals(ClipId("p1"), store.state.value.pattern)

        // The same pattern seen again, moved: its bar stays. Another pattern starts at its first bar.
        store.update { it.copy(bar = 2) }
        store.shown(shown.copy(startBeats = Beats(48.0)))
        assertEquals(2, store.state.value.bar)
        assertEquals(Beats(48.0), store.lastShown?.startBeats)
        store.shown(PatternOnShow.Shown(ClipId("p2"), TrackId("drums"), Beats(0.0)))
        assertEquals(PadsViewState(pattern = ClipId("p2"), bar = 0), store.state.value)
    }

    @Test
    fun aRequestFromTimelineIsTakenOnce() {
        assertNull(store.takeRequest())
        store.ask(PadsRequest.Track(TrackId("drums")))
        store.ask(PadsRequest.Clip(ClipId("p3"))) // the later request is the one that counts
        assertEquals(PadsRequest.Clip(ClipId("p3")), store.takeRequest())
        assertNull(store.takeRequest())
    }

    @Test
    fun aSelectionLeftForTimelineIsTakenOnce() {
        assertNull(store.takeTimelineSelection())
        val selection = Selection.ClipSelected(TrackId("drums"), ClipId("p4"))
        store.leaveForTimeline(selection)
        assertEquals(selection, store.timelineSelection)
        assertEquals(selection, store.takeTimelineSelection())
        assertNull(store.takeTimelineSelection())
        assertNull(store.timelineSelection)
    }

    @Test
    fun neitherHandOverIsPartOfWhatIsSaved() {
        store.open(first, saved)
        store.ask(PadsRequest.Track(TrackId("drums")))
        store.leaveForTimeline(Selection.TrackSelected(TrackId("drums")))
        assertEquals(saved, store.state.value)
    }
}
