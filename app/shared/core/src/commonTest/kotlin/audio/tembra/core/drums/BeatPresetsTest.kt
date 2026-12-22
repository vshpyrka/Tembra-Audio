package audio.tembra.core.drums

import audio.tembra.core.metronome.TimeSignature
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The built-in beats (feature 014, spec FR-058; contracts/document-and-session.md §2.6). */
class BeatPresetsTest {

    @Test
    fun theThirteenBeatsAreNamedInTheSpecsOrder() {
        assertEquals(
            listOf("Rock", "Pop", "Hip-Hop", "House", "Funk", "Reggaeton", "Drum and Bass", "Ballad", "Waltz", "Slow Six", "March", "Five", "Seven"),
            BeatPresets.all.map { it.name },
        )
    }

    @Test
    fun eachBeatHasOneOrTwoBarsNoStepPastItsSignatureAndAtLeastOneHit() {
        for (beat in BeatPresets.all) {
            val steps = StepGrid.of(beat.signature).stepsPerBar
            assertTrue(beat.bars in 1..2, "${beat.name} has ${beat.bars} bars")
            for ((sound, rows) in beat.rows) {
                assertEquals(beat.bars, rows.size, "${beat.name}: ${sound.wireName} has a row for each bar")
                for (row in rows) assertTrue(row.length <= steps, "${beat.name}: ${sound.wireName}'s \"$row\" is longer than a bar of ${beat.signature.label}")
            }
            val pattern = beat.asPattern()
            assertTrue(pattern.barsValid, "${beat.name} is a length a pattern may have")
            assertTrue(pattern.hits.isNotEmpty(), "${beat.name} has a hit")
            assertTrue(pattern.hits.keys.all { it.step < steps && it.bar < beat.bars }, "${beat.name} has no step past its bars")
        }
    }

    @Test
    fun forSignatureGivesAtLeastEightFor44AndOneForEachOtherAndOnlyItsOwn() {
        assertTrue(BeatPresets.forSignature(TimeSignature.FourFour).size >= 8)
        for (signature in TimeSignature.entries) {
            val beats = BeatPresets.forSignature(signature)
            assertTrue(beats.isNotEmpty(), "a beat for ${signature.label}")
            assertTrue(beats.all { it.signature == signature }, "only ${signature.label}'s beats for ${signature.label}")
        }
        assertEquals(BeatPresets.all.size, TimeSignature.entries.sumOf { BeatPresets.forSignature(it).size }, "every beat is listed for one signature")
    }

    @Test
    fun theBeatsAreDistinct() {
        assertEquals(BeatPresets.all.size, BeatPresets.all.map { it.asPattern() }.distinct().size)
        assertEquals(BeatPresets.all.size, BeatPresets.all.map { it.name }.distinct().size)
    }

    @Test
    fun asPatternGivesTheRowsAsHitsWithTheirLevels() {
        val beat = Beat(
            name = "Test",
            signature = TimeSignature.FourFour,
            bars = 2,
            rows = persistentMapOf(
                DrumSound.Kick to persistentListOf("a...n", "s"),
                DrumSound.Snare to persistentListOf("", "....n"),
            ),
        )
        val pattern = beat.asPattern()
        assertEquals(2, pattern.bars)
        assertEquals(
            mapOf(
                StepAddress(DrumSound.Kick, 0, 0) to HitLevel.Accent,
                StepAddress(DrumSound.Kick, 0, 4) to HitLevel.Normal,
                StepAddress(DrumSound.Kick, 1, 0) to HitLevel.Soft,
                StepAddress(DrumSound.Snare, 1, 4) to HitLevel.Normal,
            ),
            pattern.hits,
        )
    }

    @Test
    fun aBeatRefusesWhatNoPatternOfItsSignatureCouldHold() {
        assertFailsWith<IllegalArgumentException>("a step past a bar of 3/4") {
            Beat("Long", TimeSignature.ThreeFour, 1, persistentMapOf(DrumSound.Kick to persistentListOf("a............n")))
        }
        assertFailsWith<IllegalArgumentException>("a symbol that is no level") {
            Beat("Odd", TimeSignature.FourFour, 1, persistentMapOf(DrumSound.Kick to persistentListOf("x")))
        }
        assertFailsWith<IllegalArgumentException>("three bars") {
            Beat("Three", TimeSignature.FourFour, 3, persistentMapOf(DrumSound.Kick to persistentListOf("a", "a", "a")))
        }
        assertFailsWith<IllegalArgumentException>("a row for one of two bars") {
            Beat("Short", TimeSignature.FourFour, 2, persistentMapOf(DrumSound.Kick to persistentListOf("a")))
        }
        assertFailsWith<IllegalArgumentException>("no hit at all") {
            Beat("Empty", TimeSignature.FourFour, 1, persistentMapOf(DrumSound.Kick to persistentListOf("....")))
        }
    }
}
