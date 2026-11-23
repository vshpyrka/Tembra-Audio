package audio.tembra.core.effects.plot

import audio.tembra.core.curve.HandleLimit
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.curve.ThroughPoints
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.SettingUnit
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What the reverb's plot draws and how its handles map back to Decay, Pre-delay and Mix (feature 013, spec FR-032,
 * FR-037; contracts/effect-dsp.md "Reverb": Curve, Handles; research R11).
 *
 * Level against time: `x = sqrt(t / 12 s)` and `y` the linear level. The plain sound is a bar at the left edge of
 * height `1 − mix`. The ring is `mix·10^(−3·(t − pre) / decay)` from the pre-delay to the pre-delay plus Decay, where
 * it has fallen by 60 dB: [RING_POINTS] points evenly spaced in time, drawn through without ever rising. The highs'
 * curve is the same over `decayHigh = decay·(1 − 0.85·damping)`, never under 0.1 s, so it ends sooner as Damping
 * grows and lies on the ring at 0 %. A dashed marker stands at the pre-delay.
 */
object ReverbPlot {

    /** The points each of the two curves is drawn through. */
    const val RING_POINTS: Int = 24

    /** The ring has fallen by 60 dB when Decay has passed: three decades of level. */
    private const val DECADES = 3.0

    /** How much sooner the highs die at full Damping, and the shortest they ever take, in seconds. */
    private const val DAMPING_REACH = 0.85
    private const val MIN_DECAY_HIGH = 0.1

    private const val MILLISECONDS = 1000.0

    /** The id of the handle at the ring's end. */
    const val DECAY: String = "decay"

    /** The id of the marker's handle. */
    const val PRE_DELAY: String = "preDelay"

    /** The id of the handle at the ring's start. */
    const val MIX: String = "mix"

    /** Where the shortest ring ends without a pre-delay, and the longest after the longest pre-delay. */
    private val DecayStart = PlotAxis.time(0.2f)
    private val DecayEnd = PlotAxis.time(10.2f)

    /** Where the longest pre-delay, 200 ms, stands. */
    private val PreDelayEnd = PlotAxis.time(0.2f)

    /**
     * The Mix up to which the marker's handle stands at the top of its line; above it the ring's start has come into the
     * upper half of the plot, and the marker's handle stands at the line's foot.
     */
    const val MARKER_HANDLE_AT_TOP_UP_TO: Float = 0.5f

    private val DecayHandle = PlotHandle(id = DECAY, horizontal = ReverbSettings.Decay, vertical = null, limit = HandleLimit.box(DecayStart, 0f, DecayEnd, 0f))

    // Sideways only, and its height is the frame's to say: the limit holds the position across and leaves it alone up and down.
    private val PreDelayHandle = PlotHandle(id = PRE_DELAY, horizontal = ReverbSettings.PreDelay, vertical = null, limit = HandleLimit.between(0f, PreDelayEnd))
    private val MixHandle = PlotHandle(id = MIX, horizontal = null, vertical = ReverbSettings.Mix, limit = HandleLimit.box(0f, 0f, 1f, 1f))
    private val Handles: List<PlotHandle> = listOf(DecayHandle, PreDelayHandle, MixHandle)

    /**
     * Fills [into] with the reverb's picture: the ring as the main curve and the highs' as the second, the plain
     * sound's bar, the marker at the pre-delay, and the three handles: the ring's end on the baseline, the marker's
     * at an end of the marker's line, and the ring's start on that line at the height Mix sets. The marker's handle
     * takes the end of the line that is farther from the ring's start, the top up to [MARKER_HANDLE_AT_TOP_UP_TO] of Mix
     * and the foot above it: the two never come to share a place, so each can be taken hold of at every Mix (at the top
     * alone, the ring's start at 100 % would lie on the marker's handle). Allocates nothing once the frame has been
     * filled with a reverb before.
     */
    fun fill(settings: ReverbSettings, into: PlotFrame) {
        into.reset()
        val decay = held(settings.decaySeconds, 0.2f, 10f, 1.8f)
        val start = held(settings.preDelayMs, 0f, 200f, 20f) / MILLISECONDS
        val damping = held(settings.damping, 0f, 1f, 0.4f)
        val mix = held(settings.mix, 0f, 1f, 0.25f)

        ring(into, into.curves[0], start, decay, mix)
        ring(into, into.curves[1], start, max(MIN_DECAY_HIGH, decay * (1.0 - DAMPING_REACH * damping)), mix)
        into.curveCount = 2

        into.bar(0, 0f, 0f, (1.0 - mix).toFloat())
        into.barCount = 1

        val startX = at(start)
        into.markers[0] = startX
        into.markerCount = 1

        into.point(0, at(start + decay), 0f)
        into.point(1, startX, if (mix > MARKER_HANDLE_AT_TOP_UP_TO) 0f else 1f)
        into.point(2, startX, mix.toFloat())
        into.pointCount = 3
        into.handleCount = 3
    }

    /** The marker's label: the pre-delay as its knob reads it, "20 ms". */
    fun markerLabel(settings: ReverbSettings): String = ReverbSettings.PreDelay.format(settings.preDelayMs)

    /**
     * The plot's handles, the same list for every [settings], in the contract's order: `decay`, the ring's end, which
     * moves sideways along the baseline; `preDelay`, the marker's, which moves sideways with the marker, at the end of
     * its line that [fill] gives it; `mix`, the ring's start, which moves up and down on the marker.
     */
    fun handles(settings: ReverbSettings): List<PlotHandle> = Handles

