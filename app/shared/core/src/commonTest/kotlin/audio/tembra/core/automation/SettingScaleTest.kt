package audio.tembra.core.automation

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.SettingLaw
import audio.tembra.core.project.FaderTaper
import audio.tembra.core.project.GainDb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The automatable settings and their scales (feature 015, spec FR-002, FR-014, FR-022, FR-050; data-model.md §1.5):
 * each row of that table, and which settings their effect is not using.
 */
class SettingScaleTest {

    // --- Track volume -------------------------------------------------------------------------------------------------

    @Test
    fun theVolumeRunsFromSilenceToPlusSixOnTheFadersTaper() {
        assertEquals(Float.NEGATIVE_INFINITY, VolumeScale.range.start)
        assertEquals(6f, VolumeScale.range.endInclusive)
        assertEquals(0f, VolumeScale.default)
        assertEquals(TravelLaw.Fader, VolumeScale.law)
        assertTrue(VolumeScale.settlesOnDefault)
        assertFalse(VolumeScale.centred, "a volume is tinted down to the lane's foot")
    }

    @Test
    fun theVolumesTravelIsTheFadersThrow() {
        for (step in 0..200) {
            val travel = step / 200f
            assertEquals(FaderTaper.dbOf(travel).value, VolumeScale.valueAt(travel), "at $travel")
        }
        for (db in listOf(6f, 3f, 0f, -6f, -12f, -40f, -60f)) assertEquals(FaderTaper.throwOf(GainDb(db)), VolumeScale.travelOf(db))
        assertEquals(0f, VolumeScale.travelOf(Float.NEGATIVE_INFINITY))
        assertEquals(1f, VolumeScale.travelOf(40f), "a value above the range reads as its top")
        assertEquals(Float.NEGATIVE_INFINITY, VolumeScale.valueAt(-0.5f))
        assertEquals(6f, VolumeScale.valueAt(1.5f))
        for ((travel, db) in listOf(1f to 6f, 0.7f to 0f, 0.5f to -12f, 0.2f to -40f, 0.02f to -60f)) {
            assertEquals(db, VolumeScale.valueAt(travel), "the knot at $travel")
            assertEquals(travel, VolumeScale.travelOf(db), "the knot at $db dB")
        }
    }

    @Test
    fun theVolumeStepsByHalfADecibelAndPagesBySix() {
        assertEquals(0.5f, FaderTaper.STEP_DB)
        assertEquals(6f, FaderTaper.PAGE_DB)
        assertEquals(-5.5f, VolumeScale.step(-6f, 1))
        assertEquals(-7f, VolumeScale.step(-6f, -2))
        assertEquals(0f, VolumeScale.page(-6f, 1))
        assertEquals(-12f, VolumeScale.page(-6f, -1))
        assertEquals(6f, VolumeScale.step(5.8f, 1), "held at the top")
        assertEquals(6f, VolumeScale.page(3f, 1))
        // The bottom of the throw is silence: a step down from −60 dB falls silent, a step up from silence starts there.
        assertEquals(Float.NEGATIVE_INFINITY, VolumeScale.step(-60f, -1))
        assertEquals(Float.NEGATIVE_INFINITY, VolumeScale.page(-57f, -1))
        assertEquals(-59.5f, VolumeScale.step(Float.NEGATIVE_INFINITY, 1))
        assertEquals(-54f, VolumeScale.page(Float.NEGATIVE_INFINITY, 1))
        assertEquals(Float.NEGATIVE_INFINITY, VolumeScale.step(Float.NEGATIVE_INFINITY, -1))
    }

    @Test
    fun theVolumeReadsAsTheGainReadoutDoes() {
        assertEquals("−6.0dB", VolumeScale.format(-6f))
        assertEquals("+0.8dB", VolumeScale.format(0.8f))
        assertEquals("+0.0dB", VolumeScale.format(0f))
        assertEquals("−∞", VolumeScale.format(Float.NEGATIVE_INFINITY))
        assertEquals("−6 dB", VolumeScale.words(-6f))
        assertEquals("+0.8 dB", VolumeScale.words(0.8f))
        assertEquals("0 dB", VolumeScale.words(0f))
        assertEquals("silent", VolumeScale.words(Float.NEGATIVE_INFINITY))
    }

    // --- Track pan ----------------------------------------------------------------------------------------------------

    @Test
    fun thePanRunsFromFullLeftToFullRightInEqualParts() {
        assertEquals(-100f, PanScale.range.start)
        assertEquals(100f, PanScale.range.endInclusive)
        assertEquals(0f, PanScale.default)
        assertEquals(TravelLaw.Linear, PanScale.law)
        assertTrue(PanScale.settlesOnDefault)
        assertTrue(PanScale.centred, "a pan swings to both sides of its centre")
        assertEquals(0f, PanScale.travelOf(-100f))
        assertEquals(0.5f, PanScale.travelOf(0f))
        assertEquals(0.75f, PanScale.travelOf(50f))
        assertEquals(1f, PanScale.travelOf(250f))
        assertEquals(-100f, PanScale.valueAt(0f))
        assertEquals(50f, PanScale.valueAt(0.75f))
        assertEquals(100f, PanScale.valueAt(2f))
    }

