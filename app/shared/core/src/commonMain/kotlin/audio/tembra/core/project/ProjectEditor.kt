package audio.tembra.core.project

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Drums
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.PatternPlacement
import audio.tembra.core.drums.SoundSetting
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.RackTarget
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The pure editor (Constitution V; data-model.md section 1): `apply(project, edit)` returns the next immutable snapshot
 * or a named [EditRejection], never throws for a user action and never touches the engine. The `when` over
 * [ProjectEdit] is exhaustive with no `else` (`kotlin-control-flow`), so a new edit type fails to compile until it is
 * handled here. Rules: names per [ProjectNames]; colours cycle the six tints; clips on a track never overlap in beats
 * at the current tempo; a split stays strictly inside its clip and more than 0.01 s from both edges; a move stops
 * against its neighbours and never before zero; a cross-track move needs a free span; an import lands at the requested
 * start or the first free span after it; tempo and signature changes leave beats alone (a clip that follows the tempo
 * keeps its length in beats, one that does not keeps its own speed); a take replaces what it covers on its track and
 * keeps the parts outside its span (feature 010); a rack holds at most eight effects, an effect's settings stay of its
 * own type and inside their ranges, and an effect of a type this version does not know may only be moved and removed
 * (feature 013). Since feature 014 a track is an audio track or a drum track and a clip an audio clip or a pattern
 * clip: the three clip edits both kinds share (move, split, delete) decide the kind once ([locate]) and follow that
 * kind's rule, audio never lands on a drum track nor a pattern clip on an audio track, a pattern clip is whole bars
 * long from its own start and at least one, a project holds at most 256 of them, and an edit that changes nothing
 * answers with the project it was given, which the session takes as "no step". Since feature 015 a setting may have
 * a curve: the seven edits of a curve are applied by [AutomationEdits], and a curve that the document holds always
 * keeps the rules of `AutomationCurve.holds`.
 */
object ProjectEditor {

    fun apply(project: Project, edit: ProjectEdit): EditResult = when (edit) {
        is AddTrack -> addTrack(project, edit)
        is RenameTrack -> renameTrack(project, edit)
        is SetLabel -> updateTrack(project, edit.id) { it.copy(label = edit.label) }
        is SetGain -> handedOver(updateTrack(project, edit.id) { it.copy(gainDb = edit.gainDb) }, AutomationTarget.TrackVolume(edit.id))
        is SetPan -> handedOver(setPan(project, edit), AutomationTarget.TrackPan(edit.id))
        is SetMuted -> updateTrack(project, edit.id) { it.copy(muted = edit.muted) }
        is SetSoloed -> updateTrack(project, edit.id) { it.copy(soloed = edit.soloed) }
        is MoveTrack -> moveTrack(project, edit)
        is DeleteTrack -> deleteTrack(project, edit)
        is ImportToTrack -> importToTrack(project, edit)
        is ImportAsNewTracks -> importAsNewTracks(project, edit)
        is SplitClip -> splitClip(project, edit)
        is SetFollowsTempo -> setFollowsTempo(project, edit)
        is MoveClip -> moveClip(project, edit)
        is DeleteClip -> deleteClip(project, edit)
        is SetTempo -> EditResult.Applied(project.copy(tempo = edit.tempo))
        is SetTimeSignature -> EditResult.Applied(project.copy(timeSignature = edit.timeSignature))
        is SetMasterVolume -> handedOver(EditResult.Applied(project.copy(masterVolume = edit.volume)), AutomationTarget.MasterVolume)
        is RenameProject -> renameProject(project, edit)
        is SetDescription -> setDescription(project, edit)
        is SetKey -> EditResult.Applied(project.copy(key = edit.key))
        is RecordTake -> recordTake(project, edit)
        is SetCountIn -> EditResult.Applied(project.copy(countIn = edit.countIn))
        is AddEffect -> addEffect(project, edit)
        is RemoveEffect -> updateEffect(project, edit.target, edit.id) { rack, index -> rack.copy(chain = rack.chain.removingAt(index)) }
        is MoveEffect -> moveEffect(project, edit)
        is SetEffectOn -> setEffectOn(project, edit)
        is SetRackOn -> updateRack(project, edit.target) { it.copy(on = edit.on) }
        is SetEffectSettings -> handedOver(setEffectSettings(project, edit.target, edit.id, edit.settings), edit.target, edit.id, edit.moved)
        is AdjustEffect -> handedOver(setEffectSettings(project, edit.target, edit.id, edit.settings), edit.target, edit.id, edit.moved)
        is AddDrumTrack -> addDrumTrack(project, edit)
        is AddPatternClip -> addPatternClip(project, edit)
        is DuplicatePatternClip -> duplicatePatternClip(project, edit)
        is SetPatternClipLength -> setPatternClipLength(project, edit)
        is SetHit -> setHit(project, edit.clipId, StepAddress(edit.sound, edit.bar, edit.step), edit.level)
        is PaintHit -> setHit(project, edit.clipId, StepAddress(edit.sound, edit.bar, edit.step), edit.level)
        is SetPattern -> setPattern(project, edit)
        is SetPatternLength -> setPatternLength(project, edit)
        is SetKit -> updateDrums(project, edit.track) { it.copy(kit = edit.kit) }
        is SetSwing -> setSwing(project, edit)
        is SetSoundGain -> setSoundGain(project, edit)
        is SetSoundMuted -> updateSound(project, edit.track, edit.sound) { it.copy(muted = edit.muted) }
        is SetSoundSoloed -> updateSound(project, edit.track, edit.sound) { it.copy(soloed = edit.soloed) }
        is AddAutomationPoint -> AutomationEdits.addPoint(project, edit)
        is MoveAutomationPoints -> AutomationEdits.movePoints(project, edit)
        is RemoveAutomationPoints -> AutomationEdits.removePoints(project, edit)
        is SetAutomationBend -> AutomationEdits.setBend(project, edit)
        is SetAutomationOn -> AutomationEdits.setOn(project, edit)
        is ClearAutomation -> AutomationEdits.clear(project, edit)
        is RecordAutomation -> AutomationEdits.record(project, edit)
    }

