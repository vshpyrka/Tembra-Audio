package audio.tembra.core.automation

import audio.tembra.core.project.Beats
import kotlinx.collections.immutable.PersistentList

/**
 * What one stretch of a recorded pass wrote to one setting (feature 015, spec FR-034; data-model.md §1.8): the curve
 * of [target] from [from] to [to] is replaced by [points], which lie from `from` to `to` in order, the first at
 * `from`. `AutomationSplice` fits it into the curve that was there.
 */
data class AutomationWrite(
    val target: AutomationTarget,
    val from: Beats,
    val to: Beats,
    val points: PersistentList<AutomationPoint>,
) {
    /**
     * True when the write keeps its own rules for a setting of [scale]: `from` at or after zero and not after `to`,
     * at least one point and at most a curve's, the first at `from` and none after `to`, the places in order with at
     * most two at one, and every value in the scale's range.
     */
    fun holds(scale: SettingScale): Boolean {
        if (!(from.value >= 0.0) || !(to.value >= from.value) || to.value == Double.POSITIVE_INFINITY) return false
        if (points.isEmpty() || points.size > AutomationCurve.MAX_POINTS || points[0].beats.value != from.value) return false
        var place = from.value
        var atPlace = 0
        for (point in points) {
            val beats = point.beats.value
            if (!(beats >= place) || !(beats <= to.value) || !(point.value in scale.range)) return false
            atPlace = if (beats == place) atPlace + 1 else 1
            if (atPlace > AutomationCurve.MAX_AT_ONE_PLACE) return false
            place = beats
        }
        return true
    }
}
