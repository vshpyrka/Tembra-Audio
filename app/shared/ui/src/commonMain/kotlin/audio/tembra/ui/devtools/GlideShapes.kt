package audio.tembra.ui.devtools

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.MutableCurve

/**
 * The two shapes the curve gallery glides between (feature 013, contracts/curve-toolkit.md §C; spec User Story 7,
 * scenario 3), in a plot's unit square: they share their ends and differ in the number and the kind of their segments,
 * which is what `CurveMorph` is for.
 */
internal object GlideShapes {
    private const val LEFT = 0.1f
    private const val MIDDLE = 0.5f
    private const val RIGHT = 0.9f
    private const val FOOT = 0.2f
    private const val TIP = 0.85f

    /** A sharp corner: two straight segments that meet at a tip. */
    val Corner: Curve = MutableCurve(capacity = 2).apply {
        moveTo(LEFT, FOOT)
        lineTo(MIDDLE, TIP)
        lineTo(RIGHT, FOOT)
    }.toCurve()

    /** The same corner rounded: one quadratic segment between the same ends, with the tip as its handle. */
    val Rounded: Curve = MutableCurve(capacity = 1).apply {
        moveTo(LEFT, FOOT)
        quadTo(MIDDLE, TIP, RIGHT, FOOT)
    }.toCurve()
}
