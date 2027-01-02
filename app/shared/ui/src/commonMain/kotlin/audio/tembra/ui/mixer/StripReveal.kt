package audio.tembra.ui.mixer

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt

/**
 * How much of a strip's full-form controls (the VU dial and the pan knob) shows while the sheet moves between its half
 * and full heights: 0 at the half height, 1 at the full one. The value is read in layout and draw only, so a strip
 * follows the sheet, under a finger or an animation, without recomposing.
 */
internal fun interface StripReveal {
    fun fraction(): Float

    companion object {
        /** Everything the form has, at once: the mixer's own window and a sheet with one height. */
        val Shown = StripReveal { 1f }
    }
}

/**
 * The fraction of the way from [halfPx] to [fullPx] a sheet showing [visiblePx] of itself has come. Anchors with no room
 * between them have no way to follow: [Float.NaN], and the form decides.
 */
internal fun revealFraction(visiblePx: Float, halfPx: Float, fullPx: Float): Float =
    if (fullPx <= halfPx) Float.NaN else ((visiblePx - halfPx) / (fullPx - halfPx)).coerceIn(0f, 1f)

/**
 * Opens the content downwards with [reveal]: it is measured at its own size and takes that share of its height, so what
 * is under it is pushed down instead of jumping, and it fades in once there is room to see it.
 */
internal fun Modifier.revealedBy(reveal: StripReveal): Modifier = this
    .graphicsLayer {
        val fraction = reveal.fraction()
        alpha = ((fraction - FADE_FROM) / (1f - FADE_FROM)).coerceIn(0f, 1f)
        // Whole, the controls may draw past their bounds (a focus ring); on the way the block's edge cuts them.
        clip = fraction < 1f
    }
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, (placeable.height * reveal.fraction()).roundToInt()) { placeable.place(0, 0) }
    }

/** The share of the way after which the controls begin to fade in. */
private const val FADE_FROM = 0.2f
