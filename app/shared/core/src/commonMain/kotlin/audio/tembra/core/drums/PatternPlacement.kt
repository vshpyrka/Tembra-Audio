package audio.tembra.core.drums

import audio.tembra.core.project.Beats
import audio.tembra.core.project.Track
import audio.tembra.core.project.spans
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Where a new pattern clip lies (feature 014, spec FR-015; contracts/document-and-session.md §2.2): from the
 * project's bar line at or before the playhead when the whole bar from it is free on the track, otherwise from the
 * first bar line after it from which a whole bar is free; to the project's end rounded up to a bar line when that is
 * at least four bars away, otherwise four bars on; and never into the next clip on the track. The start guarantees one
 * free bar, so the clip is never shorter than one.
 */
data class PatternPlacement(val startBeats: Beats, val endBeats: Beats) {

    val lengthBeats: Beats get() = endBeats - startBeats

    companion object {
        /** The bars a new clip lasts when the project does not reach further. */
        const val DEFAULT_BARS = 4

        /**
         * The place of a new clip on [track], asked for at [atBeats] in a project that ends at [projectEndBeats] (the
         * end of its last clip of either kind), on the bar lines of [grid].
         */
        fun forNew(track: Track, atBeats: Beats, projectEndBeats: Beats, grid: StepGrid): PatternPlacement {
            val bar = grid.barBeats
            val spans = track.drums?.spans.orEmpty().sortedBy { it.startBeats.value }
            var start = floor(max(atBeats.value, 0.0) / bar + EPSILON) * bar
            // Each clip in the way sends the start past its end once, so the walk ends after one pass.
            for (span in spans) {
                if (span.endBeats.value <= start + EPSILON) continue
                if (span.startBeats.value >= start + bar - EPSILON) break
                start = ceil(span.endBeats.value / bar - EPSILON) * bar
            }
            val projectEnd = ceil(projectEndBeats.value / bar - EPSILON) * bar
            val wanted = if (projectEnd >= start + DEFAULT_BARS * bar - EPSILON) projectEnd else start + DEFAULT_BARS * bar
            val next = spans.firstOrNull { it.startBeats.value >= start + bar - EPSILON }?.startBeats?.value
            return PatternPlacement(Beats(start), Beats(if (next == null) wanted else min(wanted, next)))
        }

        /** Absorbs the last-bit error of beat arithmetic, as the editor's margin does. */
        private const val EPSILON = 1e-9
    }
}
