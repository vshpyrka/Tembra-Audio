package audio.tembra.core.automation

import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.project.Beats
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A curve, its points and its rules (feature 015, spec FR-001, FR-020, FR-026; data-model.md §1.3), and its value at a
 * place (contracts/automation-sound-and-timing.md §1).
 */
class AutomationCurveTest {

    private fun point(beats: Double, value: Float, bend: Bend? = null) = AutomationPoint(Beats(beats), value, bend)

    private fun curve(vararg points: AutomationPoint, on: Boolean = true) = AutomationCurve(on, points.toList().toPersistentList())

    private val pan = curve(point(4.0, -50f), point(8.0, 50f, Bend(0.25f, 1f)), point(8.0, -20f), point(12.0, 80f))

    // --- The rules (data-model §1.3) ----------------------------------------------------------------------------------

    @Test
    fun aCurveHoldsAtLeastOnePoint() {
        val empty = AutomationCurve(on = true, points = persistentListOf())
        assertFalse(empty.holds(PanScale))
        assertNull(empty.clamped(PanScale), "a curve without points is no curve")
        assertEquals(0f, empty.valueAt(Beats(4.0), PanScale), "and never throws: it reads as the setting's default")
        assertTrue(curve(point(0.0, 0f)).holds(PanScale))
    }

    @Test
    fun aCurveHoldsAtMostFourThousandPoints() {
        assertEquals(4_000, AutomationCurve.MAX_POINTS)
        fun of(count: Int): PersistentList<AutomationPoint> = List(count) { point(it.toDouble(), 0f) }.toPersistentList()
        assertTrue(AutomationCurve(true, of(4_000)).holds(PanScale))
        assertFalse(AutomationCurve(true, of(4_001)).holds(PanScale))
    }

    @Test
    fun placesNeverDecrease() {
        assertTrue(curve(point(1.0, 0f), point(1.0, 10f), point(2.0, 0f)).holds(PanScale))
        assertFalse(curve(point(2.0, 0f), point(1.0, 10f)).holds(PanScale))
    }

    @Test
    fun atMostTwoPointsShareAPlace() {
        assertTrue(curve(point(1.0, 0f), point(1.0, 10f)).holds(PanScale))
        assertFalse(curve(point(1.0, 0f), point(1.0, 10f), point(1.0, 20f)).holds(PanScale))
    }

    @Test
    fun aPlaceIsAtOrAfterZero() {
        assertTrue(curve(point(0.0, 0f)).holds(PanScale))
        assertFalse(curve(point(-0.25, 0f), point(1.0, 0f)).holds(PanScale))
        assertFalse(curve(point(Double.NaN, 0f)).holds(PanScale))
    }

    /** Skill review of Phase 2, finding 1: the engine refuses a table with a place that is not finite, so no curve holds one. */
    @Test
    fun aPlaceIsFinite() {
        assertFalse(curve(point(Double.POSITIVE_INFINITY, 0f)).holds(PanScale))
        assertFalse(curve(point(0.0, 0f), point(Double.POSITIVE_INFINITY, 10f)).holds(PanScale))
        assertTrue(curve(point(0.0, 0f), point(Double.MAX_VALUE, 10f)).holds(PanScale), "the largest number is a place")
    }

    @Test
    fun everyValueLiesInItsSettingsRange() {
        assertTrue(curve(point(0.0, -100f), point(1.0, 100f)).holds(PanScale))
        assertFalse(curve(point(0.0, -100.5f)).holds(PanScale))
        assertFalse(curve(point(0.0, Float.NaN)).holds(PanScale))
        assertTrue(curve(point(0.0, Float.NEGATIVE_INFINITY), point(1.0, 6f)).holds(VolumeScale), "silence is a volume")
        assertFalse(curve(point(0.0, 6.5f)).holds(VolumeScale))
        assertFalse(curve(point(0.0, 100f)).holds(EffectSettingScale.of(EqSettings.gain(1))))
    }

    @Test
    fun theLastPointHasNoBend() {
        assertTrue(curve(point(0.0, 0f, Bend(0f, 1f)), point(1.0, 10f)).holds(PanScale))
        assertFalse(curve(point(0.0, 0f), point(1.0, 10f, Bend(0f, 1f))).holds(PanScale))
    }

