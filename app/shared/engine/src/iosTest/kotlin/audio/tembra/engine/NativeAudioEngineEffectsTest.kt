package audio.tembra.engine

import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSThread
import platform.Foundation.dataWithBytes
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * The real engine's effects through the cinterop actual on the simulator (feature 013, contracts/engine-c-abi-v9.md
 * "Kotlin seam"; T035): with the transport open every kind is created, a tone through a compressor comes back as a
 * reduction in its watch slot, a destroy is refused while a rack names the effect, and the reference chain settles at
 * the level the host's renderer test recorded (SC-007). Since ABI revision 10 (T177): a 1 kHz tone through a watched
 * equaliser reads its highest band at 1 kHz. And the monitored input comes back as echoes through the armed track's
 * delay (T129). The bare simulator test process has no output unit (feature
 * 003): there the open reports the device error and the checks that need a transport are skipped, as the mixer test's
 * are; the simulator app and the devices run them (quickstart §4). The Mac's output is muted by the run.
 */
@OptIn(ExperimentalForeignApi::class)
class NativeAudioEngineEffectsTest {
    private val engine = NativeAudioEngine()
    private val root = NSTemporaryDirectory().trimEnd('/') + "/effects-test-${Random.nextLong()}"

    init {
        NSFileManager.defaultManager.createDirectoryAtPath(root, withIntermediateDirectories = true, attributes = null, error = null)
    }

    @AfterTest
    fun tearDown() {
        runBlocking {
            engine.disarm()
            engine.closeTransport()
        }
        NSFileManager.defaultManager.removeItemAtPath(root, error = null)
    }

    private fun wav(seconds: Double, amplitude: Double, frequencyHz: Double): String {
        val bytes = TestWav.tone(seconds, frequencyHz = frequencyHz, amplitude = amplitude)
        val path = "$root/tone.wav"
        val data = bytes.usePinned { NSData.dataWithBytes(it.addressOf(0), bytes.size.toULong()) }
        NSFileManager.defaultManager.createFileAtPath(path, contents = data, attributes = null)
        return path
    }

    /**
     * The transport open with a mono tone of [seconds] at [frequencyHz] and peak [amplitude] on track 0, centred at
     * unity gain; false in the bare simulator process, where [test] is reported as skipped.
     */
    private suspend fun openWithATone(test: String, seconds: Double, amplitude: Double = 0.5, frequencyHz: Double = TestEffects.REFERENCE_TONE_HZ): Boolean {
        val opened = engine.openTransport()
        if (opened != TransportOpenResult.Opened) {
            println("NativeAudioEngineEffectsTest: no output unit in this simulator process ($opened); $test skipped")
            return false
        }
        val tone = assertIs<ClipSourceResult.Opened>(engine.openClipSource(wav(seconds, amplitude, frequencyHz)))
        engine.setTempo(Tempo(120), TimeSignature.FourFour)
        engine.setArrangement(
            ArrangementSnapshot(
                tracks = listOf(TrackRender(1f, true)),
                clips = listOf(ClipRender(0, tone.handle, startBeats = 0.0, offsetFrames = 0, lengthFrames = tone.info.frames, sourceRate = tone.info.sampleRate)),
            ),
        )
        return true
    }

    private fun create(kind: Int, values: FloatArray): Int {
        val handle = engine.createEffect(kind, values, values.size)
        assertTrue(handle > 0, "the engine refused an effect of kind $kind")
        return handle
    }

