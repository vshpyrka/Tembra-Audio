package audio.tembra.core.effects.plot

import audio.tembra.core.curve.ThroughPoints
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.SettingUnit
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlin.math.sqrt

/**
 * What the delay's plot draws and how its handles map back to the time, Mix and Feedback (feature 013, spec FR-035,
 * FR-037; contracts/effect-dsp.md "Delay": Curve, Handles; research R12).
 *
 * Level against time. In time with the project the axis is in the project's beats, `x = sqrt(beats / 8)`, with a
 * line on each beat; free, it is in seconds, `x = sqrt(t / 12 s)`. The plain sound is a bar at the left edge of
 * height `1 − mix`. Echo `n`, from 1 to [MAX_ECHOES], is a bar at `n` times the delay's time of height
 * `mix·feedback^(n − 1)`; the first that falls below [ECHO_FLOOR] and every one after it are left out. One falling
 * curve runs through the tops. With ping-pong a middle line divides the plot: odd echoes stand above it (left), even
 * echoes hang below it (right), each side at half the scale, and the curve is mirrored below the line.
 */
object DelayPlot {

    /** The most echoes the plot draws. */
    const val MAX_ECHOES: Int = 6

    /** The floor as the decimal figure the heights are compared with. */
    private const val FLOOR = 0.001

    /** An echo lower than this is not drawn. */
    const val ECHO_FLOOR: Float = FLOOR.toFloat()

    /** With ping-pong the middle line lies here, and a level of 1 reaches from it to the plot's edge. */
    private const val MIDDLE = 0.5f

    private const val MILLISECONDS = 1000.0
    private const val BEAT_LINES = 8
    private val SecondLines = floatArrayOf(0.5f, 1f, 2f, 4f, 8f)

    private val BeatLabels: List<String> = List(BEAT_LINES) { (it + 1).toString() }
    private val SecondLabels: List<String> = SecondLines.map { SettingUnit.Seconds.format(it) }

    /**
     * Fills [into] with the delay's picture for a project at [tempo] in [signature]: the plain sound's bar and the
     * echoes' (those left out keep their place behind the count with no height), the curve through the tops and with
     * ping-pong its mirror as the second curve, the two handles on the first and the second echo's tops, the beat or
     * second lines, and the middle line as the baseline with ping-pong. A note value is as long in beats as
     * [signature] makes it; on the beat axis the picture does not move with [tempo]. Allocates nothing.
     */
    fun fill(settings: DelaySettings, tempo: Tempo, signature: TimeSignature, into: PlotFrame) {
        into.reset()
        val mix = held(settings.mix, 0f, 1f, 0.3f)
        val feedback = held(settings.feedback, 0f, 0.95f, 0.35f)
        val pingPong = settings.pingPong
        val middle = if (pingPong) MIDDLE else 0f
        val scale = if (pingPong) 0.5 else 1.0
        // The time between echoes and the axis's end, both in beats or both in seconds.
        val time = if (settings.sync) settings.note.beatsOf(signature) else held(settings.timeMs, 1f, 2000f, 350f) / MILLISECONDS
        val span = if (settings.sync) PlotAxis.BEATS_SPAN else PlotAxis.TIME_SPAN_SECONDS

        val plain = ((1.0 - mix) * scale).toFloat()
        into.bar(0, 0f, if (pingPong) MIDDLE - plain else 0f, middle + plain)

        val xs = into.rowX(MAX_ECHOES)
        val ys = into.rowY(MAX_ECHOES)
        var height = mix
        var drawn = 0
        var leftOut = false
        for (echo in 1..MAX_ECHOES) {
            val x = sqrt(echo * time / span).toFloat()
            val reach = (height * scale).toFloat()
            val tip = if (pingPong && echo % 2 == 0) middle - reach else middle + reach
            if (height < FLOOR) leftOut = true
            if (leftOut) {
                into.bar(echo, x, middle, middle)
            } else {
                into.bar(echo, x, middle, tip)
                xs[drawn] = x
                ys[drawn] = middle + reach
                drawn++
            }
            if (echo <= 2) into.point(echo - 1, x, tip)
            height *= feedback
        }
        into.barCount = 1 + drawn
        into.pointCount = 2
        into.handleCount = 2

        ThroughPoints.monotone(xs, ys, drawn, into.curves[0])
        into.curveCount = 1
        if (pingPong) {
            for (index in 0 until drawn) ys[index] = 2f * MIDDLE - ys[index]
            ThroughPoints.monotone(xs, ys, drawn, into.curves[1])
            into.curveCount = 2
        }

        if (settings.sync) {
            for (beat in 1..BEAT_LINES) into.gridX[beat - 1] = sqrt(beat.toDouble() / span).toFloat()
            into.gridXCount = BEAT_LINES
        } else {
            for (index in SecondLines.indices) into.gridX[index] = PlotAxis.time(SecondLines[index])
            into.gridXCount = SecondLines.size
        }
        into.baseline = middle
    }

    /**
     * The labels of the frame's upright grid lines, in their order: the beats "1" to "8" in time with the project,
     * seconds when free (spec FR-035).
     */
    fun gridLabels(settings: DelaySettings): List<String> = if (settings.sync) BeatLabels else SecondLabels

    /** [value] inside [low]…[high], and [fallback] for a value that is not a number: a document may hold anything. */
    private fun held(value: Float, low: Float, high: Float, fallback: Float): Double = (if (value.isNaN()) fallback else value.coerceIn(low, high)).toDouble()
}
