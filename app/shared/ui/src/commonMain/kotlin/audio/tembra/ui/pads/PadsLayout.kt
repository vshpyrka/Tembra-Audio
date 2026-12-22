package audio.tembra.ui.pads

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.StepGrid

/**
 * Which form the sequencer takes and with what sizes (feature 014, data-model §5, research R17; spec FR-031 to
 * FR-036): a pure function of the sequencer's own area (the room between the controls and the bar chips, not the
 * window), the signature's grid and whether the window is a short one. The two forms' composables place their parts
 * by these numbers and decide nothing themselves.
 *
 * **The grid form** wherever the window is not short and the area holds the sound column and the bar's steps at 44 dp
 * in one row. What the area has beyond that widens the steps, and from [LevelWidth] more brings each sound's level
 * into its row. A row is as high as an eighth of the room under the header, between 44 and 64 dp; where eight rows of
 * 44 dp do not fit, the rows scroll.
 *
 * **The focus form** everywhere else. In an area taller than wide the pads stand four to a line above the rest. In
 * one wider than tall they stand two by four beside the steps, or, where four lines of pads are too high for it, all
 * eight in one line above. The steps stand eight to a line where their area is wider than tall and eight fit, four
 * otherwise. Every line of pads, the overview and every line of steps share alike the room beyond their least sizes.
 * As the height falls the overview gives way first, then pads and steps come down to 44 dp, then the form scrolls.
 */
internal object PadsLayout {

    /** The page's margin at either side of both forms. */
    val Margin: Dp = 16.dp

    /** The room under either form, above what follows it. */
    val Foot: Dp = 8.dp

    /** Between two pads, two steps and two parts of the focus form. */
    val Gap: Dp = 8.dp

    /** The selected sound's row in the focus form: its name and its controls. */
    val SoundRowHeight: Dp = 44.dp

    /** The grid's header row with the room under it. */
    val HeaderHeight: Dp = 28.dp

    /** A sound's pad in its grid row. */
    val RowPadWidth: Dp = 96.dp

    /** Between two steps of one beat in the grid, between two beats, and between two rows. */
    val GridGap: Dp = 2.dp
    val GridBeatGap: Dp = 8.dp
    val GridRowGap: Dp = 4.dp

    /** A sound's level in its grid row, and the room that brings it there. */
    val LevelWidth: Dp = 96.dp

    private val MinTarget: Dp = 44.dp
    private val MaxRowHeight: Dp = 64.dp
    private val MinOverview: Dp = 64.dp

    /** M, S and the menu: three controls of 44 dp. */
    private val SoundControls: Dp = MinTarget * 3

    /** The pad and its three controls. */
    private val SoundColumn: Dp = RowPadWidth + SoundControls

    /** The least room the selected sound's name keeps in the focus form's row when the level stands beside it. */
    private val MinSoundName: Dp = 88.dp

    private const val NARROW_COLUMNS = 4
    private const val WIDE_COLUMNS = 8
    private const val BESIDE_COLUMNS = 2
    private val SOUNDS = DrumSound.entries.size

    fun from(width: Dp, height: Dp, grid: StepGrid, shortWindow: Boolean): PadsForm =
        if (isGrid(width, grid, shortWindow)) gridForm(width - gridWidth(grid), height, grid) else focusForm(width, height, grid)

    /** Whether an area [width] wide takes the grid form: never in a short window, else from [gridWidth]. */
    fun isGrid(width: Dp, grid: StepGrid, shortWindow: Boolean): Boolean = !shortWindow && width >= gridWidth(grid)

    /** The least width of the grid form: the sound column, the bar's steps at 44 dp with their gaps, the two margins. */
    fun gridWidth(grid: StepGrid): Dp = SoundColumn + MinTarget * grid.stepsPerBar + gridGaps(grid) + Margin * 2

    /** The gaps in a grid row: 2 dp inside a beat, 8 dp between two beats. */
    fun gridGaps(grid: StepGrid): Dp = GridGap * (grid.stepsPerBar - grid.beatsPerBar) + GridBeatGap * (grid.beatsPerBar - 1)

    private fun gridForm(spare: Dp, height: Dp, grid: StepGrid): PadsForm.Grid {
        val level = spare >= LevelWidth
        val rows = height - HeaderHeight - Foot - GridRowGap * (SOUNDS - 1)
        return PadsForm.Grid(
            columnWidth = if (level) SoundColumn + LevelWidth else SoundColumn,
            levelInRow = level,
            stepWidth = MinTarget + (if (level) spare - LevelWidth else spare) / grid.stepsPerBar,
            stepHeight = (rows / SOUNDS).coerceIn(MinTarget, MaxRowHeight),
            rowsScroll = rows < MinTarget * SOUNDS,
        )
    }

    private fun focusForm(width: Dp, height: Dp, grid: StepGrid): PadsForm.Focus {
        val inner = width - Margin * 2
        val above = above(NARROW_COLUMNS, inner, height, grid)
        if (width <= height) return above.form(height)
        // Wider than tall: the first of these that holds its parts without scrolling, else the one that needs the least.
        val choices = listOfNotNull(beside(inner, height, grid), above(WIDE_COLUMNS, inner, height, grid).takeIf { inner >= lineWidth(WIDE_COLUMNS) }, above)
        val chosen = choices.firstOrNull { it.least <= height } ?: choices.minBy { it.least.value }
        return chosen.form(height)
    }

