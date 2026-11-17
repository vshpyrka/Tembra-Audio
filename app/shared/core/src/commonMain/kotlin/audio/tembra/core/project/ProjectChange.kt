package audio.tembra.core.project

import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.TimeSignature

/**
 * What changed between two documents, named so that a screen can say what an undone or redone step was when it is
 * not on show (feature 013, spec FR-015; contracts/effects-session.md "What an undone step was"). The history keeps
 * snapshots only, so the name comes from comparing them ([between]), in the direction given: undoing an added effect
 * reads as [EffectRemoved]. A `type` is null for an effect of a type this version does not know.
 */
sealed interface ProjectChange {
    data class EffectAdded(val target: RackTarget, val type: EffectType?) : ProjectChange

    data class EffectRemoved(val target: RackTarget, val type: EffectType?) : ProjectChange

    /** The rack's order changed; [type] is the effect that now comes earlier (a move up and its neighbour's move down are one change). */
    data class EffectMoved(val target: RackTarget, val type: EffectType?) : ProjectChange

    /** An effect's own switch, now [on]. */
    data class EffectSwitched(val target: RackTarget, val type: EffectType?, val on: Boolean) : ProjectChange

    /** The rack's switch, now [on]. */
    data class RackSwitched(val target: RackTarget, val on: Boolean) : ProjectChange

    /**
     * An effect's settings changed; [setting] is the wire key of the first one that differs in the ABI's parameter
     * order (`EffectType.parameters`): "drive", "character", an equaliser band's "gain".
     */
    data class EffectSettingChanged(val target: RackTarget, val type: EffectType, val setting: String) : ProjectChange

    /** Clips were added, removed, moved or cut on a track both documents hold. */
    data object ClipsChanged : ProjectChange

    /** A track was added or removed, or the tracks' order changed. */
    data object TracksChanged : ProjectChange

    /** One of a track's own fields changed. */
    data class TrackChanged(val id: TrackId, val field: TrackField) : ProjectChange

    /** One of the project's own fields changed. */
    data class ProjectFieldChanged(val field: ProjectField) : ProjectChange

    companion object {
        /**
         * The first difference between [before] and [after] in a fixed order, or null when they are equal: a rack
         * (the tracks' in [after]'s order, then the master's; within a rack an added effect, a removed one, the
         * order, an effect's switch, the rack's switch, a setting), then clips, the track list, a track's fields,
         * tempo, signature, master volume and the project's other fields. Pure. The project's identity is not
         * compared: both documents are snapshots of one project.
         */
        fun between(before: Project, after: Project): ProjectChange? {
            if (before == after) return null
            val pairs = after.tracks.mapNotNull { track -> before.findTrack(track.id)?.let { it to track } }
            for ((was, now) in pairs) rackChange(RackTarget.Track(now.id), was.effects, now.effects)?.let { return it }
            rackChange(RackTarget.Master, before.masterEffects, after.masterEffects)?.let { return it }
            if (pairs.any { (was, now) -> was.clips != now.clips }) return ClipsChanged
            if (before.tracks.map { it.id } != after.tracks.map { it.id }) return TracksChanged
            for ((was, now) in pairs) trackField(was, now)?.let { return TrackChanged(now.id, it) }
            projectField(before, after)?.let { return ProjectFieldChanged(it) }
            return if (before.assets != after.assets) ClipsChanged else null
        }

        private fun rackChange(target: RackTarget, before: EffectRack, after: EffectRack): ProjectChange? {
            if (before == after) return null
            val pairs = after.chain.mapNotNull { effect -> before.chain.firstOrNull { it.id == effect.id }?.let { it to effect } }
            after.chain.firstOrNull { effect -> before.chain.none { it.id == effect.id } }?.let { return EffectAdded(target, it.type) }
            before.chain.firstOrNull { effect -> after.chain.none { it.id == effect.id } }?.let { return EffectRemoved(target, it.type) }
            // An effect whose id now carries another type (or another unknown effect) is not the effect it was.
            pairs.firstOrNull { (was, now) -> was.replacedBy(now) }?.let { (was, _) -> return EffectRemoved(target, was.type) }
            after.chain.withIndex().firstOrNull { (index, effect) -> before.chain.getOrNull(index)?.id != effect.id }?.let { return EffectMoved(target, it.value.type) }
            pairs.firstOrNull { (was, now) -> was.on != now.on }?.let { (_, now) -> return EffectSwitched(target, now.type, now.on) }
            if (before.on != after.on) return RackSwitched(target, after.on)
            for ((was, now) in pairs) {
                val type = now.type ?: continue
                firstSettingThatDiffers(type, was.settings, now.settings)?.let { return EffectSettingChanged(target, type, it) }
            }
            return null
        }

        /** True when [other], under the same id, is of another type, or both are unknown and not the same object. */
        private fun Effect.replacedBy(other: Effect): Boolean = type != other.type || (type == null && settings != other.settings)

        /** The wire key of the first value that differs in the ABI's parameter order; null for equal settings. */
        private fun firstSettingThatDiffers(type: EffectType, before: EffectSettings, after: EffectSettings): String? {
            if (before == after) return null
            // One signature for both sides: only the settings are compared, never the project around them.
            val was = before.values(TimeSignature.Default)
            val now = after.values(TimeSignature.Default)
            val index = was.indices.firstOrNull { it >= now.size || was[it].toRawBits() != now[it].toRawBits() }
            // Different settings with equal values: an equaliser whose band count is not four.
            return if (index == null) BANDS else type.parameterAt(index)
        }

        private fun trackField(before: Track, after: Track): TrackField? = when {
            before.name != after.name -> TrackField.Name
            before.label != after.label -> TrackField.Label
            before.colorIndex != after.colorIndex -> TrackField.Color
            before.gainDb != after.gainDb -> TrackField.Gain
            before.muted != after.muted -> TrackField.Muted
            before.soloed != after.soloed -> TrackField.Soloed
            before.pan != after.pan -> TrackField.Pan
            else -> null
        }

        private fun projectField(before: Project, after: Project): ProjectField? = when {
            before.tempo != after.tempo -> ProjectField.Tempo
            before.timeSignature != after.timeSignature -> ProjectField.TimeSignature
            before.masterVolume != after.masterVolume -> ProjectField.MasterVolume
            before.name != after.name -> ProjectField.Name
            before.description != after.description -> ProjectField.Description
            before.key != after.key -> ProjectField.Key
            before.countIn != after.countIn -> ProjectField.CountIn
            before.metronomeOn != after.metronomeOn -> ProjectField.Metronome
            else -> null
        }

        private const val BANDS = "bands"
    }
}
