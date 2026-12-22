package audio.tembra.core.automation

import audio.tembra.core.automation.AutomationFixture.curve
import audio.tembra.core.automation.AutomationFixture.pan1
import audio.tembra.core.automation.AutomationFixture.point
import audio.tembra.core.curve.Bend
import audio.tembra.core.project.Beats
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fitting a recorded stretch into a curve (feature 015, spec FR-033, FR-034; data-model.md §1.8;
 * contracts/document-and-session.md §10). The setting is a pan, whose travel is its value in equal parts, so the
 * heights of a bent stretch can be read off the values.
 */
class AutomationSpliceTest {

    private val scale = PanScale

    private fun write(from: Double, to: Double, vararg points: AutomationPoint): AutomationWrite =
        AutomationWrite(pan1, Beats(from), Beats(to), points.toList().toPersistentList())

    private fun splice(curve: AutomationCurve?, write: AutomationWrite, plain: Float = 0f): AutomationCurve = AutomationSplice.apply(curve, plain, write, scale)

    /** The values of [curve] and [other] agree at every sixteenth of [beats], to the rounding of a split. */
    private fun assertSameValues(curve: AutomationCurve, other: AutomationCurve, beats: ClosedFloatingPointRange<Double>) {
        var place = beats.start
        while (place <= beats.endInclusive) {
            val expected = curve.valueAt(Beats(place), scale)
            val actual = other.valueAt(Beats(place), scale)
            assertTrue(abs(expected - actual) < 0.02f, "at $place: $expected became $actual")
            place += 0.0625
        }
    }

    @Test
    fun aWriteOnNoCurveKeepsTheStoredValueBeforeIt() {
        val spliced = splice(null, write(4.0, 8.0, point(4.0, 20f), point(6.0, 60f), point(8.0, 40f)), plain = -10f)
        assertEquals(curve(point(4.0, -10f), point(4.0, 20f), point(6.0, 60f), point(8.0, 40f)), spliced)
        assertEquals(-10f, spliced.valueAt(Beats(0.0), scale), "the song before the touch keeps the value the setting had")
        assertEquals(-10f, spliced.valueBefore(Beats(4.0), scale))
        assertEquals(40f, spliced.valueAt(Beats(100.0), scale), "and the curve ends flat where the control was released")
        assertTrue(spliced.holds(scale))
    }

    @Test
    fun aWriteThatBeginsAtTheStoredValueNeedsNoPointBeforeIt() {
        assertEquals(curve(point(4.0, -10f), point(8.0, 40f)), splice(null, write(4.0, 8.0, point(4.0, -10f), point(8.0, 40f)), plain = -10f))
    }

    @Test
    fun theSplicedCurveIsOn() {
        val off = curve(point(0.0, 0f), point(16.0, 50f), on = false)
        assertTrue(splice(off, write(4.0, 8.0, point(4.0, 20f), point(8.0, 25f))).on)
    }

    @Test
    fun aWriteBeforeTheOldPointsLeadsStraightToThem() {
        val old = curve(point(16.0, 50f, Bend(0.5f, 0f)), point(24.0, 90f))
        val spliced = splice(old, write(4.0, 8.0, point(4.0, 20f), point(6.0, 70f), point(8.0, 50f)))
        assertEquals(curve(point(4.0, 50f), point(4.0, 20f), point(6.0, 70f), point(8.0, 50f), point(16.0, 50f, Bend(0.5f, 0f)), point(24.0, 90f)), spliced)
        assertSameValues(old, spliced, 0.0..3.9375)
        assertSameValues(old, spliced, 8.0..30.0)
    }

    @Test
    fun aWriteInsideTheOldPointsReplacesWhatLiesBetween() {
        val old = curve(point(0.0, 0f), point(4.0, 40f), point(6.0, 10f), point(7.0, 30f), point(12.0, 80f), point(16.0, 0f))
        val spliced = splice(old, write(5.0, 8.0, point(5.0, 25f), point(6.5, -50f), point(8.0, 40f)))
        assertEquals(
            curve(point(0.0, 0f), point(4.0, 40f), point(5.0, 25f), point(6.5, -50f), point(8.0, 40f), point(12.0, 80f), point(16.0, 0f)),
            spliced,
            "the old value just before the write is the first written value: no sudden change is needed",
        )
        assertSameValues(old, spliced, 0.0..5.0)
        assertSameValues(old, spliced, 8.0..20.0)
    }

