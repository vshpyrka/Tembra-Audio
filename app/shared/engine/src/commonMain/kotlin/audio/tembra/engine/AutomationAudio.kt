package audio.tembra.engine

/**
 * The automation half of the engine (feature 015, contracts/engine-c-abi-v13.md "Kotlin seam", ABI revision 13): the
 * seam the project session keeps the curves that play in step through. While a curve stands in the engine's table its
 * setting follows it by the place of the playhead, playing or stopped; the plain setters ([TimelineAudio.setTrack],
 * [TimelineAudio.setPan], [TimelineAudio.setMaster], [EffectsAudio.setEffectParam]) keep being stored behind it and
 * are the setting again when the curve goes.
 *
 * The table is the open transport's, as the arrangement is: empty when the transport opens, gone when it closes, and
 * every call is refused while none is open. Any thread but the callback; no call blocks on the callback, which reads
 * the table through a triple buffer at its next block.
 */
interface AutomationAudio {
    /**
     * Sets, replaces or, with a curve that has no points, removes the curve of one setting. The engine copies the
     * points and publishes a table under a mutex of its own; it refuses the curve, with the one before it left
     * standing, when a value is outside its bounds (a target above [MASTER_TARGET], a pan for the master, more than
     * [MAX_POINTS] points, places out of order, a third point at one place, a travel or a bend outside 0…1).
     *
     * One thread at a time, in practice the session's main thread: the facades fill buffers they keep.
     */
    fun setAutomation(curve: EngineCurve)

    /**
     * Replaces every curve; an empty list removes all automation. A curve without points is left out, and of two for
     * one setting the later stands. The engine refuses the whole table, publishing nothing, when one curve breaks a
     * rule of [setAutomation] or the list holds more than [MAX_CURVES].
     *
     * With [withNextArrangement] the table takes effect in the block in which the callback takes the arrangement set
     * next, never earlier, so a moved or deleted track never meets a curve at its old index.
     */
    fun setAutomationTable(curves: List<EngineCurve>, withNextArrangement: Boolean = false)

    /**
     * Fills [into] with what the callback last said of the table, without allocating: zeros while the transport is
     * closed. A seqlock copy that never blocks the callback; one thread at a time, as the other per-frame reads.
     */
    fun readAutomation(into: AutomationSnapshot)

    companion object {
        /** The master's target, as a rack's (`TEMBRA_MAX_TRACKS`); a track's is its arrangement index. */
        const val MASTER_TARGET = EffectsAudio.MASTER_TARGET

        /** `TEMBRA_AUTOMATION_MAX_CURVES`: the curves a table holds. */
        const val MAX_CURVES = 6400

        /** `TEMBRA_AUTOMATION_MAX_POINTS`: the points of one curve. */
        const val MAX_POINTS = 4000
    }
}