    // --- A setting by hand (feature 015) -----------------------------------------------------------------------------

    /**
     * [result] with the curve of [target] switched off when it is on (spec FR-041): the setting was changed by hand,
     * and its value and its switch change in one result, so one undo restores both. A rejected edit stays rejected.
     */
    private fun handedOver(result: EditResult, target: AutomationTarget): EditResult = when (result) {
        is EditResult.Applied -> EditResult.Applied(AutomationEdits.handedOver(result.project, listOf(target)))
        is EditResult.Rejected -> result
    }

    /** As above for the knobs [moved] names on the effect [id] of [rack]; a key the effect does not have names nothing. */
    private fun handedOver(result: EditResult, rack: RackTarget, id: EffectId, moved: Set<SettingKey>): EditResult = when (result) {
        is EditResult.Applied if moved.isEmpty() -> result
        is EditResult.Applied -> EditResult.Applied(AutomationEdits.handedOver(result.project, moved.map { AutomationTarget.EffectKnob(rack, id, it) }))
        is EditResult.Rejected -> result
    }

    // --- Tracks ------------------------------------------------------------------------------------------------------

    private fun addTrack(project: Project, edit: AddTrack): EditResult {
        if (project.tracks.size >= ProjectLimits.MAX_TRACKS) return EditResult.Rejected(EditRejection.TrackLimitReached)
        val track = Track.new(edit.id, Track.nextName(project.tracks.map { it.name }), nextColor(project.tracks))
        return EditResult.Applied(project.copy(tracks = project.tracks.adding(track)))
    }

    private fun renameTrack(project: Project, edit: RenameTrack): EditResult {
        project.findTrack(edit.id) ?: return EditResult.Rejected(EditRejection.UnknownTrack(edit.id))
        if (edit.name.trim().length > ProjectNames.MAX_TRACK_NAME) return EditResult.Rejected(EditRejection.TrackNameTooLong)
        val otherNames = project.tracks.filter { it.id != edit.id }.map { it.name }
        val name = ProjectNames.trackNameOrDefault(edit.name, otherNames)
        return updateTrack(project, edit.id) { it.copy(name = name) }
    }

    /** The pan (feature 012, spec FR-006): the track must exist and the value lie within −100..100. */
    private fun setPan(project: Project, edit: SetPan): EditResult {
        if (!edit.pan.inRange) return EditResult.Rejected(EditRejection.PanOutOfRange)
        return updateTrack(project, edit.id) { it.copy(pan = edit.pan) }
    }

    private fun moveTrack(project: Project, edit: MoveTrack): EditResult {
        val index = project.tracks.indexOfFirst { it.id == edit.id }
        if (index < 0) return EditResult.Rejected(EditRejection.UnknownTrack(edit.id))
        val target = when (edit.direction) {
            MoveDirection.Up -> index - 1
            MoveDirection.Down -> index + 1
        }
        if (target !in project.tracks.indices) return EditResult.Rejected(EditRejection.TrackAtEnd)
        val tracks = project.tracks.toMutableList()
        tracks[index] = project.tracks[target]
        tracks[target] = project.tracks[index]
        return EditResult.Applied(project.copy(tracks = tracks.toPersistentList()))
    }

    private fun deleteTrack(project: Project, edit: DeleteTrack): EditResult {
        val track = project.findTrack(edit.id) ?: return EditResult.Rejected(EditRejection.UnknownTrack(edit.id))
        val remaining = project.copy(tracks = project.tracks.removing(track))
        return EditResult.Applied(remaining.withoutUnusedAssets())
    }

    private inline fun updateTrack(project: Project, id: TrackId, transform: (Track) -> Track): EditResult {
        val index = project.tracks.indexOfFirst { it.id == id }
        if (index < 0) return EditResult.Rejected(EditRejection.UnknownTrack(id))
        return EditResult.Applied(project.copy(tracks = project.tracks.replacingAt(index, transform(project.tracks[index]))))
    }

    /** The tint after the last track's, or the first for an empty project: creation order, cycling (spec FR-022). */
    private fun nextColor(tracks: List<Track>): Int = tracks.lastOrNull()?.let { (it.colorIndex + 1) % Track.PALETTE_SIZE } ?: 0

    // --- Import ------------------------------------------------------------------------------------------------------

