package audio.tembra.core.effects

import kotlinx.serialization.json.JsonObject
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * One description per continuous setting drives its knob, its key steps and its readout (feature 013, spec FR-019;
 * contracts/effect-dsp.md "Settings", the column "Law").
 */
class EffectSettingTest {

    private val everySetting: List<EffectSetting> = EffectType.entries.flatMap { EffectSettings.settingsOf(it) }

    private fun assertNear(expected: Float, actual: Float, within: Float = 1e-4f, message: String? = null) {
        assertTrue(abs(expected - actual) <= within, "${message ?: "value"}: expected $expected within $within, was $actual")
    }

    // --- Laws --------------------------------------------------------------------------------------------------------

    @Test
    fun aLinearSettingTravelsInEqualParts() {
        val output = DistortionSettings.Output  // −24…+12 dB
        assertEquals(SettingLaw.Linear, output.law)
        assertEquals(0f, output.travelOf(-24f))
        assertEquals(1f, output.travelOf(12f))
        assertNear(0.5f, output.travelOf(-6f))
        assertNear(-6f, output.valueOf(0.5f))
        assertEquals(-24f, output.valueOf(0f))
        assertEquals(12f, output.valueOf(1f))
    }

    @Test
    fun aLogarithmicSettingGivesEveryDoublingTheSameTravel() {
        val tone = DistortionSettings.Tone  // 500 Hz…20 kHz
        assertEquals(SettingLaw.Logarithmic, tone.law)
        assertEquals(500f, tone.valueOf(0f))
        assertEquals(20_000f, tone.valueOf(1f))
        assertNear(sqrt(500f * 20_000f), tone.valueOf(0.5f), within = 0.5f)
        val octave = tone.travelOf(2000f) - tone.travelOf(1000f)
        assertNear(octave, tone.travelOf(8000f) - tone.travelOf(4000f))
        assertNear(octave, tone.travelOf(1000f) - tone.travelOf(500f))
    }

    @Test
    fun theRatioIsOnePlusNineteenTimesTheCubeOfTheTravel() {
        val ratio = CompressorSettings.Ratio
        assertEquals(SettingLaw.RatioCubic, ratio.law)
        assertEquals(1f, ratio.valueOf(0f))
        assertEquals(20f, ratio.valueOf(1f))
        for (u in listOf(0.1f, 0.25f, 0.5f, 0.75f, 0.9f)) assertNear(1f + 19f * u * u * u, ratio.valueOf(u), message = "ratio at $u")
        assertNear((3f / 19f).pow(1f / 3f), ratio.travelOf(4f))
        // Fine at the low end: the first half of the travel covers 1:1 to 3.4:1.
        assertNear(3.375f, ratio.valueOf(0.5f))
    }

    @Test
    fun theLawsThemselvesMapARangeToTheTravel() {
        assertNear(0.25f, SettingLaw.Linear.travelOf(5f, 0f..20f))
        assertNear(5f, SettingLaw.Linear.valueAt(0.25f, 0f..20f))
        assertNear(0.5f, SettingLaw.Logarithmic.travelOf(100f, 10f..1000f))
        assertNear(100f, SettingLaw.Logarithmic.valueAt(0.5f, 10f..1000f), within = 1e-3f)
        assertNear(0.5f, SettingLaw.RatioCubic.travelOf(3.375f, 1f..20f))
        assertNear(3.375f, SettingLaw.RatioCubic.valueAt(0.5f, 1f..20f))
    }

    @Test
    fun travelAndValueAreInversesForEverySetting() {
        for (setting in everySetting) {
            for (step in 0..100) {
                val travel = step / 100f
                assertNear(travel, setting.travelOf(setting.valueOf(travel)), message = "${setting.id} at $travel")
            }
        }
    }

