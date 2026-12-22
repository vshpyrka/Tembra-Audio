package audio.tembra.core.drums

import audio.tembra.core.metronome.TimeSignature
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap

/**
 * The built-in beats (feature 014, spec FR-058; contracts/document-and-session.md §2.6): eight for 4/4 and one for
 * each other signature, one or two bars each, written for this project (no beat is taken from another product).
 * Each is a starting point, not a performance: the kick and the snare or clap carry the style, the hats or a tom the
 * pulse, accents on the strong beats and soft ghost notes where the style has them. The closed and the open hat never
 * fall on the same step, since the closed one chokes the open one (spec FR-047).
 */
object BeatPresets {

    val all: ImmutableList<Beat> = persistentListOf(
        // 4/4: sixteen steps a bar, four to a beat.
        beat(
            "Rock", TimeSignature.FourFour,
            DrumSound.Kick to listOf("a.......a.n....."),
            DrumSound.Snare to listOf("....a.......a..."),
            DrumSound.ClosedHat to listOf("n.n.n.n.n.n.n.n."),
        ),
        beat(
            "Pop", TimeSignature.FourFour,
            DrumSound.Kick to listOf("a.....n.a......."),
            DrumSound.Snare to listOf("....a.......a..."),
            DrumSound.Clap to listOf("....n.......n..."),
            DrumSound.ClosedHat to listOf("n.s.n.s.n.s.n.s."),
        ),
        beat(
            "Hip-Hop", TimeSignature.FourFour,
            DrumSound.Kick to listOf("a......n..a.....", "a......n.a...n.."),
            DrumSound.Snare to listOf("....a.......a...", "....a.......a..s"),
            DrumSound.ClosedHat to listOf("n.n.n.n.n.n.n.n.", "n.n.n.n.n.n.n..."),
            DrumSound.OpenHat to listOf("", "..............n"),
        ),
        beat(
            "House", TimeSignature.FourFour,
            DrumSound.Kick to listOf("a...a...a...a..."),
            DrumSound.Clap to listOf("....a.......a..."),
            DrumSound.ClosedHat to listOf("s...s...s...s..."),
            DrumSound.OpenHat to listOf("..n...n...n...n."),
        ),
        beat(
            "Funk", TimeSignature.FourFour,
            DrumSound.Kick to listOf("a..n..n...a..n..", "a..n......n..n.."),
            DrumSound.Snare to listOf("....a..s.s..a..s", "....a..s.s..a..."),
            DrumSound.ClosedHat to listOf("nsnsnsnsnsnsnsns", "nsnsnsnsnsnsns.."),
            DrumSound.OpenHat to listOf("", "..............n"),
        ),
        beat(
            "Reggaeton", TimeSignature.FourFour,
            DrumSound.Kick to listOf("a...a...a...a..."),
            DrumSound.Snare to listOf("...n..n....n..n."),
            DrumSound.ClosedHat to listOf("n.n.n.n.n.n.n.n."),
        ),
        beat(
            "Drum and Bass", TimeSignature.FourFour,
            DrumSound.Kick to listOf("a.........a.....", "..a.......a....."),
            DrumSound.Snare to listOf("....a.......a...", "....a..s....a..."),
            DrumSound.ClosedHat to listOf("n.n.n.n.n.n.n.n.", "n.n.n.n.n.n.n.n."),
        ),
        beat(
            "Ballad", TimeSignature.FourFour,
            DrumSound.Kick to listOf("a.....n.n......."),
            DrumSound.Snare to listOf("....a.......a..."),
            DrumSound.ClosedHat to listOf("s.s.s.s.s.s.s.s."),
        ),
        // 3/4 and 6/8: twelve steps a bar; four to a quarter-note beat, two to an eighth-note one.
        beat(
            "Waltz", TimeSignature.ThreeFour,
            DrumSound.Kick to listOf("a..........."),
            DrumSound.Snare to listOf("....n...n..."),
            DrumSound.ClosedHat to listOf("n.s.n.s.n.s."),
        ),
        beat(
            "Slow Six", TimeSignature.SixEight,
            DrumSound.Kick to listOf("a.........n."),
            DrumSound.Snare to listOf("......a....."),
            DrumSound.ClosedHat to listOf("n.s.s.n.s.s."),
        ),
        // 2/4: eight steps a bar; a march over two bars.
        beat(
            "March", TimeSignature.TwoFour,
            DrumSound.Kick to listOf("a...n...", "a...n..."),
            DrumSound.Snare to listOf("..n...n.", "..n.s.ss"),
            DrumSound.Crash to listOf("n", ""),
        ),
        // 5/4: twenty steps, three beats and two; 7/8: fourteen steps, two eighths, two and three.
        beat(
            "Five", TimeSignature.FiveFour,
            DrumSound.Kick to listOf("a...........n......."),
            DrumSound.Snare to listOf("........a.......a..."),
            DrumSound.ClosedHat to listOf("n.n.n.n.n.n.n.n.n.n."),
        ),
        beat(
            "Seven", TimeSignature.SevenEight,
            DrumSound.Kick to listOf("a.......a....."),
            DrumSound.Snare to listOf("....a.......n."),
            DrumSound.ClosedHat to listOf("n.n.n.n.n.n.n."),
        ),
    )

    /** Each signature's beats, made once: the screen asks for them whenever its state changes. */
    private val bySignature: Map<TimeSignature, ImmutableList<Beat>> =
        TimeSignature.entries.associateWith { signature -> all.filter { it.signature == signature }.toImmutableList() }

    /** The beats of [signature], in [all]'s order: what "Beats" lists for a project in that signature. */
    fun forSignature(signature: TimeSignature): ImmutableList<Beat> = bySignature.getValue(signature)

    /** A beat whose bars are as many as its longest row has strings. */
    private fun beat(name: String, signature: TimeSignature, vararg rows: Pair<DrumSound, List<String>>): Beat = Beat(
        name = name,
        signature = signature,
        bars = rows.maxOf { (_, strings) -> strings.size },
        rows = rows.associate { (sound, strings) -> sound to strings.toImmutableList() }.toImmutableMap(),
    )
}