    private fun importToTrack(project: Project, edit: ImportToTrack): EditResult {
        val track = project.findTrack(edit.trackId) ?: return EditResult.Rejected(EditRejection.UnknownTrack(edit.trackId))
        if (track.isDrum) return EditResult.Rejected(EditRejection.ClipKindMismatch)
        val withAssets = project.copy(assets = project.assets.puttingAll(edit.assets))
        checkImport(withAssets, edit.clips)?.let { return EditResult.Rejected(it) }
        var clips = track.clips
        for (clip in edit.clips) {
            val length = withAssets.clipLengthBeats(clip).value
            val spans = clips.map { ClipSpan(it.id, it.startBeats, withAssets.clipEndBeats(it)) }
            val start = firstFreeStart(spans, clip.startBeats.value.coerceAtLeast(0.0), length)
            clips = clips.insertSorted(clip.copy(startBeats = Beats(start)))
        }
        return updateTrack(withAssets, track.id) { it.copy(clips = clips) }
    }

    private fun importAsNewTracks(project: Project, edit: ImportAsNewTracks): EditResult {
        if (project.tracks.size + edit.tracks.size > ProjectLimits.MAX_TRACKS) return EditResult.Rejected(EditRejection.TrackLimitReached)
        val withAssets = project.copy(assets = project.assets.puttingAll(edit.assets))
        checkImport(withAssets, edit.tracks.map { it.clip })?.let { return EditResult.Rejected(it) }
        var tracks = withAssets.tracks
        var color = nextColor(tracks)
        for (item in edit.tracks) {
            val name = importedTrackName(item.name, tracks.map { it.name })
            val clip = item.clip.copy(startBeats = item.clip.startBeats.coerceAtLeastZero())
            tracks = tracks.adding(Track(id = item.trackId, name = name, colorIndex = color, clips = persistentListOf(clip)))
            color = (color + 1) % Track.PALETTE_SIZE
        }
        return EditResult.Applied(withAssets.copy(tracks = tracks))
    }

    /** Every clip's asset must be known and the clip bound respected. */
    private fun checkImport(project: Project, clips: List<Clip>): EditRejection? {
        for (clip in clips) if (clip.assetId !in project.assets) return EditRejection.UnknownAsset(clip.assetId)
        if (project.clipCount + clips.size > ProjectLimits.MAX_CLIPS) return EditRejection.ClipLimitReached
        return null
    }

    /** The file name trimmed and cut to the track-name limit; a blank name becomes "Track N" (spec FR-044, FR-020). */
    private fun importedTrackName(fileName: String, existingNames: List<String>): String =
        ProjectNames.trackNameOrDefault(fileName.trim().take(ProjectNames.MAX_TRACK_NAME), existingNames)

    // --- Clips -------------------------------------------------------------------------------------------------------

    /** A clip found once with its track, so an edit of either kind never asks for the kind again. */
    private sealed interface Located {
        val track: Track

        data class Audio(override val track: Track, val clip: Clip) : Located

        data class Patterned(override val track: Track, val drums: Drums, val clip: PatternClip) : Located
    }

    /** The clip [id] and its track: an audio clip first, then a pattern clip; null when the project holds neither. */
    private fun locate(project: Project, id: ClipId): Located? {
        for (track in project.tracks) {
            track.clips.firstOrNull { it.id == id }?.let { return Located.Audio(track, it) }
            val drums = track.drums ?: continue
            drums.patternClips.firstOrNull { it.id == id }?.let { return Located.Patterned(track, drums, it) }
        }
        return null
    }

    private fun splitClip(project: Project, edit: SplitClip): EditResult = when (val located = locate(project, edit.clipId)) {
        null -> EditResult.Rejected(EditRejection.UnknownClip(edit.clipId))
        is Located.Audio -> splitAudioClip(project, located.track, located.clip, edit)
        is Located.Patterned -> splitPatternClip(project, located, edit)
    }

    private fun splitAudioClip(project: Project, track: Track, clip: Clip, edit: SplitClip): EditResult {
        val asset = project.assets[clip.assetId] ?: return EditResult.Rejected(EditRejection.UnknownAsset(clip.assetId))
        // Positions inside the clip's audio use its own tempo map; the 0.01 s edge is timeline seconds.
        val map = project.clipTempoMap(clip)
        val start = clip.startBeats.value
        val end = project.clipEndBeats(clip).value
        val at = edit.atBeats.value
        if (at <= start || at >= end) return EditResult.Rejected(EditRejection.SplitOutsideClip)
        val fromStart = project.tempoMap.beatsToSeconds(Beats(at - start))
        val toEnd = project.tempoMap.beatsToSeconds(Beats(end - at))
        if (fromStart <= ProjectLimits.MIN_SPLIT_EDGE_SECONDS || toEnd <= ProjectLimits.MIN_SPLIT_EDGE_SECONDS) {
            return EditResult.Rejected(EditRejection.SplitTooCloseToEdge)
        }
        val splitFrames = map.beatsToFrames(Beats(at - start), asset.sampleRate)
        if (splitFrames <= 0 || splitFrames >= clip.lengthFrames) return EditResult.Rejected(EditRejection.SplitTooCloseToEdge)
        val left = clip.copy(id = edit.leftId, lengthFrames = splitFrames)
        val right = clip.copy(
            id = edit.rightId,
            startBeats = clip.startBeats + map.framesToBeats(splitFrames, asset.sampleRate),
            offsetFrames = clip.offsetFrames + splitFrames,
            lengthFrames = clip.lengthFrames - splitFrames,
        )
        val clips = track.clips.removing(clip).insertSorted(left).insertSorted(right)
        return updateTrack(project, track.id) { it.copy(clips = clips) }
    }

