package audio.tembra.ui.session

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.Subdivision
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.AudioAsset
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.AudioFormat
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.ClipTemplate
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.lengthBeats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.ProjectField
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.RenameTrack
import audio.tembra.core.project.SetEffectOn
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.SetFollowsTempo
import audio.tembra.core.project.SetRackOn
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetMasterVolume
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.SetSoloed
import audio.tembra.core.project.SetTempo
import audio.tembra.core.project.SetTimeSignature
import audio.tembra.core.project.Percent
import audio.tembra.core.project.rack
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.DemoProjectIds
import audio.tembra.data.projects.FakeDrumKitSource
import audio.tembra.data.projects.FakeProjectRepository
import audio.tembra.data.projects.ImportRefusal
import audio.tembra.data.projects.ImportResult
import audio.tembra.data.projects.OverviewStatus
import audio.tembra.data.projects.PickedFile
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.drop.SkipReason
import audio.tembra.ui.drop.SkippedItem
import audio.tembra.ui.drop.SessionProjectFromAudio
import audio.tembra.data.projects.WaveformOverview
import audio.tembra.data.projects.TakeManifest
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.core.project.CountIn
import audio.tembra.core.project.RecordTake
import audio.tembra.core.recording.RecordingState
import audio.tembra.core.recording.TakeStopReason
import audio.tembra.engine.TakeInfo
import audio.tembra.engine.AudioEvent
import audio.tembra.engine.EffectLevels
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.engine.AudioState
import audio.tembra.engine.MixSnapshot
import audio.tembra.engine.PlayResult
import audio.tembra.engine.TransportSnapshot
import audio.tembra.engine.perf.AudioHealth
import audio.tembra.ui.perf.MeterFrameCounter
import audio.tembra.ui.perf.audioHealthTick
import audio.tembra.ui.platform.FakeAudioRouteMonitor
import audio.tembra.ui.platform.FakeBackgroundPlaybackHost
import audio.tembra.ui.platform.FakeMicrophonePermission
import audio.tembra.ui.platform.MicrophonePermissionStatus
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okio.Buffer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The session against the fakes (contracts/project-session.md; tasks T038 and T087). */
@OptIn(ExperimentalCoroutinesApi::class)
class ProjectSessionTest {

    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val demo = DemoProject.build(DemoProjectIds.fixed())
    private val drumsTrack = demo.tracks[0].id
    private val bassTrack = demo.tracks[1].id
    private val drumsAsset = DemoProject.BUNDLED_ASSET_IDS.getValue("drums")
    private val overview = WaveformOverview(channels = 1, frames = 512, completedBaseBuckets = 2, levels = emptyList())
    private val engine = FakeAudioEngine()
    private val host = FakeBackgroundPlaybackHost()
    private val preferences = FakeMetronomePreferences()
    private val repository = FakeProjectRepository(initial = listOf(demo))
    private val permission = FakeMicrophonePermission(MicrophonePermissionStatus.Granted)
    private val routes = FakeAudioRouteMonitor()
    private val timelinePreferences = FakeTimelinePreferences()

    /** Where the racks' bind runs in place of the engine's blocking dispatcher: on the test's scheduler, and watched. */
    private val engineDispatcher = EngineTestDispatcher(dispatcher, engine)
    /** Without the end-of-project watcher (it never lets virtual time run dry); the tests of that rule replace it with [watching]. */
    private var session = newSession(repository, endWatchIntervalMs = Long.MAX_VALUE)

    private fun newSession(repository: FakeProjectRepository, endWatchIntervalMs: Long = Long.MAX_VALUE) = ProjectSession(
        repository = repository,
        audio = engine,
        metronome = engine,
        effects = engine,
        drums = engine,
        automation = engine,
        kits = FakeDrumKitSource(),
        preferences = preferences,
        host = host,
        recording = RecordingController(
            audio = engine,
            permission = permission,
            routes = routes,
            host = host,
            preferences = timelinePreferences,
            repository = repository,
            scope = scope,
            clock = { 1_000L },
            tokens = { "take-1" },
            mirrorIntervalMs = 100,
        ),
        armed = AutomationViewStore(),
        scope = scope,
        overviewReader = { overview },
        ioDispatcher = dispatcher,
        engineDispatcher = engineDispatcher,
        clock = dispatcher.scheduler.timeSource,
        endWatchIntervalMs = endWatchIntervalMs,
    )

    @AfterTest
    fun tearDown() = scope.cancel()

    private suspend fun TestScope.openDemo() {
        session.start()
        runCurrent()
        session.open(demo.id)
        runCurrent()
    }

    private suspend fun TestScope.playDemo() {
        openDemo()
        session.play()
        runCurrent()
        assertEquals(PlaybackState.Playing, session.state.value.playback)
    }

    private fun audioPath(assetId: AudioAssetId): String = "/fake/${demo.id.value}/audio/${assetId.sha256}.wav"

    private fun callNames(): List<String> = engine.calls.map { it.substringBefore('(') }

    // --- Open --------------------------------------------------------------------------------------------------------

    /**
     * Feature 012's stress project: the same loop on several tracks sounds at once, and a source has one read position,
     * so each such clip gets its own source (contracts/project-session.md; `ClipSourceRegistry.ensure`).
     */
    @Test
    fun clipsOfOneAssetOnSeveralTracksEachGetTheirOwnSource() = recordingTest {
        val drums = demo.tracks[0].clips.first()
        val doubled = demo.copy(
            tracks = demo.tracks.mapIndexed { index, track ->
                if (index == 1) track.copy(clips = persistentListOf(drums.copy(id = ClipId("drums-again")))) else track
            }.toPersistentList(),
        )
        val repository = FakeProjectRepository(initial = listOf(doubled))
        val session = newSession(repository)
        session.start()
        runCurrent()
        session.open(doubled.id)
        runCurrent()
        val drumsSources = engine.lastArrangement!!.clips.filter { it.trackIndex <= 1 }.map { it.source }
        assertEquals(2, drumsSources.size)
        assertEquals(2, drumsSources.toSet().size, "two clips of the drums at the start: two sources")
        assertEquals(5, callNames().count { it == "openClipSource" }, "four assets and one more source for the drums")
    }

    /** Leaving the Timeline hands the device over (the tuner and the metronome need an idle engine); returning takes it back at the position (spec FR-008a). */
    @Test
    fun leavingTheTransportHostClosesTheTransportAndReturningReopensItAtThePosition() = recordingTest {
        openDemo()
        session.seek(Beats(8.0))
        advanceUntilIdle()
        val before = engine.calls.size
        session.transportHostVisible(false)
        runCurrent() // the close runs on the engine's serial dispatcher (T102), before anything launched after it
        assertEquals(listOf("closeTransport"), callNames().drop(before), "the hand-over is ordered first")
        session.transportHostVisible(true)
        advanceUntilIdle()
        assertEquals(
            listOf("closeTransport", "openTransport", "setTempo", "setMaster", "setArrangement", "setGrid", "selectSound", "setMetronome", "seek"),
            callNames().drop(before),
        )
        assertEquals("seek(8.0)", engine.calls.last())
        assertEquals(PlaybackState.Stopped(Beats(8.0)), session.state.value.playback)
    }