    @Test
    fun thePanStepsByOneAndPagesByTen() {
        assertEquals(36f, PanScale.step(35f, 1))
        assertEquals(33f, PanScale.step(35f, -2))
        assertEquals(45f, PanScale.page(35f, 1))
        assertEquals(100f, PanScale.page(95f, 1))
        assertEquals(-100f, PanScale.step(-100f, -1))
    }

    @Test
    fun thePanReadsAsThePanKnobDoes() {
        assertEquals("C", PanScale.format(0f))
        assertEquals("L 35", PanScale.format(-35f))
        assertEquals("R 20", PanScale.format(20.4f))
        assertEquals("centre", PanScale.words(0f))
        assertEquals("35 percent left", PanScale.words(-35f))
        assertEquals("20 percent right", PanScale.words(20.4f))
    }

    // --- Master volume ------------------------------------------------------------------------------------------------

    @Test
    fun theMasterVolumeIsAPercentageThatDoesNotSettle() {
        assertEquals(0f, MasterVolumeScale.range.start)
        assertEquals(100f, MasterVolumeScale.range.endInclusive)
        assertEquals(80f, MasterVolumeScale.default)
        assertEquals(TravelLaw.Linear, MasterVolumeScale.law)
        assertFalse(MasterVolumeScale.settlesOnDefault)
        assertFalse(MasterVolumeScale.centred)
        assertEquals(0.8f, MasterVolumeScale.travelOf(80f))
        assertEquals(64f, MasterVolumeScale.valueAt(0.64f), 1e-4f)
        assertEquals(81f, MasterVolumeScale.step(80f, 1))
        assertEquals(70f, MasterVolumeScale.page(80f, -1))
        assertEquals(100f, MasterVolumeScale.page(95f, 1))
        assertEquals(0f, MasterVolumeScale.step(0f, -1))
        assertEquals("64 %", MasterVolumeScale.format(64f))
        assertEquals("64 %", MasterVolumeScale.format(64.3f))
        assertEquals("64 percent", MasterVolumeScale.words(64f))
    }

    // --- Effects ------------------------------------------------------------------------------------------------------

    @Test
    fun everyKnobOfTheFiveEffectsHasItsSettingsOwnScale() {
        val counts = mapOf(
            EffectType.Distortion to 4,
            EffectType.ParametricEq to 12,
            EffectType.Compressor to 6,
            EffectType.Reverb to 4,
            EffectType.Delay to 4,
        )
        for (type in EffectType.entries) {
            val settings = EffectSettings.settingsOf(type)
            assertEquals(counts.getValue(type), settings.size, "$type")
            for (setting in settings) {
                val scale = EffectSettingScale.of(setting)
                assertSame(setting, scale.setting)
                assertSame(scale, EffectSettingScale.of(setting), "one scale for one setting")
                assertEquals(setting.range, scale.range, "$type $setting")
                assertEquals(setting.default, scale.default, "$type $setting")
                val law = when (setting.law) {
                    SettingLaw.Linear -> TravelLaw.Linear
                    SettingLaw.Logarithmic -> TravelLaw.Logarithmic
                    SettingLaw.RatioCubic -> TravelLaw.RatioCubic
                }
                assertEquals(law, scale.law, "$type $setting")
                for (step in 0..20) {
                    val travel = step / 20f
                    val value = setting.valueOf(travel)
                    assertEquals(value, scale.valueAt(travel), "$type $setting at $travel")
                    assertEquals(setting.travelOf(value), scale.travelOf(value), "$type $setting of $value")
                    assertEquals(setting.step(value, 1), scale.step(value, 1))
                    assertEquals(setting.step(value, -3), scale.step(value, -3))
                    assertEquals(setting.page(value, 1), scale.page(value, 1))
                    assertEquals(setting.page(value, -1), scale.page(value, -1))
                    assertEquals(setting.format(value), scale.format(value))
                    assertEquals(setting.words(value), scale.words(value))
                }
                val bandGain = setting.band != null && setting.id == "gain"
                assertEquals(bandGain, scale.settlesOnDefault, "$type $setting: only a band's gain settles")
                assertEquals(bandGain, scale.centred, "$type $setting: only a band's gain swings to both sides")
            }
        }
    }

    // --- What a readout shows ----------------------------------------------------------------------------------------

