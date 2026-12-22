package audio.tembra.core.drums

import audio.tembra.core.project.Beats
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * A pattern clip's end on its own bar lines (feature 014, spec FR-020, FR-030; contracts/document-and-session.md
 * §2.3): whole bars from the clip's start, which are the project's bar lines for every clip that starts on one. The
 * handle's drag, "]" and "[", and the placement's "+" and "−" ask here, so `SetPatternClipLength` is never sent a value
 * the editor has to refuse.
 */
object PatternClipSpan {

    /**
     * The end a drag to [wantedEndBeats] gives [clip]: the nearest of its bar lines, at least one bar after its start
     * and at most the last line at or before [nextStart], the start of the next clip on the track. Where not even one
     * bar fits before the next clip, the end stays where it is.
     */
    fun endFor(clip: PatternClip, wantedEndBeats: Beats, nextStart: Beats?, grid: StepGrid): Beats {
        val most = mostBars(clip, nextStart, grid)
        if (most < 1) return clip.endBeats
        val wanted = ((wantedEndBeats.value - clip.startBeats.value) / grid.barBeats).coerceIn(1.0, most.toDouble()).roundToInt()
        return endAt(clip, wanted, grid)
    }

    /** The clip's next bar line after its end, or null when the next clip on the track begins before it. */
    fun nextEnd(clip: PatternClip, nextStart: Beats?, grid: StepGrid): Beats? {
        val bars = floor(clip.lengthBeats.value / grid.barBeats + EPSILON).toInt() + 1
        return if (bars <= mostBars(clip, nextStart, grid)) endAt(clip, bars, grid) else null
    }

    /** The clip's last bar line before its end, or null when that would leave less than one bar. */
    fun previousEnd(clip: PatternClip, grid: StepGrid): Beats? {
        val bars = ceil(clip.lengthBeats.value / grid.barBeats - EPSILON).toInt() - 1
        return if (bars >= 1) endAt(clip, bars, grid) else null
    }

    /** How many whole bars from the clip's start fit before [nextStart]; no limit without a next clip. */
    private fun mostBars(clip: PatternClip, nextStart: Beats?, grid: StepGrid): Int =
        if (nextStart == null) Int.MAX_VALUE else floor((nextStart.value - clip.startBeats.value) / grid.barBeats + EPSILON).toInt()

    private fun endAt(clip: PatternClip, bars: Int, grid: StepGrid): Beats = Beats(clip.startBeats.value + bars * grid.barBeats)

    /** Absorbs the last-bit error of beat arithmetic, as the editor's margin does. */
    private const val EPSILON = 1e-9
}