    /** The pads [padColumns] to a line above the overview, the sound's row and the steps. */
    private fun above(padColumns: Int, inner: Dp, height: Dp, grid: StepGrid): Arrangement {
        val padLines = SOUNDS / padColumns
        // The pads' lines, the sound's row, the two gaps around it and the foot.
        val fixed = lines(padLines) + Gap + SoundRowHeight + Gap + Foot
        val stepColumns = stepColumns(inner, height - fixed - MinOverview - Gap)
        return Arrangement(
            pads = PadsPlace.Above,
            padColumns = padColumns,
            stepColumns = stepColumns,
            padWidth = cell(inner, padColumns),
            stepWidth = cell(inner, stepColumns),
            padLines = padLines,
            stepLines = lineCount(grid, stepColumns),
            fixed = fixed,
            sharing = padLines,
            padsLeast = 0.dp,
        )
    }

    /** The pads two by four at the start, a quarter of the width, beside the overview, the sound's row and the steps. */
    private fun beside(inner: Dp, height: Dp, grid: StepGrid): Arrangement? {
        val padsWidth = max(inner / 4, lineWidth(BESIDE_COLUMNS))
        val room = inner - padsWidth - Gap
        if (room < lineWidth(NARROW_COLUMNS)) return null
        val fixed = SoundRowHeight + Gap + Foot
        val stepColumns = stepColumns(room, height - fixed - MinOverview - Gap)
        val padLines = SOUNDS / BESIDE_COLUMNS
        return Arrangement(
            pads = PadsPlace.Beside,
            padColumns = BESIDE_COLUMNS,
            stepColumns = stepColumns,
            padWidth = cell(padsWidth, BESIDE_COLUMNS),
            stepWidth = cell(room, stepColumns),
            padLines = padLines,
            stepLines = lineCount(grid, stepColumns),
            fixed = fixed,
            sharing = 0,
            padsLeast = lines(padLines) + Foot,
        )
    }

    /** Eight to a line where the steps' area, [width] by [height], is wider than tall and holds eight; four otherwise. */
    private fun stepColumns(width: Dp, height: Dp): Int = if (width > height && width >= lineWidth(WIDE_COLUMNS)) WIDE_COLUMNS else NARROW_COLUMNS

    private fun lineCount(grid: StepGrid, columns: Int): Int = (grid.stepsPerBar + columns - 1) / columns

    /** [count] cells of 44 dp in a line with their gaps. */
    private fun lineWidth(count: Int): Dp = MinTarget * count + Gap * (count - 1)

    /** [count] lines of 44 dp with their gaps. */
    private fun lines(count: Int): Dp = MinTarget * count + Gap * (count - 1)

    private fun cell(width: Dp, columns: Int): Dp = (width - Gap * (columns - 1)) / columns

    /**
     * One way to set the focus form's parts, before the height is shared out. [fixed] is what the column with the steps
     * holds beside its lines of steps, the overview aside; [sharing] is how many lines of pads stand in that column and
     * share its spare room (none where the pads stand beside it); [padsLeast] is what a column of pads beside it needs.
     */
    private class Arrangement(
        val pads: PadsPlace,
        val padColumns: Int,
        val stepColumns: Int,
        val padWidth: Dp,
        val stepWidth: Dp,
        val padLines: Int,
        val stepLines: Int,
        val fixed: Dp,
        val sharing: Int,
        val padsLeast: Dp,
    ) {
        private val steps: Dp = lines(stepLines)

        /** The least height that holds the form without its overview, everything at 44 dp. */
        val least: Dp = max(fixed + steps, padsLeast)

        /** The selected sound's row is as wide as the lines of steps under it. */
        private val soundRow: Dp = stepWidth * stepColumns + Gap * (stepColumns - 1)

        fun form(height: Dp): PadsForm.Focus {
            val overview = height >= max(fixed + steps + MinOverview + Gap, padsLeast)
            val content = max(height, least)
            val taken = fixed + steps + if (overview) MinOverview + Gap else 0.dp
            val share = ((content - taken) / (sharing + stepLines + if (overview) 1 else 0)).coerceAtLeast(0.dp)
            val padHeight = when (pads) {
                PadsPlace.Above -> MinTarget + share
                PadsPlace.Beside -> (content - Foot - Gap * (padLines - 1)) / padLines
            }
            return PadsForm.Focus(
                pads = pads,
                padColumns = padColumns,
                stepColumns = stepColumns,
                overview = overview,
                scrolls = content > height,
                padSize = DpSize(padWidth, padHeight),
                stepSize = DpSize(stepWidth, MinTarget + share),
                overviewHeight = MinOverview + share,
                contentHeight = content,
                levelInRow = soundRow >= MinSoundName + SoundControls + LevelWidth,
            )
        }
    }
}