    @Test
    fun theSuddenChangeIsKeptWhereTheValueBeforeDiffers() {
        val old = curve(point(0.0, 0f), point(8.0, 80f), point(16.0, 0f))
        val spliced = splice(old, write(4.0, 12.0, point(4.0, -20f), point(12.0, 40f)))
        assertEquals(curve(point(0.0, 0f), point(4.0, 40f), point(4.0, -20f), point(12.0, 40f), point(16.0, 0f)), spliced)
        assertEquals(40f, spliced.valueBefore(Beats(4.0), scale))
        assertEquals(-20f, spliced.valueAt(Beats(4.0), scale))
        assertSameValues(old, spliced, 0.0..3.9375)
        assertSameValues(old, spliced, 12.0..20.0)
    }

    @Test
    fun aWriteAcrossTheOldPointsFromBeforeTheFirstToAfterTheLast() {
        val old = curve(point(4.0, 10f), point(6.0, 60f, Bend(1f, 0f)), point(8.0, 30f))
        val spliced = splice(old, write(2.0, 10.0, point(2.0, 10f), point(5.0, -40f), point(10.0, 0f)))
        assertEquals(curve(point(2.0, 10f), point(5.0, -40f), point(10.0, 0f)), spliced)
        assertNull(spliced.points.last().bend)
    }

    @Test
    fun aWriteAfterTheOldPointsFollowsThem() {
        val old = curve(point(0.0, 0f, Bend(0f, 1f)), point(4.0, 40f))
        val spliced = splice(old, write(8.0, 12.0, point(8.0, 40f), point(12.0, -40f)))
        assertEquals(curve(point(0.0, 0f, Bend(0f, 1f)), point(4.0, 40f), point(8.0, 40f), point(12.0, -40f)), spliced)
        val jump = splice(old, write(8.0, 12.0, point(8.0, 70f), point(12.0, -40f)))
        assertEquals(curve(point(0.0, 0f, Bend(0f, 1f)), point(4.0, 40f), point(8.0, 40f), point(8.0, 70f), point(12.0, -40f)), jump)
    }

    @Test
    fun aWriteThatBeginsOnAnOldPointReplacesIt() {
        val old = curve(point(0.0, 0f), point(4.0, 40f), point(8.0, 0f))
        assertEquals(curve(point(0.0, 0f), point(4.0, 40f), point(6.0, 90f), point(8.0, 0f)), splice(old, write(4.0, 8.0, point(4.0, 40f), point(6.0, 90f), point(8.0, 0f))))
        val other = splice(old, write(4.0, 8.0, point(4.0, 55f), point(8.0, 0f)))
        assertEquals(curve(point(0.0, 0f), point(4.0, 40f), point(4.0, 55f), point(8.0, 0f)), other)
        // An old sudden change at the place: the value before it is the earlier point's.
        val sudden = curve(point(0.0, 0f), point(4.0, 40f), point(4.0, -40f), point(8.0, 0f))
        assertEquals(curve(point(0.0, 0f), point(4.0, 40f), point(4.0, 55f), point(8.0, 0f)), splice(sudden, write(4.0, 8.0, point(4.0, 55f), point(8.0, 0f))))
    }

    @Test
    fun theCutOfABentStretchKeepsItsShapeOnBothSides() {
        val bend = Bend(0.2f, 0.9f)
        val old = curve(point(0.0, -100f, bend), point(16.0, 100f))
        val at4 = old.valueAt(Beats(4.0), scale)
        val at12 = old.valueAt(Beats(12.0), scale)
        val spliced = splice(old, write(4.0, 12.0, point(4.0, at4), point(8.0, -100f), point(12.0, at12)))
        assertEquals(5, spliced.points.size, "the written stretch begins and ends on the old curve: no sudden change")
        val (left, _) = bend.split(0.25f)
        val (_, right) = bend.split(0.75f)
        assertEquals(left, spliced.points[0].bend)
        assertEquals(right, spliced.points[3].bend)
        assertNull(spliced.points[1].bend)
        assertSameValues(old, spliced, 0.0..4.0)
        assertSameValues(old, spliced, 12.0..16.0)
        assertTrue(spliced.holds(scale))
    }

