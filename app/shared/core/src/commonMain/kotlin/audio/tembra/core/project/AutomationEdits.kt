package audio.tembra.core.project

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationSplice
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.automation.withPlain
import audio.tembra.core.curve.Bend
import audio.tembra.core.curve.BendPair
import audio.tembra.core.effects.RackTarget
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * The seven edits of a setting's curve (feature 015; data-model.md §1.7, §1.8), applied for `ProjectEditor`, whose
 * `when` names each of them. Every edit first resolves its setting: an unknown track or effect is refused as any
 * edit of it is, a key the effect's type does not have as [EditRejection.UnknownAutomationSetting]. A curve the edit
 * leaves is one the document may hold (`AutomationCurve.holds`), a holder left with nothing is not kept, and an edit
 * that changes nothing answers with the project it was given.
 */
internal object AutomationEdits {

    /** A setting an edit resolved: its scale and its stored value. */
    private class Setting(val scale: SettingScale, val plain: Float)

    fun addPoint(project: Project, edit: AddAutomationPoint): EditResult {
        val setting = resolve(project, edit.target) ?: return unresolved(project, edit.target)
        val place = edit.beats.value
        if (!(place >= 0.0) || place == Double.POSITIVE_INFINITY) return rejected(EditRejection.AutomationOutOfRange)
        val curve = project.automation(edit.target)
            ?: return applied(project, edit.target, AutomationCurve(on = true, points = persistentListOf(AutomationPoint(edit.beats, setting.plain))))
        val points = curve.points
        if (points.size >= AutomationCurve.MAX_POINTS) return rejected(EditRejection.AutomationPointLimit)
        // The new point goes after every point at or before its place, so beside a point it is the later of the two.
        val index = points.indexOfFirst { it.beats.value > place }.let { if (it < 0) points.size else it }
        val before = points.getOrNull(index - 1)
        if (before != null && before.beats.value == place && points.getOrNull(index - 2)?.beats?.value == place) return rejected(EditRejection.AutomationOutOfRange)
        val value = curve.valueAt(edit.beats, setting.scale)
        val after = points.getOrNull(index)
        val bend = before?.bend
        val added = when {
            before == null || after == null -> points.addingAt(index, AutomationPoint(edit.beats, value))
            bend == null -> points.addingAt(index, AutomationPoint(edit.beats, value))
            else -> {
                val parts = BendPair()
                bend.split(((place - before.beats.value) / (after.beats.value - before.beats.value)).toFloat(), parts)
                points.replacingAt(index - 1, before.copy(bend = parts.left.stored())).addingAt(index, AutomationPoint(edit.beats, value, parts.right.stored()))
            }
        }
        return applied(project, edit.target, curve.copy(points = added))
    }

    fun movePoints(project: Project, edit: MoveAutomationPoints): EditResult {
        val setting = resolve(project, edit.target) ?: return unresolved(project, edit.target)
        val curve = project.automation(edit.target) ?: return rejected(EditRejection.NoAutomation)
        val count = edit.points.size
        if (count == 0 || edit.first < 0 || edit.first > curve.points.size - count) return rejected(EditRejection.AutomationOutOfRange)
        val points = curve.points.toMutableList()
        for (offset in 0 until count) points[edit.first + offset] = edit.points[offset].let { it.copy(bend = it.bend.stored()) }
        points[points.lastIndex] = points.last().copy(bend = null)
        return validated(project, edit.target, curve.copy(points = points.toPersistentList()), setting)
    }

    fun removePoints(project: Project, edit: RemoveAutomationPoints): EditResult {
        resolve(project, edit.target) ?: return unresolved(project, edit.target)
        val curve = project.automation(edit.target) ?: return rejected(EditRejection.NoAutomation)
        if (edit.count < 1 || edit.first < 0 || edit.first > curve.points.size - edit.count) return rejected(EditRejection.AutomationOutOfRange)
        if (edit.count == curve.points.size) return removed(project, edit.target, curve, edit.at)
        val points = curve.points.toMutableList()
        repeat(edit.count) { points.removeAt(edit.first) }
        if (edit.first > 0) points[edit.first - 1] = points[edit.first - 1].copy(bend = null)
        return applied(project, edit.target, curve.copy(points = points.toPersistentList()))
    }

    fun setBend(project: Project, edit: SetAutomationBend): EditResult {
        resolve(project, edit.target) ?: return unresolved(project, edit.target)
        val curve = project.automation(edit.target) ?: return rejected(EditRejection.NoAutomation)
        // The last point has no stretch after it.
        if (edit.index < 0 || edit.index >= curve.points.lastIndex) return rejected(EditRejection.AutomationOutOfRange)
        val point = curve.points[edit.index]
        val bend = edit.bend.stored()
        if (point.bend == bend) return EditResult.Applied(project)
        return applied(project, edit.target, curve.copy(points = curve.points.replacingAt(edit.index, point.copy(bend = bend))))
    }

