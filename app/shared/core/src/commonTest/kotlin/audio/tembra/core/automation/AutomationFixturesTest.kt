package audio.tembra.core.automation

import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.project.Beats
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Kotlin's value of a curve at a place against the oracle's (feature 015, research R4;
 * contracts/automation-sound-and-timing.md §5): every probe of the generated fixtures to a ten-thousandth of the
 * travel, and bit for bit where the value is a point's stored number.
 */
class AutomationFixturesTest {

    /** The scale a fixture's law and range stand for: the real setting with that law and that range. */
    private fun scaleOf(case: AutomationFixtures.CurveCase): SettingScale {
        val scale = when (case.law) {
            0 -> PanScale
            1 -> EffectSettingScale.of(EqSettings.frequency(0))
            2 -> EffectSettingScale.of(CompressorSettings.Ratio)
            3 -> VolumeScale
            else -> error("No law ${case.law}")
        }
        assertEquals(TravelLaw.entries[case.law], scale.law, case.name)
        if (scale.law != TravelLaw.Fader) {
            assertEquals(case.low, scale.range.start, case.name)
            assertEquals(case.high, scale.range.endInclusive, case.name)
        }
        return scale
    }

    private fun curveOf(case: AutomationFixtures.CurveCase): AutomationCurve = AutomationCurve(
        on = true,
        points = case.points.mapIndexed { index, row ->
            val bend = Bend(row.bendX, row.bendY)
            AutomationPoint(Beats(row.beats), row.value, bend.takeIf { it != Bend.Straight && index < case.points.lastIndex })
        }.toPersistentList(),
    )

    @Test
    fun theFixturesHoldWhatTheContractNames() {
        val cases = AutomationFixtures.curves
        for (law in 0..3) {
            val ofLaw = cases.filter { it.law == law }
            assertEquals(11, ofLaw.count { it.kind == "bend" }, "law $law")
            assertTrue(ofLaw.count { it.kind == "straight" } >= 2, "law $law")
            assertEquals(1, ofLaw.count { it.kind == "shape" }, "law $law")
            for (case in ofLaw.filter { it.kind != "shape" }) assertEquals(33, case.probes.size, case.name)
        }
        assertEquals(11, AutomationFixtures.heights.size)
        assertEquals(99, AutomationFixtures.splits.size)
        assertEquals(77, AutomationFixtures.moulds.size)
    }

    @Test
    fun everyFixtureCurveIsOneTheDocumentMayHold() {
        for (case in AutomationFixtures.curves) assertTrue(curveOf(case).holds(scaleOf(case)), case.name)
    }

    @Test
    fun aPointsTravelIsTheScales() {
        for (case in AutomationFixtures.curves) {
            val scale = scaleOf(case)
            for (row in case.points) assertEquals(row.travel, scale.travelOf(row.value), TRAVEL, "${case.name} at ${row.beats}")
        }
    }

    @Test
    fun theValueAtEveryProbeIsTheOracles() {
        var asked = 0
        for (case in AutomationFixtures.curves) {
            val scale = scaleOf(case)
            val curve = curveOf(case)
            for (probe in case.probes) {
                assertValue(probe.value, probe.rest, curve.valueAt(Beats(probe.beats), scale), scale, "${case.name} at ${probe.beats}")
                asked++
            }
        }
        assertTrue(asked > 2_000, "the fixtures ask $asked places")
    }

    @Test
    fun theValueBeforeEveryProbeIsTheOracles() {
        var jumps = 0
        for (case in AutomationFixtures.curves) {
            val scale = scaleOf(case)
            val curve = curveOf(case)
            for (probe in case.probes) {
                // Just before a place the value rests wherever the value at it does, and at a sudden change.
                val rests = probe.rest || probe.before != probe.value
                assertValue(probe.before, rests, curve.valueBefore(Beats(probe.beats), scale), scale, "${case.name} before ${probe.beats}")
                if (probe.before != probe.value) jumps++
            }
        }
        assertEquals(4, jumps, "one sudden change for each law")
    }

    private fun assertValue(expected: Float, rest: Boolean, actual: Float, scale: SettingScale, message: String) {
        if (rest) {
            assertEquals(expected.toRawBits(), actual.toRawBits(), "$message: a value at rest is the stored number ($expected, was $actual)")
            return
        }
        if (expected == Float.NEGATIVE_INFINITY) {
            assertEquals(expected, actual, "$message: silence")
            return
        }
        val difference = abs(scale.travelOf(expected) - scale.travelOf(actual))
        assertTrue(difference <= TRAVEL, "$message: expected $expected, was $actual, $difference of the travel apart")
        assertTrue(actual in scale.range, "$message: $actual leaves the range")
    }

    private companion object {
        const val TRAVEL = 1e-4f
    }
}
