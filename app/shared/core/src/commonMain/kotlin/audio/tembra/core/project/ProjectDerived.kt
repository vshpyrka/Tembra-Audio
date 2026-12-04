package audio.tembra.core.project

import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.RackTarget

/*
 * Derived values of the document (data-model.md section 1, "Derived values"): pure functions over a Project kept
 * beside the data holder as extensions so the serialisable classes stay plain (`kotlin-api-design`: project-owned
 * receivers, no policy, no state).
 */

/** The one-entry tempo map of the project. */
val Project.tempoMap: TempoMap get() = TempoMap(tempo, timeSignature)

/**
 * The tempo a clip's audio is measured at (contracts/clip-tempo.md): its own while it follows the project tempo, the
 * project's otherwise. Every conversion between a position inside a clip and frames of its audio goes through it;
 * positions on the timeline keep [tempoMap].
 */
fun Project.clipTempoMap(clip: Clip): TempoMap = if (clip.followsTempo) TempoMap(clip.tempo, timeSignature) else tempoMap

/**
 * A clip's length in beats; zero when its asset is missing from the document. Independent of the project tempo while
 * the clip follows it.
 */
fun Project.clipLengthBeats(clip: Clip): Beats {
    val asset = assets[clip.assetId] ?: return Beats.Zero
    return clipTempoMap(clip).framesToBeats(clip.lengthFrames, asset.sampleRate)
}

/** Where a clip ends in beats at the current tempo. */
fun Project.clipEndBeats(clip: Clip): Beats = clip.startBeats + clipLengthBeats(clip)

/** The end of the last clip; zero for a project without clips (spec FR-010). */
val Project.lengthBeats: Beats
    get() = tracks.asSequence().flatMap { it.clips.asSequence() }.map { clipEndBeats(it) }.maxOrNull() ?: Beats.Zero

/** [lengthBeats] through the tempo map. */
val Project.lengthSeconds: Double get() = tempoMap.beatsToSeconds(lengthBeats)

/** The solo/mute truth table of spec FR-024: with any solo, the soloed and unmuted tracks; otherwise every unmuted one. */
val Project.audibleTracks: Set<TrackId>
    get() {
        val anySolo = tracks.any { it.soloed }
        return tracks.filter { !it.muted && (!anySolo || it.soloed) }.map { it.id }.toSet()
    }

/** Asset ids no clip references (deleted by the repository once the history no longer holds them). */
val Project.unusedAssets: Set<AudioAssetId>
    get() {
        val used = tracks.asSequence().flatMap { it.clips.asSequence() }.map { it.assetId }.toSet()
        return assets.keys.filterNot { it in used }.toSet()
    }

/** Clips across every track. */
val Project.clipCount: Int get() = tracks.sumOf { it.clips.size }

fun Project.findTrack(id: TrackId): Track? = tracks.firstOrNull { it.id == id }

fun Project.findClip(id: ClipId): Clip? = tracks.asSequence().flatMap { it.clips.asSequence() }.firstOrNull { it.id == id }

/** The track holding a clip. */
fun Project.trackOf(clipId: ClipId): Track? = tracks.firstOrNull { track -> track.clips.any { it.id == clipId } }

/**
 * The clips of a track whose span in beats at the current tempo crosses `[startBeats, endBeats)`, in start order
 * (feature 010, spec FR-013: the editor's replacement rule and the renderer's muting rule). Touching does not count,
 * a clip whose asset is missing has no length and never counts, and an unknown track has none.
 */
fun Project.clipsOverlapping(trackId: TrackId, startBeats: Beats, endBeats: Beats): List<Clip> {
    val track = findTrack(trackId) ?: return emptyList()
    return track.clips
        .filter { clip ->
            val end = clipEndBeats(clip).value
            end > clip.startBeats.value && clip.startBeats.value < endBeats.value - OVERLAP_EPSILON && startBeats.value < end - OVERLAP_EPSILON
        }
        .sortedBy { it.startBeats.value }
}

/** Every rack's target (feature 013, spec FR-009): the tracks in their order, then the master. */
val Project.rackTargets: List<RackTarget> get() = tracks.map { RackTarget.Track(it.id) } + RackTarget.Master

/** The rack of [target]; null for a track the project does not hold. The master always has one. */
fun Project.rack(target: RackTarget): EffectRack? = when (target) {
    is RackTarget.Track -> findTrack(target.id)?.effects
    RackTarget.Master -> masterEffects
}

/** How many effects the rack of [target] holds, whatever their switches: the track menu's and the master strip's count. */
fun Project.effectCount(target: RackTarget): Int = rack(target)?.chain?.size ?: 0

/** How many effects of [target]'s rack change the sound now (`EffectRack.sounding`); 0 while the rack is off. */
fun Project.effectsSounding(target: RackTarget): Int = rack(target)?.sounding ?: 0

/** True while any track's rack or the master's holds an effect that changes the sound. */
val Project.anyEffectSounding: Boolean get() = masterEffects.sounding > 0 || tracks.any { it.effects.sounding > 0 }

/** Absorbs the last-bit error of beat arithmetic so touching clips never count as overlapping (the editor's margin). */
private const val OVERLAP_EPSILON = 1e-9