    @Test
    fun aValueOrATravelOutsideTheRangeIsHeldAtItsEnd() {
        for (setting in everySetting) {
            assertEquals(0f, setting.travelOf(setting.range.start - 1000f), setting.id)
            assertEquals(1f, setting.travelOf(setting.range.endInclusive + 1000f), setting.id)
            assertEquals(setting.range.start, setting.valueOf(-0.5f), setting.id)
            assertEquals(setting.range.endInclusive, setting.valueOf(1.5f), setting.id)
            assertTrue(setting.default in setting.range, setting.id)
        }
    }

    // --- Steps and pages (spec FR-019) -------------------------------------------------------------------------------

    @Test
    fun aDecibelValueStepsByHalfADecibelAndPagesBySix() {
        val threshold = CompressorSettings.Threshold
        assertNear(-17.5f, threshold.step(-18f))
        assertNear(-19f, threshold.step(-18f, steps = -2))
        assertNear(-12f, threshold.page(-18f))
        assertNear(-24f, threshold.page(-18f, pages = -1))
        assertNear(4.5f, EqSettings.gain(2).step(4f))
        assertNear(6.5f, CompressorSettings.Knee.step(6f))
    }

    @Test
    fun aPercentageStepsByOnePercentAndPagesByTen() {
        assertNear(0.36f, DistortionSettings.Drive.step(0.35f), within = 1e-6f)
        assertNear(0.34f, DistortionSettings.Drive.step(0.35f, steps = -1), within = 1e-6f)
        assertNear(0.45f, DistortionSettings.Drive.page(0.35f), within = 1e-6f)
        // One percent is a hundredth of full scale also where the range ends at 95 %.
        assertNear(0.36f, DelaySettings.Feedback.step(0.35f), within = 1e-6f)
        assertNear(0.45f, DelaySettings.Feedback.page(0.35f), within = 1e-6f)
    }

    @Test
    fun aFrequencyStepsByASemitoneAndPagesByAnOctave() {
        val tone = DistortionSettings.Tone
        assertNear(1000f * 2f.pow(1f / 12f), tone.step(1000f), within = 0.01f)
        assertNear(1000f / 2f.pow(1f / 12f), tone.step(1000f, steps = -1), within = 0.01f)
        assertNear(2000f, tone.page(1000f), within = 0.01f)
        assertNear(200f, EqSettings.frequency(1).page(400f, pages = -1), within = 0.01f)
        var twelve = 440f
        repeat(12) { twelve = EqSettings.frequency(0).step(twelve) }
        assertNear(880f, twelve, within = 0.01f)
    }

    @Test
    fun timesRatiosAndWidthsStepByAHundredthOfTheTravelAndPageByATenth() {
        val cases = listOf(
            CompressorSettings.Attack to 10f,
            CompressorSettings.Release to 150f,
            CompressorSettings.Ratio to 4f,
            ReverbSettings.Decay to 1.8f,
            ReverbSettings.PreDelay to 20f,
            DelaySettings.Time to 350f,
            EqSettings.width(1) to 1f,
        )
        for ((setting, value) in cases) {
            val travel = setting.travelOf(value)
            assertNear(travel + 0.01f, setting.travelOf(setting.step(value)), message = "${setting.id} step")
            assertNear(travel - 0.01f, setting.travelOf(setting.step(value, steps = -1)), message = "${setting.id} step back")
            assertNear(travel + 0.1f, setting.travelOf(setting.page(value)), message = "${setting.id} page")
            assertNear(travel - 0.1f, setting.travelOf(setting.page(value, pages = -1)), message = "${setting.id} page back")
        }
        assertNear(22f, ReverbSettings.PreDelay.step(20f))
        assertNear(40f, ReverbSettings.PreDelay.page(20f))
    }

    @Test
    fun stepsAndPagesStopAtTheEndsOfTheRange() {
        for (setting in everySetting) {
            assertEquals(setting.range.endInclusive, setting.step(setting.range.endInclusive), setting.id)
            assertEquals(setting.range.start, setting.step(setting.range.start, steps = -1), setting.id)
            assertEquals(setting.range.endInclusive, setting.page(setting.range.endInclusive, pages = 3), setting.id)
            assertEquals(setting.range.start, setting.page(setting.range.start, pages = -3), setting.id)
        }
        assertEquals(20_000f, DistortionSettings.Tone.page(15_000f))
        assertEquals(0f, CompressorSettings.Threshold.page(-2f))
    }

