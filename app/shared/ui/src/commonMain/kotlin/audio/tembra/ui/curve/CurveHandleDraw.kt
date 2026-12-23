package audio.tembra.ui.curve

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * What a handle is drawn with (feature 015, contracts/curve-toolkit-additions.md §3; feature 013,
 * contracts/effects-ui.md "Design conformance"): the colours in their roles and every size in pixels, with the strokes
 * and the glow's brush as objects, resolved once per theme, density and box ([curveHandleStyle]) so that a frame
 * allocates nothing. The glow's brush is centred on the origin: a handle is drawn around its own centre.
 */
internal class CurveHandleStyle(
    /** The node, and the ring a handle is while its subject is off. */
    val node: Color,
    /** The node's bright centre. */
    val centre: Color,
    /** The keyboard's focus ring. */
    val ring: Color,
    /** The node's radius at rest and marked (pressed, dragged, focused or selected), and the rim around its centre. */
    val rest: Float,
    val grown: Float,
    val rim: Float,
    /** The side of the handle's box, whose inner circle the focus ring follows. */
    val box: Float,
    val ringWidth: Float,
    glow: Color,
    glowReach: Float,
) {
    val rimStroke = Stroke(rim)
    val ringStroke = Stroke(ringWidth)

    /** How far the glow reaches from the centre. */
    val glowRadius: Float = grown + glowReach

    /** Solid under the marked node, fading to nothing at its reach: drawn, never a shadow. */
    val glowBrush: Brush = Brush.radialGradient(
        0f to glow,
        grown / glowRadius to glow,
        1f to glow.copy(alpha = 0f),
        center = Offset.Zero,
        radius = glowRadius,
    )
}

/**
 * The style of a handle in a box [box] pixels wide: [node] with a [centre], the [glow] reaching [glowReach] beyond the
 * marked node, and the focus [ring] [ringWidth] wide. The node's own sizes are the toolkit's and the same wherever a
 * handle is drawn.
 */
internal fun Density.curveHandleStyle(
    node: Color,
    centre: Color,
    glow: Color,
    glowReach: Dp,
    ring: Color,
    ringWidth: Dp,
    box: Float,
): CurveHandleStyle = CurveHandleStyle(
    node = node,
    centre = centre,
    ring = ring,
    rest = RestRadius.toPx(),
    grown = MarkedRadius.toPx(),
    rim = RimWidth.toPx(),
    box = box,
    ringWidth = ringWidth.toPx(),
    glow = glow,
    glowReach = glowReach.toPx(),
)

/**
 * A handle around [centre] (feature 015, contracts/curve-toolkit-additions.md §3): the drawing of the `CurveHandle`
 * composable, which a lane shares for its selected points, so that a point in a lane and a handle on an effect's plot
 * are one drawing. [selected] draws it at its marked size inside its glow, else at rest; [focused] adds the keyboard's
 * ring. Allocates nothing.
 */
internal fun DrawScope.drawCurveHandle(centre: Offset, style: CurveHandleStyle, selected: Boolean, focused: Boolean) {
    drawCurveHandle(centre, style, amount = if (selected) 1f else 0f, focused = focused)
}

/**
 * A handle around [centre], [amount] of the way from its size at rest (0) to its marked size (1), with the glow as
 * strong: what `CurveHandle` draws while it grows. A handle whose subject is not [on] is a ring alone; [number] is
 * drawn in its middle in [numberColor]. From the back: the glow, the node, the number, the focus ring. Allocates
 * nothing.
 */
internal fun DrawScope.drawCurveHandle(
    centre: Offset,
    style: CurveHandleStyle,
    amount: Float,
    focused: Boolean,
    on: Boolean = true,
    number: TextLayoutResult? = null,
    numberColor: Color = Color.Unspecified,
) {
    val radius = style.rest + (style.grown - style.rest) * amount
    translate(centre.x, centre.y) {
        if (amount > 0f) drawCircle(style.glowBrush, radius = style.glowRadius, center = Offset.Zero, alpha = amount)
        if (on) {
            drawCircle(style.node, radius = radius, center = Offset.Zero)
            drawCircle(style.centre, radius = radius - style.rim, center = Offset.Zero)
        } else {
            drawCircle(style.node, radius = radius - style.rim / 2, center = Offset.Zero, style = style.rimStroke)
        }
        if (number != null) drawText(number, color = numberColor, topLeft = Offset(-number.size.width / 2f, -number.size.height / 2f))
        if (focused) drawCircle(style.ring, radius = style.box / 2 - style.ringWidth / 2, center = Offset.Zero, style = style.ringStroke)
    }
}

/** The node at rest and marked (pressed, dragged, focused or selected), and the lavender rim around its centre. */
private val RestRadius = 9.dp
private val MarkedRadius = 12.dp
private val RimWidth = 3.dp
