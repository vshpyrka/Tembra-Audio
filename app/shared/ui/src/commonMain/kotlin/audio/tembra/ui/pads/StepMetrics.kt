package audio.tembra.ui.pads

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * The step field's fixed measures in pixels (feature 014, data-model §5), made once for a density so that the draw
 * lambda neither converts units nor allocates a stroke. The focus form sets its steps 8 dp apart; the grid form sets
 * steps of a beat 2 dp and beats 8 dp apart, the two numbers its width rule counts with.
 */
internal class StepMetrics(density: Density) {
    val minStep: Float = with(density) { StepMinSize.toPx() }
    val focusGap: Float = with(density) { PadsLayout.Gap.toPx() }
    val gridGap: Float = with(density) { PadsLayout.GridGap.toPx() }
    val gridBeatGap: Float = with(density) { PadsLayout.GridBeatGap.toPx() }
    val gridLineGap: Float = with(density) { PadsLayout.GridRowGap.toPx() }

    val outline: Float = with(density) { 1.dp.toPx() }
    val sounding: Float = with(density) { 2.dp.toPx() }
    val hitInset: Float = with(density) { 3.dp.toPx() }
    val markInset: Float = with(density) { 4.dp.toPx() }
    val markHeight: Float = with(density) { 3.dp.toPx() }
    val numberInset: Float = with(density) { 6.dp.toPx() }
    val outlineStroke: Stroke = Stroke(outline)
    val soundingStroke: Stroke = Stroke(sounding)

    private val maxRadius: Float = with(density) { 8.dp.toPx() }

    /** A step's corner: the design's 8 dp, less on a step too small for it. */
    fun radius(geometry: StepFieldGeometry): Float = min(maxRadius, min(geometry.stepWidth, geometry.stepHeight) / SMALLEST_SIDES_PER_RADIUS)

    private companion object {
        const val SMALLEST_SIDES_PER_RADIUS = 5f
    }
}
