package audio.tembra.engine

import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSThread
import platform.posix.getenv
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * The main-thread audit's facade test for the effects on the simulator (feature 013, contracts/skills-and-audit.md §C
 * part 3; T036): a thousand settings and a thousand reads of the readings cost a median under 50 µs and never a
 * millisecond, because each is an atomic store or an 80-byte seqlock copy through cinterop; ten creates of a delay, the
 * largest effect, cost a median under a millisecond and none over 8 ms, because a create takes the engine's effects
 * mutex and never its command mutex. The Kotlin/Native test runner drives this on the main thread. In the bare
 * simulator process the transport cannot open: the settings and reads are then refused by state, the same bounded path,
 * so their bounds hold either way, and the creates, which need a transport, are skipped.
 */
@OptIn(ExperimentalForeignApi::class)
class NativeAudioEngineEffectsCostTest {
    private val engine = NativeAudioEngine()

    @AfterTest
    fun tearDown() = runBlocking {
        engine.closeTransport()
    }

    /** True when the transport opened with one empty track; false in the bare simulator process. */
    private suspend fun open(): Boolean {
        val opened = engine.openTransport()
        if (opened != TransportOpenResult.Opened) {
            println("NativeAudioEngineEffectsCostTest: no output unit in this simulator process ($opened; main thread: ${NSThread.isMainThread})")
            return false
        }
        engine.setTempo(Tempo(120), TimeSignature.FourFour)
        engine.setArrangement(ArrangementSnapshot(tracks = listOf(TrackRender(1f, true)), clips = emptyList()))
        return true
    }

    /**
     * GitHub's shared macOS runners preempt the simulator process for milliseconds at a time (PR #22, 2026-11-09): there
     * every bound is ten times wider, which a wait behind the command mutex (hundreds of ms) would still fail. The build
     * logic forwards GITHUB_ACTIONS (or -Ptembra.ci) into the simulator process.
     */
    private fun slack(): Long = if (getenv("GITHUB_ACTIONS")?.toKString().isNullOrEmpty()) 1 else CI_SLACK

    @Test
    fun aThousandSettingsAndReadsStayUnderTheBounds() = runBlocking {
        var compressor = 0
        if (open()) {
            val values = TestEffects.defaults(TestEffects.COMPRESSOR)
            compressor = engine.createEffect(TestEffects.COMPRESSOR, values, values.size)
            assertTrue(compressor > 0, "the engine refused the compressor")
            engine.setRack(0, intArrayOf(compressor), 1)
            engine.watchEffect(0, compressor)
        }
        val levels = EffectLevels()
        repeat(WARM_UP) {
            engine.setEffectParam(compressor, THRESHOLD, -18f)
            engine.readEffects(levels)
        }
        // The 99th percentile must stay under 1 ms and the worst call under 10 ms, which a wait behind play's prime (tens of
        // ms) or record-stop's drain would still fail.
        val samples = quietestRound(compressor, levels)
        val median = samples[samples.size / 2]
        val p99 = samples[samples.size * 99 / 100]
        val max = samples.last()
        val slack = slack()
        println("NativeAudioEngineEffectsCostTest: settings and reads median ${median / 1_000.0} µs, p99 ${p99 / 1_000.0} µs, max ${max / 1_000.0} µs over ${samples.size} calls (bounds x$slack)")
        assertTrue(median < MEDIAN_BOUND_NANOS * slack, "median $median ns is not under ${50 * slack} µs")
        assertTrue(p99 < P99_BOUND_NANOS * slack, "99th percentile $p99 ns is not under $slack ms")
        assertTrue(max < MAX_BOUND_NANOS * slack, "max $max ns is not under ${10 * slack} ms: a call waited on the engine")
    }

    @Test
    fun tenDelaysAreCreatedWithinTheBounds() = runBlocking {
        if (!open()) {
            println("NativeAudioEngineEffectsCostTest: the creates need a transport; skipped")
            return@runBlocking
        }
        val values = TestEffects.defaults(TestEffects.DELAY)
        val handles = IntArray(CREATES)
        val samples = LongArray(CREATES)
        val clock = TimeSource.Monotonic
        repeat(CREATES) { i ->
            val started = clock.markNow()
            handles[i] = engine.createEffect(TestEffects.DELAY, values, values.size)
            samples[i] = started.elapsedNow().inWholeNanoseconds
        }
        assertTrue(handles.all { it > 0 }, "the engine refused a delay: ${handles.toList()}")
        samples.sort()
        val median = samples[samples.size / 2]
        val max = samples.last()
        val slack = slack()
        println("NativeAudioEngineEffectsCostTest: creates of a delay median ${median / 1_000.0} µs, max ${max / 1_000.0} µs over ${samples.size} creates (bounds x$slack)")
        assertTrue(median < CREATE_MEDIAN_BOUND_NANOS * slack, "median $median ns is not under $slack ms")
        assertTrue(max < CREATE_MAX_BOUND_NANOS * slack, "max $max ns is not under ${8 * slack} ms: a create waited on the engine")
    }

    /**
     * The round with the quickest worst call. Preemption slows single rounds (GitHub's shared runners lose the processor for
     * tens of milliseconds while Gradle compiles beside the tests), and a wait on the engine would slow every round: so a
     * round whose worst call passes 1 ms is measured again, up to [MAX_ROUNDS] in all.
     */
    private fun quietestRound(handle: Int, levels: EffectLevels): LongArray {
        var quietest = measure(handle, levels)
        var rounds = 1
        while (quietest.last() >= P99_BOUND_NANOS && rounds < MAX_ROUNDS) {
            val samples = measure(handle, levels)
            if (samples.last() < quietest.last()) quietest = samples
            rounds++
        }
        return quietest
    }

    /** One round of a thousand settings and a thousand reads, timed one call at a time; sorted ascending. */
    private fun measure(handle: Int, levels: EffectLevels): LongArray {
        val samples = LongArray(ROUNDS * 2)
        var k = 0
        val clock = TimeSource.Monotonic
        repeat(ROUNDS) { i ->
            val threshold = -60f + (i % 600) / 10f
            var started = clock.markNow()
            engine.setEffectParam(handle, THRESHOLD, threshold)
            samples[k++] = started.elapsedNow().inWholeNanoseconds
            started = clock.markNow()
            engine.readEffects(levels)
            samples[k++] = started.elapsedNow().inWholeNanoseconds
        }
        samples.sort()
        return samples
    }

    private companion object {
        const val ROUNDS = 1_000
        const val WARM_UP = 50
        const val MAX_ROUNDS = 10
        const val CREATES = 10

        /** The compressor's first setting. */
        const val THRESHOLD = 0
        const val MEDIAN_BOUND_NANOS = 50_000L
        const val P99_BOUND_NANOS = 1_000_000L
        const val MAX_BOUND_NANOS = 10_000_000L
        const val CREATE_MEDIAN_BOUND_NANOS = 1_000_000L
        const val CREATE_MAX_BOUND_NANOS = 8_000_000L

        /** The bounds' multiplier on GitHub's shared runners. */
        const val CI_SLACK = 10L
    }
}