    // --- Readouts (spec FR-019) --------------------------------------------------------------------------------------

    @Test
    fun frequenciesReadInHertzAndKilohertz() {
        val frequency = EqSettings.frequency(2)
        assertEquals("450 Hz", frequency.format(450f))
        assertEquals("3.2 kHz", frequency.format(3200f))
        assertEquals("20 Hz", frequency.format(20f))
        assertEquals("21 Hz", frequency.format(20.6f))
        assertEquals("1 kHz", frequency.format(999.6f))
        assertEquals("2.5 kHz", frequency.format(2500f))
        assertEquals("8 kHz", frequency.format(8000f))
        assertEquals("12.3 kHz", frequency.format(12_345f))
        assertEquals("20 kHz", frequency.format(20_000f))
    }

    @Test
    fun timesReadInMillisecondsAndSeconds() {
        assertEquals("12 ms", CompressorSettings.Attack.format(12f))
        assertEquals("0.5 ms", CompressorSettings.Attack.format(0.5f))
        assertEquals("0.1 ms", CompressorSettings.Attack.format(0.1f))
        assertEquals("5 ms", CompressorSettings.Attack.format(5f))
        assertEquals("10 ms", CompressorSettings.Attack.format(9.96f))
        assertEquals("150 ms", CompressorSettings.Release.format(150f))
        assertEquals("2000 ms", CompressorSettings.Release.format(2000f))
        assertEquals("20 ms", ReverbSettings.PreDelay.format(20f))
        assertEquals("0 ms", ReverbSettings.PreDelay.format(0f))
        assertEquals("350 ms", DelaySettings.Time.format(350f))
        assertEquals("2.4 s", ReverbSettings.Decay.format(2.4f))
        assertEquals("1.8 s", ReverbSettings.Decay.format(1.8f))
        assertEquals("0.5 s", ReverbSettings.Decay.format(0.5f))
        assertEquals("10 s", ReverbSettings.Decay.format(10f))
    }

    @Test
    fun decibelsReadAsTheGainReadoutDoesWithASignAndTheTrueMinus() {
        assertEquals("+4.2dB", EqSettings.gain(0).format(4.2f))
        assertEquals("−3.1dB", EqSettings.gain(0).format(-3.1f))
        assertEquals("+0.0dB", EqSettings.gain(0).format(0f))
        assertEquals("+0.0dB", EqSettings.gain(0).format(-0.04f))
        assertEquals("−18.0dB", CompressorSettings.Threshold.format(-18f))
        assertEquals("+12.0dB", DistortionSettings.Output.format(12f))
        assertEquals("+6.0dB", CompressorSettings.Knee.format(6f))
    }

    @Test
    fun ratiosReadAgainstOne() {
        assertEquals("4:1", CompressorSettings.Ratio.format(4f))
        assertEquals("2.5:1", CompressorSettings.Ratio.format(2.5f))
        assertEquals("1:1", CompressorSettings.Ratio.format(1f))
        assertEquals("20:1", CompressorSettings.Ratio.format(20f))
        assertEquals("3.4:1", CompressorSettings.Ratio.format(3.375f))
    }

    @Test
    fun percentagesReadAsTheMasterVolumeDoes() {
        assertEquals("64 %", DistortionSettings.Drive.format(0.64f))
        assertEquals("0 %", DistortionSettings.Mix.format(0f))
        assertEquals("100 %", DistortionSettings.Mix.format(1f))
        assertEquals("35 %", DelaySettings.Feedback.format(0.35f))
        assertEquals("95 %", DelaySettings.Feedback.format(0.95f))
    }

