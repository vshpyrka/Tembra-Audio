package audio.tembra.core.effects.plot

import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.curve.ThroughPoints
import kotlin.math.log2
import kotlin.math.max

/**
 * The shape of the live spectrum behind the equaliser's curve (feature 013, the owner's session of 2026-11-24; spec
 * FR-073, FR-076; contracts/effects-ui.md "The playing sound on the plots"): what the plot keeps of the playing sound
 * from frame to frame, and the line it draws through it.
 *
 * **Bands.** One level for each of the pitch bands the engine reads, given by their centres in Hz ([positions] are
 * the same on the plot's pitch axis). The engine reads the sound that *enters* the equaliser; the level shown is the
 * sound as it leaves it:
 *
 * `shown = entering + the curve's change at the band + tilt`, held inside [LOW_DB]…[HIGH_DB].
 *
 * The curve's change is read from the curve that is on screen in that frame, so a boost or a cut is seen on the sound
 * as it is heard, in the middle of a drag or a glide too. The tilt, [TILT_DB_PER_OCTAVE] about [TILT_PIVOT_HZ], is the
 * convention of spectrum displays: music falls by about that much with every octave of pitch, and a picture of its
 * true levels would lean from the bass in one corner to nothing in the other; with the tilt a balanced mix reads
 * level. A band at or under the engine's floor is silence and shows nothing, whatever the curve and the tilt would
 * add to it.
 *
 * **Scale.** The spectrum's own, not the plot's ±18 dB: [LOW_DB] at the plot's bottom edge, [HIGH_DB] (a sine of full
 * scale at 1 kHz through a flat equaliser) at its top, linear in dB ([height]).
 *
 * **In time.** A band rises to a louder level with the frame that brings it and falls back [FALL_DB_PER_SECOND], by
 * the frame times it is given ([advance]). When the sound stops every band sinks to the bottom edge at that rate, the
 * whole scale in under five seconds, and then nothing is left to draw ([isVisible]).
 *
 * **The line.** [writeTo] writes a curve through every band's level at its centre, from the plot's left edge to its
 * right, that never swings past a level (the toolkit's `ThroughPoints.monotone`); the plot closes it along the bottom
 * edge and fills it.
 *
 * Nothing here allocates after construction, so every member may run each frame; not safe for use from two threads
 * at once. The display's rules live here, away from Compose, so that they are tested as plain numbers.
 *
 * [centresHz] are the bands' centres, rising, inside the plot's pitch axis; [floorDb] is the level the engine reads
 * for silence, the least a band ever reads.
 */
class EqSpectrumShape(centresHz: FloatArray, private val floorDb: Float) {

    /** The number of bands. */
    val bandCount: Int = centresHz.size

    /**
     * Where each band's level stands across the plot, 0 at the left edge and 1 at the right: its centre on the pitch
     * axis. The positions the equaliser's curve is read at for [advance]; read them, do not write them.
     */
    val positions: FloatArray = FloatArray(bandCount) { PlotAxis.frequency(centresHz[it]) }

    /** Whether any band stands above the bottom edge: nothing is drawn while none does. */
    var isVisible: Boolean = false
        private set

    private val tilts = FloatArray(bandCount) { tiltDb(centresHz[it]) }
    private val levels = FloatArray(bandCount) { LOW_DB }

    /** The line's row: the left edge, every band, the right edge. */
    private val rowX = FloatArray(bandCount + 2).also { row ->
        positions.copyInto(row, destinationOffset = 1)
        row[bandCount + 1] = 1f
    }
    private val rowY = FloatArray(bandCount + 2)

    /** The frame time of the last [advance]; meaningless until [started]. */
    private var lastNanos = 0L
    private var started = false

    /** The level band [band] shows now, in dB from [LOW_DB] to [HIGH_DB]. */
    fun levelDb(band: Int): Float = levels[band]

    /**
     * One frame at [frameNanos]. [enteringDb] holds the level of the sound entering the equaliser in each band, as the
     * engine reads it; [curveHeights] the height of the equaliser's curve on screen at each of [positions], in the
     * plot's unit square. Both hold at least [bandCount] entries. Each band rises to its new level at once and falls
     * towards a lower one by [FALL_DB_PER_SECOND] over the time since the frame before; the first frame after
     * construction or [clear] shows its levels as they are.
     *
     * A level that is not a number shows nothing, and a height that is not one (a curve without points) changes
     * nothing. A frame time earlier than the last one's costs no level.
     */
    fun advance(enteringDb: FloatArray, curveHeights: FloatArray, frameNanos: Long) {
        val elapsed = if (started) frameNanos - lastNanos else 0L
        val fall = if (elapsed > 0L) (elapsed / NANOS_PER_SECOND * FALL_DB_PER_SECOND).toFloat() else 0f
        started = true
        lastNanos = frameNanos
        var visible = false
        for (band in 0 until bandCount) {
            val level = max(shown(enteringDb[band], curveHeights[band], tilts[band]), levels[band] - fall)
            levels[band] = level
            rowY[band + 1] = height(level)
            if (level > LOW_DB) visible = true
        }
        isVisible = visible
    }

    /** Forgets the levels and the time: the next frame starts from nothing. For a card that lost its bands. */
    fun clear() {
        if (!started) return
        started = false
        levels.fill(LOW_DB)
        rowY.fill(0f)
        isVisible = false
    }

    /**
     * Writes the line through the bands' levels into [into], replacing what it held: from the plot's left edge at the
     * first band's height through every band at its position to the right edge at the last band's height, in the
     * plot's unit square. Allocates nothing once [into] has grown to the row.
     */
    fun writeTo(into: MutableCurve) {
        if (bandCount == 0) {
            into.reset()
            return
        }
        rowY[0] = rowY[1]
        rowY[bandCount + 1] = rowY[bandCount]
        ThroughPoints.monotone(rowX, rowY, bandCount + 2, into)
    }

    /** What a band shows for the sound entering it: on the bottom edge for silence and for what is not a number. */
    private fun shown(enteringDb: Float, curveHeight: Float, tiltDb: Float): Float {
        if (enteringDb.isNaN() || enteringDb <= floorDb) return LOW_DB
        val change = if (curveHeight.isNaN()) 0f else PlotAxis.decibelAt(curveHeight, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)
        return (enteringDb + change + tiltDb).coerceIn(LOW_DB, HIGH_DB)
    }

    companion object {
        /** The level at the plot's bottom edge, in dB. */
        const val LOW_DB: Float = -84f

        /** The level at the plot's top edge, in dB: a sine of full scale at [TILT_PIVOT_HZ]. */
        const val HIGH_DB: Float = 0f

        /** The display's tilt: this many dB are added for every octave above [TILT_PIVOT_HZ] and taken off for every octave below. */
        const val TILT_DB_PER_OCTAVE: Float = 4.5f

        /** The pitch the tilt turns about, where it adds nothing, in Hz. */
        const val TILT_PIVOT_HZ: Float = 1000f

        /** How fast a band falls back, in dB a second; a rise is shown at once. */
        const val FALL_DB_PER_SECOND: Float = 18f

        private const val NANOS_PER_SECOND = 1e9

        /** What the tilt adds at [frequencyHz], in dB. */
        fun tiltDb(frequencyHz: Float): Float = TILT_DB_PER_OCTAVE * log2(frequencyHz / TILT_PIVOT_HZ)

        /** Where [levelDb] stands on the spectrum's scale: 0 at the plot's bottom edge, 1 at its top. */
        fun height(levelDb: Float): Float = PlotAxis.decibel(levelDb, LOW_DB, HIGH_DB)
    }
}
