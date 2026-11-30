package audio.tembra.engine

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.platform.app.InstrumentationRegistry
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The real engine's effects through the JNI actual (feature 013, contracts/engine-c-abi-v9.md "Kotlin seam"; T035): with
 * the transport open every kind is created, a tone through a compressor comes back as a reduction in its watch slot, a
 * destroy is refused while a rack names the effect, and the reference chain settles at the level the host's renderer
 * test recorded (SC-007). Since ABI revision 10 (T177): a 1 kHz tone through a watched equaliser reads its highest
 * band at 1 kHz. And the monitored input comes back as echoes through the armed track's delay (T129). The device is
 * muted by the run; nothing listens.
 */
class NativeAudioEngineEffectsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val engine = NativeAudioEngine(context)
    private val root = File(context.cacheDir, "effects-test-${System.nanoTime()}").apply { mkdirs() }
    private var foreground: Activity? = null

    @AfterTest
    fun tearDown() {
        runBlocking {
            engine.disarm()
            engine.closeTransport()
        }
        root.deleteRecursively()
        foreground?.finish()
    }

    /** The transport open with a mono tone of [seconds] at [frequencyHz] and peak [amplitude] on track 0, centred at unity gain. */
    private suspend fun openWithATone(seconds: Double, amplitude: Double = 0.5, frequencyHz: Double = TestEffects.REFERENCE_TONE_HZ) {
        assertEquals(TransportOpenResult.Opened, engine.openTransport())
        val path = File(root, "tone.wav").apply {
            writeBytes(TestWav.tone(seconds, frequencyHz = frequencyHz, amplitude = amplitude))
        }.path
        val tone = assertIs<ClipSourceResult.Opened>(engine.openClipSource(path))
        engine.setTempo(Tempo(120), TimeSignature.FourFour)
        engine.setArrangement(
            ArrangementSnapshot(
                tracks = listOf(TrackRender(1f, true)),
                clips = listOf(ClipRender(0, tone.handle, startBeats = 0.0, offsetFrames = 0, lengthFrames = tone.info.frames, sourceRate = tone.info.sampleRate)),
            ),
        )
    }

    private fun create(kind: Int, values: FloatArray): Int {
        val handle = engine.createEffect(kind, values, values.size)
        assertTrue(handle > 0, "the engine refused an effect of kind $kind")
        return handle
    }

    /** Polls the readings for up to [timeoutMillis] until [accept]; returns the last read. */
    private fun awaitLevels(timeoutMillis: Long, accept: (EffectLevels) -> Boolean): EffectLevels {
        val levels = EffectLevels()
        val started = System.nanoTime()
        while (System.nanoTime() - started < timeoutMillis * 1_000_000L) {
            engine.readEffects(levels)
            if (accept(levels)) return levels
            Thread.sleep(5)
        }
        engine.readEffects(levels)
        return levels
    }

    /** Polls slot [slot]'s spectrum every 20 ms for up to [timeoutMillis] until [accept]; returns the last read. */
    private fun awaitSpectrum(slot: Int, timeoutMillis: Long, accept: (FloatArray) -> Boolean): FloatArray {
        val bands = FloatArray(TestEffects.SPECTRUM_BANDS)
        val started = System.nanoTime()
        while (System.nanoTime() - started < timeoutMillis * 1_000_000L) {
            assertTrue(engine.readSpectrum(slot, bands), "the engine refused the read of slot $slot")
            if (accept(bands)) return bands
            Thread.sleep(20)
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
        val started = System.nanoTime()
        while (System.nanoTime() - started < millis * 1_000_000L) {
            engine.readMix(mix)
            engine.readCapture(capture)
            loudest = maxOf(loudest, mix.peak[track * 2], mix.peak[track * 2 + 1])
            input = maxOf(input, capture.peak[0], capture.peak[1])
            Thread.sleep(10)
        }
        return Heard(loudest, input)
    }

    /**
     * Capture needs a foreground process and the microphone (the recording test says why): the activity is finished
     * and the input closed by [tearDown]. A platform that refuses the grant (ColorOS) is named and skipped.
     */
    private fun foregroundWithTheMicrophone() {
        foreground = instrumentation.startActivitySync(Intent(instrumentation.context, ForegroundActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return
        try {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        } catch (refused: SecurityException) {
            throw org.junit.AssumptionViolatedException("the platform refuses the runtime grant: ${refused.message}")
        }
        assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.RECORD_AUDIO), "RECORD_AUDIO is needed on this device")
    }

    /** Without a transport the engine refuses by state: a create answers 0, the other calls are harmless, the read is zeros. */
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

    /** The spectrum's read through the seam in any state: the floor without a transport, and what the engine refuses. */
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
        openWithATone(seconds = 1.0)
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
        openWithATone(seconds = 4.0)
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
        openWithATone(seconds = 1.0)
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
        openWithATone(seconds = 6.0, frequencyHz = TestEffects.SPECTRUM_TONE_HZ)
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
        val costNanos = System.nanoTime().let { before ->
            repeat(COST_READS) { engine.readSpectrum(0, stopped) }
            (System.nanoTime() - before) / COST_READS
        }
        val other = FloatArray(TestEffects.SPECTRUM_BANDS)
        assertTrue(engine.readSpectrum(1, other))
        val empty = FloatArray(TestEffects.SPECTRUM_BANDS)
        assertTrue(engine.readSpectrum(2, empty))
        engine.pause()
        android.util.Log.i("TembraEffectsTest", "readSpectrum: ${costNanos / 1_000} us a read of $COST_READS; 1 kHz reads ${bands[tone]} dB in band $tone")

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
        assertTrue(costNanos < 2_000_000L, "one read took ${costNanos / 1_000} us: too much for thirty a second")

        // Paused: the rack is no longer processed, the callback hands over one window of zeros, the picture sinks.
        val sunk = awaitSpectrum(slot = 0, timeoutMillis = 1_000) { all -> all.all { it == EffectsAudio.SPECTRUM_FLOOR_DB } }
        assertTrue(sunk.all { it == EffectsAudio.SPECTRUM_FLOOR_DB }, "the spectrum stands still after the pause: ${sunk.toList()}")
    }

    /**
     * T129 (spec FR-054; contracts/engine-c-abi-v9.md, renderer rules 3 and 7): the monitored input joins the armed
     * track before its rack, so with a delay on that track what came in comes back as echoes after the input has
     * stopped, and the track's meter shows them. The engine has no synthetic input for the transport (the tuner's
     * test signals feed another path), so the device's own microphone is the input, as in the recording test: the
     * room's noise is sound enough, and a device whose input is digital silence while the delay listens has nothing
     * to echo and is named and skipped (the input's own meter is read beside the track's to tell). The transport
     * stays stopped throughout: the armed track's rack works on the input alone. The same steps with the same delay
     * run on the host against a scripted input: `engine/tests/monitored_echoes_test.cpp`.
     */
    @Test
    fun theMonitoredInputComesBackAsEchoesThroughTheArmedTracksDelay() = runBlocking {
        foregroundWithTheMicrophone()
        assertEquals(TransportOpenResult.Opened, engine.openTransport())
        engine.setTempo(Tempo(120), TimeSignature.FourFour)
        engine.setArrangement(ArrangementSnapshot(tracks = listOf(TrackRender(1f, true)), clips = emptyList()))
        engine.setMetering(true)
        assertIs<ArmResult.Armed>(engine.arm(1))
        val capture = CaptureSnapshot()
        val armedBy = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < armedBy) {
            engine.readCapture(capture)
            if (capture.armed) break
            Thread.sleep(10)
        }
        assertTrue(capture.armed, "the capture snapshot never reported armed")

        // No effect on the track: it sounds while the input is monitored and is silent once the input has stopped.
        engine.setMonitor(true, 0)
        val plain = listen(track = 0, millis = 800)
        engine.setMonitor(false, 0)
        if (plain.input == 0f) {
            android.util.Log.i("TembraEffectsTest", "monitored input: digital silence at the input ($plain); skipped")
            throw org.junit.AssumptionViolatedException("the input is digital silence on this device, nothing to echo ($plain)")
        }
        assertTrue(plain.track > 0f, "the monitored input does not reach the armed track's meter ($plain)")
        Thread.sleep(AFTER_THE_INPUT_MILLIS)
        val stopped = listen(track = 0, millis = 600)
        assertEquals(0f, stopped.track, "the armed track still reads a level $AFTER_THE_INPUT_MILLIS ms after its input stopped, without an effect ($stopped)")

        // The same with a delay: the echoes of what came in are still on the meter after the input has stopped.
        val delay = create(TestEffects.DELAY, TestEffects.echoes)
        engine.setRack(0, intArrayOf(delay), 1)
        engine.setMonitor(true, 0)
        val through = listen(track = 0, millis = 1_200)
        engine.setMonitor(false, 0)
        Thread.sleep(AFTER_THE_INPUT_MILLIS)
        val echoes = listen(track = 0, millis = 1_000)
        val heard = "without an effect: $plain, then $stopped; through the delay: $through; after the input stopped: $echoes; " +
            "broken blocks ${engine.audioHealth()?.brokenOutput}"
        android.util.Log.i("TembraEffectsTest", "monitored input, $heard")
        if (through.input == 0f) throw org.junit.AssumptionViolatedException("the input fell to digital silence before the delay could hear it ($heard)")
        assertTrue(through.track > 0f, "the monitored input does not reach the armed track's meter through its delay ($heard)")
        assertTrue(echoes.track > 0f, "no echo on the armed track's meter after the input stopped ($heard)")
    }

    @Test
    fun theReferenceChainSettlesAtTheHostsLevel() = runBlocking {
        assertFalse(
            REFERENCE_CHAIN_RMS_DB.isNaN(),
            "the host's reference has not been recorded: copy REFERENCE_CHAIN_RMS_DB from engine/tests/effects_renderer_test.cpp into both NativeAudioEngineEffectsTest files",
        )
        openWithATone(seconds = 8.0, amplitude = TestEffects.REFERENCE_TONE_PEAK)
        val chain = TestEffects.referenceChain.map { (kind, values) -> create(kind, values) }
        engine.setRack(0, chain.toIntArray(), chain.size)
        engine.setMetering(true)
        assertEquals(PlayResult.Started, engine.play())
        Thread.sleep(SETTLE_MILLIS)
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
         * into the simulator's test. That case builds the chain this test builds (the same tone, track and presets)
         * and measured −19.1559 to −19.1561 dBFS in blocks of 96 to 1024 frames, the same from 4.5 s to 5.5 s; copy
         * it again whenever it changes there (−17.63 until T173, 2026-11-24, when the compressor's detector began to
         * follow the tone's peaks: −19.19; −19.16 since its release is the gain's whole way back).
         */
        const val REFERENCE_CHAIN_RMS_DB: Float = -19.16f
        const val REFERENCE_TOLERANCE_DB = 0.1f
        const val SETTLE_MILLIS = 5_000L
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
        const val AFTER_THE_INPUT_MILLIS = 300L
    }
}