    /**
     * Spec FR-040 (contracts/automation-ui.md §10): a readout drawn at every frame writes its words again only when
     * they change, so every scale says which values read alike. Over each scale's whole range, in steps far finer than
     * any readout: two values that are shown as the same number are written with the same words, and two that are
     * written with the same words are shown as the same number.
     */
    @Test
    fun twoValuesAreShownAsTheSameNumberExactlyWhenTheyReadAlike() {
        val scales: List<Pair<String, SettingScale>> = listOf("volume" to VolumeScale, "pan" to PanScale, "master volume" to MasterVolumeScale) +
            EffectType.entries.flatMap { type -> EffectSettings.settingsOf(type).map { "$type $it" to EffectSettingScale.of(it) } }
        for ((name, scale) in scales) {
            // The volume's range starts at silence: its finite part starts well under the fader's last figure.
            val low = if (scale.range.start == Float.NEGATIVE_INFINITY) -80f else scale.range.start
            val high = scale.range.endInclusive
            val wordsOf = HashMap<Int, String>()
            val numberOf = HashMap<String, Int>()
            val values = (0..SWEEP).map { low + (high - low) * it / SWEEP } +
                listOf(scale.range.start, high, scale.default, low - 1f, high + 1f, 0f, -0f, Float.NaN)
            for (value in values) {
                val number = scale.shownAs(value)
                val words = scale.format(value)
                assertEquals(words, wordsOf.getOrPut(number) { words }, "$name: $value is shown as $number, as a value that reads otherwise")
                assertEquals(number, numberOf.getOrPut(words) { number }, "$name: $value reads \"$words\", as a value that is shown as another number")
            }
            assertTrue(wordsOf.size > 2, "$name: the sweep met ${wordsOf.size} readouts")
        }
    }

    @Test
    fun aReadoutsNumberMovesWithItsLastFigure() {
        assertEquals(VolumeScale.shownAs(-6.0f), VolumeScale.shownAs(-6.04f), "−6.0dB twice")
        assertTrue(VolumeScale.shownAs(-6.0f) != VolumeScale.shownAs(-6.06f), "−6.0dB and −6.1dB")
        assertTrue(VolumeScale.shownAs(Float.NEGATIVE_INFINITY) != VolumeScale.shownAs(-60f), "silence and −60.0dB")
        assertEquals(PanScale.shownAs(49.6f), PanScale.shownAs(50.4f), "R50 twice")
        assertTrue(PanScale.shownAs(50.4f) != PanScale.shownAs(50.6f), "R50 and R51")
        assertEquals(MasterVolumeScale.shownAs(79.6f), MasterVolumeScale.shownAs(80.4f), "80 % twice")
    }

    @Test
    fun theLawsAreInTheEnginesOrder() {
        assertEquals(listOf(TravelLaw.Linear, TravelLaw.Logarithmic, TravelLaw.RatioCubic, TravelLaw.Fader), TravelLaw.entries)
    }

    // --- A setting its effect is not using (FR-050) -------------------------------------------------------------------

    @Test
    fun aBandsGainIsNotUsedWhileItsTypeIsACut() {
        for (type in EqBandType.entries) {
            val settings = EqSettings.Default.withBand(1) { it.copy(type = type) }
            val cut = type == EqBandType.LowCut || type == EqBandType.HighCut
            assertEquals(!cut, EqSettings.gain(1).usedBy(settings), "$type")
            assertTrue(EqSettings.frequency(1).usedBy(settings), "$type: its frequency")
            assertTrue(EqSettings.width(1).usedBy(settings), "$type: its width")
            assertTrue(EqSettings.gain(0).usedBy(settings), "another band's gain")
        }
    }

    @Test
    fun aDelaysFreeTimeIsNotUsedWhileItFollowsTheTempo() {
        assertFalse(DelaySettings.Time.usedBy(DelaySettings(sync = true)))
        assertTrue(DelaySettings.Time.usedBy(DelaySettings(sync = false)))
        assertTrue(DelaySettings.Feedback.usedBy(DelaySettings(sync = true)))
        assertTrue(DelaySettings.Mix.usedBy(DelaySettings(sync = true)))
    }

    @Test
    fun everyOtherSettingIsAlwaysUsed() {
        for (setting in DistortionSettings.Settings) assertTrue(setting.usedBy(DistortionSettings()))
        for (setting in CompressorSettings.Settings) assertTrue(setting.usedBy(CompressorSettings()))
        for (setting in ReverbSettings.Settings) assertTrue(setting.usedBy(ReverbSettings()))
        // Settings of another effect are not this setting's: it reads as used, as its value reads as its default.
        assertTrue(EqSettings.gain(1).usedBy(DistortionSettings()))
    }

    private companion object {
        /** The steps of a sweep across a scale: a pan of 200 figures is crossed in steps of a hundredth of one. */
        const val SWEEP = 20_000
    }
}
