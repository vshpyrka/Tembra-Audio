package audio.tembra.ui.pads

import audio.tembra.core.drums.BeatPresets
import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Drums
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.PadsRequest
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.Swing
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AddPatternClip
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.DeleteClip
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectLimits
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.SetSoundMuted
import audio.tembra.core.project.SetSoundSoloed
import audio.tembra.core.project.SetSwing
import audio.tembra.core.project.SetTimeSignature
import audio.tembra.core.project.SplitClip
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.ZoomLevel
import audio.tembra.core.project.drumTracks
import audio.tembra.core.project.findTrack
import audio.tembra.core.project.findPatternClip
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.FakeDrumKitSource
import audio.tembra.data.projects.PadsViewState
import audio.tembra.data.projects.ProjectViewState
import audio.tembra.engine.perf.AudioHealth
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.metronome.TapCaption
import audio.tembra.ui.session.DrumProjects
import audio.tembra.ui.session.DrumsTestSession
import audio.tembra.ui.timeline.Selection
import audio.tembra.ui.timeline.TimelineCopy
import audio.tembra.ui.transport.RecordButtonState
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The sequencer's state holder over the session and the fakes (feature 014, T047; data-model §4.2;
 * contracts/pads-ui.md §2, §3, §6; contracts/document-and-session.md §3, §4): what Pads shows for each state of the
 * session, which pattern is on show and when that is decided again, the edits a tap and a paint make and what is
 * heard for them, the names of undone steps, the overload notice, and the selection left for Timeline.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PadsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val plain = DrumProjects.plain()
    private val beat = DrumProjects.withDrums()
    private val store = PadsViewStore()
    private val drums = DrumProjects.drumTrack
    private val clip = DrumProjects.pattern
    private lateinit var viewModel: PadsViewModel

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    /**
     * The session over [projects] with [open] open (none when null) and Pads on show over it, after [before]. Pads is left and the
     * session closed before the test returns, also when it fails: a position mirror or a take left running would keep
     * virtual time moving for ever.
     */
    private fun test(
        vararg projects: Project,
        open: Project? = projects.firstOrNull(),
        kits: FakeDrumKitSource = FakeDrumKitSource(),
        before: (DrumsTestSession) -> Unit = {},
        block: suspend TestScope.(DrumsTestSession) -> Unit,
    ) = runTest(dispatcher) {
        val bed = DrumsTestSession(dispatcher, *projects, kits = kits, collectMessages = false)
        if (open != null) bed.open(this, open) else bed.start(this)
        before(bed) // what happened on Timeline before Pads came on show
        runCurrent()
        viewModel = PadsViewModel(bed.session, store, FakeMetronomePreferences())
        val collector = launch { viewModel.uiState.collect {} }
        bed.session.padsVisible(true) // the shell's navigation says so before the screen is composed
        viewModel.screenVisible(true)
        try {
            block(bed)
        } finally {
            viewModel.screenVisible(false)
            collector.cancel()
            bed.close()
        }
    }

    private fun TestScope.ui(): PadsUiState {
        runCurrent()
        return viewModel.uiState.value
    }

    private fun TestScope.sequencer(): PadsUiState.Sequencer = assertIs<PadsUiState.Sequencer>(ui())

    private fun DrumsTestSession.project(): Project = assertNotNull(session.state.value.project)

    private fun DrumsTestSession.hits(of: ClipId = clip): Map<StepAddress, HitLevel> = assertNotNull(project().findPatternClip(of)).pattern.hits

    private fun DrumsTestSession.triggers(from: Int): List<String> = engine.calls.drop(from).filter { it.startsWith("triggerDrum") }

    private fun second(id: String = "pattern-2", start: Double = 16.0, pattern: Pattern = Pattern.empty()) =
        DrumProjects.patternClip(ClipId(id), start = start, pattern = pattern).copy(name = "Pattern 2")

    /** [beat] with a second drum track, "Drums 2", that has no pattern clip. */
    private fun twoDrumTracks(): Project =
        beat.copy(tracks = beat.tracks.adding(DrumProjects.drumTrack(TrackId("drums-2"), Drums(patternClips = persistentListOf())).copy(name = "Drums 2")))

    // --- The four cases (contracts/pads-ui.md §3) ----------------------------------------------------------------------

    @Test
    fun withoutAProjectPadsSaysSoAndItsTransportBarHasNoRecord() = test(plain, open = null) {
        val state = assertIs<PadsUiState.NoProject>(ui())
        assertFalse(state.transport.hasProject)
        assertEquals(RecordButtonState.Hidden, state.transport.record)
        assertNull(state.message)
    }

    @Test
    fun aProjectWithoutADrumTrackOffersOneWhichIsShownAndLeftSelectedForTimeline() = test(plain) { bed ->
        val empty = assertIs<PadsUiState.NoDrumTrack>(ui())
        assertTrue(empty.transport.hasProject)
        assertEquals(RecordButtonState.Hidden, empty.transport.record)
        assertTrue(empty.editable)

        bed.session.seek(Beats(8.0)) // the playhead in the third bar
        runCurrent()
        val from = bed.mark()
        viewModel.addDrumTrack()
        val shown = sequencer()
        val track = bed.project().drumTracks.single()
        val added = assertNotNull(track.drums).patternClips.single()
        assertEquals(added.id, shown.clip)
        assertEquals(track.id, shown.track)
        assertEquals("Pattern 1", shown.patternName)
        assertNull(shown.trackName, "one drum track needs no name beside its pattern")
        assertEquals(3, shown.placement.firstBar, "placed from the playhead's bar")
        assertEquals(0, shown.steps.count(DrumSound.Kick))
        assertEquals(Selection.TrackSelected(track.id), store.timelineSelection)
        assertTrue(bed.drumCalls(from).first().startsWith("setDrums(tracks=1,clips=1"), "${bed.drumCalls(from)}")
        assertEquals(RecordButtonState.Hidden, shown.transport.record)
    }

    @Test
    fun aDrumTrackWithoutAPatternOffersOneWhichIsShownAndLeftSelectedForTimeline() = test(DrumProjects.withDrums("empty", *emptyArray<PatternClip>())) { bed ->
        val empty = assertIs<PadsUiState.NoPattern>(ui())
        assertEquals(drums, empty.track)
        assertEquals("Drums", empty.trackName)
        assertEquals(RecordButtonState.Hidden, empty.transport.record)

        viewModel.addPattern()
        val shown = sequencer()
        val added = assertNotNull(bed.project().drumTracks.single().drums).patternClips.single()
        assertEquals(added.id, shown.clip)
        assertEquals(Selection.ClipSelected(drums, added.id), store.timelineSelection)
    }

    @Test
    fun aTrackAskedForWithoutAPatternShowsItsOwnEmptyStateUntilAPatternIsThere() {
        val project = twoDrumTracks()
        store.ask(PadsRequest.Track(TrackId("drums-2")))
        test(project) { bed ->
            val asked = assertIs<PadsUiState.NoPattern>(ui(), "the first drum track has a pattern, but the second was asked for")
            assertEquals(TrackId("drums-2"), asked.track)
            assertEquals("Drums 2", asked.trackName)
            assertNull(store.request, "the request was taken")

            // Something else changes: the state lasts.
            bed.session.edit(SetSwing(drums, Swing(20)))
            assertIs<PadsUiState.NoPattern>(ui())

            viewModel.addPattern()
            val shown = sequencer()
            assertEquals(TrackId("drums-2"), shown.track, "the pattern was added to the track asked for")
            assertEquals("Drums 2", shown.trackName, "two drum tracks: the pattern is named with its track")

            // Undo takes that pattern away: the rule is applied again, and the message says why the pattern changed.
            viewModel.undo()
            assertEquals(clip, sequencer().clip)
            assertEquals(PadsMessage.Step("Undid a change on Timeline"), sequencer().message)
        }
    }

    @Test
    fun theEmptyStateOfATrackAskedForEndsWithAPatternThatUndoPutsThere() {
        val project = twoDrumTracks().let { two ->
            val drums2 = two.tracks.last()
            two.copy(tracks = two.tracks.replacingAt(two.tracks.lastIndex, drums2.copy(drums = Drums(patternClips = persistentListOf(second())))))
        }
        store.ask(PadsRequest.Track(TrackId("drums-2")))
        test(project, before = { bed -> assertNull(bed.session.edit(DeleteClip(ClipId("pattern-2")))) }) {
            assertEquals(TrackId("drums-2"), assertIs<PadsUiState.NoPattern>(ui()).track)
            viewModel.undo()
            val shown = sequencer()
            assertEquals(ClipId("pattern-2"), shown.clip)
            assertEquals(TrackId("drums-2"), shown.track)
        }
    }

    @Test
    fun theEmptyStateOfATrackAskedForEndsWhenThatTrackIsDeletedOrPadsOpensAgain() {
        val project = twoDrumTracks()
        store.ask(PadsRequest.Track(TrackId("drums-2")))
        test(project) { bed ->
            assertIs<PadsUiState.NoPattern>(ui())
            // Pads opens again without a request: the rule without one gives the first track's pattern.
            val again = PadsViewModel(bed.session, store, FakeMetronomePreferences())
            val collector = launch { again.uiState.collect {} }
            runCurrent()
            assertEquals(clip, assertIs<PadsUiState.Sequencer>(again.uiState.value).clip)
            collector.cancel()

            bed.session.edit(DeleteTrack(TrackId("drums-2")))
            assertEquals(clip, sequencer().clip, "the track asked for is gone: resolved again without the request")
        }
    }

    // --- The sequencer's fields (data-model §4.2) ----------------------------------------------------------------------

    @Test
    fun theSequencerShowsThePatternItsTrackItsSoundsAndItsBar() = test(beat) {
        val state = sequencer()
        assertEquals(clip, state.clip)
        assertEquals(drums, state.track)
        assertEquals("Pattern 1", state.patternName)
        assertNull(state.trackName)
        assertEquals(1, state.trackTint)
        assertEquals(PlacementUi(firstBar = 1, lastBar = 4, canShorten = true, canLengthen = true), state.placement)
        assertEquals("On Timeline: bars 1–4", state.placement.text)
        assertEquals(KitUi("Studio", known = true, kit = DrumKit.Studio), state.kit)
        assertEquals(0, state.swing)
        assertEquals(1, state.bars)
        assertEquals(0, state.barOnShow)
        assertEquals(16, state.grid.stepsPerBar)
        assertEquals(beat.tempo, state.tempo)
        assertEquals(DrumSound.entries.toList(), state.sounds.map { it.sound })
        assertEquals(listOf("Kick", "Snare", "Clap", "Closed Hat", "Open Hat", "Low Tom", "High Tom", "Crash"), state.sounds.map { it.name })
        assertTrue(state.sounds.all { it.audible && !it.muted && !it.soloed && it.gainDb == 0f })
        assertEquals(DrumSound.Kick, state.selectedSound)
        assertEquals(HitLevel.Normal, state.steps.level(DrumSound.Kick, 0))
        assertEquals(1, DrumSound.entries.sumOf { state.steps.count(it) })
        assertEquals(PadsMode.Steps, state.mode)
        assertTrue(state.loop)
        assertFalse(state.follow)
        assertNull(state.cursor)
        assertTrue(state.editable)
        assertFalse(state.canUndo)
        assertFalse(state.canRedo)
        assertFalse(state.playing)
        assertTrue(state.kitsReady)
        val group = state.patterns.single()
        assertEquals(drums, group.track)
        assertEquals(listOf(PatternEntryUi(clip, "Pattern 1 · bars 1–4", shown = true)), group.patterns.toList())
        assertNull(state.message)
    }

    @Test
    fun aMutedAndASoloedSoundAreShownAndOnlyTheHeardOnesAreAudible() = test(beat) { bed ->
        bed.session.edit(SetSoundMuted(drums, DrumSound.Snare, muted = true))
        var sounds = sequencer().sounds
        assertTrue(sounds[DrumSound.Snare.ordinal].muted)
        assertFalse(sounds[DrumSound.Snare.ordinal].audible)
        assertTrue(sounds[DrumSound.Kick.ordinal].audible)
        bed.session.edit(SetSoundSoloed(drums, DrumSound.Kick, soloed = true))
        sounds = sequencer().sounds
        assertTrue(sounds[DrumSound.Kick.ordinal].soloed)
        assertEquals(listOf(DrumSound.Kick), sounds.filter { it.audible }.map { it.sound })
    }

    // --- Taps (contracts/pads-ui.md §6.2, §6.3) ------------------------------------------------------------------------

    @Test
    fun aTapAddsAHitAtNormalOrRemovesTheHitAndOnlyAnAddedHitIsHeard() = test(beat) { bed ->
        var from = bed.mark()
        viewModel.stepTap(DrumSound.Snare, 4)
        assertEquals(HitLevel.Normal, sequencer().steps.level(DrumSound.Snare, 4))
        assertEquals(HitLevel.Normal, bed.hits()[StepAddress(DrumSound.Snare, 0, 4)])
        assertEquals(listOf("triggerDrum(1,snare,normal)"), bed.triggers(from))

        from = bed.mark()
        viewModel.stepTap(DrumSound.Snare, 4)
        assertNull(sequencer().steps.level(DrumSound.Snare, 4))
        assertEquals(emptyList(), bed.triggers(from), "a removal is never heard")

        // Each tap is a step of its own.
        assertTrue(sequencer().canUndo)
        viewModel.undo()
        assertEquals(HitLevel.Normal, sequencer().steps.level(DrumSound.Snare, 4))
        viewModel.undo()
        assertNull(sequencer().steps.level(DrumSound.Snare, 4))
        assertFalse(sequencer().canUndo)
    }

    @Test
    fun whileTheProjectPlaysAnAddedHitIsNotAuditioned() = test(beat) { bed ->
        viewModel.playPause()
        runCurrent()
        assertTrue(sequencer().playing)
        val from = bed.mark()
        viewModel.stepTap(DrumSound.ClosedHat, 2)
        assertEquals(HitLevel.Normal, sequencer().steps.level(DrumSound.ClosedHat, 2))
        assertEquals(emptyList(), bed.triggers(from), "the pattern itself plays the hit")
        viewModel.playPause()
        runCurrent()
    }

    @Test
    fun inTheLevelModeATapGivesAHitItsNextLevelAndLeavesAnEmptyStepEmpty() = test(beat) { bed ->
        viewModel.mode(PadsMode.Level)
        assertEquals(PadsMode.Level, sequencer().mode)
        val from = bed.mark()
        viewModel.stepTap(DrumSound.Kick, 0)
        assertEquals(HitLevel.Accent, sequencer().steps.level(DrumSound.Kick, 0))
        viewModel.stepTap(DrumSound.Kick, 0)
        assertEquals(HitLevel.Soft, sequencer().steps.level(DrumSound.Kick, 0))
        viewModel.stepTap(DrumSound.Kick, 0)
        assertEquals(HitLevel.Normal, sequencer().steps.level(DrumSound.Kick, 0))
        assertEquals(listOf("triggerDrum(1,kick,accent)", "triggerDrum(1,kick,soft)", "triggerDrum(1,kick,normal)"), bed.triggers(from))
        viewModel.stepTap(DrumSound.Kick, 1)
        assertNull(sequencer().steps.level(DrumSound.Kick, 1), "an empty step stays empty in the level mode")
    }

    @Test
    fun aLevelChosenForAStepSetsItAndRemoveTakesTheHitAway() = test(beat) { bed ->
        val from = bed.mark()
        viewModel.stepLevel(DrumSound.Clap, 12, HitLevel.Soft)
        assertEquals(HitLevel.Soft, sequencer().steps.level(DrumSound.Clap, 12))
        viewModel.stepLevel(DrumSound.Clap, 12, null)
        assertNull(sequencer().steps.level(DrumSound.Clap, 12))
        assertEquals(listOf("triggerDrum(1,clap,soft)"), bed.triggers(from))
    }

    // --- Paints (FR-038, FR-041) ---------------------------------------------------------------------------------------

    @Test
    fun aPaintIsOneUndoStepAndIsHeardOnceForTheFirstStepItAdds() = test(beat) { bed ->
        val from = bed.mark()
        viewModel.paintStart()
        viewModel.paint(DrumSound.ClosedHat, 2, HitLevel.Normal, audition = true)
        viewModel.paint(DrumSound.ClosedHat, 3, HitLevel.Normal, audition = false)
        viewModel.paint(DrumSound.ClosedHat, 4, HitLevel.Normal, audition = false)
        viewModel.paintEnd()
        assertEquals(3, sequencer().steps.count(DrumSound.ClosedHat))
        assertEquals(listOf("triggerDrum(1,closedHat,normal)"), bed.triggers(from))

        // The next paint is a step of its own: it removes two of the three.
        viewModel.paintStart()
        viewModel.paint(DrumSound.ClosedHat, 2, null, audition = false)
        viewModel.paint(DrumSound.ClosedHat, 3, null, audition = false)
        viewModel.paintEnd()
        assertEquals(1, sequencer().steps.count(DrumSound.ClosedHat))
        assertEquals(1, bed.triggers(from).size, "a paint that removes is never heard")

        viewModel.undo()
        assertEquals(3, sequencer().steps.count(DrumSound.ClosedHat))
        viewModel.undo()
        assertEquals(0, sequencer().steps.count(DrumSound.ClosedHat))
        assertFalse(sequencer().canUndo)
    }

    @Test
    fun twoPaintsUnderWayTogetherAndATapMeanwhileAreOneStepAndEachIsHeardOnce() = test(beat) { bed ->
        val from = bed.mark()
        viewModel.paintStart()
        viewModel.paint(DrumSound.ClosedHat, 2, HitLevel.Normal, audition = true) // the first finger's paint
        viewModel.paint(DrumSound.Snare, 4, HitLevel.Normal, audition = true) // a second finger's paint, on another sound
        viewModel.paint(DrumSound.ClosedHat, 3, HitLevel.Normal, audition = false)
        viewModel.paint(DrumSound.Clap, 12, HitLevel.Normal, audition = true) // a tap made meanwhile
        viewModel.paint(DrumSound.Snare, 5, HitLevel.Normal, audition = false)
        viewModel.paintEnd()
        assertEquals(listOf("triggerDrum(1,closedHat,normal)", "triggerDrum(1,snare,normal)", "triggerDrum(1,clap,normal)"), bed.triggers(from))
        assertEquals(6, bed.hits().size)
        viewModel.undo()
        assertEquals(1, bed.hits().size, "one step took everything the fingers changed back")
    }

    // --- Sounds (contracts/pads-ui.md §7) ------------------------------------------------------------------------------

    @Test
    fun aSoundsPadSelectsTheSoundAndPlaysItAlsoWhenItIsMuted() = test(beat) { bed ->
        bed.session.edit(SetSoundMuted(drums, DrumSound.Snare, muted = true))
        runCurrent()
        val from = bed.mark()
        viewModel.soundPress(DrumSound.Snare)
        assertEquals(DrumSound.Snare, sequencer().selectedSound)
        assertEquals(listOf("triggerDrum(1,snare,normal)"), bed.triggers(from))
        viewModel.soundPress(DrumSound.Snare)
        assertEquals(2, bed.triggers(from).size, "the selected sound's pad plays it again")
    }

    @Test
    fun theSelectedSoundIsSavedWithTheProjectsViewStateAndTheTimelinesZoomIsKept() = test(beat) { bed ->
        bed.session.saveViewState(ProjectViewState(zoom = ZoomLevel(48.0)))
        runCurrent()
        viewModel.soundPress(DrumSound.OpenHat)
        runCurrent()
        assertEquals(DrumSound.Kick, bed.session.state.value.viewState.pads.sound, "the save waits, as the zoom's does")
        advanceTimeBy(1_000)
        runCurrent()
        val saved = bed.session.state.value.viewState
        assertEquals(DrumSound.OpenHat, saved.pads.sound)
        assertEquals(clip, saved.pads.pattern)
        assertEquals(ZoomLevel(48.0), saved.zoom)
    }

    @Test
    fun aChangeMadeJustBeforePadsIsLeftIsSavedAllTheSame() = test(beat) { bed ->
        viewModel.soundPress(DrumSound.Crash)
        runCurrent()
        viewModel.screenVisible(false)
        runCurrent()
        assertEquals(DrumSound.Crash, bed.session.state.value.viewState.pads.sound)
    }

    // --- Undo and redo (contracts/document-and-session.md §3) ----------------------------------------------------------

    @Test
    fun aStepUndoneInThePatternAndBarOnShowNeedsNoMessage() = test(beat) {
        viewModel.stepTap(DrumSound.Snare, 4)
        viewModel.undo()
        assertNull(sequencer().message)
        assertTrue(sequencer().canRedo)
        viewModel.redo()
        assertNull(sequencer().message)
        assertEquals(HitLevel.Normal, sequencer().steps.level(DrumSound.Snare, 4))
    }

    @Test
    fun aStepUndoneOnTimelineIsNamedAndSoIsItsRedo() = test(beat) { bed ->
        bed.session.edit(AddTrack(TrackId("second")))
        viewModel.undo()
        assertEquals(PadsMessage.Step("Undid a change on Timeline"), sequencer().message)
        viewModel.redo()
        assertEquals(PadsMessage.Step("Redid a change on Timeline"), sequencer().message)
        viewModel.messageDismissed()
        assertNull(sequencer().message)
    }

    @Test
    fun aDrumSettingUndoneIsNamed() = test(beat) { bed ->
        bed.session.edit(SetSwing(drums, Swing(30)))
        bed.session.closeEditGroup()
        assertEquals(30, sequencer().swing)
        viewModel.undo()
        assertEquals(PadsMessage.Step("Undid: swing"), sequencer().message)
        assertEquals(0, sequencer().swing)
        viewModel.redo()
        assertEquals(PadsMessage.Step("Redid: swing"), sequencer().message)
    }

    @Test
    fun aStepUndoneInAPatternThatIsNotOnShowOffersToShowIt() = test(DrumProjects.withDrums("two", DrumProjects.patternClip(), second())) { bed ->
        assertEquals(clip, sequencer().clip)
        bed.session.edit(SetHit(ClipId("pattern-2"), DrumSound.Snare, bar = 0, step = 4, level = HitLevel.Accent))
        viewModel.undo()
        val message = assertIs<PadsMessage.Step>(sequencer().message)
        assertEquals("Undid a change to Pattern 2", message.text)
        assertEquals("Show", message.action)
        assertEquals(clip, sequencer().clip, "nothing moves until the user asks")
        viewModel.messageAction()
        assertEquals(ClipId("pattern-2"), sequencer().clip)
        assertNull(sequencer().message)
    }

    @Test
    fun theStepUndoneThatTakesTheDrumTrackAwayIsNamedOverTheEmptyStateItLeaves() = test(plain) { bed ->
        viewModel.addDrumTrack()
        assertIs<PadsUiState.Sequencer>(ui())
        viewModel.undo()
        val empty = assertIs<PadsUiState.NoDrumTrack>(ui())
        assertEquals(PadsMessage.Step("Undid a change on Timeline"), empty.message)
        viewModel.redo()
        assertEquals(PadsMessage.Step("Redid a change on Timeline"), sequencer().message)
        assertNotNull(bed.project().drumTracks.singleOrNull())
    }

    // --- The pattern on show (FR-005) ----------------------------------------------------------------------------------

    @Test
    fun whenTheClipOnShowIsDeletedThePatternOnShowIsResolvedAgain() = test(DrumProjects.withDrums("two", DrumProjects.patternClip(), second())) { bed ->
        assertEquals(clip, sequencer().clip)
        bed.session.edit(DeleteClip(clip))
        assertEquals(ClipId("pattern-2"), sequencer().clip)
        bed.session.edit(DeleteClip(ClipId("pattern-2")))
        assertEquals(drums, assertIs<PadsUiState.NoPattern>(ui()).track)
    }

    @Test
    fun afterASplitTheLeftHalfIsOnShowAndAfterItsUndoTheClipThatIsBack() = test(beat) { bed ->
        assertEquals(clip, sequencer().clip)
        assertNull(bed.session.edit(SplitClip(clip, atBeats = Beats(8.0), leftId = ClipId("left"), rightId = ClipId("right"))))
        assertEquals(ClipId("left"), sequencer().clip, "the half that begins where the clip began")
        viewModel.undo()
        assertEquals(clip, sequencer().clip)
    }

    // --- Longer patterns and variations (US6; contracts/pads-ui.md §4) ------------------------------------------------

    @Test
    fun aPatternLengthIsOneUndoStepAndTheBarOnShowFallsBackToTheLastBarThereIs() = test(beat) { bed ->
        viewModel.setPatternLength(4)
        assertEquals(4, sequencer().bars)
        assertEquals(16.0, assertNotNull(bed.project().findPatternClip(clip)).lengthBeats.value, "the clip's length on Timeline stays")
        assertEquals(HitLevel.Normal, bed.hits()[StepAddress(DrumSound.Kick, 3, 0)], "a new bar copies the bar that sounded in its place")

        viewModel.showBar(3)
        assertEquals(3, sequencer().barOnShow)
        assertEquals(3, store.state.value.bar, "the bar on show is the view's, saved with it")
        assertEquals(HitLevel.Normal, sequencer().steps.level(DrumSound.Kick, 0))
        viewModel.showBar(4)
        assertEquals(3, sequencer().barOnShow, "a bar the pattern does not have")

        viewModel.setPatternLength(2)
        assertEquals(2, sequencer().bars)
        assertEquals(1, sequencer().barOnShow, "the last bar the shorter pattern has")
        viewModel.setPatternLength(4)
        assertEquals(1, sequencer().barOnShow, "and it stays there when the pattern grows again")

        viewModel.undo()
        viewModel.undo()
        assertEquals(4, sequencer().bars)
        viewModel.undo()
        assertEquals(1, sequencer().bars)
        assertFalse(sequencer().canUndo, "each length was one step")
    }

    @Test
    fun followIsOffAtFirstAndSavedWithTheProjectsViewState() = test(beat) { bed ->
        assertFalse(sequencer().follow)
        viewModel.follow(true)
        assertTrue(sequencer().follow)
        assertTrue(store.state.value.follow)
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(bed.session.state.value.viewState.pads.follow)
        assertFalse(sequencer().canUndo, "Follow is no step of the history")
    }

    @Test
    fun withMoreThanOneDrumTrackThePickersPillNamesTheTrackToo() = test(twoDrumTracks()) {
        // One drum track names no track: theSequencerShowsThePatternItsTrackItsSoundsAndItsBar.
        assertEquals("Drums", sequencer().trackName)
        assertEquals("Pattern 1", sequencer().patternName)
    }

    @Test
    fun thePickerGroupsThePatternsByDrumTrackInTimeOrderWithTheBarsTheyTouch() = test(picker()) {
        val groups = sequencer().patterns
        assertEquals(listOf(drums, TrackId("drums-2")), groups.map { it.track })
        assertEquals(listOf("Drums", "Drums 2"), groups.map { it.trackName })
        assertEquals(
            listOf(
                PatternEntryUi(clip, "Pattern 1 · bars 1–4", shown = true),
                // From beat 18 to beat 26: it starts in bar 5 and its last sixteenth lies in bar 7.
                PatternEntryUi(ClipId("pattern-2"), "Pattern 2 · bars 5–7", shown = false),
            ),
            groups[0].patterns.toList(),
        )
        assertEquals(listOf(PatternEntryUi(ClipId("pattern-3"), "Pattern 3 · bars 1–2", shown = false)), groups[1].patterns.toList())
    }

    @Test
    fun aPatternChosenInThePickerIsShownFromItsFirstBar() = test(picker()) {
        viewModel.setPatternLength(2)
        viewModel.showBar(1)
        viewModel.selectPattern(ClipId("pattern-3"))
        val state = sequencer()
        assertEquals(ClipId("pattern-3"), state.clip)
        assertEquals(TrackId("drums-2"), state.track)
        assertEquals(0, state.barOnShow)
        assertEquals(listOf(false, false, true), state.patterns.flatMap { group -> group.patterns.map { it.shown } })
    }

    @Test
    fun addPatternAddsAtThePlayheadOnTheTrackOfThePatternOnShowAndShowsIt() = test(picker()) { bed ->
        viewModel.selectPattern(ClipId("pattern-3"))
        bed.session.seek(Beats(40.0)) // the playhead in bar 11
        runCurrent()
        viewModel.addPattern()
        val state = sequencer()
        val added = assertNotNull(bed.project().findTrack(TrackId("drums-2"))?.drums).patternClips.last()
        assertEquals(added.id, state.clip)
        assertEquals(TrackId("drums-2"), state.track)
        assertEquals(11, state.placement.firstBar)
        assertEquals(Selection.ClipSelected(TrackId("drums-2"), added.id), store.timelineSelection)
    }

    @Test
    fun duplicatePlacesACopyAfterTheClipShowsItAndLeavesItSelectedForTimeline() = test(beat) { bed ->
        viewModel.duplicatePattern()
        val state = sequencer()
        val copy = assertNotNull(bed.project().findTrack(drums)?.drums).patternClips.single { it.id != clip }
        assertEquals(16.0, copy.startBeats.value)
        assertEquals(16.0, copy.lengthBeats.value)
        assertEquals(bed.hits(), copy.pattern.hits)
        assertEquals(copy.id, state.clip)
        assertEquals("On Timeline: bars 5–8", state.placement.text)
        assertEquals(Selection.ClipSelected(drums, copy.id), store.timelineSelection)

        viewModel.stepTap(DrumSound.Snare, 4)
        assertEquals(null, bed.hits()[StepAddress(DrumSound.Snare, 0, 4)], "the original keeps its own pattern")
        viewModel.undo()
        viewModel.undo()
        assertEquals(listOf(clip), assertNotNull(bed.project().findTrack(drums)?.drums).patternClips.map { it.id }, "one undo step")
    }

    @Test
    fun aDuplicateWithoutABarOfRoomIsRefusedWithItsReason() = test(twoPatterns()) { bed ->
        val before = bed.project()
        viewModel.duplicatePattern()
        assertEquals(PadsMessage.Refused(TimelineCopy.patternClipTooShort), sequencer().message)
        assertEquals(before, bed.project())
        assertEquals(clip, sequencer().clip)
        assertNull(store.timelineSelection)
    }

    @Test
    fun thePlacementsButtonsMoveTheClipsEndByOneBarEachAnUndoStep() = test(twoPatterns()) { bed ->
        viewModel.selectPattern(ClipId("pattern-2"))
        viewModel.shorter()
        assertEquals("On Timeline: bars 5–7", sequencer().placement.text)
        viewModel.longer()
        viewModel.longer()
        assertEquals("On Timeline: bars 5–9", sequencer().placement.text)
        assertEquals(20.0, assertNotNull(bed.project().findPatternClip(ClipId("pattern-2"))).lengthBeats.value)
        viewModel.undo()
        assertEquals("On Timeline: bars 5–8", sequencer().placement.text)
        assertEquals(PadsCopy.undidOnTimeline, assertIs<PadsMessage.Step>(sequencer().message).text, "the clip's length is Timeline's")
        viewModel.messageDismissed()

        viewModel.selectPattern(clip)
        assertFalse(sequencer().placement.canLengthen, "the next clip begins where it ends")
        viewModel.longer()
        assertEquals(16.0, assertNotNull(bed.project().findPatternClip(clip)).lengthBeats.value)
        assertNull(sequencer().message, "a button that cannot act is no refusal")
        repeat(3) { viewModel.shorter() }
        assertEquals("On Timeline: bar 1", sequencer().placement.text)
        assertFalse(sequencer().placement.canShorten)
        viewModel.shorter()
        assertEquals(4.0, assertNotNull(bed.project().findPatternClip(clip)).lengthBeats.value, "never less than one bar")
    }

    @Test
    fun anAddedPatternPastTheProjectsLimitIsRefusedWithItsReason() = test(DrumProjects.withDrums("full", *full())) { bed ->
        val before = bed.project()
        viewModel.addPattern()
        assertEquals(PadsMessage.Refused(TimelineCopy.patternClipLimit), sequencer().message)
        assertEquals(before, bed.project())
        viewModel.duplicatePattern()
        assertEquals(PadsMessage.Refused(TimelineCopy.patternClipLimit), sequencer().message, "and so is a duplicate")
        assertEquals(before, bed.project())
    }

    @Test
    fun anUndoThatChangesABarThatIsNotOnShowTurnsToItAndSaysNothing() = test(beat) {
        viewModel.setPatternLength(2)
        viewModel.showBar(1)
        viewModel.stepTap(DrumSound.Snare, 4)
        viewModel.showBar(0)
        viewModel.undo()
        assertEquals(1, sequencer().barOnShow)
        assertNull(sequencer().message)
        assertEquals(null, sequencer().steps.level(DrumSound.Snare, 4), "the hit undone")
    }

    @Test
    fun hitsASignatureLeavesOutOfTheBarAreHiddenAndComeBackWithIt() = test(beat) { bed ->
        viewModel.stepTap(DrumSound.Snare, 14)
        assertNull(bed.session.edit(SetTimeSignature(TimeSignature.ThreeFour)))
        assertEquals(12, sequencer().steps.stepsPerBar)
        assertTrue((0 until 12).none { sequencer().steps.level(DrumSound.Snare, it) != null }, "the snare on step 15 lies past a bar of 3/4")
        assertNotNull(bed.project().findPatternClip(clip)?.pattern?.hits?.get(StepAddress(DrumSound.Snare, 0, 14)), "and is kept")
        assertNull(bed.session.edit(SetTimeSignature(TimeSignature.FourFour)))
        assertEquals(HitLevel.Normal, sequencer().steps.level(DrumSound.Snare, 14))
    }

    // --- Guards and notices (contracts/document-and-session.md §4.4) ---------------------------------------------------

    @Test
    fun theOverloadNoticeIsShownOnPadsAndReportedShownOnce() = test(beat) { bed ->
        fun health(xruns: Int) = AudioHealth(callbacks = 1, lastMicros = 1, maxMicros = 1, overBudget = 0, xruns = xruns, realtime = true)
        bed.session.audioHealthRead(health(0))
        bed.session.audioHealthRead(health(3))
        val notice = PadsMessage.Overloaded(EffectsCopy.overload(hasDrums = true))
        assertEquals(notice, sequencer().message)
        assertTrue(bed.session.state.value.effectsOverloaded)

        viewModel.messageShown()
        runCurrent()
        assertFalse(bed.session.state.value.effectsOverloaded, "no other screen shows it again for this project")
        assertEquals(notice, sequencer().message, "the snackbar on show stays until it is dismissed")
        viewModel.messageDismissed()
        assertNull(sequencer().message)
    }

    @Test
    fun nothingIsEditableWhileATakeRuns() = test(beat) { bed ->
        assertTrue(sequencer().editable)
        bed.startTake(this)
        assertFalse(sequencer().editable)
        val hits = bed.hits()
        viewModel.stepTap(DrumSound.Snare, 4)
        viewModel.paintStart()
        viewModel.paint(DrumSound.Snare, 5, HitLevel.Normal, audition = true)
        viewModel.paintEnd()
        assertEquals(hits, bed.hits())
    }

    @Test
    fun soundsThatCouldNotBeLoadedAreSaidOnPadsWhenItIsInFront() =
        test(beat, open = null, kits = FakeDrumKitSource(unreadable = setOf(DrumKit.Vintage to DrumSound.Clap))) { bed ->
            assertIs<PadsUiState.NoProject>(ui())
            bed.session.open(beat.id)
            runCurrent()
            assertEquals(PadsMessage.SoundsFailed(1), sequencer().message)
            assertEquals("1 drum sound could not be loaded", sequencer().message?.text)
        }

    // --- Loop and the repeat (spec FR-053 to FR-055; contracts/document-and-session.md §4.3) ---------------------------

    /** The engine's `setRepeat` calls from call number [from] on. */
    private fun DrumsTestSession.repeats(from: Int = 0): List<String> = engine.calls.drop(from).filter { it.startsWith("setRepeat") }

    /** The transport calls that move the playhead, from call number [from] on. */
    private fun DrumsTestSession.seeks(from: Int = 0): List<String> = engine.calls.drop(from).filter { it.startsWith("seek(") }

    private fun twoPatterns(): Project = DrumProjects.withDrums("two", DrumProjects.patternClip(), second())

    /** As many pattern clips as a project holds (spec FR-023): the clip on show first, the rest a bar each after it. */
    private fun full(): Array<PatternClip> = Array(ProjectLimits.MAX_PATTERN_CLIPS) { index ->
        if (index == 0) DrumProjects.patternClip() else DrumProjects.patternClip(ClipId("more-$index"), start = 16.0 + 4.0 * index, length = 4.0)
    }

    /**
     * The picker's project: "Drums" with "Pattern 1" from beat 0 and "Pattern 2" from beat 18 to 26 (a signature change
     * would leave a clip so), listed out of time order, and "Drums 2" with "Pattern 3" over two bars from beat 0.
     */
    private fun picker(): Project {
        val first = DrumProjects.withDrums("picker", second(start = 18.0).copy(lengthBeats = Beats(8.0)), DrumProjects.patternClip())
        val third = DrumProjects.patternClip(ClipId("pattern-3"), length = 8.0).copy(name = "Pattern 3")
        return first.copy(tracks = first.tracks.adding(DrumProjects.drumTrack(TrackId("drums-2"), Drums(patternClips = persistentListOf(third))).copy(name = "Drums 2")))
    }

    /** Pads is left as the shell leaves it: it tells the session first, and the screen ends when its transition does. */
    private fun leavePads(bed: DrumsTestSession) {
        bed.session.padsVisible(false)
        viewModel.screenVisible(false)
    }

    /** Pads comes on show as the shell shows it: the session is told before the screen is composed. */
    private fun enterPads(bed: DrumsTestSession) {
        bed.session.padsVisible(true)
        viewModel.screenVisible(true)
    }

    @Test
    fun loopIsOnAtFirstAndSavedWithTheProjectsViewState() = test(beat) { bed ->
        assertTrue(sequencer().loop)
        viewModel.loop(false)
        assertFalse(sequencer().loop)
        assertTrue(bed.session.state.value.viewState.pads.loop, "the save waits, as the zoom's does")
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse(bed.session.state.value.viewState.pads.loop)
        viewModel.loop(true)
        viewModel.screenVisible(false)
        runCurrent()
        assertTrue(bed.session.state.value.viewState.pads.loop, "a change made just before Pads is left is saved all the same")
    }

    @Test
    fun aProjectLeftWithLoopOffComesBackWithItOffAndSetsNoRule() =
        test(beat, before = { it.session.saveViewState(ProjectViewState(pads = PadsViewState(loop = false))) }) { bed ->
            assertFalse(sequencer().loop)
            assertEquals(emptyList(), bed.repeats())
            viewModel.loop(true)
            assertEquals(listOf("setRepeat(0.0..16.0 period 4.0 offset 0.0)"), bed.repeats())
        }

    @Test
    fun whilePadsIsOnShowWithLoopOnTheSessionRepeatsThePatternOnShow() = test(beat) { bed ->
        assertEquals(listOf("setRepeat(0.0..16.0 period 4.0 offset 0.0)"), bed.repeats(), "Pads came on show with Loop on")
        var from = bed.mark()
        viewModel.loop(false)
        assertEquals(listOf("setRepeat(null)"), bed.repeats(from), "Loop off")
        from = bed.mark()
        viewModel.loop(false)
        assertEquals(emptyList(), bed.repeats(from))
        viewModel.loop(true)
        assertEquals(listOf("setRepeat(0.0..16.0 period 4.0 offset 0.0)"), bed.repeats(from), "Loop on again")
        from = bed.mark()
        leavePads(bed)
        assertEquals(listOf("setRepeat(null)"), bed.repeats(from), "Pads was left")
        assertTrue(sequencer().loop, "leaving does not switch Loop off")
        from = bed.mark()
        enterPads(bed)
        assertEquals(listOf("setRepeat(0.0..16.0 period 4.0 offset 0.0)"), bed.repeats(from), "and came on show again")
    }

    @Test
    fun betweenTheShellsLeaveAndTheScreensEndNothingIsRepeated() = test(beat) { bed ->
        // Another destination was chosen: the shell said so, and the screen is still composed while it fades out.
        bed.session.padsVisible(false)
        assertNull(bed.engine.lastRepeat)
        val from = bed.mark()
        viewModel.loop(false)
        viewModel.loop(true)
        assertNull(bed.session.edit(SetSwing(drums, Swing(20))), "a change of the project the screen still maps")
        runCurrent()
        assertEquals(emptyList(), bed.repeats(from), "Timeline has no rule, not even for the length of a fade")
        assertNull(bed.engine.lastRepeat)
        viewModel.screenVisible(false)
        assertEquals(emptyList(), bed.repeats(from))
    }

    @Test
    fun withoutAPatternOnShowThereIsNothingToRepeat() = test(plain) { bed ->
        assertIs<PadsUiState.NoDrumTrack>(ui())
        assertEquals(emptyList(), bed.repeats())
        viewModel.addDrumTrack()
        val added = sequencer().clip
        assertEquals(1, bed.repeats().size, "the pattern that was added is on show, and repeated: ${bed.repeats()}")
        assertNotNull(bed.project().findPatternClip(added))
    }

    @Test
    fun anotherPatternOnShowIsRepeatedInItsPlaceAndWhileItPlaysFromTheSpansEnd() = test(twoPatterns()) { bed ->
        var from = bed.mark()
        viewModel.selectPattern(ClipId("pattern-2"))
        assertEquals(listOf("setRepeat(16.0..32.0 period 4.0 offset 0.0)"), bed.repeats(from), "stopped: the new clip at once")
        viewModel.playPause()
        runCurrent()
        assertTrue(sequencer().playing)
        from = bed.mark()
        viewModel.selectPattern(clip)
        assertEquals(listOf("setRepeat(0.0..16.0 period 4.0 offset 0.0, atSpanEnd)"), bed.repeats(from), "playing: when the span that sounds ends")
        assertEquals(emptyList(), bed.seeks(from), "the session moves nothing itself")
        viewModel.playPause()
        runCurrent()
    }

    @Test
    fun withLoopOffAnotherPatternOnShowSetsNoRule() = test(twoPatterns()) { bed ->
        viewModel.loop(false)
        val from = bed.mark()
        viewModel.selectPattern(ClipId("pattern-2"))
        assertEquals(ClipId("pattern-2"), sequencer().clip)
        assertEquals(emptyList(), bed.repeats(from))
    }

    @Test
    fun comingOnShowWhileTheProjectPlaysSetsTheRuleAndMovesNothing() = test(beat) { bed ->
        leavePads(bed)
        bed.session.seek(Beats(40.0)) // beyond the clip: Timeline plays the song there
        runCurrent()
        bed.session.play()
        runCurrent()
        val from = bed.mark()
        enterPads(bed)
        runCurrent()
        assertEquals(listOf("setRepeat(0.0..16.0 period 4.0 offset 0.0)"), bed.repeats(from))
        assertEquals(emptyList(), bed.seeks(from), "opening Pads does not interrupt what plays")
        assertTrue(sequencer().playing)
        bed.session.pause()
        runCurrent()
    }

    @Test
    fun aPatternThatIsGoneClearsTheRuleAndThePatternThenOnShowIsRepeated() = test(twoPatterns()) { bed ->
        var from = bed.mark()
        assertNull(bed.session.edit(DeleteClip(clip)))
        assertEquals(ClipId("pattern-2"), sequencer().clip)
        assertEquals(listOf("setRepeat(null)", "setRepeat(16.0..32.0 period 4.0 offset 0.0)"), bed.repeats(from))
        from = bed.mark()
        assertNull(bed.session.edit(DeleteClip(ClipId("pattern-2"))))
        assertIs<PadsUiState.NoPattern>(ui())
        assertEquals(listOf("setRepeat(null)"), bed.repeats(from))
        // Undo brings the clip back and Pads shows it: it is repeated again.
        from = bed.mark()
        viewModel.undo()
        assertEquals(ClipId("pattern-2"), sequencer().clip)
        assertEquals(listOf("setRepeat(16.0..32.0 period 4.0 offset 0.0)"), bed.repeats(from))
    }

    @Test
    fun nothingButLoopOffLeavingPadsAndAPatternThatIsGoneClearsTheRule() = test(beat) { bed ->
        val from = bed.mark()
        viewModel.playPause()
        runCurrent()
        viewModel.playPause() // Pause
        runCurrent()
        viewModel.skipToStart() // Stop
        runCurrent()
        viewModel.stepBar(1)
        runCurrent()
        viewModel.mode(PadsMode.Level)
        viewModel.soundPress(DrumSound.Snare)
        viewModel.stepTap(DrumSound.Snare, 4)
        viewModel.undo()
        viewModel.redo()
        viewModel.toggleMetronome()
        viewModel.setMasterVolume(50)
        viewModel.messageDismissed()
        bed.session.flushSave() // the app went behind another, or the screen locked
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(emptyList(), bed.repeats(from), "the rule the engine holds is the one Pads set when it came on show")
        assertNotNull(bed.engine.lastRepeat)
    }

    @Test
    fun whileATakeRunsNoRuleIsSetAndTheSwitchStillTurns() = test(beat) { bed ->
        bed.startTake(this)
        assertNull(bed.engine.lastRepeat, "the count-in took the rule away")
        val from = bed.mark()
        viewModel.loop(false)
        viewModel.loop(true)
        assertTrue(sequencer().loop)
        assertEquals(emptyList(), bed.repeats(from), "nothing repeats under a take")
    }

    @Test
    fun theTempoPillsChangeDuringTheRepeatReachesTheProjectAndLeavesTheRule() = test(beat) { bed ->
        viewModel.playPause()
        runCurrent()
        val from = bed.mark()
        viewModel.tempoDragging(Tempo(100))
        viewModel.tempoCommit(Tempo(96))
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(Tempo(96), bed.project().tempo, "the pill's change is the project's tempo (SetTempo)")
        assertTrue(bed.engine.calls.drop(from).any { it.startsWith("setTempo") }, "and the engine's: ${bed.engine.calls.drop(from)}")
        assertEquals(emptyList(), bed.repeats(from), "the rule is in beats: the tempo does not alter it")
        viewModel.playPause()
        runCurrent()
    }

    // --- The tempo pill (spec FR-029; feature 009 FR-036) --------------------------------------------------------------

    @Test
    fun theTempoDialogsDragChangesTheProjectsTempoAsOneUndoStep() = test(beat) { bed ->
        val before = sequencer().tempo
        viewModel.tempoDragging(Tempo(100))
        viewModel.tempoDragging(Tempo(90))
        viewModel.tempoCommit(Tempo(92))
        assertEquals(Tempo(92), sequencer().tempo)
        assertEquals(Tempo(92), bed.project().tempo)
        viewModel.undo()
        assertEquals(before, sequencer().tempo, "the whole drag undoes as one step")
    }

    /** "Done" on a dialog nothing was changed in leaves undo and redo as they were (feature 009, T150). */
    @Test
    fun theTempoDialogsDoneWithoutAChangeIsNoUndoStepAndKeepsRedo() = test(beat) { bed ->
        val before = bed.session.state.value
        viewModel.tempoCommit(sequencer().tempo)
        assertEquals(before.canUndo, bed.session.state.value.canUndo, "nothing was changed, so there is no step more")
        viewModel.tempoCommit(Tempo(92))
        viewModel.undo()
        viewModel.tempoCommit(sequencer().tempo)
        assertTrue(bed.session.state.value.canRedo, "the undone tempo can still be redone")
    }

    @Test
    fun aRunOfTapsBecomesTheTempoAndEndsAfterItsWindow() = test(beat) { bed ->
        val before = sequencer().tempo
        assertEquals(TapCaption.Rest, viewModel.tapCaption.value)
        viewModel.tapTempo(0L)
        assertEquals(TapCaption.Again, viewModel.tapCaption.value)
        viewModel.tapTempo(600_000_000L)
        viewModel.tapTempo(1_200_000_000L)
        assertEquals(TapCaption.Counting(3), viewModel.tapCaption.value)
        assertEquals(Tempo(100), sequencer().tempo, "two intervals of 0.6 s")
        advanceTimeBy(2_100)
        runCurrent()
        assertEquals(TapCaption.Rest, viewModel.tapCaption.value)
        viewModel.undo()
        assertEquals(before, bed.project().tempo, "the run was one undo step")
    }

    @Test
    fun theTempoDoesNotChangeWhileATakeRuns() = test(beat) { bed ->
        val before = bed.project().tempo
        bed.startTake(this)
        viewModel.tempoDragging(Tempo(100))
        viewModel.tapTempo(0L)
        viewModel.tapTempo(600_000_000L)
        assertEquals(before, bed.project().tempo)
        assertEquals(TapCaption.Rest, viewModel.tapCaption.value)
    }

    // --- The kit, the mode, the swing and the sounds' settings (spec FR-039, FR-045, FR-048, FR-050; US5) --------------

    @Test
    fun aKitChosenIsTheTracksKitHeardFromTheNextHitsAndOneUndoStep() = test(beat) { bed ->
        viewModel.chooseKit(DrumKit.Electro)
        assertEquals(KitUi("Electro", known = true, kit = DrumKit.Electro), sequencer().kit)
        assertEquals(KitRef.of(DrumKit.Electro), bed.drums().kit)
        assertEquals(DrumKit.Electro.ordinal, assertNotNull(bed.engine.lastDrums).tracks.single().kit, "the engine's table names the kit")
        viewModel.chooseKit(DrumKit.Electro) // the kit it has: no step
        viewModel.undo()
        assertEquals(KitUi("Studio", known = true, kit = DrumKit.Studio), sequencer().kit)
        assertEquals(PadsMessage.Step("Undid: kit"), sequencer().message)
        assertFalse(sequencer().canUndo, "choosing the kit it has made no step")
        viewModel.redo()
        assertEquals("Electro", sequencer().kit.name)
        assertEquals(PadsMessage.Step("Redid: kit"), sequencer().message)
    }

    @Test
    fun anUnknownKitIsNamedAndPlaysTheFirstKitUntilOneIsChosen() = test(withKit(KitRef("tape"))) { bed ->
        assertEquals(KitUi("Unknown kit: tape", known = false, kit = null), sequencer().kit)
        assertEquals(DrumKit.Default.ordinal, assertNotNull(bed.engine.lastDrums).tracks.single().kit, "the first kit's sounds play")
        assertEquals(KitRef("tape"), bed.drums().kit, "the document keeps the name it was given")
        viewModel.chooseKit(DrumKit.Vintage)
        assertEquals(KitUi("Vintage", known = true, kit = DrumKit.Vintage), sequencer().kit)
        viewModel.undo()
        assertEquals(KitRef("tape"), bed.drums().kit, "and gets it back with the step undone")
    }

    @Test
    fun theModeIsNoStepOfTheHistoryAndIsStepsWheneverTheSequencerOpens() = test(beat, DrumProjects.withDrums("other")) { bed ->
        viewModel.mode(PadsMode.Level)
        assertEquals(PadsMode.Level, sequencer().mode)
        assertFalse(sequencer().canUndo, "the mode is not in the history")
        viewModel.mode(PadsMode.Steps)
        viewModel.mode(PadsMode.Level)
        // A visit to Timeline and back.
        leavePads(bed)
        enterPads(bed)
        assertEquals(PadsMode.Steps, sequencer().mode, "Steps after a visit to Timeline")
        // Another project opens while Pads is on show.
        viewModel.mode(PadsMode.Level)
        bed.open(this, DrumProjects.withDrums("other"))
        assertEquals(PadsMode.Steps, sequencer().mode, "Steps in another project")
    }

    @Test
    fun aSwingDragIsOneUndoStepHeldInsideItsRangeAndADoubleTapReturnsToZero() = test(beat) { bed ->
        viewModel.setSwing(10)
        viewModel.setSwing(35)
        assertEquals(35, sequencer().swing, "the readout follows the drag")
        viewModel.setSwing(50)
        viewModel.swingEnd()
        assertEquals(Swing(50), bed.drums().swing)
        assertEquals(50, assertNotNull(bed.engine.lastDrums).tracks.single().swing, "the engine's table holds it")
        // A second drag is a step of its own, and the range holds whatever the gesture says.
        viewModel.setSwing(140)
        assertEquals(100, sequencer().swing)
        viewModel.setSwing(-5)
        assertEquals(0, sequencer().swing)
        viewModel.setSwing(70)
        viewModel.swingEnd()
        // The double tap: zero, as a gesture of its own.
        viewModel.setSwing(0)
        viewModel.swingEnd()
        assertEquals(0, sequencer().swing)
        viewModel.undo()
        assertEquals(70, sequencer().swing)
        assertEquals(PadsMessage.Step("Undid: swing"), sequencer().message)
        viewModel.undo()
        assertEquals(50, sequencer().swing, "the whole second drag is one step")
        viewModel.undo()
        assertEquals(0, sequencer().swing, "and so is the first")
        assertFalse(sequencer().canUndo)
        viewModel.redo()
        assertEquals(PadsMessage.Step("Redid: swing"), sequencer().message)
    }

    @Test
    fun aSoundsLevelDragIsOneUndoStepForThatSoundInATrackGainsRange() = test(beat) { bed ->
        viewModel.setSoundGain(DrumSound.Snare, -2f)
        viewModel.setSoundGain(DrumSound.Snare, -6f)
        assertEquals(-6f, sequencer().sounds[DrumSound.Snare.ordinal].gainDb)
        viewModel.soundGainEnd()
        assertEquals(-6f, bed.drums().sounds[DrumSound.Snare].gainDb)
        // Another sound's drag right after is a step of its own.
        viewModel.setSoundGain(DrumSound.Kick, 3f)
        viewModel.setSoundGain(DrumSound.Kick, 9f)
        assertEquals(6f, sequencer().sounds[DrumSound.Kick.ordinal].gainDb, "+6 dB at most, as a track's gain")
        viewModel.setSoundGain(DrumSound.Kick, Float.NEGATIVE_INFINITY)
        assertEquals(Float.NEGATIVE_INFINITY, sequencer().sounds[DrumSound.Kick.ordinal].gainDb, "down to silence")
        viewModel.setSoundGain(DrumSound.Kick, Float.NaN)
        assertEquals(Float.NEGATIVE_INFINITY, sequencer().sounds[DrumSound.Kick.ordinal].gainDb, "what is no level changes nothing")
        viewModel.setSoundGain(DrumSound.Kick, 2f)
        viewModel.soundGainEnd()
        // The double tap on the snare's level: 0 dB.
        viewModel.setSoundGain(DrumSound.Snare, 0f)
        viewModel.soundGainEnd()
        assertEquals(0f, sequencer().sounds[DrumSound.Snare.ordinal].gainDb)
        viewModel.undo()
        assertEquals(-6f, sequencer().sounds[DrumSound.Snare.ordinal].gainDb)
        assertEquals(PadsMessage.Step("Undid: Snare level"), sequencer().message)
        viewModel.undo()
        assertEquals(0f, sequencer().sounds[DrumSound.Kick.ordinal].gainDb, "the kick's whole drag is one step")
        assertEquals(PadsMessage.Step("Undid: Kick level"), sequencer().message)
        viewModel.undo()
        assertEquals(0f, sequencer().sounds[DrumSound.Snare.ordinal].gainDb)
        assertFalse(sequencer().canUndo)
        viewModel.redo()
        assertEquals(PadsMessage.Step("Redid: Snare level"), sequencer().message)
    }

    @Test
    fun muteAndSoloTurnASoundsSwitchesEachAStepOfItsOwn() = test(beat) { bed ->
        viewModel.toggleMute(DrumSound.ClosedHat)
        assertTrue(sequencer().sounds[DrumSound.ClosedHat.ordinal].muted)
        assertTrue(bed.drums().sounds[DrumSound.ClosedHat].muted)
        viewModel.toggleSolo(DrumSound.Kick)
        assertTrue(sequencer().sounds[DrumSound.Kick.ordinal].soloed)
        assertEquals(listOf(DrumSound.Kick), sequencer().sounds.filter { it.audible }.map { it.sound })
        assertEquals(1 shl DrumSound.Kick.ordinal, assertNotNull(bed.engine.lastDrums).tracks.single().audibleMask, "the engine hears the kick alone")
        val from = bed.mark()
        viewModel.soundPress(DrumSound.ClosedHat)
        assertEquals(listOf("triggerDrum(1,closedHat,normal)"), bed.triggers(from), "a muted sound's pad still plays it")
        viewModel.toggleSolo(DrumSound.Kick)
        assertFalse(sequencer().sounds[DrumSound.Kick.ordinal].soloed)
        viewModel.toggleMute(DrumSound.ClosedHat)
        assertFalse(sequencer().sounds[DrumSound.ClosedHat.ordinal].muted)
        viewModel.undo()
        assertTrue(sequencer().sounds[DrumSound.ClosedHat.ordinal].muted)
        assertEquals(PadsMessage.Step("Undid: Closed Hat mute"), sequencer().message)
        viewModel.undo()
        assertTrue(sequencer().sounds[DrumSound.Kick.ordinal].soloed)
        assertEquals(PadsMessage.Step("Undid: Kick solo"), sequencer().message)
        viewModel.undo()
        viewModel.undo()
        assertFalse(sequencer().canUndo, "four switches, four steps")
    }

    @Test
    fun noSettingChangesWhileATakeRuns() = test(beat) { bed ->
        bed.startTake(this)
        viewModel.chooseKit(DrumKit.LoFi)
        viewModel.setSwing(40)
        viewModel.swingEnd()
        viewModel.setSoundGain(DrumSound.Snare, -3f)
        viewModel.soundGainEnd()
        viewModel.toggleMute(DrumSound.Kick)
        viewModel.toggleSolo(DrumSound.Kick)
        assertEquals(Drums(patternClips = bed.drums().patternClips), bed.drums(), "kit, swing and sounds are what they were")
        assertNull(sequencer().message, "and nothing is said: the controls are disabled where they are offered")
    }

    // --- Beats and the quick tools (spec FR-058 to FR-060; US7) --------------------------------------------------------

    @Test
    fun theBeatsAreTheProjectSignaturesInTheirOrder() = test(beat) { bed ->
        assertEquals(BeatPresets.forSignature(TimeSignature.FourFour).map { BeatUi(it.name, it.name) }, sequencer().beats)
        assertNull(bed.session.edit(SetTimeSignature(TimeSignature.ThreeFour)))
        assertEquals(listOf(BeatUi("Waltz", "Waltz")), sequencer().beats)
    }

    @Test
    fun aBeatChosenReplacesTheHitsAndTheLengthIsHeardAndIsOneUndoStep() = test(beat) { bed ->
        viewModel.chooseKit(DrumKit.Electro)
        viewModel.setSwing(30)
        viewModel.swingEnd()
        val before = assertNotNull(bed.project().findPatternClip(clip))
        val hipHop = BeatPresets.forSignature(TimeSignature.FourFour).single { it.name == "Hip-Hop" }
        viewModel.chooseBeat("Hip-Hop")
        val after = assertNotNull(bed.project().findPatternClip(clip))
        assertEquals(hipHop.asPattern(), after.pattern)
        assertEquals(2, sequencer().bars)
        assertEquals(before.copy(pattern = after.pattern), after, "the clip stays where and as long as it was")
        assertEquals(KitRef.of(DrumKit.Electro), bed.drums().kit, "the kit stays")
        assertEquals(30, bed.drums().swing.percent, "the swing stays")
        assertEquals(2, assertNotNull(bed.engine.lastDrums).clips.single().bars, "heard through the engine's next table")
        viewModel.undo()
        assertEquals(before.pattern, assertNotNull(bed.project().findPatternClip(clip)).pattern, "one undo step restores the hits and the length")
        assertEquals(1, sequencer().bars)
        viewModel.chooseBeat("No such beat")
        assertEquals(before.pattern, assertNotNull(bed.project().findPatternClip(clip)).pattern, "a name the signature has no beat for changes nothing")
    }

    @Test
    fun aBeatOfOneBarChosenOnTheSecondBarShowsTheFirst() = test(beat) {
        viewModel.setPatternLength(2)
        viewModel.showBar(1)
        viewModel.chooseBeat("Rock")
        assertEquals(1, sequencer().bars)
        assertEquals(0, sequencer().barOnShow)
    }

    @Test
    fun fillPutsANormalHitOnEveryNthStepOfEveryBarAndIsOneUndoStep() = test(beat) { bed ->
        viewModel.setPatternLength(2)
        viewModel.fill(DrumSound.ClosedHat, 2)
        val hats = assertNotNull(bed.project().findPatternClip(clip)).pattern.hits.filterKeys { it.sound == DrumSound.ClosedHat }
        assertEquals((0..1).flatMap { bar -> (0 until 16 step 2).map { StepAddress(DrumSound.ClosedHat, bar, it) to HitLevel.Normal } }.toMap(), hats)
        viewModel.fill(DrumSound.Kick, 4)
        val kicks = assertNotNull(bed.project().findPatternClip(clip)).pattern.hits.filterKeys { it.sound == DrumSound.Kick }
        assertEquals((0..1).flatMap { bar -> listOf(0, 4, 8, 12).map { StepAddress(DrumSound.Kick, bar, it) to HitLevel.Normal } }.toMap(), kicks, "the kick's own hits are replaced")
        viewModel.undo()
        val back = assertNotNull(bed.project().findPatternClip(clip)).pattern.hits.filterKeys { it.sound == DrumSound.Kick }
        assertEquals(setOf(StepAddress(DrumSound.Kick, 0, 0), StepAddress(DrumSound.Kick, 1, 0)), back.keys, "one undo step for the kick's fill")
        val mark = bed.project()
        viewModel.fill(DrumSound.Kick, 3)
        assertEquals(mark, bed.project(), "a step count the menu does not offer changes nothing")
    }

    @Test
    fun clearRemovesThatSoundsHitsThroughoutThePatternAndIsOneUndoStep() = test(beat) { bed ->
        viewModel.stepTap(DrumSound.Snare, 4)
        viewModel.setPatternLength(2)
        viewModel.clearSound(DrumSound.Kick)
        val hits = assertNotNull(bed.project().findPatternClip(clip)).pattern.hits
        assertTrue(hits.keys.none { it.sound == DrumSound.Kick })
        assertEquals(setOf(StepAddress(DrumSound.Snare, 0, 4), StepAddress(DrumSound.Snare, 1, 4)), hits.keys, "the snare stays in both bars")
        viewModel.undo()
        assertEquals(2, assertNotNull(bed.project().findPatternClip(clip)).pattern.hits.keys.count { it.sound == DrumSound.Kick })
    }

    @Test
    fun clearPatternClearsAtOnceAndItsMessageUndoesIt() = test(beat) { bed ->
        viewModel.stepTap(DrumSound.Snare, 4)
        val before = assertNotNull(bed.project().findPatternClip(clip)).pattern
        viewModel.clearPattern()
        assertTrue(assertNotNull(bed.project().findPatternClip(clip)).pattern.hits.isEmpty())
        assertEquals(PadsMessage.PatternCleared, sequencer().message)
        assertEquals("Pattern cleared", sequencer().message?.text)
        assertEquals("Undo", sequencer().message?.action)
        viewModel.messageAction()
        assertEquals(before, assertNotNull(bed.project().findPatternClip(clip)).pattern, "the snackbar's Undo brings every hit back")
        assertNull(sequencer().message)
        assertTrue(sequencer().canRedo)
    }

    @Test
    fun anEmptyPatternClearedMakesNoStepAndSaysNothing() = test(beat) { bed ->
        viewModel.clearSound(DrumSound.Kick)
        val undoable = sequencer().canUndo
        viewModel.clearPattern()
        assertNull(sequencer().message)
        assertEquals(undoable, sequencer().canUndo, "nothing to clear is no step")
        assertTrue(assertNotNull(bed.project().findPatternClip(clip)).pattern.hits.isEmpty())
    }

    @Test
    fun noToolOrVariationChangesThePatternWhileATakeRuns() = test(beat) { bed ->
        bed.startTake(this)
        val before = bed.project()
        viewModel.addPattern()
        viewModel.duplicatePattern()
        assertEquals(before, bed.project())
        assertEquals(clip, sequencer().clip, "no clip that was not made is put on show")
        assertNull(store.timelineSelection, "nor left selected for Timeline")
        viewModel.chooseBeat("Rock")
        viewModel.fill(DrumSound.Kick, 1)
        viewModel.clearSound(DrumSound.Kick)
        viewModel.clearPattern()
        assertEquals(before, bed.project())
        assertNull(sequencer().message, "a clear that was not made is not announced")
    }

    // --- The keyboard's cursor (contracts/pads-ui.md §8; spec FR-066; T122) -----------------------------------------------------

    @Test
    fun theCursorMovesOneStepAndStopsAtTheBarsEnds() = test(beat) {
        assertNull(sequencer().cursor, "no cursor until a key moves it: the field shows it on the bar's first step")
        viewModel.moveCursor(-1)
        assertEquals(StepCursor(0), sequencer().cursor, "left of the first step is the first step")
        viewModel.moveCursor(1)
        viewModel.moveCursor(1)
        assertEquals(StepCursor(2), sequencer().cursor)
        repeat(20) { viewModel.moveCursor(1) }
        assertEquals(StepCursor(15), sequencer().cursor, "it stops at the bar's last step")
        viewModel.moveCursor(-1)
        assertEquals(StepCursor(14), sequencer().cursor)
    }

    @Test
    fun homeAndEndTakeTheCursorToTheBarsFirstAndLastStep() = test(beat) {
        viewModel.cursorToEnd(last = true)
        assertEquals(StepCursor(15), sequencer().cursor)
        viewModel.cursorToEnd(last = false)
        assertEquals(StepCursor(0), sequencer().cursor)
    }

    @Test
    fun upAndDownSelectTheNeighbouringSoundWithoutPlayingItAndStopAtTheEnds() = test(beat) { bed ->
        assertEquals(DrumSound.Kick, sequencer().selectedSound)
        val from = bed.engine.calls.size
        viewModel.neighbourSound(-1)
        assertEquals(DrumSound.Kick, sequencer().selectedSound, "nothing is above the first sound")
        viewModel.neighbourSound(1)
        assertEquals(DrumSound.Snare, sequencer().selectedSound)
        repeat(10) { viewModel.neighbourSound(1) }
        assertEquals(DrumSound.Crash, sequencer().selectedSound, "nothing is below the last sound")
        viewModel.neighbourSound(-1)
        assertEquals(DrumSound.HighTom, sequencer().selectedSound)
        assertTrue(bed.triggers(from).isEmpty(), "a sound chosen by key is not heard: ${bed.triggers(from)}")
    }

    @Test
    fun theCursorStaysInsideTheBarWhenTheSignatureShortensIt() = test(beat) { bed ->
        viewModel.cursorToEnd(last = true)
        assertEquals(StepCursor(15), sequencer().cursor)
        assertNull(bed.session.edit(SetTimeSignature(TimeSignature.ThreeFour)))
        assertEquals(StepCursor(11), sequencer().cursor, "a 3/4 bar has twelve steps")
        viewModel.moveCursor(-1)
        assertEquals(StepCursor(10), sequencer().cursor, "it moves from where it is shown")
        viewModel.moveCursor(1)
        viewModel.moveCursor(1)
        assertEquals(StepCursor(11), sequencer().cursor)
        assertNull(bed.session.edit(SetTimeSignature(TimeSignature.FourFour)))
        assertEquals(StepCursor(11), sequencer().cursor, "a longer bar leaves it where it was")
    }

    private fun DrumsTestSession.drums(): Drums = assertNotNull(project().drumTracks.single().drums)

    /** [beat] whose drum track names [kit] in its document. */
    private fun withKit(kit: KitRef): Project = DrumProjects.plain("kit").let { plain ->
        plain.copy(tracks = plain.tracks.adding(DrumProjects.drumTrack(drums = Drums(kit = kit, patternClips = persistentListOf(DrumProjects.patternClip())))))
    }
}
