package audio.tembra.engine

import audio.tembra.core.metronome.BeatLevel
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TickGrid
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AudioFormat
import audio.tembra.core.project.Beats
import audio.tembra.core.recording.TakeStopReason
import audio.tembra.core.version.SemanticVersion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The test double every Kotlin tuner and metronome test programs against (contracts/tuner-audio-kotlin.md,
 * contracts/metronome-audio-kotlin.md).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FakeAudioEngineTest {

    @Test
    fun defaultDescriptorIsAnEmptyZeroVersionEngine() {
        val descriptor = FakeAudioEngine().describe()
        assertEquals("Tembra Engine", descriptor.name)
        assertEquals(SemanticVersion(0, 0, 0), descriptor.version)
        assertEquals(emptyList(), descriptor.compiledLibraries)
        assertEquals("Tembra Engine 0.0.0 ()", descriptor.rawDescription)
    }

    @Test
    fun returnsTheConfiguredDescriptorAndCountsCalls() {
        val configured = EngineDescriptor(
            name = "Tembra Engine",
            version = SemanticVersion(9, 8, 7),
            compiledLibraries = listOf("miniaudio 0.11.25"),
            rawDescription = "Tembra Engine 9.8.7 (miniaudio 0.11.25)",
        )
        val engine = FakeAudioEngine(configured)
        assertEquals(0, engine.describeCalls)
        assertEquals(configured, engine.describe())
        assertEquals(configured, engine.describe())
        assertEquals(2, engine.describeCalls)
    }

    @Test
    fun listeningFollowsTheCalls() {
        val engine = FakeAudioEngine()
        assertEquals(AudioState.Idle, engine.audioState)
        assertEquals(AudioResult.Ok, engine.startListening())
        assertEquals(listOf("startListening"), engine.calls)
        assertEquals(AudioState.Listening, engine.audioState)
        engine.stopListening()
        assertEquals(AudioState.Idle, engine.audioState)
        assertEquals(listOf("startListening", "stopListening"), engine.calls)
    }

    @Test
    fun testSignalsAreRecordedAndMarkTheSnapshotSynthetic() {
        val engine = FakeAudioEngine()
        val signal = TestSignals.byId("e2-flat-20")!!.signal
        assertEquals(AudioResult.Ok, engine.startTestSignal(signal))
        assertEquals(listOf("startTestSignal"), engine.calls)
        assertEquals(signal, engine.lastTestSignal)
        assertEquals(AudioState.Listening, engine.audioState)
        assertTrue(engine.nextSnapshot.synthetic)
    }

    @Test
    fun tonesFollowTheCalls() {
        val engine = FakeAudioEngine()
        assertEquals(AudioResult.Ok, engine.startTone(82.41, 0))
        assertEquals(AudioState.Tone, engine.audioState)
        assertEquals(listOf("startTone(82.41, 0)"), engine.calls)
        engine.stopTone()
        assertEquals(AudioState.Idle, engine.audioState)
        assertEquals(listOf("startTone(82.41, 0)", "stopTone"), engine.calls)
    }

    @Test
    fun readPitchCopiesTheScriptedSnapshotAndCountsHeartbeats() {
        val engine = FakeAudioEngine()
        engine.nextSnapshot.apply {
            sequence = 42L
            state = AudioState.Listening
            sampleRate = 48000
            frequencyHz = 83.37f
            clarity = 0.9f
            inputPeak = 0.4f
            inputLevelDb = -42.5f
            gateOpen = false
            hasPitch = true
        }
        val snapshot = PitchSnapshot()
        engine.readPitch(snapshot)
        assertEquals(42L, snapshot.sequence)
        assertEquals(AudioState.Listening, snapshot.state)
        assertEquals(48000, snapshot.sampleRate)
        assertEquals(83.37f, snapshot.frequencyHz)
        assertEquals(0.9f, snapshot.clarity)
        assertEquals(0.4f, snapshot.inputPeak)
        assertEquals(-42.5f, snapshot.inputLevelDb)
        assertEquals(false, snapshot.gateOpen)
        assertTrue(snapshot.hasPitch)
        assertEquals(1, engine.readCount)
        engine.readPitch(snapshot)
        assertEquals(2, engine.readCount)
    }

    @Test
    fun aFreshSnapshotRestsAtTheFloorLevelWithTheGateOpen() {
        val snapshot = PitchSnapshot()
        assertEquals(-120f, snapshot.inputLevelDb)
        assertTrue(snapshot.gateOpen)
    }

    @Test
    fun theNoiseGateIsRecordedWithItsValueAndChangesNoState() {
        val engine = FakeAudioEngine()
        assertNull(engine.noiseGateDb)
        assertEquals(AudioResult.Ok, engine.setNoiseGate(-50f))
        assertEquals(-50f, engine.noiseGateDb)
        assertEquals(AudioResult.Ok, engine.setNoiseGate(null))
        assertNull(engine.noiseGateDb)
        assertEquals(listOf("setNoiseGate(-50.0)", "setNoiseGate(off)"), engine.calls)
        assertEquals(AudioState.Idle, engine.audioState)
    }

    @Test
    fun samplesGetIncreasingHandlesAndPlayAsTones() {
        val engine = FakeAudioEngine()
        val first = engine.loadSample(byteArrayOf(1))
        val second = engine.loadSample(byteArrayOf(1, 2))
        assertNotNull(first)
        assertNotNull(second)
        assertTrue(second.id > first.id)
        assertNull(engine.loadSample(ByteArray(0)))
        assertEquals(AudioResult.Ok, engine.playSample(first, loop = true))
        assertEquals(AudioState.Tone, engine.audioState)
        assertEquals("playSample(${first.id}, true)", engine.calls.last())
        engine.stopTone()
        engine.unloadSample(first)
        assertEquals("unloadSample", engine.calls.last())
    }

    @Test
    fun aScriptedFailureLeavesTheStateUnchanged() {
        val engine = FakeAudioEngine()
        engine.failNextStart = AudioResult.Error(-2)
        assertEquals(AudioResult.Error(-2), engine.startListening())
        assertEquals(AudioState.Idle, engine.audioState)
        assertEquals(AudioResult.Ok, engine.startListening())
        assertEquals(AudioState.Listening, engine.audioState)
    }

    @Test
    fun theWatchdogDropsToIdle() {
        val engine = FakeAudioEngine()
        engine.startListening()
        engine.simulateWatchdog()
        assertEquals(AudioState.Idle, engine.audioState)
    }

    @Test
    fun emittedEventsReachASubscriber() = runTest {
        val engine = FakeAudioEngine()
        val received = async { engine.events.first() }
        runCurrent()
        engine.emit(AudioEvent.Interrupted)
        assertEquals(AudioEvent.Interrupted, received.await())
    }

    @Test
    fun setGridAndSelectSoundAreRecorded() {
        val engine = FakeAudioEngine()
        val levels = listOf(ClickLevel.Accent, ClickLevel.Click, ClickLevel.Click, ClickLevel.Click, ClickLevel.Sub)
        assertEquals(AudioResult.Ok, engine.setGrid(MetronomeGrid(Tempo(120), 4, levels)))
        assertEquals(AudioResult.Ok, engine.selectSound(ClickSoundId.Rim808))
        assertEquals(listOf("setGrid(bpm=120, ticks=4, levels=ACCCS)", "selectSound(Rim808)"), engine.calls)
    }

    @Test
    fun loadCustomSoundReturnsTheScriptedResultAndRecordsThePath() {
        val engine = FakeAudioEngine()
        assertTrue(engine.loadCustomSound("/x.wav") is CustomSoundResult.Loaded)
        engine.customSoundResult = CustomSoundResult.Silent
        assertEquals(CustomSoundResult.Silent, engine.loadCustomSound("/y.wav"))
        engine.unloadCustomSound()
        assertEquals(listOf("loadCustomSound(/x.wav)", "loadCustomSound(/y.wav)", "unloadCustomSound"), engine.calls)
    }

    @Test
    fun aPerPathResultOverridesTheScriptedOne() {
        val engine = FakeAudioEngine()
        engine.customSoundResults["/staged.wav"] = CustomSoundResult.NotWav
        assertEquals(CustomSoundResult.NotWav, engine.loadCustomSound("/staged.wav"))
        assertTrue(engine.loadCustomSound("/kept.wav") is CustomSoundResult.Loaded)
    }

    @Test
    fun theMetronomeFollowsTheCalls() {
        val engine = FakeAudioEngine()
        assertEquals(AudioResult.Ok, engine.startMetronome())
        assertEquals(AudioState.Metronome, engine.audioState)
        engine.stopMetronome()
        assertEquals(AudioState.Idle, engine.audioState)
        assertEquals(listOf("startMetronome", "stopMetronome"), engine.calls)
    }

    @Test
    fun aScriptedFailureAppliesToTheMetronomeStart() {
        val engine = FakeAudioEngine()
        engine.failNextStart = AudioResult.Error(-2)
        assertEquals(AudioResult.Error(-2), engine.startMetronome())
        assertEquals(AudioState.Idle, engine.audioState)
        assertNull(engine.failNextStart)
        assertEquals(AudioResult.Ok, engine.startMetronome())
        assertEquals(AudioState.Metronome, engine.audioState)
    }

    @Test
    fun previewClickIsRecordedAndSoundsAsATone() {
        val engine = FakeAudioEngine()
        assertEquals(AudioResult.Ok, engine.previewClick())
        assertEquals(listOf("previewClick(Click)"), engine.calls)
        assertEquals(AudioState.Tone, engine.audioState)
    }

    @Test
    fun aPreviewEndsOnItsOwnOrWithTheMetronomeStop() {
        val engine = FakeAudioEngine()
        engine.previewClick()
        engine.endPreview()
        assertEquals(AudioState.Idle, engine.audioState)
        engine.previewClick(ClickLevel.Accent)
        engine.stopMetronome()
        assertEquals(AudioState.Idle, engine.audioState)
        assertEquals(listOf("previewClick(Click)", "previewClick(Accent)", "stopMetronome"), engine.calls)
    }

    @Test
    fun endPreviewLeavesAToneSounding() {
        val engine = FakeAudioEngine()
        engine.startTone(82.41, 0)
        engine.endPreview()
        engine.stopMetronome()
        assertEquals(AudioState.Tone, engine.audioState)
    }

    @Test
    fun readTickCopiesTheScriptedTick() {
        val engine = FakeAudioEngine()
        engine.nextTick.apply {
            tickIndex = 7L
            beatIndex = 2
            level = ClickLevel.Accent
            audibleInNanos = -3_000_000L
            beatPeriodNanos = 500_000_000L
            running = true
            sampleRate = 48000
        }
        val snapshot = TickSnapshot()
        engine.readTick(snapshot)
        assertEquals(7L, snapshot.tickIndex)
        assertEquals(2, snapshot.beatIndex)
        assertEquals(ClickLevel.Accent, snapshot.level)
        assertEquals(-3_000_000L, snapshot.audibleInNanos)
        assertEquals(500_000_000L, snapshot.beatPeriodNanos)
        assertTrue(snapshot.running)
        assertEquals(48000, snapshot.sampleRate)
    }

    @Test
    fun reportedOutputLatencyIsRecorded() {
        val engine = FakeAudioEngine()
        engine.reportOutputLatencyNanos(5_000_000)
        assertEquals(listOf("reportOutputLatencyNanos(5000000)"), engine.calls)
    }

    @Test
    fun anOutputRouteLossReachesASubscriber() = runTest {
        val engine = FakeAudioEngine()
        val received = async { engine.events.first() }
        runCurrent()
        engine.emit(AudioEvent.OutputRouteLost)
        assertEquals(AudioEvent.OutputRouteLost, received.await())
    }

    @Test
    fun aGridMapsTheDomainLevels() {
        val grid = MetronomeGrid.from(
            TickGrid(
                2,
                listOf(
                    BeatLevel.Accent,
                    BeatLevel.Sub,
                    BeatLevel.Click,
                    BeatLevel.Sub,
                ),
            ),
            Tempo(96),
        )
        assertEquals(MetronomeGrid(Tempo(96), 2, listOf(ClickLevel.Accent, ClickLevel.Sub, ClickLevel.Click, ClickLevel.Sub)), grid)
    }

    // --- Transport (feature 009, contracts/timeline-audio-kotlin.md) -------------------------------------------------

    @Test
    fun transportOpensFromIdleAndClosesBackToIdle() = runTest {
        val engine = FakeAudioEngine()
        assertEquals(TransportOpenResult.Opened, engine.openTransport())
        assertEquals(AudioState.Transport, engine.audioState)
        engine.closeTransport()
        assertEquals(AudioState.Idle, engine.audioState)
        assertEquals(listOf("openTransport", "closeTransport"), engine.calls)
    }

    @Test
    fun transportIsRefusedWhileAnotherStreamRunsAndWhenTheDeviceFails() = runTest {
        val engine = FakeAudioEngine()
        engine.startMetronome()
        assertEquals(TransportOpenResult.Busy(AudioState.Metronome), engine.openTransport())
        engine.stopMetronome()
        engine.failNextStart = AudioResult.Error(-2)
        assertEquals(TransportOpenResult.DeviceFailed, engine.openTransport())
        assertEquals(AudioState.Idle, engine.audioState)
    }

    @Test
    fun everyTransportCallIsRecordedWithItsArguments() = runTest {
        val engine = FakeAudioEngine()
        engine.openTransport()
        val opened = engine.openClipSource("/p/audio/abc.wav") as ClipSourceResult.Opened
        engine.setTempo(Tempo(124), TimeSignature.FourFour)
        engine.setMaster(0.8f)
        engine.setArrangement(
            ArrangementSnapshot(
                tracks = listOf(TrackRender(1f, true), TrackRender(0.5f, false)),
                clips = listOf(ClipRender(0, opened.handle, 0.0, 0L, 48000L, 48000)),
            ),
        )
        engine.setTrack(1, 0.5f, false)
        engine.setMetronome(true)
        assertEquals(PlayResult.Started, engine.play())
        engine.seek(16.0.let(::Beats))
        engine.pause()
        engine.closeClipSource(opened.handle)
        engine.closeTransport()
        assertEquals(
            listOf(
                "openTransport", "openClipSource(/p/audio/abc.wav)", "setTempo(124, 4/4)", "setMaster(0.8)",
                "setArrangement(tracks=2,clips=1)", "setTrack(1,0.5,false)", "setMetronome(true)", "play", "seek(16.0)", "pause",
                "closeClipSource(1)", "closeTransport",
            ),
            engine.calls,
        )
        assertEquals(2, engine.lastArrangement?.tracks?.size)
    }

    @Test
    fun inspectAndClipSourcesFollowTheScript() = runTest {
        val engine = FakeAudioEngine()
        val flac = AudioInfo(AudioFormat.Flac, channels = 1, sampleRate = 44100, frames = 44100)
        engine.inspectResults["/a.flac"] = flac
        engine.inspectResults["/bad.txt"] = null
        engine.clipSourceFailures += "/gone.wav"
        assertEquals(flac, engine.inspect("/a.flac"))
        assertNull(engine.inspect("/bad.txt"))
        assertEquals(AudioFormat.Wav, engine.inspect("/unknown.wav")?.format)
        assertEquals(ClipSourceResult.Undecodable, engine.openClipSource("/gone.wav"))
        assertEquals(ClipSourceResult.Undecodable, engine.openClipSource("/bad.txt"))
        val opened = engine.openClipSource("/a.flac") as ClipSourceResult.Opened
        assertEquals(flac, opened.info)
        assertEquals("/a.flac" to flac, engine.openClipSources[opened.handle.id])
    }

    @Test
    fun aScriptedPlayFailureIsReturnedOnceAndLeavesTheTransportStopped() = runTest {
        val engine = FakeAudioEngine()
        engine.openTransport()
        engine.failNextPlay = PlayResult.Failed(-2)
        assertEquals(PlayResult.Failed(-2), engine.play())
        assertTrue(!engine.transportPlaying)
        assertEquals(PlayResult.Started, engine.play())
        assertTrue(engine.transportPlaying)
    }

    @Test
    fun playIsRefusedWithoutAnOpenTransport() = runTest {
        val engine = FakeAudioEngine()
        assertEquals(PlayResult.Failed(-1), engine.play())
    }

    @Test
    fun readTransportCopiesTheScriptedSnapshotAndCounts() = runTest {
        val engine = FakeAudioEngine()
        engine.nextTransport.positionBeats = 3.5
        engine.nextTransport.audiblePositionSeconds = 1.75
        engine.nextTransport.sampleRate = 48000
        val into = TransportSnapshot()
        engine.readTransport(into)
        engine.readTransport(into)
        assertEquals(3.5, into.positionBeats)
        assertEquals(1.75, into.audiblePositionSeconds)
        assertEquals(48000, into.sampleRate)
        assertEquals(2, engine.readTransportCount)
    }

    // --- Capture (feature 010, contracts/engine-c-abi-v7.md "Kotlin seam") -------------------------------------------

    @Test
    fun armNeedsTheTransportAndReportsTheScriptedResult() = runTest {
        val engine = FakeAudioEngine()
        assertEquals(ArmResult.NotTransport, engine.arm(1))
        engine.openTransport()
        engine.armResult = ArmResult.InputUnavailable
        assertEquals(ArmResult.InputUnavailable, engine.arm(1))
        assertTrue(!engine.armed)
        engine.armResult = ArmResult.Armed(channels = 2, sampleRate = 44100)
        assertEquals(ArmResult.Armed(2, 44100), engine.arm(2))
        assertTrue(engine.armed)
        val capture = CaptureSnapshot()
        engine.readCapture(capture)
        assertTrue(capture.armed)
        assertEquals(2, capture.inputChannels)
        assertEquals(44100, capture.sampleRate)
        engine.disarm()
        assertTrue(!engine.armed)
        engine.readCapture(capture)
        assertTrue(!capture.armed)
        assertEquals(listOf("arm(1)", "openTransport", "arm(1)", "arm(2)", "disarm"), engine.calls)
    }

    @Test
    fun recordStartWritesTheTakeThroughTheWriterAndStopReturnsTheScriptedInfo() = runTest {
        val engine = FakeAudioEngine()
        engine.openTransport()
        engine.arm(1)
        val written = mutableListOf<String>()
        engine.takeWriter = { path -> written += path }
        val config = RecordConfig.of("/p/audio/.take-1.wav", trackIndex = 0, countInBeats = 4, sampleRate = 48000)
        assertEquals(RecordStartResult.Started, engine.recordStart(config))
        assertEquals(listOf("/p/audio/.take-1.wav"), written)
        assertTrue(engine.takeRunning)
        assertEquals(RecordStartResult.TakeRunning, engine.recordStart(config))
        val capture = CaptureSnapshot()
        engine.readCapture(capture)
        assertTrue(capture.preRoll)
        assertTrue(!capture.recording)
        val transport = TransportSnapshot()
        engine.readTransport(transport)
        assertEquals(4, transport.countInBeatsLeft)
        assertTrue(transport.playing)
        engine.endPreRoll()
        engine.readCapture(capture)
        assertTrue(capture.recording)
        engine.readTransport(transport)
        assertEquals(-1, transport.countInBeatsLeft)
        assertTrue(transport.recording)
        val info = engine.recordStop()
        assertEquals(2L * 48000, info.frames)
        assertEquals(1, info.channels)
        assertEquals(TakeStopReason.User, info.stopReason)
        assertTrue(!engine.takeRunning)
        engine.recordStopResult = TakeInfo(0, 0.0, 0, 1, 48000, 0, TakeStopReason.User)
        engine.recordStart(config)
        assertTrue(engine.recordStop().discarded)
        assertEquals(30L * 60 * 48000, config.maxFrames)
        assertEquals(50L * 1024 * 1024, config.minFreeBytes)
    }

    @Test
    fun recordStartIsRefusedWithoutAnArmAndCancelEndsThePreRoll() = runTest {
        val engine = FakeAudioEngine()
        engine.openTransport()
        val config = RecordConfig.of("/p/audio/.take-2.wav", 0, 0, 48000)
        assertEquals(RecordStartResult.NotArmed, engine.recordStart(config))
        engine.arm(1)
        assertEquals(RecordStartResult.Started, engine.recordStart(config))
        engine.recordCancel()
        assertTrue(!engine.takeRunning)
        assertTrue(!engine.transportPlaying)
        assertTrue(engine.calls.last() == "recordCancel")
    }

    @Test
    fun anEngineEndedTakeCarriesItsReasonIntoTheInfo() = runTest {
        val engine = FakeAudioEngine()
        engine.openTransport()
        engine.arm(1)
        engine.recordStart(RecordConfig.of("/p/audio/.take-3.wav", 0, 0, 48000))
        engine.endTake(TakeStopReason.DiskFull)
        val capture = CaptureSnapshot()
        engine.readCapture(capture)
        assertTrue(!capture.recording)
        assertEquals(TakeStopReason.DiskFull, capture.stopReason)
        assertEquals(TakeStopReason.DiskFull, engine.recordStop().stopReason)
        engine.readCapture(capture)
        assertEquals(TakeStopReason.User, capture.stopReason)
    }

    @Test
    fun readCaptureCopiesTheScriptedSnapshotAndReadPeaksServesTheScript() = runTest {
        val engine = FakeAudioEngine()
        engine.nextCapture.peak[0] = 0.5f
        engine.nextCapture.clipped = true
        engine.nextCapture.framesCaptured = 4800
        val into = CaptureSnapshot()
        engine.readCapture(into)
        engine.readCapture(into)
        assertEquals(0.5f, into.peak[0])
        assertTrue(into.clipped)
        assertEquals(4800L, into.framesCaptured)
        assertEquals(0.1, into.framesCapturedSeconds.takeIf { into.sampleRate > 0 } ?: 0.1)
        assertEquals(2, engine.readCaptureCount)
        engine.resetClip()
        engine.readCapture(into)
        assertTrue(!into.clipped)
        val buckets = PeakBuckets(capacity = 8)
        assertEquals(5L, engine.readPeaks(5, buckets))
        assertEquals(0, buckets.count)
        engine.scriptedPeaks = { from, out ->
            out.count = 2
            out.min[0] = -10; out.max[0] = 10; out.min[2] = -20; out.max[2] = 20
            out.firstIndex = from
            out.nextIndex = from + 2
            from + 2
        }
        assertEquals(7L, engine.readPeaks(5, buckets))
        assertEquals(2, buckets.count)
        assertEquals(20.toByte(), buckets.max[2])
        assertEquals(5L, buckets.firstIndex)
        assertTrue(engine.calls.contains("resetClip"))
    }

    @Test
    fun monitorAndFreeBytesFollowTheScript() = runTest {
        val engine = FakeAudioEngine()
        engine.openTransport()
        engine.setMonitor(true, 0)
        val capture = CaptureSnapshot()
        engine.readCapture(capture)
        assertTrue(!capture.monitoring)  // nothing armed
        engine.arm(1)
        engine.setMonitor(true, 0)
        engine.readCapture(capture)
        assertTrue(capture.monitoring)
        engine.freeBytesResult = 123L
        assertEquals(123L, engine.freeBytes("/any"))
        assertEquals(listOf("openTransport", "setMonitor(true,0)", "arm(1)", "setMonitor(true,0)"), engine.calls)
    }

    @Test
    fun buildOverviewRunsTheWriterAndReportsItsAnswer() = runTest {
        val engine = FakeAudioEngine()
        val written = mutableListOf<String>()
        engine.overviewWriter = { path -> written += path; path.endsWith(".peaks") }
        assertTrue(engine.buildOverview("/a.wav", "/cache/a.peaks"))
        assertTrue(!engine.buildOverview("/a.wav", "/cache/a.bad"))
        assertEquals(listOf("/cache/a.peaks", "/cache/a.bad"), written)
        assertEquals(listOf("buildOverview(/a.wav)", "buildOverview(/a.wav)"), engine.calls)
    }

    // --- The mixer (feature 012, contracts/engine-c-abi-v8.md "Kotlin seam"; T021) --------------------------------------

    @Test
    fun theMixerCallsAreRecordedAndThePansKept() {
        val engine = FakeAudioEngine()
        engine.setPan(1, -0.35f)
        engine.setMetering(true)
        engine.resetMixClip(MixSnapshot.MASTER_INDEX)
        engine.setMetering(false)
        assertEquals(listOf("setPan(1,-0.35)", "setMetering(true)", "resetMixClip(64)", "setMetering(false)"), engine.calls)
        assertEquals(-0.35f, engine.pans[1])
        assertEquals(0f, engine.pans[0])
        assertTrue(!engine.metering)
    }

    @Test
    fun readMixFollowsTheScriptWhileMeteringIsOnAndIsClearedOtherwise() {
        val engine = FakeAudioEngine()
        engine.scriptedMix = { block, into ->
            into.trackCount = 2
            into.peak[0] = 0.5f
            into.rms[1] = 0.25f
            into.masterPeak[0] = 0.9f
            into.clipMask = if (block >= 2) 1L else 0L
            into.masterClipped = true
        }
        val snapshot = MixSnapshot()
        engine.readMix(snapshot)
        assertTrue(!snapshot.metering)  // metering off: zeros, whatever the script says
        assertEquals(0f, snapshot.peak[0])
        engine.setMetering(true)
        engine.readMix(snapshot)
        assertTrue(snapshot.metering)
        assertEquals(1L, snapshot.block)
        assertEquals(2, snapshot.trackCount)
        assertEquals(0.5f, snapshot.peak[0])
        assertEquals(0.25f, snapshot.rms[1])
        assertEquals(0.9f, snapshot.masterPeak[0])
        assertTrue(!snapshot.clipped(0))
        assertTrue(snapshot.masterClipped)
        engine.readMix(snapshot)
        assertEquals(2L, snapshot.block)
        assertTrue(snapshot.clipped(0))
        assertEquals(3, engine.readMixCount)
        engine.setMetering(false)
        engine.readMix(snapshot)
        assertTrue(!snapshot.metering)
        assertEquals(0L, snapshot.clipMask)
    }

    @Test
    fun theSnapshotConvertsLevelsToDecibelsWithAFloorAndCopies() {
        val snapshot = MixSnapshot()
        snapshot.trackCount = 1
        snapshot.peak[0] = 0.5f
        snapshot.rms[1] = 0.1f
        snapshot.masterPeak[1] = 1f
        assertTrue(kotlin.math.abs(snapshot.peakDb(0, 0) + 6.02f) < 0.01f)
        assertTrue(kotlin.math.abs(snapshot.rmsDb(0, 1) + 20f) < 0.01f)
        assertEquals(0f, snapshot.masterPeakDb(1))
        assertEquals(MixSnapshot.SILENCE_DB, snapshot.peakDb(0, 1))
        assertEquals(MixSnapshot.SILENCE_DB, snapshot.masterRmsDb(0))
        val copy = MixSnapshot()
        copy.copyFrom(snapshot)
        assertEquals(1, copy.trackCount)
        assertEquals(0.5f, copy.peak[0])
        assertEquals(0.1f, copy.rms[1])
        assertEquals(1f, copy.masterPeak[1])
    }

    // --- Effects (feature 013, contracts/engine-c-abi-v9.md "Kotlin seam"; T034) ----------------------------------------

    private val compressor = floatArrayOf(-18f, 4f, 10f, 150f, 6f, 0f)
    private val reverb = floatArrayOf(1.8f, 20f, 0.4f, 0.25f)

    @Test
    fun theEffectCallsAreRecordedInOrderInTheContractsFormats() {
        val engine = FakeAudioEngine()
        assertEquals(1, engine.createEffect(3, compressor, compressor.size))
        assertEquals(2, engine.createEffect(4, reverb, reverb.size))
        engine.setRack(0, intArrayOf(1, 2), 2)
        engine.setRackOn(EffectsAudio.MASTER_TARGET, false)
        engine.setEffectOn(1, false)
        engine.setEffectParam(1, 0, -18f)
        engine.setEffectParams(1, FloatArray(EffectsAudio.MAX_PARAMS), EffectsAudio.MAX_PARAMS)
        engine.watchEffect(0, 1)
        engine.setRack(0, IntArray(0), 0)
        engine.destroyEffect(1)
        assertEquals(
            listOf(
                "createEffect(3)=1", "createEffect(4)=2", "setRack(0,[1,2])", "setRackOn(64,false)", "setEffectOn(1,false)",
                "setEffectParam(1,0,-18.0)", "setEffectParams(1,n=24)", "watchEffect(0,1)", "setRack(0,[])", "destroyEffect(1)",
            ),
            engine.calls,
        )
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    @Test
    fun aRackKeepsOnlyTheFirstCountHandlesOfAReusedArray() {
        val engine = FakeAudioEngine()
        repeat(3) { engine.createEffect(3, compressor, compressor.size) }
        engine.setRack(5, intArrayOf(3, 1, 2, 0, 0, 0, 0, 0), 2)
        assertEquals("setRack(5,[3,1])", engine.calls.last())
        assertEquals(listOf(3, 1), engine.racks[5].toList())
    }

    @Test
    fun effectsKeepTheirKindSettingsAndSwitch() {
        val engine = FakeAudioEngine()
        val scratch = compressor.copyOf()
        val handle = engine.createEffect(3, scratch, scratch.size)
        val effect = assertNotNull(engine.effects[handle])
        assertEquals(3, effect.kind)
        assertTrue(effect.on)
        assertEquals(EffectsAudio.MAX_PARAMS, effect.values.size)
        assertEquals(compressor.toList(), effect.values.take(compressor.size))
        // The caller's array is copied: a reused scratch never changes what the engine holds.
        scratch[0] = 0f
        assertEquals(-18f, effect.values[0])
        engine.setEffectParam(handle, 1, 8f)
        engine.setEffectOn(handle, false)
        assertEquals(8f, effect.values[1])
        assertTrue(!effect.on)
        engine.setEffectParams(handle, floatArrayOf(-30f, 2f, 99f), 2)
        assertEquals(listOf(-30f, 2f, 10f), effect.values.take(3))  // only the first two of the three were sent
    }

    @Test
    fun racksSwitchesAndWatchSlotsFollowTheCalls() {
        val engine = FakeAudioEngine()
        val first = engine.createEffect(3, compressor, compressor.size)
        val second = engine.createEffect(4, reverb, reverb.size)
        assertEquals(EffectsAudio.MASTER_TARGET + 1, engine.racks.size)
        assertTrue(engine.racks.all { it.isEmpty() })
        assertTrue(engine.rackOn.all { it })
        engine.setRack(0, intArrayOf(first), 1)
        engine.setRack(EffectsAudio.MASTER_TARGET, intArrayOf(second), 1)
        engine.setRackOn(0, false)
        engine.watchEffect(3, first)
        assertEquals(listOf(first), engine.racks[0].toList())
        assertEquals(listOf(second), engine.racks[EffectsAudio.MASTER_TARGET].toList())
        assertTrue(!engine.rackOn[0])
        assertTrue(engine.rackOn[EffectsAudio.MASTER_TARGET])
        assertEquals(first, engine.watched[3])
        engine.watchEffect(3, 0)
        assertEquals(0, engine.watched[3])
        assertEquals(emptyList(), engine.refusedEffectCalls)
    }

    @Test
    fun aCreateTheEngineWouldRefuseReturnsZeroAndKeepsNothing() {
        val engine = FakeAudioEngine()
        assertEquals(0, engine.createEffect(9, compressor, compressor.size))  // an unknown kind
        assertEquals(0, engine.createEffect(3, compressor, compressor.size + 1))  // more values than the array holds
        assertEquals(0, engine.createEffect(3, floatArrayOf(Float.NaN), 1))  // a value that is not a number
        engine.failNextEffectCreate = true
        assertEquals(0, engine.createEffect(3, compressor, compressor.size))
        assertTrue(!engine.failNextEffectCreate)
        assertTrue(engine.effects.isEmpty())
        assertEquals(1, engine.createEffect(3, compressor, compressor.size))  // a refusal hands out no handle
        assertEquals(listOf("createEffect(9)=0", "createEffect(3)=0", "createEffect(3)=0", "createEffect(3)=0", "createEffect(3)=1"), engine.calls)
        assertEquals(engine.calls.dropLast(1), engine.refusedEffectCalls)
    }

    @Test
    fun noMoreEffectsLiveThanTheEngineHasHandles() {
        val engine = FakeAudioEngine()
        repeat(EffectsAudio.MAX_HANDLES) { assertEquals(it + 1, engine.createEffect(4, reverb, reverb.size)) }
        assertEquals(0, engine.createEffect(4, reverb, reverb.size))
        engine.destroyEffect(1)
        assertEquals(EffectsAudio.MAX_HANDLES + 1, engine.createEffect(4, reverb, reverb.size))  // room again, and a new handle
        assertEquals(listOf("createEffect(4)=0"), engine.refusedEffectCalls)
    }

    @Test
    fun destroyIsRefusedWhileARackNamesTheHandle() {
        val engine = FakeAudioEngine()
        val handle = engine.createEffect(3, compressor, compressor.size)
        engine.setRack(0, intArrayOf(handle), 1)
        engine.destroyEffect(handle)
        assertNotNull(engine.effects[handle])
        assertEquals(listOf("destroyEffect(1)"), engine.refusedEffectCalls)
        engine.setRack(0, IntArray(0), 0)
        engine.destroyEffect(handle)
        assertNull(engine.effects[handle])
        assertEquals(2, engine.createEffect(4, reverb, reverb.size))  // handles are never handed out twice
    }

    @Test
    fun callsTheEngineWouldRefuseAreRecordedAndChangeNothing() {
        val engine = FakeAudioEngine()
        val first = engine.createEffect(3, compressor, compressor.size)
        val second = engine.createEffect(4, reverb, reverb.size)
        engine.setRack(0, intArrayOf(first), 1)
        val refused = listOf(
            "setRack(1,[1])" to { engine.setRack(1, intArrayOf(first), 1) },  // another rack holds it
            "setRack(2,[2,2])" to { engine.setRack(2, intArrayOf(second, second), 2) },  // a handle twice
            "setRack(2,[7])" to { engine.setRack(2, intArrayOf(7), 1) },  // an unknown handle
            "setRack(65,[])" to { engine.setRack(65, IntArray(0), 0) },  // past the master
            "setRackOn(65,false)" to { engine.setRackOn(65, false) },
            "setEffectOn(7,false)" to { engine.setEffectOn(7, false) },
            "setEffectParam(1,24,1.0)" to { engine.setEffectParam(first, EffectsAudio.MAX_PARAMS, 1f) },  // an index past the block
            "setEffectParam(1,0,NaN)" to { engine.setEffectParam(first, 0, Float.NaN) },
            "setEffectParams(7,n=1)" to { engine.setEffectParams(7, floatArrayOf(1f), 1) },
            "setEffectParams(1,n=2)" to { engine.setEffectParams(first, floatArrayOf(1f), 2) },  // more values than the array holds
            "watchEffect(8,1)" to { engine.watchEffect(EffectLevels.SLOTS, first) },  // past the slots
            "watchEffect(0,7)" to { engine.watchEffect(0, 7) },
            "destroyEffect(7)" to { engine.destroyEffect(7) },
        )
        refused.forEach { (_, call) -> call() }
        assertEquals(refused.map { it.first }, engine.refusedEffectCalls)
        assertEquals(refused.map { it.first }, engine.calls.takeLast(refused.size))
        assertEquals(listOf(first), engine.racks[0].toList())
        assertTrue(engine.racks[1].isEmpty() && engine.racks[2].isEmpty())
        assertEquals(compressor.toList(), engine.effects.getValue(first).values.take(compressor.size))
        assertTrue(engine.effects.getValue(first).on)
        assertTrue(engine.watched.all { it == 0 })
    }

    @Test
    fun closingTheTransportDestroysEveryEffectAndClearsRacksAndSlots() = runTest {
        val engine = FakeAudioEngine()
        engine.openTransport()
        val handle = engine.createEffect(3, compressor, compressor.size)
        engine.setRack(0, intArrayOf(handle), 1)
        engine.setRackOn(0, false)
        engine.watchEffect(0, handle)
        engine.closeTransport()
        assertTrue(engine.effects.isEmpty())
        assertTrue(engine.racks.all { it.isEmpty() })
        assertTrue(engine.rackOn.all { it })
        assertTrue(engine.watched.all { it == 0 })
        engine.openTransport()
        assertEquals(2, engine.createEffect(3, compressor, compressor.size))  // a new transport's handles are new ones
    }

    @Test
    fun readEffectsFollowsTheScriptCountsItsReadsAndStaysOutOfTheCalls() {
        val engine = FakeAudioEngine()
        val levels = EffectLevels()
        levels.reductionDb[0] = -3f
        engine.readEffects(levels)
        assertEquals(0f, levels.reductionDb[0])  // no script: cleared, as while the transport is closed
        assertEquals(0L, levels.block)
        engine.scriptedEffects = { block, into ->
            into.reductionDb[0] = -6f * block
            into.inputDb[0] = -12f
            into.activeMask = 1
        }
        engine.readEffects(levels)
        assertEquals(1L, levels.block)
        assertEquals(-6f, levels.reductionDb[0])
        assertEquals(-12f, levels.inputDb[0])
        assertEquals(1, levels.activeMask)
        engine.readEffects(levels)
        assertEquals(2L, levels.block)
        assertEquals(-12f, levels.reductionDb[0])
        assertEquals(3, engine.readEffectsCount)
        assertEquals(emptyList(), engine.calls)
    }

    /** The spectrum of a watched equaliser's input (ABI revision 10, `tembra_effects_read_spectrum`; feature 013, T177). */
    @Test
    fun readSpectrumFillsTheFloorFollowsTheScriptCountsItsReadsAndStaysOutOfTheCalls() {
        val engine = FakeAudioEngine()
        val bands = FloatArray(96) { 7f }
        assertTrue(engine.readSpectrum(0, bands))
        assertTrue(bands.all { it == EffectsAudio.SPECTRUM_FLOOR_DB }, "no script: the floor, as while nothing sounds")
        engine.scriptedSpectrum = { slot, into -> into[into.lastIndex] = -6f * (slot + 1) }
        assertTrue(engine.readSpectrum(2, bands))
        assertEquals(-18f, bands.last())
        assertEquals(EffectsAudio.SPECTRUM_FLOOR_DB, bands[0], "every read starts from the floor")
        val one = FloatArray(1)
        assertTrue(engine.readSpectrum(7, one))
        assertEquals(-48f, one[0])
        assertTrue(engine.readSpectrum(0, FloatArray(EffectsAudio.SPECTRUM_MAX_BANDS)))
        assertEquals(4, engine.readSpectrumCount)
        assertEquals(emptyList(), engine.calls)
    }

    @Test
    fun readSpectrumRefusesWhatTheEngineRefusesAndLeavesTheFloor() {
        val engine = FakeAudioEngine()
        engine.scriptedSpectrum = { _, into -> into.fill(-3f) }
        val bands = FloatArray(96) { 7f }
        assertFalse(engine.readSpectrum(EffectLevels.SLOTS, bands), "a slot past the eighth")
        assertTrue(bands.all { it == EffectsAudio.SPECTRUM_FLOOR_DB })
        bands.fill(7f)
        assertFalse(engine.readSpectrum(-1, bands))
        assertTrue(bands.all { it == EffectsAudio.SPECTRUM_FLOOR_DB })
        assertFalse(engine.readSpectrum(0, FloatArray(0)), "no band asked for")
        val tooMany = FloatArray(EffectsAudio.SPECTRUM_MAX_BANDS + 1) { 7f }
        assertFalse(engine.readSpectrum(0, tooMany), "more bands than the engine gives")
        assertTrue(tooMany.all { it == EffectsAudio.SPECTRUM_FLOOR_DB })
        assertEquals(4, engine.readSpectrumCount, "a refused read is still a call")
    }

    @Test
    fun effectLevelsCopyAndClear() {
        val levels = EffectLevels()
        assertEquals(EffectLevels.SLOTS, levels.reductionDb.size)
        assertEquals(EffectLevels.SLOTS, levels.inputDb.size)
        levels.block = 9L
        levels.reductionDb[2] = -4.5f
        levels.inputDb[7] = -20f
        levels.activeMask = 0b1000_0100
        val copy = EffectLevels()
        copy.copyFrom(levels)
        assertEquals(9L, copy.block)
        assertEquals(-4.5f, copy.reductionDb[2])
        assertEquals(-20f, copy.inputDb[7])
        assertEquals(0b1000_0100, copy.activeMask)
        levels.reductionDb[2] = 0f
        assertEquals(-4.5f, copy.reductionDb[2])  // a copy of the values, not of the arrays
        copy.clear()
        assertEquals(0L, copy.block)
        assertTrue(copy.reductionDb.all { it == 0f })
        assertTrue(copy.inputDb.all { it == 0f })
        assertEquals(0, copy.activeMask)
    }
}
