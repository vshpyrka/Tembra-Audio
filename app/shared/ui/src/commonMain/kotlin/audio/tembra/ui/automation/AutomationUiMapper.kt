package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automated
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Percent
import audio.tembra.core.project.Project
import audio.tembra.core.project.effect
import audio.tembra.core.project.findTrack
import audio.tembra.core.project.rack
import kotlin.math.roundToInt
import kotlinx.collections.immutable.toPersistentList

/**
 * The one mapping from the open project and the store's view state to what the screens are given of automation
 * (feature 015, data-model.md §4.2; spec SC-010): a row's lane with the list of its settings, a control's mark and menu
 * state, and a row's count of curves. Every ViewModel maps through it, so the lanes, the lists, the marks on the
 * strips, the cards and the headers and the menus' counts cannot disagree. Pure.
 */
object AutomationUiMapper {
    /**
     * The lane of [owner]'s row as it is rendered at the session's [position], or null while the store holds no open
     * lane for the row or the row is gone. The lane shows the setting it showed last; one that no longer resolves (its
     * effect was removed) gives way to the row's volume. [locked] says a take or a count-in runs. [pass] holds the
     * working curve of each setting the pass that is being recorded has written (`SessionState.passCurves`): the lane
     * of such a setting draws that curve until the pass ends, and shows no selection, whose points are the document's.
     * The lane carries the list its setting button opens ([list]) and, for a setting its effect is not using, the line
     * that says why (spec FR-050).
     */
    fun lane(
        project: Project,
        view: AutomationViewState,
        owner: RackTarget,
        position: Beats,
        locked: Boolean,
        pass: Map<AutomationTarget, AutomationCurve> = emptyMap(),
    ): LaneUi? {
        if (owner !in view.lanes) return null
        val wanted = view.settingOf(owner)
        val target = if (project.scale(wanted) != null) wanted else AutomationViewState.volumeOf(owner)
        val scale = project.scale(target) ?: return null
        val plain = project.plain(target) ?: return null
        val written = pass[target]
        val curve = written ?: project.automation(target)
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
            unusedReason = AutomationCopy.unusedReason(target, project),
            settings = list(project, owner, pass),
            selection = view.selection?.takeIf { it.target == target && written == null },
            cursor = view.cursor?.takeIf { it.target == target && written == null }?.index,
            value = if (curve != null && on && !unused) curve.valueAt(position, scale) else plain,
            locked = locked,
            written = written != null,
            colorIndex = colorIndex(project, owner),
        )
    }

    /**
     * The list of [owner]'s row (spec FR-012; contracts/automation-ui.md §6): its volume and its pan, or the master
     * volume alone; every other setting that has a curve, named with its effect; and the rack's effects in the rack's
     * order, each with its knobs of FR-002 in the order of `EffectSettings.settingsOf`. An effect of an unknown type
     * and a kept curve of one are not listed, nor is any switch or choice of FR-003: an effect lists what
     * `EffectSettings.settingsOf` gives its type, and no more. A setting carries the mark its control carries wherever
     * it is listed, so one the pass that is being recorded has written ([pass]) is marked by its working curve and
     * stands among the automated ones. Empty for a row the project does not hold.
     */
    fun list(project: Project, owner: RackTarget, pass: Map<AutomationTarget, AutomationCurve> = emptyMap()): LaneListUi {
        val rack = project.rack(owner) ?: return LaneListUi.Empty
        val own: List<AutomationTarget> = when (owner) {
            is RackTarget.Track -> listOf(AutomationTarget.TrackVolume(owner.id), AutomationTarget.TrackPan(owner.id))
            RackTarget.Master -> listOf(AutomationTarget.MasterVolume)
        }
        val effects = rack.chain.mapIndexedNotNull { index, effect ->
            val type = effect.type ?: return@mapIndexedNotNull null
            val entries = EffectSettings.settingsOf(type).map { setting ->
                val target = AutomationTarget.EffectKnob(owner, effect.id, SettingKey.of(setting))
                LaneEntryUi(target, AutomationCopy.title(target, project), markOf(pass[target] ?: project.automation(target)))
            }
            LaneEffectUi(effect.id, index, AutomationCopy.effect(owner, effect.id, project), entries.toPersistentList())
        }
        // The automated ones are the marked knobs in the order the effects list them, which is the document's
        // (`Project.automated`): the rack's order, then the settings' order.
        val automated = effects.flatMap { effect ->
            effect.entries.filter { it.mark != AutomationMark.None }.map { it.copy(label = AutomationCopy.listed(it.target, project)) }
        }
        return LaneListUi(
            fixed = own.map { LaneEntryUi(it, AutomationCopy.title(it, project), markOf(pass[it] ?: project.automation(it))) }.toPersistentList(),
            automated = automated.toPersistentList(),
            effects = effects.toPersistentList(),
        )
    }

    /**
     * What the control of [target] needs for its mark and its menu. A setting the pass that is being recorded has
     * written ([pass]) is marked by its working curve, as its lane draws it.
     */
    fun control(
        project: Project,
        view: AutomationViewState,
        target: AutomationTarget,
        pass: Map<AutomationTarget, AutomationCurve> = emptyMap(),
    ): ControlAutomationUi {
        val curve = pass[target] ?: project.automation(target)
        return ControlAutomationUi(
            target = target,
            mark = markOf(curve),
            armed = target in view.armed,
            hasCurve = curve != null,
            on = curve?.on == true,
        )
    }

    /** The mark beside [target]'s control: nothing without a curve, [AutomationMark.On] while the setting follows it. */
    fun mark(project: Project, target: AutomationTarget): AutomationMark = markOf(project.automation(target))

    /** The mark of a setting whose curve is [curve]: none without one, [AutomationMark.Off] for one that is switched off. */
    private fun markOf(curve: AutomationCurve?): AutomationMark = when (curve?.on) {
        null -> AutomationMark.None
        true -> AutomationMark.On
        false -> AutomationMark.Off
    }

    /**
     * The value [target]'s control shows at the session's [position], in the setting's own unit: the curve's while the
     * setting follows one, else the stored value; null for a setting that does not resolve. A setting the pass that
     * is being recorded has written ([pass]) follows its working curve.
     */
    fun shown(project: Project, target: AutomationTarget, position: Beats, pass: Map<AutomationTarget, AutomationCurve> = emptyMap()): Float? {
        val plain = project.plain(target) ?: return null
        val curve = (pass[target] ?: project.automation(target))?.takeIf { it.on } ?: return plain
        val scale = project.scale(target) ?: return plain
        return if (used(project, target)) curve.valueAt(position, scale) else plain
    }

    /**
     * The master volume on show, in whole percent: the stored one, and the curve's at the session's [position] while
     * the volume follows one (spec FR-040). The mixer's master strip and the transport bar's slider show this one
     * figure, and a report of either is held against it.
     */
    fun masterPercent(project: Project, position: Beats, pass: Map<AutomationTarget, AutomationCurve> = emptyMap()): Int =
        shown(project, AutomationTarget.MasterVolume, position, pass)?.let { Percent.clamped(it.roundToInt()).value } ?: project.masterVolume.value

    /**
     * [effect]'s settings as its card shows them (spec FR-040): the stored ones with the value at [position] of every
     * setting that follows a curve laid over them, a curve that [pass] is writing before the document's. The stored
     * settings themselves, the same object, when none follows one: a setting without a curve, with one that is off, or
     * one its effect is not using now (FR-050).
     */
    fun shown(
        project: Project,
        rack: RackTarget,
        effect: Effect,
        position: Beats,
        pass: Map<AutomationTarget, AutomationCurve> = emptyMap(),
    ): EffectSettings {
        val type = effect.type ?: return effect.settings
        var shown = effect.settings
        for (setting in EffectSettings.settingsOf(type)) {
            val target = AutomationTarget.EffectKnob(rack, effect.id, SettingKey.of(setting))
            val curve = (pass[target] ?: project.automation(target))?.takeIf { it.on } ?: continue
            if (!setting.usedBy(effect.settings)) continue
            shown = setting.withValue(shown, curve.valueAt(position, EffectSettingScale.of(setting)))
        }
        return shown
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
