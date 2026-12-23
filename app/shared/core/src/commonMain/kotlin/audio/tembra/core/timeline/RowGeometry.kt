package audio.tembra.core.timeline

/**
 * Timeline's rows laid out from the top of the first, in dp (feature 015, data-model.md §5; spec FR-017, FR-053): the
 * one place that adds the rows' heights up, now that a row with an open lane is taller than its neighbours. The
 * vertical clip drag and the drop target ask it which row a height falls in; the list's rows take their heights from
 * [height]. The inline settings under an expanded track are not a row and are not counted. Immutable once made.
 */
class RowGeometry(rows: List<RowKind>, layout: LaneLayout) {
    /** The top of each row, and at the end the foot of the last. */
    private val tops = FloatArray(rows.size + 1)

    init {
        for (index in rows.indices) tops[index + 1] = tops[index] + height(rows[index], layout)
    }

    val size: Int get() = tops.size - 1

    /** The foot of the last row; 0 without rows. */
    val total: Float get() = tops[size]

    fun top(index: Int): Float = tops[index]

    fun height(index: Int): Float = tops[index + 1] - tops[index]

    /** The row that holds the height [y]: its top is its own, its foot the next row's. -1 where no row is. */
    fun rowAt(y: Float): Int {
        // Written so that a height that is no number is in no row.
        if (!(y >= 0f) || !(y < total)) return -1
        var low = 0
        var high = size - 1
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (tops[middle] <= y) low = middle else high = middle - 1
        }
        return low
    }

    /** [rowAt], with a height above the list given to the first row and one below it to the last; -1 without rows. */
    fun rowNear(y: Float): Int = when {
        size == 0 -> -1
        !(y >= 0f) -> 0
        y >= total -> size - 1
        else -> rowAt(y)
    }

    companion object {
        /** A track's row beside the header column. */
        const val ROW_COLUMN = 96f

        /** A track's header as a strip above its lane, and that lane. */
        const val HEADER_STRIP = 56f
        const val LANE_UNDER_STRIP = 88f

        /** The strip of an open lane's controls. */
        const val LANE_STRIP = 48f

        /** An automation lane under its strip, and in a window too short for that. */
        const val AUTOMATION_LANE = 168f
        const val AUTOMATION_LANE_SHORT = 112f

        /** The header column of a row with an open lane: the track's header, the setting, the controls and the point bar's two rows. */
        const val ROW_COLUMN_OPEN = ROW_COLUMN + 44f + 44f + 88f

        /** The height of a row of [kind] in [layout]. */
        fun height(kind: RowKind, layout: LaneLayout): Float = when (kind) {
            RowKind.Track -> when (layout) {
                LaneLayout.Column -> ROW_COLUMN
                LaneLayout.Strip, LaneLayout.Short -> HEADER_STRIP + LANE_UNDER_STRIP
            }
            RowKind.TrackWithLane, RowKind.MasterLane -> when (layout) {
                LaneLayout.Column -> ROW_COLUMN_OPEN
                LaneLayout.Strip -> HEADER_STRIP + LANE_STRIP + AUTOMATION_LANE
                LaneLayout.Short -> LANE_STRIP + AUTOMATION_LANE_SHORT
            }
        }

        /** The height of the automation lane itself in [layout]: beside the whole column, or under the strip. */
        fun laneHeight(layout: LaneLayout): Float = when (layout) {
            LaneLayout.Column -> ROW_COLUMN_OPEN
            LaneLayout.Strip -> AUTOMATION_LANE
            LaneLayout.Short -> AUTOMATION_LANE_SHORT
        }
    }
}
