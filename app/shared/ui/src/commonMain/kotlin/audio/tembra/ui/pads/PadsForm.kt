package audio.tembra.ui.pads

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize

/**
 * The form the sequencer takes in the room it has, with the sizes of its parts (feature 014, data-model §5; spec
 * FR-031 to FR-036): the result of [PadsLayout.from]. Both forms are built from the same parts and the same state, so
 * a change of form changes how the pattern is laid out and nothing of what is shown.
 */
internal sealed interface PadsForm {

    /**
     * One sound at a time on large pads (spec FR-032): the eight sound pads [padColumns] to a line, [pads] says where;
     * the overview, [overviewHeight] high, where [overview] says the room allows it; the selected sound's row; and that
     * sound's steps [stepColumns] to a line. A pad measures [padSize] and a step [stepSize], neither ever under 44 dp
     * in a direction. The form is [contentHeight] high: its room's height, or more where the room is too short even
     * without the overview and with everything at 44 dp, and then it [scrolls] (spec FR-036). The selected sound's row
     * holds the sound's level beside its name, M and S when [levelInRow]; otherwise the level is in the sound's menu.
     */
    data class Focus(
        val pads: PadsPlace,
        val padColumns: Int,
        val stepColumns: Int,
        val overview: Boolean,
        val scrolls: Boolean,
        val padSize: DpSize,
        val stepSize: DpSize,
        val overviewHeight: Dp,
        val contentHeight: Dp,
        val levelInRow: Boolean,
    ) : PadsForm

    /**
     * Eight rows, one for each sound, with the whole bar's steps in a line (spec FR-033). The column before the steps
     * is [columnWidth] wide: the sound's pad, M, S and the menu, and the level with them when [levelInRow]. A step is
     * [stepWidth] wide and a row [stepHeight] high, 44 to 64 dp; where eight rows of 44 dp do not fit under the header
     * row, [rowsScroll].
     */
    data class Grid(
        val columnWidth: Dp,
        val levelInRow: Boolean,
        val stepWidth: Dp,
        val stepHeight: Dp,
        val rowsScroll: Boolean,
    ) : PadsForm
}
