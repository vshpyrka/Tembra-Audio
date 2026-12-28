package audio.tembra.ui.session

import audio.tembra.engine.AutomationAudio
import audio.tembra.engine.AutomationSnapshot
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The automation interval that ends at the engine's word (feature 015, spec FR-029; contracts/perf-instrumentation.md
 * "Emitters"), made in measurement builds only: the session creates one when `PerfBuild.PERF_ENABLED` and none
 * otherwise, so a release build never reads the automation's state for it.
 *
 * `automation.editToSound` runs from a curve published by [AutomationAudio.setAutomation] (a point added, moved,
 * bent or removed, a curve switched or cleared) to the callback playing the table that carries it: the engine counts
 * the tables it publishes, and `applied` is the newest one a block has taken.
 *
 * The interval is a `PerfTrace.animation`, opened on the caller's thread at the call and closed by a poll of
 * [AutomationAudio.readAutomation] on [dispatcher], a host dispatcher, never the main thread, once a period of the
 * display and only while the interval is open. One interval is open at a time (Android pairs an async section's begin
 * and end by name), so a curve sent before the one before it is played is not measured: a dragged point opens the next
 * interval with the first frame after the answer. An interval the engine never answers ends after [GIVE_UP_MS], or at
 * [close] when the transport goes.
 *
 * The state has one reader at a time, as the engine asks: the caller's thread while no poll runs (the one reading
 * that tells which table carries the curve), the poll from its launch until its coroutine has finished.
 *
 * `kotlin-concurrency-and-flow`: the poll is launched in the session's [scope], at one named site, and ended by its
 * answer, its bound or [close]; the class keeps its job to tell a running poll from a finished one and to end it.
 */
internal class AutomationAckWatcher(
    private val automation: AutomationAudio,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    /** Where the interval goes: `PerfTrace.animation` in the app, a recording double in tests. */
    private val interval: suspend (PerfSection, suspend () -> Unit) -> Unit = { section, wait ->
        PerfTrace.animation(section) { wait() }
    },
) {
    /** The poll of the interval opened last; finished once the interval has closed. */
    private var open: Job? = null

    /** The caller's reading of the tables right after a curve was sent; one snapshot, read on the caller's thread only. */
    private val told = AutomationSnapshot()

    /**
     * A curve was just sent by [AutomationAudio.setAutomation], which has published its table before it returned: the
     * newest table the engine counts is the one that carries it. Nothing opens when no table waits for the callback,
     * which is a curve the engine refused or published nothing for, or a block that took the table already.
     */
    fun curvePublished() {
        // Not while a poll runs, a closed one that has not left its last reading included: it is the state's reader.
        if (open?.isCompleted == false) return
        automation.readAutomation(told)
        val table = told.published
        if (told.applied >= table) return
        open = watch(table)
    }

    /** The transport closed or is closing: no answer will come, so an open interval ends now. */
    fun close() {
        open?.cancel()
    }

    /**
     * Opens the interval at once, on the caller's thread (the launch is undispatched up to its first wait), and polls
     * on [dispatcher] until the callback plays [table] or a later one, which carries the same curve.
     */
    private fun watch(table: Int): Job = scope.launch(dispatcher + CoroutineName("watchAutomationAck"), start = CoroutineStart.UNDISPATCHED) {
        val seen = AutomationSnapshot()
        interval(PerfSection.AUTOMATION_EDIT_TO_SOUND) {
            withTimeoutOrNull(GIVE_UP_MS) {
                delay(POLL_MS)
                automation.readAutomation(seen)
                while (seen.applied < table) {
                    delay(POLL_MS)
                    automation.readAutomation(seen)
                }
            }
        }
    }

    companion object {
        /** The poll's period while an interval is open: once a frame at 60 Hz (contracts/perf-instrumentation.md). */
        const val POLL_MS = 16L

        /** How long an interval waits for an answer before it ends without one. */
        const val GIVE_UP_MS = 2_000L
    }
}
