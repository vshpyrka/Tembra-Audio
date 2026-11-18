package audio.tembra.core.effects.plot

import audio.tembra.core.curve.HandleLimit
import audio.tembra.core.curve.ThroughPoints
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.SettingUnit
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * What the equaliser's plot draws and how its nodes map back to settings (feature 013, spec FR-025 to FR-027, FR-037;
 * contracts/effect-dsp.md "Parametric EQ": Curve, Handles; research R8).
 *
 * The curve is the level change against pitch: `x = log10(f / 20) / 3` and `y = (dB + 18) / 36`. The level is the
 * product of the magnitudes of every band that sounds, computed from the same cookbook coefficients as the engine's
 * filters at [RATE], taken at [GRID_POINTS] pitches evenly spaced from 20 Hz to 20 kHz (24 to the octave) and at each
 * band's own frequency, and drawn through those points without ever swinging past them. A band that is off, and a
 * Bell or a shelf at 0 dB, change nothing. A level under −18 dB lies under the plot, down to −120 dB.
 */
object EqPlot {

    /** The rate the drawn filters run at, in Hz: the engine's preferred rate. */
    const val RATE: Double = 48_000.0

    /** The pitches the level is always taken at, evenly spaced on the pitch axis from 20 Hz to 20 kHz. */
    const val GRID_POINTS: Int = 241

    /** Two pitches closer than this on the axis are one point of the curve. */
    private const val JOIN = 1e-4f

    /** Where 0 dB lies on the level axis. */
    private const val ZERO_DB = 0.5f

    private const val MIN_WIDTH = 0.3f
    private const val MAX_WIDTH = 12f

    private val GridX = FloatArray(GRID_POINTS) { it / (GRID_POINTS - 1).toFloat() }
    private val GridHz = DoubleArray(GRID_POINTS) { PlotAxis.MIN_HZ * (PlotAxis.MAX_HZ / PlotAxis.MIN_HZ).toDouble().pow(it / (GRID_POINTS - 1).toDouble()) }

    /** `sin²(ω/2)` and `sin ω` at each of the pitches, at [RATE]: what [Biquad.powerAt] reads. */
    private val GridHalfSineSquared = DoubleArray(GRID_POINTS) { sin(PI * GridHz[it] / RATE).let { half -> half * half } }
    private val GridSine = DoubleArray(GRID_POINTS) { sin(2.0 * PI * GridHz[it] / RATE) }

    private val GridLineHz = floatArrayOf(20f, 100f, 1000f, 10_000f, 20_000f)
    private val GridLineDb = floatArrayOf(-12f, -6f, 0f, 6f, 12f)

    /** The labels of the frame's upright grid lines, in their order (spec FR-025). */
    val gridLabels: List<String> = listOf("20 Hz", "100 Hz", "1 kHz", "10 kHz", "20 kHz")

    private val NodeIds: List<String> = List(EqSettings.BANDS) { "band${it + 1}" }

    /** A node of a type with a gain moves anywhere inside the plot; one without stays on the 0 dB line. */
    private val Nodes: List<PlotHandle> = List(EqSettings.BANDS) {
        PlotHandle(id = NodeIds[it], horizontal = EqSettings.frequency(it), vertical = EqSettings.gain(it), limit = HandleLimit.box(0f, 0f, 1f, 1f))
    }
    private val NodesWithoutGain: List<PlotHandle> = List(EqSettings.BANDS) {
        PlotHandle(id = NodeIds[it], horizontal = EqSettings.frequency(it), vertical = null, limit = HandleLimit.box(0f, ZERO_DB, 1f, ZERO_DB))
    }

    /** The four nodes for every pattern of types: bit `b` of a list's index is set when band `b`'s type has a gain. */
    private val NodeLists: List<List<PlotHandle>> = List(1 shl EqSettings.BANDS) { pattern ->
        List(EqSettings.BANDS) { if (pattern and (1 shl it) != 0) Nodes[it] else NodesWithoutGain[it] }
    }