    /**
     * The scissors on a pattern clip (feature 014, spec FR-022): cut at the clip's own bar line (whole bars from its
     * start) nearest the position, strictly inside the clip. Both halves keep the name and hold an equal pattern, and
     * the right half begins at the pattern's bar that sounded there, so together they play as the original.
     */
    private fun splitPatternClip(project: Project, located: Located.Patterned, edit: SplitClip): EditResult {
        val clip = located.clip
        val bar = project.stepGrid.barBeats
        val at = edit.atBeats.value
        if (at <= clip.startBeats.value || at >= clip.endBeats.value) return EditResult.Rejected(EditRejection.SplitOutsideClip)
        val linesInside = ceil(clip.lengthBeats.value / bar - EPSILON).toInt() - 1
        if (linesInside < 1) return EditResult.Rejected(EditRejection.NoBarLineInside)
        if (project.patternClipCount >= ProjectLimits.MAX_PATTERN_CLIPS) return EditResult.Rejected(EditRejection.PatternClipLimitReached)
        val leftBars = ((at - clip.startBeats.value) / bar).roundToInt().coerceIn(1, linesInside)
        val left = clip.copy(id = edit.leftId, lengthBeats = Beats(leftBars * bar))
        val right = clip.copy(
            id = edit.rightId,
            startBeats = Beats(clip.startBeats.value + leftBars * bar),
            lengthBeats = Beats(clip.lengthBeats.value - leftBars * bar),
            offsetBars = (clip.offsetBars + leftBars).mod(max(clip.pattern.bars, 1)),
        )
        val clips = located.drums.patternClips.removing(clip).insertSorted(left).insertSorted(right)
        return updateTrack(project, located.track.id) { it.copy(drums = located.drums.copy(patternClips = clips)) }
    }

    /** The "Follow tempo" switch: replaces the flag and nothing else (contracts/clip-tempo.md). A pattern clip has none (feature 014, spec FR-014). */
    private fun setFollowsTempo(project: Project, edit: SetFollowsTempo): EditResult {
        val located = locate(project, edit.clipId) as? Located.Audio ?: return EditResult.Rejected(EditRejection.UnknownClip(edit.clipId))
        val clips = located.track.clips.map { if (it.id == edit.clipId) it.copy(followsTempo = edit.follows) else it }.toPersistentList()
        return updateTrack(project, located.track.id) { it.copy(clips = clips) }
    }

    /**
     * A move of either kind (spec FR-033; feature 014, FR-021): along its own track the start is held at or after zero
     * and stopped against the neighbours; onto another track of the clip's own kind the span must be free.
     */
    private fun moveClip(project: Project, edit: MoveClip): EditResult {
        val located = locate(project, edit.clipId) ?: return EditResult.Rejected(EditRejection.UnknownClip(edit.clipId))
        val target = project.findTrack(edit.toTrack) ?: return EditResult.Rejected(EditRejection.UnknownTrack(edit.toTrack))
        val requested = edit.startBeats.value.coerceAtLeast(0.0)
        return when (located) {
            is Located.Audio -> moveAudioClip(project, located.track, located.clip, target, requested)
            is Located.Patterned -> movePatternClip(project, located, target, requested)
        }
    }

    private fun moveAudioClip(project: Project, source: Track, clip: Clip, target: Track, requested: Double): EditResult {
        if (target.isDrum) return EditResult.Rejected(EditRejection.ClipKindMismatch)
        val length = project.clipLengthBeats(clip).value
        if (source.id == target.id) {
            val others = source.clips.removing(clip)
            val start = startAlongTrack(project.spans(source.copy(clips = others)), clip.startBeats.value, length, requested)
            return updateTrack(project, source.id) { it.copy(clips = others.insertSorted(clip.copy(startBeats = Beats(start)))) }
        }
        if (!spanIsFree(project.spans(target), requested, length)) return EditResult.Rejected(EditRejection.SpanOccupied)
        val moved = clip.copy(startBeats = Beats(requested))
        val tracks = project.tracks.map { track ->
            when (track.id) {
                source.id -> track.copy(clips = track.clips.removing(clip))
                target.id -> track.copy(clips = track.clips.insertSorted(moved))
                else -> track
            }
        }
        return EditResult.Applied(project.copy(tracks = tracks.toPersistentList()))
    }