    /** Polls the readings for up to [timeoutMillis] until [accept]; returns the last read. */
    private fun awaitLevels(timeoutMillis: Long, accept: (EffectLevels) -> Boolean): EffectLevels {
        val levels = EffectLevels()
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow().inWholeMilliseconds < timeoutMillis) {
            engine.readEffects(levels)
            if (accept(levels)) return levels
            NSThread.sleepForTimeInterval(0.005)
        }
        engine.readEffects(levels)
        return levels
    }

    /** Polls slot [slot]'s spectrum every 20 ms for up to [timeoutMillis] until [accept]; returns the last read. */
    private fun awaitSpectrum(slot: Int, timeoutMillis: Long, accept: (FloatArray) -> Boolean): FloatArray {
        val bands = FloatArray(TestEffects.SPECTRUM_BANDS)
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow().inWholeMilliseconds < timeoutMillis) {
            assertTrue(engine.readSpectrum(slot, bands), "the engine refused the read of slot $slot")
            if (accept(bands)) return bands
            NSThread.sleepForTimeInterval(0.02)
        }
        assertTrue(engine.readSpectrum(slot, bands))
        return bands
    }

    /** The loudest peaks of a stretch: the armed track's meter (either side, after its rack and strip) and the device's input itself. */
    private class Heard(val track: Float, val input: Float) {
        override fun toString() = "track $track, input $input"
    }

    /** What track [track]'s meter and the input's own meter show over [millis], read every 10 ms. */
    private fun listen(track: Int, millis: Long): Heard {
        val mix = MixSnapshot()
        val capture = CaptureSnapshot()
        var loudest = 0f
        var input = 0f
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow().inWholeMilliseconds < millis) {
            engine.readMix(mix)
            engine.readCapture(capture)
            loudest = maxOf(loudest, mix.peak[track * 2], mix.peak[track * 2 + 1])
            input = maxOf(input, capture.peak[0], capture.peak[1])
            NSThread.sleepForTimeInterval(0.01)
        }
        return Heard(loudest, input)
    }

    /** Without a transport the engine refuses by state: a create answers 0, the other calls are harmless, the read is zeros. The seam holds in every process. */
    @Test
    fun withoutATransportACreateIsRefusedAndTheReadIsZeros() {
        val values = TestEffects.defaults(TestEffects.COMPRESSOR)
        assertEquals(0, engine.createEffect(TestEffects.COMPRESSOR, values, values.size))
        engine.setRack(0, IntArray(0), 0)
        engine.setRackOn(EffectsAudio.MASTER_TARGET, false)
        engine.setEffectOn(1, false)
        engine.setEffectParam(1, 0, -18f)
        engine.setEffectParams(1, values, values.size)
        engine.watchEffect(0, 1)
        engine.destroyEffect(1)
        val levels = EffectLevels().apply {
            block = 7L
            reductionDb[0] = -3f
            inputDb[0] = -9f
            activeMask = 1
        }
        engine.readEffects(levels)
        assertEquals(0L, levels.block)
        assertTrue(levels.reductionDb.all { it == 0f }, "reduction ${levels.reductionDb.toList()}")
        assertTrue(levels.inputDb.all { it == 0f }, "input ${levels.inputDb.toList()}")
        assertEquals(0, levels.activeMask)
    }

    /** The spectrum's read through the seam in any state: the floor without a transport, and what the engine refuses. Holds in every process. */
    @Test
    fun theSpectrumReadsTheFloorWithoutATransportAndRefusesASlotOrACountOutOfRange() {
        val bands = FloatArray(TestEffects.SPECTRUM_BANDS) { 7f }
        assertTrue(engine.readSpectrum(0, bands), "no transport is not a refusal")
        assertTrue(bands.all { it == EffectsAudio.SPECTRUM_FLOOR_DB }, "bands ${bands.toList()}")
        val one = FloatArray(1) { 7f }
        assertTrue(engine.readSpectrum(EffectLevels.SLOTS - 1, one))
        assertEquals(EffectsAudio.SPECTRUM_FLOOR_DB, one[0])
        assertTrue(engine.readSpectrum(0, FloatArray(EffectsAudio.SPECTRUM_MAX_BANDS)))
        for (slot in listOf(EffectLevels.SLOTS, -1)) {
            bands.fill(7f)
            assertFalse(engine.readSpectrum(slot, bands), "slot $slot")
            assertTrue(bands.all { it == EffectsAudio.SPECTRUM_FLOOR_DB }, "a refused read leaves the floor (slot $slot)")
        }
        assertFalse(engine.readSpectrum(0, FloatArray(0)), "no band asked for")
        val tooMany = FloatArray(EffectsAudio.SPECTRUM_MAX_BANDS + 1) { 7f }
        assertFalse(engine.readSpectrum(0, tooMany), "more bands than the engine gives")
        assertTrue(tooMany.all { it == EffectsAudio.SPECTRUM_FLOOR_DB })
    }

    @Test
    fun everyKindIsCreatedWithTheTransportOpen() = runBlocking {
        if (!openWithATone("the creates", seconds = 1.0)) return@runBlocking
        val handles = TestEffects.KINDS.map { kind -> create(kind, TestEffects.defaults(kind)) }
        assertEquals(handles.size, handles.toSet().size, "the handles $handles are not five different ones")
        // No value sent: every setting takes its default.
        val bare = TestEffects.KINDS.map { kind -> create(kind, FloatArray(0)) }
        assertEquals(0, engine.createEffect(0, FloatArray(0), 0), "an unknown kind was created")
        val oneTooMany = TestEffects.defaults(TestEffects.REVERB) + 0f
        assertEquals(0, engine.createEffect(TestEffects.REVERB, oneTooMany, oneTooMany.size), "a count above the kind's settings was accepted")
        (handles + bare).forEach { assertEquals(OK, engine.destroyEffectResult(it), "handle $it") }
    }

    @Test
    fun aToneThroughACompressorReadsItsReductionWithinHalfASecond() = runBlocking {
        if (!openWithATone("the compressor's readings", seconds = 4.0)) return@runBlocking
        val compressor = create(TestEffects.COMPRESSOR, TestEffects.compressor(thresholdDb = -30f))
        engine.setRack(0, intArrayOf(compressor), 1)
        engine.watchEffect(0, compressor)
        assertEquals(PlayResult.Started, engine.play())
        val levels = awaitLevels(timeoutMillis = 500) { it.reductionDb[0] < -1f }
        engine.pause()
        // The tone peaks at −6 dB, 24 dB over the threshold: at ratio 4 the compressor settles near 18 dB of reduction.
        assertTrue(levels.reductionDb[0] < -1f, "slot 0 reads ${levels.reductionDb[0]} dB of reduction 500 ms after play")
        assertTrue(levels.activeMask and 1 == 1, "slot 0 is not marked as sounding (mask ${levels.activeMask})")
        assertTrue(levels.inputDb[0] > -20f && levels.inputDb[0] <= 0f, "slot 0 reads an input peak of ${levels.inputDb[0]} dB for a −6 dB tone")
        assertTrue(levels.block > 0L, "block ${levels.block}")
        assertEquals(0f, levels.reductionDb[1], "an empty slot reads zeros")
        assertEquals(0, levels.activeMask and 0b10, "an empty slot is not marked")
    }

    @Test
    fun destroyIsRefusedWhileRackedAndSucceedsOnceTheRackIsEmpty() = runBlocking {
        if (!openWithATone("the refused destroy", seconds = 1.0)) return@runBlocking
        val compressor = create(TestEffects.COMPRESSOR, TestEffects.defaults(TestEffects.COMPRESSOR))
        engine.setRack(0, intArrayOf(compressor), 1)
        assertEquals(STATE_REFUSED, engine.destroyEffectResult(compressor), "destroyed while track 0's rack names it")
        engine.setRack(0, IntArray(0), 0)
        assertEquals(OK, engine.destroyEffectResult(compressor), "refused although no rack names it")
        assertEquals(ARGUMENT_REFUSED, engine.destroyEffectResult(compressor), "a destroyed handle is still known")
    }

    /**
     * ABI revision 10 (T177, spec FR-073): the callback hands the sound that enters a watched equaliser to the host,
     * and the read works its spectrum out on this thread: a 1 kHz tone peaks in the band that holds 1 kHz, at the
     * tone's level, with nothing two octaves away; a compressor's slot and an empty one read the floor; a pause
     * sinks the picture.
     */
    @Test
    fun aOneKilohertzToneThroughAWatchedEqualiserReadsItsHighestBandAtOneKilohertz() = runBlocking {
        if (!openWithATone("the equaliser's spectrum", seconds = 6.0, frequencyHz = TestEffects.SPECTRUM_TONE_HZ)) return@runBlocking
        val equaliser = create(TestEffects.EQ, TestEffects.defaults(TestEffects.EQ))
        val compressor = create(TestEffects.COMPRESSOR, TestEffects.defaults(TestEffects.COMPRESSOR))
        engine.setRack(0, intArrayOf(equaliser, compressor), 2)
        engine.watchEffect(0, equaliser)
        engine.watchEffect(1, compressor)
        val tone = TestEffects.spectrumBandOf(TestEffects.SPECTRUM_TONE_HZ)
        assertEquals(54, tone)
        val stopped = FloatArray(TestEffects.SPECTRUM_BANDS)
        assertTrue(engine.readSpectrum(0, stopped))
        assertTrue(stopped.all { it == EffectsAudio.SPECTRUM_FLOOR_DB }, "nothing passes the rack before play: ${stopped.toList()}")

        assertEquals(PlayResult.Started, engine.play())
        // A window is the latest 4 096 samples: after 85 ms at 48 kHz it holds the tone alone.
        val bands = awaitSpectrum(slot = 0, timeoutMillis = 2_000) { TestEffects.loudestBand(it) == tone && it[tone] > TestEffects.SPECTRUM_TONE_DB - 2f }
        val costStarted = TimeSource.Monotonic.markNow()
        repeat(COST_READS) { engine.readSpectrum(0, stopped) }
        val costMicros = costStarted.elapsedNow().inWholeMicroseconds / COST_READS
        val other = FloatArray(TestEffects.SPECTRUM_BANDS)
        assertTrue(engine.readSpectrum(1, other))
        val empty = FloatArray(TestEffects.SPECTRUM_BANDS)
        assertTrue(engine.readSpectrum(2, empty))
        engine.pause()
        println("NativeAudioEngineEffectsTest: readSpectrum $costMicros us a read of $COST_READS; 1 kHz reads ${bands[tone]} dB in band $tone")

        assertEquals(tone, TestEffects.loudestBand(bands), "the loudest band of a 1 kHz tone: ${bands.toList()}")
        // The tone is half of full scale, −6.02 dB; between two bins the window reads up to 1.42 dB less.
        assertTrue(bands[tone] in (TestEffects.SPECTRUM_TONE_DB - 1.6f)..(TestEffects.SPECTRUM_TONE_DB + 0.2f), "1 kHz reads ${bands[tone]} dB for a −6 dB tone")
        for (octavesAway in listOf(250.0, 4_000.0)) {
            val band = TestEffects.spectrumBandOf(octavesAway)
            assertTrue(bands[band] <= bands[tone] - 40f, "$octavesAway Hz reads ${bands[band]} dB beside ${bands[tone]} dB at 1 kHz")
        }
        assertTrue(bands.all { it >= EffectsAudio.SPECTRUM_FLOOR_DB && it <= 0.5f }, "bands ${bands.toList()}")
        assertTrue(other.all { it == EffectsAudio.SPECTRUM_FLOOR_DB }, "a compressor's slot has no spectrum: ${other.toList()}")
        assertTrue(empty.all { it == EffectsAudio.SPECTRUM_FLOOR_DB }, "an empty slot has none")
        assertTrue(costMicros < 2_000L, "one read took $costMicros us: too much for thirty a second")

        // Paused: the rack is no longer processed, the callback hands over one window of zeros, the picture sinks.
        val sunk = awaitSpectrum(slot = 0, timeoutMillis = 1_000) { all -> all.all { it == EffectsAudio.SPECTRUM_FLOOR_DB } }
        assertTrue(sunk.all { it == EffectsAudio.SPECTRUM_FLOOR_DB }, "the spectrum stands still after the pause: ${sunk.toList()}")
    }

    /**
     * T129 (spec FR-054; contracts/engine-c-abi-v9.md, renderer rules 3 and 7): the monitored input joins the armed
     * track before its rack, so with a delay on that track what came in comes back as echoes after the input has
     * stopped, and the track's meter shows them. The engine has no synthetic input for the transport (the tuner's
     * test signals feed another path), so the device's own input is the sound, as in the recording test: the room's
     * noise is enough, and where the input cannot open or is digital silence while the delay listens (the input's
     * own meter is read beside the track's to tell) the check is reported as skipped. The transport stays stopped
     * throughout: the armed track's rack works on the input alone. The same steps with the same delay run on the
     * host against a scripted input: `engine/tests/monitored_echoes_test.cpp`.
     */
    @Test
    fun theMonitoredInputComesBackAsEchoesThroughTheArmedTracksDelay() = runBlocking {
        val opened = engine.openTransport()
        if (opened != TransportOpenResult.Opened) {
            println("NativeAudioEngineEffectsTest: no output unit in this simulator process ($opened); the monitored input's echoes skipped")
            return@runBlocking
        }
        engine.setTempo(Tempo(120), TimeSignature.FourFour)
        engine.setArrangement(ArrangementSnapshot(tracks = listOf(TrackRender(1f, true)), clips = emptyList()))
        engine.setMetering(true)
        val armed = engine.arm(1)
        if (armed !is ArmResult.Armed) {
            println("NativeAudioEngineEffectsTest: the input does not open here ($armed); the monitored input's echoes skipped")
            return@runBlocking
        }
        val capture = CaptureSnapshot()
        val arming = TimeSource.Monotonic.markNow()
        while (arming.elapsedNow().inWholeMilliseconds < 5_000) {
            engine.readCapture(capture)
            if (capture.armed) break
            NSThread.sleepForTimeInterval(0.01)
        }
        assertTrue(capture.armed, "the capture snapshot never reported armed")

        // No effect on the track: it sounds while the input is monitored and is silent once the input has stopped.
        engine.setMonitor(true, 0)
        val plain = listen(track = 0, millis = 800)
        engine.setMonitor(false, 0)
        if (plain.input == 0f) {
            println("NativeAudioEngineEffectsTest: the input is digital silence here, nothing to echo ($plain); the monitored input's echoes skipped")
            return@runBlocking
        }
        assertTrue(plain.track > 0f, "the monitored input does not reach the armed track's meter ($plain)")
        NSThread.sleepForTimeInterval(AFTER_THE_INPUT_SECONDS)
        val stopped = listen(track = 0, millis = 600)
        assertEquals(0f, stopped.track, "the armed track still reads a level after its input stopped, without an effect ($stopped)")

        // The same with a delay: the echoes of what came in are still on the meter after the input has stopped.
        val delay = create(TestEffects.DELAY, TestEffects.echoes)
        engine.setRack(0, intArrayOf(delay), 1)
        engine.setMonitor(true, 0)
        val through = listen(track = 0, millis = 1_200)
        engine.setMonitor(false, 0)
        NSThread.sleepForTimeInterval(AFTER_THE_INPUT_SECONDS)
        val echoes = listen(track = 0, millis = 1_000)
        val heard = "without an effect: $plain, then $stopped; through the delay: $through; after the input stopped: $echoes; " +
            "broken blocks ${engine.audioHealth()?.brokenOutput}"
        println("NativeAudioEngineEffectsTest: monitored input, $heard")
        if (through.input == 0f) {
            println("NativeAudioEngineEffectsTest: the input fell to digital silence before the delay could hear it; the monitored input's echoes skipped")
            return@runBlocking
        }
        assertTrue(through.track > 0f, "the monitored input does not reach the armed track's meter through its delay ($heard)")
        assertTrue(echoes.track > 0f, "no echo on the armed track's meter after the input stopped ($heard)")
    }

    @Test
    fun theReferenceChainSettlesAtTheHostsLevel() = runBlocking {
        assertFalse(
            REFERENCE_CHAIN_RMS_DB.isNaN(),
            "the host's reference has not been recorded: copy REFERENCE_CHAIN_RMS_DB from engine/tests/effects_renderer_test.cpp into both NativeAudioEngineEffectsTest files",
        )
        if (!openWithATone("the reference chain", seconds = 8.0, amplitude = TestEffects.REFERENCE_TONE_PEAK)) return@runBlocking
        val chain = TestEffects.referenceChain.map { (kind, values) -> create(kind, values) }
        engine.setRack(0, chain.toIntArray(), chain.size)
        engine.setMetering(true)
        assertEquals(PlayResult.Started, engine.play())
        NSThread.sleepForTimeInterval(SETTLE_SECONDS)
        val mix = MixSnapshot()
        engine.readMix(mix)
        engine.pause()
        assertTrue(mix.metering, "the meters are off")
        val level = mix.rmsDb(0, LEFT)
        assertTrue(
            abs(level - REFERENCE_CHAIN_RMS_DB) <= REFERENCE_TOLERANCE_DB,
            "track 0 reads $level dB rms on the left after 5 s; the host's reference is $REFERENCE_CHAIN_RMS_DB dB",
        )
    }

    private companion object {
        /**
         * The steady level of the reference chain, the left side of track 0's 300 ms rms meter in dBFS after 5 s: the
         * constant of the same name that the Catch2 case "the reference chain reaches a steady level after 5 s:
         * REFERENCE_CHAIN_RMS_DB" of `engine/tests/effects_renderer_test.cpp` prints and holds (T026), copied here and
         * into the device's test. That case builds the chain this test builds (the same tone, track and presets) and
         * measured −19.1559 to −19.1561 dBFS in blocks of 96 to 1024 frames, the same from 4.5 s to 5.5 s; copy it
         * again whenever it changes there (−17.63 until T173, 2026-11-24, when the compressor's detector began to
         * follow the tone's peaks: −19.19; −19.16 since its release is the gain's whole way back).
         */
        const val REFERENCE_CHAIN_RMS_DB: Float = -19.16f
        const val REFERENCE_TOLERANCE_DB = 0.1f
        const val SETTLE_SECONDS = 5.0
        const val LEFT = 0

        /** `TEMBRA_OK`, `TEMBRA_ERR_STATE` and `TEMBRA_ERR_ARGUMENT`. */
        const val OK = 0
        const val STATE_REFUSED = -1
        const val ARGUMENT_REFUSED = -3

        /** The reads the spectrum's cost is averaged over (T177). */
        const val COST_READS = 100

        /**
         * How long after monitoring stops the armed track's meter is looked at (T129): past the input's 5 ms fade and
         * the meter's 64 ms window, so a level then is what the track's rack still gives.
         */
        const val AFTER_THE_INPUT_SECONDS = 0.3
    }
}