    /**
     * Fills [into] with the equaliser's picture: the curve, a node per band at its frequency and gain (on the 0 dB
     * line for a type without a gain), the grid of spec FR-025 and the 0 dB line as the baseline. Allocates nothing
     * once the frame has been filled with an equaliser before.
     */
    fun fill(settings: EqSettings, into: PlotFrame) {
        into.reset()
        val sections = into.sections()
        val xs = into.rowX(GRID_POINTS + EqSettings.BANDS)
        val marks = into.rowY(GRID_POINTS + EqSettings.BANDS)
        GridX.copyInto(xs)
        for (index in 0 until GRID_POINTS) marks[index] = index.toFloat()
        var count = GRID_POINTS
        var sectionCount = 0
        val bands = min(settings.bands.size, EqSettings.BANDS)
        for (index in 0 until bands) {
            val band = settings.bands[index]
            val hz = frequencyOf(band)
            val x = PlotAxis.frequency(hz)
            into.point(index, x, if (band.type.hasGain) PlotAxis.decibel(gainOf(band), PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB) else ZERO_DB)
            if (sounds(band)) sectionCount += fillSections(band, sections, sectionCount)
            count = place(xs, marks, count, x, -1f - index)
        }
        into.pointCount = bands
        into.handleCount = bands

        for (index in 0 until count) {
            val mark = marks[index]
            val halfSineSquared: Double
            val sine: Double
            if (mark >= 0f) {
                halfSineSquared = GridHalfSineSquared[mark.toInt()]
                sine = GridSine[mark.toInt()]
            } else {
                val hz = frequencyOf(settings.bands[(-mark).toInt() - 1]).toDouble()
                val half = sin(PI * hz / RATE)
                halfSineSquared = half * half
                sine = sin(2.0 * PI * hz / RATE)
            }
            var power = 1.0
            for (section in 0 until sectionCount) power *= sections[section].powerAt(halfSineSquared, sine)
            marks[index] = PlotAxis.decibel(Biquad.levelDb(power).toFloat(), PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)
        }
        ThroughPoints.monotone(xs, marks, count, into.curves[0])
        into.curveCount = 1

        for (index in GridLineHz.indices) into.gridX[index] = PlotAxis.frequency(GridLineHz[index])
        into.gridXCount = GridLineHz.size
        for (index in GridLineDb.indices) into.gridY[index] = PlotAxis.decibel(GridLineDb[index], PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)
        into.gridYCount = GridLineDb.size
        into.baseline = ZERO_DB
    }

    /**
     * The level change of the whole equaliser at [frequencyHz], in dB, never below −120: what the curve is drawn
     * through. It builds its sections anew, so it is for a reading now and then, not for every frame.
     */
    fun levelDb(settings: EqSettings, frequencyHz: Float): Float {
        val sections = Array(Biquad.MAX_SECTIONS_PER_BAND) { Biquad() }
        var power = 1.0
        for (index in 0 until min(settings.bands.size, EqSettings.BANDS)) {
            val band = settings.bands[index]
            if (!sounds(band)) continue
            for (section in 0 until fillSections(band, sections, 0)) power *= sections[section].power(frequencyHz.toDouble(), RATE)
        }
        return Biquad.levelDb(power).toFloat()
    }

    /** The id of the node of the band at [band], 0…3: `band1` to `band4`. */
    fun nodeId(band: Int): String = NodeIds.getOrElse(band) { "band${band + 1}" }

    /**
     * The plot's handles: one node per band, `band1` to `band4`. A node sets its band's frequency sideways and, for a
     * type with a gain, the gain up and down, inside the plot; the node of a type without a gain (the cuts and the
     * notch) moves along the 0 dB line only. The list depends on the bands' types alone and is the same instance for
     * the same types.
     */
    fun handles(settings: EqSettings): List<PlotHandle> {
        var pattern = 0
        for (band in 0 until min(settings.bands.size, EqSettings.BANDS)) {
            if (settings.bands[band].type.hasGain) pattern = pattern or (1 shl band)
        }
        return NodeLists[pattern]
    }

