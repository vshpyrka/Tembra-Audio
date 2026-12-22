package audio.tembra.core.drums

import audio.tembra.core.metronome.TimeSignature
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf

/**
 * A built-in beat (feature 014, spec FR-058; contracts/document-and-session.md §2.6): a pattern of one or two [bars]
 * for one [signature], named by its style. Its [rows] are written as the project document writes a pattern: for each
 * sound one string per bar, one character per step from the bar's first, `.` empty, `s` Soft, `n` Normal, `a` Accent;
 * a string may stop before the bar's last step. A beat that no pattern of its signature could hold is refused.
 */
data class Beat(val name: String, val signature: TimeSignature, val bars: Int, val rows: ImmutableMap<DrumSound, ImmutableList<String>>) {

    init {
        require(bars == 1 || bars == 2) { "A beat is one or two bars, \"$name\" has $bars" }
        val steps = StepGrid.of(signature).stepsPerBar
        for ((sound, strings) in rows) {
            require(strings.size == bars) { "\"$name\": ${sound.wireName} has ${strings.size} rows for $bars bars" }
            for (row in strings) {
                require(row.length <= steps) { "\"$name\": ${sound.wireName}'s \"$row\" is longer than a bar of ${signature.label}" }
                require(row.all { it == EMPTY || HitLevel.fromSymbol(it) != null }) { "\"$name\": ${sound.wireName}'s \"$row\" holds a step that is no level" }
            }
        }
        require(rows.values.any { strings -> strings.any { row -> row.any { it != EMPTY } } }) { "\"$name\" has no hit" }
    }

    /** The beat as the pattern it replaces the one on show with: its bars and its hits at their levels. */
    fun asPattern(): Pattern {
        val hits = persistentMapOf<StepAddress, HitLevel>().builder()
        for ((sound, strings) in rows) {
            for ((bar, row) in strings.withIndex()) {
                for ((step, symbol) in row.withIndex()) {
                    HitLevel.fromSymbol(symbol)?.let { hits[StepAddress(sound, bar, step)] = it }
                }
            }
        }
        return Pattern(bars, hits.build())
    }

    private companion object {
        const val EMPTY = '.'
    }
}
