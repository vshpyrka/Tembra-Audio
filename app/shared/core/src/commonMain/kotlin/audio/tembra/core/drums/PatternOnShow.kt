package audio.tembra.core.drums

import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.Project
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.drumTracks
import audio.tembra.core.project.findPatternClip
import audio.tembra.core.project.findTrack
import audio.tembra.core.project.trackOf
import kotlin.math.abs

/**
 * What the sequencer shows of an open project (feature 014, spec FR-005, FR-006; data-model §9): one pattern, a drum
 * track's empty state, or that the project has no drum track.
 */
sealed interface PatternOnShow {

    /** The pattern of [clip], which lies on [track] and begins at [startBeats]: also what is remembered as the last on show. */
    data class Shown(val clip: ClipId, val track: TrackId, val startBeats: Beats) : PatternOnShow

    /** [track] is a drum track without a pattern clip to show. */
    data class NoPattern(val track: TrackId) : PatternOnShow

    data object NoDrumTrack : PatternOnShow

    companion object {
        /**
         * The rule of spec FR-005, in its order: what Timeline asked for ([request]); the pattern [last] on show while
         * its clip exists, or else the clip of the same track that now begins where it began (the left half of a
         * split, the clip a split's undo brings back); the clip under [playheadBeats] on the uppermost drum track that
         * has one there; the earliest clip of the uppermost drum track that has any; the uppermost drum track's empty
         * state; no drum track.
         *
         * A requested clip that is not there and a requested track that is gone or is no drum track are no request. A
         * requested drum track gives its clip under the playhead, otherwise its next clip after it, otherwise its last
         * one before it (spec FR-010), and its own empty state when it has none: the caller keeps the request for as
         * long as that state is to last and never keeps the state as [last].
         */
        fun resolve(project: Project, request: PadsRequest?, last: Shown?, playheadBeats: Beats): PatternOnShow {
            requested(project, request, playheadBeats)?.let { return it }
            if (last != null) lastOnShow(project, last)?.let { return it }
            val drumTracks = project.drumTracks
            if (drumTracks.isEmpty()) return NoDrumTrack
            for (track in drumTracks) clipUnder(track, playheadBeats)?.let { return shown(track, it) }
            for (track in drumTracks) clipsOf(track).minByOrNull { it.startBeats.value }?.let { return shown(track, it) }
            return NoPattern(drumTracks.first().id)
        }

        private fun requested(project: Project, request: PadsRequest?, playheadBeats: Beats): PatternOnShow? = when (request) {
            null -> null
            is PadsRequest.Clip -> project.trackOf(request.id)?.let { track -> project.findPatternClip(request.id)?.let { shown(track, it) } }
            is PadsRequest.Track -> project.findTrack(request.id)?.takeIf { it.drums != null }?.let { track ->
                val clips = clipsOf(track)
                val clip = clipUnder(track, playheadBeats)
                    ?: clips.filter { it.startBeats.value > playheadBeats.value }.minByOrNull { it.startBeats.value }
                    ?: clips.maxByOrNull { it.startBeats.value }
                if (clip == null) NoPattern(track.id) else shown(track, clip)
            }
        }

        private fun lastOnShow(project: Project, last: Shown): Shown? {
            project.findPatternClip(last.clip)?.let { clip -> return project.trackOf(clip.id)?.let { shown(it, clip) } }
            val track = project.findTrack(last.track) ?: return null
            return clipsOf(track).firstOrNull { abs(it.startBeats.value - last.startBeats.value) < EPSILON }?.let { shown(track, it) }
        }

        private fun clipsOf(track: Track): List<PatternClip> = track.drums?.patternClips.orEmpty()

        private fun clipUnder(track: Track, beats: Beats): PatternClip? =
            clipsOf(track).firstOrNull { it.startBeats.value <= beats.value && beats.value < it.endBeats.value }

        private fun shown(track: Track, clip: PatternClip): Shown = Shown(clip.id, track.id, clip.startBeats)

        /** Two starts closer than this are the same bar line. */
        private const val EPSILON = 1e-9
    }
}
