package audio.tembra.ui.timeline

import audio.tembra.data.projects.FakeDrumKitSource
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.session.RecordingController
import audio.tembra.ui.platform.MicrophonePermissionStatus
import audio.tembra.ui.platform.FakeMicrophonePermission
import audio.tembra.ui.platform.FakeAudioRouteMonitor
import androidx.compose.ui.unit.dp
import audio.tembra.core.project.CountIn
import audio.tembra.core.recording.MonitorState
import audio.tembra.core.recording.RecordingState
import audio.tembra.ui.transport.RecordButtonState
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.BuiltInClickSound
import audio.tembra.core.metronome.ClickSound
import audio.tembra.core.metronome.MetronomeStyle
import audio.tembra.core.metronome.Subdivision
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.AudioAsset
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.AudioFormat
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipTemplate
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.Pan
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.RenameTrack
import audio.tembra.core.project.SetEffectOn
import audio.tembra.core.project.SetRackOn
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.DemoProjectIds
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.projects.ImportRefusal
import audio.tembra.data.projects.ImportResult
import audio.tembra.data.projects.OverviewStatus
import audio.tembra.data.projects.PickedFile
import audio.tembra.data.projects.WaveformOverview
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.engine.PlayResult
import audio.tembra.engine.perf.AudioHealth
import audio.tembra.ui.drop.DropOutcome
import audio.tembra.ui.drop.DropPlan
import audio.tembra.ui.drop.SkipReason
import audio.tembra.ui.drop.SkippedItem
import audio.tembra.ui.effects.RackMessage
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.metronome.TapCaption
import audio.tembra.ui.mixer.MeterSource
import audio.tembra.ui.mixer.MixerAnchors
import audio.tembra.ui.mixer.MixerHeight
import audio.tembra.ui.mixer.StripForm
import audio.tembra.ui.platform.FakeAudioFilePicker
import audio.tembra.ui.platform.FakeBackgroundPlaybackHost
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.platform.FakeWindowControls
import audio.tembra.ui.session.AppStartup
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.shortcuts.KeyInput
import audio.tembra.ui.shortcuts.PrimaryModifier
import audio.tembra.ui.shortcuts.ShortcutAction
import audio.tembra.ui.shortcuts.ShortcutCatalogue
import audio.tembra.ui.shortcuts.ShortcutDispatcher
import audio.tembra.ui.shortcuts.ShortcutPlatform
import audio.tembra.ui.shortcuts.ShortcutScope
import audio.tembra.ui.shortcuts.ShortcutTargets
import audio.tembra.ui.tracksettings.SettingsSection
import androidx.compose.ui.input.key.Key
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okio.Buffer
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.TrackAutomation
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.automation
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.ui.session.AutomationNotice
import kotlin.test.assertNotNull
import audio.tembra.core.project.RemoveEffect
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import audio.tembra.core.automation.MasterVolumeScale
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.EffectSetting
import audio.tembra.ui.automation.AutomationMark
import audio.tembra.ui.automation.ControlAutomationUi

