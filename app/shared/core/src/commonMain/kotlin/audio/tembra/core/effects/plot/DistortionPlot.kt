package audio.tembra.core.effects.plot

import audio.tembra.core.curve.HandleLimit
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import kotlin.math.abs
import kotlin.math.roundToInt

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

    /** The id of the one handle. */
    const val DRIVE: String = "drive"

    private const val CENTRE = 0.5f

    /** Two heights of the curve closer than this, in the plot's units, are the same height to a pointer. */
    private const val SAME_HEIGHT = 1e-6

    /** What the bisection counts as "above": far finer than [SAME_HEIGHT], coarser than the arithmetic's own noise. */
    private const val ABOVE = 1e-12

    /** Halving Drive's range this often places it to a part in a thousand million. */
    private const val BISECTION_STEPS = 30

    private val HandleX = PlotAxis.sample(HANDLE_INPUT)

    private val DriveHandle = PlotHandle(id = DRIVE, horizontal = null, vertical = DistortionSettings.Drive, limit = HandleLimit.box(HandleX, 0f, HandleX, 1f))

    private val Handles: List<PlotHandle> = listOf(DriveHandle)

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
     * The plot's handles, the same list for every [settings]: `drive`, which moves up and down on the curve at
     * [HANDLE_INPUT] and sets Drive.
     */
    fun handles(settings: DistortionSettings): List<PlotHandle> = Handles

    /**
     * [settings] after [handle] was dragged to ([x], [y]) of the plot: the Drive whose curve passes at the height [y]
     * where the handle sits, found by bisection, since the curve's shoulder falls as Drive rises. Only Drive changes.
     *
     * The shoulder falls from the diagonal at Drive 0 down to a lowest height, which it reaches where the −12 dB
     * sample the level is held at has met the ceiling on both sides (Drive 52 % for Tube, 60 % for Tape, 40 % for
     * Clip) and keeps from there on. A pointer at or below that height therefore reads the first Drive that reaches
     * it; a Drive beyond is set with the knob. A drag that leaves the handle at the height it has returns [settings]
     * themselves, so a press on the handle of a Drive beyond that point does not pull it back; so does a drag at
     * Mix 0, where the curve does not move with Drive, and one of another plot's handle.
     */
    fun drag(settings: DistortionSettings, handle: PlotHandle, x: Float, y: Float): DistortionSettings {
        if (handle.id != DRIVE || y.isNaN()) return settings
        val character = settings.character
        val mix = mixOf(settings)
        val highest = shoulder(character, 0.0, mix)
        val lowest = shoulder(character, 1.0, mix)
        if (highest - lowest < SAME_HEIGHT) return settings
        val wanted = y.toDouble().coerceIn(lowest, highest)
        val target = if (wanted <= lowest + SAME_HEIGHT) lowest else wanted
        if (abs(shoulder(character, driveOf(settings), mix) - target) <= SAME_HEIGHT) return settings
        if (target >= highest - SAME_HEIGHT) return settings.copy(drive = 0f)
        // The shoulder is above the target at `below` and has reached it at `reached`.
        var below = 0.0
        var reached = 1.0
        repeat(BISECTION_STEPS) {
            val middle = (below + reached) / 2.0
            if (shoulder(character, middle, mix) > target + ABOVE) below = middle else reached = middle
        }
        return settings.copy(drive = reached.toFloat())
    }

    /**
     * [settings] after [handle] moved by [dy] steps of an arrow key or a wheel notch, up when positive: one per cent of
     * Drive each (spec FR-019). The shoulder falls as Drive rises, so a step up is less Drive. The handle does not
     * move sideways: [dx] changes nothing.
     */
    fun step(settings: DistortionSettings, handle: PlotHandle, dx: Int, dy: Int): DistortionSettings = moved(settings, handle, dy, page = false)

    /** As [step], by pages (Page Up, Page Down): ten per cent of Drive each. */
    fun page(settings: DistortionSettings, handle: PlotHandle, dx: Int, dy: Int): DistortionSettings = moved(settings, handle, dy, page = true)

    /** The plot in words, for a screen reader: what its curve shows. "Distortion: Tube, drive 35 %, mix 100 %". */
    fun describe(settings: DistortionSettings): String {
        val character = when (settings.character) {
            DistortionCharacter.Tube -> "Tube"
            DistortionCharacter.Tape -> "Tape"
            DistortionCharacter.Clip -> "Clip"
        }
        return "Distortion: $character, drive ${DistortionSettings.Drive.format(settings.drive)}, mix ${DistortionSettings.Mix.format(settings.mix)}"
    }

    /** What [handle] reads beside it while it is held: Drive, "35 %". Empty for another plot's handle. */
    fun readout(settings: DistortionSettings, handle: PlotHandle): String =
        if (handle.id == DRIVE) DistortionSettings.Drive.format(settings.drive) else ""

    /** What [handle] says as its state to a screen reader (spec FR-066): Drive, said as it reads, "35 %". Empty for another plot's handle. */
    fun words(settings: DistortionSettings, handle: PlotHandle): String =
        if (handle.id == DRIVE) DistortionSettings.Drive.words(settings.drive) else ""

    /**
     * What a pointer over the plot at ([x], [y]) reads: the level in and the level out at that place, as shares of
     * the wave's full swing. "In 70 % · Out 24 %".
     */
    fun hover(x: Float, y: Float): String = "In ${share(x)}${PlotWords.SEPARATOR}Out ${share(y)}"

    private fun moved(settings: DistortionSettings, handle: PlotHandle, dy: Int, page: Boolean): DistortionSettings =
        if (handle.id != DRIVE || dy == 0) settings else settings.copy(drive = DriveHandle.upward(settings.drive, -dy, page))

    /** The curve's height where the handle sits, at [drive]. */
    private fun shoulder(character: DistortionCharacter, drive: Double, mix: Double): Double =
        (Saturator.curve(HANDLE_INPUT.toDouble(), character, drive, mix) + 1.0) * 0.5

    /** The sample at [position] of an axis as a signed share of full scale: "70 %", "−50 %". */
    private fun share(position: Float): String {
        val percent = (PlotAxis.sampleAt(position.coerceIn(0f, 1f)) * 100f).roundToInt()
        return if (percent < 0) "−${-percent} %" else "$percent %"
    }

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