    @Test
    fun aStraightStretchThatIsCutStaysStraight() {
        val old = curve(point(0.0, -100f), point(16.0, 100f))
        val spliced = splice(old, write(4.0, 12.0, point(4.0, -50f), point(8.0, 90f), point(12.0, 50f)))
        assertTrue(spliced.points.all { it.bend == null }, "$spliced")
        assertSameValues(old, spliced, 0.0..4.0)
        assertSameValues(old, spliced, 12.0..16.0)
    }

    @Test
    fun twoWritesInOnePassAreSplicedInOrder() {
        val old = curve(point(0.0, 0f), point(32.0, 64f))
        // Each stretch begins and ends on the curve as it was then, as a control that follows the curve does.
        val at4 = old.valueAt(Beats(4.0), scale)
        val at8 = old.valueAt(Beats(8.0), scale)
        val first = splice(old, write(4.0, 8.0, point(4.0, at4), point(6.0, 90f), point(8.0, at8)))
        val at16 = first.valueAt(Beats(16.0), scale)
        val at20 = first.valueAt(Beats(20.0), scale)
        val second = splice(first, write(16.0, 20.0, point(16.0, at16), point(18.0, -90f), point(20.0, at20)))
        assertEquals(
            curve(point(0.0, 0f), point(4.0, at4), point(6.0, 90f), point(8.0, at8), point(16.0, at16), point(18.0, -90f), point(20.0, at20), point(32.0, 64f)),
            second,
        )
        assertSameValues(old, second, 0.0..4.0)
        assertSameValues(old, second, 8.0..16.0)
        assertSameValues(old, second, 20.0..40.0)
    }

    @Test
    fun aPassOverARepeatedPassageKeepsTheLaterWrite() {
        val old = curve(point(0.0, 0f), point(32.0, 0f))
        val first = splice(old, write(8.0, 12.0, point(8.0, 0f), point(10.0, 80f), point(12.0, 0f)))
        val again = splice(first, write(9.0, 11.0, point(9.0, 40f), point(10.0, -80f), point(11.0, 40f)))
        assertEquals(curve(point(0.0, 0f), point(8.0, 0f), point(9.0, 40f), point(10.0, -80f), point(11.0, 40f), point(12.0, 0f), point(32.0, 0f)), again)
        // The whole passage written once more replaces everything the first round wrote there.
        val over = splice(again, write(8.0, 12.0, point(8.0, 0f), point(12.0, 0f)))
        assertEquals(curve(point(0.0, 0f), point(8.0, 0f), point(12.0, 0f), point(32.0, 0f)), over)
    }

    @Test
    fun aPlaceNeverHoldsThreePoints() {
        val old = curve(point(0.0, 0f), point(8.0, 80f))
        val spliced = splice(old, write(4.0, 8.0, point(4.0, -10f), point(4.0, -60f), point(8.0, 80f)))
        assertEquals(curve(point(0.0, 0f), point(4.0, 40f), point(4.0, -60f), point(8.0, 80f)), spliced, "the old value stands for the first of two points written at the start")
        assertTrue(spliced.holds(scale))
    }

    @Test
    fun aWriteKeepsItsOwnRules() {
        assertTrue(write(4.0, 8.0, point(4.0, 0f), point(8.0, 100f)).holds(scale))
        assertTrue(write(4.0, 4.0, point(4.0, 0f), point(4.0, 100f)).holds(scale), "a sudden change alone")
        assertTrue(write(0.0, 8.0, point(0.0, 0f)).holds(scale))
        val broken = mapOf(
            "no point" to write(4.0, 8.0),
            "the first point not at from" to write(4.0, 8.0, point(5.0, 0f)),
            "a point after to" to write(4.0, 8.0, point(4.0, 0f), point(9.0, 0f)),
            "a point that goes back" to write(4.0, 8.0, point(4.0, 0f), point(6.0, 0f), point(5.0, 0f)),
            "three points at one place" to write(4.0, 8.0, point(4.0, 0f), point(6.0, 1f), point(6.0, 2f), point(6.0, 3f)),
            "a value out of range" to write(4.0, 8.0, point(4.0, 101f)),
            "a value that is no number" to write(4.0, 8.0, point(4.0, Float.NaN)),
            "to before from" to write(8.0, 4.0, point(8.0, 0f)),
            "from before zero" to write(-1.0, 4.0, point(-1.0, 0f)),
            "a place that is no number" to write(Double.NaN, 4.0, point(Double.NaN, 0f)),
        )
        for ((what, write) in broken) assertFalse(write.holds(scale), what)
    }
}
