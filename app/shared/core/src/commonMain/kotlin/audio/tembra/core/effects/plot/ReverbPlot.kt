package audio.tembra.core.effects.plot

import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.curve.ThroughPoints
import audio.tembra.core.effects.ReverbSettings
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

    /**
     * Fills [into] with the reverb's picture: the ring as the main curve and the highs' as the second, the plain
     * sound's bar, the marker at the pre-delay, and the three handles: the ring's end on the baseline, the marker's
     * at the top of the plot, and the ring's start at the height Mix sets. Allocates nothing once the frame has been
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
        into.point(1, startX, 1f)
        into.point(2, startX, mix.toFloat())
        into.pointCount = 3
        into.handleCount = 3
    }

    /** The marker's label: the pre-delay as its knob reads it, "20 ms". */
    fun markerLabel(settings: ReverbSettings): String = ReverbSettings.PreDelay.format(settings.preDelayMs)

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