    /**
     * [settings] after the node [handle] was dragged to ([x], [y]) of the plot: its band's frequency is the pitch at
     * [x] and, for a type with a gain, its gain the level at [y], both held inside the plot. A type without a gain
     * keeps the gain it holds. Nothing else changes; another plot's handle changes nothing.
     */
    fun drag(settings: EqSettings, handle: PlotHandle, x: Float, y: Float): EqSettings {
        val band = NodeIds.indexOf(handle.id)
        val current = settings.bands.getOrNull(band) ?: return settings
        val frequency = EqSettings.frequency(band).clamp(PlotAxis.frequencyAt(x.coerceIn(0f, 1f)))
        val gain = if (current.type.hasGain) {
            EqSettings.gain(band).clamp(PlotAxis.decibelAt(y.coerceIn(0f, 1f), PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB))
        } else {
            current.gainDb
        }
        return settings.withBand(band) { it.copy(frequencyHz = frequency, gainDb = gain) }
    }

    /**
     * [settings] after the node [handle] moved by [dx] steps of an arrow key or a wheel notch to the right and [dy]
     * up: a semitone of its band's frequency and half a decibel of its gain each (spec FR-019). A node of a type
     * without a gain does not move up or down.
     */
    fun step(settings: EqSettings, handle: PlotHandle, dx: Int, dy: Int): EqSettings = moved(settings, handle, dx, dy, page = false)

    /** As [step], by pages (Page Up, Page Down): an octave and six decibels each. */
    fun page(settings: EqSettings, handle: PlotHandle, dx: Int, dy: Int): EqSettings = moved(settings, handle, dx, dy, page = true)

    /**
     * The plot in words, for a screen reader, band by band: "Parametric EQ: band 1 low cut 80 Hz 24 dB per octave,
     * band 2 bell 300 Hz −2.5 dB, band 3 notch 900 Hz, band 4 off".
     */
    fun describe(settings: EqSettings): String = buildString {
        append("Parametric EQ: ")
        for (band in 0 until min(settings.bands.size, EqSettings.BANDS)) {
            if (band > 0) append(", ")
            append("band ").append(band + 1).append(' ').append(words(settings.bands[band], band))
        }
    }

    /**
     * What the node [handle] reads beside it: its band's frequency and its gain, or its slope for a cut, or the
     * frequency alone for a notch: "3.2 kHz · +4.2dB", "80 Hz · 24 dB/oct", "900 Hz" (spec FR-026). Empty for another
     * plot's handle.
     */
    fun readout(settings: EqSettings, handle: PlotHandle): String {
        val band = NodeIds.indexOf(handle.id)
        val current = settings.bands.getOrNull(band) ?: return ""
        val frequency = EqSettings.frequency(band).format(current.frequencyHz)
        return when (current.type) {
            EqBandType.LowShelf, EqBandType.Bell, EqBandType.HighShelf -> frequency + PlotWords.SEPARATOR + EqSettings.gain(band).format(current.gainDb)
            EqBandType.LowCut, EqBandType.HighCut -> frequency + PlotWords.SEPARATOR + when (current.slope) {
                EqSlope.Db12 -> "12 dB/oct"
                EqSlope.Db24 -> "24 dB/oct"
            }
            EqBandType.Notch -> frequency
        }
    }

    /** What a pointer over the plot at ([x], [y]) reads: the pitch and the level change at that place. "1 kHz · +6.0dB". */
    fun hover(x: Float, y: Float): String =
        SettingUnit.Hertz.format(PlotAxis.frequencyAt(x.coerceIn(0f, 1f))) + PlotWords.SEPARATOR +
            SettingUnit.Decibel.format(PlotAxis.decibelAt(y.coerceIn(0f, 1f), PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB))