    /** A pattern clip lands only on a drum track; its pattern, length and offset do not change (feature 014, spec FR-021). */
    private fun movePatternClip(project: Project, located: Located.Patterned, target: Track, requested: Double): EditResult {
        val targetDrums = target.drums ?: return EditResult.Rejected(EditRejection.ClipKindMismatch)
        val clip = located.clip
        val length = clip.lengthBeats.value
        if (located.track.id == target.id) {
            val others = located.drums.patternClips.removing(clip)
            val start = startAlongTrack(located.drums.copy(patternClips = others).spans, clip.startBeats.value, length, requested)
            val clips = others.insertSorted(clip.copy(startBeats = Beats(start)))
            return updateTrack(project, target.id) { it.copy(drums = located.drums.copy(patternClips = clips)) }
        }
        if (!spanIsFree(targetDrums.spans, requested, length)) return EditResult.Rejected(EditRejection.SpanOccupied)
        val moved = clip.copy(startBeats = Beats(requested))
        val tracks = project.tracks.map { track ->
            when (track.id) {
                located.track.id -> track.copy(drums = located.drums.copy(patternClips = located.drums.patternClips.removing(clip)))
                target.id -> track.copy(drums = targetDrums.copy(patternClips = targetDrums.patternClips.insertSorted(moved)))
                else -> track
            }
        }
        return EditResult.Applied(project.copy(tracks = tracks.toPersistentList()))
    }

    /** Where a move along its own track comes to rest: at or after zero, between the end of the clip before and the start of the clip after. */
    private fun startAlongTrack(others: List<ClipSpan>, currentStart: Double, length: Double, requested: Double): Double {
        val currentEnd = currentStart + length
        val previousEnd = others.map { it.endBeats.value }.filter { it <= currentStart + EPSILON }.maxOrNull() ?: 0.0
        val nextStart = others.map { it.startBeats.value }.filter { it >= currentEnd - EPSILON }.minOrNull()
        val upper = nextStart?.let { it - length } ?: Double.MAX_VALUE
        return requested.coerceIn(previousEnd, max(previousEnd, upper))
    }

    private fun deleteClip(project: Project, edit: DeleteClip): EditResult = when (val located = locate(project, edit.clipId)) {
        null -> EditResult.Rejected(EditRejection.UnknownClip(edit.clipId))
        is Located.Audio -> when (val result = updateTrack(project, located.track.id) { it.copy(clips = it.clips.removing(located.clip)) }) {
            is EditResult.Applied -> EditResult.Applied(result.project.withoutUnusedAssets())
            is EditResult.Rejected -> result
        }
        // A pattern clip goes with its pattern (feature 014, spec FR-024); no audio copy is involved.
        is Located.Patterned -> updateTrack(project, located.track.id) {
            it.copy(drums = located.drums.copy(patternClips = located.drums.patternClips.removing(located.clip)))
        }
    }

    private fun PersistentList<Clip>.insertSorted(clip: Clip): PersistentList<Clip> =
        (this + clip).sortedBy { it.startBeats.value }.toPersistentList()

    private fun PersistentList<PatternClip>.insertSorted(clip: PatternClip): PersistentList<PatternClip> =
        (this + clip).sortedBy { it.startBeats.value }.toPersistentList()

    /** Drops asset entries no clip references (data-model.md section 1); their files go when the history lets them. */
    private fun Project.withoutUnusedAssets(): Project {
        val unused = unusedAssets
        if (unused.isEmpty()) return this
        return copy(assets = assets.filterKeys { it !in unused }.toPersistentMap())
    }

    // --- Recording ---------------------------------------------------------------------------------------------------

    /**
     * A take and its replacement as one edit (feature 010, spec FR-011 to FR-013): the asset merged, every clip on the
     * track overlapping `[start, start + length)` reduced to its parts outside the span by [splitClip]'s frame
     * arithmetic (a straddling clip keeps its outside part or parts, an inside clip goes), the take's clip inserted,
     * orphaned assets dropped. A clip straddling both ends keeps its id on its left part; the right part gets
     * `<take clip id>-after-<clip id>`, fixed by the edit so it replays and never collides with an earlier take's.
     */
    private fun recordTake(project: Project, edit: RecordTake): EditResult {
        val track = project.findTrack(edit.trackId) ?: return EditResult.Rejected(EditRejection.UnknownTrack(edit.trackId))
        if (track.isDrum) return EditResult.Rejected(EditRejection.ClipKindMismatch)
        if (edit.clip.lengthFrames.toDouble() / edit.asset.sampleRate < MIN_TAKE_SECONDS) return EditResult.Rejected(EditRejection.TakeTooShort)
        val withAsset = project.copy(assets = project.assets.putting(edit.assetId, edit.asset))
        // The take is new: it has the project's tempo and follows it.
        val take = edit.clip.toClip(edit.clipId, edit.startBeats, withAsset.tempo)
        val spanStart = take.startBeats
        val spanEnd = spanStart + withAsset.clipLengthBeats(take)
        var clips = track.clips
        for (clip in withAsset.clipsOverlapping(track.id, spanStart, spanEnd)) {
            clips = clips.removing(clip)
            val asset = withAsset.assets.getValue(clip.assetId)
            val map = withAsset.clipTempoMap(clip)
            val before = partBefore(map, clip, asset, spanStart)
            val after = partAfter(map, clip, asset, spanEnd)
            if (before != null) clips = clips.insertSorted(before)
            if (after != null) clips = clips.insertSorted(if (before == null) after else after.copy(id = ClipId("${edit.clipId.value}-after-${clip.id.value}")))
        }
        clips = clips.insertSorted(take)
        if (withAsset.clipCount - track.clips.size + clips.size > ProjectLimits.MAX_CLIPS) return EditResult.Rejected(EditRejection.ClipLimitReached)
        return when (val result = updateTrack(withAsset, track.id) { it.copy(clips = clips) }) {
            is EditResult.Applied -> EditResult.Applied(result.project.withoutUnusedAssets())
            is EditResult.Rejected -> result
        }
    }

