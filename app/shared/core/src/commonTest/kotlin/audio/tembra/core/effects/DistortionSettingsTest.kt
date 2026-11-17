package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The distortion's settings (feature 013, spec FR-021; data-model.md §1; contracts/effect-dsp.md "Settings", kind 1). */
class DistortionSettingsTest {

    private val four = TimeSignature.FourFour

    @Test
    fun aNewDistortionIsATubeAtThirtyFivePercent() {
        val settings = DistortionSettings()
        assertEquals(DistortionCharacter.Tube, settings.character)
        assertEquals(0.35f, settings.drive)
        assertEquals(8000f, settings.toneHz)
        assertEquals(1f, settings.mix)
        assertEquals(0f, settings.outputDb)
        assertEquals(EffectType.Distortion, settings.type)
        assertEquals(settings, EffectSettings.defaultOf(EffectType.Distortion))
    }

    @Test
    fun theValuesAreInTheParameterOrderOfTheContract() {
        // 0 character, 1 drive, 2 tone, 3 mix, 4 output
        assertContentEquals(floatArrayOf(0f, 0.35f, 8000f, 1f, 0f), DistortionSettings().values(four))
        val crunch = DistortionSettings(character = DistortionCharacter.Clip, drive = 0.75f, toneHz = 9000f, mix = 0.5f, outputDb = -3f)
        assertContentEquals(floatArrayOf(2f, 0.75f, 9000f, 0.5f, -3f), crunch.values(four))
        assertEquals(1f, DistortionSettings(character = DistortionCharacter.Tape).values(four)[0])
        assertEquals(EffectType.Distortion.parameters.size, DistortionSettings().values(four).size)
    }

    @Test
    fun theSignatureDoesNotChangeTheValues() {
        assertContentEquals(DistortionSettings().values(four), DistortionSettings().values(TimeSignature.SixEight))
    }

    @Test
    fun clampedHoldsEveryValueInsideItsRange() {
        val wild = DistortionSettings(character = DistortionCharacter.Tape, drive = 1.4f, toneHz = 120f, mix = -0.2f, outputDb = 40f)
        assertEquals(DistortionSettings(character = DistortionCharacter.Tape, drive = 1f, toneHz = 500f, mix = 0f, outputDb = 12f), wild.clamped())
        assertEquals(DistortionSettings(toneHz = 20_000f, outputDb = -24f), DistortionSettings(toneHz = 96_000f, outputDb = -80f).clamped())
        assertEquals(DistortionSettings(), DistortionSettings().clamped())
    }

    @Test
    fun aValueThatIsNotANumberClampsToItsDefault() {
        assertEquals(DistortionSettings(), DistortionSettings(drive = Float.NaN, toneHz = Float.NaN, mix = Float.NaN, outputDb = Float.NaN).clamped())
    }

    @Test
    fun inRangeTellsWhatTheDocumentMayHold() {
        assertTrue(DistortionSettings().inRange)
        assertTrue(DistortionSettings(drive = 0f, toneHz = 500f, mix = 0f, outputDb = -24f).inRange)
        assertTrue(DistortionSettings(drive = 1f, toneHz = 20_000f, mix = 1f, outputDb = 12f).inRange)
        assertFalse(DistortionSettings(drive = 1.01f).inRange)
        assertFalse(DistortionSettings(toneHz = 499f).inRange)
        assertFalse(DistortionSettings(mix = -0.01f).inRange)
        assertFalse(DistortionSettings(outputDb = 12.5f).inRange)
        assertFalse(DistortionSettings(drive = Float.NaN).inRange)
    }

    @Test
    fun noValueThrows() {
        val absurd = DistortionSettings(drive = Float.POSITIVE_INFINITY, toneHz = -1f, mix = Float.NaN, outputDb = Float.NEGATIVE_INFINITY)
        assertEquals(5, absurd.values(four).size)
        assertFalse(absurd.inRange)
        assertTrue(absurd.clamped().inRange)
    }

    @Test
    fun theSettingsReadAndWriteTheirOwnValue() {
        val settings = DistortionSettings(drive = 0.6f, toneHz = 6500f, mix = 0.8f, outputDb = -2f)
        assertEquals(0.6f, DistortionSettings.Drive.valueIn(settings))
        assertEquals(6500f, DistortionSettings.Tone.valueIn(settings))
        assertEquals(0.8f, DistortionSettings.Mix.valueIn(settings))
        assertEquals(-2f, DistortionSettings.Output.valueIn(settings))
        assertEquals(settings.copy(drive = 0.1f), DistortionSettings.Drive.withValue(settings, 0.1f))
        assertEquals(settings.copy(toneHz = 12_000f), DistortionSettings.Tone.withValue(settings, 12_000f))
        assertEquals(settings.copy(mix = 0.25f), DistortionSettings.Mix.withValue(settings, 0.25f))
        assertEquals(settings.copy(outputDb = 3.5f), DistortionSettings.Output.withValue(settings, 3.5f))
    }

    @Test
    fun theRangesAndUnitsAreTheContracts() {
        assertEquals(0f..1f, DistortionSettings.Drive.range)
        assertEquals(SettingUnit.Percent, DistortionSettings.Drive.unit)
        assertEquals(500f..20_000f, DistortionSettings.Tone.range)
        assertEquals(SettingUnit.Hertz, DistortionSettings.Tone.unit)
        assertEquals(SettingLaw.Logarithmic, DistortionSettings.Tone.law)
        assertEquals(0f..1f, DistortionSettings.Mix.range)
        assertEquals(-24f..12f, DistortionSettings.Output.range)
        assertEquals(SettingUnit.Decibel, DistortionSettings.Output.unit)
        assertEquals(listOf(DistortionCharacter.Tube, DistortionCharacter.Tape, DistortionCharacter.Clip), DistortionCharacter.entries.toList())
    }
}
