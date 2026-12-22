package audio.tembra.engine

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel

/**
 * The drums half of the engine (feature 014, contracts/engine-c-abi-v12.md "Kotlin seam", ABI revision 12): the seam
 * the project session keeps the drum tracks of the open project in step through. The seam speaks the domain's types;
 * the facades translate them to the engine's indices.
 *
 * The kits are the engine's: 32 one-shots loaded once and kept for its own life, whatever transport is open. The
 * table is the open transport's, as the arrangement is: every drum track's kit, swing and sound settings and every
 * pattern clip with its packed steps. Nothing here runs on the audio callback, which reads the table through a triple
 * buffer and the taps through a fifo at its next block.
 */
interface DrumsAudio {
    /**
     * Decodes one sound of one kit from the bytes of a WAV file and keeps it for the engine's own life; a second load
     * of a sound the engine holds changes nothing and answers true, so a voice that sounds it never loses its sample.
     * Returns false when the engine refuses the file (no PCM WAV, empty, or longer than six seconds).
     *
     * Suspends: the decode and the resampling to the engine's rate take about a millisecond a sound, 32 of them at a
     * project's opening, so the facades run it on [EngineDispatchers.blocking]. It takes no lock the callback takes.
     */
    suspend fun loadDrumSound(kit: DrumKit, sound: DrumSound, wav: ByteArray): Boolean

    /**
     * Publishes the drums of the open project; null removes them. Transport state only: nothing while no transport is
     * open. With [withNextArrangement] the table takes effect together with the arrangement set next, so a change of
     * the tracks' order never plays a drum track at another track's place for a block.
     *
     * One thread at a time, in practice the session's main thread, as [TimelineAudio.setArrangement]: the facades fill
     * one reused copy of the engine's struct. The engine checks the table and copies it (52 KB) into its triple
     * buffer, well under a millisecond, and refuses it as a whole, publishing nothing, when a value is outside its
     * bounds.
     */
    fun setDrums(table: DrumTable?, withNextArrangement: Boolean = false)

    /**
     * Plays one sound of the drum track at arrangement index [track] from the first frame of the callback's next
     * block, whether the transport plays or is stopped, and whatever the sound's own mute and solo say: a tap on a
     * pad, the audition of a hit just set. Dropped while no transport is open, when the track is no drum track of the
     * table the callback renders, or when [MAX_WAITING_TAPS] taps already wait.
     *
     * Any host thread; it never blocks the callback.
     */
    fun triggerDrum(track: Int, sound: DrumSound, level: HitLevel)

    /**
     * Fills [into] with what the callback last said of the drums, without allocating: zeros while the transport is
     * closed.
     *
     * A seqlock copy of 32 bytes that never blocks the callback. Main thread only, as the other per-frame reads: the
     * facades reuse one scratch per engine.
     */
    fun readDrums(into: DrumsSnapshot)

    companion object {
        /** `TEMBRA_DRUM_SOUNDS`: the sounds of a kit. */
        const val SOUNDS = 8

        /** `TEMBRA_DRUM_KITS`. */
        const val KITS = 4

        /** The table's tracks: one entry for each track of the arrangement (`TEMBRA_MAX_TRACKS`). */
        const val MAX_TRACKS = 64

        /** `TEMBRA_DRUM_MAX_CLIPS`: the pattern clips a table holds. */
        const val MAX_CLIPS = 256

        /** `TEMBRA_DRUM_MAX_BARS`: the bars of the longest pattern. */
        const val MAX_BARS = 4

        /** `TEMBRA_DRUM_MAX_STEPS`: the steps a bar stores, whatever the signature shows. */
        const val MAX_STEPS = 20

        /** The words of a clip's packed steps: bar × [MAX_STEPS] + step, two bits a sound. */
        const val STEP_WORDS = MAX_BARS * MAX_STEPS

        /** The taps of [triggerDrum] that can wait for one block; one more is dropped. */
        const val MAX_WAITING_TAPS = 64
    }
}
