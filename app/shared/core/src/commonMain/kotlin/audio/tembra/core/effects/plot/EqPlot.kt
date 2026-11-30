package audio.tembra.core.effects.plot

import audio.tembra.core.curve.HandleLimit
import audio.tembra.core.curve.ThroughPoints
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.SettingUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * What the equaliser's plot draws and how its nodes map back to settings (feature 013, spec FR-025 to FR-027, FR-037,
 * SC-003; contracts/effect-dsp.md "Parametric EQ": Curve, Handles; research R8).
 *
 * The curve is the level change against pitch: `x = log10(f / 20) / 3` and `y = (dB + 18) / 36`. The level is the
 * product of the magnitudes of every band that sounds, computed from the same cookbook coefficients as the engine's
 * filters at [RATE], and the curve is drawn through points of it without ever swinging past them. A band that is
 * off, and a Bell or a shelf at 0 dB, change nothing. A level beyond the plot's −18 and +18 dB lies outside the plot
 * and is drawn no further than 6 dB past its edge.
 *
 * Where the level is taken. The contract samples it "at 241 frequencies (24 per octave) plus each band's own
 * frequency". Those points are all kept, but a curve drawn through them alone is not the sound for every setting:
 * it misses a narrow bell by half a decibel, a narrow notch's flank by six, and a band near 20 kHz by four, against
 * the half decibel of spec SC-003, which outranks the plan's sampling. So the level is also taken:
 * - at [TOP_POINTS] pitches above 8 kHz, always. A filter's shape is laid out evenly over `tan(ω/2)`, not over
 *   pitch, and towards 20 kHz it is squeezed into a fifth of its width; these pitches stand 24 to the octave on the
 *   filters' own scale, `ln tan(π·f / rate)`, so a shelf or a cut up there is sampled as finely as one lower down;
 * - beside the own frequency of each Bell and Notch that sounds, on both sides, at distances that grow by half each
 *   time on the filters' scale, from where the band's shape begins to bend (nearer for a narrower band, and for a
 *   notch as deep as the other bands could lift into the plot) out to where the pitches above are close enough.
 *   A band of Q 1 or wider needs none; the narrowest notch gets ten a side, or twenty-five under three full boosts.
 *
 * Against [levelDb] the curve then stays within 0.1 dB for one band at any setting and within 0.25 dB for four on
 * top of each other. A frame is given room for the most points there can be, [MAX_POINTS], the first time it is
 * filled, so the number of points may change from fill to fill without the frame growing.
 */
object EqPlot {

    /** The rate the drawn filters run at, in Hz: the engine's preferred rate. */
    const val RATE: Double = 48_000.0

    /** The contract's pitches, which the level is always taken at: evenly spaced on the pitch axis from 20 Hz to 20 kHz, 24 to the octave. */
    const val GRID_POINTS: Int = 241

    /** The pitches added above 8 kHz for every setting, 24 to the octave on the filters' own scale up to 20 kHz. */
    internal const val TOP_POINTS: Int = 64

    /** The most pitches a ladder has on one side of a band's own frequency. */
    private const val LADDER_SIDE = 32

    /** A band's own pitch with its two ladders. */
    private const val RUN = 2 * LADDER_SIDE + 1

    private const val STATIC_POINTS = GRID_POINTS + TOP_POINTS

    /** The most points the curve is ever drawn through: every pitch that is always there and four bands' ladders. */
    const val MAX_POINTS: Int = STATIC_POINTS + EqSettings.BANDS * RUN

    /** The row's scratch: the points, and behind them room for the one run that is being merged in. */
    private const val ROW = MAX_POINTS + RUN

    /** Two pitches closer than this on the axis are one point of the curve: a few steps of the axis's own precision. */
    private const val JOIN = 1e-6f

    /** The mark of a ladder's pitch in the row; a pitch that is always there is marked by its index, a band's own by `−1 − band`. */
    private const val LADDER = -5f

    /** Each pitch of a ladder lies half as far again from the band as the one before, on the filters' scale. */
    private const val LADDER_RATIO = 1.5

