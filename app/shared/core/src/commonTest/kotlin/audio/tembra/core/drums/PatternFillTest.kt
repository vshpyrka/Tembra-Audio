package audio.tembra.core.drums

import audio.tembra.core.drums.DrumFixtures.hit
import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** "Fill" and "Clear" of a sound's menu (spec FR-059; contracts/document-and-session.md §2.4). */
class PatternFillTest {

    private val fourFour = StepGrid.of(TimeSignature.FourFour)
    private val threeFour = StepGrid.of(TimeSignature.ThreeFour)

    private fun Pattern.stepsOf(sound: DrumSound, bar: Int): List<Int> = hits.keys.filter { it.sound == sound && it.bar == bar }.map { it.step }.sorted()

    @Test
    fun everyStepFillsTheBarsOwnCount() {
        val filled = PatternFill.every(Pattern.empty(2), DrumSound.ClosedHat, n = 1, grid = fourFour)
        assertEquals((0..15).toList(), filled.stepsOf(DrumSound.ClosedHat, 0))
        assertEquals((0..15).toList(), filled.stepsOf(DrumSound.ClosedHat, 1))
        assertEquals(setOf(HitLevel.Normal), filled.hits.values.toSet())
        assertEquals((0..11).toList(), PatternFill.every(Pattern.empty(), DrumSound.ClosedHat, n = 1, grid = threeFour).stepsOf(DrumSound.ClosedHat, 0))
    }

    @Test
    fun everySecondAndFourthStepCountFromEachBarsFirstStep() {
        val second = PatternFill.every(Pattern.empty(2), DrumSound.ClosedHat, n = 2, grid = fourFour)
        assertEquals(listOf(0, 2, 4, 6, 8, 10, 12, 14), second.stepsOf(DrumSound.ClosedHat, 0))
        assertEquals(listOf(0, 2, 4, 6, 8, 10, 12, 14), second.stepsOf(DrumSound.ClosedHat, 1))
        val fourth = PatternFill.every(Pattern.empty(4), DrumSound.Kick, n = 4, grid = StepGrid.of(TimeSignature.SevenEight))
        for (bar in 0 until 4) assertEquals(listOf(0, 4, 8, 12), fourth.stepsOf(DrumSound.Kick, bar), "bar $bar")
    }

    @Test
    fun aFillReplacesTheSoundsOtherHitsHiddenOnesIncludedAndLeavesTheOtherSounds() {
        val pattern = Pattern.empty(1)
            .with(hit(DrumSound.ClosedHat, 0, 3), HitLevel.Accent)
            .with(hit(DrumSound.ClosedHat, 0, 4), HitLevel.Soft)
            .with(hit(DrumSound.ClosedHat, 0, 14), HitLevel.Accent) // hidden in 3/4
            .with(hit(DrumSound.Kick, 0, 0), HitLevel.Accent)
        val filled = PatternFill.every(pattern, DrumSound.ClosedHat, n = 4, grid = threeFour)
        assertEquals(listOf(0, 4, 8), filled.stepsOf(DrumSound.ClosedHat, 0))
        assertEquals(HitLevel.Normal, filled[hit(DrumSound.ClosedHat, 0, 4)])
        assertNull(filled[hit(DrumSound.ClosedHat, 0, 14)])
        assertEquals(HitLevel.Accent, filled[hit(DrumSound.Kick, 0, 0)])
    }

    @Test
    fun clearOfOneSoundLeavesTheOthers() {
        val pattern = DrumFixtures.backbeat(2).with(hit(DrumSound.Snare, 1, 19), HitLevel.Soft)
        val cleared = PatternFill.clear(pattern, DrumSound.Snare)
        assertEquals(emptyList(), cleared.hits.keys.filter { it.sound == DrumSound.Snare })
        assertEquals(8, cleared.hits.size)
        assertEquals(2, cleared.bars)
        assertSame(cleared, PatternFill.clear(cleared, DrumSound.Snare))
    }
}
