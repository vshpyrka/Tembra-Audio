package audio.tembra.core.automation

import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSetting
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Percent
import audio.tembra.core.project.Project
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.effect
import audio.tembra.core.project.findTrack
import audio.tembra.core.project.rack
import kotlin.math.roundToInt

/*
 * What a project answers about its automation (feature 015, data-model.md §1.4 to §1.6): pure functions over the
 * document, kept beside the holders as extensions so the serialisable classes stay plain (as `ProjectDerived.kt`).
 * An address that does not resolve (an unknown track or effect, a key the effect's type does not have) answers null
 * and changes nothing.
 */

/**
 * True when any holder holds a curve or a kept curve object: the document is then written at version 3
 * (data-model.md §1.6).
 */
internal val Project.hasAutomation: Boolean
    get() = masterAutomation != null ||
        masterEffects.chain.any { !it.automation.isEmpty } ||
        tracks.any { track -> track.automation != null || track.effects.chain.any { !it.automation.isEmpty } }

/** The curve of the setting at [target]; null when it has none or the address does not resolve. */
fun Project.automation(target: AutomationTarget): AutomationCurve? = when (target) {
    is AutomationTarget.TrackVolume -> findTrack(target.track)?.automation?.volume
    is AutomationTarget.TrackPan -> findTrack(target.track)?.automation?.pan
    AutomationTarget.MasterVolume -> masterAutomation?.volume
    is AutomationTarget.EffectKnob -> effect(target)?.takeIf { setting(it, target) != null }?.automation?.curves?.get(target.key)
}

/** The scale of the setting at [target]; null when the address does not resolve. */
fun Project.scale(target: AutomationTarget): SettingScale? = when (target) {
    is AutomationTarget.TrackVolume -> findTrack(target.track)?.let { VolumeScale }
    is AutomationTarget.TrackPan -> findTrack(target.track)?.let { PanScale }
    AutomationTarget.MasterVolume -> MasterVolumeScale
    is AutomationTarget.EffectKnob -> effect(target)?.let { setting(it, target) }?.let { EffectSettingScale.of(it) }
}

/**
 * The stored value of the setting at [target], in the unit of its scale: what the setting is while no curve drives
 * it. Null when the address does not resolve.
 */
fun Project.plain(target: AutomationTarget): Float? = when (target) {
    is AutomationTarget.TrackVolume -> findTrack(target.track)?.gainDb?.value
    is AutomationTarget.TrackPan -> findTrack(target.track)?.pan?.percent?.toFloat()
    AutomationTarget.MasterVolume -> masterVolume.value.toFloat()
    is AutomationTarget.EffectKnob -> effect(target)?.let { effect -> setting(effect, target)?.valueIn(effect.settings) }
}

/**
 * The curve the setting at [target] follows now, which the engine plays and every control shows (spec FR-040, FR-046):
 * its curve while that is on, and for an effect's knob only while the effect is using the setting (a delay's time
 * while it is synced follows none). Null for a setting that follows no curve and for an address that does not resolve.
 */
fun Project.followed(target: AutomationTarget): AutomationCurve? {
    val curve = automation(target)?.takeIf { it.on } ?: return null
    return when (target) {
        is AutomationTarget.TrackVolume, is AutomationTarget.TrackPan, AutomationTarget.MasterVolume -> curve
        is AutomationTarget.EffectKnob -> {
            val effect = effect(target) ?: return null
            val setting = setting(effect, target) ?: return null
            curve.takeIf { setting.usedBy(effect.settings) }
        }
    }
}

/**
 * This project with [value] stored as the plain value of the setting at [target] (data-model.md §1.5): a value a
 * curve had when it was switched off or cleared. It is held to the setting's range; a pan and the master volume are
 * whole numbers in the document and take the nearest one, a gain and an effect's setting keep the number. An address
 * that does not resolve leaves the project as it is. Also how the session lays the value a hand holds a setting at over
 * the document while a pass is being recorded (contracts/document-and-session.md §6), which is never saved.
 */
fun Project.withPlain(target: AutomationTarget, value: Float): Project = when (target) {
    is AutomationTarget.TrackVolume -> withTrack(target.track) { it.copy(gainDb = GainDb.clamped(value)) }
    is AutomationTarget.TrackPan -> withTrack(target.track) { it.copy(pan = Pan(PanScale.held(value).roundToInt())) }
    AutomationTarget.MasterVolume -> copy(masterVolume = Percent.clamped(MasterVolumeScale.held(value).roundToInt()))
    is AutomationTarget.EffectKnob -> withEffect(target) { effect, setting -> effect.copy(settings = setting.withValue(effect.settings, value)) }
}