    /**
     * The part of [clip] before [spanStart], its id kept, or null when there is none. Frames are rounded as a split
     * is; a rounding that would carry the part past the span start is pulled back one frame so the track never
     * overlaps at the current tempo.
     */
    private fun partBefore(map: TempoMap, clip: Clip, asset: AudioAsset, spanStart: Beats): Clip? {
        if (clip.startBeats.value >= spanStart.value - EPSILON) return null
        var frames = map.beatsToFrames(spanStart - clip.startBeats, asset.sampleRate)
        if ((clip.startBeats + map.framesToBeats(frames, asset.sampleRate)).value > spanStart.value + EPSILON) frames -= 1
        if (frames <= 0) return null
        return clip.copy(lengthFrames = frames)
    }

    /**
     * The part of [clip] after [spanEnd], its id kept for the caller to replace, or null when there is none. The
     * offset advances by the frames up to the span end and the start follows them, so the audio stays where it was;
     * a rounding that would leave the part inside the span is pushed on one frame.
     */
    private fun partAfter(map: TempoMap, clip: Clip, asset: AudioAsset, spanEnd: Beats): Clip? {
        val clipEnd = clip.startBeats + map.framesToBeats(clip.lengthFrames, asset.sampleRate)
        if (clipEnd.value <= spanEnd.value + EPSILON) return null
        var frames = map.beatsToFrames(spanEnd - clip.startBeats, asset.sampleRate)
        if ((clip.startBeats + map.framesToBeats(frames, asset.sampleRate)).value < spanEnd.value - EPSILON) frames += 1
        if (frames >= clip.lengthFrames) return null
        return clip.copy(
            startBeats = clip.startBeats + map.framesToBeats(frames, asset.sampleRate),
            offsetFrames = clip.offsetFrames + frames,
            lengthFrames = clip.lengthFrames - frames,
        )
    }

    // --- Racks (feature 013) -----------------------------------------------------------------------------------------

    /** "Add effect" (spec FR-011): an effect of the type at its defaults, switched on, at the end of a rack that holds fewer than eight. */
    private fun addEffect(project: Project, edit: AddEffect): EditResult {
        return updateRack(project, edit.target) { rack ->
            if (rack.chain.size >= EffectRack.MAX) return EditResult.Rejected(EditRejection.RackFull)
            rack.copy(chain = rack.chain.adding(Effect(id = edit.id, settings = EffectSettings.defaultOf(edit.type))))
        }
    }

    /** Swaps the effect with its neighbour, as [moveTrack] does a track (spec FR-012). */
    private fun moveEffect(project: Project, edit: MoveEffect): EditResult {
        return updateEffect(project, edit.target, edit.id) { rack, index ->
            val neighbour = when (edit.direction) {
                MoveDirection.Up -> index - 1
                MoveDirection.Down -> index + 1
            }
            if (neighbour !in rack.chain.indices) return EditResult.Rejected(EditRejection.EffectAtEnd)
            rack.copy(chain = rack.chain.replacingAt(index, rack.chain[neighbour]).replacingAt(neighbour, rack.chain[index]))
        }
    }

    /** The effect's own switch (spec FR-013); an effect of a type this version does not know has none (spec FR-038). */
    private fun setEffectOn(project: Project, edit: SetEffectOn): EditResult {
        return updateEffect(project, edit.target, edit.id) { rack, index ->
            val effect = rack.chain[index]
            if (effect.type == null) return EditResult.Rejected(EditRejection.EffectTypeMismatch)
            rack.copy(chain = rack.chain.replacingAt(index, effect.copy(on = edit.on)))
        }
    }

    /**
     * Both settings edits (spec FR-014): the settings must be of the effect's own type, which this version knows, and
     * every value inside its range; the effect's switch stays as it is (spec FR-062).
     */
    private fun setEffectSettings(project: Project, target: RackTarget, id: EffectId, settings: EffectSettings): EditResult {
        return updateEffect(project, target, id) { rack, index ->
            val effect = rack.chain[index]
            if (effect.type == null || settings.type != effect.type) return EditResult.Rejected(EditRejection.EffectTypeMismatch)
            if (!settings.inRange) return EditResult.Rejected(EditRejection.EffectSettingOutOfRange)
            rack.copy(chain = rack.chain.replacingAt(index, effect.copy(settings = settings)))
        }
    }

    /** The rack of [target] replaced by [transform]'s; a track the project does not hold is rejected. */
    private inline fun updateRack(project: Project, target: RackTarget, transform: (EffectRack) -> EffectRack): EditResult = when (target) {
        is RackTarget.Track -> updateTrack(project, target.id) { it.copy(effects = transform(it.effects)) }
        RackTarget.Master -> EditResult.Applied(project.copy(masterEffects = transform(project.masterEffects)))
    }

