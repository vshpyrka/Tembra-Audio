package audio.tembra.core.effects.plot

import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.effects.DistortionSettings

/**
 * What the distortion's plot draws and how its handle maps back to Drive (feature 013, spec FR-022, FR-037;
 * contracts/effect-dsp.md "Distortion": Curve, Handle; research R10).
 *
 * The curve is the sound going out against the sound coming in across the wave's whole swing: `x = (in + 1) / 2` and
 * `y = (out + 1) / 2` for `in` from −1 to 1, with `out = (1 − mix)·in + mix·k·S(g·in)`. The shaper is made of lines
 * and parabolas, so the curve is exact: per side a line from the centre, one quadratic knee and a flat top (two lines
 * for Clip, whose corner is sharp), and the plain diagonal at Drive 0 or Mix 0. Tone and Output are not part of it.
 */
object DistortionPlot {

    /** The input the Drive handle sits at, on the curve's upper shoulder. */
    const val HANDLE_INPUT: Float = 0.7f

    private const val CENTRE = 0.5f

    /**
     * Fills [into] with the distortion's picture: the curve, the dashed diagonal behind it as the second curve, the
     * Drive handle on the curve at [HANDLE_INPUT] and the mark at the centre as the point after it. Allocates nothing.
     */
    fun fill(settings: DistortionSettings, into: PlotFrame) {
        into.reset()
        val character = settings.character
        val drive = driveOf(settings)
        val mix = mixOf(settings)
        val curve = into.curves[0]
        if (drive == 0.0 || mix == 0.0) {
            curve.moveTo(0f, 0f)
            curve.lineTo(CENTRE, CENTRE)
            curve.lineTo(1f, 1f)
        } else {
            val gain = Saturator.gain(drive)
            val level = Saturator.level(character, drive)
            val slope = 1.0 - mix + mix * level * gain
            lowerSide(
                curve = curve,
                ceiling = Saturator.ceiling(character, drive, positive = false),
                softness = Saturator.softness(character, drive, positive = false),
                gain = gain,
                level = level,
                mix = mix,
                slope = slope,
                edge = Saturator.curve(-1.0, character, drive, mix),
            )
            upperSide(
                curve = curve,
                ceiling = Saturator.ceiling(character, drive, positive = true),
                softness = Saturator.softness(character, drive, positive = true),
                gain = gain,
                level = level,
                mix = mix,
                slope = slope,
                edge = Saturator.curve(1.0, character, drive, mix),
            )
        }
        val reference = into.curves[1]
        reference.moveTo(0f, 0f)
        reference.lineTo(1f, 1f)
        into.curveCount = 2

        into.point(0, PlotAxis.sample(HANDLE_INPUT), at(Saturator.curve(HANDLE_INPUT.toDouble(), character, drive, mix)))
        into.point(1, CENTRE, CENTRE)
        into.pointCount = 2
        into.handleCount = 1
    }

    /** The curve's height at the horizontal position [x] of the plot, both 0…1. Allocates nothing. */
    fun heightAt(settings: DistortionSettings, x: Float): Float =
        at(Saturator.curve(PlotAxis.sampleAt(x).toDouble(), settings.character, driveOf(settings), mixOf(settings)))

    /**
     * The lower side, from the left edge to the centre: the flat bottom, the knee and the line, in the order they are
     * drawn. The side's shaped sound is `−level·ceiling·Qs(gain·|in| / ceiling, softness)`; [slope] is the curve's
     * slope through the centre and [edge] its value at `in = −1`.
     */
    private fun lowerSide(curve: MutableCurve, ceiling: Double, softness: Double, gain: Double, level: Double, mix: Double, slope: Double, edge: Double) {
        val kneeStart = ceiling * (1.0 - softness) / gain
        val kneeMiddle = ceiling / gain
        val kneeEnd = ceiling * (1.0 + softness) / gain
        val top = mix * level * ceiling
        when {
            kneeStart >= 1.0 -> curve.moveTo(at(-1.0), at(-slope))
            softness == 0.0 -> {
                curve.moveTo(at(-1.0), at(-(1.0 - mix) - top))
                curve.lineTo(at(-kneeStart), at(-slope * kneeStart))
            }
            kneeEnd < 1.0 -> {
                curve.moveTo(at(-1.0), at(-(1.0 - mix) - top))
                curve.lineTo(at(-kneeEnd), at(-(1.0 - mix) * kneeEnd - top))
                curve.quadTo(at(-kneeMiddle), at(-slope * kneeMiddle), at(-kneeStart), at(-slope * kneeStart))
            }
            else -> {
                val control = controlOfPart(kneeStart, kneeMiddle, kneeEnd)
                curve.moveTo(at(-1.0), at(edge))
                curve.quadTo(at(-control), at(-slope * control), at(-kneeStart), at(-slope * kneeStart))
            }
        }
        if (kneeStart > 0.0) curve.lineTo(CENTRE, CENTRE)
    }

    /** The upper side, from the centre to the right edge: the line, the knee and the flat top. */
    private fun upperSide(curve: MutableCurve, ceiling: Double, softness: Double, gain: Double, level: Double, mix: Double, slope: Double, edge: Double) {
        val kneeStart = ceiling * (1.0 - softness) / gain
        val kneeMiddle = ceiling / gain
        val kneeEnd = ceiling * (1.0 + softness) / gain
        val top = mix * level * ceiling
        if (kneeStart >= 1.0) {
            curve.lineTo(at(1.0), at(slope))
            return
        }
        if (kneeStart > 0.0) curve.lineTo(at(kneeStart), at(slope * kneeStart))
        when {
            softness == 0.0 -> curve.lineTo(at(1.0), at(1.0 - mix + top))
            kneeEnd < 1.0 -> {
                curve.quadTo(at(kneeMiddle), at(slope * kneeMiddle), at(kneeEnd), at((1.0 - mix) * kneeEnd + top))
                curve.lineTo(at(1.0), at(1.0 - mix + top))
            }
            else -> {
                val control = controlOfPart(kneeStart, kneeMiddle, kneeEnd)
                curve.quadTo(at(control), at(slope * control), at(1.0), at(edge))
            }
        }
    }

    /**
     * A knee that leaves the plot is drawn as its part up to `|in| = 1`. The knee is a parabola over the input, so
     * its handle lies above the middle of its span on the line the curve arrives by, and the handle of a part that
     * starts where the knee starts lies on the same line, above the middle of the part.
     */
    private fun controlOfPart(kneeStart: Double, kneeMiddle: Double, kneeEnd: Double): Double =
        kneeStart + (kneeMiddle - kneeStart) * (1.0 - kneeStart) / (kneeEnd - kneeStart)

    /** The plot position of a sample: both axes are `(sample + 1) / 2`. */
    private fun at(sample: Double): Float = ((sample + 1.0) * 0.5).toFloat()

    private fun driveOf(settings: DistortionSettings): Double = unit(settings.drive, 0f)

    private fun mixOf(settings: DistortionSettings): Double = unit(settings.mix, 1f)

    /** [value] inside 0…1, and [fallback] for a value that is not a number: a document may hold anything. */
    private fun unit(value: Float, fallback: Float): Double = (if (value.isNaN()) fallback else value.coerceIn(0f, 1f)).toDouble()
}