/** The Timeline ViewModel over the session and the fakes (contracts/timeline-screen.md; T077, User Story 1). */
@OptIn(ExperimentalCoroutinesApi::class)
class TimelineViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val demo = DemoProject.build(DemoProjectIds.fixed())
    private val drumsTrack = demo.tracks[0].id
    private val drumsClip = demo.tracks[0].clips[0].id
    private val bassTrack = demo.tracks[1].id
    private val drumsAsset = DemoProject.BUNDLED_ASSET_IDS.getValue("drums")
    private val overview = WaveformOverview(channels = 1, frames = 512, completedBaseBuckets = 2, levels = emptyList())
    private val engine = FakeAudioEngine()
    private val repository = FakeProjectRepository(initial = listOf(demo))
    private val picker = FakeAudioFilePicker()
    private val preferences = FakeMetronomePreferences()
    private val timelinePreferences = FakeTimelinePreferences()
    private val recordingPreferences = FakeTimelinePreferences()
    private val routes = FakeAudioRouteMonitor()
    private val windowControls = FakeWindowControls()
    private val windowCapabilities = FakeWindowCapabilities()
    private val racks = RackViewStore()

    /** Application-scoped, as the racks' store is: every ViewModel a test makes shares it. */
    private val automationStore = AutomationViewStore()
    private val session = ProjectSession(
        repository = repository,
        audio = engine,
        metronome = engine,
        effects = engine,
        drums = engine,
        automation = engine,
        kits = FakeDrumKitSource(),
        preferences = preferences,
        host = FakeBackgroundPlaybackHost(),
        recording = RecordingController(
            audio = engine,
            permission = FakeMicrophonePermission(MicrophonePermissionStatus.Granted),
            routes = routes,
            host = FakeBackgroundPlaybackHost(),
            preferences = recordingPreferences,
            repository = repository,
            scope = scope,
            clock = { 0L },
            tokens = { "take-1" },
            mirrorIntervalMs = 100,
        ),
        armed = automationStore,
        scope = scope,
        overviewReader = { overview },
        ioDispatcher = dispatcher,
        endWatchIntervalMs = Long.MAX_VALUE, // the end-of-project watcher would keep virtual time from running dry
    )
    private lateinit var viewModel: TimelineViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = TimelineViewModel(session, picker, preferences, timelinePreferences, windowControls, windowCapabilities, racks, PadsViewStore(), automationStore)
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    /** Every test hides the screen when it ends: `runTest` drains the scheduler, and the 10 Hz poll is an endless timer. */
    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            viewModel.screenVisible(false)
        }
    }

    /** Recording tests also cancel the session scope at the end: the controller's 10 Hz mirror never idles while a track is armed. */
    private fun recordingTest(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            viewModel.screenVisible(false)
            scope.cancel()
        }
    }

    /**
     * One mirror tick: the controller's 10 Hz mirror never idles while a track is armed, so the recording tests step
     * the clock instead of advancing until idle.
     */
    private fun TestScope.settle() {
        runCurrent()
        advanceTimeBy(101)
        runCurrent()
    }

    /** Arms the drums and presses Record; with [countIn] off the take runs at once, otherwise the count-in is ended by hand. */
    private fun TestScope.startTake(countIn: CountIn = CountIn.ONE_BAR) {
        viewModel.setCountIn(countIn)
        viewModel.arm(drumsTrack)
        settle()
        assertIs<RecordingState.Armed>(session.state.value.recording.phase)
        viewModel.record()
        settle()
        if (countIn != CountIn.OFF) {
            assertIs<RecordingState.PreRoll>(session.state.value.recording.phase)
            engine.endPreRoll()
            advanceTimeBy(101)
            runCurrent()
        }
        assertIs<RecordingState.Recording>(session.state.value.recording.phase)
    }

    /** The derived state after the scheduler ran: `uiState` is combined on the ViewModel's scope, never inline. */
    private fun TestScope.ui(): TimelineUiState {
        runCurrent()
        return viewModel.uiState.value
    }

    /** Startup opens the last-opened project: the fixture demo with its fixed ids (a fresh library would install a random one). */
    private fun TestScope.openDemo() {
        repository.calls.clear()
        scope.launch { repository.setOpen(demo.id) }
        runCurrent()
        AppStartup(session, repository, scope).start()
        advanceUntilIdle()
        viewModel.screenVisible(true)
        viewModel.viewportMeasured(widthPx = 1000.0, densityScale = 2.0)
        runCurrent()
    }

    private fun TestScope.collectMessages(): List<TimelineMessage> {
        val received = mutableListOf<TimelineMessage>()
        backgroundScope.launch { viewModel.messages.collect { received += it } }
        return received
    }

    @Test
    fun theLeftEdgeBeatAndTheZoomSurviveEveryWindowWidth() = test {
        // Feature 011 (spec FR-007, SC-003): bar 9 at the left edge and a closer zoom stay put as the window steps
        // 1200 -> 700 -> 400 -> 1200 dp wide; each width re-derives the pixels from the beats.
        openDemo()
        viewModel.viewportMeasured(widthPx = 1200.0 * 2, densityScale = 2.0)
        viewModel.zoomStep(2)
        viewModel.scrollTo(Beats(32.0))
        runCurrent()
        val left = viewModel.uiState.value.viewport.scrollBeats
        val zoom = viewModel.uiState.value.viewport.pixelsPerBeat
        assertEquals(Beats(32.0), left)
        for (widthDp in listOf(700.0, 400.0, 1200.0)) {
            viewModel.viewportMeasured(widthPx = widthDp * 2, densityScale = 2.0)
            runCurrent()
            assertEquals(left, viewModel.uiState.value.viewport.scrollBeats, "left-edge beat at $widthDp dp")
            assertEquals(zoom, viewModel.uiState.value.viewport.pixelsPerBeat, "zoom at $widthDp dp")
        }
    }

    @Test
    fun theFullScreenItemFollowsTheWindowControls() = test {
        // Feature 011 (spec FR-010a, research R21).
        openDemo()
        assertEquals(FullScreenItem.Hidden, viewModel.uiState.value.fullScreenItem)
        windowControls.fullScreenAvailable.value = true
        runCurrent()
        assertEquals(FullScreenItem.Enter, viewModel.uiState.value.fullScreenItem)
        viewModel.setFullScreen(true)
        windowControls.isFullScreen.value = true
        runCurrent()
        assertEquals(FullScreenItem.Exit, viewModel.uiState.value.fullScreenItem)
        viewModel.setFullScreen(false)
        assertEquals(listOf(true, false), windowControls.requests)
    }

    @Test
    fun theFirstStateShowsTheDemoProject() = test {
        assertFalse(viewModel.uiState.value.loaded)
        openDemo()
        val state = ui()
        assertTrue(state.loaded)
        assertEquals(DemoProject.NAME, state.projectName)
        assertEquals(Tempo(124), state.tempo)
        assertEquals(listOf("Drums", "Bass", "Keys", "Pad"), state.tracks.map { it.name })
        assertEquals(5, state.tracks.sumOf { it.clips.size })
        assertEquals("00:00.00 / 00:30.96", state.transport.readoutText)
        assertEquals(PlaybackState.Stopped(Beats.Zero), state.playback)
        assertEquals(GridSize.Default, state.grid)
        assertTrue(state.tracks.all { track -> track.clips.all { it.overview === overview && it.available } })
        assertTrue(state.isFirstContentReady, "every overview is ready")
    }

    @Test
    fun firstContentWaitsForEveryVisibleOverview() = test {
        repository.overviewStatuses.update { it + (drumsAsset to OverviewStatus.Building(0.5f)) }
        openDemo()
        assertFalse(ui().isFirstContentReady)
        assertEquals(OverviewStatus.Building(0.5f), ui().tracks[0].clips[0].overviewStatus)
        repository.overviewStatuses.update { it + (drumsAsset to OverviewStatus.Ready) }
        // Never advanceUntilIdle once the screen is visible: the 10 Hz poll is an endless timer under virtual time.
        advanceTimeBy(50)
        runCurrent()
        assertTrue(ui().isFirstContentReady)
    }

    @Test
    fun theViewportFitsTheProjectOnTheFirstMeasure() = test {
        openDemo()
        val port = ui().viewport
        assertEquals(1000.0, port.widthPx)
        assertEquals(1000.0 / (128.0 * 2.0), port.pixelsPerBeat, "fit to 32 bars: the demo's 16 bars are shorter")
        assertEquals(64.0, port.projectLengthBeats.value, 1e-3, "the demo's loops are 64 beats at 124 BPM")
    }

    @Test
    fun playPauseSkipAndStepGoToTheSession() = test {
        openDemo()
        viewModel.playPause()
        runCurrent()
        assertEquals(PlaybackState.Playing, ui().playback)
        assertTrue(ui().isPlaying)
        viewModel.playPause()
        runCurrent()
        assertIs<PlaybackState.Stopped>(ui().playback)
        viewModel.stepBar(1)
        runCurrent()
        assertEquals("seek(4.0)", engine.calls.last())
        assertEquals(Beats(4.0), ui().positionBeats)
        viewModel.skipToStart()
        runCurrent()
        assertEquals("seek(0.0)", engine.calls.last())
        assertEquals(Beats.Zero, ui().positionBeats)
    }

    @Test
    fun aRulerTapSnapsToTheGridAndFollowsAgain() = test {
        openDemo()
        viewModel.scrollBy(10.0)
        assertFalse(ui().following)
        viewModel.seek(Beats(4.3))
        runCurrent()
        assertEquals("seek(4.25)", engine.calls.last(), "sixteenth grid")
        assertTrue(ui().following)
        assertEquals(Beats(4.25), ui().positionBeats)
        viewModel.setGrid(GridSize.Bar)
        viewModel.seek(Beats(5.9))
        runCurrent()
        assertEquals("seek(4.0)", engine.calls.last(), "bar grid")
    }

    @Test
    fun scrubbingPausesSilentlyAndResumesFromTheReleasePoint() = test {
        val received = collectMessages()
        openDemo()
        viewModel.playPause()
        runCurrent()
        viewModel.scrubStart()
        assertEquals("pause", engine.calls.last())
        viewModel.scrub(Beats(2.0))
        viewModel.scrubEnd(Beats(3.0))
        runCurrent()
        assertEquals(listOf("seek(3.0)", "play"), engine.calls.takeLast(2))
        assertEquals(PlaybackState.Playing, ui().playback)
        assertTrue(received.isEmpty())
        viewModel.playPause()
        runCurrent()
        viewModel.scrubStart()
        viewModel.scrubEnd(Beats(1.0))
        runCurrent()
        assertIs<PlaybackState.Stopped>(ui().playback, "a stopped transport stays stopped after a scrub")
    }

    /** Spec FR-011 (D1): the scrubbed playhead lands on the grid while it moves and where it is released; Off follows the finger. */
    @Test
    fun aScrubSnapsToTheGridDuringTheDragAndOnRelease() = test {
        openDemo()
        viewModel.scrubStart()
        viewModel.scrub(Beats(2.1))
        runCurrent()
        assertEquals("seek(2.0)", engine.calls.last(), "sixteenth grid during the drag")
        assertEquals(Beats(2.0), ui().positionBeats)
        viewModel.scrubEnd(Beats(3.4))
        runCurrent()
        assertEquals("seek(3.5)", engine.calls.last(), "sixteenth grid on release")
        assertEquals(Beats(3.5), ui().positionBeats)
        assertTrue(ui().following)
        viewModel.setGrid(GridSize.Bar)
        viewModel.scrubStart()
        viewModel.scrubEnd(Beats(5.9))
        runCurrent()
        assertEquals("seek(4.0)", engine.calls.last(), "bar grid on release")
        viewModel.setGrid(GridSize.Off)
        viewModel.scrubStart()
        viewModel.scrub(Beats(6.3))
        viewModel.scrubEnd(Beats(7.3))
        runCurrent()
        assertEquals(listOf("seek(6.3)", "seek(7.3)"), engine.calls.takeLast(2), "Off follows the finger")
        assertEquals(Beats(7.3), ui().positionBeats)
    }

    @Test
    fun theMasterVolumeIsAnEditThatReachesTheEngine() = test {
        openDemo()
        viewModel.setMasterVolume(50)
        assertEquals("setMaster(0.5)", engine.calls.last())
        assertEquals(50, ui().masterVolume)
        assertTrue(ui().canUndo)
    }

    @Test
    fun theMetronomeToggleAndTheGridArePersisted() = test {
        openDemo()
        viewModel.toggleMetronome()
        assertTrue(ui().metronomeOn)
        assertEquals("setMetronome(true)", engine.calls.last())
        viewModel.setGrid(GridSize.Eighth)
        assertEquals(GridSize.Eighth, ui().grid)
        advanceTimeBy(600)
        runCurrent()
        assertTrue(repository.calls.any { it == "saveViewState(${demo.id.value})" })
        assertEquals(GridSize.Eighth, repository.viewState(demo.id).grid)
    }

    @Test
    fun selectionAndSplitAvailabilityFollowThePlayhead() = test {
        openDemo()
        viewModel.selectClip(drumsTrack, drumsClip)
        assertEquals(Selection.ClipSelected(drumsTrack, drumsClip), ui().selection)
        assertFalse(ui().canSplit, "the playhead sits on the clip's start")
        viewModel.seek(Beats(8.0))
        runCurrent()
        assertTrue(ui().canSplit)
        viewModel.clearSelection()
        assertFalse(ui().canSplit)
    }

    @Test
    fun theFollowingViewPagesAfterThePlayhead() = test {
        openDemo()
        viewModel.zoomStep(6)
        val port = ui().viewport
        assertTrue(port.visibleBeats < 64.0, "zoomed in enough that the project overflows the view")
        viewModel.playPause()
        runCurrent()
        engine.nextTransport.positionBeats = port.visibleBeats + 1.0
        engine.nextTransport.audiblePositionSeconds = 20.0
        advanceTimeBy(150)
        runCurrent()
        val paged = ui()
        assertEquals(Beats(port.visibleBeats + 1.0), paged.positionBeats)
        assertEquals(20.0, paged.positionSeconds)
        assertEquals(port.visibleBeats + 1.0, paged.viewport.scrollBeats.value, "the view paged to the playhead")
    }

    /** The lead-in before 0:00: the view rests with it shown, it scrolls away, and skip-to-start brings it back. */
    @Test
    fun theViewRestsWithTheLeadInAndSkipToStartBringsItBack() = test {
        openDemo()
        viewModel.viewportMeasured(widthPx = 1000.0, densityScale = 2.0, leadInPx = 48.0)
        assertEquals(48.0, ui().viewport.xOf(Beats.Zero), 1e-9, "0:00 is in from the left edge at rest")
        viewModel.zoomStep(4)
        viewModel.scrollBy(400.0)
        assertTrue(ui().viewport.xOf(Beats.Zero) < 0.0, "0:00 scrolled off the screen")
        viewModel.skipToStart()
        assertEquals(48.0, ui().viewport.xOf(Beats.Zero), 1e-9, "skip-to-start shows the lead-in again")
    }

    @Test
    fun theFollowingViewPagesThePlayheadToTheLeadIn() = test {
        openDemo()
        viewModel.viewportMeasured(widthPx = 1000.0, densityScale = 2.0, leadInPx = 48.0)
        viewModel.zoomStep(6)
        val target = ui().viewport.endBeats.value + 1.0
        viewModel.playPause()
        runCurrent()
        engine.nextTransport.positionBeats = target
        engine.nextTransport.audiblePositionSeconds = 20.0
        advanceTimeBy(150)
        runCurrent()
        assertEquals(48.0, ui().viewport.xOf(Beats(target)), 1e-9, "the page starts with the playhead past the lead-in")
    }

    /** A zoom from before the project's start keeps its span and is held at the new zoom's lead-in. */
    @Test
    fun aZoomStartingBeforeTheProjectKeepsItsSpanAndTheLeadIn() = test {
        openDemo()
        viewModel.viewportMeasured(widthPx = 1000.0, densityScale = 2.0, leadInPx = 48.0)
        viewModel.zoomTo(Beats(-8.0), Beats(8.0))
        val port = ui().viewport
        assertEquals(16.0, port.visibleBeats, 1e-9, "the span does not depend on where the start lies")
        assertEquals(port.startScrollBeats, port.scrollBeats)
        assertEquals(48.0, port.xOf(Beats.Zero), 1e-9)
        viewModel.zoomTo(Beats.Zero, Beats(16.0))
        assertEquals(16.0, ui().viewport.visibleBeats, 1e-9)
        assertEquals(0.0, ui().viewport.xOf(Beats.Zero), 1e-9, "the start sits at the left edge")
    }

    // --- User Story 6 (T112) --------------------------------------------------------------------------------------------

    @Test
    fun expandingATrackOpensItsInlineRowAndAnotherCollapsesTheFirst() = test {
        openDemo()
        viewModel.expandTrack(drumsTrack)
        assertEquals(drumsTrack, ui().expandedTrack)
        viewModel.expandTrack(bassTrack)
        assertEquals(bassTrack, ui().expandedTrack, "one inline row at a time")
        viewModel.expandTrack(null)
        assertNull(ui().expandedTrack)
        viewModel.expandTrack(drumsTrack)
        viewModel.requestDeleteTrack(drumsTrack)
        viewModel.confirmDeleteTrack()
        assertNull(ui().expandedTrack, "a deleted track's row collapses")
    }

    // --- User Story 5 (T107) --------------------------------------------------------------------------------------------

    @Test
    fun aTempoDragIsOneUndoStepAndMovesTheRulerAndTheClick() = test {
        openDemo()
        viewModel.openSheet(TimelineSheet.TempoDialog)
        assertEquals(TimelineSheet.TempoDialog, ui().sheet)
        viewModel.tempoDragging(Tempo(100))
        viewModel.tempoDragging(Tempo(90))
        viewModel.tempoCommit(Tempo(92))
        val state = ui()
        assertEquals(Tempo(92), state.tempo)
        assertTrue(engine.calls.contains("setTempo(92, 4/4)"))
        assertTrue(engine.calls.last { it.startsWith("setGrid") }.startsWith("setGrid(bpm=92"), "the click follows the project tempo")
        viewModel.undo()
        assertEquals(Tempo(124), ui().tempo, "the whole drag undoes as one step")
        assertTrue(state.lengthSeconds > ui().lengthSeconds, "at 92 BPM the same beats last longer than at 124")
    }

    @Test
    fun tapTempoAveragesTheTapsAndEndsAfterTheWindow() = test {
        openDemo()
        viewModel.tapTempo(0L)
        assertEquals(TapCaption.Again, ui().tapCaption)
        viewModel.tapTempo(500_000_000L)
        viewModel.tapTempo(1_000_000_000L)
        val tapped = ui()
        assertEquals(TapCaption.Counting(3), tapped.tapCaption)
        assertEquals(Tempo(120), tapped.tempo, "two half-second intervals")
        advanceTimeBy(2_100)
        runCurrent()
        assertEquals(TapCaption.Rest, ui().tapCaption)
        viewModel.undo()
        assertEquals(Tempo(124), ui().tempo, "the run was one undo step")
    }

    @Test
    fun theSignatureIsAnEditAndTheMetronomeSheetWritesTheGlobalPreferences() = test {
        openDemo()
        viewModel.setTimeSignature(TimeSignature.ThreeFour)
        assertEquals(TimeSignature.ThreeFour, ui().timeSignature)
        assertTrue(engine.calls.contains("setTempo(124, 3/4)"))
        val projectBefore = session.state.value.project
        viewModel.openSheet(TimelineSheet.MetronomeSettings)
        viewModel.selectClickSound(ClickSound.BuiltIn(BuiltInClickSound.Cowbell))
        viewModel.selectSubdivision(Subdivision.Two)
        viewModel.selectStyle(MetronomeStyle.Standard)
        viewModel.cycleBeat(1)
        val state = ui()
        val stored = preferences.snapshot.first().settings
        assertEquals(ClickSound.BuiltIn(BuiltInClickSound.Cowbell), stored.sound)
        assertEquals(Subdivision.Two, stored.subdivision)
        assertEquals(stored, state.metronomeSettings, "the sheet shows the stored settings")
        assertEquals("selectSound(Cowbell)", engine.calls.last { it.startsWith("selectSound") }, "the session re-applies the grid and the sound")
        assertEquals(3, stored.pattern.levels.size, "the pattern is laid over the project's 3/4")
        assertEquals(projectBefore, session.state.value.project, "sheet changes are never project edits")
        viewModel.openSheet(null)
        assertNull(ui().sheet)
    }

    // --- User Story 4 (T103) --------------------------------------------------------------------------------------------

    @Test
    fun splitGoesThroughTheSessionOnlyWhenThePlayheadLiesInside() = test {
        openDemo()
        viewModel.selectClip(drumsTrack, drumsClip)
        viewModel.split()
        assertEquals(1, ui().tracks[0].clips.size, "no split on the clip's edge")
        viewModel.seek(Beats(8.0))
        viewModel.split()
        val state = ui()
        assertEquals(2, state.tracks[0].clips.size)
        assertEquals(8.0, state.tracks[0].clips[1].startBeats.value, 1e-3)
        assertEquals(Selection.ClipSelected(drumsTrack, state.tracks[0].clips[1].id), state.selection, "the right half is selected")
        assertTrue(state.canUndo)
        viewModel.undo()
        assertEquals(1, ui().tracks[0].clips.size)
        assertTrue(ui().canRedo)
        viewModel.redo()
        assertEquals(2, ui().tracks[0].clips.size)
    }

    /** Spec FR-032 (D1): the scissors cut at the playhead snapped to the grid, and are unavailable when that point sits on an edge. */
    @Test
    fun splitCutsAtTheSnappedPlayhead() = test {
        openDemo()
        viewModel.setGrid(GridSize.Off)
        viewModel.seek(Beats(8.3))
        viewModel.selectClip(drumsTrack, drumsClip)
        assertTrue(ui().canSplit)
        viewModel.setGrid(GridSize.Bar)
        assertTrue(ui().canSplit, "8.3 snaps to the bar line at 8")
        viewModel.split()
        val state = ui()
        assertEquals(2, state.tracks[0].clips.size)
        assertEquals(8.0, state.tracks[0].clips[1].startBeats.value, 1e-3, "the cut lands on the bar line (to a frame), not at 8.3")
        viewModel.undo()
        viewModel.setGrid(GridSize.Off)
        viewModel.seek(Beats(0.3))
        viewModel.selectClip(drumsTrack, drumsClip)
        assertTrue(ui().canSplit, "0.3 lies inside the clip with the grid off")
        viewModel.setGrid(GridSize.Bar)
        assertFalse(ui().canSplit, "0.3 snaps to the clip's start at 0")
        viewModel.split()
        assertEquals(1, ui().tracks[0].clips.size, "no cut on the clip's edge")
    }

    @Test
    fun aDragBuildsOneMoveOnReleaseWithTheSnappedStartAndTheTargetTrack() = test {
        openDemo()
        // The demo's loops fill every track; free the bass lane so the drop has room.
        viewModel.deleteClip(demo.tracks[1].clips[0].id)
        viewModel.clipDragStart(drumsClip)
        val lifted = ui()
        assertEquals(Selection.ClipSelected(drumsTrack, drumsClip), lifted.selection)
        assertEquals(drumsTrack, lifted.drag?.toTrack)
        viewModel.clipDrag(drumsClip, deltaBeats = 4.3, deltaTracks = 1)
        val hovering = ui().drag!!
        assertEquals(bassTrack, hovering.toTrack)
        assertEquals(Beats(4.25), hovering.startBeats, "snapped to the sixteenth grid while hovering")
        assertEquals(1, ui().tracks[0].clips.size, "no edit before release")
        viewModel.clipDragEnd()
        val dropped = ui()
        assertNull(dropped.drag)
        assertEquals(0, dropped.tracks[0].clips.size)
        assertEquals(Beats(4.25), dropped.tracks[1].clips.first { it.id == drumsClip }.startBeats)
        assertEquals(Selection.ClipSelected(bassTrack, drumsClip), dropped.selection)
        assertTrue(dropped.canUndo)
        viewModel.undo()
        assertEquals(1, ui().tracks[0].clips.size, "one undo step restores the clip")
    }

    @Test
    fun aRefusedDropSnapsBackWithoutAnEditAndSaysWhy() = test {
        val received = collectMessages()
        openDemo()
        val keysTrack = demo.tracks[2].id
        viewModel.clipDragStart(drumsClip)
        viewModel.clipDrag(drumsClip, deltaBeats = 0.0, deltaTracks = 2)
        viewModel.clipDragEnd()
        runCurrent()
        val state = ui()
        assertEquals(1, state.tracks[0].clips.size, "the drums clip stays where it was")
        assertEquals(1, state.tracks[2].clips.size, "the keys loop occupies that span")
        assertFalse(state.canUndo)
        assertEquals(listOf(TimelineMessage.EditRejected(audio.tembra.core.project.EditRejection.SpanOccupied)), received)
        assertEquals(TimelineCopy.spanOccupied, received.single().text)
        assertTrue(keysTrack != drumsTrack)
    }

    @Test
    fun aCancelledOrUnmovedDragChangesNothing() = test {
        openDemo()
        viewModel.clipDragStart(drumsClip)
        viewModel.clipDrag(drumsClip, 2.0, 0)
        viewModel.clipDragCancel()
        assertNull(ui().drag)
        assertEquals(Beats.Zero, ui().tracks[0].clips[0].startBeats)
        viewModel.clipDragStart(drumsClip)
        viewModel.clipDragEnd()
        assertFalse(session.state.value.canUndo, "a release without movement is no edit")
    }

    @Test
    fun deleteClipRemovesItAndClearsItsSelection() = test {
        openDemo()
        viewModel.selectClip(drumsTrack, drumsClip)
        viewModel.deleteClip(drumsClip)
        val state = ui()
        assertEquals(0, state.tracks[0].clips.size)
        assertEquals(Selection.None, state.selection)
        assertTrue(state.canUndo)
        assertFalse(state.canRedo)
    }

    @Test
    fun followTempoIsOneUndoStepAndTheClipsSpanDoesNotChangeWithTheTempo() = test {
        openDemo()
        viewModel.tempoCommit(Tempo(160))
        assertEquals(64.0, ui().tracks[0].clips[0].endBeats.value, 1e-3, "the loop keeps its 64 beats at 160 BPM")
        assertTrue(ui().tracks[0].clips[0].followsTempo)
        viewModel.setFollowsTempo(drumsClip, false)
        val off = ui().tracks[0].clips[0]
        assertFalse(off.followsTempo)
        assertTrue(off.endBeats.value > 82.0, "off, the loop is 30.97 s long again: ${off.endBeats.value}")
        assertEquals(30.97, off.lengthSeconds, 0.01)
        viewModel.undo()
        assertTrue(ui().tracks[0].clips[0].followsTempo)
        viewModel.redo()
        assertFalse(ui().tracks[0].clips[0].followsTempo)
    }

    @Test
    fun theFollowTempoSwitchIsRefusedWhileATakeRuns() = recordingTest {
        openDemo()
        startTake()
        viewModel.setFollowsTempo(drumsClip, false)
        assertTrue(ui().tracks[0].clips[0].followsTempo)
    }

    // --- User Story 3 (T098) --------------------------------------------------------------------------------------------

    @Test
    fun zoomKeepsTheBeatUnderTheCentreAndClampsToTheBounds() = test {
        openDemo()
        val fit = ui().viewport
        viewModel.zoomAround(centreX = 500.0, factor = 2.0)
        val zoomed = ui().viewport
        assertEquals(fit.pixelsPerBeat * 2, zoomed.pixelsPerBeat, 1e-9)
        assertEquals(fit.beatsAt(500.0).value, zoomed.beatsAt(500.0).value, 1e-9, "the beat under the centre stays put")
        viewModel.zoomAround(500.0, 1e6)
        assertEquals(ui().viewport.closestPixelsPerBeat, ui().viewport.pixelsPerBeat, 1e-9, "no closer than one beat per view")
        viewModel.zoomAround(500.0, 1e-6)
        assertEquals(fit.pixelsPerBeat, ui().viewport.pixelsPerBeat, 1e-9, "no wider than the fit")
        viewModel.zoomStep(2)
        assertEquals(fit.pixelsPerBeat * 2, ui().viewport.pixelsPerBeat, 1e-9, "two steps double the zoom")
        viewModel.zoomStep(-2)
        assertEquals(fit.pixelsPerBeat, ui().viewport.pixelsPerBeat, 1e-9)
    }

    @Test
    fun scrollingSuspendsFollowingAndFitRestoresTheStart() = test {
        openDemo()
        viewModel.zoomStep(4)
        viewModel.scrollBy(120.0)
        val scrolled = ui()
        assertFalse(scrolled.following)
        assertTrue(scrolled.viewport.scrollBeats.value > 0.0)
        viewModel.scrollBy(-10_000.0)
        assertEquals(Beats.Zero, ui().viewport.scrollBeats, "never before the start")
        viewModel.scrollBy(120.0)
        viewModel.fitProject()
        val fitted = ui().viewport
        assertEquals(Beats.Zero, fitted.scrollBeats)
        assertEquals(fitted.fitPixelsPerBeat, fitted.pixelsPerBeat, 1e-9)
    }

    /** The overview strip's entry points (spec FR-015): a span fills the lanes from its start, clamped; a scroll stops following. */
    @Test
    fun theOverviewStripScrollsAndZoomsTheSameViewport() = test {
        openDemo()
        val fit = ui().viewport
        // 1000 px at density 2 are 500 dp: beats 8 to 24 across them is 31.25 dp a beat, beat 8 at the left edge.
        viewModel.zoomTo(Beats(8.0), Beats(24.0))
        val zoomed = ui()
        assertEquals(31.25, zoomed.viewport.pixelsPerBeat, 1e-9)
        assertEquals(Beats(8.0), zoomed.viewport.scrollBeats)
        assertEquals(24.0, zoomed.viewport.endBeats.value, 1e-9)
        assertFalse(zoomed.following, "zooming from the strip is a manual view change")
        viewModel.scrollTo(Beats(12.0))
        assertEquals(Beats(12.0), ui().viewport.scrollBeats)
        assertEquals(31.25, ui().viewport.pixelsPerBeat, 1e-9, "a scroll keeps the zoom")
        viewModel.scrollTo(Beats(-3.0))
        assertEquals(Beats.Zero, ui().viewport.scrollBeats, "never before the start")
        viewModel.zoomTo(Beats(4.0), Beats(4.01))
        assertEquals(ui().viewport.closestPixelsPerBeat, ui().viewport.pixelsPerBeat, 1e-9, "no closer than one beat per view")
        assertEquals(Beats(4.0), ui().viewport.scrollBeats, "the span's start stays at the left edge")
        viewModel.zoomTo(Beats.Zero, Beats(10_000.0))
        assertEquals(fit.pixelsPerBeat, ui().viewport.pixelsPerBeat, 1e-9, "no wider than the fit")
        viewModel.zoomTo(Beats(16.0), Beats(16.0))
        assertEquals(fit.pixelsPerBeat, ui().viewport.pixelsPerBeat, 1e-9, "an empty span changes nothing")
        viewModel.zoomTo(Beats(8.0), Beats(24.0))
        advanceTimeBy(600)
        runCurrent()
        assertEquals(31.25, repository.viewState(demo.id).zoom?.pixelsPerBeat, "the strip's zoom is remembered per project")
        viewModel.seek(Beats(4.0))
        assertTrue(ui().following, "a ruler tap follows again")
    }

    @Test
    fun zoomAndGridArePersistedOutsideTheDocumentAndRestoredOnReopen() = test {
        openDemo()
        viewModel.zoomStep(2)
        viewModel.setGrid(GridSize.Bar)
        advanceTimeBy(600)
        runCurrent()
        val stored = repository.viewState(demo.id)
        assertEquals(ui().viewport.pixelsPerBeat, stored.zoom?.pixelsPerBeat)
        assertEquals(GridSize.Bar, stored.grid)
        assertFalse(session.state.value.canUndo, "zoom and grid are not edits")
        assertEquals(demo, repository.saved.getValue(demo.id), "the document is untouched")
        // A fresh ViewModel after a relaunch measures the same lane and lands on the stored zoom.
        val later = TimelineViewModel(session, picker, preferences, timelinePreferences, windowControls, windowCapabilities, racks, PadsViewStore(), automationStore)
        later.screenVisible(true)
        later.viewportMeasured(1000.0, 2.0)
        runCurrent()
        assertEquals(stored.zoom?.pixelsPerBeat, later.uiState.value.viewport.pixelsPerBeat)
        assertEquals(GridSize.Bar, later.uiState.value.grid)
        later.screenVisible(false)
    }

    /** Spec FR-015 (T151): the strip shows by default; hiding it is a device preference, outside every project, kept on open. */
    @Test
    fun hidingTheOverviewStripIsADevicePreferenceRestoredOnStart() = test {
        openDemo()
        assertTrue(ui().overviewStripShown, "the strip shows by default")
        viewModel.setOverviewStripShown(false)
        assertFalse(ui().overviewStripShown)
        assertFalse(timelinePreferences.stored, "the choice is written to the device preferences")
        advanceTimeBy(600)
        runCurrent()
        assertFalse(session.state.value.canUndo, "showing or hiding the strip is not an edit")
        assertEquals(demo, repository.saved.getValue(demo.id), "the document is untouched")
        // Another project keeps the device's choice: it belongs to no project.
        scope.launch { session.open(repository.create("Second").id) }
        advanceTimeBy(200)
        runCurrent()
        assertEquals("Second", ui().projectName)
        assertFalse(ui().overviewStripShown)
        // A fresh ViewModel after a relaunch reads the stored choice once the timeline shows.
        val later = TimelineViewModel(session, picker, preferences, timelinePreferences, windowControls, windowCapabilities, racks, PadsViewStore(), automationStore)
        later.screenVisible(true)
        runCurrent()
        assertFalse(later.uiState.value.overviewStripShown)
        later.setOverviewStripShown(true)
        runCurrent()
        assertTrue(timelinePreferences.stored)
        assertTrue(later.uiState.value.overviewStripShown)
        later.screenVisible(false)
    }

    /** A device that hid the strip before this launch: the stored `false` is what the first shown state carries (T151). */
    @Test
    fun aStoredHiddenStripIsReadWhenTheTimelineShows() = test {
        val hidden = FakeTimelinePreferences(initialShown = false)
        val fresh = TimelineViewModel(session, picker, preferences, hidden, windowControls, windowCapabilities, racks, PadsViewStore(), automationStore)
        fresh.screenVisible(true)
        runCurrent()
        assertFalse(fresh.uiState.value.overviewStripShown, "the stored choice hides the strip")
        assertFalse(hidden.stored, "reading writes nothing")
        fresh.screenVisible(false)
    }

    /** T147: the metronome settings are global, so opening another project keeps the sheet's settings and their updates. */
    @Test
    fun theMetronomeSettingsSurviveOpeningAnotherProject() = test {
        openDemo()
        viewModel.selectClickSound(ClickSound.BuiltIn(BuiltInClickSound.Cowbell))
        viewModel.selectSubdivision(Subdivision.Two)
        runCurrent()
        val stored = preferences.snapshot.first().settings
        assertEquals(stored, ui().metronomeSettings, "project A shows the emitted settings")
        scope.launch { session.open(repository.create("Second").id) }
        advanceTimeBy(200)
        runCurrent()
        assertEquals("Second", ui().projectName)
        assertEquals(stored, ui().metronomeSettings, "project B still carries the settings, no defaults until the next emission")
        // The preferences still drive the sheet after the switch.
        preferences.update { it.copy(settings = it.settings.copy(subdivision = Subdivision.Triplet)) }
        assertEquals(Subdivision.Triplet, ui().metronomeSettings.subdivision)
        assertEquals(ClickSound.BuiltIn(BuiltInClickSound.Cowbell), ui().metronomeSettings.sound)
    }

    // --- User Story 2 (T090) --------------------------------------------------------------------------------------------

    @Test
    fun addTrackAppendsAndSelectsTheNewTrack() = test {
        openDemo()
        viewModel.addAudioTrack()
        val state = ui()
        assertEquals(5, state.tracks.size)
        assertEquals("Track 1", state.tracks.last().name)
        assertEquals(Selection.TrackSelected(state.tracks.last().id), state.selection)
        assertEquals("setArrangement(tracks=5,clips=5)", engine.calls.last())
    }

    @Test
    fun headerTogglesAndTheGainAreSingleEdits() = test {
        openDemo()
        viewModel.selectTrack(drumsTrack)
        assertEquals(Selection.TrackSelected(drumsTrack), ui().selection)
        viewModel.toggleMute(drumsTrack)
        assertTrue(ui().tracks[0].muted)
        assertFalse(ui().tracks[0].audible)
        viewModel.toggleSolo(drumsTrack)
        assertTrue(ui().tracks[0].soloed)
        assertFalse(ui().tracks[1].audible, "solo silences the others")
        viewModel.setGain(drumsTrack, GainDb(-3f))
        assertEquals(GainDb(-3f), ui().tracks[0].gainDb)
        viewModel.undo()
        assertEquals(GainDb.Unity, ui().tracks[0].gainDb, "each change is its own undo step")
    }

    // --- Feature 012: the mixer (contracts/mixer-session.md, mixer-ui.md; T046) ---------------------------------------

    @Test
    fun toggleMixerOpensAtHalfAndMeters() = test {
        openDemo()
        viewModel.lanesMeasured(TimelineLayout.Compact, 600.dp)
        assertFalse(engine.metering)
        assertFalse(ui().mixer.open)
        viewModel.toggleMixer()
        assertTrue(engine.metering, "metering starts with the toggle, synchronously")
        assertEquals("setMetering(true)", engine.calls.last())
        val mixer = ui().mixer
        assertTrue(mixer.open)
        assertEquals(MixerHeight.Half, mixer.height)
        assertEquals(StripForm.Compact, mixer.form)
        assertEquals(MixerAnchors(half = 270.dp, full = 600.dp), mixer.anchors)
        assertEquals(listOf("Drums", "Bass", "Keys", "Pad"), mixer.strips.map { it.name })
        assertEquals(listOf(1, 2, 3, 4), mixer.strips.map { it.number })
        assertEquals(listOf(0, 1, 2, 3), mixer.strips.map { it.index })
        assertEquals(80, mixer.master.percent)
        assertEquals(null, mixer.selectedIndex)
        viewModel.selectTrack(bassTrack)
        assertEquals(1, ui().mixer.selectedIndex)
    }

    @Test
    fun toggleAgainClosesAndStopsMetering() = test {
        openDemo()
        viewModel.toggleMixer()
        viewModel.toggleMixer()
        assertFalse(ui().mixer.open)
        assertFalse(engine.metering)
        assertEquals("setMetering(false)", engine.calls.last())
        assertEquals(PlaybackState.Stopped(Beats.Zero), ui().playback, "opening and closing never touches the transport")
    }

    @Test
    fun xTogglesTheMixer() = test {
        openDemo()
        val platform = ShortcutPlatform(PrimaryModifier.Ctrl, menuServesPrimaryChords = false)
        val x = KeyInput(key = Key.X, codePoint = 'x'.code, ctrl = false, meta = false, shift = false, alt = false, down = true)
        val action = ShortcutCatalogue.match(x, ShortcutScope.Timeline, platform)
        assertEquals(ShortcutAction.TimelineMixer, action)
        val callbacks = TimelineCallbacks.None.copy(onMixerToggle = viewModel::toggleMixer)
        val targets = ShortcutTargets(timeline = TimelineKeyTargets({ viewModel.uiState.value }, { callbacks }))
        assertTrue(ShortcutDispatcher.dispatch(ShortcutAction.TimelineMixer, targets))
        assertTrue(ui().mixer.open)
        ShortcutDispatcher.dispatch(ShortcutAction.TimelineMixer, targets)
        assertFalse(ui().mixer.open)
    }

    @Test
    fun stripsFollowTheTracks() = test {
        openDemo()
        viewModel.toggleMixer()
        viewModel.addAudioTrack()
        assertEquals(5, ui().mixer.strips.size)
        assertEquals(5, ui().mixer.strips.last().number)
        assertEquals("Track 1", ui().mixer.strips.last().name)
        session.edit(RenameTrack(drumsTrack, "Kit"))
        assertEquals("Kit", ui().mixer.strips[0].name)
        viewModel.requestDeleteTrack(drumsTrack)
        viewModel.confirmDeleteTrack()
        assertEquals(listOf("Bass", "Keys", "Pad", "Track 1"), ui().mixer.strips.map { it.name })
        assertEquals(listOf(1, 2, 3, 4), ui().mixer.strips.map { it.number }, "numbers are positions, never skipped")
        viewModel.toggleMute(bassTrack)
        viewModel.toggleSolo(bassTrack)
        assertTrue(ui().mixer.strips[0].muted && ui().mixer.strips[0].soloed)
        assertFalse(ui().mixer.strips[1].audible, "solo silences the others")
    }

    @Test
    fun gestureEndClosesTheGroup() = test {
        openDemo()
        viewModel.setGain(drumsTrack, GainDb(-3f))
        viewModel.setGain(drumsTrack, GainDb(-4f))
        viewModel.gestureSettled()
        viewModel.setGain(drumsTrack, GainDb(-5f))
        viewModel.undo()
        assertEquals(GainDb(-4f), ui().tracks[0].gainDb, "the settled run stays as one step")
        viewModel.undo()
        assertEquals(GainDb.Unity, ui().tracks[0].gainDb)
    }

    @Test
    fun aFaderDragIsOneUndoStep() = test {
        openDemo()
        viewModel.toggleMixer()
        for (db in listOf(-1f, -2f, -3f, -4f)) viewModel.setGain(drumsTrack, GainDb(db))
        viewModel.gestureSettled()
        assertEquals(GainDb(-4f), ui().mixer.strips[0].gainDb)
        assertTrue(engine.calls.contains("setTrack(0,0.631,true)"), "the engine followed the drag: ${engine.calls.filter { it.startsWith("setTrack") }}")
        viewModel.undo()
        assertEquals(GainDb.Unity, ui().mixer.strips[0].gainDb)
        assertFalse(ui().canUndo, "the whole drag was one step")
        for (percent in listOf(70, 60, 50)) viewModel.setMasterVolume(percent)
        viewModel.gestureSettled()
        assertEquals(50, ui().mixer.master.percent)
        viewModel.undo()
        assertEquals(80, ui().mixer.master.percent, "the master drag was one step")
    }

    @Test
    fun theLanesBoxDecidesTheAnchorsAndTheFormAndLandscapeForcesFull() = test {
        openDemo()
        viewModel.toggleMixer()
        viewModel.lanesMeasured(TimelineLayout.Compact, 400.dp)
        assertEquals(MixerAnchors(half = 256.dp, full = 400.dp), ui().mixer.anchors)
        viewModel.setMixerHeight(MixerHeight.Full)
        assertEquals(MixerHeight.Full, ui().mixer.height)
        assertEquals(StripForm.FullNoVu, ui().mixer.form, "a 400 dp sheet drops the VU dial")
        viewModel.lanesMeasured(TimelineLayout.Expanded, 800.dp)
        assertEquals(MixerAnchors(half = 608.dp, full = 800.dp), ui().mixer.anchors)
        assertEquals(StripForm.Full, ui().mixer.form)
        viewModel.setMixerHeight(MixerHeight.Half)
        assertEquals(StripForm.Compact, ui().mixer.form)
        viewModel.lanesMeasured(TimelineLayout.Landscape, 300.dp)
        assertEquals(MixerHeight.Full, ui().mixer.height, "landscape has the one anchor")
        assertEquals(StripForm.FullNoVu, ui().mixer.form)
        assertTrue(ui().mixer.open, "the layout change keeps the sheet open")
        viewModel.lanesMeasured(TimelineLayout.Compact, 600.dp)
        assertEquals(MixerHeight.Half, ui().mixer.height, "the asked height returns with the two anchors")
    }

    // Feature 012, User Story 2 (T060): the armed strip's meter source and the clip latch resets.

    @Test
    fun theArmedStripShowsTheInputMeter() = recordingTest {
        openDemo()
        viewModel.toggleMixer()
        assertEquals(MeterSource.Playback, ui().mixer.strips[0].meterSource)
        viewModel.arm(drumsTrack)
        settle()
        assertEquals(MeterSource.Input, ui().mixer.strips[0].meterSource)
        assertEquals(MeterSource.Playback, ui().mixer.strips[1].meterSource, "only the armed track's strip")
        viewModel.arm(drumsTrack)
        settle()
        assertEquals(MeterSource.Playback, ui().mixer.strips[0].meterSource, "disarmed: back to the playback meter")
    }

    // Feature 012, User Story 4 (T077): one truth for the strips and the headers, the master's group, the selection path.

    @Test
    fun stripAndHeaderStatesNeverDisagree() = test {
        openDemo()
        viewModel.toggleMixer()
        val ids = demo.tracks.map { it.id }
        val random = kotlin.random.Random(12)
        repeat(200) {
            val id = ids[random.nextInt(ids.size)]
            if (random.nextBoolean()) viewModel.toggleMute(id) else viewModel.toggleSolo(id)
            val state = ui()
            for ((track, strip) in state.tracks.zip(state.mixer.strips)) {
                assertEquals(track.id, strip.id)
                assertEquals(track.muted, strip.muted, "mute of ${track.name} after $it toggles")
                assertEquals(track.soloed, strip.soloed, "solo of ${track.name} after $it toggles")
                assertEquals(track.audible, strip.audible, "audibility of ${track.name} after $it toggles")
            }
        }
    }

    /** Spec FR-021a (T101): the handle's button closes the sheet, releases its metering and asks the platform for the window. */
    @Test
    fun openMixerWindowClosesTheSheetAndAsksTheCapabilities() = test {
        val capable = FakeWindowCapabilities(multipleWindows = true)
        val windowed = TimelineViewModel(session, picker, preferences, timelinePreferences, windowControls, capable, racks, PadsViewStore(), automationStore)
        openDemo()
        windowed.screenVisible(true)
        runCurrent()
        assertTrue(windowed.uiState.value.mixer.windowAvailable)
        windowed.toggleMixer()
        runCurrent()
        assertTrue(windowed.uiState.value.mixer.open)
        windowed.openMixerWindow()
        runCurrent()
        assertFalse(windowed.uiState.value.mixer.open, "the sheet closes when the window opens")
        assertEquals(1, capable.opens)
        assertEquals("setMetering(false)", engine.calls.last(), "the sheet's metering count went with it")
        // While the window is open, the Mixer button (and X) bring it to the front instead of opening the sheet.
        capable.mixerWindowOpen.value = true
        windowed.toggleMixer()
        runCurrent()
        assertFalse(windowed.uiState.value.mixer.open)
        assertEquals(2, capable.opens)
        windowed.screenVisible(false)
    }

    /** Spec FR-021a (T101): without the capability the handle offers no window button, and X opens the sheet as before. */
    @Test
    fun windowButtonHiddenWithoutCapabilities() = test {
        openDemo()
        assertFalse(ui().mixer.windowAvailable)
        viewModel.toggleMixer()
        runCurrent()
        assertTrue(ui().mixer.open)
        assertEquals(0, windowCapabilities.opens)
    }

    @Test
    fun masterDragIsOneUndoStep() = test {
        openDemo()
        for (percent in listOf(75, 70, 65, 60)) viewModel.setMasterVolume(percent)
        viewModel.gestureSettled()
        assertEquals(60, ui().mixer.master.percent)
        assertEquals(60, ui().masterVolume, "the speaker popup reads the same value")
        assertEquals("setMaster(0.6)", engine.calls.last())
        viewModel.undo()
        assertEquals(80, ui().mixer.master.percent)
        assertFalse(ui().canUndo, "the whole drag was one step")
    }

    @Test
    fun selectingAStripSelectsTheTrackForTheHeadersAndTheStrips() = test {
        openDemo()
        viewModel.toggleMixer()
        viewModel.selectTrack(bassTrack)
        assertEquals(Selection.TrackSelected(bassTrack), ui().selection)
        assertEquals(1, ui().mixer.selectedIndex, "the strip of the selected track")
        viewModel.clearSelection()
        assertEquals(null, ui().mixer.selectedIndex)
    }

    @Test
    fun openingTheMixerCarriesTheSelectedStrip() = test {
        openDemo()
        viewModel.selectTrack(demo.tracks[3].id)
        viewModel.toggleMixer()
        assertEquals(3, ui().mixer.selectedIndex, "the row scrolls this strip into view when the sheet opens")
    }

    // Feature 012, User Story 3 (T069): the pan edit and its undo group.

    @Test
    fun setPanEditsTheTrack() = test {
        openDemo()
        viewModel.setPan(drumsTrack, Pan(-35))
        assertEquals(Pan(-35), ui().tracks[0].pan)
        assertEquals(Pan(-35), ui().mixer.strips[0].pan)
        assertEquals("setPan(0,-0.35)", engine.calls.last())
        assertTrue(ui().canUndo)
    }

    @Test
    fun aKnobTurnIsOneUndoStep() = test {
        openDemo()
        for (percent in listOf(-10, -20, -30)) viewModel.setPan(drumsTrack, Pan(percent))
        viewModel.gestureSettled()
        assertEquals(Pan(-30), ui().tracks[0].pan)
        viewModel.setPan(drumsTrack, Pan(40))
        viewModel.undo()
        assertEquals(Pan(-30), ui().tracks[0].pan, "the settled turn stays as one step")
        viewModel.undo()
        assertEquals(Pan.Centre, ui().tracks[0].pan)
        assertFalse(ui().canUndo, "the first turn was one step")
    }

    @Test
    fun resetTrackClipReachesTheEngineByIndex() = test {
        openDemo()
        viewModel.resetTrackClip(bassTrack)
        assertEquals("resetMixClip(1)", engine.calls.last())
    }

    @Test
    fun resetMasterClipUsesTheMasterIndex() = test {
        openDemo()
        viewModel.resetMasterClip()
        assertEquals("resetMixClip(64)", engine.calls.last())
    }

    @Test
    fun theOpenMixerSurvivesAProjectSwitchAndKeepsOneMeteringHolder() = test {
        openDemo()
        viewModel.toggleMixer()
        scope.launch { session.open(repository.create("Second").id) }
        advanceTimeBy(200)
        runCurrent()
        assertEquals("Second", ui().projectName)
        assertTrue(ui().mixer.open, "the sheet stays open across the switch")
        assertEquals(ui().tracks.size, ui().mixer.strips.size)
        assertTrue(engine.metering)
        viewModel.toggleMixer()
        assertFalse(engine.metering, "one holder, released once")
    }

    @Test
    fun theTrackMenuMovesAndDeletesWithConfirmation() = test {
        openDemo()
        viewModel.moveTrack(drumsTrack, 1)
        assertEquals(drumsTrack, ui().tracks[1].id)
        viewModel.moveTrack(drumsTrack, -1)
        assertEquals(drumsTrack, ui().tracks[0].id)
        viewModel.requestDeleteTrack(drumsTrack)
        assertEquals(drumsTrack, ui().confirmDelete)
        assertEquals(4, ui().tracks.size)
        viewModel.dismissDeleteTrack()
        assertNull(ui().confirmDelete)
        viewModel.requestDeleteTrack(drumsTrack)
        viewModel.confirmDeleteTrack()
        val state = ui()
        assertNull(state.confirmDelete)
        assertEquals(3, state.tracks.size)
        assertTrue(state.tracks.none { it.id == drumsTrack })
    }

    @Test
    fun addAudioOnATrackPicksOneFileAndImportsOntoIt() = test {
        openDemo()
        val id = AudioAssetId("ee".repeat(32))
        val asset = AudioAsset("lead.wav", AudioFormat.Wav, channels = 2, sampleRate = 48_000, frames = 48_000, byteSize = 192_044)
        repository.importResults += ImportResult.Accepted(id, asset, ClipTemplate.forAsset(id, asset), true, "/fake/audio/lead.wav", "/fake/cache/lead.peaks")
        picker.next = FakeAudioFilePicker.picked("lead.wav")
        viewModel.seek(Beats(64.0))
        viewModel.addAudio(drumsTrack)
        val state = ui()
        assertEquals(listOf("pickOne"), picker.calls)
        assertTrue(repository.calls.any { it == "importAudio(${demo.id.value}, lead.wav)" })
        assertEquals(2, state.tracks[0].clips.size)
        assertEquals(64.0, state.tracks[0].clips.last().startBeats.value, 1e-3, "the clip lands at the playhead, after the loop that ends there")
    }

    @Test
    fun addAudioAsNewTrackPicksManyAndAppendsOneTrackPerFile() = test {
        openDemo()
        repository.importResults += accepted("a.wav", "aa")
        repository.importResults += accepted("b.wav", "bb")
        picker.next = FakeAudioFilePicker.picked("a.wav" to ByteArray(0), "b.wav" to ByteArray(0))
        viewModel.addAudioAsNewTrack()
        val state = ui()
        assertEquals(listOf("pickMany"), picker.calls)
        assertEquals(listOf("Drums", "Bass", "Keys", "Pad", "a", "b"), state.tracks.map { it.name })
    }

    @Test
    fun addAudioWithoutASelectionBehavesAsNewTrack() = test {
        openDemo()
        repository.importResults += accepted("c.wav", "cc")
        picker.next = FakeAudioFilePicker.picked("c.wav")
        viewModel.addAudio(null)
        assertEquals(5, ui().tracks.size)
        assertEquals(listOf("pickMany"), picker.calls)
        viewModel.selectTrack(bassTrack)
        repository.importResults += accepted("d.wav", "dd")
        picker.next = FakeAudioFilePicker.picked("d.wav")
        viewModel.addAudio(null)
        assertEquals(2, ui().tracks[1].clips.size, "with a selection the file lands on the selected track")
        assertEquals(listOf("pickMany", "pickOne"), picker.calls)
    }

    @Test
    fun refusedImportsSurfaceAsOneMessage() = test {
        val received = collectMessages()
        openDemo()
        repository.importResults += ImportResult.Refused("x.ogg", ImportRefusal.UnsupportedFormat)
        repository.importResults += ImportResult.Refused("y.wav", ImportRefusal.TooManyChannels)
        picker.next = FakeAudioFilePicker.picked("x.ogg" to ByteArray(0), "y.wav" to ByteArray(0))
        viewModel.addAudioAsNewTrack()
        runCurrent()
        val message = assertIs<TimelineMessage.ImportRefused>(received.single())
        assertEquals(listOf("x.ogg", "y.wav"), message.refusals.map { it.first })
        assertEquals("2 files could not be added: x.ogg (not a WAV, FLAC or MP3 file), y.wav (more than two channels)", message.text)
    }

    // --- Recording (feature 010, User Story 1; T047) ------------------------------------------------------------------

    @Test
    fun armForwardsToTheSessionAndLightsTheTrackAndArmingAgainDisarms() = recordingTest {
        openDemo()
        viewModel.arm(drumsTrack)
        settle()
        assertTrue(ui().tracks[0].armed)
        assertEquals(drumsTrack, ui().armedTrack)
        assertTrue(engine.armed)
        assertTrue(ui().tracks[0].description.endsWith("armed"))
        viewModel.arm(drumsTrack)
        settle()
        assertFalse(ui().tracks[0].armed)
        assertNull(ui().armedTrack)
        assertFalse(engine.armed)
    }

    @Test
    fun recordWithNothingArmedArmsTheSelectedTrackAndStartsTheCountIn() = recordingTest {
        openDemo()
        viewModel.selectTrack(bassTrack)
        viewModel.record()
        settle()
        val state = ui()
        assertTrue(state.tracks[1].armed)
        assertEquals(RecordButtonState.CountIn, state.recordPhase)
        assertTrue(state.takeRunning)
        assertEquals(4, engine.lastRecordConfig?.countInBeats)
        assertEquals(1, engine.lastRecordConfig?.trackIndex)
    }

    @Test
    fun recordInAnEmptyProjectAddsTrack1SelectsAndArmsIt() = recordingTest {
        openDemo()
        for (track in ui().tracks) {
            viewModel.requestDeleteTrack(track.id)
            viewModel.confirmDeleteTrack()
        }
        assertTrue(ui().isEmpty)
        viewModel.record()
        settle()
        val state = ui()
        assertEquals(1, state.tracks.size)
        assertEquals("Track 1", state.tracks[0].name)
        assertEquals(Selection.TrackSelected(state.tracks[0].id), state.selection)
        assertTrue(state.tracks[0].armed)
        assertTrue(state.takeRunning)
    }

    @Test
    fun recordWhileRecordingEndsTheTakeAndTheClipJoinsTheTrack() = recordingTest {
        openDemo()
        startTake(CountIn.OFF)
        assertEquals(RecordButtonState.Recording, ui().recordPhase)
        assertTrue(ui().isPlaying)
        viewModel.record()
        settle()
        assertTrue("recordStop" in engine.calls)
        assertFalse(engine.takeRunning)
        val state = ui()
        assertFalse(state.takeRunning)
        assertEquals(RecordButtonState.Idle, state.recordPhase)
        assertTrue(state.tracks[0].armed)
        assertTrue(state.tracks[0].clips.any { it.name == "Take 1" })
        assertTrue(state.isPlaying)
    }

    @Test
    fun pauseWhileRecordingEndsTheTakeAndPauses() = recordingTest {
        openDemo()
        startTake(CountIn.OFF)
        viewModel.playPause()
        settle()
        assertTrue("recordStop" in engine.calls)
        assertFalse(engine.takeRunning)
        assertFalse(ui().isPlaying)
        assertFalse(ui().takeRunning)
    }

    @Test
    fun playOrRecordDuringTheCountInCancelsIt() = recordingTest {
        openDemo()
        viewModel.arm(drumsTrack)
        settle()
        viewModel.record()
        settle()
        assertEquals(RecordButtonState.CountIn, ui().recordPhase)
        viewModel.playPause()
        settle()
        assertTrue("recordCancel" in engine.calls)
        assertFalse(ui().takeRunning)
        assertFalse(ui().isPlaying)
        assertTrue(ui().tracks[0].armed)
        assertTrue(ui().tracks[0].clips.none { it.name.startsWith("Take") })
    }

    @Test
    fun theAvailabilityMapFlipsWhileATakeRunsAndTheSeekingIntentsAreRefused() = recordingTest {
        openDemo()
        startTake()
        val recording = ui()
        assertFalse(recording.canAddTrack)
        assertFalse(recording.canImport)
        assertFalse(recording.canEditTempo)
        assertFalse(recording.canEditSignature)
        assertFalse(recording.canEditCountIn)
        assertFalse(recording.canArm)
        assertFalse(recording.canMoveOrDeleteTrack)
        assertFalse(recording.canUndo)
        assertFalse(recording.canRedo)
        assertFalse(recording.transport.seekEnabled)
        val calls = engine.calls.size
        val tracks = recording.tracks.size
        viewModel.skipToStart()
        viewModel.stepBar(1)
        viewModel.seek(Beats(8.0))
        viewModel.scrubStart()
        viewModel.scrub(Beats(8.0))
        viewModel.scrubEnd(Beats(8.0))
        viewModel.addAudioTrack()
        viewModel.arm(bassTrack)
        viewModel.moveTrack(drumsTrack, 1)
        viewModel.requestDeleteTrack(bassTrack)
        viewModel.setTimeSignature(TimeSignature.ThreeFour)
        viewModel.setCountIn(CountIn.OFF)
        runCurrent()
        assertEquals(calls, engine.calls.size)
        val after = ui()
        assertEquals(tracks, after.tracks.size)
        assertTrue(after.tracks[0].armed)
        assertNull(after.confirmDelete)
        assertEquals(TimeSignature.FourFour, after.timeSignature)
        assertEquals(CountIn.ONE_BAR, after.countIn)
        viewModel.record()
        settle()
        val idle = ui()
        assertTrue(idle.canAddTrack)
        assertTrue(idle.canArm)
        assertTrue(idle.transport.seekEnabled)
    }

    @Test
    fun theReadoutLengthGrowsWithTheLiveTake() = recordingTest {
        openDemo()
        val projectLength = ui().lengthSeconds
        startTake(CountIn.OFF)
        engine.nextCapture.framesCaptured = 48_000L * 40
        advanceTimeBy(101)
        runCurrent()
        val state = ui()
        assertEquals(48_000L * 40, state.liveTake?.framesCaptured)
        assertEquals(40.0, state.lengthSeconds, 1e-6)
        assertTrue(state.lengthSeconds > projectLength)
        assertEquals(40.0, state.transport.lengthSeconds, 1e-6)
        assertTrue(state.lengthBeats > Beats(64.0))
    }

    @Test
    fun recordButtonStateFollowsTheBarWidthAndThePhase() = recordingTest {
        openDemo()
        viewModel.arm(drumsTrack)
        settle()
        viewModel.barWidthMeasured(360.dp)
        var state = ui()
        assertEquals(RecordButtonState.Hidden, state.recordButton)
        assertEquals(RecordButtonState.Hidden, state.transport.record)
        assertTrue(state.tracks[0].recordHere)
        assertFalse(state.tracks[1].recordHere)
        viewModel.barWidthMeasured(432.dp)
        state = ui()
        assertEquals(RecordButtonState.Idle, state.recordButton)
        assertFalse(state.tracks[0].recordHere)
        viewModel.record()
        settle()
        engine.nextTransport.countInBeatsLeft = 3
        advanceTimeBy(101)
        runCurrent()
        state = ui()
        assertEquals(RecordButtonState.CountIn, state.recordButton)
        assertEquals(3, state.countInBeatsLeft)
        assertEquals(3, state.transport.countInBeatsLeft)
        engine.endPreRoll()
        advanceTimeBy(101)
        runCurrent()
        assertEquals(RecordButtonState.Recording, ui().recordButton)
        assertEquals(-1, ui().countInBeatsLeft)
    }

    /** The count-in is a project setting, not an undo step (spec FR-015; T062): the history flags do not move. */
    @Test
    fun setCountInIsAProjectSettingOutsideTheHistory() = recordingTest {
        openDemo()
        assertEquals(CountIn.ONE_BAR, ui().countIn)
        val canUndo = ui().canUndo
        viewModel.setCountIn(CountIn.TWO_BARS)
        assertEquals(CountIn.TWO_BARS, ui().countIn)
        assertEquals(canUndo, ui().canUndo)
        assertEquals(CountIn.TWO_BARS, session.state.value.project?.countIn)
        // Two bars of 4/4: the controller receives eight beats.
        viewModel.arm(drumsTrack)
        settle()
        viewModel.record()
        settle()
        assertEquals(8, engine.lastRecordConfig?.countInBeats)
    }

    /** Monitoring (spec FR-016, FR-017; T067): on the speaker the toggle only explains; with headphones it flips the remembered preference and the engine. */
    @Test
    fun toggleMonitorOnTheSpeakerExplainsAndWithHeadphonesFlipsThePreferenceAndTheEngine() = recordingTest {
        openDemo()
        val messages = collectMessages()
        viewModel.arm(drumsTrack)
        settle()
        assertEquals(MonitorState.Off, ui().monitor)
        viewModel.toggleMonitor()
        settle()
        assertEquals(listOf<TimelineMessage>(TimelineMessage.MonitorNeedsHeadphones), messages)
        assertEquals(MonitorState.Off, ui().monitor)
        assertTrue(engine.calls.none { it.startsWith("setMonitor(true") })
        routes.plugHeadphones()
        settle()
        viewModel.toggleMonitor()
        settle()
        assertEquals(MonitorState.On, ui().monitor)
        assertEquals(true, recordingPreferences.storedMonitorInput)
        assertTrue(engine.calls.any { it.startsWith("setMonitor(true") })
        viewModel.toggleMonitor()
        settle()
        assertEquals(MonitorState.Off, ui().monitor)
        assertEquals(false, recordingPreferences.storedMonitorInput)
    }

    @Test
    fun resetClipReachesTheEngine() = recordingTest {
        openDemo()
        viewModel.arm(drumsTrack)
        settle()
        viewModel.resetClip()
        assertEquals("resetClip", engine.calls.last())
    }

    @Test
    fun aDropOfOneFileOnALaneJoinsThatTrackAndNamesWhatItLeftOut() = test {
        // Feature 011 (spec FR-026): the planned target goes to the session; skipped items share the refusal message.
        val received = collectMessages()
        openDemo()
        val before = ui().tracks.first { it.id == drumsTrack }.clips.size
        repository.importResults += accepted("kick.wav", "ee")
        val file = PickedFile("kick.wav") { Buffer() }
        viewModel.drop(DropOutcome(DropPlan.AddToTrack(drumsTrack, Beats(64.0), file), listOf(SkippedItem("notes.txt", SkipReason.NotAudio))))
        runCurrent()
        assertEquals(before + 1, ui().tracks.first { it.id == drumsTrack }.clips.size)
        val message = assertIs<TimelineMessage.ImportRefused>(received.single())
        assertEquals(listOf("notes.txt" to "not an audio file"), message.refusals)
    }

    @Test
    fun aDropOfSeveralFilesMakesNewTracks() = test {
        openDemo()
        repository.importResults += accepted("a.wav", "a1")
        repository.importResults += accepted("b.wav", "b1")
        val files = listOf(PickedFile("a.wav") { Buffer() }, PickedFile("b.wav") { Buffer() })
        viewModel.drop(DropOutcome(DropPlan.NewTracks(files, Beats(8.0)), emptyList()))
        runCurrent()
        assertEquals(6, ui().tracks.size)
    }

    @Test
    fun aDropWithNoAudioSaysSo() = test {
        val received = collectMessages()
        openDemo()
        viewModel.drop(DropOutcome(DropPlan.Nothing, listOf(SkippedItem("notes.txt", SkipReason.NotAudio))))
        runCurrent()
        assertEquals("No audio files were found: notes.txt (not an audio file)", received.single().text)
    }

    private fun accepted(fileName: String, hex: String): ImportResult.Accepted {
        val id = AudioAssetId(hex.repeat(32))
        val asset = AudioAsset(fileName, AudioFormat.Wav, channels = 1, sampleRate = 48_000, frames = 48_000, byteSize = 96_044)
        return ImportResult.Accepted(id, asset, ClipTemplate.forAsset(id, asset), true, "/fake/audio/$fileName", "/fake/cache/$fileName.peaks")
    }

    @Test
    fun aFailedStartIsAMessage() = test {
        val received = collectMessages()
        openDemo()
        engine.failNextPlay = PlayResult.Failed(-1)
        viewModel.playPause()
        runCurrent()
        assertEquals(listOf(TimelineMessage.StartFailed), received)
        assertEquals(TimelineCopy.couldNotStart, received.single().text)
    }

    @Test
    fun leavingTheScreenKeepsPlaybackAndStopsThePoll() = test {
        openDemo()
        viewModel.playPause()
        runCurrent()
        viewModel.screenVisible(false)
        advanceTimeBy(500)
        runCurrent()
        assertEquals(PlaybackState.Playing, ui().playback)
        assertTrue(engine.calls.none { it == "pause" })
    }

    // --- Feature 013: the doors to a track's settings and its rack (contracts/effects-session.md "State holders"; T082, T120) ---

    private fun TestScope.collectRequests(): List<NestedScreenRequest> {
        val received = mutableListOf<NestedScreenRequest>()
        backgroundScope.launch { viewModel.nestedRequests.collect { received += it } }
        return received
    }

    /** Spec FR-057, FR-058: under 840 dp "Effects" selects the track and asks the shell for its settings at the section. */
    @Test
    fun openTrackEffectsUnder840SelectsTheTrackAndAsksTheShellForTheSection() = test {
        val asked = collectRequests()
        openDemo()
        viewModel.lanesMeasured(TimelineLayout.Compact, 400.dp)
        viewModel.openTrackEffects(bassTrack)
        val state = ui()
        assertEquals(Selection.TrackSelected(bassTrack), state.selection)
        assertEquals(listOf<NestedScreenRequest>(NestedScreenRequest.TrackSettings(bassTrack, SettingsSection.Effects)), asked)
        assertNull(state.expandedTrack, "nothing opens inline under 840 dp")
        assertEquals(0, state.expandedSection)
    }

    /** Spec FR-057, FR-058: from 840 dp "Effects" selects the track, expands it inline and asks for the section, anew each time. */
    @Test
    fun openTrackEffectsFrom840ExpandsTheTrackAndBumpsTheSection() = test {
        val asked = collectRequests()
        openDemo()
        viewModel.lanesMeasured(TimelineLayout.Expanded, 600.dp)
        viewModel.openTrackEffects(bassTrack)
        val first = ui()
        assertEquals(Selection.TrackSelected(bassTrack), first.selection)
        assertEquals(bassTrack, first.expandedTrack)
        assertNotEquals(0, first.expandedSection, "the section is asked into view")
        viewModel.openTrackEffects(bassTrack)
        val second = ui().expandedSection
        assertNotEquals(first.expandedSection, second, "each request is a new one")
        viewModel.openTrackEffects(drumsTrack)
        assertEquals(drumsTrack, ui().expandedTrack)
        assertTrue(ui().expandedSection !in setOf(0, first.expandedSection, second), "no earlier request had this value")
        assertTrue(asked.isEmpty(), "the shell is not asked from 840 dp: $asked")
    }

    /** Spec FR-058: the chevron and "Track settings" open the settings at their top, so they ask for no section. */
    @Test
    fun theOtherDoorsAskForNoSection() = test {
        openDemo()
        viewModel.lanesMeasured(TimelineLayout.Expanded, 600.dp)
        viewModel.openTrackEffects(bassTrack)
        viewModel.expandTrack(drumsTrack)
        assertEquals(0, ui().expandedSection, "the chevron opens at the top")
        viewModel.openTrackEffects(bassTrack)
        viewModel.openTrackSettings(drumsTrack)
        assertEquals(drumsTrack, ui().expandedTrack)
        assertEquals(0, ui().expandedSection, "\"Track settings\" opens at the top")
    }

    /** Spec FR-058 with FR-007: under 840 dp "Track settings" asks the shell for the settings at their top, wherever that rack's screen was left. */
    @Test
    fun openTrackSettingsUnder840AsksTheShellForTheTopAndForgetsTheRacksScroll() = test {
        val asked = collectRequests()
        openDemo()
        viewModel.lanesMeasured(TimelineLayout.Compact, 400.dp)
        val rack = RackTarget.Track(bassTrack)
        racks.state(demo.id, rack)
        racks.update(rack) { it.copy(scroll = 240) }
        viewModel.openTrackSettings(bassTrack)
        runCurrent()
        assertEquals(listOf<NestedScreenRequest>(NestedScreenRequest.TrackSettings(bassTrack, SettingsSection.Top)), asked)
        assertEquals(0, racks.state(demo.id, rack).scroll, "the door opens at the top")
        assertNull(ui().expandedTrack)
    }

    /** Spec FR-058: the inline form and the mixer sheet share the lanes' area, so the form's door closes the sheet and its meters. */
    @Test
    fun openTrackEffectsInlineClosesAnOpenMixerSheetAndReleasesItsMetering() = test {
        openDemo()
        viewModel.lanesMeasured(TimelineLayout.Expanded, 600.dp)
        viewModel.toggleMixer()
        assertTrue(engine.metering)
        viewModel.openTrackEffects(bassTrack)
        assertFalse(ui().mixer.open, "the sheet closes")
        assertFalse(engine.metering, "its metering is released")
        assertEquals(bassTrack, ui().expandedTrack)
    }

    /** Under 840 dp the settings are a screen of their own: the sheet stays as it was, to be found again on Back (spec FR-060). */
    @Test
    fun openTrackEffectsUnder840LeavesTheMixerSheetOpen() = test {
        openDemo()
        viewModel.lanesMeasured(TimelineLayout.Compact, 400.dp)
        viewModel.toggleMixer()
        viewModel.openTrackEffects(bassTrack)
        assertTrue(ui().mixer.open)
        assertTrue(engine.metering)
    }

    /** Spec FR-057 (T121): a track and its strip carry the number of effects in the rack, which the menu's entry reads. */
    @Test
    fun aTrackAndItsStripCarryTheRacksCount() = test {
        openDemo()
        assertEquals(listOf(0, 0, 0, 0), ui().tracks.map { it.effectCount })
        session.edit(AddEffect(RackTarget.Track(bassTrack), EffectType.Reverb))
        session.edit(AddEffect(RackTarget.Track(bassTrack), EffectType.Delay))
        val state = ui()
        assertEquals(listOf(0, 2, 0, 0), state.tracks.map { it.effectCount })
        assertEquals(listOf(0, 2, 0, 0), state.mixer.strips.map { it.effectCount })
    }

    /** Spec FR-059 (T106, T111): the master strip carries how many effects the master's rack holds and whether any of them sounds. */
    @Test
    fun theMasterStripCarriesTheMastersRackCounts() = test {
        openDemo()
        assertEquals(0, ui().mixer.master.effects)
        assertFalse(ui().mixer.master.effectsSounding)
        val compressor = AddEffect(RackTarget.Master, EffectType.Compressor)
        session.edit(compressor)
        session.edit(AddEffect(RackTarget.Master, EffectType.ParametricEq))
        assertEquals(2, ui().mixer.master.effects)
        assertTrue(ui().mixer.master.effectsSounding)
        session.edit(SetRackOn(RackTarget.Master, false))
        assertEquals(2, ui().mixer.master.effects, "the count stays while the rack is off")
        assertFalse(ui().mixer.master.effectsSounding, "nothing sounds while the rack is off")
        session.edit(SetRackOn(RackTarget.Master, true))
        session.edit(SetEffectOn(RackTarget.Master, compressor.id, false))
        assertTrue(ui().mixer.master.effectsSounding, "the equaliser still sounds")
        assertEquals(80, ui().mixer.master.percent, "the volume is the strip's as before")
    }

    /** Spec FR-004, FR-059, FR-060 (T111): "FX" asks the shell for the master effects screen and leaves the mixer sheet as it is. */
    @Test
    fun openMasterEffectsAsksTheShellAndLeavesTheMixerOpen() = test {
        val asked = collectRequests()
        openDemo()
        viewModel.toggleMixer()
        viewModel.openMasterEffects()
        runCurrent()
        assertEquals(listOf<NestedScreenRequest>(NestedScreenRequest.MasterEffects), asked)
        assertTrue(ui().mixer.open, "Back finds the mixer open as it was")
        assertTrue(engine.metering)
    }

    /**
     * Spec FR-015 (T120, T124): undoing an effect's setting on the Timeline while that track's settings are closed says
     * what changed, and so does redoing it; while the track's inline settings show the rack, nothing needs saying.
     */
    @Test
    fun undoingAnEffectsStepThatIsNotOnShowNamesIt() = test {
        val received = collectMessages()
        openDemo()
        viewModel.lanesMeasured(TimelineLayout.Expanded, 600.dp)
        val rack = RackTarget.Track(bassTrack)
        val distortion = AddEffect(rack, EffectType.Distortion)
        session.edit(distortion)
        session.edit(AdjustEffect(rack, distortion.id, DistortionSettings(drive = 0.8f)))
        session.closeEditGroup()
        viewModel.undo()
        runCurrent()
        assertEquals(listOf("Undone: Drive, Bass"), received.map { it.text })
        assertNull(received.single().action, "an undone step offers no action")
        viewModel.redo()
        runCurrent()
        assertEquals(listOf("Undone: Drive, Bass", "Redone: Drive, Bass"), received.map { it.text })
        // With the rack on show in the inline settings the card itself shows the step.
        viewModel.openTrackEffects(bassTrack)
        viewModel.undo()
        viewModel.redo()
        runCurrent()
        assertEquals(2, received.size, "a step of the rack on show was named: ${received.map { it.text }}")
        // Another track's rack, and the master's, are not on show.
        val compressor = AddEffect(RackTarget.Master, EffectType.Compressor)
        session.edit(compressor)
        viewModel.undo()
        runCurrent()
        assertEquals("Undone: Compressor, Master", received.last().text)
    }

    /** A step of the Timeline's own is on show there: undoing it says nothing, as before feature 013. */
    @Test
    fun undoingAStepOfTheTimelinesOwnSaysNothing() = test {
        val received = collectMessages()
        openDemo()
        viewModel.toggleMute(drumsTrack)
        viewModel.undo()
        viewModel.redo()
        runCurrent()
        assertEquals(emptyList(), received.map { it.text })
    }

    /**
     * Spec FR-056 (T150): the overload notice is the Timeline's to show as well, once per project: shown here, the
     * session's flag goes down and no other screen shows it again.
     */
    @Test
    fun theOverloadNoticeIsShownByTheTimelineOnce() = test {
        val received = collectMessages()
        openDemo()
        session.edit(AddEffect(RackTarget.Track(bassTrack), EffectType.Reverb))
        fun health(underRuns: Int) = AudioHealth(callbacks = 1, lastMicros = 0, maxMicros = 0, overBudget = 0, xruns = underRuns, realtime = true)
        session.audioHealthRead(health(0))
        session.audioHealthRead(health(3))
        runCurrent()
        val notice = received.single()
        assertEquals("This device can't keep up with all the effects. Turn some off to stop the crackling.", notice.text)
        assertNull(notice.action)
        assertTrue(session.state.value.effectsOverloaded, "the notice waits until a screen has shown it")
        viewModel.messageShown(notice)
        runCurrent()
        assertFalse(session.state.value.effectsOverloaded)
        session.audioHealthRead(health(9))
        runCurrent()
        assertEquals(1, received.size, "the notice came a second time for the same project")
    }

    /** Research R22 (T117): a message of the inline row's rack is shown by the Timeline's own host, a removal with its Undo. */
    @Test
    fun aMessageOfTheInlineRowsRackIsTheTimelines() = test {
        val received = collectMessages()
        openDemo()
        var undone = 0
        val offer: suspend () -> Unit = {}
        viewModel.rackMessage(RackMessage.Removed("Distortion", passed = offer) { undone++ })
        runCurrent()
        val message = received.single()
        assertEquals("Distortion removed", message.text)
        assertEquals("Undo", message.action)
        assertSame(offer, message.passed, "the removal's offer, which ends when another step is the latest, travels with it (spec FR-012)")
        viewModel.messageAction(message)
        assertEquals(1, undone)
        // No other message has an offer that can pass.
        assertNull(TimelineMessage.Rack(RackMessage.Overloaded, "").passed)
        assertNull(TimelineMessage.MicrophoneDenied(openSettings = true).passed)
    }

    // --- Feature 015: a track's count of curves and the one lane of a small window (T078; spec FR-005, FR-007) -------------

    /**
     * Spec FR-007: a track counts the curves of its volume, its pan and its effects' settings, which is what the menu's
     * "Automation · N" and the dot on the "…" button read. An object kept for a setting this version does not know
     * (data-model.md §1.2) is no curve, and an effect that leaves the rack takes its curves along. The count of a mix
     * with curves, one of them switched off, is `TimelineViewModelAutomationTest`'s.
     */
    @Test
    fun aTrackCountsItsCurvesAndNotTheObjectsKeptBesideThem() = test {
        val unknown = persistentListOf(JsonObject(mapOf("setting" to JsonPrimitive("width"))))
        val held = demo.copy(tracks = demo.tracks.replacingAt(1, demo.tracks[1].copy(automation = TrackAutomation(kept = unknown))))
        scope.launch { repository.save(held) }
        runCurrent()
        openDemo()
        assertEquals(TrackAutomation(kept = unknown), session.state.value.project?.tracks?.get(1)?.automation, "the fixture: the bass holds a kept object")
        assertEquals(listOf(0, 0, 0, 0), ui().tracks.map { it.automationCount }, "a kept object is no curve")

        val drums = RackTarget.Track(drumsTrack)
        val distortion = AddEffect(drums, EffectType.Distortion)
        session.edit(distortion)
        session.edit(AddAutomationPoint(AutomationTarget.TrackVolume(drumsTrack), Beats(0.0)))
        session.edit(AddAutomationPoint(AutomationTarget.TrackPan(drumsTrack), Beats(4.0)))
        session.edit(AddAutomationPoint(AutomationTarget.EffectKnob(drums, distortion.id, SettingKey.of(DistortionSettings.Tone)), Beats(2.0)))
        session.edit(AddAutomationPoint(AutomationTarget.TrackVolume(bassTrack), Beats(0.0)))
        assertEquals(listOf(3, 1, 0, 0), ui().tracks.map { it.automationCount }, "the drums' volume, pan and knob; the bass's volume beside its kept object")

        // A second point of a curve is no second curve.
        session.edit(AddAutomationPoint(AutomationTarget.TrackVolume(drumsTrack), Beats(8.0)))
        assertEquals(3, ui().tracks[0].automationCount)

        session.edit(RemoveEffect(drums, distortion.id))
        assertEquals(listOf(2, 1, 0, 0), ui().tracks.map { it.automationCount }, "the effect left with its curve")
        viewModel.undo()
        assertEquals(listOf(3, 1, 0, 0), ui().tracks.map { it.automationCount }, "and came back with it")
    }

    /** Which tracks have their lane open, in the tracks' order. */
    private fun TestScope.lanesOpen(): List<Boolean> = ui().tracks.map { it.lane != null }

    /** Spec FR-005: the window's layout reaches the automation store with the lanes box, so a small window has one lane open at a time. */
    @Test
    fun aSmallWindowHasOneLaneOpenAtATimeAndALargerOneAnyNumber() = test {
        openDemo()
        val drums = RackTarget.Track(drumsTrack)
        val bass = RackTarget.Track(bassTrack)

        for (small in listOf(TimelineLayout.Compact, TimelineLayout.Landscape)) {
            viewModel.lanesMeasured(small, 300.dp)
            viewModel.automation.onOpenLane(drums)
            viewModel.automation.onOpenLane(bass)
            assertEquals(listOf(false, true, false, false), lanesOpen(), "$small: the second lane closed the first")
            viewModel.automation.onOpenLane(drums)
            assertEquals(listOf(true, false, false, false), lanesOpen(), "$small: and the first, opened again, closed the second")
            viewModel.automation.onCloseLane(drums)
            assertEquals(listOf(false, false, false, false), lanesOpen())
        }

        for (large in listOf(TimelineLayout.Medium, TimelineLayout.Expanded)) {
            viewModel.lanesMeasured(large, 800.dp)
            viewModel.automation.onOpenLane(drums)
            viewModel.automation.onOpenLane(bass)
            assertEquals(listOf(true, true, false, false), lanesOpen(), "$large: both stay")
            viewModel.automation.onCloseLane(drums)
            viewModel.automation.onCloseLane(bass)
        }
    }

    /** Spec FR-005: when a window becomes too small for the lanes that are open, the one opened last stays and the others close. */
    @Test
    fun aWindowThatShrinksKeepsTheLaneOpenedLast() = test {
        openDemo()
        val drums = RackTarget.Track(drumsTrack)
        val bass = RackTarget.Track(bassTrack)
        viewModel.lanesMeasured(TimelineLayout.Expanded, 800.dp)
        viewModel.automation.onOpenLane(bass)
        viewModel.automation.onOpenLane(drums)
        assertEquals(listOf(true, true, false, false), lanesOpen())

        viewModel.lanesMeasured(TimelineLayout.Compact, 600.dp)
        assertEquals(listOf(true, false, false, false), lanesOpen(), "the drums' lane was opened last")

        // Larger again: what closed stays closed, and a second lane opens beside the one that stayed.
        viewModel.lanesMeasured(TimelineLayout.Medium, 600.dp)
        assertEquals(listOf(true, false, false, false), lanesOpen())
        viewModel.automation.onOpenLane(bass)
        assertEquals(listOf(true, true, false, false), lanesOpen())

        // A phone turned on its side is short: the lane opened last is the bass's now.
        viewModel.lanesMeasured(TimelineLayout.Landscape, 300.dp)
        assertEquals(listOf(false, true, false, false), lanesOpen())
    }

    // --- Feature 015: a hand on a row's control and what the session says of it (spec FR-041, FR-044; rule 6) -------------

    private fun document() = checkNotNull(session.state.value.project)

    private fun storedDrums() = document().tracks.first { it.id == drumsTrack }

    /** Whether [target] has its curve and follows it. */
    private fun follows(target: AutomationTarget): Boolean = checkNotNull(document().automation(target)) { "$target has no curve" }.on

    /** The drums' volume on a curve that falls from where it rests at the start to 12 dB under unity at beat 4. */
    private fun volumeOnAFallingCurve(): AutomationTarget {
        val volume = AutomationTarget.TrackVolume(drumsTrack)
        session.edit(AddAutomationPoint(volume, Beats(0.0)))
        session.edit(AddAutomationPoint(volume, Beats(4.0)))
        session.edit(MoveAutomationPoints(volume, 1, persistentListOf(AutomationPoint(Beats(4.0), -12f))))
        session.closeEditGroup()
        return volume
    }

    /**
     * contracts/document-and-session.md §5 rule 6: a touch that reports the gain a row's control shows already is no
     * edit: no step of the history, nothing switched off and nothing said, also where the gain on show is the curve's
     * at the playhead and not the stored one. The control's smallest step from there is a move: it is stored and the
     * volume is handed over.
     */
    @Test
    fun aGainTheRowShowsAlreadyIsNoEditAndATenthOfADecibelFromItIsOne() = test {
        openDemo()
        val volume = volumeOnAFallingCurve()
        session.seek(Beats(4.0))
        assertEquals(GainDb(-12f), ui().tracks[0].gainDb, "the case's own ground: the row does not show the curve's value at the playhead")
        assertEquals(GainDb.Unity, storedDrums().gainDb, "the case's own ground: the stored gain is the one on show")
        val received = collectMessages()
        val step = session.state.value.historyStep

        viewModel.setGain(drumsTrack, GainDb(-12f))
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertTrue(follows(volume), "a touch that changed nothing switched the automation off")
        assertTrue(received.isEmpty(), "a touch that changed nothing was said to have switched the automation off")

        viewModel.setGain(drumsTrack, GainDb(-11.9f))
        viewModel.gestureSettled()
        assertEquals(GainDb(-11.9f), ui().tracks[0].gainDb)
        assertEquals(GainDb(-11.9f), storedDrums().gainDb, "a tenth of a decibel, the control's smallest step, was not stored")
        assertFalse(follows(volume), "the hand's move left the volume with its curve")
    }

    /**
     * The same for a row's pan, in the pan's own unit: the knob shows whole percent, so a touch is held against the
     * curve's value at the playhead as the knob shows it. One percent from there is a move.
     */
    @Test
    fun aPanTheRowShowsAlreadyIsNoEditAndOnePercentFromItIsOne() = test {
        openDemo()
        val pan = AutomationTarget.TrackPan(drumsTrack)
        // The pan goes from the centre at the start to 40 % right at beat 4; the playhead stops halfway.
        session.edit(AddAutomationPoint(pan, Beats(0.0)))
        session.edit(AddAutomationPoint(pan, Beats(4.0)))
        session.edit(MoveAutomationPoints(pan, 1, persistentListOf(AutomationPoint(Beats(4.0), 40f))))
        session.closeEditGroup()
        session.seek(Beats(2.0))
        assertEquals(Pan(20), ui().tracks[0].pan, "the case's own ground: halfway up the curve the knob does not show 20 % right")
        assertEquals(Pan.Centre, storedDrums().pan, "the case's own ground: the stored pan is the one on show")
        val step = session.state.value.historyStep

        viewModel.setPan(drumsTrack, Pan(20))
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertTrue(follows(pan), "a touch that changed nothing switched the automation off")

        viewModel.setPan(drumsTrack, Pan(21))
        viewModel.gestureSettled()
        assertEquals(Pan(21), ui().tracks[0].pan)
        assertEquals(Pan(21), storedDrums().pan, "one percent, the knob's smallest step, was not stored")
        assertFalse(follows(pan), "the knob's move left the pan with its curve")
    }

    /** Where no curve is followed the value on show is the stored one: the same gain and the same pan again are no step. */
    @Test
    fun theStoredGainAndPanAgainAreNoStepOfTheHistory() = test {
        openDemo()
        val step = session.state.value.historyStep
        viewModel.setGain(drumsTrack, storedDrums().gainDb)
        viewModel.setPan(drumsTrack, storedDrums().pan)
        viewModel.gestureSettled()
        assertFalse(ui().canUndo, "a touch that changed nothing is a step of the history")
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
    }

    /**
     * Spec FR-041: a control moved by hand hands its setting over, and the Timeline, in front, is handed the session's
     * notice of it among its messages, shown once. Its "Turn on" switches the automation on again, as a step of its own
     * that leaves the hand's value stored; undoing the hand's move brings the value and the switch back together.
     */
    @Test
    fun aHandedOverSettingIsTheScreensMessageWithTurnOn() = test {
        openDemo()
        val volume = volumeOnAFallingCurve()
        val received = collectMessages()
        runCurrent()
        assertTrue(received.isEmpty(), "drawing a curve is not a hand on a control")

        viewModel.setGain(drumsTrack, GainDb(-3f))
        viewModel.gestureSettled()
        runCurrent()
        assertFalse(follows(volume))
        val message = assertIs<TimelineMessage.Automation>(received.single())
        val notice = assertIs<AutomationNotice.HandedOver>(message.notice)
        assertEquals(listOf(volume), notice.targets.toList())
        assertEquals("Automation off: Volume, Drums", message.text)
        assertEquals("Turn on", message.action)
        assertNotNull(message.passed, "\"Turn on\" is over when another project opens, and says when")
        assertTrue(viewModel.messageShown(message), "this screen shows it")
        assertFalse(viewModel.messageShown(message), "and no screen shows it again")

        viewModel.messageAction(message)
        assertTrue(follows(volume), "\"Turn on\" did not switch the automation on again")
        assertEquals(GainDb(-3f), storedDrums().gainDb, "\"Turn on\" took the hand's value back")
        runCurrent()
        assertEquals(1, received.size, "\"Turn on\" says nothing itself")

        session.undo()
        assertFalse(follows(volume), "\"Turn on\" was not a step of its own")
        session.undo()
        assertTrue(follows(volume), "undoing the hand's move did not bring the switch back")
        assertEquals(GainDb.Unity, storedDrums().gainDb, "undoing the hand's move did not bring the value back")
    }

    /**
     * Spec FR-044: a cleared curve is the screen's message "Automation cleared" with "Undo". The message brings the
     * wait for the end of its offer with it, as a removed effect's does, so the snackbar takes it down when another
     * step is the latest; until then its action brings the curve back.
     */
    @Test
    fun aClearedCurveIsTheScreensMessageWithAnUndoThatPassesWithTheNextStep() = test {
        openDemo()
        val volume = volumeOnAFallingCurve()
        val curve = checkNotNull(document().automation(volume))
        val received = collectMessages()
        runCurrent()

        viewModel.automation.onClear(volume)
        runCurrent()
        assertNull(document().automation(volume), "\"Clear automation\" left the curve")
        val message = assertIs<TimelineMessage.Automation>(received.single())
        assertIs<AutomationNotice.Cleared>(message.notice)
        assertEquals("Automation cleared", message.text)
        assertEquals("Undo", message.action)
        val wait = assertNotNull(message.passed, "the message of a notice whose offer can pass does not say when it has")
        var passed = false
        backgroundScope.launch {
            wait()
            passed = true
        }
        runCurrent()
        assertFalse(passed, "the removal is the latest step")
        assertTrue(viewModel.messageShown(message), "this screen shows it")
        runCurrent()
        assertFalse(passed, "showing the message is no step")

        viewModel.messageAction(message)
        runCurrent()
        assertEquals(curve, document().automation(volume), "\"Undo\" did not bring the curve back")
        assertTrue(passed, "the undo is the latest step now: the offer has passed")
    }

    // --- Feature 015: the Master row and the master volume's control (spec FR-005, FR-006, FR-008 to FR-010, FR-012) --------

    /** The master volume on a curve that falls from where it rests at the start, 80 %, to 40 % at beat 4. */
    private fun masterOnAFallingCurve(): AutomationTarget {
        val master = AutomationTarget.MasterVolume
        session.edit(AddAutomationPoint(master, Beats(0.0)))
        session.edit(AddAutomationPoint(master, Beats(4.0)))
        session.edit(MoveAutomationPoints(master, 1, persistentListOf(AutomationPoint(Beats(4.0), 40f))))
        session.closeEditGroup()
        return master
    }

    /** The knob [setting] of [effect], which stands on the master's rack. */
    private fun masterKnob(effect: AddEffect, setting: EffectSetting): AutomationTarget =
        AutomationTarget.EffectKnob(RackTarget.Master, effect.id, SettingKey.of(setting))

    /**
     * Spec FR-006, FR-009: the Master row's lane is in the state only while the master's lane is open. "Master
     * automation" opens it on the master volume, with the master volume's own scale and the stored volume, and opens no
     * track's lane with it; opened again, it is on the setting it showed last.
     */
    @Test
    fun theMasterLaneIsPresentOnlyWhileTheMastersLaneIsOpenAndOpensAgainOnTheSettingItShowedLast() = test {
        openDemo()
        assertNull(ui().masterLane, "the Master row is there before its lane was asked for")

        viewModel.automation.onShowMaster()
        val lane = assertNotNull(ui().masterLane, "\"Master automation\" did not open the Master row's lane")
        assertEquals(RackTarget.Master, lane.owner)
        assertEquals(AutomationTarget.MasterVolume, lane.target)
        assertEquals("Master volume", lane.title)
        assertEquals("Master", lane.ownerName)
        assertSame(MasterVolumeScale, lane.scale)
        assertEquals(80f, lane.plain)
        assertEquals(80f, lane.value)
        assertNull(lane.curve, "the master volume of the demo has no curve")
        assertFalse(lane.on)
        assertFalse(lane.locked)
        assertEquals(listOf(false, false, false, false), lanesOpen(), "a track's lane opened with the master's")

        val compressor = AddEffect(RackTarget.Master, EffectType.Compressor)
        session.edit(compressor)
        val threshold = masterKnob(compressor, CompressorSettings.Threshold)
        viewModel.automation.onChooseSetting(RackTarget.Master, threshold)
        val chosen = assertNotNull(ui().masterLane)
        assertEquals(threshold, chosen.target)
        assertEquals("Compressor · Threshold", chosen.title)
        assertEquals("Master", chosen.ownerName)

        viewModel.automation.onShowMaster()
        assertNull(ui().masterLane, "\"Hide master automation\" left the Master row")
        viewModel.automation.onShowMaster()
        assertEquals(threshold, ui().masterLane?.target, "the lane did not open again on the setting it showed last")

        // A setting that leaves with its effect gives the lane back to the master volume.
        session.edit(RemoveEffect(RackTarget.Master, compressor.id))
        assertEquals(AutomationTarget.MasterVolume, ui().masterLane?.target)
    }

    /** The Master row's lane shows the master volume's curve and its value at the session's position, as a track's lane does. */
    @Test
    fun theMasterLaneShowsTheCurveAndItsValueAtThePosition() = test {
        openDemo()
        val master = masterOnAFallingCurve()
        viewModel.automation.onShowMaster()
        session.seek(Beats(2.0))

        val lane = assertNotNull(ui().masterLane)
        assertEquals(document().automation(master), lane.curve)
        assertTrue(lane.on)
        assertEquals(60f, lane.value, 0.01f, "halfway down the curve")
        assertEquals(80f, lane.plain, "the stored volume is the one the curve started from")

        viewModel.automation.onSetOn(master, false)
        val off = assertNotNull(ui().masterLane)
        assertFalse(off.on)
        assertEquals(off.plain, off.value, "a curve that is switched off leaves the stored volume on show")
    }

    /**
     * Spec FR-009: the overflow's "Master automation · N" counts the master's curves: its volume's and those of its
     * rack's knobs, whether the row is open or not and whether a curve is on or off, and never a track's.
     */
    @Test
    fun theOverflowsEntryCountsTheMastersCurvesAndNotATracks() = test {
        openDemo()
        assertEquals(0, ui().masterAutomationCount)
        session.edit(AddAutomationPoint(AutomationTarget.TrackVolume(drumsTrack), Beats(0.0)))
        assertEquals(0, ui().masterAutomationCount, "a track's curve was counted as the master's")

        session.edit(AddAutomationPoint(AutomationTarget.MasterVolume, Beats(0.0)))
        assertEquals(1, ui().masterAutomationCount)
        session.edit(AddAutomationPoint(AutomationTarget.MasterVolume, Beats(4.0)))
        assertEquals(1, ui().masterAutomationCount, "a second point of a curve is no second curve")

        val compressor = AddEffect(RackTarget.Master, EffectType.Compressor)
        session.edit(compressor)
        session.edit(AddAutomationPoint(masterKnob(compressor, CompressorSettings.Threshold), Beats(2.0)))
        assertEquals(2, ui().masterAutomationCount)
        assertEquals(listOf(1, 0, 0, 0), ui().tracks.map { it.automationCount }, "the master's curves were counted as a track's")

        viewModel.automation.onShowMaster()
        assertEquals(2, ui().masterAutomationCount, "the count is the same while the row is open")
        viewModel.automation.onSetOn(AutomationTarget.MasterVolume, false)
        assertEquals(2, ui().masterAutomationCount, "a curve that is switched off is still a curve")

        session.edit(RemoveEffect(RackTarget.Master, compressor.id))
        assertEquals(1, ui().masterAutomationCount, "the effect left with its curve")
    }

    /**
     * Spec FR-012: the list of the Master row's lane offers "Master volume" alone where a track's offers its volume and
     * its pan, then the master rack's effects in the rack's order, each with its knobs, and no track's effect. A knob
     * with a curve stands among the automated ones, named with its effect.
     */
    @Test
    fun theMasterLanesListOffersTheMasterVolumeAndThenTheMasterRacksEffects() = test {
        openDemo()
        viewModel.automation.onShowMaster()
        val bare = assertNotNull(ui().masterLane).settings
        assertEquals(listOf("Master volume"), bare.fixed.map { it.label })
        assertEquals(listOf<AutomationTarget>(AutomationTarget.MasterVolume), bare.fixed.map { it.target })
        assertEquals(AutomationMark.None, bare.fixed.single().mark)
        assertTrue(bare.automated.isEmpty())
        assertTrue(bare.effects.isEmpty(), "the demo's master has no effect")

        val compressor = AddEffect(RackTarget.Master, EffectType.Compressor)
        val reverb = AddEffect(RackTarget.Master, EffectType.Reverb)
        session.edit(compressor)
        session.edit(reverb)
        session.edit(AddEffect(RackTarget.Track(drumsTrack), EffectType.Delay))
        val racked = assertNotNull(ui().masterLane).settings
        assertEquals(listOf("Compressor", "Reverb"), racked.effects.map { it.label })
        assertEquals(listOf(compressor.id, reverb.id), racked.effects.map { it.effect })
        assertEquals(listOf("Threshold", "Ratio", "Attack", "Release", "Knee", "Make-up"), racked.effects[0].entries.map { it.label })
        assertEquals(CompressorSettings.Settings.map { masterKnob(compressor, it) }, racked.effects[0].entries.map { it.target })
        assertTrue(racked.automated.isEmpty())

        val makeup = masterKnob(compressor, CompressorSettings.Makeup)
        session.edit(AddAutomationPoint(makeup, Beats(0.0)))
        session.edit(AddAutomationPoint(AutomationTarget.MasterVolume, Beats(0.0)))
        val automated = assertNotNull(ui().masterLane).settings
        assertEquals(listOf("Compressor · Make-up"), automated.automated.map { it.label })
        assertEquals(listOf(makeup), automated.automated.map { it.target })
        assertEquals(AutomationMark.On, automated.fixed.single().mark)
    }

    /**
     * Spec FR-008, FR-039: the master strip is given what the master volume's control needs for its mark and its menu,
     * and the transport bar's slider is given the same: nothing without a curve, the mark of a curve that is on and of
     * one that is off, and "Record moves".
     */
    @Test
    fun theMasterStripAndTheBarsSliderCarryTheMasterVolumesAutomation() = test {
        openDemo()
        assertEquals(ControlAutomationUi(AutomationTarget.MasterVolume), ui().mixer.master.volume, "the master volume has no curve yet")
        assertEquals(ui().mixer.master.volume, ui().transport.master)

        val master = masterOnAFallingCurve()
        assertEquals(ControlAutomationUi(master, mark = AutomationMark.On, hasCurve = true, on = true), ui().mixer.master.volume)
        assertEquals(ui().mixer.master.volume, ui().transport.master, "the bar's slider is not given what the strip's fader is")

        viewModel.automation.onArm(master, true)
        assertTrue(ui().mixer.master.volume.armed, "\"Record moves\" is not on the strip")
        assertEquals(ui().mixer.master.volume, ui().transport.master)
        viewModel.automation.onArm(master, false)

        viewModel.automation.onSetOn(master, false)
        assertEquals(ControlAutomationUi(master, mark = AutomationMark.Off, hasCurve = true, on = false), ui().mixer.master.volume)
        assertEquals(ui().mixer.master.volume, ui().transport.master)
    }

    /**
     * contracts/document-and-session.md §5 rule 6 for the master volume: the slider and the fader show the curve's
     * value at the playhead, in whole percent, and a touch that reports it is no edit: no step of the history, nothing
     * switched off and nothing said. One percent from there is a move: it is stored and the volume is handed over.
     */
    @Test
    fun aMasterVolumeTheBarShowsAlreadyIsNoEditAndOnePercentFromItIsOne() = test {
        openDemo()
        val master = masterOnAFallingCurve()
        session.seek(Beats(2.0))
        assertEquals(60, ui().masterVolume, "the case's own ground: halfway down the curve the bar's slider does not show 60 %")
        assertEquals(60, ui().mixer.master.percent, "the master strip's fader does not show what the bar's slider shows")
        assertEquals(60, ui().transport.masterVolume)
        assertEquals(80, document().masterVolume.value, "the case's own ground: the stored volume is the one on show")
        val received = collectMessages()
        val step = session.state.value.historyStep

        viewModel.setMasterVolume(60)
        viewModel.gestureSettled()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertTrue(follows(master), "a touch that changed nothing switched the automation off")
        assertTrue(received.isEmpty(), "a touch that changed nothing was said to have switched the automation off")

        viewModel.setMasterVolume(61)
        viewModel.gestureSettled()
        assertEquals(61, ui().masterVolume)
        assertEquals(61, document().masterVolume.value, "one percent, the slider's smallest step, was not stored")
        assertFalse(follows(master), "the hand's move left the master volume with its curve")
    }

    /**
     * Rule 6's deciding case for the master volume: a report is held against the volume on show, never against the
     * stored one. The stored volume, reported while the slider and the fader show the curve's other value at the
     * playhead, is a move of the hand although it changes nothing of what is stored: the volume is handed over, the
     * stored volume is the one reported, and the screen says so once.
     */
    @Test
    fun theStoredMasterVolumeReportedWhileTheCurvesIsOnShowHandsItOver() = test {
        openDemo()
        val master = masterOnAFallingCurve()
        session.seek(Beats(2.0))
        assertEquals(60, ui().masterVolume, "the case's own ground: halfway down the curve the bar's slider does not show 60 %")
        assertEquals(80, document().masterVolume.value, "the case's own ground: the stored volume is the one on show")
        val received = collectMessages()
        runCurrent()

        viewModel.setMasterVolume(80)
        viewModel.gestureSettled()
        runCurrent()
        assertFalse(follows(master), "the stored volume, reported while the curve's was on show, left the master volume with its curve")
        assertEquals(80, document().masterVolume.value, "the stored volume is not the one the hand reported")
        assertEquals(80, ui().masterVolume, "the bar's slider does not show the volume the hand reported")
        assertEquals(80, ui().mixer.master.percent, "the master strip's fader does not show what the bar's slider shows")
        val message = assertIs<TimelineMessage.Automation>(received.single())
        val notice = assertIs<AutomationNotice.HandedOver>(message.notice)
        assertEquals(listOf(master), notice.targets.toList())
    }

    /** Where the master volume follows no curve the value on show is the stored one: the same volume again is no step. */
    @Test
    fun theStoredMasterVolumeAgainIsNoStepOfTheHistory() = test {
        openDemo()
        val step = session.state.value.historyStep
        viewModel.setMasterVolume(document().masterVolume.value)
        viewModel.gestureSettled()
        assertFalse(ui().canUndo, "a touch that changed nothing is a step of the history")
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
    }

    /**
     * Spec FR-010: "Show automation" on the master's fader, on the bar's slider or on a knob of the master's rack
     * leaves a request, and the Timeline acts on it for the Master row as for a track's: the lane opens on the
     * setting, the list is asked to bring the Master row into view, and the mixer sheet drops to half height or, where
     * it has the one height, closes.
     */
    @Test
    fun aRequestToShowAMastersSettingOpensTheMasterRowOnItAndAsksForTheRowInView() = test {
        openDemo()
        viewModel.lanesMeasured(TimelineLayout.Compact, 600.dp)
        viewModel.toggleMixer()
        viewModel.setMixerHeight(MixerHeight.Full)
        assertEquals(MixerHeight.Full, ui().mixer.height)

        viewModel.automation.onShow(AutomationTarget.MasterVolume)
        val request = assertNotNull(ui().showRequest, "\"Show automation\" left no request")
        assertNull(ui().masterLane, "the request alone opens nothing: the Timeline acts on it once it is in front")
        viewModel.showAutomation(request)

        val shown = ui()
        assertNull(shown.showRequest, "the request was not taken down")
        assertEquals(AutomationTarget.MasterVolume, assertNotNull(shown.masterLane).target)
        assertEquals(RackTarget.Master, shown.revealRow, "the list is not asked for the Master row")
        assertTrue(shown.mixer.open)
        assertEquals(MixerHeight.Half, shown.mixer.height, "the sheet at its full height covers the row")
        viewModel.rowRevealed()
        assertNull(ui().revealRow)

        // A knob of the master's rack is shown in the same row, which is open on another setting.
        val compressor = AddEffect(RackTarget.Master, EffectType.Compressor)
        session.edit(compressor)
        val ratio = masterKnob(compressor, CompressorSettings.Ratio)
        viewModel.automation.onShow(ratio)
        viewModel.showAutomation(assertNotNull(ui().showRequest))
        assertEquals(ratio, ui().masterLane?.target)
        assertEquals(RackTarget.Master, ui().revealRow)
        assertEquals(listOf(false, false, false, false), lanesOpen(), "a track's lane opened for a setting of the master")

        // Where the sheet has the one height (a phone held sideways) it closes.
        viewModel.lanesMeasured(TimelineLayout.Landscape, 300.dp)
        viewModel.automation.onShow(AutomationTarget.MasterVolume)
        viewModel.showAutomation(assertNotNull(ui().showRequest))
        assertFalse(ui().mixer.open, "the sheet that has one height only stayed over the row")
        assertEquals(AutomationTarget.MasterVolume, ui().masterLane?.target)
    }

    /**
     * Spec FR-006, FR-009 (Phase 9 review R1): "Master automation" in the toolbar's menu is reached with the mixer's
     * sheet over the lanes, and the row it opens is to be in view. When the row opens the sheet steps back as for
     * "Show automation": down to half height, closed where it has the one height. A sheet at half height stays, and
     * hiding the row moves nothing.
     */
    @Test
    fun masterAutomationFromTheMenuMovesTheMixersSheetOutOfTheOpeningRowsWay() = test {
        openDemo()
        viewModel.lanesMeasured(TimelineLayout.Compact, 600.dp)
        viewModel.toggleMixer()
        viewModel.setMixerHeight(MixerHeight.Full)

        viewModel.automation.onShowMaster()
        assertNotNull(ui().masterLane, "the Master row's lane did not open")
        assertTrue(ui().mixer.open)
        assertEquals(MixerHeight.Half, ui().mixer.height, "the sheet at its full height covers the row that opened")

        // Hiding the row moves nothing of the sheet.
        viewModel.setMixerHeight(MixerHeight.Full)
        viewModel.automation.onShowMaster()
        assertNull(ui().masterLane)
        assertEquals(MixerHeight.Full, ui().mixer.height, "hiding the row moved the sheet")

        // A sheet at half height is left where it is.
        viewModel.setMixerHeight(MixerHeight.Half)
        viewModel.automation.onShowMaster()
        assertNotNull(ui().masterLane)
        assertTrue(ui().mixer.open)
        assertEquals(MixerHeight.Half, ui().mixer.height)

        // Where the sheet has the one height (a phone held sideways) it closes.
        viewModel.automation.onShowMaster()
        assertNull(ui().masterLane)
        viewModel.lanesMeasured(TimelineLayout.Landscape, 300.dp)
        assertTrue(ui().mixer.open)
        viewModel.automation.onShowMaster()
        assertNotNull(ui().masterLane)
        assertFalse(ui().mixer.open, "the sheet that has one height only stayed over the row")
    }

    /**
     * Spec FR-005: in a window that takes one lane at a time the Master row's lane counts as a lane. Opening it closes
     * a track's, opening a track's closes it, and when a window becomes small the one opened last stays.
     */
    @Test
    fun inASmallWindowTheMasterRowsLaneAndATracksCloseEachOther() = test {
        openDemo()
        val drums = RackTarget.Track(drumsTrack)
        viewModel.lanesMeasured(TimelineLayout.Compact, 600.dp)
        viewModel.automation.onOpenLane(drums)

        viewModel.automation.onShowMaster()
        assertNotNull(ui().masterLane, "the Master row's lane did not open")
        assertEquals(listOf(false, false, false, false), lanesOpen(), "the Master row's lane did not close the track's")

        viewModel.automation.onOpenLane(drums)
        assertNull(ui().masterLane, "the track's lane did not close the Master row's")
        assertEquals(listOf(true, false, false, false), lanesOpen())

        viewModel.lanesMeasured(TimelineLayout.Expanded, 800.dp)
        viewModel.automation.onShowMaster()
        assertNotNull(ui().masterLane)
        assertEquals(listOf(true, false, false, false), lanesOpen(), "a window with the room keeps both")

        viewModel.lanesMeasured(TimelineLayout.Compact, 600.dp)
        assertNotNull(ui().masterLane, "the Master row's lane was opened last")
        assertEquals(listOf(false, false, false, false), lanesOpen())
    }

    /** Spec FR-006: the Master row is offered in a project without tracks. */
    @Test
    fun theMasterRowIsOfferedInAProjectWithoutTracks() = test {
        openDemo()
        for (track in ui().tracks) {
            viewModel.requestDeleteTrack(track.id)
            viewModel.confirmDeleteTrack()
        }
        assertTrue(ui().isEmpty, "the case's own ground: the project still holds a track")

        viewModel.automation.onShowMaster()
        assertEquals(AutomationTarget.MasterVolume, assertNotNull(ui().masterLane, "the Master row needs a track").target)
        assertTrue(ui().tracks.isEmpty())

        viewModel.automation.onShowMaster()
        assertNull(ui().masterLane)
    }

    /** Spec FR-038: while a take runs the Master row's lane is locked, as a track's is, and still closes and opens. */
    @Test
    fun whileATakeRunsTheMasterRowsLaneIsLockedAndStillClosesAndOpens() = recordingTest {
        openDemo()
        viewModel.automation.onShowMaster()
        assertFalse(assertNotNull(ui().masterLane).locked)

        startTake(CountIn.OFF)
        assertTrue(assertNotNull(ui().masterLane).locked, "the Master row's lane takes points while a take runs")

        viewModel.automation.onShowMaster()
        assertNull(ui().masterLane, "the row did not close while the take runs")
        viewModel.automation.onShowMaster()
        assertTrue(assertNotNull(ui().masterLane, "the row did not open while the take runs").locked)
    }
}
