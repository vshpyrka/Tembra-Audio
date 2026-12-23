package audio.tembra.core.automation

import audio.tembra.core.curve.Bend
import audio.tembra.core.project.Beats
import audio.tembra.core.project.PersistentListSerializer
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The curve of one setting (feature 015, spec FR-001; data-model.md §1.3): its switch and its points in the order of
 * their places. While [on] the setting follows the curve; off, the curve is kept and the setting is its plain value
 * (spec FR-042). A curve holds values, never differences: there is no trim and no offset (spec FR-043).
 *
 * The rules a document's curve keeps ([holds]) are those of `ProjectEditor`, which refuses an edit that would break
 * them, and of the reader, which mends what it can ([clamped]); the constructor accepts anything and nothing here
 * throws.
 */
@Serializable
data class AutomationCurve(
    @SerialName("on") val on: Boolean,
    @SerialName("points") @Serializable(with = PersistentListSerializer::class) val points: PersistentList<AutomationPoint>,
) {
    /**
     * True when this is a curve the document may hold for a setting of [scale]: 1 to [MAX_POINTS] points; places that
     * are at or after zero, finite and never decrease; at most two points at one place (a sudden change); every value
     * in the scale's range; no bend on the last point. It is what the engine accepts: a place that is not finite would
     * have the engine refuse the whole table.
     */
    fun holds(scale: SettingScale): Boolean {
        if (points.isEmpty() || points.size > MAX_POINTS) return false
        if (points.last().bend != null) return false
        var place = 0.0
        var atPlace = 0
        for (point in points) {
            val beats = point.beats.value
            // The comparisons are written so that a place or a value that is not a number fails them.
            if (!(beats >= place) || beats == Double.POSITIVE_INFINITY || !(point.value in scale.range)) return false
            atPlace = if (beats == place) atPlace + 1 else 1
            if (atPlace > MAX_AT_ONE_PLACE) return false
            place = beats
        }
        return true
    }

    /**
     * This curve as the reader mends it (data-model.md §1.7), or null when no point is left: a value outside the range
     * is held to it and a place before zero at zero; a point that goes back in place, a third point at one place, a
     * point whose place or value is not a number and a point at no finite place (a document can spell one, `1e999`)
     * are dropped; so are the points after the 4 000th; the last point
     * loses its bend, and a bend that is the straight line is no bend. A curve that [holds] is returned as it is.
     */
    fun clamped(scale: SettingScale): AutomationCurve? {
        if (holds(scale) && points.none { it.bend == Bend.Straight }) return this
        val kept = ArrayList<AutomationPoint>(minOf(points.size, MAX_POINTS))
        var place = 0.0
        var atPlace = 0
        for (point in points) {
            if (kept.size == MAX_POINTS) break
            if (point.beats.value.isNaN() || point.beats.value == Double.POSITIVE_INFINITY || point.value.isNaN()) continue
            val beats = point.beats.value.coerceAtLeast(0.0)
            if (beats < place || (beats == place && atPlace == MAX_AT_ONE_PLACE)) continue
            atPlace = if (beats == place) atPlace + 1 else 1
            place = beats
            kept += AutomationPoint(
                beats = Beats(beats),
                value = point.value.coerceIn(scale.range.start, scale.range.endInclusive),
                bend = point.bend?.stored(),
            )
        }
        if (kept.isEmpty()) return null
        kept[kept.lastIndex] = kept.last().copy(bend = null)
        return AutomationCurve(on, kept.toPersistentList())
    }

    /**
     * The setting's value at [beats] (research R4; contracts/automation-sound-and-timing.md §1): the first point's
     * value before it and the last point's at or after it; a point's own value at its place, the later one's of two
     * at one place; and between two points the value at the travel that lies the stretch's [Bend] of the way from one
     * point's travel to the next's. A value at rest (at a point, outside the points, between two equal values) is the
     * stored number itself, never one that went through the travel and back. Allocates nothing.
     */
    fun valueAt(beats: Beats, scale: SettingScale): Float = evaluate(beats.value, scale, before = false)

    /**
     * The value just before [beats]: [valueAt], except at a sudden change, where it is the earlier point's value.
     */
    fun valueBefore(beats: Beats, scale: SettingScale): Float = evaluate(beats.value, scale, before = true)

    private fun evaluate(place: Double, scale: SettingScale, before: Boolean): Float {
        if (points.isEmpty()) return scale.default
        val first = points[0]
        if (place < first.beats.value) return first.value
        val index = lastAtOrBefore(place)
        val here = points[index]
        if (place == here.beats.value) {
            return if (before && index > 0 && points[index - 1].beats.value == place) points[index - 1].value else here.value
        }
        if (index == points.lastIndex) return here.value
        val next = points[index + 1]
        if (here.value == next.value) return here.value
        val along = ((place - here.beats.value) / (next.beats.value - here.beats.value)).toFloat()
        val height = (here.bend ?: Bend.Straight).at(along)
        val from = scale.travelOf(here.value)
        return scale.valueAt(from + (scale.travelOf(next.value) - from) * height)
    }

    /** The index of the last point whose place is at or before [place], which is at or after the first point's. */
    private fun lastAtOrBefore(place: Double): Int {
        var low = 0
        var high = points.lastIndex
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (points[middle].beats.value <= place) low = middle else high = middle - 1
        }
        return low
    }

    companion object {
        /** A curve holds at most 4 000 points (spec FR-020). */
        const val MAX_POINTS = 4_000

        /** Two points at one place are a sudden change; a third would mean nothing (spec FR-026). */
        internal const val MAX_AT_ONE_PLACE = 2
    }
}
