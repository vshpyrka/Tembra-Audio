package audio.tembra.core.effects.plot

import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.effects.CompressorSettings
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What the compressor's plot draws and how its handles map back to Threshold and Ratio (feature 013, spec FR-029,
 * FR-037; contracts/effect-dsp.md "Compressor": Curve, Handles; research R9).
 *
 * The curve is the level going out against the level coming in, both from −60 dB at 0 to 0 dB at 1: a line along
 * the diagonal lifted by the make-up, the knee as one quadratic segment whose handle lies at the threshold
 * (`T`, `T + M`), and the ratio's line. The knee is a parabola in dB, so the segment is the gain computer itself.
 * Where the make-up lifts the curve past 0 dB it is cut at the plot's top edge and ends there.
 */
object CompressorPlot {

    /** The Ratio handle is offered while Threshold is at most this, in dB: nearer 0 dB the curve's right end no longer moves with the ratio (spec FR-029). */
    const val RATIO_HANDLE_MAX_THRESHOLD_DB: Float = -3f

    private const val LOW = -60.0
    private const val HIGH = 0.0

    /**
     * Fills [into] with the compressor's picture: the curve, the dashed diagonal behind it as the second curve, the
     * Threshold handle on the curve at the threshold and the Ratio handle at the right edge at the level that leaves
     * for 0 dB, both held at the top edge when the make-up lifts them past it. The Ratio handle is counted while it
     * is offered and keeps its place behind the count otherwise. Allocates nothing.
     */
    fun fill(settings: CompressorSettings, into: PlotFrame) {
        into.reset()
        val threshold = held(settings.thresholdDb, -60f, 0f, -18f)
        val ratio = held(settings.ratio, 1f, 20f, 4f)
        val knee = held(settings.kneeDb, 0f, 24f, 6f)
        val makeup = held(settings.makeupDb, 0f, 24f, 0f)
        val kneeStart = threshold - knee / 2.0
        val kneeEnd = threshold + knee / 2.0

        val curve = into.curves[0]
        curve.moveTo(0f, at(CompressorCurve.outDb(LOW, threshold, ratio, knee, makeup)))
        var inside = true
        if (kneeStart > LOW) inside = lineTo(curve, LOW, min(kneeStart, HIGH), threshold, ratio, knee, makeup)
        if (inside && knee > 0.0 && kneeEnd > LOW && kneeStart < HIGH) {
            inside = kneeTo(curve, max(kneeStart, LOW), min(kneeEnd, HIGH), threshold, ratio, knee, makeup)
        }
        if (inside && kneeEnd < HIGH) lineTo(curve, max(kneeEnd, LOW), HIGH, threshold, ratio, knee, makeup)

        val reference = into.curves[1]
        reference.moveTo(0f, 0f)
        reference.lineTo(1f, 1f)
        into.curveCount = 2

        into.point(0, at(threshold), min(1f, at(CompressorCurve.outDb(threshold, threshold, ratio, knee, makeup))))
        into.point(1, 1f, min(1f, at(CompressorCurve.outDb(HIGH, threshold, ratio, knee, makeup))))
        into.handleCount = if (offersRatio(settings)) 2 else 1
        into.pointCount = into.handleCount
    }

    /**
     * The curve's height at the horizontal position [x] of the plot, both 0…1, held at the top edge: where the marker
     * of the sound coming in sits for a level in of `PlotAxis.decibelAt(x, −60, 0)`. Allocates nothing.
     */
    fun heightAt(settings: CompressorSettings, x: Float): Float {
        val inDb = PlotAxis.decibelAt(x, PlotAxis.LEVEL_LOW_DB, PlotAxis.LEVEL_HIGH_DB)
        return min(1f, PlotAxis.decibel(CompressorCurve.outDb(inDb, settings), PlotAxis.LEVEL_LOW_DB, PlotAxis.LEVEL_HIGH_DB))
    }

    private fun offersRatio(settings: CompressorSettings): Boolean = settings.thresholdDb <= RATIO_HANDLE_MAX_THRESHOLD_DB

    /**
     * Adds the straight piece of the curve from the level [from] in to the level [to] in. Returns false when the
     * curve leaves the plot through its top edge on the way: the piece then ends there and the curve is complete.
     */
    private fun lineTo(curve: MutableCurve, from: Double, to: Double, threshold: Double, ratio: Double, knee: Double, makeup: Double): Boolean {
        val outTo = CompressorCurve.outDb(to, threshold, ratio, knee, makeup)
        if (outTo <= HIGH) {
            curve.lineTo(at(to), at(outTo))
            return true
        }
        val outFrom = CompressorCurve.outDb(from, threshold, ratio, knee, makeup)
        curve.lineTo(at(from + (to - from) * (HIGH - outFrom) / (outTo - outFrom)), 1f)
        return false
    }

    /**
     * Adds the knee, or the part of it inside the plot, from the level [from] in to the level [to] in, as one
     * quadratic segment. Across the knee the level out is the parabola `f(u) = u + (1/R − 1)·(u − start)² / (2W) + M`
     * over the level in, so the segment's handle lies above the middle of its span on the tangent at its start; for
     * the whole knee that is (`T`, `T + M`). Returns false when the curve leaves the plot through its top edge on
     * the way: the segment then ends there and the curve is complete.
     */
    private fun kneeTo(curve: MutableCurve, from: Double, to: Double, threshold: Double, ratio: Double, knee: Double, makeup: Double): Boolean {
        val start = threshold - knee / 2.0
        val bend = (1.0 / ratio - 1.0) / (2.0 * knee)
        val outFrom = CompressorCurve.outDb(from, threshold, ratio, knee, makeup)
        val slopeFrom = 1.0 + 2.0 * bend * (from - start)
        val outTo = CompressorCurve.outDb(to, threshold, ratio, knee, makeup)
        if (outTo <= HIGH) {
            curve.quadTo(at((from + to) / 2.0), at(outFrom + slopeFrom * (to - from) / 2.0), at(to), at(outTo))
            return true
        }
        // f reaches 0 dB where bend·d² + d + (start + M) = 0 for d = u − start: the root on the rising side, in the form that keeps its digits.
        val offset = start + makeup
        val cut = start - 2.0 * offset / (1.0 + sqrt(max(0.0, 1.0 - 4.0 * bend * offset)))
        curve.quadTo(at((from + cut) / 2.0), at(outFrom + slopeFrom * (cut - from) / 2.0), at(cut), 1f)
        return false
    }

    /** The plot position of a level in dB: both axes run from −60 dB at 0 to 0 dB at 1. */
    private fun at(db: Double): Float = ((db - LOW) / (HIGH - LOW)).toFloat()

    /** [value] inside [low]…[high], and [fallback] for a value that is not a number: a document may hold anything. */
    private fun held(value: Float, low: Float, high: Float, fallback: Float): Double = (if (value.isNaN()) fallback else value.coerceIn(low, high)).toDouble()
}
