package audio.tembra.ui.session

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.SoundSettings
import audio.tembra.core.drums.Swing
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectLimits
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.stepGrid
import audio.tembra.engine.DrumTable
import audio.tembra.engine.DrumTrackRender
import audio.tembra.engine.DrumsAudio
import audio.tembra.engine.PatternClipRender

/**
 * The derived real-time view of a project's drums (feature 014; Constitution V; contracts/document-and-session.md
 * §4.1): each drum track becomes an entry at its arrangement index with its kit's index, its swing, its eight sounds'
 * linear gains and the mask of the sounds heard, and each pattern clip an entry with its place in beats, its offset in
 * beats (whole bars of the signature) and its hits packed two bits a sound.
 *
 * Two things outlive one [map]. A track's token is the same for as long as the transport lasts, wherever the track
 * moves, so the voices that ring keep ringing; [reset] begins a new transport's. And a clip's packed steps are made
 * once per [Pattern] instance: the patterns are immutable, so the same instance packs to the same words, and an edit
 * of another clip, of a setting or of the tracks' order packs nothing again. Main thread only.
 */
internal class DrumTableMapper {
    private val tokens = HashMap<TrackId, Int>()
    private var lastToken = 0
    private var packed: Map<ClipId, PackedPattern> = emptyMap()

    private class PackedPattern(val pattern: Pattern, val steps: ShortArray)

    /** A new transport: every track gets a token no track of the last transport had. */
    fun reset() {
        tokens.clear()
    }

    /**
     * [project]'s drums as the table numbered [version]; null when it has no drum track, and when it is past the
     * engine's bounds (more than 64 tracks or 256 pattern clips, which the editor never makes): the table sent last
     * then keeps playing, as the last arrangement does.
     */
    fun map(project: Project, version: Int): DrumTable? {
        if (project.tracks.size > ProjectLimits.MAX_TRACKS) return null
        val grid = project.stepGrid
        val tracks = ArrayList<DrumTrackRender>()
        val clips = ArrayList<PatternClipRender>()
        val kept = HashMap<ClipId, PackedPattern>()
        project.tracks.forEachIndexed { index, track ->
            val drums = track.drums ?: return@forEachIndexed
            tracks += DrumTrackRender(
                index = index,
                token = tokens.getOrPut(track.id) { ++lastToken },
                kit = drums.kit.playing.ordinal,
                swing = drums.swing.percent.coerceIn(0, Swing.MAX),
                gains = gains(drums.sounds),
                audibleMask = drums.sounds.audibleMask,
            )
            for (clip in drums.patternClips) {
                // A length the document should never hold (the validator reports it) would make the engine refuse the whole table.
                if (!clip.pattern.barsValid) continue
                val steps = packed[clip.id]?.takeIf { it.pattern === clip.pattern } ?: PackedPattern(clip.pattern, clip.pattern.packedSteps())
                kept[clip.id] = steps
                clips += PatternClipRender(
                    track = index,
                    startBeats = clip.startBeats.value,
                    lengthBeats = clip.lengthBeats.value,
                    offsetBeats = clip.offsetBars * grid.barBeats,
                    bars = clip.pattern.bars,
                    steps = steps.steps,
                )
            }
        }
        packed = kept
        if (tracks.isEmpty() || clips.size > DrumsAudio.MAX_CLIPS) return null
        return DrumTable(version = version, stepsPerBar = grid.stepsPerBar, beatsPerStep = grid.beatsPerStep, tracks = tracks, clips = clips)
    }

    private fun gains(sounds: SoundSettings): FloatArray = FloatArray(DrumsAudio.SOUNDS) { sounds[DrumSound.entries[it]].gain.toLinear() }
}