    /** A band has ladders when their first step is shorter than this much of the pitches' own spacing: otherwise the pitches follow its shape. */
    private const val LADDER_NEED = 0.8

    /** A ladder ends where its next step would be this much of the pitches' own spacing: its last pitches stand among them. */
    private const val LADDER_END = 1.5

    /** A Bell's ladder begins where its shape has bent by a tenth of a decibel: at `0.15 / A` of its half width, `A = 10^(|gain| / 40)`. */
    private const val BELL_START = 0.15

    /**
     * A level is drawn no further than this beyond the plot's bottom and top. What is further is not on screen, and
     * a point a hundred decibels down at a notch's own frequency would bend the curve beside it: the curve is drawn
     * through its points without swinging past them, which flattens it next to a step that steep. A Notch's ladder
     * begins this far under the plot, so the curve comes into the plot along the notch's own flank.
     */
    private const val BEYOND_DB = 6f

    /** Where 0 dB lies on the level axis. */
    private const val ZERO_DB = 0.5f

    /** The three decades of the pitch axis. */
    private const val DECADES = 3.0

    private const val MIN_WIDTH = 0.3f
    private const val MAX_WIDTH = 12f

    /** A twenty-fourth of an octave on the filters' scale, `ln tan(π·f / rate)`. */
    private val FilterStep = ln(2.0) / 24.0

    private val GridX = FloatArray(GRID_POINTS) { it / (GRID_POINTS - 1).toFloat() }
    private val GridHz = DoubleArray(GRID_POINTS) { PlotAxis.MIN_HZ * (PlotAxis.MAX_HZ / PlotAxis.MIN_HZ).toDouble().pow(it / (GRID_POINTS - 1).toDouble()) }

    /** The pitches above 8 kHz, rising: [FilterStep] apart on the filters' scale, the last one step under 20 kHz. */
    private val TopHz = DoubleArray(TOP_POINTS) { RATE / PI * atan(tan(PI * PlotAxis.MAX_HZ / RATE) * exp(-(TOP_POINTS - it) * FilterStep)) }

    /** The pitches that are always there, in the order they stand on the axis: the place in [GridHz] then [TopHz] of each. */
    private val StaticOrder: IntArray = (0 until STATIC_POINTS).sortedBy { if (it < GRID_POINTS) GridX[it] else xOf(TopHz[it - GRID_POINTS]) }.toIntArray()
    private val StaticHz = DoubleArray(STATIC_POINTS) { StaticOrder[it].let { place -> if (place < GRID_POINTS) GridHz[place] else TopHz[place - GRID_POINTS] } }
    private val StaticX = FloatArray(STATIC_POINTS) { StaticOrder[it].let { place -> if (place < GRID_POINTS) GridX[place] else xOf(TopHz[place - GRID_POINTS]) } }

