package audio.tembra.ui.devtools

import audio.tembra.core.effects.EffectType
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What the curve gallery writes and says (feature 013, contracts/curve-toolkit.md §C), kept as data so tests assert the
 * exact text. A developer's view: English only, never shown in a release build.
 */
internal object CurveGalleryCopy {
    const val freeHeading = "Free curve"
    const val freeHint = "Drag a point, a handle or the curve itself. The dashed box is the curve's bounding box; the beads are the ends of its straight pieces."
    const val freePlot = "Free curve of three segments, with its points and handles"
    const val shapesHeading = "Effect shapes"
    const val shapesHint = "Each effect's curve from its plot mathematics alone: no project, no engine, no sound."
    const val glideHeading = "Glide"
    const val glideHint = "The curve between a sharp corner of two straight segments and a rounded one of a single segment."
    const val glidePlot = "The curve between a sharp corner and a rounded one"
    const val thinningHeading = "Thinning"
    const val thinningHint = "Drag across the plot to draw a stroke. The beads are the points kept of it: no dropped point lies further than the tolerance from the line between them."
    const val thinningPlot = "A stroke and the points kept of it"
    const val thinningTolerance = "Thinning tolerance"
    const val bendHeading = "Bend"
    const val bendHint = "Drag the handle up or down to bend the stretch between its two points; a double tap on it makes the stretch straight. Tap the plot to cut the stretch there, and beside the dashed box to make it whole again."
    const val bendPlot = "A stretch between two points, with its bend handle"
    const val bendHandle = "Bend handle"

    const val tolerance = "Tolerance"
    const val progress = "Progress"
    const val moveUp = "Move up"
    const val moveDown = "Move down"

    /** What the line under the free curve reads before any touch, and after one farther than a finger's width from the curve. */
    const val touchHint = "Touch near the curve to mark its nearest point."
    const val nothingNear = "No point of the curve within 22 dp of the touch."

    /** What the line under the bend's plot reads while the stretch is whole. */
    const val bendWhole = "Tap the stretch to cut it in two."

    /** What it reads once a tap has cut the stretch: "Cut at 30 % of its length: both parts keep the shape." */
    fun bendCut(share: Float): String = "Cut at ${percent(share)} of its length: both parts keep the shape."

    /** What it reads after a touch within a finger's width: "Nearest point 12.4 dp from the touch." */
    fun nearest(distanceDp: Float): String = "Nearest point ${dp(distanceDp)} from the touch."

    /** The count of the curve's straight pieces: "14 straight pieces". */
    fun pieces(count: Int): String = if (count == 1) "1 straight piece" else "$count straight pieces"

    /** A length on the screen with at most one decimal: "2 dp", "0.3 dp". */
    fun dp(value: Float): String {
        val tenths = (value * 10f).roundToInt()
        return if (tenths % 10 == 0) "${tenths / 10} dp" else "${tenths / 10}.${tenths % 10} dp"
    }

    /** How many of a stroke's points are kept: "Kept 7 of 161 points". */
    fun keptPoints(kept: Int, count: Int): String = "Kept $kept of ${if (count == 1) "1 point" else "$count points"}"

    /** A share of a control's travel as a percentage with one decimal: "0.9 %", "10.0 %". */
    fun travel(share: Float): String {
        val tenths = (share * 1000f).roundToInt()
        return "${tenths / 10}.${tenths % 10} %"
    }

    /** A share of the way as a percentage: "50 %". */
    fun percent(share: Float): String = "${(share * 100f).roundToInt()} %"

    /** A position in a plot's unit square, across then up, in hundredths: "0.36 · 0.80". */
    fun position(x: Float, y: Float): String = "${hundredths(x)} · ${hundredths(y)}"

    /**
     * The free curve's point [point] as a screen reader names it: "Free curve, point 2" for a point the curve passes
     * through, "Free curve, point 2, arriving handle" and "Free curve, point 2, leaving handle" for the handles beside it.
     */
    fun point(point: Int): String = when (point % POINTS_PER_SEGMENT) {
        0 -> "$freeHeading, point ${point / POINTS_PER_SEGMENT + 1}"
        1 -> "$freeHeading, point ${point / POINTS_PER_SEGMENT + 1}, leaving handle"
        else -> "$freeHeading, point ${point / POINTS_PER_SEGMENT + 2}, arriving handle"
    }

    /** An effect by its name. */
    fun effect(type: EffectType): String = when (type) {
        EffectType.Distortion -> "Distortion"
        EffectType.ParametricEq -> "Parametric EQ"
        EffectType.Compressor -> "Compressor"
        EffectType.Reverb -> "Reverb"
        EffectType.Delay -> "Delay"
    }

    /** The gain of an equaliser's band by its number, from 1: "Band 2 gain". */
    fun bandGain(number: Int): String = "Band $number gain"

    /** The slider under an effect's shape as a screen reader names it: "Compressor, Threshold". */
    fun shapeSlider(effect: String, setting: String): String = "$effect, $setting"

    /** The points a cubic segment adds to a curve: two handles and its end. */
    private const val POINTS_PER_SEGMENT = 3

    private fun hundredths(value: Float): String {
        val hundredths = (value * 100f).roundToInt()
        val sign = if (hundredths < 0) "−" else ""
        val whole = abs(hundredths) / 100
        val part = abs(hundredths) % 100
        return "$sign$whole.${if (part < 10) "0" else ""}$part"
    }
}
