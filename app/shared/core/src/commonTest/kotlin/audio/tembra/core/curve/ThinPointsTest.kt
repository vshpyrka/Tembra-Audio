package audio.tembra.core.curve

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Thinning a run of points (feature 015, T063; contracts/curve-toolkit-additions.md §2; research R17; spec FR-036,
 * SC-004): what is kept, the bound on what is dropped, and the count that holds where the bound cannot.
 */
class ThinPointsTest {

    private val thin = ThinPoints()

    /** A run of [count] points over two bars of four beats: `x` in beats, `y` the travel [y] gives each place from 0 to 1. */
    private class Run(count: Int, y: (Float) -> Float) {
        val xs = FloatArray(count) { BEATS * it / (count - 1) }
        val ys = FloatArray(count) { y(it / (count - 1f)) }
        val keep = BooleanArray(count)
        val count: Int get() = xs.size

        fun kept(): List<Int> = keep.indices.filter { keep[it] }
    }

    /** How far the dropped points of [xs], [ys] lie, along `y`, from the lines between their kept neighbours, at most. */
    private fun furthestDropped(xs: FloatArray, ys: FloatArray, keep: BooleanArray, count: Int): Float {
        var worst = 0f
        var from = 0
        for (index in 1 until count) {
            if (!keep[index]) continue
            // Between the two kept points of one place there is no line: what is dropped there lies at the place itself.
            if (xs[index] != xs[from]) for (between in from + 1 until index) {
                val onLine = ys[from] + (ys[index] - ys[from]) * (xs[between] - xs[from]) / (xs[index] - xs[from])
                worst = maxOf(worst, abs(ys[between] - onLine))
            }
            from = index
        }
        return worst
    }

    // --- What is kept ------------------------------------------------------------------------------------------------

    @Test
    fun theFirstAndTheLastAreAlwaysKept() {
        val run = Run(50) { 0.5f }
        assertEquals(2, thin.within(run.xs, run.ys, run.count, TOLERANCE, run.keep))
        assertEquals(listOf(0, 49), run.kept())

        assertEquals(0, thin.within(run.xs, run.ys, 0, TOLERANCE, run.keep))
        assertEquals(1, thin.within(run.xs, run.ys, 1, TOLERANCE, run.keep))
        assertTrue(run.keep[0])
        assertEquals(2, thin.within(run.xs, run.ys, 2, TOLERANCE, run.keep))
        assertTrue(run.keep[0] && run.keep[1])
    }

    @Test
    fun aStraightRunKeepsTwoPoints() {
        val run = Run(SAMPLES) { 0.1f + 0.8f * it }
        assertEquals(2, thin.within(run.xs, run.ys, run.count, TOLERANCE, run.keep))
        assertEquals(listOf(0, SAMPLES - 1), run.kept())
    }

    @Test
    fun aCornerIsKept() {
        // Up to the middle and level after it: three points say all of it.
        val run = Run(SAMPLES) { if (it < 0.5f) 0.2f + it else 0.7f }
        assertEquals(3, thin.within(run.xs, run.ys, run.count, TOLERANCE, run.keep))
        assertEquals(listOf(0, SAMPLES / 2, SAMPLES - 1), run.kept())
    }

    @Test
    fun aSuddenChangeKeepsBothOfItsPoints() {
        // Level, a jump at beat 4 (two points at one place), level again.
        val xs = floatArrayOf(0f, 1f, 2f, 4f, 4f, 5f, 6f, 8f)
        val ys = floatArrayOf(0.2f, 0.2f, 0.2f, 0.2f, 0.9f, 0.9f, 0.9f, 0.9f)
        val keep = BooleanArray(xs.size)

        assertEquals(4, thin.within(xs, ys, xs.size, TOLERANCE, keep))

        assertContentEquals(booleanArrayOf(true, false, false, true, true, false, false, true), keep)
        // Also under a tolerance that would swallow the whole run.
        assertEquals(4, thin.within(xs, ys, xs.size, 5f, keep))
        assertTrue(keep[3] && keep[4])
    }

    @Test
    fun threeOrMoreAtOnePlaceKeepTheirFirstAndTheirLast() {
        // A place in a curve holds two points: the value it is reached with and the one it is left with. Four samples
        // at beat 4 (a finger that went straight up) leave those two, whatever the tolerance.
        val xs = floatArrayOf(0f, 2f, 4f, 4f, 4f, 4f, 6f, 8f)
        val ys = floatArrayOf(0.2f, 0.2f, 0.2f, 0.5f, 0.3f, 0.9f, 0.9f, 0.9f)
        val keep = BooleanArray(xs.size)

        assertEquals(4, thin.within(xs, ys, xs.size, TOLERANCE, keep))
        assertContentEquals(booleanArrayOf(true, false, true, false, false, true, false, true), keep)
        assertEquals(4, thin.within(xs, ys, xs.size, 0f, keep), "nor does a tolerance of nothing keep what lies between them")
        assertContentEquals(booleanArrayOf(true, false, true, false, false, true, false, true), keep)

        // A run that is nothing but one place keeps its two ends.
        val still = floatArrayOf(3f, 3f, 3f, 3f)
        val values = floatArrayOf(0.1f, 0.7f, 0.4f, 0.6f)
        val kept = BooleanArray(4)
        assertEquals(2, thin.within(still, values, 4, TOLERANCE, kept))
        assertContentEquals(booleanArrayOf(true, false, false, true), kept)
    }