    /** As [updateRack], for an edit of the effect [id], whose place in the rack [transform] is given; an effect the rack does not hold is rejected. */
    private inline fun updateEffect(project: Project, target: RackTarget, id: EffectId, transform: (EffectRack, Int) -> EffectRack): EditResult =
        updateRack(project, target) { rack ->
            val index = rack.chain.indexOfFirst { it.id == id }
            if (index < 0) return EditResult.Rejected(EditRejection.UnknownEffect(id))
            transform(rack, index)
        }

    // --- Drum tracks and patterns (feature 014) ----------------------------------------------------------------------

    /**
     * "Drum track" (spec FR-008): appended as "Drums" or "Drums N" with the Drums label, the next colour and every
     * default, holding one pattern clip placed by [PatternPlacement] with an empty one-bar pattern.
     */
    private fun addDrumTrack(project: Project, edit: AddDrumTrack): EditResult {
        if (project.tracks.size >= ProjectLimits.MAX_TRACKS) return EditResult.Rejected(EditRejection.TrackLimitReached)
        if (project.patternClipCount >= ProjectLimits.MAX_PATTERN_CLIPS) return EditResult.Rejected(EditRejection.PatternClipLimitReached)
        val empty = Track(id = edit.trackId, name = project.nextDrumTrackName(), label = InstrumentLabel.Drums, colorIndex = nextColor(project.tracks), drums = Drums())
        val track = empty.copy(drums = Drums(patternClips = persistentListOf(newPatternClip(project, empty, edit.clipId, edit.atBeats))))
        return EditResult.Applied(project.copy(tracks = project.tracks.adding(track)))
    }

    /** "Add pattern" (spec FR-024): refused only at the limit, because the placement always finds a free bar. */
    private fun addPatternClip(project: Project, edit: AddPatternClip): EditResult {
        val track = project.findTrack(edit.track) ?: return EditResult.Rejected(EditRejection.UnknownTrack(edit.track))
        val drums = track.drums ?: return EditResult.Rejected(EditRejection.NotADrumTrack)
        if (project.patternClipCount >= ProjectLimits.MAX_PATTERN_CLIPS) return EditResult.Rejected(EditRejection.PatternClipLimitReached)
        val clips = drums.patternClips.insertSorted(newPatternClip(project, track, edit.clipId, edit.atBeats))
        return updateTrack(project, track.id) { it.copy(drums = drums.copy(patternClips = clips)) }
    }

    /** A clip for [track] from [atBeats] by spec FR-015, named "Pattern N", with an empty one-bar pattern. */
    private fun newPatternClip(project: Project, track: Track, id: ClipId, atBeats: Beats): PatternClip {
        val placement = PatternPlacement.forNew(track, atBeats, project.lengthBeats, project.stepGrid)
        return PatternClip(id = id, startBeats = placement.startBeats, lengthBeats = placement.lengthBeats, name = project.nextPatternName(), pattern = Pattern.empty())
    }

    /** "Duplicate" (spec FR-023): directly after the clip, shortened to the room before the next one, never under one bar. */
    private fun duplicatePatternClip(project: Project, edit: DuplicatePatternClip): EditResult {
        val located = locate(project, edit.clipId) as? Located.Patterned ?: return EditResult.Rejected(EditRejection.UnknownClip(edit.clipId))
        if (project.patternClipCount >= ProjectLimits.MAX_PATTERN_CLIPS) return EditResult.Rejected(EditRejection.PatternClipLimitReached)
        val clip = located.clip
        val start = clip.endBeats.value
        val next = located.drums.patternClips.map { it.startBeats.value }.filter { it > clip.startBeats.value + EPSILON }.minOrNull()
        val length = if (next == null) clip.lengthBeats.value else min(clip.lengthBeats.value, next - start)
        if (length < project.stepGrid.barBeats - EPSILON) return EditResult.Rejected(EditRejection.PatternClipTooShort)
        // The pattern is immutable, so the copy's "own" pattern can be this very one: an edit of either makes a new one.
        val copy = clip.copy(id = edit.newId, startBeats = Beats(start), lengthBeats = Beats(length))
        val clips = located.drums.patternClips.insertSorted(copy)
        return updateTrack(project, located.track.id) { it.copy(drums = located.drums.copy(patternClips = clips)) }
    }

    /** A clip's length (spec FR-020): whole bars from its own start, at least one, and not into the next clip. */
    private fun setPatternClipLength(project: Project, edit: SetPatternClipLength): EditResult {
        val located = locate(project, edit.clipId) as? Located.Patterned ?: return EditResult.Rejected(EditRejection.UnknownClip(edit.clipId))
        val clip = located.clip
        val bar = project.stepGrid.barBeats
        val length = edit.lengthBeats.value
        if (length.isNaN() || length < bar - EPSILON) return EditResult.Rejected(EditRejection.PatternClipTooShort)
        val bars = (length / bar).roundToInt()
        if (abs(length - bars * bar) > EPSILON) return EditResult.Rejected(EditRejection.PatternClipOffBarLine)
        val others = located.drums.copy(patternClips = located.drums.patternClips.removing(clip)).spans
        if (!spanIsFree(others, clip.startBeats.value, bars * bar)) return EditResult.Rejected(EditRejection.SpanOccupied)
        if (abs(clip.lengthBeats.value - bars * bar) < EPSILON) return EditResult.Applied(project)
        return replacePatternClip(project, located, clip.copy(lengthBeats = Beats(bars * bar)))
    }

