package audio.tembra.ui.automation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.roundToInt

/**
 * The mark of a setting's automation on its control (feature 015, spec FR-039; research R25;
 * contracts/automation-ui.md §10): a filled dot while the setting follows its curve ([AutomationMark.On]), the same
 * dot hollow, a ring, while the curve is kept and switched off ([AutomationMark.Off]), and nothing for a setting
 * without a curve, which then looks exactly as it did before this feature. The two differ in shape and not in colour
 * alone.
 *
 * It is drawn over the content in `drawWithContent`, at [alignment] inside the bounds of what it is put on and
 * [AutomationMarkDefaults.Inset] from their edges, so it stands in room a label or a control already has: nothing is
 * measured or placed differently for it. It takes no touch and adds no semantics; the control's own name says it
 * ([AutomationCopy.marked]), and the control's menu is the way from a mark to its lane.
 *
 * [armed] adds the ring of a setting that is armed for "Record moves" (spec FR-039): a line in the record colour
 * around what the modifier is put on, inside its own bounds, whatever the mark. It differs from both marks in place
 * and in shape, not in colour alone.
 *
 * Composable as the hover layer is (`hoverArea`): the colours are the theme's, `primary` for the dot, the grey of a
 * curve that is off (`onSurfaceVariant`) for the ring and the transport's record colour for an armed setting.
 */
@Composable
internal fun Modifier.automationMark(mark: AutomationMark, armed: Boolean = false, alignment: Alignment = Alignment.TopStart): Modifier {
    if (mark == AutomationMark.None && !armed) return this
    val colors = TembraTheme.colors
    val record = TembraTheme.daw.record
    val color = when (mark) {
        AutomationMark.None -> Color.Unspecified
        AutomationMark.On -> colors.primary
        AutomationMark.Off -> colors.onSurfaceVariant
    }
    val filled = mark == AutomationMark.On
    return drawWithContent {
        drawContent()
        if (armed) {
            // Inside the node's own bounds, half the line from its edges: nothing around the control is drawn over.
            val line = AutomationMarkDefaults.ArmedWidth.toPx()
            drawRoundRect(
                color = record,
                topLeft = Offset(line / 2, line / 2),
                size = Size((size.width - line).coerceAtLeast(0f), (size.height - line).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(AutomationMarkDefaults.ArmedCorner.toPx()),
                style = Stroke(width = line),
            )
        }
        if (mark == AutomationMark.None) return@drawWithContent
        val diameter = AutomationMarkDefaults.Size.toPx()
        val inset = AutomationMarkDefaults.Inset.toPx()
        // The room the mark may stand in is the node less the inset on every side; the alignment minds the layout's direction.
        val room = IntSize((size.width - inset * 2).roundToInt().coerceAtLeast(0), (size.height - inset * 2).roundToInt().coerceAtLeast(0))
        val place = alignment.align(IntSize(diameter.roundToInt(), diameter.roundToInt()), room, layoutDirection)
        val centre = Offset(inset + place.x + diameter / 2, inset + place.y + diameter / 2)
        if (filled) {
            drawCircle(color = color, radius = diameter / 2, center = centre)
        } else {
            // The ring's outer edge is the dot's: the line lies inside it.
            val line = AutomationMarkDefaults.RingWidth.toPx()
            drawCircle(color = color, radius = (diameter - line) / 2, center = centre, style = Stroke(width = line))
        }
    }
}

/** The mark's fixed sizes: the dot's and the ring's diameter, their distance from the edges of what they are drawn on, the ring's line, and an armed control's. */
internal object AutomationMarkDefaults {
    val Size: Dp = 8.dp
    val Inset: Dp = 4.dp
    val RingWidth: Dp = 1.5.dp

    /** The line around an armed control and the rounding of its corners. */
    val ArmedWidth: Dp = 2.dp
    val ArmedCorner: Dp = 8.dp
}
