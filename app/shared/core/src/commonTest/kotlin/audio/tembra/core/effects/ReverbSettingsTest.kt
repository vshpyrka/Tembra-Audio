package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The reverb's settings (feature 013, spec FR-031; data-model.md §1; contracts/effect-dsp.md "Settings", kind 4). */
class ReverbSettingsTest {

    private val four = TimeSignature.FourFour

    @Test
    fun aNewReverbRingsForOnePointEightSeconds() {
        val settings = ReverbSettings()
        assertEquals(1.8f, settings.decaySeconds)
        assertEquals(20f, settings.preDelayMs)
        assertEquals(0.4f, settings.damping)
        assertEquals(0.25f, settings.mix)
        assertEquals(EffectType.Reverb, settings.type)
        assertEquals(settings, EffectSettings.defaultOf(EffectType.Reverb))
    }

    @Test
    fun theValuesAreInTheParameterOrderOfTheContract() {
        // 0 decay, 1 pre-delay, 2 damping, 3 mix
        assertContentEquals(floatArrayOf(1.8f, 20f, 0.4f, 0.25f), ReverbSettings().values(four))
        val plate = ReverbSettings(decaySeconds = 2.4f, preDelayMs = 35f, damping = 0.45f, mix = 0.38f)
        assertContentEquals(floatArrayOf(2.4f, 35f, 0.45f, 0.38f), plate.values(four))
        assertContentEquals(plate.values(four), plate.values(TimeSignature.SixEight))
        assertEquals(EffectType.Reverb.parameters.size, plate.values(four).size)
    }

    @Test
    fun clampedHoldsEveryValueInsideItsRange() {
        assertEquals(
            ReverbSettings(decaySeconds = 0.2f, preDelayMs = 200f, damping = 0f, mix = 1f),
            ReverbSettings(decaySeconds = 0.01f, preDelayMs = 900f, damping = -1f, mix = 2f).clamped(),
        )
        assertEquals(
            ReverbSettings(decaySeconds = 10f, preDelayMs = 0f, damping = 1f, mix = 0f),
            ReverbSettings(decaySeconds = 60f, preDelayMs = -5f, damping = 1.5f, mix = -0.5f).clamped(),
        )
        assertEquals(ReverbSettings(), ReverbSettings().clamped())
        assertEquals(ReverbSettings(), ReverbSettings(decaySeconds = Float.NaN, mix = Float.NaN).clamped())
    }

    @Test
    fun inRangeTellsWhatTheDocumentMayHold() {
        assertTrue(ReverbSettings().inRange)
        assertTrue(ReverbSettings(decaySeconds = 0.2f, preDelayMs = 0f, damping = 0f, mix = 0f).inRange)
        assertTrue(ReverbSettings(decaySeconds = 10f, preDelayMs = 200f, damping = 1f, mix = 1f).inRange)
        assertFalse(ReverbSettings(decaySeconds = 0.19f).inRange)
        assertFalse(ReverbSettings(preDelayMs = 200.5f).inRange)
        assertFalse(ReverbSettings(damping = 1.01f).inRange)
        assertFalse(ReverbSettings(mix = -0.01f).inRange)
    }

    @Test
    fun theSettingsReadAndWriteTheirOwnValue() {
        val settings = ReverbSettings(decaySeconds = 4.5f, preDelayMs = 40f, damping = 0.35f, mix = 0.3f)
        assertEquals(listOf(4.5f, 40f, 0.35f, 0.3f), EffectSettings.settingsOf(EffectType.Reverb).map { it.valueIn(settings) })
        assertEquals(settings.copy(decaySeconds = 8f), ReverbSettings.Decay.withValue(settings, 8f))
        assertEquals(settings.copy(preDelayMs = 80f), ReverbSettings.PreDelay.withValue(settings, 80f))
        assertEquals(settings.copy(damping = 0.15f), ReverbSettings.Damping.withValue(settings, 0.15f))
        assertEquals(settings.copy(mix = 0.5f), ReverbSettings.Mix.withValue(settings, 0.5f))
    }

    @Test
    fun theRangesLawsAndUnitsAreTheContracts() {
        assertEquals(0.2f..10f, ReverbSettings.Decay.range)
        assertEquals(SettingLaw.Logarithmic, ReverbSettings.Decay.law)
        assertEquals(SettingUnit.Seconds, ReverbSettings.Decay.unit)
        assertEquals(0f..200f, ReverbSettings.PreDelay.range)
        assertEquals(SettingLaw.Linear, ReverbSettings.PreDelay.law)
        assertEquals(SettingUnit.Milliseconds, ReverbSettings.PreDelay.unit)
        assertEquals(0f..1f, ReverbSettings.Damping.range)
        assertEquals(SettingUnit.Percent, ReverbSettings.Damping.unit)
        assertEquals(0f..1f, ReverbSettings.Mix.range)
    }
}
