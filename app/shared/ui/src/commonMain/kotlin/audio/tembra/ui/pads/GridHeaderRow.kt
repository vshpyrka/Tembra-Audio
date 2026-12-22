package audio.tembra.ui.pads

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.StepGrid
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.roundToInt

/**
 * The header of the grid form (feature 014, contracts/pads-ui.md §5; spec FR-033): each beat's number over the first
 * step of that beat, across the rows' steps. [columnWidth] is the sound column's, which the header leaves empty; the
 * rest of its width is the steps', and the numbers are placed by the step field's own arithmetic
 * ([StepFieldGeometry]), so a number stands over its step to the pixel at any width.
 */
@Composable
internal fun GridHeaderRow(grid: StepGrid, columnWidth: Dp, modifier: Modifier = Modifier) {
    val style = TembraTheme.typography.labelSmall
    val color = TembraTheme.colors.onSurfaceVariant
    Layout(
        content = {
            for (beat in 0 until grid.beatsPerBar) {
                key(beat) {
                    Text(text = (beat + 1).toString(), style = style, color = color, maxLines = 1, modifier = Modifier.testTag(PadsTestTags.gridBeat(beat)))
                }
            }
        },
        modifier = modifier.fillMaxWidth().testTag(PadsTestTags.GRID_HEADER),
    ) { measurables, constraints ->
        val column = columnWidth.roundToPx()
        val field = (constraints.maxWidth - column).coerceAtLeast(0)
        val steps = StepFieldGeometry(
            rows = 1,
            stepsPerBar = grid.stepsPerBar,
            stepsPerBeat = grid.stepsPerBeat,
            columns = grid.stepsPerBar,
            width = field.toFloat(),
            height = 0f,
            gap = PadsLayout.GridGap.toPx(),
            beatGap = PadsLayout.GridBeatGap.toPx(),
            lineGap = 0f,
        )
        val inset = NumberInset.roundToPx()
        val beatWidth = (steps.stepWidth * grid.stepsPerBeat).roundToInt().coerceAtLeast(0)
        val placeables = measurables.map { it.measure(Constraints(maxWidth = beatWidth)) }
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else placeables.maxOfOrNull { it.height } ?: 0
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { beat, placeable ->
                placeable.place(column + steps.left(beat * grid.stepsPerBeat).roundToInt() + inset, (height - placeable.height) / 2)
            }
        }
    }
}

/** A number stands this far inside its step's left edge, as a step's own number does in the focus form. */
private val NumberInset: Dp = 4.dp
