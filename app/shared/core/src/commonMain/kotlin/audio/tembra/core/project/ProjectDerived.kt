package audio.tembra.core.project

import audio.tembra.core.drums.Drums
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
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

/** The end of the last clip of either kind; zero for a project without clips (spec FR-010; feature 014, FR-074). */
val Project.lengthBeats: Beats
    get() {
        val audio = tracks.asSequence().flatMap { it.clips.asSequence() }.map { clipEndBeats(it) }
        val patterns = tracks.asSequence().flatMap { it.drums?.patternClips.orEmpty().asSequence() }.map { it.endBeats }
        return (audio + patterns).maxOrNull() ?: Beats.Zero
    }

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

/** Audio clips across every track; pattern clips are counted apart ([patternClipCount]). */
val Project.clipCount: Int get() = tracks.sumOf { it.clips.size }

fun Project.findTrack(id: TrackId): Track? = tracks.firstOrNull { it.id == id }

fun Project.findClip(id: ClipId): Clip? = tracks.asSequence().flatMap { it.clips.asSequence() }.firstOrNull { it.id == id }

/** The track holding a clip of either kind. */
fun Project.trackOf(clipId: ClipId): Track? =
    tracks.firstOrNull { track -> track.clips.any { it.id == clipId } || track.drums?.patternClips.orEmpty().any { it.id == clipId } }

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

/** The effect [id] in the rack of [target]; null when the rack or the effect is not in the project. */
fun Project.effect(target: RackTarget, id: EffectId): Effect? = rack(target)?.chain?.firstOrNull { it.id == id }

/** How many effects the rack of [target] holds, whatever their switches: the track menu's and the master strip's count. */
fun Project.effectCount(target: RackTarget): Int = rack(target)?.chain?.size ?: 0

/** How many effects of [target]'s rack change the sound now (`EffectRack.sounding`); 0 while the rack is off. */
fun Project.effectsSounding(target: RackTarget): Int = rack(target)?.sounding ?: 0

/** True while any track's rack or the master's holds an effect that changes the sound. */
val Project.anyEffectSounding: Boolean get() = masterEffects.sounding > 0 || tracks.any { it.effects.sounding > 0 }

// --- Drum tracks and pattern clips (feature 014; data-model §1.10) ----------------------------------------------------

/** True for a drum track: one that holds pattern clips and no audio (spec FR-007). */
val Track.isDrum: Boolean get() = drums != null

/** The drum tracks in the tracks' order: the uppermost first. */
val Project.drumTracks: List<Track> get() = tracks.filter { it.isDrum }

/** True when the project has a drum track: the kits are loaded for it and the overload notice counts it as load. */
val Project.hasDrums: Boolean get() = tracks.any { it.isDrum }

/** The grid of sixteenths the project's signature gives a bar. */
val Project.stepGrid: StepGrid get() = StepGrid.of(timeSignature)

/** Where a drum track's pattern clips lie, in their order. */
val Drums.spans: List<ClipSpan> get() = patternClips.map { ClipSpan(it.id, it.startBeats, it.endBeats) }

/**
 * Where every clip of [track] lies in beats at the current tempo, in start order: its audio clips through the tempo
 * map, its pattern clips by their own lengths. The project is asked because an audio clip's length is the project's
 * to say (its asset and its tempo).
 */
fun Project.spans(track: Track): List<ClipSpan> =
    (track.clips.map { ClipSpan(it.id, it.startBeats, clipEndBeats(it)) } + track.drums?.spans.orEmpty()).sortedBy { it.startBeats.value }

fun Project.findPatternClip(id: ClipId): PatternClip? =
    tracks.asSequence().flatMap { it.drums?.patternClips.orEmpty().asSequence() }.firstOrNull { it.id == id }

/** Pattern clips across every drum track (spec FR-014: at most 256). */
val Project.patternClipCount: Int get() = tracks.sumOf { it.drums?.patternClips?.size ?: 0 }

/**
 * A new drum track's name (spec FR-008): "Drums" while no track has that name, otherwise "Drums N" with N one more than
 * the highest in use, "Drums" itself counting as 1. Tracks of both kinds count: a name is a name.
 */
fun Project.nextDrumTrackName(): String {
    if (tracks.none { it.name == DRUMS }) return DRUMS
    val highest = tracks.mapNotNull { drumsNumbered.matchEntire(it.name)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 1
    return "$DRUMS ${maxOf(highest, 1) + 1}"
}

/** A new pattern clip's name (spec FR-014): "Pattern N", N one more than the highest among all pattern clips of the project. */
fun Project.nextPatternName(): String {
    val names = tracks.asSequence().flatMap { it.drums?.patternClips.orEmpty().asSequence() }.map { it.name }
    val highest = names.mapNotNull { patternNumbered.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 0
    return "Pattern ${highest + 1}"
}

/** True when no span of [spans] crosses `[start, start + length)`; touching does not count. */
internal fun spanIsFree(spans: List<ClipSpan>, start: Double, length: Double): Boolean =
    spans.none { it.startBeats.value < start + length - OVERLAP_EPSILON && start < it.endBeats.value - OVERLAP_EPSILON }

/** The first start at or after [requested] where a clip [length] beats long crosses none of [spans] (spec FR-044). */
internal fun firstFreeStart(spans: List<ClipSpan>, requested: Double, length: Double): Double {
    var candidate = requested
    for (span in spans.sortedBy { it.startBeats.value }) {
        if (span.endBeats.value <= candidate + OVERLAP_EPSILON) continue
        if (span.startBeats.value >= candidate + length - OVERLAP_EPSILON) break
        candidate = span.endBeats.value
    }
    return candidate
}

private const val DRUMS = "Drums"

private val drumsNumbered = Regex("Drums (\\d+)")

private val patternNumbered = Regex("Pattern (\\d+)")

/** Absorbs the last-bit error of beat arithmetic so touching clips never count as overlapping (the editor's margin). */
private const val OVERLAP_EPSILON = 1e-9
