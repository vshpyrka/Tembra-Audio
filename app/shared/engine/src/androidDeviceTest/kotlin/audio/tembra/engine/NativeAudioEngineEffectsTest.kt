package audio.tembra.engine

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
 * test recorded (SC-007). The device is muted by the run; nothing listens.
 */
class NativeAudioEngineEffectsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val engine = NativeAudioEngine(context)
    private val root = File(context.cacheDir, "effects-test-${System.nanoTime()}").apply { mkdirs() }

    @AfterTest
    fun tearDown() {
        runBlocking { engine.closeTransport() }
        root.deleteRecursively()
    }

    /** The transport open with a 220 Hz mono tone of [seconds] at peak [amplitude] on track 0, centred at unity gain. */
    private suspend fun openWithATone(seconds: Double, amplitude: Double = 0.5) {
        assertEquals(TransportOpenResult.Opened, engine.openTransport())
        val path = File(root, "tone.wav").apply {
            writeBytes(TestWav.tone(seconds, frequencyHz = TestEffects.REFERENCE_TONE_HZ, amplitude = amplitude))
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
    }
}