    @Test
    fun aSteadySweepWithOnePerCentOfNoiseKeepsTwo() {
        // The samples stray up to 0.4 % of the travel either side of the sweep, so none is further than 0.8 % from the
        // line between the first and the last, wherever those two strayed to.
        val random = Random(15)
        val run = Run(SAMPLES) { 0.2f + 0.6f * it + (random.nextFloat() - 0.5f) * 0.008f }
        assertEquals(2, thin.within(run.xs, run.ys, run.count, TOLERANCE, run.keep))
    }

    @Test
    fun aSineOfOnePeriodKeepsAtMostTwelve() {
        // One period that swings across three tenths of the travel: a slow vibrato of a fader.
        val run = Run(SAMPLES) { 0.5f + 0.15f * sin(2.0 * PI * it).toFloat() }
        val kept = thin.within(run.xs, run.ys, run.count, TOLERANCE, run.keep)
        assertTrue(kept in 5..12, "kept $kept")
        assertTrue(furthestDropped(run.xs, run.ys, run.keep, run.count) <= TOLERANCE)
    }

    @Test
    fun aSteadyTwoBarSweepKeepsTwoToEightPoints() {
        // SC-004's sweep: a hand takes a knob from a fifth to four fifths over two bars, easing in and out, with the
        // tremor of a finger on it.
        val random = Random(4)
        val run = Run(SAMPLES) { 0.2f + 0.6f * (it * it * (3f - 2f * it)) + (random.nextFloat() - 0.5f) * 0.004f }
        val kept = thin.within(run.xs, run.ys, run.count, TOLERANCE, run.keep)
        assertTrue(kept in 2..8, "kept $kept")
        assertTrue(furthestDropped(run.xs, run.ys, run.keep, run.count) <= TOLERANCE)
    }

    // --- The bound ---------------------------------------------------------------------------------------------------

    @Test
    fun noDroppedPointLiesFurtherThanTheToleranceFromTheLineForAThousandRandomWalks() {
        val random = Random(2026)
        val xs = FloatArray(WALK)
        val ys = FloatArray(WALK)
        val keep = BooleanArray(WALK)
        repeat(1_000) { walk ->
            val tolerance = 0.002f + random.nextFloat() * 0.05f
            var x = 0f
            var y = random.nextFloat()
            for (index in 0 until WALK) {
                xs[index] = x
                ys[index] = y
                // Now and then two points share a place, as a step from the keys leaves them.
                x += if (random.nextInt(40) == 0) 0f else 0.01f + random.nextFloat() * 0.1f
                y = (y + (random.nextFloat() - 0.5f) * 0.08f).coerceIn(0f, 1f)
            }
            val kept = thin.within(xs, ys, WALK, tolerance, keep)

            assertTrue(keep[0] && keep[WALK - 1], "walk $walk keeps its ends")
            assertEquals(keep.count { it }, kept, "walk $walk counts what it keeps")
            // A place that several points share keeps its first and its last, and none between them.
            var start = 0
            while (start < WALK) {
                var end = start
                while (end + 1 < WALK && xs[end + 1] == xs[start]) end++
                if (end > start) {
                    assertTrue(keep[start] && keep[end], "walk $walk keeps the sudden change at $start..$end")
                    for (between in start + 1 until end) assertTrue(!keep[between], "walk $walk keeps a third point of one place, at $between")
                }
                start = end + 1
            }
            val worst = furthestDropped(xs, ys, keep, WALK)
            // The line's height is worked out again here, a rounding apart from the thinning's own.
            assertTrue(worst <= tolerance + 1e-5f, "walk $walk drops a point $worst from its line, tolerance $tolerance")
        }
    }

    @Test
    fun aTighterToleranceKeepsNoFewerPoints() {
        val run = Run(SAMPLES) { 0.5f + 0.4f * sin(6.0 * PI * it).toFloat() }
        val loose = thin.within(run.xs, run.ys, run.count, 0.05f, run.keep)
        val tight = thin.within(run.xs, run.ys, run.count, 0.005f, run.keep)
        val exact = thin.within(run.xs, run.ys, run.count, 0f, run.keep)
        assertTrue(loose < tight && tight < exact, "$loose, $tight, $exact")
    }

    // --- A part of a run ---------------------------------------------------------------------------------------------

