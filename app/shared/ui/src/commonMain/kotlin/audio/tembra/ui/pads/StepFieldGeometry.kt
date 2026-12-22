package audio.tembra.ui.pads

import audio.tembra.core.drums.StepGrid

/**
 * Where the steps of a step field lie (feature 014, contracts/pads-ui.md §6; data-model §5), in pixels. The field
 * shows [rows] sounds, each with the bar's [stepsPerBar] steps, [columns] to a line: the grid form gives every sound
 * one line of the whole bar, the focus form wraps the one sound it shows into lines of four or eight, the last line
 * shorter where the bar does not divide. Steps of one beat lie [gap] apart and beats [beatGap] apart; lines lie
 * [lineGap] apart. Every step has the same size, whatever the room allows.
 *
 * A step's place is one number, `row × StepGrid.MAX_STEPS + step`, so that asking for it allocates nothing.
 */
internal class StepFieldGeometry(
    val rows: Int,
    val stepsPerBar: Int,
    val stepsPerBeat: Int,
    val columns: Int,
    val width: Float,
    val height: Float,
    val gap: Float,
    val beatGap: Float,
    val lineGap: Float,
) {
    private val linesPerRow: Int = (stepsPerBar + columns - 1) / columns

    /** The lines of steps the field holds: a row's lines times the rows. */
    val lines: Int = rows * linesPerRow

    val stepWidth: Float = ((width - gapsBefore(columns - 1)) / columns).coerceAtLeast(0f)
    val stepHeight: Float = if (lines == 0) 0f else ((height - (lines - 1) * lineGap) / lines).coerceAtLeast(0f)

    /** The left edge of [step]. */
    fun left(step: Int): Float = columnLeft(step % columns)

    /** The top edge of [step] of the sound in [row]. */
    fun top(row: Int, step: Int): Float = (row * linesPerRow + step / columns) * (stepHeight + lineGap)

    /** The line of its row that [step] lies on, from 0: steps on one line are neighbours on screen. */
    fun line(step: Int): Int = step / columns

    /**
     * The place under ([x], [y]), or [NONE] outside the field and where a short last line has no step. A gap belongs
     * half to each neighbour, so a finger never falls between two steps.
     */
    fun at(x: Float, y: Float): Int {
        if (lines == 0 || x < 0f || y < 0f || x >= width || y >= height) return NONE
        val line = lineAt(y)
        val step = (line % linesPerRow) * columns + columnAt(x)
        return if (step < stepsPerBar) place(line / linesPerRow, step) else NONE
    }

    /**
     * The step of [row] nearest to ([x], [y]): what a paint that began in that row has reached, wherever the pointer
     * has gone since. Never a step of another row (spec FR-038).
     */
    fun stepInRow(row: Int, x: Float, y: Float): Int {
        val first = row * linesPerRow
        val line = lineAt(y).coerceIn(first, first + linesPerRow - 1) - first
        return (line * columns + columnAt(x)).coerceAtMost(stepsPerBar - 1)
    }

    private fun lineAt(y: Float): Int {
        val pitch = stepHeight + lineGap
        if (pitch <= 0f || y <= 0f) return 0
        return ((y + lineGap / 2) / pitch).toInt().coerceIn(0, lines - 1)
    }

    private fun columnAt(x: Float): Int {
        for (column in 0 until columns - 1) {
            if (x < columnLeft(column) + stepWidth + gapAfter(column) / 2) return column
        }
        return columns - 1
    }

    private fun columnLeft(column: Int): Float = column * stepWidth + gapsBefore(column)

    /** The gaps to the left of [column]: one beat gap for every beat that ends before it, a step gap for the rest. */
    private fun gapsBefore(column: Int): Float {
        if (column <= 0) return 0f
        val beatGaps = column / stepsPerBeat
        return (column - beatGaps) * gap + beatGaps * beatGap
    }

    private fun gapAfter(column: Int): Float = if ((column + 1) % stepsPerBeat == 0) beatGap else gap

    companion object {
        const val NONE = -1

        fun place(row: Int, step: Int): Int = row * StepGrid.MAX_STEPS + step

        fun rowOf(place: Int): Int = place / StepGrid.MAX_STEPS

        fun stepOf(place: Int): Int = place % StepGrid.MAX_STEPS
    }
}