    fun setOn(project: Project, edit: SetAutomationOn): EditResult {
        val setting = resolve(project, edit.target) ?: return unresolved(project, edit.target)
        val curve = project.automation(edit.target) ?: return rejected(EditRejection.NoAutomation)
        if (curve.on == edit.on) return EditResult.Applied(project)
        val switched = project.withAutomation(edit.target, curve.copy(on = edit.on))
        return EditResult.Applied(if (edit.on) switched else switched.withPlain(edit.target, curve.valueAt(place(edit.at), setting.scale)))
    }

    fun clear(project: Project, edit: ClearAutomation): EditResult {
        resolve(project, edit.target) ?: return unresolved(project, edit.target)
        val curve = project.automation(edit.target) ?: return rejected(EditRejection.NoAutomation)
        return removed(project, edit.target, curve, edit.at)
    }

    fun record(project: Project, edit: RecordAutomation): EditResult {
        var next = project
        for (write in edit.writes) {
            val setting = resolve(next, write.target) ?: return unresolved(next, write.target)
            if (!write.holds(setting.scale)) return rejected(EditRejection.AutomationOutOfRange)
            val spliced = AutomationSplice.apply(next.automation(write.target), setting.plain, write, setting.scale)
            if (spliced.points.size > AutomationCurve.MAX_POINTS) return rejected(EditRejection.AutomationPointLimit)
            if (!spliced.holds(setting.scale)) return rejected(EditRejection.AutomationOutOfRange)
            next = next.withAutomation(write.target, spliced)
        }
        return EditResult.Applied(next)
    }

    /**
     * [project] with the curves of [targets] that are on switched off: a setting changed by hand is handed over in the
     * same result (spec FR-041). A setting without a curve, or whose curve is off already, is left as it is.
     */
    fun handedOver(project: Project, targets: Iterable<AutomationTarget>): Project {
        var next = project
        for (target in targets) {
            val curve = next.automation(target) ?: continue
            if (curve.on) next = next.withAutomation(target, curve.copy(on = false))
        }
        return next
    }

    // --- Shared steps ----------------------------------------------------------------------------------------------------

    private fun resolve(project: Project, target: AutomationTarget): Setting? {
        val scale = project.scale(target) ?: return null
        val plain = project.plain(target) ?: return null
        return Setting(scale, plain)
    }

    /** Why [target] did not resolve: its track or its effect is not there, or its effect has no such knob. */
    private fun unresolved(project: Project, target: AutomationTarget): EditResult = when (target) {
        is AutomationTarget.TrackVolume -> rejected(EditRejection.UnknownTrack(target.track))
        is AutomationTarget.TrackPan -> rejected(EditRejection.UnknownTrack(target.track))
        AutomationTarget.MasterVolume -> rejected(EditRejection.UnknownAutomationSetting)
        is AutomationTarget.EffectKnob -> {
            val rack = project.rack(target.rack)
            when {
                rack == null -> rejected(EditRejection.UnknownTrack((target.rack as RackTarget.Track).id))
                rack.chain.none { it.id == target.effect } -> rejected(EditRejection.UnknownEffect(target.effect))
                else -> rejected(EditRejection.UnknownAutomationSetting)
            }
        }
    }

    private fun rejected(reason: EditRejection): EditResult = EditResult.Rejected(reason)

    private fun applied(project: Project, target: AutomationTarget, curve: AutomationCurve): EditResult =
        EditResult.Applied(project.withAutomation(target, curve))

    /** [curve] stored when it keeps the rules; the project as it was when the edit changed nothing. */
    private fun validated(project: Project, target: AutomationTarget, curve: AutomationCurve, setting: Setting): EditResult = when {
        !curve.holds(setting.scale) -> rejected(EditRejection.AutomationOutOfRange)
        curve == project.automation(target) -> EditResult.Applied(project)
        else -> applied(project, target, curve)
    }

    /** The curve gone; if it was on, the setting keeps the value it had at [at]. */
    private fun removed(project: Project, target: AutomationTarget, curve: AutomationCurve, at: Beats): EditResult {
        val without = project.withAutomation(target, null)
        val scale = project.scale(target)
        return EditResult.Applied(if (curve.on && scale != null) without.withPlain(target, curve.valueAt(place(at), scale)) else without)
    }

    /** A place a curve can be read at: a playhead that is not a number reads as the start. */
    private fun place(at: Beats): Beats = if (at.value.isNaN()) Beats.Zero else at

    /** A bend as a point stores it: nothing for the straight line. */
    private fun Bend?.stored(): Bend? = this?.takeUnless { it == Bend.Straight }
}