    /** Spec FR-066: what a screen reader is given. A level and a ratio are written for the ear; the rest is said as it reads. */
    @Test
    fun aValueIsSaidWithItsUnitApartAndARatioAsToOne() {
        assertEquals("+4.2 dB", EqSettings.gain(2).words(4.2f))
        assertEquals("−3.1 dB", EqSettings.gain(2).words(-3.1f))
        assertEquals("0 dB", EqSettings.gain(2).words(0f))
        assertEquals("0 dB", EqSettings.gain(2).words(-0.04f))
        assertEquals("0 dB", EqSettings.gain(2).words(0.04f))
        assertEquals("−18 dB", CompressorSettings.Threshold.words(-18f))
        assertEquals("+12 dB", DistortionSettings.Output.words(12f))
        assertEquals("4 to 1", CompressorSettings.Ratio.words(4f))
        assertEquals("2.5 to 1", CompressorSettings.Ratio.words(2.5f))
        assertEquals("3.2 kHz", EqSettings.frequency(2).words(3200f))
        assertEquals("35 %", DistortionSettings.Drive.words(0.35f))
        assertEquals("20 ms", ReverbSettings.PreDelay.words(20f))
        assertEquals("1.8 s", ReverbSettings.Decay.words(1.8f))
        assertEquals("1.2", EqSettings.width(1).words(1.2f))
        assertEquals("—", CompressorSettings.Threshold.words(Float.NaN))
    }

    @Test
    fun widthsReadAsAPlainFigure() {
        assertEquals("1", EqSettings.width(1).format(1f))
        assertEquals("1.2", EqSettings.width(1).format(1.2f))
        assertEquals("0.7", EqSettings.width(1).format(0.7f))
        assertEquals("12", EqSettings.width(1).format(12f))
    }

    @Test
    fun theUnitsFormatWithoutASetting() {
        assertEquals("450 Hz", SettingUnit.Hertz.format(450f))
        assertEquals("3.2 kHz", SettingUnit.Hertz.format(3200f))
        assertEquals("12 ms", SettingUnit.Milliseconds.format(12f))
        assertEquals("2.4 s", SettingUnit.Seconds.format(2.4f))
        assertEquals("+4.2dB", SettingUnit.Decibel.format(4.2f))
        assertEquals("−3.1dB", SettingUnit.Decibel.format(-3.1f))
        assertEquals("4:1", SettingUnit.Ratio.format(4f))
        assertEquals("2.5:1", SettingUnit.Ratio.format(2.5f))
        assertEquals("64 %", SettingUnit.Percent.format(0.64f))
        assertEquals("1.4", SettingUnit.Width.format(1.4f))
    }

    @Test
    fun aValueThatIsNotANumberReadsAsADashAndNeverThrows() {
        for (unit in SettingUnit.entries) assertEquals("—", unit.format(Float.NaN), unit.name)
        for (setting in everySetting) {
            assertEquals("—", setting.format(Float.NaN), setting.id)
            assertEquals(setting.travelOf(setting.default), setting.travelOf(Float.NaN), setting.id)
            assertEquals(setting.default, setting.valueOf(Float.NaN), setting.id)
            assertEquals(setting.default, setting.clamp(Float.NaN), setting.id)
            assertTrue(setting.step(Float.NaN) in setting.range, setting.id)
        }
    }

    @Test
    fun holdsTellsWhetherTheDocumentMayHoldAValue() {
        for (setting in everySetting) {
            assertTrue(setting.holds(setting.range.start), setting.id)
            assertTrue(setting.holds(setting.range.endInclusive), setting.id)
            assertTrue(setting.holds(setting.default), setting.id)
            assertTrue(!setting.holds(setting.range.endInclusive + 1f), setting.id)
            assertTrue(!setting.holds(setting.range.start - 1f), setting.id)
            assertTrue(!setting.holds(Float.NaN), setting.id)
            assertEquals(setting.range.endInclusive, setting.clamp(Float.POSITIVE_INFINITY), setting.id)
            assertEquals(setting.range.start, setting.clamp(Float.NEGATIVE_INFINITY), setting.id)
        }
    }

    // --- The lists ---------------------------------------------------------------------------------------------------