    /**
     * [settings] after [handle] was dragged to ([x], [y]) of the plot. `decay`: the ring ends at the time at [x], so
     * Decay is that time less the pre-delay. `preDelay`: the pre-delay is the time at [x]. `mix`: Mix is the level at
     * [y]. Each is held inside its range, and only that setting changes; another plot's handle changes nothing.
     */
    fun drag(settings: ReverbSettings, handle: PlotHandle, x: Float, y: Float): ReverbSettings = when (handle.id) {
        DECAY -> if (x.isNaN()) {
            settings
        } else {
            val end = PlotAxis.timeAt(x.coerceIn(DecayStart, DecayEnd))
            settings.copy(decaySeconds = ReverbSettings.Decay.clamp(end - ReverbSettings.PreDelay.clamp(settings.preDelayMs) / MILLISECONDS.toFloat()))
        }
        PRE_DELAY -> when {
            x.isNaN() -> settings
            // The end of the handle's way is the longest pre-delay itself, not the figure the axis reads back there.
            x >= PreDelayEnd -> settings.copy(preDelayMs = ReverbSettings.PreDelay.range.endInclusive)
            else -> settings.copy(preDelayMs = ReverbSettings.PreDelay.clamp(PlotAxis.timeAt(x.coerceAtLeast(0f)) * MILLISECONDS.toFloat()))
        }
        MIX -> if (y.isNaN()) settings else settings.copy(mix = ReverbSettings.Mix.clamp(y))
        else -> settings
    }

    /**
     * [settings] after [handle] moved by [dx] steps of an arrow key or a wheel notch to the right and [dy] up (spec
     * FR-019): a hundredth of the travel of Decay or of the pre-delay sideways, one per cent of Mix up and down, each
     * along the handle's own direction.
     */
    fun step(settings: ReverbSettings, handle: PlotHandle, dx: Int, dy: Int): ReverbSettings = moved(settings, handle, dx, dy, page = false)

    /** As [step], by pages (Page Up, Page Down): a tenth of a time's travel, ten per cent of Mix. */
    fun page(settings: ReverbSettings, handle: PlotHandle, dx: Int, dy: Int): ReverbSettings = moved(settings, handle, dx, dy, page = true)

    /** The plot in words, for a screen reader: "Reverb: decay 1.8 s, pre-delay 20 ms, damping 40 %, mix 25 %". */
    fun describe(settings: ReverbSettings): String =
        "Reverb: decay ${ReverbSettings.Decay.format(settings.decaySeconds)}, pre-delay ${ReverbSettings.PreDelay.format(settings.preDelayMs)}, " +
            "damping ${ReverbSettings.Damping.format(settings.damping)}, mix ${ReverbSettings.Mix.format(settings.mix)}"

    /** What [handle] reads beside it while it is held: "1.8 s", "20 ms" or "25 %". Empty for another plot's handle. */
    fun readout(settings: ReverbSettings, handle: PlotHandle): String = when (handle.id) {
        DECAY -> ReverbSettings.Decay.format(settings.decaySeconds)
        PRE_DELAY -> ReverbSettings.PreDelay.format(settings.preDelayMs)
        MIX -> ReverbSettings.Mix.format(settings.mix)
        else -> ""
    }

    /** What [handle] says as its state to a screen reader (spec FR-066): a time and a share, said as they read. Empty for another plot's handle. */
    fun words(settings: ReverbSettings, handle: PlotHandle): String = when (handle.id) {
        DECAY -> ReverbSettings.Decay.words(settings.decaySeconds)
        PRE_DELAY -> ReverbSettings.PreDelay.words(settings.preDelayMs)
        MIX -> ReverbSettings.Mix.words(settings.mix)
        else -> ""
    }

    /** What a pointer over the plot at ([x], [y]) reads: the time and the level at that place. "1.2 s · 25 %". */
    fun hover(x: Float, y: Float): String =
        PlotWords.time(PlotAxis.timeAt(x.coerceIn(0f, 1f))) + PlotWords.SEPARATOR + SettingUnit.Percent.format(y.coerceIn(0f, 1f))

    private fun moved(settings: ReverbSettings, handle: PlotHandle, dx: Int, dy: Int, page: Boolean): ReverbSettings = when (handle.id) {
        DECAY -> if (dx == 0) settings else settings.copy(decaySeconds = DecayHandle.sideways(settings.decaySeconds, dx, page))
        PRE_DELAY -> if (dx == 0) settings else settings.copy(preDelayMs = PreDelayHandle.sideways(settings.preDelayMs, dx, page))
        MIX -> if (dy == 0) settings else settings.copy(mix = MixHandle.upward(settings.mix, dy, page))
        else -> settings
    }

    /** Draws into [curve] a ring that starts at [start] seconds at the height [mix] and falls by 60 dB over [decay] seconds. */
    private fun ring(frame: PlotFrame, curve: MutableCurve, start: Double, decay: Double, mix: Double) {
        val xs = frame.rowX(RING_POINTS)
        val ys = frame.rowY(RING_POINTS)
        for (index in 0 until RING_POINTS) {
            val part = index / (RING_POINTS - 1).toDouble()
            xs[index] = at(start + decay * part)
            ys[index] = (mix * 10.0.pow(-DECADES * part)).toFloat()
        }
        ThroughPoints.monotone(xs, ys, RING_POINTS, curve)
    }

    /** The plot position of a time in seconds on the square-root axis of twelve seconds. */
    private fun at(seconds: Double): Float = sqrt(seconds / PlotAxis.TIME_SPAN_SECONDS).toFloat()

    /** [value] inside [low]…[high], and [fallback] for a value that is not a number: a document may hold anything. */
    private fun held(value: Float, low: Float, high: Float, fallback: Float): Double = (if (value.isNaN()) fallback else value.coerceIn(low, high)).toDouble()
}
