package audio.tembra.engine

import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats

/**
 * The transport and timeline half of the engine (contracts/timeline-audio-kotlin.md, ABI revision 6): the seam the
 * project session programs against. Main-thread entry points; the suspend members hop to the IO dispatcher inside
 * the actuals (the prime before play, the MP3 seek table of a clip source, the offline inspector and overview
 * builder) and return on the caller's dispatcher. Nothing here ever runs on the audio callback.
 */
interface TimelineAudio : AudioStatus {
    /** Opens the output stream for a project: Idle → Transport, position 0, stopped. */
    suspend fun openTransport(): TransportOpenResult

    /** Pauses with the release, joins the streamer, closes the stream → Idle; idempotent. */
    /** The unit or stream closes and the session is released on [EngineDispatchers.blocking] (T102); never the caller's thread. */
    suspend fun closeTransport()

    /** Opens a decoder on the app's copy of an asset; allowed while Idle and Transport. */
    suspend fun openClipSource(path: String): ClipSourceResult

    /** Refused silently while an arrangement references [handle]: the session removes it from the arrangement first. */
    fun closeClipSource(handle: ClipSourceHandle)

    /** Applies at the next block and re-anchors the click. */
    fun setTempo(tempo: Tempo, signature: TimeSignature)

    /** Validated and copied into the engine's triple buffer; applies at the next block. */
    fun setArrangement(snapshot: ArrangementSnapshot)

    /** The fast path for one track's gain target and audibility, without a new arrangement. */
    fun setTrack(index: Int, gainLinear: Float, audible: Boolean)

    /** 0..1, smoothed over 10 ms. */
    fun setMaster(gainLinear: Float)

    /** The anchored click joins the mix at the next beat; off releases its voice. The grid goes through [MetronomeAudio.setGrid]. */
    fun setMetronome(enabled: Boolean)

    /** Primes every clip within two seconds of the position (under 50 ms), then starts. */
    suspend fun play(): PlayResult

    /** The 5 ms release, position kept; idempotent while stopped. */
    fun pause()

    /** Any transport state; while playing a silent re-prime and resume from the new position within 100 ms. */
    suspend fun seek(beats: Beats)

    /**
     * The repeat of a pattern's bars (feature 014, contracts/engine-c-abi-v12.md rules 13 to 17; spec FR-054 to
     * FR-057): while the playhead is inside the clip of [rule], playback that reaches the end of the repetition it is
     * in goes on from that repetition's start, the click with it; null clears the rule, and playback runs straight on.
     *
     * A rule set while another one repeats takes over once its audio is prepared: in place, with nothing jumping, when
     * it has a repetition at the playhead; with [atSpanEnd], or without such a repetition, when the repetition that
     * sounds ends, by a jump to its clip's start. Stopped, it is the rule at once and [play] prepares it. Pause and
     * Stop keep the rule; closing the transport clears it. Without effect outside the transport and while a take or a
     * count-in runs. Does not suspend: an atomic publish, never a wait for the engine.
     */
    fun setRepeat(rule: RepeatRule?, atSpanEnd: Boolean = false)

    /**
     * Lock-free; safe to call every frame from draw lambdas. Fills [into] without allocating. Main thread only: the
     * facades reuse one scratch buffer per engine, so two threads reading at once would tear a snapshot.
     */
    fun readTransport(into: TransportSnapshot)

    /** Offline: opens and closes a decoder on [path]; null for anything the engine cannot read. */
    suspend fun inspect(path: String): AudioInfo?

    /** Offline and long: decodes [audioPath] once and writes the `.peaks` overview to [overviewPath]; false on failure. */
    suspend fun buildOverview(audioPath: String, overviewPath: String): Boolean

    // --- Capture, takes and monitoring (feature 010, contracts/engine-c-abi-v7.md "Kotlin seam") ---------------------

    /**
     * Opens the input beside the transport's output with the device's channels up to [maxChannels] (IO dispatcher:
     * Android opens the second stream, iOS switches the session and restarts the unit). Idempotent while armed.
     */
    suspend fun arm(maxChannels: Int): ArmResult

    /**
     * Ends a running take (kept), turns monitoring off and closes the input; idempotent (IO dispatcher on iOS: the unit
     * restarts without its input bus and the session switches back, hundreds of milliseconds the caller must not block on).
     */
    suspend fun disarm()

    /** Monitoring of the armed track [trackIndex]'s input through its strip; the engine clears it on an output reopen. */
    fun setMonitor(enabled: Boolean, trackIndex: Int)

    /** Starts a take (IO dispatcher: the staging file is created and the position primed); see [RecordConfig]. */
    suspend fun recordStart(config: RecordConfig): RecordStartResult

    /** Pre-roll only: pauses, restores the position and deletes the staging file. */
    fun recordCancel()

    /**
     * Ends capture at the next block, drains the recorder and finalises the file (IO dispatcher, at most 1 s); also
     * collects the info of a take the engine ended itself. Playback continues.
     */
    suspend fun recordStop(): TakeInfo

    /** Lock-free; safe every frame; main thread only (one scratch per engine). Zeros when nothing is armed. */
    fun readCapture(into: CaptureSnapshot)

    /** Copies the live peak buckets from [fromIndex] into [into]; returns the next index to ask for. Main thread. */
    fun readPeaks(fromIndex: Long, into: PeakBuckets): Long

    /** Clears the meter's clip latch. */
    fun resetClip()

    /** Free bytes on the volume holding [path]; -1 when unknown. */
    fun freeBytes(path: String): Long

    // --- The mixer (feature 012, contracts/engine-c-abi-v8.md "Kotlin seam") -----------------------------------------
    // None of these suspend: each is an atomic store or a seqlock copy on the engine, bounded on any thread, so the
    // session calls them synchronously from the edit path and a fader step never waits behind play or record-stop.

    /** One track's pan, −1 (left) … 1 (right), applied by the callback at its next block through a 10 ms ramp. */
    fun setPan(index: Int, pan: Float)

    /** Metering on while any mixer surface is open; off stops the callback's measurement and zeros the snapshot. */
    fun setMetering(enabled: Boolean)

    /**
     * Lock-free; safe every frame from draw lambdas; fills [into] without allocating. Main thread only: the facades
     * reuse one scratch per engine, so two threads reading at once would tear a snapshot.
     */
    fun readMix(into: MixSnapshot)

    /** Clears strip [index]'s clip latch (0..63) or the master's ([MixSnapshot.MASTER_INDEX]) at the callback's next block. */
    fun resetMixClip(index: Int)
}
