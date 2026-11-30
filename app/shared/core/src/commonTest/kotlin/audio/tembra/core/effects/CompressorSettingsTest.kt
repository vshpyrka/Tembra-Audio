package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The compressor's settings (feature 013, spec FR-028; data-model.md §1; contracts/effect-dsp.md "Settings", kind 3). */
class CompressorSettingsTest {

    private val four = TimeSignature.FourFour

    @Test
    fun aNewCompressorIsFourToOneAtMinusEighteen() {
        val settings = CompressorSettings()
        assertEquals(-18f, settings.thresholdDb)
        assertEquals(4f, settings.ratio)
        assertEquals(10f, settings.attackMs)
        assertEquals(150f, settings.releaseMs)
        assertEquals(6f, settings.kneeDb)
        assertEquals(0f, settings.makeupDb)
        assertEquals(EffectType.Compressor, settings.type)
        assertEquals(settings, EffectSettings.defaultOf(EffectType.Compressor))
    }

    @Test
    fun theValuesAreInTheParameterOrderOfTheContract() {
        // 0 threshold, 1 ratio, 2 attack, 3 release, 4 knee, 5 make-up
        assertContentEquals(floatArrayOf(-18f, 4f, 10f, 150f, 6f, 0f), CompressorSettings().values(four))
        val punchy = CompressorSettings(thresholdDb = -18f, ratio = 5f, attackMs = 30f, releaseMs = 80f, kneeDb = 3f, makeupDb = 4f)
        assertContentEquals(floatArrayOf(-18f, 5f, 30f, 80f, 3f, 4f), punchy.values(four))
        assertContentEquals(punchy.values(four), punchy.values(TimeSignature.SevenEight))
        assertEquals(EffectType.Compressor.parameters.size, punchy.values(four).size)
    }

    @Test
    fun clampedHoldsEveryValueInsideItsRange() {
        val wild = CompressorSettings(thresholdDb = -90f, ratio = 0.5f, attackMs = 0f, releaseMs = 5000f, kneeDb = -1f, makeupDb = 30f)
        assertEquals(CompressorSettings(thresholdDb = -60f, ratio = 1f, attackMs = 0.1f, releaseMs = 2000f, kneeDb = 0f, makeupDb = 24f), wild.clamped())
        val other = CompressorSettings(thresholdDb = 3f, ratio = 64f, attackMs = 900f, releaseMs = 1f, kneeDb = 40f, makeupDb = -6f)
        assertEquals(CompressorSettings(thresholdDb = 0f, ratio = 20f, attackMs = 200f, releaseMs = 10f, kneeDb = 24f, makeupDb = 0f), other.clamped())
        assertEquals(CompressorSettings(), CompressorSettings().clamped())
        assertEquals(CompressorSettings(), CompressorSettings(thresholdDb = Float.NaN, ratio = Float.NaN).clamped())
    }

    @Test
    fun inRangeTellsWhatTheDocumentMayHold() {
        assertTrue(CompressorSettings().inRange)
        assertTrue(CompressorSettings(thresholdDb = -60f, ratio = 1f, attackMs = 0.1f, releaseMs = 10f, kneeDb = 0f, makeupDb = 0f).inRange)
        assertTrue(CompressorSettings(thresholdDb = 0f, ratio = 20f, attackMs = 200f, releaseMs = 2000f, kneeDb = 24f, makeupDb = 24f).inRange)
        assertFalse(CompressorSettings(thresholdDb = 0.5f).inRange)
        assertFalse(CompressorSettings(ratio = 0.9f).inRange)
        assertFalse(CompressorSettings(attackMs = 0.05f).inRange)
        assertFalse(CompressorSettings(releaseMs = 2001f).inRange)
        assertFalse(CompressorSettings(kneeDb = 24.5f).inRange)
        assertFalse(CompressorSettings(makeupDb = -0.5f).inRange)
    }

    @Test
    fun theSettingsReadAndWriteTheirOwnValue() {
        val settings = CompressorSettings(thresholdDb = -24f, ratio = 3f, attackMs = 5f, releaseMs = 120f, kneeDb = 8f, makeupDb = 5f)
        assertEquals(listOf(-24f, 3f, 5f, 120f, 8f, 5f), EffectSettings.settingsOf(EffectType.Compressor).map { it.valueIn(settings) })
        assertEquals(settings.copy(thresholdDb = -30f), CompressorSettings.Threshold.withValue(settings, -30f))
        assertEquals(settings.copy(ratio = 8f), CompressorSettings.Ratio.withValue(settings, 8f))
        assertEquals(settings.copy(attackMs = 0.5f), CompressorSettings.Attack.withValue(settings, 0.5f))
        assertEquals(settings.copy(releaseMs = 60f), CompressorSettings.Release.withValue(settings, 60f))
        assertEquals(settings.copy(kneeDb = 0f), CompressorSettings.Knee.withValue(settings, 0f))
        assertEquals(settings.copy(makeupDb = 2f), CompressorSettings.Makeup.withValue(settings, 2f))
    }

    @Test
    fun theRangesLawsAndUnitsAreTheContracts() {
        assertEquals(-60f..0f, CompressorSettings.Threshold.range)
        assertEquals(1f..20f, CompressorSettings.Ratio.range)
        assertEquals(SettingLaw.RatioCubic, CompressorSettings.Ratio.law)
        assertEquals(SettingUnit.Ratio, CompressorSettings.Ratio.unit)
        assertEquals(0.1f..200f, CompressorSettings.Attack.range)
        assertEquals(SettingLaw.Logarithmic, CompressorSettings.Attack.law)
        assertEquals(SettingUnit.Milliseconds, CompressorSettings.Attack.unit)
        assertEquals(10f..2000f, CompressorSettings.Release.range)
        assertEquals(SettingLaw.Logarithmic, CompressorSettings.Release.law)
        assertEquals(0f..24f, CompressorSettings.Knee.range)
        assertEquals(SettingLaw.Linear, CompressorSettings.Knee.law)
        assertEquals(0f..24f, CompressorSettings.Makeup.range)
        assertEquals(SettingUnit.Decibel, CompressorSettings.Makeup.unit)
    }
}