/**
 * This project with [curve] as the curve of the setting at [target], or without one for null. A holder that is left
 * with nothing is not kept (data-model.md §1.1); the kept objects of a holder are never touched. An address that does
 * not resolve leaves the project as it is.
 */
fun Project.withAutomation(target: AutomationTarget, curve: AutomationCurve?): Project = when (target) {
    is AutomationTarget.TrackVolume -> withTrack(target.track) { it.copy(automation = (it.automation ?: TrackAutomation()).copy(volume = curve).orNull()) }
    is AutomationTarget.TrackPan -> withTrack(target.track) { it.copy(automation = (it.automation ?: TrackAutomation()).copy(pan = curve).orNull()) }
    AutomationTarget.MasterVolume -> copy(masterAutomation = (masterAutomation ?: MasterAutomation()).copy(volume = curve).orNull())
    is AutomationTarget.EffectKnob -> withEffect(target) { effect, _ ->
        val curves = if (curve == null) effect.automation.curves.removing(target.key) else effect.automation.curves.putting(target.key, curve)
        effect.copy(automation = if (curves.isEmpty() && effect.automation.kept.isEmpty()) EffectAutomation.None else effect.automation.copy(curves = curves))
    }
}

/**
 * The settings of [owner] that have a curve, in the order they are listed and reported (data-model.md §1.9): a
 * track's volume, its pan, then each effect's curves in the rack's order and, inside an effect, the order of its
 * settings. Empty for a track the project does not hold.
 */
fun Project.automated(owner: RackTarget): List<AutomationTarget> {
    val own: List<AutomationTarget> = when (owner) {
        is RackTarget.Track -> {
            val automation = findTrack(owner.id)?.automation
            listOfNotNull(
                automation?.volume?.let { AutomationTarget.TrackVolume(owner.id) },
                automation?.pan?.let { AutomationTarget.TrackPan(owner.id) },
            )
        }
        RackTarget.Master -> listOfNotNull(masterAutomation?.volume?.let { AutomationTarget.MasterVolume })
    }
    val knobs = rack(owner)?.chain.orEmpty().flatMap { effect ->
        val type = effect.type
        if (type == null || effect.automation.curves.isEmpty()) {
            emptyList()
        } else {
            EffectSettings.settingsOf(type).map { SettingKey.of(it) }.filter { it in effect.automation.curves }.map { AutomationTarget.EffectKnob(owner, effect.id, it) }
        }
    }
    return own + knobs
}

/** Every setting of the project that has a curve: the tracks' in their order, each as [automated] lists it, then the master's. */
val Project.automatedTargets: List<AutomationTarget>
    get() = tracks.flatMap { automated(RackTarget.Track(it.id)) } + automated(RackTarget.Master)

/** The effect [target] names; null when its rack or the effect is not in the project. */
private fun Project.effect(target: AutomationTarget.EffectKnob): Effect? = effect(target.rack, target.effect)

/** The knob [target] names on [effect]; null for an effect of an unknown type and for a key its type does not have. */
private fun setting(effect: Effect, target: AutomationTarget.EffectKnob): EffectSetting? = effect.type?.let { target.key.settingOf(it) }

private inline fun Project.withTrack(id: TrackId, change: (Track) -> Track): Project {
    val index = tracks.indexOfFirst { it.id == id }
    return if (index < 0) this else copy(tracks = tracks.replacingAt(index, change(tracks[index])))
}

private inline fun Project.withRack(owner: RackTarget, change: (EffectRack) -> EffectRack): Project = when (owner) {
    is RackTarget.Track -> withTrack(owner.id) { it.copy(effects = change(it.effects)) }
    RackTarget.Master -> copy(masterEffects = change(masterEffects))
}

private inline fun Project.withEffect(target: AutomationTarget.EffectKnob, change: (Effect, EffectSetting) -> Effect): Project {
    val effect = effect(target) ?: return this
    val setting = setting(effect, target) ?: return this
    return withRack(target.rack) { rack -> rack.copy(chain = rack.chain.replacingAt(rack.chain.indexOf(effect), change(effect, setting))) }
}
