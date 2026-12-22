package audio.tembra.ui.session

import audio.tembra.core.project.PaintHit
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.SetKit
import audio.tembra.engine.DrumsAudio
import audio.tembra.engine.DrumsSnapshot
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
 * The three drum intervals that end at the engine's word (feature 014, US9; contracts/perf-instrumentation.md
 * "Sections"), made in measurement builds only: the session creates one when `PerfBuild.PERF_ENABLED` and none
 * otherwise, so a release build never reads the drums' state for it.
 *
 * - `engine.padToSound`: from a sound sent to the engine (a tap on a pad, or the audition of a hit, which takes the same
 *   path) to `triggersServed` rising, the callback having started it.
 * - `pads.kitChange`: from a kit's choice to the callback playing the table that carries it (`tableVersion`).
 * - `engine.editToSound`: from a step's change while the project plays to the same acknowledgement of its table.
 *
 * Each interval is a `PerfTrace.animation`, opened on the caller's thread at the call and closed by a 1 ms poll of
 * [DrumsAudio.readDrums] on [dispatcher], a host dispatcher, never the main thread. One interval of a section is open at
 * a time (Android pairs an async section's begin and end by name), so a second tap before the first is served is not
 * measured. An interval the engine never answers ends after [GIVE_UP_MS], or at [close] when the transport goes.
 *
 * `kotlin-concurrency-and-flow`: the polls are launched in the session's [scope], at one named site, and ended by
 * their answer, their bound or [close]; the class keeps the job of each section to tell an open interval from a
 * finished one and to end them all.
 */
internal class DrumsAckWatcher(
    private val drums: DrumsAudio,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    /** Whether the project plays: a step's change while stopped is not on its way to the ear. */
    private val playing: () -> Boolean,
    /** Where an interval goes: `PerfTrace.animation` in the app, a recording double in tests. */
    private val interval: suspend (PerfSection, suspend () -> Unit) -> Unit = { section, wait ->
        PerfTrace.animation(section) { wait() }
    },
) {
    private val open = mutableMapOf<PerfSection, Job>()

    /** The caller's reading of the count before a sound is sent; one snapshot, read on the caller's thread only. */
    private val before = DrumsSnapshot()

    /** A sound is about to be sent to the engine: called before the send, so the count read here does not yet hold it. */
    fun padPressed() {
        if (isOpen(PerfSection.ENGINE_PAD_TO_SOUND)) return
        drums.readDrums(before)
        val served = before.triggersServed
        watch(PerfSection.ENGINE_PAD_TO_SOUND) { it.triggersServed > served }
    }

    /** The table of [version] was sent for [edit]; a kit's choice, and a step's change while playing, wait for it. */
    fun tableSent(edit: ProjectEdit, version: Int) {
        val section = when (edit) {
            is SetKit -> PerfSection.PADS_KIT_CHANGE
            is SetHit, is PaintHit -> if (playing()) PerfSection.ENGINE_EDIT_TO_SOUND else return
            else -> return // the rest of the table's edits are not measured
        }
        if (isOpen(section)) return
        watch(section) { it.tableVersion >= version }
    }

    /** The transport closed or is closing: no answer will come, so every open interval ends now. */
    fun close() {
        for (job in open.values) job.cancel()
        open.clear()
    }

    private fun isOpen(section: PerfSection): Boolean = open[section]?.isActive == true

    /**
     * Opens [section]'s interval at once, on the caller's thread (the launch is undispatched up to its first wait), and
     * polls on [dispatcher] until [answered] says the callback acted on it.
     */
    private fun watch(section: PerfSection, answered: (DrumsSnapshot) -> Boolean) {
        open[section] = scope.launch(dispatcher + CoroutineName("watchDrumsAck"), start = CoroutineStart.UNDISPATCHED) {
            val seen = DrumsSnapshot()
            interval(section) {
                withTimeoutOrNull(GIVE_UP_MS) {
                    delay(POLL_MS)
                    drums.readDrums(seen)
                    while (!answered(seen)) {
                        delay(POLL_MS)
                        drums.readDrums(seen)
                    }
                }
            }
        }
    }

    companion object {
        /** The poll's period while an interval is open (contracts/perf-instrumentation.md). */
        const val POLL_MS = 1L

        /** How long an interval waits for an answer before it ends without one. */
        const val GIVE_UP_MS = 2_000L
    }
}
