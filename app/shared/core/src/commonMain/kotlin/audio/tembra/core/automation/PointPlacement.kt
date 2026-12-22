package audio.tembra.core.automation

import audio.tembra.core.project.Beats
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/**
 * Where a point may rest between its neighbours (feature 015, spec FR-018, FR-026; research R18), one rule for the
 * drag, the steps, "Earlier" and "Later" and the keys alike. With Snap on a point rests on the nearest grid line, or
 * on a neighbour's place when that is nearer; with Snap off where it is put. It never passes a neighbour: it stops at
 * the neighbour's place, where the two then form a sudden change, and one gap short of a place two points already
 * share. Pure: the grid and the gap are the caller's, because Snap and the zoom are view state.
 */
object PointPlacement {

    /** A point beside the one being placed: its place, and whether two points already share it ([full]). */
    data class Neighbour(val beats: Beats, val full: Boolean = false)

    /**
     * The place for a point wanted at [wanted]. [earlier] and [later] are its neighbours, null where it has none;
     * [grid] is the grid step in beats, null with Snap off; [gap] is how far a point stays from a place that is
     * [Neighbour.full]: the grid step with Snap on, else the beats of 4 dp at the present zoom.
     */
    fun place(wanted: Beats, earlier: Neighbour?, later: Neighbour?, grid: Beats?, gap: Beats): Beats {
        val earliest = earlier?.beats?.value ?: 0.0
        val latest = later?.beats?.value ?: Double.POSITIVE_INFINITY
        var low = if (earlier?.full == true) earliest + gap.value else earliest
        var high = if (later?.full == true) latest - gap.value else latest
        if (low > high) {
            // No room between two full places a gap apart: half way, which shares neither.
            low = (earliest + latest) / 2
            high = low
        }
        val held = if (wanted.value.isNaN()) low else wanted.value.coerceIn(low, high)
        val step = grid?.value?.takeIf { it > 0.0 } ?: return Beats(held)

        // The nearest grid line the neighbours leave room for, rounded as the timeline's Snap rounds.
        val line = round(held / step) * step
        var best = when {
            line in low..high -> line
            ceil(low / step) * step <= high -> if (line < low) ceil(low / step) * step else floor(high / step) * step
            else -> Double.NaN
        }
        // Or where a neighbour stops it, when that is nearer: the neighbour's own place, or one gap short of a place
        // that is full. The grid line wins a tie.
        if (earlier != null && (best.isNaN() || abs(low - held) < abs(best - held))) best = low
        if (later != null && (best.isNaN() || abs(high - held) < abs(best - held))) best = high
        // Held once more: a grid line worked out by a division can miss its range by the last bit.
        return Beats(if (best.isNaN()) held else best.coerceIn(low, high))
    }

    /**
     * The neighbours of the run of [points] from [first] to [last] (both included): the point before it and the point
     * after it, each [Neighbour.full] when two points outside the run already share its place.
     */
    fun neighbours(points: List<AutomationPoint>, first: Int, last: Int = first): Pair<Neighbour?, Neighbour?> {
        val earlier = points.getOrNull(first - 1)?.let { point ->
            Neighbour(point.beats, full = points.getOrNull(first - 2)?.beats?.value == point.beats.value)
        }
        val later = points.getOrNull(last + 1)?.let { point ->
            Neighbour(point.beats, full = points.getOrNull(last + 2)?.beats?.value == point.beats.value)
        }
        return earlier to later
    }
}