    /** One step (spec FR-037 to FR-039): a level sets or replaces the hit, null removes it. A step the signature hides is still a step. */
    private fun setHit(project: Project, clipId: ClipId, address: StepAddress, level: HitLevel?): EditResult {
        val located = locate(project, clipId) as? Located.Patterned ?: return EditResult.Rejected(EditRejection.UnknownClip(clipId))
        val pattern = located.clip.pattern
        if (!pattern.holds(address)) return EditResult.Rejected(EditRejection.StepOutOfRange)
        val next = if (level == null) pattern.without(address) else pattern.with(address, level)
        if (next === pattern) return EditResult.Applied(project)
        return replacePatternClip(project, located, located.clip.copy(pattern = next))
    }

    /** A fill, a clear, "Clear pattern", a beat: the hits and the bars replaced, the offset reduced to the new bar count. */
    private fun setPattern(project: Project, edit: SetPattern): EditResult {
        val located = locate(project, edit.clipId) as? Located.Patterned ?: return EditResult.Rejected(EditRejection.UnknownClip(edit.clipId))
        if (!edit.pattern.barsValid) return EditResult.Rejected(EditRejection.PatternLengthInvalid)
        if (edit.pattern.hits.keys.any { !edit.pattern.holds(it) }) return EditResult.Rejected(EditRejection.StepOutOfRange)
        if (edit.pattern == located.clip.pattern) return EditResult.Applied(project)
        return replacePatternClip(project, located, located.clip.copy(pattern = edit.pattern, offsetBars = located.clip.offsetBars.mod(edit.pattern.bars)))
    }

    /** "Pattern length" (spec FR-027): the clip's length on the timeline does not change. */
    private fun setPatternLength(project: Project, edit: SetPatternLength): EditResult {
        val located = locate(project, edit.clipId) as? Located.Patterned ?: return EditResult.Rejected(EditRejection.UnknownClip(edit.clipId))
        if (!Pattern.isValidLength(edit.bars) || !located.clip.pattern.barsValid) return EditResult.Rejected(EditRejection.PatternLengthInvalid)
        val next = located.clip.pattern.withBars(edit.bars)
        if (next === located.clip.pattern) return EditResult.Applied(project)
        return replacePatternClip(project, located, located.clip.copy(pattern = next, offsetBars = located.clip.offsetBars.mod(edit.bars)))
    }

    /** [clip] in the place of the located one, whose start it keeps, so the list stays in time order. */
    private fun replacePatternClip(project: Project, located: Located.Patterned, clip: PatternClip): EditResult {
        val index = located.drums.patternClips.indexOf(located.clip)
        val clips = located.drums.patternClips.replacingAt(index, clip)
        return updateTrack(project, located.track.id) { it.copy(drums = located.drums.copy(patternClips = clips)) }
    }

    private fun setSwing(project: Project, edit: SetSwing): EditResult {
        if (!edit.swing.inRange) return EditResult.Rejected(EditRejection.SwingOutOfRange)
        return updateDrums(project, edit.track) { it.copy(swing = edit.swing) }
    }

    private fun setSoundGain(project: Project, edit: SetSoundGain): EditResult {
        if (!SoundSetting.isValidGain(edit.gainDb)) return EditResult.Rejected(EditRejection.SoundGainOutOfRange)
        return updateSound(project, edit.track, edit.sound) { it.copy(gainDb = edit.gainDb) }
    }

    /** The drums of the track [id] replaced by [transform]'s; settings that are what they were leave the project as it was given. */
    private inline fun updateDrums(project: Project, id: TrackId, transform: (Drums) -> Drums): EditResult {
        val track = project.findTrack(id) ?: return EditResult.Rejected(EditRejection.UnknownTrack(id))
        val drums = track.drums ?: return EditResult.Rejected(EditRejection.NotADrumTrack)
        val next = transform(drums)
        if (next == drums) return EditResult.Applied(project)
        return updateTrack(project, id) { it.copy(drums = next) }
    }

    private inline fun updateSound(project: Project, id: TrackId, sound: DrumSound, transform: (SoundSetting) -> SoundSetting): EditResult =
        updateDrums(project, id) { it.copy(sounds = it.sounds.with(sound, transform(it.sounds[sound]))) }

    // --- Project settings --------------------------------------------------------------------------------------------

    private fun renameProject(project: Project, edit: RenameProject): EditResult {
        if (!ProjectNames.isValidProjectName(edit.name)) return EditResult.Rejected(EditRejection.ProjectNameOutOfRange)
        return EditResult.Applied(project.copy(name = edit.name.trim()))
    }

    private fun setDescription(project: Project, edit: SetDescription): EditResult {
        if (!ProjectNames.isValidDescription(edit.description)) return EditResult.Rejected(EditRejection.DescriptionTooLong)
        return EditResult.Applied(project.copy(description = edit.description.trim()))
    }

    /** Absorbs the last-bit error of beat arithmetic so touching clips never count as overlapping. */
    private const val EPSILON = 1e-9

    /** A take shorter than this is discarded rather than placed (feature 010, spec FR-011). */
    private const val MIN_TAKE_SECONDS = 0.01
}
