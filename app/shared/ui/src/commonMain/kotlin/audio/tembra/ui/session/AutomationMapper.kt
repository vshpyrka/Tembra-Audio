package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.MasterVolumeScale
import audio.tembra.core.automation.PanScale
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.automation.automatedTargets
import audio.tembra.core.automation.followed
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Project
import audio.tembra.core.project.effect
import audio.tembra.engine.AutomationAudio
import audio.tembra.engine.EngineCurve
import audio.tembra.engine.EngineCurveKind
import audio.tembra.engine.EnginePoints
import kotlinx.collections.immutable.PersistentList

/**
 * The project's automation as the engine takes it (feature 015, contracts/document-and-session.md §5 rule 1; research
 * R13): which curves play, at which of the engine's addresses, and their points in the unit of the setter each curve
 * replaces.
 *
 * A curve plays when it is on, its setting resolves, its effect has a handle and is using the setting, and no hand is
 * writing it. The switch of a band, an effect or a rack is not asked: a curve behind one that is off is still the
 * engine's, so its controls keep moving. A track's target is its index in the arrangement and the master's is
 * [AutomationAudio.MASTER_TARGET], as the racks'.
 *
 * A point's value is the linear gain of `setTrack` for a track's volume, −1…1 for a pan, 0…1 for the master and the
 * setting's own unit for an effect; its travel is the control's at that value, from the setting's scale, and a
 * straight stretch is the bend (0.5, 0.5). The points of a curve are packed once: while a curve's list of points is
 * the same object, its [EnginePoints] are too, which is what tells the session that a curve was not touched (rule 3).
 * That memory is all the state there is, so one mapper serves one session, on its thread.
 */
class AutomationMapper {
    private val packed = HashMap<AutomationTarget, Packed>()

    /** The points of one setting as they were packed last, with the document's list they were packed from. */
    private class Packed(val from: PersistentList<AutomationPoint>, val points: EnginePoints)

    /**
     * Every curve of [project] that plays, in the order the project lists its settings: the tracks' in their order
     * (volume, pan, then each effect's knobs), then the master's. [handles] are the engine's handles of the effects
     * it holds; a setting in [held] is being written by a hand and plays no curve meanwhile.
     */
    fun playing(project: Project, handles: Map<EffectId, Int>, held: Set<AutomationTarget> = emptySet()): List<EngineCurve> {
        val curves = ArrayList<EngineCurve>()
        forEachPlaying(project, handles, held) { _, curve -> curves += curve }
        return curves
    }

    /** [playing], each curve with the setting it belongs to; the points of settings that have no curve any more are forgotten. */
    fun forEachPlaying(project: Project, handles: Map<EffectId, Int>, held: Set<AutomationTarget>, action: (AutomationTarget, EngineCurve) -> Unit) {
        val targets = project.automatedTargets
        if (packed.isNotEmpty()) packed.keys.retainAll(targets.toSet())
        for (target in targets) {
            if (target in held) continue
            action(target, curve(project, target, handles) ?: continue)
        }
    }

    /** The curve of the setting at [target] as the engine plays it; null when it plays none. */
    fun curve(project: Project, target: AutomationTarget, handles: Map<EffectId, Int>): EngineCurve? {
        val curve = project.followed(target) ?: return null
        return when (target) {
            is AutomationTarget.TrackVolume -> {
                val index = trackIndex(project, target.owner) ?: return null
                EngineCurve(index, EngineCurveKind.Volume, law = VolumeScale.law, low = 0f, high = FullGain, points = points(target, curve, VolumeScale))
            }
            is AutomationTarget.TrackPan -> {
                val index = trackIndex(project, target.owner) ?: return null
                EngineCurve(index, EngineCurveKind.Pan, law = PanScale.law, low = -1f, high = 1f, points = points(target, curve, PanScale))
            }
            AutomationTarget.MasterVolume ->
                EngineCurve(AutomationAudio.MASTER_TARGET, EngineCurveKind.Volume, law = MasterVolumeScale.law, low = 0f, high = 1f, points = points(target, curve, MasterVolumeScale))
            is AutomationTarget.EffectKnob -> {
                val index = trackIndex(project, target.rack) ?: return null
                val effect = project.effect(target.rack, target.effect) ?: return null
                val type = effect.type ?: return null
                val setting = target.key.settingOf(type) ?: return null
                val handle = handles[effect.id] ?: return null
                val param = parameterOf(type, target) ?: return null
                val scale = EffectSettingScale.of(setting)
                EngineCurve(
                    target = index,
                    kind = EngineCurveKind.Effect,
                    effect = handle,
                    param = param,
                    law = scale.law,
                    low = setting.range.start,
                    high = setting.range.endInclusive,
                    points = points(target, curve, scale),
                )
            }
        }
    }

    /** Forgets every packed curve: the project closed. */
    fun forget() = packed.clear()

    private fun points(target: AutomationTarget, curve: AutomationCurve, scale: SettingScale): EnginePoints {
        val last = packed[target]
        if (last != null && last.from === curve.points) return last.points
        val from = curve.points
        val count = from.size
        val beats = DoubleArray(count)
        val values = FloatArray(count)
        val travels = FloatArray(count)
        val bendX = FloatArray(count)
        val bendY = FloatArray(count)
        for (index in 0 until count) {
            val point = from[index]
            val bend = point.bend ?: Bend.Straight
            beats[index] = point.beats.value
            values[index] = engineValue(target, point.value)
            travels[index] = scale.travelOf(point.value)
            bendX[index] = bend.x
            bendY[index] = bend.y
        }
        return EnginePoints(count, beats, values, travels, bendX, bendY).also { packed[target] = Packed(from, it) }
    }

    companion object {
        /** The most a fader gives, as the engine's gain: the top of a volume curve's range, which the fader's law does not read. */
        private val FullGain = GainDb(GainDb.MAX).toLinear()

        /** [value], which is in the document's unit, in the unit of the engine's setter for [target]. */
        fun engineValue(target: AutomationTarget, value: Float): Float = when (target) {
            is AutomationTarget.TrackVolume -> GainDb.clamped(value).toLinear()
            is AutomationTarget.TrackPan -> value / Pan.MAX
            AutomationTarget.MasterVolume -> value / FULL_PERCENT
            is AutomationTarget.EffectKnob -> value
        }

        /**
         * The index of the knob [target] names among the parameters of an effect of [type], in the ABI's order: an
         * equaliser's follow one another band by band. Null for a key the type has no parameter for.
         */
        fun parameterOf(type: EffectType, target: AutomationTarget.EffectKnob): Int? {
            val within = type.parameters.indexOf(target.key.name)
            if (within < 0) return null
            return (target.key.band ?: 0) * type.parameters.size + within
        }

        /** The engine's target of the rack or the strip of [owner]: a track's index, the master's own number; null past the last one. */
        fun trackIndex(project: Project, owner: RackTarget): Int? = when (owner) {
            is RackTarget.Track -> project.tracks.indexOfFirst { it.id == owner.id }.takeIf { it in 0 until AutomationAudio.MASTER_TARGET }
            RackTarget.Master -> AutomationAudio.MASTER_TARGET
        }

        private const val FULL_PERCENT = 100f
    }
}
