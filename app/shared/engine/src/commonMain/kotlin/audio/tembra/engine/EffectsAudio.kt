package audio.tembra.engine

/**
 * The effects half of the engine (feature 013, contracts/engine-c-abi-v9.md "Kotlin seam", ABI revision 9): the seam
 * the project session keeps the racks in step through. Every track (targets 0…63) and the master ([MASTER_TARGET]) has
 * a rack, an ordered chain of at most [RACK_MAX_EFFECTS] effects; an effect is an object of the open transport, named
 * by the handle its create returned, and closing the transport destroys them all.
 *
 * None of the nine suspends, because each is bounded on the engine: create, destroy and rack take the engine's effects
 * mutex, which no long call holds, and never the command mutex, so they cannot wait behind play or record-stop; the
 * switches and settings are atomic stores; the read is a seqlock copy. One edit may therefore call them from the main
 * thread; only a bind's many creates belong on [EngineDispatchers.blocking]. Nothing here runs on the audio callback,
 * which applies every change at its next block.
 *
 * The tenth, [readSpectrum] (ABI revision 10), does not suspend either but is the one that works on its caller's
 * thread: it belongs off the main thread, on one thread at a time.
 */
interface EffectsAudio {
    /**
     * Creates an effect of [kind] (1 distortion, 2 equaliser, 3 compressor, 4 reverb, 5 delay) at the first [count] of
     * [values] in the kind's own order (clamped to their ranges; the settings past [count] take their defaults). It
     * starts on and in no rack. Returns its handle, always positive, or 0 when refused: no open transport, an unknown
     * kind, a [count] above the kind's settings, a value that is not a number, or [MAX_HANDLES] effects alive.
     *
     * Any host thread. Takes the engine's effects mutex and allocates and touches every page of the effect's memory, so
     * the callback never faults on it: under 1 ms on the reference devices for a delay, the largest.
     */
    fun createEffect(kind: Int, values: FloatArray, count: Int): Int

    /**
     * Destroys the effect; refused while a rack names [handle], so the session takes it out of its rack first. The
     * memory is freed by a later call, two rendered blocks after the callback last saw the effect.
     *
     * Any host thread. Takes the engine's effects mutex; bounded as [createEffect], without its allocation.
     */
    fun destroyEffect(handle: Int)

    /**
     * Sets [target]'s rack to the first [count] of [handles], first to last; 0 empties it. Refused as a whole when
     * [count] is above [RACK_MAX_EFFECTS], a handle is unknown, appears twice or is in another rack. The callback fades
     * the leaving and moved effects out and the entering and moved ones in, at most 20 ms in all, without a click.
     *
     * Any host thread. Takes the engine's effects mutex, copies at most eight handles into the rack table and publishes
     * it through the table's triple buffer; bounded as [destroyEffect].
     */
    fun setRack(target: Int, handles: IntArray, count: Int)

    /**
     * [target]'s rack switch: a 10 ms fade of the whole rack; off, it costs no processing.
     *
     * Any thread, lock-free: an atomic store, under 1 µs.
     */
    fun setRackOn(target: Int, on: Boolean)

    /**
     * The effect's own switch: a 10 ms fade; switched on again it starts clean.
     *
     * Any thread, lock-free: an atomic store into the handle's block of settings, under 1 µs.
     */
    fun setEffectOn(handle: Int, on: Boolean)

    /**
     * One setting, [index] in the kind's order, clamped to its range and smoothed by the callback. A stale handle, an
     * index beyond the kind or a value that is not a number stores nothing.
     *
     * Any thread, lock-free: an atomic store into the handle's block of settings, then its version; under 1 µs, so a
     * knob drag calls it from the main thread at the display's rate.
     */
    fun setEffectParam(handle: Int, index: Int, value: Float)

    /**
     * The first [count] settings as one set (a preset): the callback takes all of them in the same block or none.
     *
     * Any thread, lock-free: at most [MAX_PARAMS] atomic stores between two stores of the block's version; under 1 µs.
     */
    fun setEffectParams(handle: Int, values: FloatArray, count: Int)

    /**
     * Names the effect whose readings the callback writes into entry [slot] (0 until [EffectLevels.SLOTS]) of
     * [readEffects]; [handle] 0 clears the slot. A compressor has both readings (its gain reduction and the level coming in), a
     * distortion the level coming in with a reduction of 0; an equaliser has a spectrum instead ([readSpectrum]); the
     * other effects have none.
     *
     * Any thread, lock-free: an atomic store.
     */
    fun watchEffect(slot: Int, handle: Int)

    /**
     * Fills [into] with the readings of the watched effects, without allocating: zeros for an empty slot and while the
     * transport is closed.
     *
     * A seqlock copy of 80 bytes that never blocks the callback; safe every frame from draw lambdas. Main thread only:
     * the facades reuse one scratch per engine, so two threads reading at once would tear a record.
     */
    fun readEffects(into: EffectLevels)

    /**
     * Fills [into] with the live spectrum of the sound that enters the equaliser watched in [slot]
     * ([watchEffect]; 0 until [EffectLevels.SLOTS]), without allocating: `into.size` levels in dB, the size being the
     * band count (1 to [SPECTRUM_MAX_BANDS]; the equaliser's plot asks for 96). Band `i` of `n` covers the pitches from
     * `20·1000^(i/n)` Hz to `20·1000^((i+1)/n)` Hz, 20 Hz to 20 kHz by equal ratios, and reads the loudest pitch in
     * it: 0 dB is a sine of full scale, [SPECTRUM_FLOOR_DB] the floor and silence. It is the sound before the
     * equaliser, whatever its switch, as the mono sum of the two sides; the engine hands it over while the equaliser's
     * rack is processed (the project plays, or the armed track's input is monitored), 4 096 samples of it every 1 024
     * frames.
     *
     * Returns true when the engine answered; the levels are then all at the floor while the transport is closed, the
     * slot is empty or names another kind of effect, or its sound has stopped. Returns false, with the floor
     * everywhere, when the engine refuses: a slot outside the eight, or a size outside 1…[SPECTRUM_MAX_BANDS].
     *
     * Any ONE thread at a time, and never the main thread: the engine works the spectrum out on the calling thread (a
     * 4 096-point transform under a small mutex of its own, tens of microseconds; it never takes the command mutex or
     * the effects mutex and never blocks the callback), so a caller asks at most thirty times a second from a
     * background dispatcher. The project session does that and hands the latest bands to the draw phase.
     */
    fun readSpectrum(slot: Int, into: FloatArray): Boolean

    companion object {
        /** The master's rack (`TEMBRA_RACK_MASTER_INDEX`, the same index as [MixSnapshot.MASTER_INDEX]); tracks are 0…63. */
        const val MASTER_TARGET = 64

        /** `TEMBRA_RACK_MAX_EFFECTS`. */
        const val RACK_MAX_EFFECTS = 8

        /** `TEMBRA_EFFECT_MAX_PARAMS`: the settings of the largest kind, the equaliser. */
        const val MAX_PARAMS = 24

        /** `TEMBRA_EFFECT_MAX_HANDLES`: 65 racks of eight. */
        const val MAX_HANDLES = 520

        /** `TEMBRA_EFFECT_SPECTRUM_MAX_BANDS`: the most bands one [readSpectrum] gives. */
        const val SPECTRUM_MAX_BANDS = 256

        /** What a band of [readSpectrum] reads at silence, and the least it ever reads, in dB. */
        const val SPECTRUM_FLOOR_DB = -120f
    }
}
