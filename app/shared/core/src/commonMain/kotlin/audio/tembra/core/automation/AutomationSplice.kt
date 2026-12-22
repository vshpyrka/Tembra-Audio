package audio.tembra.core.automation

import audio.tembra.core.curve.Bend
import audio.tembra.core.curve.BendPair
import kotlinx.collections.immutable.toPersistentList

/**
 * Fits a recorded stretch into the curve that was there (feature 015, spec FR-033, FR-034; data-model.md §1.8),
 * pure and shared by the editor, which applies a pass, and the recorder, which shows it growing:
 *
 * 1. The old points before the write's `from` stay. The old curve's value just before `from` (the setting's stored
 *    value, for a setting without a curve) stays as a point at `from` when it differs from the first written value: a
 *    sudden change to what was written.
 * 2. Then the written points.
 * 3. Then the old points after `to`.
 *
 * Everything outside plays as it did: an old stretch that `from` or `to` cuts keeps its shape through the bend's own
 * split, the point before `from` taking the left part and the last written point the right part.
 */
object AutomationSplice {

    /**
     * [curve] with [write] fitted in, switched on. [plain] is the setting's stored value, used when there is no curve;
     * [scale] is the setting's. The write is taken as it is: `ProjectEditor` refuses one that breaks its rules
     * (`AutomationWrite.holds`) before it comes here.
     */
    fun apply(curve: AutomationCurve?, plain: Float, write: AutomationWrite, scale: SettingScale): AutomationCurve {
        val old = curve?.points.orEmpty()
        val from = write.from.value
        val to = write.to.value
        val written = write.points
        val parts = BendPair()
        val result = ArrayList<AutomationPoint>(old.size + written.size + 1)

        // 1. The old points before `from`; the last of them keeps the left part of a stretch that `from` cuts.
        val before = old.indexOfFirst { it.beats.value >= from }.let { if (it < 0) old.size else it }
        for (index in 0 until before) result += old[index]
        if (before in 1 until old.size) {
            val last = old[before - 1]
            val next = old[before]
            val bend = last.bend
            if (bend != null) {
                bend.split(((from - last.beats.value) / (next.beats.value - last.beats.value)).toFloat(), parts)
                result[before - 1] = last.copy(bend = parts.left.orNull())
            }
        } else if (before == old.size && before > 0) {
            // Every old point lies before the write: the old last point leads to what was written in a straight line.
            result[before - 1] = old[before - 1].copy(bend = null)
        }
        val valueBefore = curve?.valueBefore(write.from, scale) ?: plain
        val first = written.firstOrNull()
        val keepsBefore = first == null || first.value != valueBefore
        if (keepsBefore) result += AutomationPoint(write.from, valueBefore)

        // 2. The written points. Where a point was kept at `from` and two were written there, the kept one stands for
        //    the first of them: a place holds two points.
        val skip = if (keepsBefore && written.size > 1 && written[1].beats.value == from) 1 else 0
        for (index in skip until written.size) result += written[index]

        // 3. The old points after `to`; the last written point takes the right part of a stretch that `to` cuts.
        val after = old.indexOfFirst { it.beats.value > to }
        if (after >= 0) {
            val end = result.lastIndex
            // A straight stretch stays straight, and so does the lead to a curve that begins after `to`.
            val cut = if (after > 0) old[after - 1] else null
            val bend = cut?.bend
            val right = if (cut == null || bend == null) {
                null
            } else {
                bend.split(((to - cut.beats.value) / (old[after].beats.value - cut.beats.value)).toFloat(), parts)
                parts.right.orNull()
            }
            result[end] = result[end].copy(bend = right)
            for (index in after until old.size) result += old[index]
        } else {
            result[result.lastIndex] = result.last().copy(bend = null)
        }
        return AutomationCurve(on = true, points = result.toPersistentList())
    }

    /** This bend as a point stores it: nothing for the straight line. */
    private fun Bend.orNull(): Bend? = takeUnless { it == Bend.Straight }
}