    @Test
    fun whatADocumentHoldsIsReadForgivingly() {
        // data-model §1.7: a value outside its range is held to it, a point that goes back in place and a third
        // point at one place are dropped, the last point loses its bend, points beyond 4 000 are dropped from the end.
        val read = curve(
            point(1.0, -250f),
            point(2.0, 20f),
            point(1.5, 30f),
            point(2.0, 40f),
            point(2.0, 50f),
            point(3.0, 700f, Bend(0f, 1f)),
        ).clamped(PanScale)
        assertEquals(curve(point(1.0, -100f), point(2.0, 20f), point(2.0, 40f), point(3.0, 100f)), read)
        assertTrue(checkNotNull(read).holds(PanScale))

        val long = checkNotNull(AutomationCurve(false, List(4_100) { point(it.toDouble(), 0f) }.toPersistentList()).clamped(PanScale))
        assertEquals(4_000, long.points.size)
        assertEquals(Beats(3_999.0), long.points.last().beats)
        assertFalse(long.on, "the switch is kept")

        assertEquals(curve(point(0.0, 5f), point(2.0, 9f)), curve(point(-3.0, 5f), point(2.0, 9f)).clamped(PanScale), "a place before zero is zero")
        assertEquals(curve(point(2.0, 9f)), curve(point(1.0, Float.NaN), point(Double.NaN, 5f), point(2.0, 9f)).clamped(PanScale), "no number, no point")
        assertNull(curve(point(1.0, Float.NaN)).clamped(PanScale))
        assertEquals(curve(point(2.0, 9f)), curve(point(2.0, 9f), point(Double.POSITIVE_INFINITY, 5f)).clamped(PanScale), "no finite place, no point")
        assertNull(curve(point(Double.POSITIVE_INFINITY, 5f)).clamped(PanScale))
        assertEquals(curve(point(1.0, 5f), point(2.0, 9f)), curve(point(1.0, 5f, Bend.Straight), point(2.0, 9f)).clamped(PanScale), "straight is no bend")
        val sound = curve(point(1.0, -6f), point(2.0, 0f))
        assertTrue(sound.clamped(VolumeScale) === sound, "a curve that holds is returned as it is")
    }

    // --- The value at a place (contracts/automation-sound-and-timing.md §1) --------------------------------------------

    @Test
    fun beforeTheFirstPointTheValueIsTheFirstAndAtOrAfterTheLastTheLast() {
        for (place in listOf(0.0, 1.5, 3.999)) {
            assertEquals(-50f, pan.valueAt(Beats(place), PanScale))
            assertEquals(-50f, pan.valueBefore(Beats(place), PanScale))
        }
        for (place in listOf(12.0, 12.001, 4000.0)) assertEquals(80f, pan.valueAt(Beats(place), PanScale))
        assertEquals(80f, pan.valueBefore(Beats(12.5), PanScale))
    }

    @Test
    fun atAPointTheValueIsThePoints() {
        assertEquals(-50f, pan.valueAt(Beats(4.0), PanScale))
        assertEquals(80f, pan.valueAt(Beats(12.0), PanScale))
    }

    @Test
    fun ofTwoPointsAtOnePlaceTheLaterOneCounts() {
        assertEquals(-20f, pan.valueAt(Beats(8.0), PanScale))
    }

    @Test
    fun valueBeforeDiffersOnlyAtASuddenChange() {
        assertEquals(50f, pan.valueBefore(Beats(8.0), PanScale))
        for (place in listOf(0.0, 4.0, 5.0, 7.9, 8.1, 10.0, 12.0, 13.0)) {
            assertEquals(pan.valueAt(Beats(place), PanScale), pan.valueBefore(Beats(place), PanScale), "at $place")
        }
        val ends = curve(point(1.0, 0f), point(3.0, 10f), point(3.0, 40f))
        assertEquals(40f, ends.valueAt(Beats(3.0), PanScale))
        assertEquals(10f, ends.valueBefore(Beats(3.0), PanScale), "a sudden change at the last place")
    }