    @Test
    fun aPartOfARunIsThinnedBetweenItsOwnEndsAndTheRestIsLeftAlone() {
        val run = Run(SAMPLES) { 0.5f + 0.4f * sin(4.0 * PI * it).toFloat() }
        thin.within(run.xs, run.ys, run.count, TOLERANCE, run.keep)
        val before = run.keep.copyOf()
        val first = 60
        val last = 180

        val kept = thin.within(run.xs, run.ys, first, last, 0.2f, run.keep)

        assertTrue(run.keep[first] && run.keep[last], "the part's ends are kept")
        assertEquals((first..last).count { run.keep[it] }, kept)
        assertTrue(kept < (first..last).count { before[it] }, "the wider tolerance keeps fewer inside the part")
        for (index in 0 until first) assertEquals(before[index], run.keep[index], "point $index before the part")
        for (index in last + 1 until run.count) assertEquals(before[index], run.keep[index], "point $index after the part")
    }

    @Test
    fun pointsThatAreNotThereAreRefused() {
        val run = Run(10) { it }
        assertFailsWith<IllegalArgumentException> { thin.within(run.xs, run.ys, 11, TOLERANCE, run.keep) }
        assertFailsWith<IllegalArgumentException> { thin.within(run.xs, run.ys, 4, 3, TOLERANCE, run.keep) }
        assertFailsWith<IllegalArgumentException> { thin.within(run.xs, run.ys, 10, -1f, run.keep) }
        assertFailsWith<IllegalArgumentException> { thin.atMost(run.xs, run.ys, 0, 9, TOLERANCE, 1, run.keep) }
    }

    // --- Sixteen points a bar (SC-004 as clarified) --------------------------------------------------------------------

    @Test
    fun aBarThatFitsIsThinnedWithTheToleranceItWasGiven() {
        val run = Run(SAMPLES) { 0.5f + 0.15f * sin(2.0 * PI * it).toFloat() }
        val plain = thin.within(run.xs, run.ys, run.count, TOLERANCE, run.keep)
        val marks = run.keep.copyOf()

        assertEquals(plain, thin.atMost(run.xs, run.ys, 0, run.count - 1, TOLERANCE, POINTS_A_BAR, run.keep))
        assertContentEquals(marks, run.keep)
    }

    @Test
    fun aRestlessBarIsThinnedWithADoubledToleranceUntilSixteenPointsHold() {
        // Twelve swings of four fifths of the travel in one bar: more than a hundred points at 0.9 %.
        val run = Run(SAMPLES) { 0.5f + 0.4f * sin(24.0 * PI * it).toFloat() }
        val within = thin.within(run.xs, run.ys, run.count, TOLERANCE, run.keep)
        assertTrue(within > 100, "kept $within within the tolerance")

        val kept = thin.atMost(run.xs, run.ys, 0, run.count - 1, TOLERANCE, POINTS_A_BAR, run.keep)

        assertTrue(kept in 2..POINTS_A_BAR, "kept $kept")
        assertEquals(run.keep.count { it }, kept)
        assertTrue(run.keep[0] && run.keep[run.count - 1])
        // The sixteen points hold where the 1 % cannot: what was dropped lies further off than the first tolerance.
        assertTrue(furthestDropped(run.xs, run.ys, run.keep, run.count) > TOLERANCE)
    }

    @Test
    fun suddenChangesAreKeptEvenPastTheCount() {
        // Twenty jumps in one bar, each two points at one place: forty points no tolerance may drop.
        val xs = FloatArray(40) { (it / 2) * 0.2f }
        val ys = FloatArray(40) { if ((it + 1) / 2 % 2 == 0) 0.2f else 0.8f }
        val keep = BooleanArray(40)

        assertEquals(40, thin.atMost(xs, ys, 0, 39, TOLERANCE, POINTS_A_BAR, keep))
        assertTrue(keep.all { it })
    }

    @Test
    fun aRunWithAnEndlessHeightStillEnds() {
        // Decibels with silence in them, which a caller should have turned into travel: the height of the run is
        // endless, and its sudden changes alone are more than the count. The doubling has to stop all the same.
        val xs = FloatArray(40) { (it / 2) * 0.2f }
        val ys = FloatArray(40) { if ((it + 1) / 2 % 2 == 0) Float.NEGATIVE_INFINITY else 0f }
        val keep = BooleanArray(40)

        assertEquals(40, thin.atMost(xs, ys, 0, 39, TOLERANCE, POINTS_A_BAR, keep))
    }

    private companion object {
        /** Two bars of four beats. */
        const val BEATS = 8f

        /** A sample every sixtieth of a second for four seconds, as a pass at 120 beats a minute leaves them. */
        const val SAMPLES = 241
        const val WALK = 300

        /** The recorder's tolerance: 0.9 % of the travel, SC-004's 1 % with a margin. */
        const val TOLERANCE = 0.009f
        const val POINTS_A_BAR = 16
    }
}
