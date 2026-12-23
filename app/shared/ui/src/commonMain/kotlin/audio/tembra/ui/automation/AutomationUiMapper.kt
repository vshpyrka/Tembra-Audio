package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.automated
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Project
import audio.tembra.core.project.effect
import audio.tembra.core.project.findTrack

/**
 * The one mapping from the open project and the store's view state to what the screens are given of automation
 * (feature 015, data-model.md §4.2; spec SC-010): a row's lane, a control's mark and menu state, and a row's count of
 * curves. Every ViewModel maps through it, so the lanes, the marks on the strips, the cards and the headers and the
 * menus' counts cannot disagree. Pure.
 */
object AutomationUiMapper {
    /**
     * The lane of [owner]'s row as it is rendered at the session's [position], or null while the store holds no open
     * lane for the row or the row is gone. The lane shows the setting it showed last; one that no longer resolves (its
     * effect was removed) gives way to the row's volume. [locked] says a take or a count-in runs.
     */
    fun lane(project: Project, view: AutomationViewState, owner: RackTarget, position: Beats, locked: Boolean): LaneUi? {
        if (owner !in view.lanes) return null
        val wanted = view.settingOf(owner)
        val target = if (project.scale(wanted) != null) wanted else AutomationViewState.volumeOf(owner)
        val scale = project.scale(target) ?: return null
        val plain = project.plain(target) ?: return null
        val curve = project.automation(target)
        val unused = !used(project, target)
        val on = curve?.on == true
        return LaneUi(
            owner = owner,
            target = target,
            // With its effect for an effect's setting, as the lane's header reads it: "Distortion · Tone".
            title = AutomationCopy.listed(target, project),
            ownerName = AutomationCopy.owner(target, project),
            curve = curve,
            scale = scale,
            plain = plain,
            on = on,
            armed = target in view.armed,
            unused = unused,
            selection = view.selection?.takeIf { it.target == target },
            cursor = view.cursor?.takeIf { it.target == target }?.index,
            value = if (curve != null && on && !unused) curve.valueAt(position, scale) else plain,
            locked = locked,
            colorIndex = colorIndex(project, owner),
        )
    }

    /** What the control of [target] needs for its mark and its menu. */
    fun control(project: Project, view: AutomationViewState, target: AutomationTarget): ControlAutomationUi {
        val curve = project.automation(target)
        return ControlAutomationUi(
            target = target,
            mark = mark(project, target),
            armed = target in view.armed,
            hasCurve = curve != null,
            on = curve?.on == true,
        )
    }

    /** The mark beside [target]'s control: nothing without a curve, [AutomationMark.On] while the setting follows it. */
    fun mark(project: Project, target: AutomationTarget): AutomationMark {
        val curve = project.automation(target) ?: return AutomationMark.None
        return if (curve.on) AutomationMark.On else AutomationMark.Off
    }

    /**
     * The value [target]'s control shows at the session's [position], in the setting's own unit: the curve's while the
     * setting follows one, else the stored value; null for a setting that does not resolve.
     */
    fun shown(project: Project, target: AutomationTarget, position: Beats): Float? {
        val plain = project.plain(target) ?: return null
        val curve = project.automation(target)?.takeIf { it.on } ?: return plain
        val scale = project.scale(target) ?: return plain
        return if (used(project, target)) curve.valueAt(position, scale) else plain
    }

    /** How many settings of [owner]'s row have a curve (spec FR-007): what the menu's entry counts. */
    fun count(project: Project, owner: RackTarget): Int = project.automated(owner).size

    /** False for an effect's setting that its effect is not using now (spec FR-050); every other setting is used. */
    fun used(project: Project, target: AutomationTarget): Boolean = when (target) {
        is AutomationTarget.TrackVolume, is AutomationTarget.TrackPan, AutomationTarget.MasterVolume -> true
        is AutomationTarget.EffectKnob -> {
            val effect = project.effect(target.rack, target.effect)
            val setting = effect?.type?.let(target.key::settingOf)
            setting == null || setting.usedBy(effect.settings)
        }
    }

    private fun colorIndex(project: Project, owner: RackTarget): Int = when (owner) {
        is RackTarget.Track -> project.findTrack(owner.id)?.colorIndex ?: 0
        RackTarget.Master -> 0
    }
}