    private fun moved(settings: EqSettings, handle: PlotHandle, dx: Int, dy: Int, page: Boolean): EqSettings {
        val band = NodeIds.indexOf(handle.id)
        val current = settings.bands.getOrNull(band) ?: return settings
        val node = if (current.type.hasGain) Nodes[band] else NodesWithoutGain[band]
        val frequency = node.sideways(current.frequencyHz, dx, page)
        val gain = node.upward(current.gainDb, dy, page)
        if (frequency == current.frequencyHz && gain == current.gainDb) return settings
        return settings.withBand(band) { it.copy(frequencyHz = frequency, gainDb = gain) }
    }

    /** One band in words: its type, its frequency and what its type reads besides, or "off". */
    private fun words(band: EqBand, index: Int): String {
        if (!band.on) return "off"
        val frequency = EqSettings.frequency(index).format(band.frequencyHz)
        val slope = when (band.slope) {
            EqSlope.Db12 -> "12 dB per octave"
            EqSlope.Db24 -> "24 dB per octave"
        }
        return when (band.type) {
            EqBandType.LowCut -> "low cut $frequency $slope"
            EqBandType.LowShelf -> "low shelf $frequency ${PlotWords.decibels(band.gainDb)}"
            EqBandType.Bell -> "bell $frequency ${PlotWords.decibels(band.gainDb)}"
            EqBandType.Notch -> "notch $frequency"
            EqBandType.HighShelf -> "high shelf $frequency ${PlotWords.decibels(band.gainDb)}"
            EqBandType.HighCut -> "high cut $frequency $slope"
        }
    }

    /** A band that is off, and a Bell or a shelf at 0 dB, are skipped: they change nothing. */
    private fun sounds(band: EqBand): Boolean = band.on && !(band.type.hasGain && gainOf(band) == 0f)

    private fun fillSections(band: EqBand, into: Array<Biquad>, at: Int): Int = Biquad.fill(
        type = band.type,
        frequencyHz = frequencyOf(band).toDouble(),
        gainDb = gainOf(band).toDouble(),
        q = held(band.width, MIN_WIDTH, MAX_WIDTH, 1f).toDouble(),
        slope = band.slope,
        rate = RATE,
        into = into,
        at = at,
    )

    private fun frequencyOf(band: EqBand): Float = held(band.frequencyHz, PlotAxis.MIN_HZ, PlotAxis.MAX_HZ, PlotAxis.MIN_HZ)

    private fun gainOf(band: EqBand): Float = held(band.gainDb, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB, 0f)

    /** [value] inside [low]…[high], and [fallback] for a value that is not a number: a document may hold anything. */
    private fun held(value: Float, low: Float, high: Float, fallback: Float): Float = if (value.isNaN()) fallback else value.coerceIn(low, high)

    /**
     * Puts the pitch at [x] into the row of [count] rising positions [xs], with [mark] beside it in [marks], and
     * returns the row's new count. A pitch within [JOIN] of one the row has takes that one's place, so the row never
     * holds two points on top of each other.
     */
    private fun place(xs: FloatArray, marks: FloatArray, count: Int, x: Float, mark: Float): Int {
        var at = 0
        while (at < count && xs[at] < x) at++
        val taken = when {
            at < count && xs[at] - x <= JOIN && (at == 0 || xs[at] - x <= x - xs[at - 1]) -> at
            at > 0 && x - xs[at - 1] <= JOIN -> at - 1
            else -> -1
        }
        if (taken >= 0) {
            xs[taken] = x
            marks[taken] = mark
            return count
        }
        xs.copyInto(xs, at + 1, at, count)
        marks.copyInto(marks, at + 1, at, count)
        xs[at] = x
        marks[at] = mark
        return count + 1
    }
}
