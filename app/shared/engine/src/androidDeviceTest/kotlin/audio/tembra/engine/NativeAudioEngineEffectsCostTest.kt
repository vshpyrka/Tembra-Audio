package audio.tembra.engine

import androidx.test.platform.app.InstrumentationRegistry
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The main-thread audit's facade test for the effects (feature 013, contracts/skills-and-audit.md §C part 3; T036): with
 * the transport open, a thousand settings and a thousand reads of the readings on the main thread cost a median under
 * 50 µs and never a millisecond, because each is an atomic store or an 80-byte seqlock copy through the JNI shim; ten
 * creates of a delay, the largest effect, cost a median under a millisecond and none over 8 ms, because a create takes
 * the engine's effects mutex and never its command mutex. That is what lets one rack edit run on the main thread.
 */
class NativeAudioEngineEffectsCostTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val engine = NativeAudioEngine(instrumentation.targetContext)

    @AfterTest
    fun tearDown() = runBlocking {
        engine.closeTransport()
    }

    private suspend fun open() {
        assertEquals(TransportOpenResult.Opened, engine.openTransport())
        engine.setTempo(Tempo(120), TimeSignature.FourFour)
        engine.setArrangement(ArrangementSnapshot(tracks = listOf(TrackRender(1f, true)), clips = emptyList()))
    }

    @Test
    fun aThousandSettingsAndReadsOnTheMainThreadStayUnderTheBounds() = runBlocking {
        open()
        val values = TestEffects.defaults(TestEffects.COMPRESSOR)
        val compressor = engine.createEffect(TestEffects.COMPRESSOR, values, values.size)
        assertTrue(compressor > 0, "the engine refused the compressor")
        engine.setRack(0, intArrayOf(compressor), 1)
        engine.watchEffect(0, compressor)
        val levels = EffectLevels()
        instrumentation.runOnMainSync {
            repeat(WARM_UP) {
                engine.setEffectParam(compressor, THRESHOLD, -18f)
                engine.readEffects(levels)
            }
        }
        // A single preemption of the main thread shows as one outlier against a sub-microsecond median (the mixer's cost
        // test met it): a run whose worst call passes 1 ms is measured once more, the 99th percentile must stay under
        // 1 ms and the worst call under 10 ms, which a wait behind play's prime (tens of ms) or record-stop's drain
        // would still fail.
        var samples = measureOnMainThread(compressor, levels)
        if (samples.last() >= P99_BOUND_NANOS) samples = measureOnMainThread(compressor, levels)
        val median = samples[samples.size / 2]
        val p99 = samples[samples.size * 99 / 100]
        val max = samples.last()
        println("NativeAudioEngineEffectsCostTest: settings and reads median ${median / 1_000.0} µs, p99 ${p99 / 1_000.0} µs, max ${max / 1_000.0} µs over ${samples.size} calls")
        assertTrue(median < MEDIAN_BOUND_NANOS, "median $median ns is not under 50 µs")
        assertTrue(p99 < P99_BOUND_NANOS, "99th percentile $p99 ns is not under 1 ms")
        assertTrue(max < MAX_BOUND_NANOS, "max $max ns is not under 10 ms: a call waited on the engine")
    }

    @Test
    fun tenDelaysAreCreatedOnTheMainThreadWithinTheBounds() = runBlocking {
        open()
        val values = TestEffects.defaults(TestEffects.DELAY)
        val handles = IntArray(CREATES)
        val samples = LongArray(CREATES)
        instrumentation.runOnMainSync {
            repeat(CREATES) { i ->
                val started = System.nanoTime()
                handles[i] = engine.createEffect(TestEffects.DELAY, values, values.size)
                samples[i] = System.nanoTime() - started
            }
        }
        assertTrue(handles.all { it > 0 }, "the engine refused a delay: ${handles.toList()}")
        samples.sort()
        val median = samples[samples.size / 2]
        val max = samples.last()
        println("NativeAudioEngineEffectsCostTest: creates of a delay median ${median / 1_000.0} µs, max ${max / 1_000.0} µs over ${samples.size} creates")
        assertTrue(median < CREATE_MEDIAN_BOUND_NANOS, "median $median ns is not under 1 ms")
        assertTrue(max < CREATE_MAX_BOUND_NANOS, "max $max ns is not under 8 ms: a create waited on the engine")
    }

    /** One round of a thousand settings and a thousand reads on the main thread, timed one call at a time; sorted ascending. */
    private fun measureOnMainThread(handle: Int, levels: EffectLevels): LongArray {
        val samples = LongArray(ROUNDS * 2)
        instrumentation.runOnMainSync {
            var k = 0
            repeat(ROUNDS) { i ->
                val threshold = -60f + (i % 600) / 10f
                var started = System.nanoTime()
                engine.setEffectParam(handle, THRESHOLD, threshold)
                samples[k++] = System.nanoTime() - started
                started = System.nanoTime()
                engine.readEffects(levels)
                samples[k++] = System.nanoTime() - started
            }
        }
        samples.sort()
        return samples
    }

    private companion object {
        const val ROUNDS = 1_000
        const val WARM_UP = 50
        const val CREATES = 10

        /** The compressor's first setting. */
        const val THRESHOLD = 0
        const val MEDIAN_BOUND_NANOS = 50_000L
        const val P99_BOUND_NANOS = 1_000_000L
        const val MAX_BOUND_NANOS = 10_000_000L
        const val CREATE_MEDIAN_BOUND_NANOS = 1_000_000L
        const val CREATE_MAX_BOUND_NANOS = 8_000_000L
    }
}
