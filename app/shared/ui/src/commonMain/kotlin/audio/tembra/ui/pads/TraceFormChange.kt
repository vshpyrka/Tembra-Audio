package audio.tembra.ui.pads

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import audio.tembra.core.drums.StepGrid
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace

/**
 * Wraps the measure in which the sequencer's area takes the other form, and the draw that follows it, in
 * `PerfTrace.section(PADS_FORM_CHANGE)`: what a change of form costs, from [PadsLayout] giving another form to the
 * new form's first complete draw (feature 014, contracts/perf-instrumentation.md; the pattern of
 * `traceWindowRelayout`). It goes on the area whose constraints [PadsLayout.from] reads, so the traced measure holds
 * the new form's composition, measure and placement. The first measure and measures within a form trace nothing: a
 * screen that opens is `pads.open`'s. Layout and draw phases only; inert outside a measurement build.
 */
internal fun Modifier.traceFormChange(grid: StepGrid, shortWindow: Boolean): Modifier = this then TraceFormChangeElement(grid, shortWindow)

private data class TraceFormChangeElement(val grid: StepGrid, val shortWindow: Boolean) : ModifierNodeElement<TraceFormChangeNode>() {
    override fun create() = TraceFormChangeNode(grid, shortWindow)

    override fun update(node: TraceFormChangeNode) {
        node.grid = grid
        node.shortWindow = shortWindow
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "traceFormChange"
        properties["grid"] = grid
        properties["shortWindow"] = shortWindow
    }
}

private class TraceFormChangeNode(var grid: StepGrid, var shortWindow: Boolean) : Modifier.Node(), LayoutModifierNode, DrawModifierNode {
    /** The form of the last measure: 1 the grid, 0 the focus form, -1 before the first measure. */
    private var last = -1
    private var drawArmed = false

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val form = if (constraints.hasBoundedWidth && PadsLayout.isGrid(constraints.maxWidth.toDp(), grid, shortWindow)) 1 else 0
        val changed = last != -1 && form != last
        last = form
        val placeable = if (changed) {
            drawArmed = true
            PerfTrace.section(PerfSection.PADS_FORM_CHANGE) { measurable.measure(constraints) }
        } else {
            measurable.measure(constraints)
        }
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun ContentDrawScope.draw() {
        if (drawArmed) {
            drawArmed = false
            PerfTrace.section(PerfSection.PADS_FORM_CHANGE) { drawContent() }
        } else {
            drawContent()
        }
    }
}