    /** Play right after returning queues behind the reopen: the device is held open by the fake until the test lets go. */
    @Test
    fun playRightAfterReturningWaitsForTheTransportToBeBack() = recordingTest {
        openDemo()
        session.transportHostVisible(false)
        engine.openTransportGate = CompletableDeferred()
        session.transportHostVisible(true)
        runCurrent() // the attach is suspended inside the open
        val before = engine.calls.size
        session.play()
        runCurrent()
        assertFalse("play" in callNames().drop(before), "play ran before the transport was back")
        engine.openTransportGate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("setTempo", "setMaster", "setArrangement", "setGrid", "selectSound", "setMetronome", "seek", "play"), callNames().drop(before))
        assertEquals(PlaybackState.Playing, session.state.value.playback)
        session.pause()
        advanceUntilIdle()
    }

    /** A seek while another screen holds the device moves the stored position only; the return pushes it. */
    @Test
    fun aSeekWhileDetachedStaysAwayFromTheEngine() = recordingTest {
        openDemo()
        session.transportHostVisible(false)
        runCurrent() // the hand-over close lands
        val before = engine.calls.size
        session.seek(Beats(12.0))
        advanceUntilIdle()
        assertEquals(emptyList(), callNames().drop(before), "nothing reaches the closed transport")
        assertEquals(PlaybackState.Stopped(Beats(12.0)), session.state.value.playback)
        session.transportHostVisible(true)
        advanceUntilIdle()
        assertEquals("seek(12.0)", engine.calls.last())
    }

    /** A leave that lands while the device is still opening: the open finishes and is closed again at once. */
    @Test
    fun leavingWhileTheTransportReopensClosesItAgain() = recordingTest {
        openDemo()
        session.transportHostVisible(false)
        engine.openTransportGate = CompletableDeferred()
        session.transportHostVisible(true)
        runCurrent()
        val before = engine.calls.size
        session.transportHostVisible(false)
        engine.openTransportGate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("closeTransport"), callNames().drop(before), "the late open is closed and nothing is pushed")
        assertEquals(AudioState.Idle, engine.audioState, "the engine is free for the other screen")
    }

    /** The screen that held the device lets go as it leaves: a busy engine is retried until the open succeeds. */
    @Test
    fun aBusyEngineIsRetriedUntilTheOtherScreenLetsGo() = recordingTest {
        openDemo()
        session.transportHostVisible(false)
        engine.transportBusyFor = 3
        val before = engine.calls.size
        session.transportHostVisible(true)
        advanceUntilIdle()
        val names = callNames().drop(before)
        assertEquals(4, names.count { it == "openTransport" }, "three busy answers, then the open: $names")
        assertTrue("setArrangement" in names && names.last() == "seek", "the transport is bound after the retries: $names")
        assertEquals(AudioState.Transport, engine.audioState)
    }

    /** When the retries give up, play binds the transport in full rather than opening a bare one. */
    @Test
    fun playAfterAFailedReattachBindsTheTransportFully() = recordingTest {
        openDemo()
        session.seek(Beats(8.0))
        advanceUntilIdle()
        session.transportHostVisible(false)
        engine.transportBusyFor = 60
        session.transportHostVisible(true)
        advanceUntilIdle()
        assertEquals(AudioState.Idle, engine.audioState, "the attach gave up")
        engine.transportBusyFor = 0
        val before = engine.calls.size
        session.play()
        advanceUntilIdle()
        assertEquals(listOf("openTransport", "setTempo", "setMaster", "setArrangement", "setGrid", "selectSound", "setMetronome", "seek", "play"), callNames().drop(before))
        assertEquals("seek(8.0)", engine.calls.dropLast(1).last(), "play resumes where the user left, not at the start")
        assertEquals(PlaybackState.Playing, session.state.value.playback)
        session.pause()
        advanceUntilIdle()
    }

    /** A tap on Tuner or Metronome while the start-up open runs leaves the device to that screen; the return takes it back. */
    @Test
    fun aTapOnAnotherDestinationDuringStartupLeavesTheDeviceToIt() = recordingTest {
        session.start()
        runCurrent()
        engine.openTransportGate = CompletableDeferred()
        val opening = launch { session.open(demo.id) }
        runCurrent() // the start-up open is in flight
        session.transportHostVisible(false)
        engine.openTransportGate?.complete(Unit)
        opening.join()
        runCurrent()
        assertEquals(listOf("openTransport", "closeTransport"), callNames().filter { it.endsWith("Transport") }, "the late open is closed again")
        assertEquals(AudioState.Idle, engine.audioState, "the device is free for the other screen")
        assertEquals(demo, session.state.value.project)
        val before = engine.calls.size
        session.transportHostVisible(true)
        advanceUntilIdle()
        assertEquals(listOf("openTransport", "setTempo", "setMaster", "setArrangement", "setGrid", "selectSound", "setMetronome", "seek"), callNames().drop(before))
    }

    /** Leaving and returning while one open is in flight: that open is kept, no second one starts, the position lands. */
    @Test
    fun leavingAndReturningDuringOneOpenKeepsThatOpenAndThePosition() = recordingTest {
        openDemo()
        session.seek(Beats(8.0))
        advanceUntilIdle()
        session.transportHostVisible(false)
        engine.openTransportGate = CompletableDeferred()
        session.transportHostVisible(true)
        runCurrent() // the attach is inside its open
        val before = engine.calls.size
        session.transportHostVisible(false)
        session.transportHostVisible(true)
        runCurrent()
        engine.openTransportGate?.complete(Unit)
        advanceUntilIdle()
        val names = callNames().drop(before)
        assertEquals(0, names.count { it == "openTransport" }, "no second open while one is in flight: $names")
        assertEquals("seek(8.0)", engine.calls.last())
        assertEquals(AudioState.Transport, engine.audioState)
        session.transportHostVisible(false)
        runCurrent()
        assertEquals("closeTransport", engine.calls.last(), "the next leave hands the device over")
        assertEquals(AudioState.Idle, engine.audioState)
    }

    /** A pause while play waits for the transport: the stored position stays, nothing plays, the host is let go. */
    @Test
    fun pauseWhilePlayWaitsForTheTransportStartsNothingAndKeepsThePosition() = recordingTest {
        openDemo()
        session.seek(Beats(8.0))
        advanceUntilIdle()
        session.transportHostVisible(false)
        engine.openTransportGate = CompletableDeferred()
        session.transportHostVisible(true)
        runCurrent()
        session.play()
        runCurrent()
        assertEquals(PlaybackState.Starting(Beats(8.0)), session.state.value.playback)
        session.pause()
        runCurrent()
        assertEquals(PlaybackState.Stopped(Beats(8.0)), session.state.value.playback, "the position the user left, not the engine's")
        val before = engine.calls.size
        engine.openTransportGate?.complete(Unit)
        advanceUntilIdle()
        assertFalse("play" in callNames().drop(before), "nothing plays after the pause")
        assertFalse(host.alive, "the playback host is not kept alive")
        assertEquals("seek(8.0)", engine.calls.last(), "the bind still lands the stored position")
    }

    /** Play, pause, play while the transport comes back: one start, and the engine plays when the state says so. */
    @Test
    fun playPausePlayWhileTheTransportComesBackEndsPlaying() = recordingTest {
        openDemo()
        session.transportHostVisible(false)
        engine.openTransportGate = CompletableDeferred()
        session.transportHostVisible(true)
        runCurrent()
        session.play()
        runCurrent()
        session.pause()
        runCurrent()
        session.play()
        runCurrent()
        val before = engine.calls.size
        engine.openTransportGate?.complete(Unit)
        advanceUntilIdle()
        val names = callNames().drop(before)
        assertEquals(1, names.count { it == "play" }, "one start: $names")
        assertEquals(0, names.count { it == "pause" }, "no pause after it: $names")
        assertEquals(PlaybackState.Playing, session.state.value.playback)
        assertTrue(engine.transportPlaying, "the engine plays")
        assertTrue(host.alive)
        session.pause()
        advanceUntilIdle()
    }

    /** Opening a project while the transport reattaches: that open lands, closes with the old project, and the new project opens the device once. */
    @Test
    fun openingAProjectWhileTheTransportReattachesEndsWithOneOpenTransport() = recordingTest {
        openDemo()
        session.transportHostVisible(false)
        engine.openTransportGate = CompletableDeferred()
        session.transportHostVisible(true)
        runCurrent() // the attach is inside its open
        val before = engine.calls.size
        val reopening = launch { session.open(demo.id) }
        runCurrent() // the close waits for the open in flight
        engine.openTransportGate?.complete(Unit)
        reopening.join()
        advanceUntilIdle()
        val transport = callNames().drop(before).filter { it.endsWith("Transport") }
        assertEquals(listOf("closeTransport", "openTransport"), transport, "closed with the old project, opened once for the new: $transport")
        assertEquals(AudioState.Transport, engine.audioState)
        session.transportHostVisible(false)
        runCurrent()
        assertEquals("closeTransport", engine.calls.last(), "the session still knows it holds the device")
        assertEquals(AudioState.Idle, engine.audioState)
    }

    /** The click settings changed on the Metronome destination stay away from the engine while it belongs to that screen. */
    @Test
    fun metronomeSettingsChangedWhileDetachedStayAwayFromTheEngine() = recordingTest {
        openDemo()
        session.transportHostVisible(false)
        runCurrent() // the hand-over close lands
        val before = engine.calls.size
        preferences.update { it.copy(settings = it.settings.copy(subdivision = Subdivision.Two)) }
        advanceUntilIdle()
        assertEquals(emptyList(), callNames().drop(before), "nothing reaches the engine while detached")
        session.transportHostVisible(true)
        advanceUntilIdle()
        assertTrue(engine.calls.drop(before).any { it.startsWith("setGrid(") && "ticks=2" in it }, "the attach applies the changed click settings: ${engine.calls.drop(before)}")
    }

    @Test
    fun openBindsTheEngineInTheContractsOrderThenRecordsTheOpenProject() = recordingTest {
        openDemo()
        assertEquals(
            listOf("openTransport") + List(4) { "openClipSource" } + listOf("setTempo", "setMaster", "setArrangement", "setGrid", "selectSound", "setMetronome"),
            callNames(),
        )
        assertEquals("setTempo(124, 4/4)", engine.calls[5])
        assertEquals("setMaster(0.8)", engine.calls[6])
        assertEquals("setArrangement(tracks=4,clips=5)", engine.calls[7])
        assertEquals("setMetronome(false)", engine.calls[10])
        assertEquals(listOf("open(${demo.id.value})", "setOpen(${demo.id.value})"), repository.calls.filter { it.startsWith("open(") || it.startsWith("setOpen(") })
        val state = session.state.value
        assertEquals(demo, state.project)
        assertEquals(PlaybackState.Stopped(Beats.Zero), state.playback)
        assertFalse(state.canUndo)
        assertEquals(4, state.assetsReady.size, "every asset reports its overview status")
        assertTrue(state.assetsReady.values.all { it == OverviewStatus.Ready })
        assertEquals(4, state.overviews.size, "every readable overview is published")
    }

    @Test
    fun aMissingFileLandsInMissingAssetsAndIsReported() = recordingTest {
        repository.missingAssets += drumsAsset
        val received = collectMessages()
        openDemo()
        assertEquals(setOf(drumsAsset), session.state.value.missingAssets)
        assertEquals(3, callNames().count { it == "openClipSource" })
        assertEquals("setArrangement(tracks=4,clips=4)", engine.calls.first { it.startsWith("setArrangement") }, "the clip without a source is left out")
        assertEquals(listOf(SessionMessage.AssetsMissing(1)), received)
    }

    @Test
    fun anUndecodableFileLandsInMissingAssetsToo() = recordingTest {
        engine.clipSourceFailures += audioPath(drumsAsset)
        openDemo()
        assertEquals(setOf(drumsAsset), session.state.value.missingAssets)
    }

    @Test
    fun aDocumentThatCannotBeOpenedLeavesNoProjectAndSaysWhy() = recordingTest {
        val received = collectMessages()
        session.start()
        session.open(audio.tembra.core.project.ProjectId("nope"))
        runCurrent()
        assertNull(session.state.value.project)
        assertEquals("The project could not be found", session.state.value.unavailable)
        assertIs<SessionMessage.DocumentUnavailable>(received.single())
    }

    @Test
    fun openingAnotherProjectPausesFirstThenRebindsTheEngine() = recordingTest {
        playDemo()
        val other = repository.create("Other")
        session.open(other.id)
        runCurrent()
        val calls = engine.calls
        val pause = calls.indexOf("pause")
        val close = calls.indexOf("closeTransport")
        val reopen = calls.lastIndexOf("openTransport")
        assertTrue(pause in 1..<close && close < reopen, "pause, close, reopen: $calls")
        assertEquals(4, calls.count { it.startsWith("closeClipSource(") })
        assertEquals(other, session.state.value.project)
        assertEquals(PlaybackState.Stopped(Beats.Zero), session.state.value.playback)
        assertEquals("setOpen(${other.id.value})", repository.calls.last { it.startsWith("setOpen(") })
    }

    // --- Edits -------------------------------------------------------------------------------------------------------

    @Test
    fun aGainEditUsesTheTrackFastPathOnly() = recordingTest {
        openDemo()
        val before = engine.calls.size
        assertNull(session.edit(SetGain(drumsTrack, GainDb(-6f))))
        assertEquals(listOf("setTrack(0,0.501,true)"), engine.calls.drop(before))
        assertTrue(session.state.value.canUndo)
    }

    @Test
    fun aSoloChangeUpdatesEveryTrack() = recordingTest {
        openDemo()
        val before = engine.calls.size
        session.edit(SetSoloed(bassTrack, true))
        assertEquals(listOf("setTrack(0,1.0,false)", "setTrack(1,1.0,true)", "setTrack(2,1.0,false)", "setTrack(3,1.0,false)"), engine.calls.drop(before))
    }

    @Test
    fun aTempoEditRePushesTheTempoTheArrangementAndTheClickGrid() = recordingTest {
        openDemo()
        val before = engine.calls.size
        session.edit(SetTempo(Tempo(100)))
        assertEquals(listOf("setTempo", "setArrangement", "setGrid", "selectSound"), engine.calls.drop(before).map { it.substringBefore('(') })
        assertEquals("setTempo(100, 4/4)", engine.calls[before])
    }

    /**
     * While the project plays every tempo the engine gets re-positions all clips, a short gap in the sound, and a drag of
     * the dial sends one per frame: the engine gets the tempo the dial rests at (contracts/clip-tempo.md).
     */
    @Test
    fun aTempoDragWhilePlayingReachesTheEngineOnceWhenItRests() = recordingTest {
        playDemo()
        val before = engine.calls.size
        for (bpm in 125..160) {
            session.edit(SetTempo(Tempo(bpm)))
            advanceTimeBy(16)
        }
        runCurrent()
        assertEquals(Tempo(160), session.state.value.project?.tempo, "the ruler and the clips follow the dial at once")
        assertEquals(emptyList(), tempoCalls(before), "the sound plays on while the dial moves")
        advanceTimeBy(200)
        runCurrent()
        assertEquals(listOf("setTempo(160, 4/4)"), tempoCalls(before))
    }

    @Test
    fun aTempoWaitingForTheDialIsSentWhenPlaybackPausesAndBeforeATake() = recordingTest {
        playDemo()
        val beforePause = engine.calls.size
        session.edit(SetTempo(Tempo(150)))
        session.pause()
        assertEquals(listOf("setTempo(150, 4/4)"), tempoCalls(beforePause))
        session.play()
        runCurrent()
        val beforeTake = engine.calls.size
        session.edit(SetTempo(Tempo(90)))
        session.record()
        assertEquals(listOf("setTempo(90, 4/4)"), tempoCalls(beforeTake), "a take is counted at the project's tempo")
        advanceTimeBy(200)
        runCurrent()
        assertEquals(listOf("setTempo(90, 4/4)"), tempoCalls(beforeTake), "and it is sent once")
    }

    private fun tempoCalls(from: Int): List<String> = engine.calls.drop(from).filter { it.startsWith("setTempo") }

    @Test
    fun theFollowTempoSwitchRePushesTheArrangementWithTheClipsSpeedAndEveryToggleIsItsOwnUndoStep() = recordingTest {
        openDemo()
        session.edit(SetTempo(Tempo(160)))
        val clip = session.state.value.project!!.tracks[0].clips[0]
        assertEquals(124, engine.lastArrangement!!.clips[0].tempoBpm)
        val before = engine.calls.size
        assertNull(session.edit(SetFollowsTempo(clip.id, false)))
        assertEquals(listOf("setArrangement(tracks=4,clips=5)"), engine.calls.drop(before).filter { it.startsWith("setArrangement") })
        assertEquals(0, engine.lastArrangement!!.clips[0].tempoBpm, "a clip that does not follow plays at its own speed")
        assertNull(session.edit(SetFollowsTempo(clip.id, true)))
        assertEquals(124, engine.lastArrangement!!.clips[0].tempoBpm)
        session.undo()
        assertEquals(false, session.state.value.project!!.tracks[0].clips[0].followsTempo, "one toggle undone, not both")
        session.undo()
        assertEquals(true, session.state.value.project!!.tracks[0].clips[0].followsTempo)
        assertEquals(Tempo(160), session.state.value.project!!.tempo, "the tempo edit before them stays")
    }

    @Test
    fun undoAndRedoRePushWhatDiffers() = recordingTest {
        openDemo()
        session.edit(SetTempo(Tempo(100)))
        val before = engine.calls.size
        session.undo()
        assertEquals(listOf("setTempo(124, 4/4)", "setGrid", "selectSound", "setArrangement(tracks=4,clips=5)"), engine.calls.drop(before).map { if (it.startsWith("setTempo") || it.startsWith("setArrangement")) it else it.substringBefore('(') })
        assertEquals(Tempo(124), session.state.value.project?.tempo)
        assertTrue(session.state.value.canRedo)
        val beforeRedo = engine.calls.size
        session.redo()
        assertEquals("setTempo(100, 4/4)", engine.calls[beforeRedo])
        assertEquals(Tempo(100), session.state.value.project?.tempo)
    }

    @Test
    fun aRunOfGainChangesIsOneUndoStepUntilTheGroupCloses() = recordingTest {
        openDemo()
        session.edit(SetGain(drumsTrack, GainDb(-1f)))
        session.edit(SetGain(drumsTrack, GainDb(-2f)))
        session.edit(SetGain(drumsTrack, GainDb(-3f)))
        session.closeEditGroup()
        session.edit(SetMasterVolume(Percent(50)))
        session.undo()
        assertEquals(Percent(80), session.state.value.project?.masterVolume)
        session.undo()
        assertEquals(GainDb.Unity, session.state.value.project?.tracks?.first()?.gainDb, "the three gain changes undo as one")
        assertFalse(session.state.value.canUndo)
    }

    /**
     * Feature 013 (spec FR-012): a message that offers to undo one step knows by this count whether its step is still
     * the latest. Every applied edit, undo and redo moves it on; what is not history, and what changes nothing, does not.
     */
    @Test
    fun everyAppliedEditUndoAndRedoMovesTheHistoryStepOnAndNothingElseDoes() = recordingTest {
        openDemo()
        val opened = session.state.value.historyStep
        session.setMetronome(true)
        session.undo()
        session.redo()
        assertEquals(opened, session.state.value.historyStep, "the metronome toggle, or an undo and a redo with nothing to walk, moved the history on")

        session.edit(SetGain(drumsTrack, GainDb(-1f)))
        val edited = session.state.value.historyStep
        assertTrue(edited > opened, "an edit")
        session.edit(SetGain(drumsTrack, GainDb(-2f)))
        val joined = session.state.value.historyStep
        assertTrue(joined > edited, "a change that joins the step before it")
        session.undo()
        val undone = session.state.value.historyStep
        assertTrue(undone > joined, "an undo")
        session.redo()
        assertTrue(session.state.value.historyStep > undone, "a redo")
    }

    @Test
    fun theMetronomeToggleReachesTheEngineAndIsNotAnUndoStep() = recordingTest {
        openDemo()
        session.setMetronome(true)
        assertEquals("setMetronome(true)", engine.calls.last())
        assertTrue(session.state.value.metronomeOn)
        assertFalse(session.state.value.canUndo)
        session.edit(SetTempo(Tempo(100)))
        session.undo()
        assertTrue(session.state.value.project?.metronomeOn == true, "undo leaves the toggle as it is")
    }

    // --- Import and retirement ---------------------------------------------------------------------------------------

    @Test
    fun importOpensTheSourceBeforeTheArrangementAndAddsTheTrack() = recordingTest {
        openDemo()
        val id = AudioAssetId("ff".repeat(32))
        val asset = AudioAsset("lead.wav", AudioFormat.Wav, channels = 2, sampleRate = 48_000, frames = 48_000, byteSize = 192_044)
        repository.importResults += ImportResult.Accepted(id, asset, ClipTemplate.forAsset(id, asset), true, "/fake/audio/lead.wav", "/fake/cache/lead.peaks")
        val before = engine.calls.size
        session.importAudio(listOf(PickedFile("lead.wav") { Buffer() }), ImportTarget.NewTracks(Beats.Zero))
        runCurrent()
        assertEquals(listOf("openClipSource(/fake/audio/lead.wav)", "setArrangement(tracks=5,clips=6)"), engine.calls.drop(before))
        val project = session.state.value.project!!
        assertEquals("lead", project.tracks.last().name)
        assertEquals(OverviewStatus.Ready, session.state.value.assetsReady[id])
    }

    @Test
    fun refusedFilesArriveAsOneMessage() = recordingTest {
        openDemo()
        val received = collectMessages()
        repository.importResults += ImportResult.Refused("a.ogg", ImportRefusal.UnsupportedFormat)
        repository.importResults += ImportResult.Refused("b.wav", ImportRefusal.TooLong)
        session.importAudio(listOf(PickedFile("a.ogg") { Buffer() }, PickedFile("b.wav") { Buffer() }), ImportTarget.Track(drumsTrack, Beats.Zero))
        runCurrent()
        assertEquals(listOf(SessionMessage.ImportRefused(listOf("a.ogg" to "not a WAV, FLAC or MP3 file", "b.wav" to "longer than 30 minutes"))), received)
    }

    @Test
    fun itemsADropLeftOutJoinTheRefusalsInOneMessage() = recordingTest {
        // Feature 011 (spec FR-026): the drop's skipped items first, in drop order, then the importer's refusals.
        openDemo()
        val received = collectMessages()
        repository.importResults += ImportResult.Refused("a.ogg", ImportRefusal.UnsupportedFormat)
        val skipped = listOf(SkippedItem("notes.txt", SkipReason.NotAudio), SkippedItem("Stems", SkipReason.UnreadableFolder), SkippedItem("Old", SkipReason.NestedFolder))
        session.importAudio(listOf(PickedFile("a.ogg") { Buffer() }), ImportTarget.NewTracks(Beats.Zero), skipped)
        runCurrent()
        val expected = listOf(
            "notes.txt" to "not an audio file",
            "Stems" to "a folder this device does not let the app open",
            "Old" to "a folder inside the dropped folder",
            "a.ogg" to "not a WAV, FLAC or MP3 file",
        )
        assertEquals(listOf(SessionMessage.ImportRefused(expected)), received)
    }

    @Test
    fun anAssetNoSnapshotReferencesIsClosedAndRetiredWithTheNextSave() = recordingTest {
        openDemo()
        session.edit(DeleteTrack(drumsTrack))
        assertTrue(engine.calls.none { it.startsWith("closeClipSource") }, "the deleting snapshot still references the asset")
        repeat(50) { session.edit(RenameTrack(bassTrack, "Bass $it")) }
        assertEquals("closeClipSource(1)", engine.calls.last { it.startsWith("closeClipSource") })
        assertNull(session.state.value.assetsReady[drumsAsset])
        advanceUntilIdle()
        assertEquals(setOf(drumsAsset), repository.retired.last())
    }

    // --- Playback ----------------------------------------------------------------------------------------------------

    @Test
    fun playKeepsTheHostAliveThenStartsTheEngine() = recordingTest {
        openDemo()
        session.play()
        assertIs<PlaybackState.Starting>(session.state.value.playback)
        runCurrent()
        assertEquals(PlaybackState.Playing, session.state.value.playback)
        assertEquals(1, host.keepAliveCount)
        assertEquals("Playing", host.notification?.title)
        assertEquals(DemoProject.NAME, host.notification?.subtitle)
        assertEquals("play", engine.calls.last())
    }

    @Test
    fun aFailedStartReleasesTheHostAndReportsIt() = recordingTest {
        openDemo()
        val received = collectMessages()
        engine.failNextPlay = PlayResult.Failed(-1)
        session.play()
        runCurrent()
        assertEquals(PlaybackState.Stopped(Beats.Zero), session.state.value.playback)
        assertEquals(1, host.releaseCount)
        assertEquals(listOf(SessionMessage.StartFailed), received)
    }

    @Test
    fun pauseStopsTheEngineReleasesTheHostAndKeepsThePosition() = recordingTest {
        playDemo()
        engine.nextTransport.positionBeats = 7.5
        session.pause()
        assertEquals(listOf("pause"), engine.calls.takeLast(1))
        assertEquals(1, host.releaseCount)
        assertEquals(PlaybackState.Stopped(Beats(7.5)), session.state.value.playback)
    }

    @Test
    fun anInterruptionPausesAndNeverResumes() = recordingTest {
        playDemo()
        engine.emit(AudioEvent.Interrupted)
        runCurrent()
        assertIs<PlaybackState.Stopped>(session.state.value.playback)
        assertEquals(1, host.releaseCount)
        engine.emit(AudioEvent.InterruptionEnded)
        runCurrent()
        assertIs<PlaybackState.Stopped>(session.state.value.playback)
        assertEquals(1, engine.calls.count { it == "play" })
    }

    @Test
    fun aLostRouteAndAHostStopPauseAsWell() = recordingTest {
        playDemo()
        engine.emit(AudioEvent.OutputRouteLost)
        runCurrent()
        assertIs<PlaybackState.Stopped>(session.state.value.playback)
        session.play()
        runCurrent()
        host.requestStop()
        runCurrent()
        assertIs<PlaybackState.Stopped>(session.state.value.playback)
        assertEquals(2, engine.calls.count { it == "pause" })
    }

    @Test
    fun seeksReachTheEngineAndTheLatestWinsWhileScrubbing() = recordingTest {
        openDemo()
        session.seek(Beats(4.0))
        session.seek(Beats(5.0))
        session.seek(Beats(6.0))
        runCurrent()
        // The worker takes the first seek at once; the two that arrive while it runs conflate to the latest.
        assertEquals(listOf("seek(4.0)", "seek(6.0)"), engine.calls.filter { it.startsWith("seek") })
        assertEquals(PlaybackState.Stopped(Beats(6.0)), session.state.value.playback)
        session.skipToStart()
        runCurrent()
        assertEquals("seek(0.0)", engine.calls.last())
        session.seek(Beats(6.0))
        runCurrent()
        session.stepBar(1)
        runCurrent()
        assertEquals("seek(8.0)", engine.calls.last())
    }

    @Test
    fun theTelemetryReadsTheEngineOncePerFrame() = recordingTest {
        openDemo()
        val into = TransportSnapshot()
        engine.nextTransport.positionBeats = 3.0
        session.transportTelemetry.read(10L, into)
        session.transportTelemetry.read(10L, into)
        assertEquals(1, engine.readTransportCount)
        assertEquals(3.0, into.positionBeats)
        session.transportTelemetry.read(20L, into)
        assertEquals(2, engine.readTransportCount)
    }

    // --- The mixer (feature 012, contracts/mixer-session.md; T022) ----------------------------------------------------------

    @Test
    fun aPanEditUsesThePanFastPathOnly() = recordingTest {
        openDemo()
        val before = engine.calls.size
        assertNull(session.edit(SetPan(bassTrack, Pan(-35))))
        assertEquals(listOf("setPan(1,-0.35)"), engine.calls.drop(before))
        assertEquals(Pan(-35), session.state.value.project?.tracks?.get(1)?.pan)
        assertTrue(session.state.value.canUndo)
    }

    @Test
    fun aRunOfPanChangesIsOneUndoStepUntilTheGroupCloses() = recordingTest {
        openDemo()
        session.edit(SetPan(drumsTrack, Pan(-10)))
        session.edit(SetPan(drumsTrack, Pan(-20)))
        session.edit(SetPan(drumsTrack, Pan(-30)))
        session.closeEditGroup()
        session.edit(SetPan(drumsTrack, Pan(-40)))
        session.undo()
        assertEquals(Pan(-30), session.state.value.project?.tracks?.first()?.pan)
        session.undo()
        assertEquals(Pan.Centre, session.state.value.project?.tracks?.first()?.pan, "the three pan changes undo as one")
        assertFalse(session.state.value.canUndo)
        // A pan on another track never joins the run.
        session.edit(SetPan(drumsTrack, Pan(10)))
        session.edit(SetPan(bassTrack, Pan(20)))
        session.undo()
        assertEquals(Pan(10), session.state.value.project?.tracks?.get(0)?.pan)
        assertEquals(Pan.Centre, session.state.value.project?.tracks?.get(1)?.pan)
    }

    /** Pan is not in the arrangement struct: after one, the session pushes every index whose pan the engine does not hold yet. */
    @Test
    fun pansArePushedAfterAnArrangementWhenTheIndicesMove() = recordingTest {
        openDemo()
        session.edit(SetPan(bassTrack, Pan(-35)))
        val before = engine.calls.size
        session.edit(DeleteTrack(drumsTrack))  // the bass moves from index 1 to 0
        val calls = engine.calls.drop(before)
        assertTrue(calls.first().startsWith("setArrangement("), calls.toString())
        assertEquals(listOf("setPan(0,-0.35)", "setPan(1,0.0)"), calls.filter { it.startsWith("setPan") })
        assertEquals(-0.35f, engine.pans[0])
        assertEquals(0f, engine.pans[1])
        // Undo brings the drums back: the bass is index 1 again, so both pans move back; a centred project pushes nothing.
        val beforeUndo = engine.calls.size
        session.undo()
        assertEquals(listOf("setPan(0,0.0)", "setPan(1,-0.35)"), engine.calls.drop(beforeUndo).filter { it.startsWith("setPan") })
        val beforeTempo = engine.calls.size
        session.edit(SetTempo(Tempo(100)))
        assertEquals(emptyList(), engine.calls.drop(beforeTempo).filter { it.startsWith("setPan") })
    }

    @Test
    fun meteringIsOnWhileAnyHolderIsOpenAndIsPushedAgainWhenTheTransportRebinds() = recordingTest {
        openDemo()
        val before = engine.calls.size
        session.setMetering(true)
        session.setMetering(true)  // a second holder (a window beside the sheet)
        session.setMetering(false)
        assertEquals(listOf("setMetering(true)"), engine.calls.drop(before))
        session.setMetering(false)
        assertEquals(listOf("setMetering(true)", "setMetering(false)"), engine.calls.drop(before))
        session.setMetering(false)  // never below zero
        assertEquals(2, engine.calls.drop(before).size)
        // A holder open while the Timeline is left and re-entered: the reopened transport meters again.
        session.setMetering(true)
        session.transportHostVisible(false)
        runCurrent()
        assertEquals("closeTransport", engine.calls.last())
        session.transportHostVisible(true)
        runCurrent()
        val sinceReopen = engine.calls.drop(engine.calls.lastIndexOf("openTransport"))
        assertTrue("setMetering(true)" in sinceReopen, sinceReopen.toString())
        assertTrue(engine.metering)
    }

    @Test
    fun playFromAStopClearsTheLatchesWhileAMixerIsOpen() = recordingTest {
        openDemo()
        session.setMetering(true)
        val before = engine.calls.size
        session.play()
        runCurrent()
        val calls = engine.calls.drop(before)
        assertEquals(listOf("resetMixClip(0)", "resetMixClip(1)", "resetMixClip(2)", "resetMixClip(3)", "resetMixClip(64)"), calls.filter { it.startsWith("resetMixClip") })
        assertTrue(calls.indexOf("resetMixClip(64)") < calls.indexOf("play"))
        // Without a mixer open nothing is reset.
        session.pause()
        session.setMetering(false)
        val beforeSecond = engine.calls.size
        session.play()
        runCurrent()
        assertTrue(engine.calls.drop(beforeSecond).none { it.startsWith("resetMixClip") })
    }

    @Test
    fun mixTelemetryReadsOncePerFrameAndTheLatchesResetByIndex() = recordingTest {
        openDemo()
        engine.scriptedMix = { _, into ->
            into.trackCount = 4
            into.peak[2] = 0.5f
        }
        session.setMetering(true)
        val into = MixSnapshot()
        session.mixTelemetry.read(10L, into)
        session.mixTelemetry.read(10L, into)
        assertEquals(1, engine.readMixCount)
        assertEquals(0.5f, into.peak[2])
        assertEquals(4, into.trackCount)
        session.mixTelemetry.read(20L, into)
        assertEquals(2, engine.readMixCount)
        val beforeReset = engine.calls.size
        session.resetTrackClip(bassTrack)
        session.resetMasterClip()
        assertEquals(listOf("resetMixClip(1)", "resetMixClip(64)"), engine.calls.drop(beforeReset))
    }

    // --- Racks (feature 013, contracts/effects-session.md; T038) --------------------------------------------------------

    private val drumsRack = RackTarget.Track(drumsTrack)
    private val bassRack = RackTarget.Track(bassTrack)
    private val compressorId = EffectId("compressor")
    private val reverbId = EffectId("reverb")

    /** The demo with a compressor on the drums: the engine's effect 1, alone in rack 0. */
    private suspend fun TestScope.openWithCompressor() {
        openDemo()
        assertNull(session.edit(AddEffect(drumsRack, EffectType.Compressor, compressorId)))
    }

    private fun settingsOf(target: RackTarget, id: EffectId) = session.state.value.project?.rack(target)?.chain?.firstOrNull { it.id == id }?.settings

    private fun threshold(db: Float) = AdjustEffect(drumsRack, compressorId, CompressorSettings(thresholdDb = db))

    private fun rackCalls(from: Int): List<String> = engine.calls.drop(from).filter { "Effect" in it || "Rack" in it }

    @Test
    fun aRunOfAdjustmentsOnOneEffectIsOneUndoStepUntilTheGroupCloses() = recordingTest {
        openWithCompressor()
        session.edit(threshold(-20f))
        session.edit(threshold(-25f))
        session.edit(threshold(-30f))
        session.closeEditGroup()
        session.edit(threshold(-35f))
        session.undo()
        assertEquals(CompressorSettings(thresholdDb = -30f), settingsOf(drumsRack, compressorId))
        session.undo()
        assertEquals(CompressorSettings(), settingsOf(drumsRack, compressorId), "the three adjustments undo as one")
        session.undo()
        assertNull(settingsOf(drumsRack, compressorId), "the add was a step of its own")
        assertFalse(session.state.value.canUndo)
    }

    @Test
    fun adjustmentsOfTwoEffectsAreTwoSteps() = recordingTest {
        openWithCompressor()
        session.edit(AddEffect(drumsRack, EffectType.Reverb, reverbId))
        session.edit(threshold(-30f))
        session.edit(AdjustEffect(drumsRack, reverbId, ReverbSettings(mix = 0.6f)))
        session.edit(threshold(-40f))
        session.undo()
        assertEquals(CompressorSettings(thresholdDb = -30f), settingsOf(drumsRack, compressorId), "the adjustment after the reverb's is a new step")
        session.undo()
        assertEquals(ReverbSettings(), settingsOf(drumsRack, reverbId))
        assertEquals(CompressorSettings(thresholdDb = -30f), settingsOf(drumsRack, compressorId))
        session.undo()
        assertEquals(CompressorSettings(), settingsOf(drumsRack, compressorId))
    }

    /** Two knobs of one card held together share one step until the first is released (spec FR-014). */
    @Test
    fun interleavedAdjustmentsOfTwoSettingsOfOneEffectAreOneStepUntilTheGroupCloses() = recordingTest {
        openWithCompressor()
        session.edit(AdjustEffect(drumsRack, compressorId, CompressorSettings(thresholdDb = -24f)))
        session.edit(AdjustEffect(drumsRack, compressorId, CompressorSettings(thresholdDb = -24f, ratio = 6f)))
        session.edit(AdjustEffect(drumsRack, compressorId, CompressorSettings(thresholdDb = -30f, ratio = 6f)))
        session.edit(AdjustEffect(drumsRack, compressorId, CompressorSettings(thresholdDb = -30f, ratio = 8f)))
        session.closeEditGroup()
        session.edit(AdjustEffect(drumsRack, compressorId, CompressorSettings(thresholdDb = -30f, ratio = 10f)))
        session.undo()
        assertEquals(CompressorSettings(thresholdDb = -30f, ratio = 8f), settingsOf(drumsRack, compressorId))
        session.undo()
        assertEquals(CompressorSettings(), settingsOf(drumsRack, compressorId), "both knobs' steps undo as one")
    }

    /** A chip, a band's switch, a preset and a reset are `SetEffectSettings`: never merged, whatever came before. */
    @Test
    fun aChoiceIsItsOwnStep() = recordingTest {
        openDemo()
        val distortion = EffectId("distortion")
        session.edit(AddEffect(drumsRack, EffectType.Distortion, distortion))
        session.edit(SetEffectSettings(drumsRack, distortion, DistortionSettings(character = DistortionCharacter.Tape)))
        session.edit(SetEffectSettings(drumsRack, distortion, DistortionSettings(character = DistortionCharacter.Clip)))
        session.edit(AdjustEffect(drumsRack, distortion, DistortionSettings(character = DistortionCharacter.Clip, drive = 0.8f)))
        session.edit(SetEffectSettings(drumsRack, distortion, DistortionSettings(character = DistortionCharacter.Tube, drive = 0.8f)))
        session.undo()
        assertEquals(DistortionSettings(character = DistortionCharacter.Clip, drive = 0.8f), settingsOf(drumsRack, distortion))
        session.undo()
        assertEquals(DistortionSettings(character = DistortionCharacter.Clip), settingsOf(drumsRack, distortion), "a drag after a choice is a new step")
        session.undo()
        assertEquals(DistortionSettings(character = DistortionCharacter.Tape), settingsOf(drumsRack, distortion))
        session.undo()
        assertEquals(DistortionSettings(), settingsOf(drumsRack, distortion))
    }

    /** The step's change, so a screen can name what was undone when it is not on show (spec FR-015). */
    @Test
    fun undoReturnsTheChange() = recordingTest {
        assertNull(session.undo(), "no project")
        assertNull(session.redo())
        openWithCompressor()
        session.edit(threshold(-30f))
        session.closeEditGroup()
        session.edit(SetTempo(Tempo(100)))
        assertEquals(ProjectChange.ProjectFieldChanged(ProjectField.Tempo), session.undo())
        assertEquals(ProjectChange.EffectSettingChanged(drumsRack, EffectType.Compressor, "threshold"), session.undo())
        assertEquals(ProjectChange.EffectRemoved(drumsRack, EffectType.Compressor), session.undo(), "the add undone reads as a removal")
        assertNull(session.undo(), "nothing left to undo")
        assertEquals(ProjectChange.EffectAdded(drumsRack, EffectType.Compressor), session.redo())
        assertEquals(ProjectChange.EffectSettingChanged(drumsRack, EffectType.Compressor, "threshold"), session.redo())
        assertEquals(ProjectChange.ProjectFieldChanged(ProjectField.Tempo), session.redo())
        assertNull(session.redo(), "nothing left to redo")
    }

    @Test
    fun rackEditsReachTheEngineAsTheSmallestCalls() = recordingTest {
        openDemo()
        val before = engine.calls.size
        session.edit(AddEffect(drumsRack, EffectType.Compressor, compressorId))
        session.edit(AddEffect(RackTarget.Master, EffectType.Reverb, reverbId))
        session.edit(threshold(-24f))
        session.edit(SetEffectOn(RackTarget.Master, reverbId, false))
        assertEquals(
            listOf("createEffect(3)=1", "setRack(0,[1])", "createEffect(4)=2", "setRack(64,[2])", "setEffectParam(1,0,-24.0)", "setEffectOn(2,false)"),
            engine.calls.drop(before),
        )
        assertEquals(emptyList(), engineDispatcher.calls, "one edit stays on the caller's thread")
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    @Test
    fun undoOfARemoveRestoresTheEffectAndRecreatesItInTheEngine() = recordingTest {
        openWithCompressor()
        session.edit(threshold(-30f))
        val beforeRemove = engine.calls.size
        session.edit(RemoveEffect(drumsRack, compressorId))
        assertEquals(listOf("setRack(0,[])", "destroyEffect(1)"), engine.calls.drop(beforeRemove))
        val beforeUndo = engine.calls.size
        assertEquals(ProjectChange.EffectAdded(drumsRack, EffectType.Compressor), session.undo())
        assertEquals(CompressorSettings(thresholdDb = -30f), settingsOf(drumsRack, compressorId), "with the settings it had")
        assertEquals(listOf("setArrangement(tracks=4,clips=5)", "createEffect(3)=2", "setRack(0,[2])"), engine.calls.drop(beforeUndo))
        assertEquals(-30f, engine.effects.getValue(2).values[0])
        val beforeRedo = engine.calls.size
        session.redo()
        assertEquals(listOf("setArrangement(tracks=4,clips=5)", "setRack(0,[])", "destroyEffect(2)"), engine.calls.drop(beforeRedo))
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    /** A rack is the engine's by track index: after the arrangement, the targets whose index changed are set again. */
    @Test
    fun racksFollowTheirTracksAfterTheArrangementWhenTheIndicesMove() = recordingTest {
        openDemo()
        session.edit(AddEffect(bassRack, EffectType.Compressor, compressorId))
        val before = engine.calls.size
        session.edit(DeleteTrack(drumsTrack))  // the bass moves from index 1 to 0
        val calls = engine.calls.drop(before)
        assertTrue(calls.first().startsWith("setArrangement("), calls.toString())
        assertEquals(listOf("setRack(1,[])", "setRack(0,[1])"), rackCalls(before))
        val beforeUndo = engine.calls.size
        session.undo()
        val undone = engine.calls.drop(beforeUndo)
        assertTrue(undone.indexOfFirst { it.startsWith("setArrangement(") } < undone.indexOf("setRack(0,[])"), undone.toString())
        assertEquals(listOf("setRack(0,[])", "setRack(1,[1])"), rackCalls(beforeUndo))
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    @Test
    fun aChangedBeatUnitResendsTheBeatsOfADelayInTimeAndATempoSendsNothing() = recordingTest {
        openDemo()
        session.edit(AddEffect(drumsRack, EffectType.Delay, EffectId("delay")))
        val before = engine.calls.size
        session.edit(SetTimeSignature(TimeSignature.SixEight))
        assertEquals(listOf("setTempo", "setArrangement", "setGrid", "selectSound", "setEffectParam"), callNames().drop(before))
        assertEquals("setEffectParam(1,2,2.0)", engine.calls.last(), "a quarter note is two beats where the signature counts eighths")
        val beforeTempo = engine.calls.size
        session.edit(SetTempo(Tempo(100)))
        assertEquals(emptyList(), rackCalls(beforeTempo), "the engine follows the tempo itself")
        val beforeUndo = engine.calls.size
        session.undo()
        session.undo()
        assertEquals(listOf("setEffectParam(1,2,1.0)"), rackCalls(beforeUndo))
    }

    /**
     * A new transport holds no effect: the bind creates them all, which is many calls, so it runs on the engine's
     * blocking dispatcher inside the transport's bind, after everything else and before the position.
     */
    @Test
    fun racksArePushedWhenATransportBindsOffTheMainDispatcher() = recordingTest {
        openWithCompressor()
        session.edit(AddEffect(RackTarget.Master, EffectType.Reverb, reverbId))
        session.edit(SetEffectOn(RackTarget.Master, reverbId, false))
        session.transportHostVisible(false)
        runCurrent() // the hand-over close lands and takes the engine's effects with it
        val closed = engine.calls.size
        session.edit(threshold(-30f))
        assertEquals(emptyList(), engine.calls.drop(closed), "no transport, no call")
        session.transportHostVisible(true)
        advanceUntilIdle()
        val bind = listOf("createEffect(3)=3", "createEffect(4)=4", "setEffectOn(4,false)", "setRackOn(0,true)", "setRack(0,[3])", "setRackOn(64,true)", "setRack(64,[4])")
        assertEquals(
            listOf("openTransport", "setTempo(124, 4/4)", "setMaster(0.8)", "setArrangement(tracks=4,clips=5)", "setGrid", "selectSound", "setMetronome(false)") + bind + "seek(0.0)",
            engine.calls.drop(closed).map { if (it.startsWith("setGrid") || it.startsWith("selectSound")) it.substringBefore('(') else it },
        )
        assertEquals(bind, engineDispatcher.calls, "every call of the bind was made on the engine's dispatcher, and nothing else")
        assertEquals(-30f, engine.effects.getValue(3).values[0], "at the settings the document holds by then")
        assertEquals(emptyList(), engine.refusedEffectCalls)
        // The edits after the bind use the new handles, on the caller's thread again.
        session.edit(threshold(-12f))
        assertEquals("setEffectParam(3,0,-12.0)", engine.calls.last())
        assertEquals(bind, engineDispatcher.calls)
    }

    @Test
    fun openingAProjectBindsItsRacksOffTheMainDispatcherAfterTheClick() = recordingTest {
        val racked = demo.copy(
            tracks = demo.tracks.replacingAt(0, demo.tracks[0].copy(effects = EffectRack(chain = persistentListOf(Effect(compressorId, settings = CompressorSettings()))))),
        )
        val session = newSession(FakeProjectRepository(initial = listOf(racked)))
        session.start()
        runCurrent()
        session.open(racked.id)
        runCurrent()
        val bind = listOf("createEffect(3)=1", "setRackOn(0,true)", "setRack(0,[1])")
        assertEquals(
            listOf("openTransport") + List(4) { "openClipSource" } + listOf("setTempo", "setMaster", "setArrangement", "setGrid", "selectSound", "setMetronome", "createEffect", "setRackOn", "setRack"),
            callNames(),
        )
        assertEquals(bind, engineDispatcher.calls)
        assertEquals(racked, session.state.value.project)
    }

    /** An edit made while the creates run waits for them: the bind ends with whatever the project became meanwhile. */
    @Test
    fun anEditWhileTheRacksBindReachesTheEngineWhenTheBindEnds() = recordingTest {
        openWithCompressor()
        session.transportHostVisible(false)
        runCurrent()
        engineDispatcher.hold = true
        session.transportHostVisible(true)
        runCurrent() // the transport is open again and the bind waits on the engine's dispatcher
        val before = engine.calls.size
        session.edit(threshold(-30f))
        session.edit(AddEffect(RackTarget.Master, EffectType.Reverb, reverbId))
        assertEquals(emptyList(), engine.calls.drop(before), "the racks are left alone while the bind runs")
        engineDispatcher.release()
        advanceUntilIdle()
        assertEquals(
            listOf("createEffect(3)=2", "setRackOn(0,true)", "setRack(0,[2])", "setEffectParam(2,0,-30.0)", "createEffect(4)=3", "setRack(64,[3])", "seek(0.0)"),
            engine.calls.drop(before),
        )
        assertEquals(listOf("createEffect(3)=2", "setRackOn(0,true)", "setRack(0,[2])"), engineDispatcher.calls)
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    /** The host leaves while the creates run: the transport closes with everything in it and nothing stays bound. */
    @Test
    fun leavingWhileTheRacksBindLeavesNothingBound() = recordingTest {
        openWithCompressor()
        session.transportHostVisible(false)
        runCurrent()
        engineDispatcher.hold = true
        session.transportHostVisible(true)
        runCurrent()
        session.transportHostVisible(false)
        engineDispatcher.release()
        advanceUntilIdle()
        assertEquals("closeTransport", engine.calls.last())
        assertEquals(AudioState.Idle, engine.audioState)
        val closed = engine.calls.size
        session.edit(threshold(-30f))
        assertEquals(emptyList(), engine.calls.drop(closed), "no handle of the closed transport is used")
        session.transportHostVisible(true)
        advanceUntilIdle()
        assertEquals(listOf("createEffect(3)=3", "setRackOn(0,true)", "setRack(0,[3])"), rackCalls(closed))
        assertEquals(-30f, engine.effects.getValue(3).values[0])
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    // --- Live readings (feature 013, contracts/effects-session.md "Readings"; T097) --------------------------------------

    private fun watchCalls(from: Int): List<String> = engine.calls.drop(from).filter { it.startsWith("watchEffect") }

    /** Nine compressors, five on the drums and four on the bass: the engine's effects 1 to 9. */
    private suspend fun TestScope.openWithNineCompressors(): List<EffectId> {
        openDemo()
        val ids = List(9) { EffectId("compressor-$it") }
        ids.forEachIndexed { index, id -> assertNull(session.edit(AddEffect(if (index < 5) drumsRack else bassRack, EffectType.Compressor, id))) }
        return ids
    }

    @Test
    fun watchEffectHandsOutEightSlotsAndRefusesANinth() = recordingTest {
        val ids = openWithNineCompressors()
        val before = engine.calls.size
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7, -1), ids.map { session.watchEffect(it) })
        assertEquals(List(8) { "watchEffect($it,${it + 1})" }, engine.calls.drop(before), "a ninth card has no slot and no call")
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8), engine.watched.toList())
        // A slot let go is the next one handed out.
        session.unwatchEffect(3)
        assertEquals(3, session.watchEffect(ids[8]))
        assertEquals(9, engine.watched[3])
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    /** Two cards of one effect (the inline row and the settings screen) share its slot; the last to leave empties it. */
    @Test
    fun holdersOfOneEffectAreCountedAndTheLastOneClearsTheEnginesSlot() = recordingTest {
        openWithCompressor()
        val before = engine.calls.size
        assertEquals(0, session.watchEffect(compressorId))
        assertEquals(0, session.watchEffect(compressorId))
        assertEquals(listOf("watchEffect(0,1)"), engine.calls.drop(before), "the engine is told once")
        session.unwatchEffect(0)
        assertEquals(listOf("watchEffect(0,1)"), engine.calls.drop(before), "a holder is left")
        session.unwatchEffect(0)
        assertEquals(listOf("watchEffect(0,1)", "watchEffect(0,0)"), engine.calls.drop(before))
        session.unwatchEffect(0)  // nobody holds it
        session.unwatchEffect(-1) // a card that got no slot
        session.unwatchEffect(8)
        assertEquals(2, engine.calls.drop(before).size)
    }

    @Test
    fun effectTelemetryReadsTheEngineOncePerFrameTime() = recordingTest {
        openWithCompressor()
        session.watchEffect(compressorId)
        engine.scriptedEffects = { block, into ->
            into.reductionDb[0] = -6f * block
            into.inputDb[0] = -12f
            into.activeMask = 1
        }
        val into = EffectLevels()
        session.effectTelemetry.read(10L, into)
        session.effectTelemetry.read(10L, EffectLevels())
        assertEquals(1, engine.readEffectsCount, "every card of one frame shares one read")
        assertEquals(-6f, into.reductionDb[0])
        assertEquals(-12f, into.inputDb[0])
        assertEquals(1, into.activeMask)
        session.effectTelemetry.read(20L, into)
        assertEquals(2, engine.readEffectsCount)
        assertEquals(-12f, into.reductionDb[0])
    }

    /** A new transport hands out new handles: the cards on show keep their slots and the engine is told again. */
    @Test
    fun watchedSlotsAreRepointedAfterABind() = recordingTest {
        openWithCompressor()
        assertEquals(0, session.watchEffect(compressorId))
        session.transportHostVisible(false)
        runCurrent()
        val closed = engine.calls.size
        session.unwatchEffect(0)
        assertEquals(0, session.watchEffect(compressorId), "a card may come and go while the transport is away")
        assertEquals(emptyList(), engine.calls.drop(closed), "the closed transport emptied every slot itself")
        session.transportHostVisible(true)
        advanceUntilIdle()
        assertEquals(listOf("watchEffect(0,2)"), watchCalls(closed))
        assertEquals(listOf("createEffect(3)=2", "setRackOn(0,true)", "setRack(0,[2])"), engineDispatcher.calls, "the slots are pointed on the caller's thread")
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    /** The engine never destroys an effect a slot still names; undo brings it back under a new handle and the slot follows. */
    @Test
    fun aWatchedEffectIsClearedBeforeItsDestroyAndPointedAgainWhenItComesBack() = recordingTest {
        openWithCompressor()
        session.watchEffect(compressorId)
        val before = engine.calls.size
        session.edit(RemoveEffect(drumsRack, compressorId))
        assertEquals(listOf("setRack(0,[])", "watchEffect(0,0)", "destroyEffect(1)"), engine.calls.drop(before))
        val beforeUndo = engine.calls.size
        session.undo()
        assertEquals(listOf("createEffect(3)=2", "setRack(0,[2])", "watchEffect(0,2)"), rackCalls(beforeUndo))
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    // --- Overload (feature 013, spec FR-056; contracts/effects-session.md "Overload"; T149) ------------------------------

    private val overloaded: Boolean get() = session.state.value.effectsOverloaded

    /**
     * One reading of the app's one-second health ticker, a second after the one before: the stream has counted
     * [underRuns] so far, or no stream is open (null).
     */
    private fun TestScope.tick(underRuns: Int?) {
        advanceTimeBy(1_000)
        engine.scriptAudioHealth(underRuns?.let { AudioHealth(callbacks = 1, lastMicros = 0, maxMicros = 0, overBudget = 0, xruns = it, realtime = true) })
        audioHealthTick(engine, session, MeterFrameCounter())
    }

    @Test
    fun threeUnderRunsWithinTenSecondsWhileAnEffectSoundsSetEffectsOverloaded() = recordingTest {
        openWithCompressor()
        tick(0) // the first reading of a stream only says where its count stands
        tick(1)
        tick(1)
        tick(2)
        assertFalse(overloaded, "two do not")
        tick(2)
        tick(2)
        assertFalse(overloaded)
        tick(3)
        assertTrue(overloaded, "the third, five seconds after the first")
    }

    @Test
    fun underRunsSpreadOverMoreThanTenSecondsDoNot() = recordingTest {
        openWithCompressor()
        tick(0)
        tick(1) // at 2 s
        repeat(4) { tick(1) }
        tick(2) // at 7 s
        repeat(4) { tick(2) }
        tick(3) // at 12 s: the first is ten seconds old
        assertFalse(overloaded)
        tick(4) // at 13 s: three within six seconds
        assertTrue(overloaded)
    }

    @Test
    fun underRunsWhileNoEffectSoundsDoNotCount() = recordingTest {
        openDemo()
        tick(0)
        tick(5)
        assertFalse(overloaded, "a project without effects")
        session.edit(AddEffect(drumsRack, EffectType.Compressor, compressorId))
        session.edit(SetEffectOn(drumsRack, compressorId, false))
        tick(10)
        assertFalse(overloaded, "its only effect is off")
        session.edit(SetEffectOn(drumsRack, compressorId, true))
        session.edit(SetRackOn(drumsRack, false))
        tick(15)
        assertFalse(overloaded, "its rack is off")
        session.edit(SetRackOn(drumsRack, true))
        tick(18)
        assertTrue(overloaded, "three in one second while the compressor sounds")
    }

    /** The notice is a flag whichever screen is in front shows once; the app itself switches nothing off. */
    @Test
    fun theOverloadNoticeIsShownOncePerOpenedProjectAndNothingIsSwitchedOff() = recordingTest {
        openWithCompressor()
        val project = session.state.value.project
        val before = engine.calls.size
        tick(0)
        tick(3)
        assertTrue(overloaded)
        assertEquals(0L, session.overloadNotices, "counted when a screen shows it, not before")
        session.overloadNoticeShown()
        assertFalse(overloaded, "no other screen shows it again")
        assertEquals(1L, session.overloadNotices)
        session.overloadNoticeShown() // a second screen that saw the flag in the same frame
        assertEquals(1L, session.overloadNotices)
        tick(9)
        tick(15)
        assertFalse(overloaded, "no second notice for this project")
        assertEquals(project, session.state.value.project, "no effect was switched off, removed or changed")
        assertEquals(emptyList(), rackCalls(before))
        // Another project opens: its notice may follow once more.
        val other = repository.create("Other")
        session.open(other.id)
        runCurrent()
        session.edit(AddEffect(RackTarget.Master, EffectType.Reverb, reverbId))
        tick(0) // the new transport's stream counts from zero
        tick(3)
        assertTrue(overloaded)
        session.overloadNoticeShown()
        assertEquals(2L, session.overloadNotices)
    }

    @Test
    fun aReadingWithoutThisProjectsTransportStartsTheCountAfresh() = recordingTest {
        openWithCompressor()
        tick(0)
        tick(null) // no stream is open
        tick(7)
        assertFalse(overloaded, "what a stream counted before its first reading is not held against the effects")
        session.transportHostVisible(false)
        runCurrent()
        tick(20)
        tick(40)
        assertFalse(overloaded, "the tuner's or the metronome's stream is not this project's")
        session.transportHostVisible(true)
        advanceUntilIdle()
        tick(2)
        tick(5)
        assertTrue(overloaded, "three under-runs of the reopened transport")
    }

    // --- Stop-and-leave guard ----------------------------------------------------------------------------------------

    @Test
    fun confirmLeaveAsksAndStopsOnStopAndLeave() = recordingTest {
        playDemo()
        assertTrue(session.isPlaying)
        val leave = async { session.confirmLeave() }
        runCurrent()
        val dialog = assertIs<DialogRequest.StopAndLeave>(session.dialog.value)
        dialog.answer(true)
        runCurrent()
        assertTrue(leave.await())
        assertNull(session.dialog.value)
        assertIs<PlaybackState.Stopped>(session.state.value.playback)
        assertEquals("pause", engine.calls.last())
    }

    @Test
    fun confirmLeaveKeepsPlayingOnKeepPlaying() = recordingTest {
        playDemo()
        val leave = async { session.confirmLeave() }
        runCurrent()
        assertIs<DialogRequest.StopAndLeave>(session.dialog.value).answer(false)
        runCurrent()
        assertFalse(leave.await())
        assertEquals(PlaybackState.Playing, session.state.value.playback)
        assertTrue(engine.calls.none { it == "pause" })
    }

    @Test
    fun confirmLeaveNeedsNoDialogWhenStopped() = recordingTest {
        openDemo()
        assertTrue(session.confirmLeave())
        assertNull(session.dialog.value)
    }

    // --- Autosave ----------------------------------------------------------------------------------------------------

    @Test
    fun editsSaveAfterHalfASecondOfQuiet() = recordingTest {
        openDemo()
        session.edit(RenameTrack(drumsTrack, "Kick"))
        advanceTimeBy(499)
        runCurrent()
        assertEquals(0, saves())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, saves())
        assertEquals("Kick", repository.saved.getValue(demo.id).tracks.first().name)
        assertFalse(session.state.value.saving)
    }

    @Test
    fun continuousEditsSaveAtTheTwoSecondCap() = recordingTest {
        openDemo()
        repeat(4) {
            session.edit(RenameTrack(drumsTrack, "Kick $it"))
            advanceTimeBy(400)
            runCurrent()
        }
        session.edit(RenameTrack(drumsTrack, "Kick 4"))
        advanceTimeBy(399)
        runCurrent()
        assertEquals(0, saves(), "edits every 400 ms keep the debounce open")
        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, saves(), "the first edit's cap at 2 s")
    }

    @Test
    fun flushSaveWritesAtOnceWhenTheAppBackgrounds() = recordingTest {
        openDemo()
        session.edit(RenameTrack(drumsTrack, "Kick"))
        session.flushSave()
        runCurrent()
        assertEquals(1, saves())
    }

    // --- Startup (T087) ----------------------------------------------------------------------------------------------

    @Test
    fun theFirstLaunchInstallsAndOpensTheDemo() = recordingTest {
        val fresh = FakeProjectRepository()
        val session = newSession(fresh)
        AppStartup(session, fresh, scope).start()
        advanceUntilIdle()
        assertEquals(listOf("installDemo", "restoreDemo"), fresh.calls.take(2))
        val demoId = fresh.saved.keys.single()
        assertEquals(demoId, session.state.value.project?.id)
        assertEquals(demoId, fresh.library().first().openProjectId)
    }

    @Test
    fun aLaterLaunchOpensTheLastOpenedProject() = recordingTest {
        val other = repository.create("Other")
        repository.setOpen(other.id)
        repository.calls.clear()
        AppStartup(session, repository, scope).start()
        advanceUntilIdle()
        assertEquals(other, session.state.value.project)
        assertTrue(repository.calls.none { it == "installDemo" })
    }

    @Test
    fun filesOpenedAtLaunchMakeTheProjectThatStaysOpenAfterTheStartup() = recordingTest {
        // Feature 011 (spec FR-026a): an "open with" request can arrive before the startup reopens the last project; the
        // new project waits for it, so the startup's own open never replaces it (seen on the desktop emulator).
        val other = repository.create("Other")
        repository.setOpen(other.id)
        val startup = AppStartup(session, repository, scope)
        val projects = SessionProjectFromAudio(repository, session, beforeStart = startup::awaitStarted)
        var started = false
        scope.launch { started = projects.start(emptyList(), emptyList()) }
        runCurrent()
        startup.start()
        advanceUntilIdle()
        assertTrue(started)
        assertEquals("Project 1", session.state.value.project?.name)
    }

    private fun saves(): Int = repository.calls.count { it.startsWith("save(") }

    private fun TestScope.collectMessages(): List<SessionMessage> {
        val received = mutableListOf<SessionMessage>()
        backgroundScope.launch { session.messages.collect { received += it } }
        return received
    }

    // --- Recording (feature 010, contracts/recording-session.md; T021) --------------------------------------------------
    /**
     * The tests that arm a track or play: the recording controller's mirror timer and the end-of-project watcher never
     * idle, so the scope is cancelled before `runTest` drains.
     */
    private fun recordingTest(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            scope.cancel()
        }
    }


    private suspend fun TestScope.armDrums() {
        openDemo()
        session.arm(drumsTrack)
        runCurrent()
        assertEquals(RecordingState.Armed(drumsTrack), session.state.value.recording.phase)
    }

    /** The count-in is a project setting beside the metronome toggle, saved but never an undo step (FR-015). */
    @Test
    fun setCountInIsNotAnUndoStepAndSurvivesUndoAndRedo() = recordingTest {
        openDemo()
        session.edit(RenameTrack(drumsTrack, "Kit"))
        session.setCountIn(CountIn.TWO_BARS)
        assertEquals(CountIn.TWO_BARS, session.state.value.project?.countIn)
        assertTrue(session.state.value.canUndo)
        session.undo()
        assertEquals("Drums", session.state.value.project?.tracks?.get(0)?.name)
        assertEquals(CountIn.TWO_BARS, session.state.value.project?.countIn, "undo leaves the count-in alone")
        session.redo()
        assertEquals("Kit", session.state.value.project?.tracks?.get(0)?.name)
        assertEquals(CountIn.TWO_BARS, session.state.value.project?.countIn)
        session.undo()
        assertFalse(session.state.value.canUndo)
        assertEquals(CountIn.TWO_BARS, session.state.value.project?.countIn)
    }

    /** Record from stopped with the project's count-in: one bar of 4/4 is four beats; the take then starts playback. */
    @Test
    fun recordFromStoppedUsesTheProjectCountInAndATakeStartsPlayback() = recordingTest {
        armDrums()
        session.record()
        runCurrent()
        assertEquals(4, engine.lastRecordConfig?.countInBeats)
        assertIs<RecordingState.PreRoll>(session.state.value.recording.phase)
        assertEquals(PlaybackState.Stopped(Beats.Zero), session.state.value.playback, "stopped during the count-in: leaving needs no dialog")
        engine.endPreRoll()
        advanceTimeBy(101)
        runCurrent()
        assertIs<RecordingState.Recording>(session.state.value.recording.phase)
        assertEquals(PlaybackState.Playing, session.state.value.playback)
        assertTrue(session.isPlaying)
    }

    /** The finished take is one undo step that pushes the arrangement with the new source (FR-011, FR-013). */
    @Test
    fun aFinishedTakePushesTheArrangementAsOneUndoStep() = recordingTest {
        armDrums()
        session.record()
        runCurrent()
        engine.endPreRoll()
        advanceTimeBy(101)
        runCurrent()
        val before = engine.calls.size
        val clipsBefore = session.state.value.project!!.tracks[0].clips.size
        session.stopRecording()
        runCurrent()
        assertEquals(RecordingState.Armed(drumsTrack), session.state.value.recording.phase)
        val project = session.state.value.project!!
        assertEquals(clipsBefore + 1, project.tracks[0].clips.size)
        assertTrue(project.tracks[0].clips.any { it.name == "Take 1" })
        val pushed = callNames().drop(before)
        assertTrue("openClipSource" in pushed, "the take's source is opened first: $pushed")
        assertTrue(pushed.indexOf("openClipSource") < pushed.indexOf("setArrangement"))
        assertTrue(session.state.value.canUndo)
        session.undo()
        assertEquals(clipsBefore, session.state.value.project!!.tracks[0].clips.size)
        assertEquals(PlaybackState.Playing, session.state.value.playback, "playback continues after the stop")
    }

    /** Leaving while a take runs asks with the recording copy; confirming ends the take (kept) and pauses (FR-022). */
    @Test
    fun confirmLeaveWhileRecordingAsksWithTheRecordingVariantAndKeepsTheTake() = recordingTest {
        armDrums()
        session.record()
        runCurrent()
        engine.endPreRoll()
        advanceTimeBy(101)
        runCurrent()
        val leave = async { session.confirmLeave() }
        runCurrent()
        val dialog = assertIs<DialogRequest.StopAndLeave>(session.dialog.value)
        assertTrue(dialog.recording)
        dialog.answer(true)
        runCurrent()
        assertTrue(leave.await())
        assertEquals(RecordingState.Disarmed, session.state.value.recording.phase)
        assertTrue(session.state.value.project!!.tracks[0].clips.any { it.name == "Take 1" })
        assertIs<PlaybackState.Stopped>(session.state.value.playback)
    }

    @Test
    fun confirmLeaveWhileRecordingKeepsRecordingOnKeepRecording() = recordingTest {
        armDrums()
        session.record()
        runCurrent()
        engine.endPreRoll()
        advanceTimeBy(101)
        runCurrent()
        val leave = async { session.confirmLeave() }
        runCurrent()
        assertIs<DialogRequest.StopAndLeave>(session.dialog.value).answer(false)
        runCurrent()
        assertFalse(leave.await())
        assertIs<RecordingState.Recording>(session.state.value.recording.phase)
        assertEquals(PlaybackState.Playing, session.state.value.playback)
    }

    /** A count-in cancels without a question when the host goes (FR-022). */
    @Test
    fun leavingDuringTheCountInCancelsWithoutADialogAndDisarms() = recordingTest {
        armDrums()
        session.record()
        runCurrent()
        assertIs<RecordingState.PreRoll>(session.state.value.recording.phase)
        assertFalse(session.isPlaying)
        session.transportHostVisible(false)
        runCurrent()
        assertEquals(RecordingState.Disarmed, session.state.value.recording.phase)
        assertNull(session.dialog.value)
        assertTrue("recordCancel" in callNames())
        assertTrue(session.state.value.project!!.tracks[0].clips.none { it.name == "Take 1" })
    }

    /** Deleting the armed track disarms it first; closing the project ends a take kept. */
    @Test
    fun trackDeletedAndProjectClosingReachTheController() = recordingTest {
        armDrums()
        session.edit(DeleteTrack(drumsTrack))
        runCurrent()
        assertEquals(RecordingState.Disarmed, session.state.value.recording.phase)
        session.arm(bassTrack)
        runCurrent()
        session.record()
        runCurrent()
        engine.endPreRoll()
        advanceTimeBy(101)
        runCurrent()
        session.open(demo.id)  // reopening: the take is adopted into the closing document first
        runCurrent()
        assertEquals(RecordingState.Disarmed, session.state.value.recording.phase)
        assertEquals(1, repository.adoptedTakes.size)
    }

    /** A take the last run never adopted joins the document on open with no undo step (FR-023). */
    @Test
    fun aPendingTakeIsAdoptedOnOpenWithNoUndoStep() = recordingTest {
        repository.pending[demo.id] = listOf(
            TakeManifest(token = "crashed", trackId = bassTrack, startBeats = Beats(4.0), takeName = "Take 3", startedAt = 5L, alignmentFrames = 48, sampleRate = 48000, channels = 1),
        )
        openDemo()
        val project = session.state.value.project!!
        val take = project.tracks[1].clips.single { it.name == "Take 3" }
        assertEquals(Beats(4.0), take.startBeats)
        assertFalse(session.state.value.canUndo)
        assertTrue("openClipSource(/fake/${demo.id.value}/audio/" in engine.calls.joinToString { it } || callNames().count { it == "openClipSource" } >= demo.assets.size + 1)
        assertTrue(repository.pending[demo.id].isNullOrEmpty())
    }

    /** An interruption ends the take (kept) before the playback policy pauses (FR-021). */
    @Test
    fun anInterruptionEndsTheTakeKeptAndPausesPlayback() = recordingTest {
        armDrums()
        session.record()
        runCurrent()
        engine.endPreRoll()
        advanceTimeBy(101)
        runCurrent()
        engine.emit(AudioEvent.Interrupted)
        runCurrent()
        assertIs<PlaybackState.Stopped>(session.state.value.playback)
        assertEquals(RecordingState.Armed(drumsTrack), session.state.value.recording.phase)
        assertTrue(session.state.value.project!!.tracks[0].clips.any { it.name == "Take 1" })
        assertEquals(SessionMessage.TakeEnded(TakeStopReason.Interrupted), session.messages.first())
    }

    /** `RecordTake` applied directly through edit() also reaches the engine as an arrangement push. */
    @Test
    fun recordTakeEditPushesTheArrangement() = recordingTest {
        openDemo()
        val asset = AudioAsset("ab".repeat(32) + ".wav", AudioFormat.Wav, channels = 1, sampleRate = 48000, frames = 96_000, byteSize = 288_044)
        val assetId = AudioAssetId("ab".repeat(32))
        val before = engine.calls.size
        val rejection = session.edit(RecordTake(bassTrack, assetId, asset, audio.tembra.core.project.ClipId("take-clip"), ClipTemplate.forAsset(assetId, asset), Beats(2.0)))
        assertNull(rejection)
        assertEquals(listOf("setArrangement"), callNames().drop(before))
    }

    // --- The end of the project stops playback (the owner's change of 2026-12-03) ---------------------------------------

    /** The session of the end-of-project tests: the watcher reads the engine at its production interval on virtual time. */
    private fun watching(repository: FakeProjectRepository = this.repository) {
        session = newSession(repository, END_WATCH_INTERVAL_MS)
    }

    private val demoLength get() = demo.lengthBeats.value

    /** Playback that reaches the end of the last clip stops like Pause and returns to where the run began. */
    @Test
    fun playbackStopsAtTheEndOfTheLastClipAndReturnsToTheStartOfTheRun() = recordingTest {
        watching()
        playDemo()
        engine.nextTransport.positionBeats = demoLength - 1.0
        advanceTimeBy(100)
        assertEquals(PlaybackState.Playing, session.state.value.playback, "not at the end yet")
        engine.nextTransport.positionBeats = demoLength + 0.05
        advanceTimeBy(100)
        assertEquals(PlaybackState.Stopped(Beats.Zero), session.state.value.playback)
        assertFalse(session.isPlaying)
        assertEquals(1, host.releaseCount)
        assertTrue("pause" in callNames())
        assertEquals(0.0, engine.nextTransport.positionBeats, "the engine is back at the start")
    }

    @Test
    fun theReturnPointIsWherePlayWasPressed() = recordingTest {
        watching()
        openDemo()
        session.seek(Beats(6.0))
        runCurrent()
        session.play()
        runCurrent()
        engine.nextTransport.positionBeats = demoLength
        advanceTimeBy(100)
        assertEquals(PlaybackState.Stopped(Beats(6.0)), session.state.value.playback)
    }

    @Test
    fun aSeekWhilePlayingStartsANewRunFromItsTarget() = recordingTest {
        watching()
        playDemo()
        session.seek(Beats(8.0))
        runCurrent()
        engine.nextTransport.positionBeats = demoLength + 1.0
        advanceTimeBy(100)
        assertEquals(PlaybackState.Stopped(Beats(8.0)), session.state.value.playback)
    }

    @Test
    fun skipToStartAndABarStepWhilePlayingMoveTheReturnPoint() = recordingTest {
        watching()
        playDemo()
        session.stepBar(2)
        runCurrent()
        val bar = session.state.value.project!!.timeSignature.beats * 2.0
        engine.nextTransport.positionBeats = demoLength
        advanceTimeBy(100)
        assertEquals(PlaybackState.Stopped(Beats(bar)), session.state.value.playback)
        session.play()
        runCurrent()
        session.skipToStart()
        runCurrent()
        engine.nextTransport.positionBeats = demoLength
        advanceTimeBy(100)
        assertEquals(PlaybackState.Stopped(Beats.Zero), session.state.value.playback)
    }

    @Test
    fun playAtOrPastTheEndStartsFromTheBeginning() = recordingTest {
        watching()
        openDemo()
        session.seek(Beats(demoLength + 3.0))
        runCurrent()
        assertEquals(PlaybackState.Stopped(Beats(demoLength + 3.0)), session.state.value.playback)
        session.play()
        runCurrent()
        assertEquals(PlaybackState.Playing, session.state.value.playback)
        assertEquals(0.0, engine.nextTransport.positionBeats, "the run began at 00:00")
        engine.nextTransport.positionBeats = demoLength + 0.1
        advanceTimeBy(100)
        assertEquals(PlaybackState.Stopped(Beats.Zero), session.state.value.playback)
    }

    @Test
    fun playbackNeverStopsWhileATakeRecords() = recordingTest {
        watching()
        armDrums()
        session.record()
        runCurrent()
        engine.endPreRoll()
        advanceTimeBy(101)
        assertIs<RecordingState.Recording>(session.state.value.recording.phase)
        engine.nextTransport.positionBeats = demoLength + 10.0
        advanceTimeBy(500)
        assertEquals(PlaybackState.Playing, session.state.value.playback)
    }

    /** After a take ends and playback runs on, the end is the new, longer project's: past the old end, then the new one. */
    @Test
    fun afterATakeEndsPlaybackRunsToTheNewLongerEnd() = recordingTest {
        watching()
        armDrums()
        session.record()
        runCurrent()
        engine.endPreRoll()
        advanceTimeBy(101)
        assertIs<RecordingState.Recording>(session.state.value.recording.phase)
        val oldEnd = demoLength
        // The take runs past the old end, which nothing stops; it is forty seconds long, longer than the demo's last clip.
        engine.nextTransport.positionBeats = oldEnd + 40.0
        advanceTimeBy(100)
        assertEquals(PlaybackState.Playing, session.state.value.playback)
        engine.recordStopResult = TakeInfo(
            startFrames = 0L, startBeats = 0.0, frames = 40L * 48_000, channels = 1, sampleRate = 48_000,
            alignmentFrames = 0L, stopReason = TakeStopReason.User,
        )
        session.stopRecording()
        runCurrent()
        val newEnd = session.state.value.project!!.lengthBeats.value
        assertTrue(newEnd > oldEnd, "the take lengthened the project ($newEnd beats, was $oldEnd)")
        assertEquals(PlaybackState.Playing, session.state.value.playback, "the take ended and playback went on")
        // Past the old end and short of the new one: still playing.
        engine.nextTransport.positionBeats = (oldEnd + newEnd) / 2
        advanceTimeBy(100)
        assertEquals(PlaybackState.Playing, session.state.value.playback)
        // At the new end it stops and returns to where the run began.
        engine.nextTransport.positionBeats = newEnd + 0.01
        advanceTimeBy(100)
        assertEquals(PlaybackState.Stopped(Beats.Zero), session.state.value.playback)
    }

    @Test
    fun aProjectWithoutClipsNeverStops() = recordingTest {
        val empty = demo.copy(tracks = demo.tracks.map { it.copy(clips = persistentListOf()) }.toPersistentList())
        assertEquals(Beats.Zero, empty.lengthBeats)
        val emptySession = newSession(FakeProjectRepository(initial = listOf(empty)), END_WATCH_INTERVAL_MS)
        emptySession.start()
        runCurrent()
        emptySession.open(empty.id)
        runCurrent()
        emptySession.play()
        runCurrent()
        engine.nextTransport.positionBeats = 500.0
        advanceTimeBy(500)
        assertEquals(PlaybackState.Playing, emptySession.state.value.playback)
    }

    /**
     * The check reads the live length: a slower tempo makes clips that keep their own speed span fewer beats, so the
     * end comes earlier (the demo's clips follow the tempo since contracts/clip-tempo.md, so the switch goes off
     * first).
     */
    @Test
    fun anEditThatShortensTheProjectMovesTheEnd() = recordingTest {
        watching()
        playDemo()
        val before = demoLength
        engine.nextTransport.positionBeats = before - 0.01
        for (clip in session.state.value.project!!.tracks.flatMap { it.clips }) assertNull(session.edit(SetFollowsTempo(clip.id, false)))
        assertNull(session.edit(SetTempo(Tempo(60))))
        val after = session.state.value.project!!.lengthBeats.value
        assertTrue(after < before, "the project got shorter in beats")
        engine.nextTransport.positionBeats = after + 0.01
        advanceTimeBy(100)
        assertEquals(PlaybackState.Stopped(Beats.Zero), session.state.value.playback)
    }

    @Test
    fun theMetronomeBeingOnStillStops() = recordingTest {
        watching()
        openDemo()
        session.setMetronome(true)
        session.play()
        runCurrent()
        engine.nextTransport.positionBeats = demoLength
        advanceTimeBy(100)
        assertEquals(PlaybackState.Stopped(Beats.Zero), session.state.value.playback)
    }
}