    /** `sin²(ω/2)` and `sin ω` at each of those pitches, at [RATE]: what [Biquad.powerAt] reads. */
    private val StaticHalfSineSquared = DoubleArray(STATIC_POINTS) { sin(PI * StaticHz[it] / RATE).let { half -> half * half } }
    private val StaticSine = DoubleArray(STATIC_POINTS) { sin(2.0 * PI * StaticHz[it] / RATE) }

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
     * once the frame has been filled with an equaliser before: its first fill gives it room for [MAX_POINTS].
     */
    fun fill(settings: EqSettings, into: PlotFrame) {
        into.reset()
        into.reserve(MAX_POINTS)
        val sections = into.sections()
        val xs = into.rowX(ROW)
        val marks = into.rowY(ROW)
        StaticX.copyInto(xs)
        for (index in 0 until STATIC_POINTS) marks[index] = index.toFloat()
        var count = STATIC_POINTS
        var sectionCount = 0
        val bands = min(settings.bands.size, EqSettings.BANDS)
        val lift = liftOf(settings, bands)
        for (index in 0 until bands) {
            val band = settings.bands[index]
            into.point(index, PlotAxis.frequency(frequencyOf(band)), if (band.type.hasGain) PlotAxis.decibel(gainOf(band), PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB) else ZERO_DB)
            val sounding = sounds(band)
            if (sounding) sectionCount += fillSections(band, sections, sectionCount)
            // The band's own pitch, with its ladders when it sounds, is written behind the row and merged into it.
            val length = run(band, index, if (sounding) firstStep(band, lift) else 0.0, xs, marks, MAX_POINTS)
            count = merged(xs, marks, count, MAX_POINTS, length)
        }
        into.pointCount = bands
        into.handleCount = bands
        count = joined(xs, marks, count)

        for (index in 0 until count) {
            val mark = marks[index]
            val halfSineSquared: Double
            val sine: Double
            if (mark >= 0f) {
                halfSineSquared = StaticHalfSineSquared[mark.toInt()]
                sine = StaticSine[mark.toInt()]
            } else {
                // A ladder's pitch is read back from where it is drawn, so the point lies on the curve to the last digit of its place.
                val hz = if (mark == LADDER) PlotAxis.MIN_HZ * 10.0.pow(DECADES * xs[index]) else frequencyOf(settings.bands[(-mark).toInt() - 1]).toDouble()
                val half = sin(PI * hz / RATE)
                halfSineSquared = half * half
                sine = sin(2.0 * PI * hz / RATE)
            }
            var power = 1.0
            for (section in 0 until sectionCount) power *= sections[section].powerAt(halfSineSquared, sine)
            val level = Biquad.levelDb(power).toFloat().coerceIn(PlotAxis.EQ_LOW_DB - BEYOND_DB, PlotAxis.EQ_HIGH_DB + BEYOND_DB)
            marks[index] = PlotAxis.decibel(level, PlotAxis.EQ_LOW_DB, PlotAxis.EQ_HIGH_DB)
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

    /**
     * What the node [handle] says as its state to a screen reader (spec FR-066): what [readout] writes, in words:
     * "3.2 kHz, +4.2 dB", "80 Hz, 24 dB per octave", "900 Hz". Empty for another plot's handle.
     */
    fun words(settings: EqSettings, handle: PlotHandle): String {
        val band = NodeIds.indexOf(handle.id)
        val current = settings.bands.getOrNull(band) ?: return ""
        val frequency = EqSettings.frequency(band).words(current.frequencyHz)
        return when (current.type) {
            EqBandType.LowShelf, EqBandType.Bell, EqBandType.HighShelf -> frequency + PlotWords.PAUSE + EqSettings.gain(band).words(current.gainDb)
            EqBandType.LowCut, EqBandType.HighCut -> frequency + PlotWords.PAUSE + when (current.slope) {
                EqSlope.Db12 -> "12 dB per octave"
                EqSlope.Db24 -> "24 dB per octave"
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

    /** Where a pitch stands on the pitch axis, from the pitch in double precision. */
    private fun xOf(hz: Double): Float = (log10(hz / PlotAxis.MIN_HZ) / DECADES).toFloat()

    /** How far, in dB, the bands that sound could lift a level at most: the sum of their boosts. A notch is drawn as deep as that brings into the plot. */
    private fun liftOf(settings: EqSettings, bands: Int): Double {
        var lift = 0.0
        for (index in 0 until bands) {
            val band = settings.bands[index]
            if (band.type.hasGain && sounds(band) && gainOf(band) > 0f) lift += gainOf(band)
        }
        return lift
    }

    /**
     * How far from a band's own frequency the first pitch of its ladders lies, on the filters' scale; 0 for a band
     * that has none.
     *
     * On that scale a Bell and a Notch of width `Q` depend on `u = 2·Q·sinh(s)` alone, `s` being the distance from
     * the band. A Bell's level is `(u² + A²) / (u² + A⁻²)`, which begins to bend at `u ≈ 1/A` or `A`, whichever is
     * smaller; a Notch's is `u² / (1 + u²)`, which falls without end towards the band, so its ladder reaches as far
     * in as the plot can show: 18 dB down, and deeper by what the other bands lift ([lift]). A shelf and a cut bend
     * over an octave, which the pitches that are always there follow.
     */
    private fun firstStep(band: EqBand, lift: Double): Double {
        // In units of the band's half width.
        val reach = when (band.type) {
            EqBandType.Bell -> BELL_START / 10.0.pow(abs(gainOf(band)) / 40.0)
            EqBandType.Notch -> 10.0.pow((PlotAxis.EQ_LOW_DB - BEYOND_DB - lift) / 20.0)
            EqBandType.LowCut, EqBandType.LowShelf, EqBandType.HighShelf, EqBandType.HighCut -> return 0.0
        }
        val first = asinh(reach / (2.0 * held(band.width, MIN_WIDTH, MAX_WIDTH, 1f)))
        return if (first < LADDER_NEED * FilterStep) first else 0.0
    }

    /**
     * Writes a band's run into [xs] and [marks] from the index [at], rising, and returns its length: the band's own
     * pitch, marked `−1 − band`, between the ladders below and above it when [first], the distance of their first
     * pitch, is not 0.
     */
    private fun run(band: EqBand, index: Int, first: Double, xs: FloatArray, marks: FloatArray, at: Int): Int {
        val hz = frequencyOf(band)
        var length = 0
        val centre = if (first > 0.0) tan(PI * hz / RATE) else 0.0
        if (first > 0.0) {
            length = ladder(centre, first, upward = false, xs, marks, at)
            xs.reverse(at, at + length)
        }
        xs[at + length] = PlotAxis.frequency(hz)
        marks[at + length] = -1f - index
        length++
        if (first > 0.0) length += ladder(centre, first, upward = true, xs, marks, at + length)
        return length
    }

    /**
     * Writes one ladder into [xs] and [marks] from the index [at], in the order it leaves the band, and returns its
     * length. [centre] is the band's own place on the filters' scale as `tan(ω/2)`; the pitches lie at `first`,
     * `first·1.5`, `first·1.5²`… from it on the logarithm of that scale, above or below, until the next step would be
     * nearly as long as the pitches that are always there are apart, or the plot's edge is passed.
     */
    private fun ladder(centre: Double, first: Double, upward: Boolean, xs: FloatArray, marks: FloatArray, at: Int): Int {
        var distance = first
        var step = first
        var count = 0
        while (count < LADDER_SIDE && step < LADDER_END * FilterStep) {
            val ratio = exp(distance)
            val x = xOf(RATE / PI * atan(if (upward) centre * ratio else centre / ratio))
            if (x < 0f || x > 1f) break
            xs[at + count] = x
            marks[at + count] = LADDER
            count++
            step = distance * (LADDER_RATIO - 1.0)
            distance += step
        }
        return count
    }

    /**
     * Merges the rising run of [length] points that lies from the index [from] into the rising row of [count] points
     * at the start of the same arrays, and returns the row's new count. The row grows towards the run and never
     * reaches it: a row holds [MAX_POINTS] at most.
     */
    private fun merged(xs: FloatArray, marks: FloatArray, count: Int, from: Int, length: Int): Int {
        var row = count - 1
        var run = from + length - 1
        var to = count + length - 1
        while (run >= from) {
            if (row >= 0 && xs[row] > xs[run]) {
                xs[to] = xs[row]
                marks[to] = marks[row]
                row--
            } else {
                xs[to] = xs[run]
                marks[to] = marks[run]
                run--
            }
            to--
        }
        return count + length
    }

    /**
     * Makes one point of every two of the rising row that lie within [JOIN] of each other, and returns the row's new
     * count: the row then rises strictly. Of the two, a band's own pitch is kept before one that is always there,
     * and either before a ladder's.
     */
    private fun joined(xs: FloatArray, marks: FloatArray, count: Int): Int {
        var kept = 0
        for (index in 0 until count) {
            if (kept > 0 && xs[index] - xs[kept - 1] <= JOIN) {
                if (rank(marks[index]) > rank(marks[kept - 1])) {
                    xs[kept - 1] = xs[index]
                    marks[kept - 1] = marks[index]
                }
            } else {
                xs[kept] = xs[index]
                marks[kept] = marks[index]
                kept++
            }
        }
        return kept
    }

    /** Which of two pitches at one place is kept: the higher. */
    private fun rank(mark: Float): Int = when {
        mark >= 0f -> 2
        mark == LADDER -> 1
        else -> 3
    }
}
