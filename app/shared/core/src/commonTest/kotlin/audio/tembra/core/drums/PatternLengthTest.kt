package audio.tembra.core.drums

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

/** "Pattern length" (spec FR-027) through `Pattern.withBars`: a new bar copies the bar that sounded in its place. */
class PatternLengthTest {

    private fun hit(sound: DrumSound, bar: Int, step: Int) = StepAddress(sound, bar, step)

    /** One bar: a kick on 0, a snare on 4, and a hit on step 18 that only 5/4 shows. */
    private val oneBar = Pattern.empty(1)
        .with(hit(DrumSound.Kick, 0, 0), HitLevel.Accent)
        .with(hit(DrumSound.Snare, 0, 4), HitLevel.Normal)
        .with(hit(DrumSound.Crash, 0, 18), HitLevel.Soft)

    private val twoBars = Pattern.empty(2)
        .with(hit(DrumSound.Kick, 0, 0), HitLevel.Normal)
        .with(hit(DrumSound.Kick, 1, 8), HitLevel.Accent)
        .with(hit(DrumSound.OpenHat, 1, 19), HitLevel.Soft)

    private fun Pattern.bar(bar: Int): Map<Pair<DrumSound, Int>, HitLevel> = hits.filterKeys { it.bar == bar }.mapKeys { it.key.sound to it.key.step }

    @Test
    fun oneBarToTwoCopiesTheBarHiddenHitsIncluded() {
        val longer = oneBar.withBars(2)
        assertEquals(2, longer.bars)
        assertEquals(oneBar.bar(0), longer.bar(0))
        assertEquals(oneBar.bar(0), longer.bar(1))
        assertEquals(HitLevel.Soft, longer[hit(DrumSound.Crash, 1, 18)])
        assertEquals(6, longer.hits.size)
    }

    @Test
    fun twoBarsToFourCopiesEachBarIntoItsPlaceByRepetition() {
        val longer = twoBars.withBars(4)
        assertEquals(4, longer.bars)
        assertEquals(twoBars.bar(0), longer.bar(0))
        assertEquals(twoBars.bar(1), longer.bar(1))
        assertEquals(twoBars.bar(0), longer.bar(2))
        assertEquals(twoBars.bar(1), longer.bar(3))
        assertEquals(HitLevel.Soft, longer[hit(DrumSound.OpenHat, 3, 19)])
    }

    @Test
    fun oneBarToFourCopiesItThreeTimes() {
        val longer = oneBar.withBars(4)
        for (bar in 0 until 4) assertEquals(oneBar.bar(0), longer.bar(bar), "bar $bar")
        assertEquals(12, longer.hits.size)
    }

    @Test
    fun shorteningDropsTheLaterBars() {
        val four = twoBars.withBars(4).with(hit(DrumSound.Clap, 3, 4), HitLevel.Normal).with(hit(DrumSound.Clap, 2, 4), HitLevel.Normal)
        val two = four.withBars(2)
        assertEquals(2, two.bars)
        assertEquals(twoBars, two)
        val one = two.withBars(1)
        assertEquals(1, one.bars)
        assertEquals(mapOf((DrumSound.Kick to 0) to HitLevel.Normal), one.bar(0))
        assertEquals(1, one.hits.size)
        assertEquals(1, four.withBars(1).hits.size)
    }

    @Test
    fun theSameLengthReturnsTheSameInstance() {
        assertSame(oneBar, oneBar.withBars(1))
        assertSame(twoBars, twoBars.withBars(2))
    }

    @Test
    fun aLengthOtherThanOneTwoOrFourIsRefused() {
        for (bars in listOf(0, 3, 5, 8, -2)) assertFailsWith<IllegalArgumentException>("$bars") { oneBar.withBars(bars) }
    }
}
