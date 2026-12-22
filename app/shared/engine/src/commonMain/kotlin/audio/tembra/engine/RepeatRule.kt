package audio.tembra.engine

/**
 * The rule of the repeat (`tembra_repeat_rule`, ABI revision 12; feature 014, data-model §2, spec FR-054): the clip
 * whose pattern repeats, from [clipStartBeats] to [clipEndBeats], the pattern's length [periodBeats] and how far into
 * the pattern the clip begins, [offsetBeats]. In beats, so a tempo change leaves a rule as it is (Constitution III).
 * While the playhead is inside the clip the engine repeats the repetition of the pattern it is in, the part of it the
 * clip holds: from `max(clipStart, origin + k × period)` to `min(clipEnd, origin + (k + 1) × period)` with
 * `origin = clipStart − offset`.
 *
 * A rule the engine would refuse is never built: the clip ends after it begins, the pattern lasts a beat or more, the
 * offset lies inside the pattern and every value is a number (`tembra_transport_set_repeat`'s argument check). The
 * constructor throws for such values; [orNull] gives none instead, for a caller that derives a rule from a document.
 */
data class RepeatRule(
    val clipStartBeats: Double,
    val clipEndBeats: Double,
    val periodBeats: Double,
    val offsetBeats: Double,
) {
    init {
        val refusal = refusal(clipStartBeats, clipEndBeats, periodBeats, offsetBeats)
        require(refusal == null) { refusal.orEmpty() }
    }

    companion object {
        private const val MIN_PERIOD_BEATS = 1.0

        /** The rule of these values, or null where the engine would refuse them. */
        fun orNull(clipStartBeats: Double, clipEndBeats: Double, periodBeats: Double, offsetBeats: Double): RepeatRule? =
            if (refusal(clipStartBeats, clipEndBeats, periodBeats, offsetBeats) == null) RepeatRule(clipStartBeats, clipEndBeats, periodBeats, offsetBeats) else null

        /** Why the engine would refuse these values, or null where it takes them: the one place the check is written. */
        private fun refusal(start: Double, end: Double, period: Double, offset: Double): String? = when {
            !(start.isFinite() && end.isFinite() && period.isFinite() && offset.isFinite()) -> "a rule's values are numbers, was $start..$end period $period offset $offset"
            end <= start -> "the clip ends after it begins, was $start..$end"
            period < MIN_PERIOD_BEATS -> "the pattern lasts a beat or more, was $period"
            offset < 0.0 || offset >= period -> "the offset lies inside the pattern of $period beats, was $offset"
            else -> null
        }
    }
}
