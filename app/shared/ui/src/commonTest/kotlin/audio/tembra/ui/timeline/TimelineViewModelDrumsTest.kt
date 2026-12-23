package audio.tembra.ui.timeline

import audio.tembra.core.drums.Drums
import audio.tembra.core.drums.PadsRequest
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.PatternMiniature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.EditRejection
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.Project
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.findPatternClip
import audio.tembra.core.project.stepGrid
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.DemoProjectIds
import audio.tembra.data.projects.PickedFile
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.ui.drop.DropOutcome
import audio.tembra.ui.drop.DropPlan
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.platform.FakeAudioFilePicker
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.platform.FakeWindowControls
import audio.tembra.ui.session.DrumProjects
import audio.tembra.ui.session.DrumsTestSession
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okio.Buffer
import audio.tembra.ui.automation.AutomationViewStore

/**
 * The Timeline's state holder over a project with a drum track (feature 014, T061; spec FR-007 to FR-013, FR-018,
 * FR-020, FR-021, FR-024; contracts/pads-ui.md §10): a drum track and its pattern clips in the state, the ways into
 * the sequencer, the selection each side leaves the other, a pattern clip's move and its handle, and what a drum
 * track refuses: audio, arming, and every change while a count-in or a take runs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TimelineViewModelDrumsTest {

    private val dispatcher = StandardTestDispatcher()
    private val beat = DrumProjects.withDrums()
    private val audio = DrumProjects.audioTrack
    private val drums = DrumProjects.drumTrack
    private val clip = DrumProjects.pattern
    private val store = PadsViewStore()
    private val picker = FakeAudioFilePicker()
    private lateinit var viewModel: TimelineViewModel

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    /**
     * The session with [project] open and Timeline on show over it. Timeline is left and the session closed before the
     * test returns, also when it fails: the position poll and a take left running would keep virtual time moving for ever.
     */
    private fun test(project: Project = beat, block: suspend TestScope.(DrumsTestSession) -> Unit) = runTest(dispatcher) {
        val bed = DrumsTestSession(dispatcher, project, collectMessages = false)
        bed.open(this, project)
        viewModel = TimelineViewModel(
            bed.session, picker, FakeMetronomePreferences(), FakeTimelinePreferences(), FakeWindowControls(), FakeWindowCapabilities(), RackViewStore(), store,
            AutomationViewStore(),
        )
        viewModel.screenVisible(true)
        viewModel.viewportMeasured(widthPx = 1000.0, densityScale = 2.0)
        runCurrent()
        try {
            block(bed)
        } finally {
            viewModel.screenVisible(false)
            bed.close()
        }
    }

    private fun TestScope.ui(): TimelineUiState {
        runCurrent()
        return viewModel.uiState.value
    }

    private fun TestScope.collectMessages(): List<TimelineMessage> {
        val received = mutableListOf<TimelineMessage>()
        backgroundScope.launch { viewModel.messages.collect { received += it } }
        return received
    }

    /** One entry for every time the Timeline asked the shell for the Pads destination. */
    private fun TestScope.collectPadsRequests(): List<Unit> {
        val received = mutableListOf<Unit>()
        backgroundScope.launch { viewModel.padsRequests.collect { received += it } }
        return received
    }

    private fun DrumsTestSession.project(): Project = assertNotNull(session.state.value.project)

    private fun DrumsTestSession.patternClip(id: ClipId = clip): PatternClip = assertNotNull(project().findPatternClip(id))

    private fun second(start: Double = 16.0, length: Double = 16.0) =
        DrumProjects.patternClip(ClipId("pattern-2"), start = start, length = length).copy(name = "Pattern 2")

    // --- The state -------------------------------------------------------------------------------------------------------

    @Test
    fun aDrumTrackCarriesItsPatternClipsAndAnAudioTrackNone() = test { bed ->
        val state = ui()
        val audioTrack = state.tracks[0]
        assertFalse(audioTrack.drum)
        assertTrue(audioTrack.patternClips.isEmpty())
        val drumTrack = state.tracks[1]
        assertTrue(drumTrack.drum)
        assertFalse(drumTrack.armed)
        assertTrue(drumTrack.clips.isEmpty(), "a drum track holds no audio")
        val shown = drumTrack.patternClips.single()
        assertEquals(clip, shown.id)
        assertEquals("Pattern 1", shown.name)
        assertEquals(Beats(0.0), shown.startBeats)
        assertEquals(Beats(16.0), shown.lengthBeats)
        assertEquals(1, shown.startBar)
        assertEquals(4, shown.bars)
        assertEquals(PatternMiniature.of(bed.patternClip(), bed.project().stepGrid), shown.miniature)
    }

    @Test
    fun aClipThatEndsBetweenBarLinesCountsItsLastPartBarAsOne() = test(DrumProjects.withDrums(clips = arrayOf(DrumProjects.patternClip(start = 8.0, length = 6.0)))) {
        val shown = ui().tracks[1].patternClips.single()
        assertEquals(3, shown.startBar)
        assertEquals(2, shown.bars)
    }

    @Test
    fun aPatternClipIsSelectedAsAClipIsAndDeletedWithItsSelection() = test { bed ->
        viewModel.selectClip(drums, clip)
        val selected = ui()
        assertEquals(Selection.ClipSelected(drums, clip), selected.selection)
        assertEquals(clip, selected.selectedPatternClip?.id)
        assertNull(selected.selectedClip, "the audio clip's actions have nothing to act on")
        viewModel.deleteClip(clip)
        val state = ui()
        assertTrue(state.tracks[1].patternClips.isEmpty())
        assertEquals(Selection.None, state.selection)
        assertTrue(state.canUndo)
        assertNull(bed.project().findPatternClip(clip))
    }

    // --- "+ Track" and the ways into the sequencer (FR-007, FR-008, FR-010, FR-018) ------------------------------------------

    @Test
    fun audioTrackAddsWhatTheButtonAdded() = test(DrumProjects.plain()) {
        viewModel.addAudioTrack()
        val state = ui()
        assertEquals(listOf("Track 1", "Track 2"), state.tracks.map { it.name })
        assertFalse(state.tracks[1].drum)
        assertEquals(Selection.TrackSelected(state.tracks[1].id), state.selection)
    }

    @Test
    fun drumTrackAddsItAtThePlayheadSelectsItAndOpensPadsOnItsPattern() = test(DrumProjects.plain()) {
        val asked = collectPadsRequests()
        viewModel.seek(Beats(8.0))
        viewModel.addDrumTrack()
        val state = ui()
        assertEquals(listOf("Track 1", "Drums"), state.tracks.map { it.name })
        val added = state.tracks[1]
        assertTrue(added.drum)
        val pattern = added.patternClips.single()
        assertEquals(Beats(8.0), pattern.startBeats, "the bar the playhead is in")
        assertEquals(Selection.TrackSelected(added.id), state.selection)
        assertEquals(PadsRequest.Clip(pattern.id), store.takeRequest())
        assertEquals(1, asked.size)
        viewModel.undo()
        assertEquals(1, ui().tracks.size, "the whole addition is one undo step")
    }

    @Test
    fun theHeadersButtonLeavesTheTrackForPadsAndAsksForIt() = test {
        val asked = collectPadsRequests()
        viewModel.openPads(drums)
        runCurrent()
        assertEquals(PadsRequest.Track(drums), store.takeRequest())
        assertEquals(1, asked.size)
    }

    @Test
    fun anAudioTrackHasNoWayIntoTheSequencer() = test {
        val asked = collectPadsRequests()
        viewModel.openPads(audio)
        runCurrent()
        assertNull(store.takeRequest())
        assertTrue(asked.isEmpty())
    }

    @Test
    fun openingAPatternSelectsItLeavesItForPadsAndAsksForIt() = test {
        val asked = collectPadsRequests()
        viewModel.openPattern(clip)
        assertEquals(Selection.ClipSelected(drums, clip), ui().selection)
        assertEquals(PadsRequest.Clip(clip), store.takeRequest())
        assertEquals(1, asked.size)
        viewModel.openPattern(ClipId("gone"))
        runCurrent()
        assertNull(store.takeRequest(), "a clip the project does not hold opens nothing")
        assertEquals(1, asked.size)
    }

    @Test
    fun addPatternAddsAClipAtTheFirstFreeBarAndSelectsIt() = test { bed ->
        val asked = collectPadsRequests()
        viewModel.addPattern(drums)
        val state = ui()
        val clips = state.tracks[1].patternClips
        assertEquals(2, clips.size)
        val added = clips.last()
        assertEquals(Beats(16.0), added.startBeats, "the first bar line with a free bar after the playhead")
        assertEquals(Selection.ClipSelected(drums, added.id), state.selection)
        assertTrue(asked.isEmpty(), "the new pattern is shown when the sequencer is on show; Timeline stays")
        viewModel.undo()
        assertEquals(1, bed.project().tracks[1].drums?.patternClips?.size, "one undo step")
    }

    @Test
    fun whatPadsLeftSelectedBecomesTheSelectionOnce() = test {
        viewModel.screenVisible(false)
        store.leaveForTimeline(Selection.ClipSelected(drums, clip))
        viewModel.screenVisible(true)
        assertEquals(Selection.ClipSelected(drums, clip), ui().selection)
        assertNull(store.takeTimelineSelection(), "taken once")
        viewModel.clearSelection()
        viewModel.screenVisible(false)
        viewModel.screenVisible(true)
        assertEquals(Selection.None, ui().selection)
    }

    // --- Moving a pattern clip (FR-021, FR-012) -------------------------------------------------------------------------------

    @Test
    fun aPatternClipsMoveSnapsToABarLineWhateverSnapSays() = test { bed ->
        viewModel.setGrid(GridSize.Sixteenth)
        viewModel.clipDragStart(clip)
        viewModel.clipDrag(clip, deltaBeats = 5.3, deltaTracks = 0)
        val lifted = assertNotNull(ui().drag)
        assertEquals(Beats(4.0), lifted.startBeats)
        assertEquals(Beats(16.0), lifted.lengthBeats)
        assertEquals("Pattern 1", lifted.name)
        viewModel.clipDragEnd()
        runCurrent()
        assertEquals(Beats(4.0), bed.patternClip().startBeats)
        viewModel.setGrid(GridSize.Off)
        viewModel.clipDragStart(clip)
        viewModel.clipDrag(clip, deltaBeats = 2.9, deltaTracks = 0)
        viewModel.clipDragEnd()
        runCurrent()
        assertEquals(Beats(8.0), bed.patternClip().startBeats, "with Snap off the start still rests on a bar line")
        assertEquals(Selection.ClipSelected(drums, clip), ui().selection)
    }

    @Test
    fun aPatternClipDroppedOnAnAudioLaneReturnsAndSaysWhy() = test { bed ->
        val received = collectMessages()
        viewModel.clipDragStart(clip)
        viewModel.clipDrag(clip, deltaBeats = 8.0, deltaTracks = -1)
        viewModel.clipDragEnd()
        runCurrent()
        assertEquals(Beats(0.0), bed.patternClip().startBeats)
        assertEquals(1, bed.project().tracks[1].drums?.patternClips?.size)
        assertFalse(ui().canUndo)
        assertEquals(listOf<TimelineMessage>(TimelineMessage.EditRejected(EditRejection.ClipKindMismatch)), received)
        assertEquals(TimelineCopy.clipKindMismatch, received.single().text)
    }

    @Test
    fun anAudioClipDroppedOnADrumLaneReturnsAndSaysWhy() {
        val demo = DemoProject.build(DemoProjectIds.fixed())
        val song = demo.copy(tracks = demo.tracks.adding(DrumProjects.drumTrack()))
        val audioClip = song.tracks[0].clips[0].id
        test(song) { bed ->
            val received = collectMessages()
            viewModel.clipDragStart(audioClip)
            viewModel.clipDrag(audioClip, deltaBeats = 0.0, deltaTracks = song.tracks.lastIndex)
            viewModel.clipDragEnd()
            runCurrent()
            assertEquals(song.tracks[0].clips, bed.project().tracks[0].clips)
            assertTrue(bed.project().tracks.last().clips.isEmpty())
            assertFalse(ui().canUndo)
            assertEquals(listOf<TimelineMessage>(TimelineMessage.EditRejected(EditRejection.ClipKindMismatch)), received)
        }
    }

    // --- The handle and the two keys (FR-020) ---------------------------------------------------------------------------------

    @Test
    fun theHandlesDragIsViewStateUntilItIsReleasedAsOneEdit() = test { bed ->
        viewModel.handleDragStart(clip)
        assertEquals(HandleDrag(clip, Beats(16.0)), ui().handleDrag)
        assertEquals(Selection.ClipSelected(drums, clip), ui().selection)
        viewModel.handleDrag(clip, Beats(9.4))
        assertEquals(HandleDrag(clip, Beats(8.0)), ui().handleDrag, "the nearest bar line")
        viewModel.handleDrag(clip, Beats(11.0))
        assertEquals(HandleDrag(clip, Beats(12.0)), ui().handleDrag)
        assertEquals(Beats(16.0), bed.patternClip().lengthBeats, "nothing is edited while the handle moves")
        assertFalse(ui().canUndo)
        viewModel.handleDragEnd()
        val state = ui()
        assertNull(state.handleDrag)
        assertEquals(Beats(12.0), bed.patternClip().lengthBeats)
        assertEquals(Beats(12.0), state.tracks[1].patternClips.single().lengthBeats)
        viewModel.undo()
        assertEquals(Beats(16.0), bed.patternClip().lengthBeats, "one undo step")
        assertFalse(ui().canUndo)
    }

    @Test
    fun theHandleStopsOneBarAfterTheStartAndAtTheNextClip() = test(DrumProjects.withDrums(clips = arrayOf(DrumProjects.patternClip(length = 8.0), second()))) {
        viewModel.handleDragStart(clip)
        viewModel.handleDrag(clip, Beats(0.5))
        assertEquals(Beats(4.0), ui().handleDrag?.endBeats, "never shorter than one bar")
        viewModel.handleDrag(clip, Beats(40.0))
        assertEquals(Beats(16.0), ui().handleDrag?.endBeats, "never into the next clip on the track")
        viewModel.handleDragCancel()
    }

    @Test
    fun aCancelledOrUnmovedHandleChangesNothing() = test { bed ->
        viewModel.handleDragStart(clip)
        viewModel.handleDrag(clip, Beats(8.0))
        viewModel.handleDragCancel()
        assertNull(ui().handleDrag)
        assertEquals(Beats(16.0), bed.patternClip().lengthBeats)
        viewModel.handleDragStart(clip)
        viewModel.handleDrag(clip, Beats(15.0))
        viewModel.handleDragEnd()
        assertNull(ui().handleDrag)
        assertEquals(Beats(16.0), bed.patternClip().lengthBeats)
        assertFalse(ui().canUndo, "a handle released where it was is no edit")
    }

    @Test
    fun theTwoKeysMoveTheSelectedPatternClipsEndOneBarLine() = test { bed ->
        viewModel.clipLonger()
        assertEquals(Beats(16.0), bed.patternClip().lengthBeats, "nothing without a selected pattern clip")
        viewModel.selectClip(drums, clip)
        viewModel.clipLonger()
        runCurrent()
        assertEquals(Beats(20.0), bed.patternClip().lengthBeats)
        viewModel.clipShorter()
        viewModel.clipShorter()
        runCurrent()
        assertEquals(Beats(12.0), bed.patternClip().lengthBeats)
        assertEquals(Beats(12.0), ui().tracks[1].patternClips.single().lengthBeats)
    }

    @Test
    fun theTwoKeysStopAtOneBarAndAtTheNextClip() = test(DrumProjects.withDrums(clips = arrayOf(DrumProjects.patternClip(length = 4.0), second(start = 4.0)))) { bed ->
        viewModel.selectClip(drums, clip)
        viewModel.clipShorter()
        viewModel.clipLonger()
        runCurrent()
        assertEquals(Beats(4.0), bed.patternClip().lengthBeats)
        assertFalse(ui().canUndo)
    }

    @Test
    fun aClipBetweenBarLinesGoesToItsOwnBarLines() = test(DrumProjects.withDrums(clips = arrayOf(DrumProjects.patternClip(start = 2.0, length = 6.0)))) { bed ->
        viewModel.selectClip(drums, clip)
        viewModel.clipLonger()
        runCurrent()
        assertEquals(Beats(8.0), bed.patternClip().lengthBeats, "two bars of its own from where it starts")
        viewModel.clipShorter()
        runCurrent()
        assertEquals(Beats(4.0), bed.patternClip().lengthBeats)
        viewModel.handleDragStart(clip)
        viewModel.handleDrag(clip, Beats(13.0))
        assertEquals(Beats(14.0), ui().handleDrag?.endBeats, "the handle rests on the clip's own bar lines too")
        viewModel.handleDragCancel()
    }

    // --- What a drum track refuses (FR-012, FR-013) -------------------------------------------------------------------------------

    // --- Duplicate and the scissors (US6; spec FR-019, FR-022, FR-023) ------------------------------------------------------

    @Test
    fun duplicatePlacesACopyAfterTheClipSelectsItAndIsOneUndoStep() = test { bed ->
        viewModel.selectClip(drums, clip)
        viewModel.duplicateClip(clip)
        val state = ui()
        val copy = state.tracks[1].patternClips.single { it.id != clip }
        assertEquals(Beats(16.0), copy.startBeats)
        assertEquals(Beats(16.0), copy.lengthBeats)
        assertEquals(bed.patternClip().pattern, bed.patternClip(copy.id).pattern)
        assertEquals(Selection.ClipSelected(drums, copy.id), state.selection)
        viewModel.undo()
        assertEquals(listOf(clip), bed.project().tracks[1].drums?.patternClips?.map { it.id }, "one undo step")
    }

    @Test
    fun aDuplicateWithoutABarOfRoomIsRefusedWithItsReason() = test(DrumProjects.withDrums(clips = arrayOf(DrumProjects.patternClip(), second()))) { bed ->
        val received = collectMessages()
        viewModel.selectClip(drums, clip)
        viewModel.duplicateClip(clip)
        runCurrent()
        assertEquals(2, bed.project().tracks[1].drums?.patternClips?.size)
        assertEquals(Selection.ClipSelected(drums, clip), ui().selection)
        assertEquals(listOf<TimelineMessage>(TimelineMessage.EditRejected(EditRejection.PatternClipTooShort)), received)
        assertEquals(TimelineCopy.patternClipTooShort, received.single().text)
    }

    @Test
    fun thePatternClipsThreeRejectionsReadAsTheirSentences() {
        assertEquals("There is no room for one bar here", TimelineMessage.EditRejected(EditRejection.PatternClipTooShort).text)
        assertEquals("The pattern has no bar line inside to split at", TimelineMessage.EditRejected(EditRejection.NoBarLineInside).text)
        assertEquals("A project holds at most 256 patterns", TimelineMessage.EditRejected(EditRejection.PatternClipLimitReached).text)
    }

    @Test
    fun theScissorsCutASelectedPatternClipAtTheBarLineNearestThePlayhead() = test { bed ->
        viewModel.selectClip(drums, clip)
        bed.session.seek(Beats(9.5)) // nearest the bar line at beat 8, whatever the grid says
        assertTrue(ui().canSplit)
        viewModel.split()
        val state = ui()
        val halves = state.tracks[1].patternClips
        assertEquals(listOf(Beats(0.0) to Beats(8.0), Beats(8.0) to Beats(8.0)), halves.map { it.startBeats to it.lengthBeats })
        assertEquals(Selection.ClipSelected(drums, halves[1].id), state.selection, "the right half, as for an audio clip")
        viewModel.undo()
        assertEquals(listOf(clip), bed.project().tracks[1].drums?.patternClips?.map { it.id }, "one undo step")
    }

    @Test
    fun theScissorsAreUnavailableOutsideTheClipAndWithoutABarLineInside() = test(DrumProjects.withDrums(clips = arrayOf(DrumProjects.patternClip(), second(length = 4.0)))) { bed ->
        viewModel.selectClip(drums, clip)
        bed.session.seek(Beats(18.0))
        assertFalse(ui().canSplit, "the playhead lies outside the selected clip")
        viewModel.selectClip(drums, ClipId("pattern-2"))
        assertFalse(ui().canSplit, "a clip of one bar has no bar line inside")
        viewModel.split()
        assertEquals(2, bed.project().tracks[1].drums?.patternClips?.size)
    }

    @Test
    fun addAudioWithADrumTrackSelectedAddsNewTracks() = test {
        viewModel.selectTrack(drums)
        picker.next = FakeAudioFilePicker.picked("a.wav")
        viewModel.addAudio(null)
        runCurrent()
        assertEquals(listOf("pickMany"), picker.calls, "as \"Add audio as new track\" picks")
        picker.next = FakeAudioFilePicker.picked("b.wav")
        viewModel.addAudio(drums)
        runCurrent()
        assertEquals(listOf("pickMany", "pickMany"), picker.calls, "a drum track named by its own menu is no target either")
    }

    @Test
    fun aFileDroppedOnADrumLaneIsDroppedOnEmptySpace() = test { bed ->
        val file = PickedFile("kick.wav") { Buffer() }
        viewModel.drop(DropOutcome(DropPlan.AddToTrack(drums, Beats(8.0), file), emptyList()))
        runCurrent()
        assertTrue(bed.repository.calls.any { it == "importAudio(${beat.id.value}, kick.wav)" }, "the file is imported")
        assertTrue(bed.project().tracks[1].clips.isEmpty(), "and never lands on the drum track")
    }

    @Test
    fun aDrumTrackIsNeverArmed() = test { bed ->
        viewModel.arm(drums)
        runCurrent()
        advanceTimeBy(MIRROR_TICK_MS)
        runCurrent()
        assertNull(bed.session.state.value.recording.armedTrack)
        assertFalse(ui().tracks[1].armed)
    }

    @Test
    fun recordWithADrumTrackSelectedAddsAndArmsAnAudioTrack() = test { bed ->
        viewModel.selectTrack(drums)
        viewModel.record()
        runCurrent()
        advanceTimeBy(MIRROR_TICK_MS)
        runCurrent()
        val state = ui()
        assertEquals(listOf("Track 1", "Drums", "Track 2"), state.tracks.map { it.name })
        val added = state.tracks[2]
        assertFalse(added.drum)
        assertTrue(added.armed)
        assertEquals(Selection.TrackSelected(added.id), state.selection)
        assertEquals(added.id, bed.session.state.value.recording.armedTrack)
    }

    @Test
    fun whileATakeRunsTheSequencerAndEveryPatternEditAreOutOfReach() = test { bed ->
        val asked = collectPadsRequests()
        bed.startTake(this)
        assertTrue(ui().takeRunning)
        viewModel.openPads(drums)
        viewModel.openPattern(clip)
        viewModel.addDrumTrack()
        viewModel.addPattern(drums)
        viewModel.selectClip(drums, clip)
        viewModel.clipLonger()
        viewModel.clipShorter()
        viewModel.handleDragStart(clip)
        viewModel.handleDrag(clip, Beats(8.0))
        viewModel.handleDragEnd()
        viewModel.clipDragStart(clip)
        viewModel.clipDrag(clip, deltaBeats = 8.0, deltaTracks = 0)
        viewModel.clipDragEnd()
        viewModel.deleteClip(clip)
        viewModel.duplicateClip(clip)
        bed.session.seek(Beats(9.0))
        viewModel.split()
        runCurrent()
        assertTrue(asked.isEmpty())
        assertNull(store.takeRequest())
        assertNull(ui().handleDrag)
        assertEquals(beat.tracks.map { it.id }, bed.project().tracks.map { it.id })
        assertEquals(Drums(patternClips = persistentListOf(DrumProjects.patternClip())), bed.project().tracks[1].drums)
    }

    private companion object {
        /** One tick of the recording mirror, after which the session's state carries what the controller did. */
        const val MIRROR_TICK_MS = 101L
    }
}