    @Test
    fun everyTypeListsItsContinuousSettingsInTheContractsOrder() {
        assertEquals(listOf("drive", "tone", "mix", "output"), EffectSettings.settingsOf(EffectType.Distortion).map { it.id })
        assertEquals(listOf("threshold", "ratio", "attack", "release", "knee", "makeup"), EffectSettings.settingsOf(EffectType.Compressor).map { it.id })
        assertEquals(listOf("decay", "preDelay", "damping", "mix"), EffectSettings.settingsOf(EffectType.Reverb).map { it.id })
        assertEquals(listOf("timeMs", "feedback", "damping", "mix"), EffectSettings.settingsOf(EffectType.Delay).map { it.id })
        // The equaliser's three per band, band by band.
        val eq = EffectSettings.settingsOf(EffectType.ParametricEq)
        assertEquals(List(4) { listOf("frequency", "gain", "width") }.flatten(), eq.map { it.id })
        assertEquals(listOf(0, 0, 0, 1, 1, 1, 2, 2, 2, 3, 3, 3), eq.map { it.band })
    }

    @Test
    fun onlyAnEqualisersSettingsBelongToABand() {
        for (type in EffectType.entries.filter { it != EffectType.ParametricEq }) {
            for (setting in EffectSettings.settingsOf(type)) assertNull(setting.band, setting.id)
        }
    }

    @Test
    fun theNamesAreTheOnesUnderTheKnobs() {
        assertEquals(listOf("Drive", "Tone", "Mix", "Output"), EffectSettings.settingsOf(EffectType.Distortion).map { it.name })
        assertEquals(listOf("Frequency", "Gain", "Width"), EqSettings.settingsOf(band = 0).map { it.name })
        assertEquals(listOf("Threshold", "Ratio", "Attack", "Release", "Knee", "Make-up"), EffectSettings.settingsOf(EffectType.Compressor).map { it.name })
        assertEquals(listOf("Decay", "Pre-delay", "Damping", "Mix"), EffectSettings.settingsOf(EffectType.Reverb).map { it.name })
        assertEquals(listOf("Time", "Feedback", "Damping", "Mix"), EffectSettings.settingsOf(EffectType.Delay).map { it.name })
    }

    @Test
    fun everySettingsDefaultIsTheValueOfANewEffect() {
        for (type in EffectType.entries) {
            val fresh = EffectSettings.defaultOf(type)
            for (setting in EffectSettings.settingsOf(type)) assertEquals(setting.default, setting.valueIn(fresh), "${type.wire}.${setting.id}")
        }
    }

    @Test
    fun everySettingsIdIsOneOfItsTypesParameters() {
        for (type in EffectType.entries) {
            for (setting in EffectSettings.settingsOf(type)) assertTrue(setting.id in type.parameters, "${type.wire}.${setting.id}")
        }
    }

    @Test
    fun aSettingReadsAndWritesOnlyItsOwnEffect() {
        val reverb = ReverbSettings()
        assertEquals(DistortionSettings.Drive.default, DistortionSettings.Drive.valueIn(reverb))
        assertSame(reverb, DistortionSettings.Drive.withValue(reverb, 0.9f))
        val unknown = UnknownEffectSettings("limiter", JsonObject(emptyMap()))
        assertSame(unknown, CompressorSettings.Threshold.withValue(unknown, -30f))
    }

    @Test
    fun aWrittenValueIsHeldInsideTheRange() {
        assertEquals(DistortionSettings(drive = 1f), DistortionSettings.Drive.withValue(DistortionSettings(), 1.7f))
        assertEquals(DistortionSettings(drive = 0f), DistortionSettings.Drive.withValue(DistortionSettings(), -3f))
        assertEquals(DistortionSettings(), DistortionSettings.Drive.withValue(DistortionSettings(), Float.NaN))
        assertEquals(CompressorSettings(ratio = 20f), CompressorSettings.Ratio.withValue(CompressorSettings(), 64f))
    }
}