    @Test
    fun aStraightStretchIsEvenInTravel() {
        assertEquals(-25f, pan.valueAt(Beats(5.0), PanScale), 1e-3f)
        assertEquals(0f, pan.valueAt(Beats(6.0), PanScale), 1e-3f)
        val frequency = EffectSettingScale.of(EqSettings.frequency(0))
        val sweep = curve(point(0.0, 20f), point(3.0, 20_000f))
        assertEquals(200f, sweep.valueAt(Beats(1.0), frequency), 0.05f) // a decade a beat
        assertEquals(2_000f, sweep.valueAt(Beats(2.0), frequency), 0.5f)
        val fade = curve(point(0.0, 0f), point(4.0, -12f)) // the fader's travel 0.7 to 0.5
        assertEquals(-6f, fade.valueAt(Beats(2.0), VolumeScale), 1e-3f)
    }

    @Test
    fun aBentStretchFollowsItsSegment() {
        val slow = curve(point(0.0, 0f, Bend(0.5f, 0f)), point(1.0, 100f))
        val fast = curve(point(0.0, 0f, Bend(0.5f, 1f)), point(1.0, 100f))
        for (step in 0..32) {
            val p = step / 32.0
            // Travel 0.5…1 of the pan: s = p² at one end of the handle, 2p − p² at the other.
            assertEquals((100.0 * p * p).toFloat(), slow.valueAt(Beats(p), PanScale), 0.02f)
            assertEquals((100.0 * (2.0 * p - p * p)).toFloat(), fast.valueAt(Beats(p), PanScale), 0.02f)
        }
    }

    @Test
    fun aStretchBetweenEqualValuesIsThatValueWhateverTheBend() {
        val ratio = EffectSettingScale.of(CompressorSettings.Ratio)
        for (row in AutomationFixtures.heights) {
            val flat = curve(point(0.0, 3.3f, Bend(row.x, row.y)), point(4.0, 3.3f))
            for (step in 0..32) assertEquals(3.3f, flat.valueAt(Beats(step / 8.0), ratio))
        }
    }

    @Test
    fun aValueAtRestIsBitForBitTheStoredNumber() {
        // 0.1 does not survive a trip through every law's travel and back; the stored number must.
        val cases = listOf(
            PanScale to 0.1f,
            EffectSettingScale.of(EqSettings.frequency(1)) to 440.1f,
            EffectSettingScale.of(CompressorSettings.Ratio) to 4.1f,
            VolumeScale to -6.1f,
        )
        for ((scale, value) in cases) {
            val rests = curve(point(1.0, value), point(2.0, value), point(3.0, scale.range.endInclusive))
            for (place in listOf(0.0, 1.0, 1.5, 2.0)) {
                assertEquals(value.toRawBits(), rests.valueAt(Beats(place), scale).toRawBits(), "$scale at $place")
                assertEquals(value.toRawBits(), rests.valueBefore(Beats(place), scale).toRawBits(), "$scale before $place")
            }
            assertEquals(scale.range.endInclusive, rests.valueAt(Beats(3.0), scale))
        }
    }

    @Test
    fun aCurveOfOnePointIsThatValueEverywhere() {
        val one = curve(point(4.0, -12f))
        for (place in listOf(0.0, 4.0, 9.0)) {
            assertEquals(-12f, one.valueAt(Beats(place), VolumeScale))
            assertEquals(-12f, one.valueBefore(Beats(place), VolumeScale))
        }
    }

    @Test
    fun aFadeFromSilenceIsSilentBelowTheFadersLastKnot() {
        val fade = curve(point(0.0, Float.NEGATIVE_INFINITY), point(7.0, 0f)) // travel 0 to 0.7: a tenth a beat
        assertEquals(Float.NEGATIVE_INFINITY, fade.valueAt(Beats(0.1), VolumeScale))
        assertEquals(-60f, fade.valueAt(Beats(0.2), VolumeScale), 0.01f)
        assertEquals(-40f, fade.valueAt(Beats(2.0), VolumeScale), 0.01f)
        assertEquals(-12f, fade.valueAt(Beats(5.0), VolumeScale), 0.01f)
    }

    @Test
    fun aPointKeepsItsPlaceValueAndBend() {
        val bent = point(2.5, -6f, Bend(0.25f, 1f))
        assertEquals(Beats(2.5), bent.beats)
        assertEquals(-6f, bent.value)
        assertEquals(Bend(0.25f, 1f), bent.bend)
        assertNull(point(2.5, -6f).bend, "no bend is straight")
    }
}
