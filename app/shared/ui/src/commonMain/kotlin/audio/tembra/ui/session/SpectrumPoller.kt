package audio.tembra.ui.session

import audio.tembra.engine.EffectLevels
import audio.tembra.engine.EffectsAudio
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Keeps the bands of [SpectrumTelemetry] fresh (feature 013, T177; spec FR-076: the spectrum is worked out off the
 * audio callback, at most thirty times a second, and a card that does not sound costs nothing). The session tells it
 * which watch slots name an equaliser the open transport holds ([watch]); while there is one, a single loop reads
 * each such slot from the engine every [PERIOD_MILLIS] on [readDispatcher] and swaps the bands in on the session's
 * thread, where [read] copies them for the draw phase.
 *
 * `kotlin-concurrency-and-flow`: one launch site, named `spectrumPolling`, on the session's [scope]; it starts with
 * the first equaliser's slot and is cancelled with the last, so nothing runs while no equaliser is watched or the
 * transport is closed, and nothing is launched by a constructor. Not a `StateFlow`: thirty readings a second are
 * telemetry, read in the draw phase (Constitution II).
 *
 * Threads. Everything here is the session's thread but the engine read itself, which runs on [readDispatcher] while
 * the loop is suspended in `withContext`: it writes arrays that only the loop's own coroutine holds (`spare`), and
 * the swap into [latest] happens after it has returned, back on the session's thread. So the draw phase never sees a
 * half-written array and no lock or atomic is needed. A read still in flight when its loop is cancelled finishes
 * into arrays nobody will look at: the next loop makes its own.
 *
 * The reads do not go to the engine's serial dispatcher: there they would queue behind a long command (a play's
 * prime, a record-stop's drain), which is exactly what the engine's read is built never to wait for.
 */
internal class SpectrumPoller(
    private val audio: EffectsAudio,
    private val readDispatcher: CoroutineDispatcher,
    private val scope: CoroutineScope,
    private val clock: TimeSource,
) : SpectrumTelemetry {

    /** Per slot, the bands the draw phase copies; null while the slot has none. */
    private val latest = arrayOfNulls<FloatArray>(EffectLevels.SLOTS)

    /** Bit `n`: slot `n` names an equaliser the open transport holds. */
    private var slots = 0

    /** Counts each slot's watches, so a reading asked for one watch is never shown for the next. */
    private val epoch = IntArray(EffectLevels.SLOTS)

    private var job: Job? = null

    /** When the engine was last asked, by any loop: two reads are never closer than [PERIOD_MILLIS]. */
    private var lastRead: TimeMark? = null

    /**
     * The slots to read from now on, as a mask; 0 while no equaliser is watched or the transport is closed. A slot
     * that leaves the mask loses its bands at once, and the loop runs exactly while the mask is not empty.
     */
    fun watch(mask: Int) {
        if (mask == slots) return
        val changed = slots xor mask
        slots = mask
        for (slot in latest.indices) {
            if (changed and (1 shl slot) == 0) continue
            epoch[slot]++
            latest[slot] = null
        }
        if (mask == 0) {
            job?.cancel()
            job = null
        } else if (job?.isActive != true) {
            job = scope.launch(CoroutineName("spectrumPolling")) { poll() }
        }
    }

    override fun read(slot: Int, into: FloatArray): Boolean {
        val bands = if (slot in latest.indices) latest[slot] else null
        if (bands == null) {
            into.fill(SpectrumTelemetry.FLOOR_DB)
            return false
        }
        val shared = minOf(bands.size, into.size)
        bands.copyInto(into, endIndex = shared)
        if (shared < into.size) into.fill(SpectrumTelemetry.FLOOR_DB, fromIndex = shared)
        return true
    }

    private suspend fun poll() {
        // This loop's own arrays: the engine fills them on the read dispatcher, and one of them becomes a slot's
        // latest only once the read is back.
        val spare = Array(EffectLevels.SLOTS) { FloatArray(SpectrumTelemetry.BANDS) }
        val answered = BooleanArray(EffectLevels.SLOTS)
        val asked = IntArray(EffectLevels.SLOTS)
        // A loop that starts right after another ended (a card closed and opened again) waits out the period first.
        val sinceLast = lastRead?.elapsedNow()?.inWholeMilliseconds
        if (sinceLast != null && sinceLast < PERIOD_MILLIS) delay(PERIOD_MILLIS - sinceLast)
        while (true) {
            val reading = slots
            epoch.copyInto(asked)
            lastRead = clock.markNow()
            withContext(readDispatcher) {
                for (slot in spare.indices) {
                    if (reading and (1 shl slot) != 0) answered[slot] = audio.readSpectrum(slot, spare[slot])
                }
            }
            for (slot in spare.indices) {
                if (reading and (1 shl slot) == 0 || epoch[slot] != asked[slot]) continue  // not asked, or its watch ended meanwhile
                if (!answered[slot]) {
                    latest[slot] = null
                    continue
                }
                val shown = latest[slot]
                latest[slot] = spare[slot]
                spare[slot] = shown ?: FloatArray(SpectrumTelemetry.BANDS)
            }
            delay(PERIOD_MILLIS)
        }
    }

    companion object {
        /** Between two reads of the engine: 29.4 a second, the "at most thirty" of spec FR-076 in whole milliseconds. */
        const val PERIOD_MILLIS = 34L
    }
}
