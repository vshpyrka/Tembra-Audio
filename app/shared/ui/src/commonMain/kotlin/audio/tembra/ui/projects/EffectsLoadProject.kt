package audio.tembra.ui.projects

import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipTemplate
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.IdGenerator
import audio.tembra.core.project.ImportAsNewTracks
import audio.tembra.core.project.ImportToTrack
import audio.tembra.core.project.NewTrackWithClip
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.data.projects.ImportResult

/**
 * The load project of feature 013 (spec SC-005; contracts/perf-instrumentation.md, phase `effects-load`): its fixed
 * identity, so the journeys find its card at `projects.card.effectsLoad` (`PerfAnchors.PROJECTS_CARD_EFFECTS_LOAD`) and
 * a later launch finds the project already built, and what it holds: eight tracks, each playing one of the demo's
 * loops twice in a row from the start, with an equaliser and a compressor on every track, a reverb on tracks 1, 4 and 7, a delay on
 * 2, 5 and 8 and a distortion on 3 and 6, and an equaliser and a compressor on the master. Twenty-six effects.
 *
 * Every effect stands at its defaults except the equalisers: a flat equaliser passes the sound untouched and the engine
 * skips its bands, so it would load nothing. They take the type's first preset after "Default" instead, and the
 * project's twenty-six effects all work on the sound.
 */
object EffectsLoadProject {
    val ID = ProjectId("effectsLoad")
    const val NAME = "Effects load project (26 effects)"

    /**
     * A project built before each loop played twice is about 31 s long and is built again: the journey drags for 30 s
     * and playback stops at the end of the last clip. The built one is about 62 s.
     */
    const val MIN_LENGTH_SECONDS = 50.0

    /** How many tracks the project has: one imported loop each, the demo's four loops twice over. */
    const val TRACKS = 8

    /** The master's rack, in order. */
    val MasterEffects: List<EffectType> = listOf(EffectType.ParametricEq, EffectType.Compressor)

    /** The rack of track [number], counted from 1, in order: the equaliser, the compressor, then the third by the track. */
    fun effectsOfTrack(number: Int): List<EffectType> = listOf(
        EffectType.ParametricEq,
        EffectType.Compressor,
        when (number % THIRD_EFFECTS) {
            1 -> EffectType.Reverb
            2 -> EffectType.Delay
            else -> EffectType.Distortion
        },
    )

    /**
     * [empty], the project as it was created, with one track per imported loop of [loops], each clip at the start, and
     * every rack filled. Pure but for the ids it draws. Null when the editor refuses a step, which no document this
     * function builds makes it do.
     */
    fun build(empty: Project, loops: List<ImportResult.Accepted>): Project? {
        val tracks = loops.map { loop ->
            NewTrackWithClip(IdGenerator.trackId(), ClipTemplate.nameOf(loop.asset.fileName), loop.clip.toClip(IdGenerator.clipId(), Beats.Zero, empty.tempo))
        }
        var project = empty.with(ImportAsNewTracks(tracks, loops.associate { it.assetId to it.asset })) ?: return null
        // Each loop twice, the copy right after the first (the editor places it at the first free span): playback stops by
        // itself at the end of the last clip, and the journey drags for thirty seconds of the loops' thirty-one.
        for ((index, loop) in loops.withIndex()) {
            project = project.with(ImportToTrack(tracks[index].trackId, listOf(loop.clip.toClip(IdGenerator.clipId(), Beats.Zero, empty.tempo)))) ?: return null
        }
        tracks.forEachIndexed { index, track ->
            for (type in effectsOfTrack(index + 1)) project = project.withEffect(RackTarget.Track(track.trackId), type) ?: return null
        }
        for (type in MasterEffects) project = project.withEffect(RackTarget.Master, type) ?: return null
        return project
    }

    /** One more effect of [type] at the end of [target]'s rack: at its defaults, an equaliser at its working preset. */
    private fun Project.withEffect(target: RackTarget, type: EffectType): Project? {
        val add = AddEffect(target, type)
        val added = with(add) ?: return null
        return when (type) {
            EffectType.ParametricEq -> added.with(SetEffectSettings(target, add.id, EffectPresets.of(type)[FIRST_PRESET].settings))
            EffectType.Distortion, EffectType.Compressor, EffectType.Reverb, EffectType.Delay -> added
        }
    }

    private fun Project.with(edit: ProjectEdit): Project? = when (val result = ProjectEditor.apply(this, edit)) {
        is EditResult.Applied -> result.project
        is EditResult.Rejected -> null
    }

    /** Reverb, delay and distortion take turns as a track's third effect. */
    private const val THIRD_EFFECTS = 3

    /** The first preset after "Default" in a type's list (spec FR-061). */
    private const val FIRST_PRESET = 1
}
