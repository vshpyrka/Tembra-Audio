package audio.tembra.core.effects.plot

import audio.tembra.core.curve.HandleLimit
import audio.tembra.core.curve.MutableCurve
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import kotlin.math.pow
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

    /** An amplitude ten times as large is 20 dB more. */
    private const val DB_PER_DECADE = 20.0

    private val HandleX = PlotAxis.sample(HANDLE_INPUT)

    /** The handle keeps its place across the plot; how far up or down the finger has gone is left as it is, beyond the plot too ([drag]). */
    private val DriveHandle = PlotHandle(id = DRIVE, horizontal = null, vertical = DistortionSettings.Drive, limit = HandleLimit.axis(horizontal = false, at = HandleX))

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
     * Where the part of the curve begins that a wave reaches whose peak is [peakDb] dBFS (spec FR-075; contracts/
     * effect-dsp.md "Distortion": Live). The wave swings from −p to p for its peak as a share of full scale,
     * `p = 10^(peakDb / 20)`, at most 1, so the part runs across the plot from `(1 − p) / 2` here to `(1 + p) / 2`
     * ([reachEnd]), as far to both sides of the centre mark. A peak that is not a number reaches nothing: both ends are
     * the centre. Allocates nothing.
     */
    fun reachStart(peakDb: Float): Float = PlotAxis.sample(-amplitude(peakDb))

    /** Where the part of the curve ends that a wave with the peak [peakDb] reaches: [reachStart]'s mirror about the centre. */
    fun reachEnd(peakDb: Float): Float = PlotAxis.sample(amplitude(peakDb))

    /**
     * The plot's handles, the same list for every [settings]: `drive`, which stands on the curve at [HANDLE_INPUT] and
     * sets Drive when it is dragged up and down ([drag]).
     */
    fun handles(settings: DistortionSettings): List<PlotHandle> = Handles

    /**
     * [settings] after [handle], taken while Drive was [pressedDrive] and the handle stood at the height [pressedY] of
     * the plot, was dragged to the height [y]: Drive follows the finger's travel up and down, the plot's whole height
     * being Drive's whole range, from the Drive it was taken at and held at both ends of the range. Down is more
     * Drive, which is the way the curve's shoulder goes. Only Drive changes, and what else [settings] hold by now is
     * kept; a finger back where it took the handle gives [pressedDrive] back exactly. The heights may lie beyond the
     * plot: the travel is what is read, not the place.
     *
     * The handle itself stays on the curve at [HANDLE_INPUT] ([fill]), wherever the curve passes there. Its height
     * tells Drive apart only up to where the shoulder stops falling, which is where the −12 dB sample the level is
     * held at has met the ceiling on both sides (Drive 52 % for Tube, 60 % for Tape, 40 % for Clip); until 2026-11-24
     * the drag read Drive from that height, so the handle could set no more than that. Beyond it the handle rests
     * while the finger goes on and Drive with it.
     *
     * A drag that changes nothing returns [settings] themselves, as does one of another plot's handle and one without
     * a height.
     */
    fun drag(settings: DistortionSettings, handle: PlotHandle, pressedDrive: Float, pressedY: Float, y: Float): DistortionSettings {
        if (handle.id != DRIVE || y.isNaN() || pressedY.isNaN()) return settings
        val setting = DistortionSettings.Drive
        val pressed = setting.clamp(pressedDrive)
        val travel = pressedY - y
        val drive = if (travel == 0f) pressed else setting.valueOf((setting.travelOf(pressed) + travel).coerceIn(0f, 1f))
        return if (drive == settings.drive) settings else settings.copy(drive = drive)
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

    /** A peak in dBFS as a share of full scale, 0…1; nothing for one that is not a number. */
    private fun amplitude(peakDb: Float): Float = if (peakDb.isNaN()) 0f else 10.0.pow(peakDb / DB_PER_DECADE).toFloat().coerceIn(0f, 1f)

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
