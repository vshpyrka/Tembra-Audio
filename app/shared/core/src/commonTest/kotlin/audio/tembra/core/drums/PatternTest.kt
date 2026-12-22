package audio.tembra.core.drums

import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A pattern's hits (data-model §1.4; spec FR-025, FR-028, FR-060). */
class PatternTest {

    private val kick0 = StepAddress(DrumSound.Kick, bar = 0, step = 0)
    private val snare4 = StepAddress(DrumSound.Snare, bar = 0, step = 4)

    @Test
    fun aHitIsSetReplacedAndRemoved() {
        val empty = Pattern.empty()
        assertEquals(1, empty.bars)
        assertNull(empty[kick0])
        val one = empty.with(kick0, HitLevel.Normal)
        assertEquals(HitLevel.Normal, one[kick0])
        val louder = one.with(kick0, HitLevel.Accent)
        assertEquals(HitLevel.Accent, louder[kick0])
        assertEquals(1, louder.hits.size)
        val two = louder.with(snare4, HitLevel.Soft)
        assertEquals(setOf(kick0, snare4), two.hits.keys)
        val removed = two.without(kick0)
        assertNull(removed[kick0])
        assertEquals(HitLevel.Soft, removed[snare4])
        // The earlier patterns are what they were: a pattern never changes.
        assertTrue(empty.hits.isEmpty())
        assertEquals(HitLevel.Normal, one[kick0])
    }

    @Test
    fun anEditThatChangesNothingReturnsTheSameInstance() {
        val pattern = Pattern.empty().with(kick0, HitLevel.Normal)
        assertSame(pattern, pattern.with(kick0, HitLevel.Normal))
        assertSame(pattern, pattern.without(snare4))
        val empty = Pattern.empty(2)
        assertSame(empty, empty.cleared())
    }

    @Test
    fun aPatternIsOneTwoOrFourBarsLong() {
        assertEquals(listOf(1, 2, 4), Pattern.LENGTHS)
        for (bars in Pattern.LENGTHS) assertTrue(Pattern.isValidLength(bars))
        for (bars in listOf(-1, 0, 3, 5, 8)) assertFalse(Pattern.isValidLength(bars), "$bars")
        assertEquals(4, Pattern.empty(4).bars)
        assertFailsWith<IllegalArgumentException> { Pattern.empty(3) }
        // The constructor itself takes any count, so a document with a bad one can be reported (ProjectValidator).
        assertFalse(Pattern(bars = 3).barsValid)
        assertTrue(Pattern(bars = 2).barsValid)
    }

    @Test
    fun aHitOutsideThePatternIsRefused() {
        val pattern = Pattern.empty(2)
        assertFailsWith<IllegalArgumentException> { pattern.with(StepAddress(DrumSound.Kick, bar = 2, step = 0), HitLevel.Normal) }
        assertFailsWith<IllegalArgumentException> { pattern.with(StepAddress(DrumSound.Kick, bar = 0, step = 20), HitLevel.Normal) }
        assertFailsWith<IllegalArgumentException> { pattern.with(StepAddress(DrumSound.Kick, bar = -1, step = 0), HitLevel.Normal) }
        assertEquals(HitLevel.Normal, pattern.with(StepAddress(DrumSound.Crash, bar = 1, step = 19), HitLevel.Normal)[StepAddress(DrumSound.Crash, 1, 19)])
    }

    @Test
    fun aStepAtOrBeyondTheBarsCountIsKeptAndReportedHidden() {
        val late = StepAddress(DrumSound.ClosedHat, bar = 0, step = 14)
        val pattern = Pattern.empty().with(late, HitLevel.Normal).with(kick0, HitLevel.Accent)
        val fourFour = StepGrid.of(TimeSignature.FourFour)
        val threeFour = StepGrid.of(TimeSignature.ThreeFour)
        assertFalse(pattern.isHidden(late, fourFour))
        assertTrue(pattern.isHidden(late, threeFour))
        assertFalse(pattern.isHidden(kick0, threeFour))
        // Hidden is a reading of the grid, not a change of the pattern (spec FR-028).
        assertEquals(HitLevel.Normal, pattern[late])
        assertTrue(pattern.isHidden(StepAddress(DrumSound.Kick, 0, 12), threeFour))
        assertFalse(pattern.isHidden(StepAddress(DrumSound.Kick, 0, 11), threeFour))
    }

    @Test
    fun clearedRemovesEveryHitAndKeepsTheLength() {
        val pattern = Pattern.empty(2).with(kick0, HitLevel.Normal).with(StepAddress(DrumSound.Crash, 1, 19), HitLevel.Soft)
        val cleared = pattern.cleared()
        assertEquals(2, cleared.bars)
        assertTrue(cleared.hits.isEmpty())
        assertEquals(2, pattern.hits.size)
    }

    @Test
    fun equalPatternsAreEqualAndAnEditSharesTheRest() {
        val a = Pattern.empty(2).with(kick0, HitLevel.Normal).with(snare4, HitLevel.Accent)
        val b = Pattern.empty(2).with(snare4, HitLevel.Accent).with(kick0, HitLevel.Normal)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        val edited = a.with(StepAddress(DrumSound.Clap, 1, 4), HitLevel.Soft)
        assertNotSame(a, edited)
        assertEquals(2, a.hits.size)
        assertEquals(3, edited.hits.size)
        // What the edit did not touch is the same object in both.
        assertSame(a.hits[snare4], edited.hits[snare4])
        assertEquals(a, edited.without(StepAddress(DrumSound.Clap, 1, 4)))
    }

    @Test
    fun thePackedStepsHoldTwoBitsASound() {
        val pattern = Pattern.empty(2)
            .with(kick0, HitLevel.Normal)
            .with(StepAddress(DrumSound.Snare, 0, 0), HitLevel.Accent)
            .with(StepAddress(DrumSound.Crash, 1, 19), HitLevel.Soft)
        val packed = pattern.packedSteps()
        assertEquals(Pattern.MAX_BARS * StepGrid.MAX_STEPS, packed.size)
        // Kick is sound 0 (bits 0–1), snare sound 1 (bits 2–3), crash sound 7 (bits 14–15); Soft 1, Normal 2, Accent 3.
        assertEquals((2 or (3 shl 2)).toShort(), packed[0])
        assertEquals((1 shl 14).toShort(), packed[1 * StepGrid.MAX_STEPS + 19])
        assertEquals(2, packed.count { it != 0.toShort() })
    }
}
