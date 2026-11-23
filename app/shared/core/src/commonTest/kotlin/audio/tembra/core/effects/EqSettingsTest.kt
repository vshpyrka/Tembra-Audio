package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The equaliser's four bands (feature 013, spec FR-024; data-model.md §1; contracts/effect-dsp.md "Settings", kind 2). */
class EqSettingsTest {

    private val four = TimeSignature.FourFour

    @Test
    fun aNewEqualiserIsTheFlatFour() {
        val settings = EqSettings()
        assertEquals(EqSettings.Default, settings)
        assertEquals(EffectType.ParametricEq, settings.type)
        assertEquals(EqSettings.BANDS, settings.bands.size)
        assertEquals(4, EqSettings.BANDS)
        assertEquals(listOf(EqBandType.LowShelf, EqBandType.Bell, EqBandType.Bell, EqBandType.HighShelf), settings.bands.map { it.type })
        assertEquals(listOf(100f, 400f, 2500f, 8000f), settings.bands.map { it.frequencyHz })
        assertTrue(settings.bands.all { it.on && it.gainDb == 0f && it.width == 1f && it.slope == EqSlope.Db12 })
        assertEquals(settings, EffectSettings.defaultOf(EffectType.ParametricEq))
    }

    @Test
    fun aBandDefaultsToOnFlatWidthOneAndTwelveDecibelsPerOctave() {
        assertEquals(EqBand(on = true, type = EqBandType.Notch, frequencyHz = 60f, gainDb = 0f, width = 1f, slope = EqSlope.Db12), EqBand(type = EqBandType.Notch, frequencyHz = 60f))
    }

    @Test
    fun theTypesSayWhichSettingsTheyUse() {
        assertEquals(listOf(EqBandType.LowCut, EqBandType.LowShelf, EqBandType.Bell, EqBandType.Notch, EqBandType.HighShelf, EqBandType.HighCut), EqBandType.entries.toList())
        assertEquals(setOf(EqBandType.LowShelf, EqBandType.Bell, EqBandType.HighShelf), EqBandType.entries.filter { it.hasGain }.toSet())
        assertEquals(setOf(EqBandType.Bell, EqBandType.Notch), EqBandType.entries.filter { it.hasWidth }.toSet())
        assertEquals(setOf(EqBandType.LowCut, EqBandType.HighCut), EqBandType.entries.filter { it.hasSlope }.toSet())
        assertEquals(listOf(EqSlope.Db12, EqSlope.Db24), EqSlope.entries.toList())
    }

    @Test
    fun theValuesAreSixPerBandInTheParameterOrderOfTheContract() {
        // Band b setting n at 6·b + n: on, type, frequency, gain, width, slope.
        val defaults = EqSettings().values(four)
        assertEquals(24, defaults.size)
        assertContentEquals(
            floatArrayOf(
                1f, 1f, 100f, 0f, 1f, 0f,
                1f, 2f, 400f, 0f, 1f, 0f,
                1f, 2f, 2500f, 0f, 1f, 0f,
                1f, 4f, 8000f, 0f, 1f, 0f,
            ),
            defaults,
        )
        val guitarCut = EqSettings(
            persistentListOf(
                EqBand(type = EqBandType.LowCut, frequencyHz = 80f, slope = EqSlope.Db24),
                EqBand(on = false, type = EqBandType.Bell, frequencyHz = 450f, gainDb = -3f, width = 1.4f),
                EqBand(type = EqBandType.Notch, frequencyHz = 3200f, gainDb = 4f),
                EqBand(type = EqBandType.HighCut, frequencyHz = 10_000f, gainDb = 1.5f),
            ),
        )
        assertContentEquals(
            floatArrayOf(
                1f, 0f, 80f, 0f, 1f, 1f,
                0f, 2f, 450f, -3f, 1.4f, 0f,
                1f, 3f, 3200f, 4f, 1f, 0f,
                1f, 5f, 10_000f, 1.5f, 1f, 0f,
            ),
            guitarCut.values(four),
        )
    }

    @Test
    fun theValuesAreAlwaysTwentyFourWhateverTheBandCount() {
        val three = EqSettings(EqSettings.Default.bands.removingAt(3))
        assertEquals(24, three.values(four).size)
        assertContentEquals(EqSettings().values(four).copyOfRange(0, 18), three.values(four).copyOfRange(0, 18))
        val five = EqSettings(EqSettings.Default.bands.adding(EqBand(type = EqBandType.Bell, frequencyHz = 1000f)))
        assertContentEquals(EqSettings().values(four), five.values(four))
        assertEquals(24, EqSettings(persistentListOf()).values(four).size)
    }

    @Test
    fun clampedHoldsEveryBandInsideItsRanges() {
        val wild = EqSettings(
            persistentListOf(
                EqBand(type = EqBandType.LowCut, frequencyHz = 5f, gainDb = 30f, width = 0.1f),
                EqBand(on = false, type = EqBandType.Bell, frequencyHz = 30_000f, gainDb = -30f, width = 40f, slope = EqSlope.Db24),
                EqBand(type = EqBandType.Bell, frequencyHz = 2500f),
                EqBand(type = EqBandType.HighShelf, frequencyHz = Float.NaN, gainDb = Float.NaN, width = Float.NaN),
            ),
        )
        assertEquals(
            EqSettings(
                persistentListOf(
                    EqBand(type = EqBandType.LowCut, frequencyHz = 20f, gainDb = 18f, width = 0.3f),
                    EqBand(on = false, type = EqBandType.Bell, frequencyHz = 20_000f, gainDb = -18f, width = 12f, slope = EqSlope.Db24),
                    EqBand(type = EqBandType.Bell, frequencyHz = 2500f),
                    EqBand(type = EqBandType.HighShelf, frequencyHz = 8000f, gainDb = 0f, width = 1f),
                ),
            ),
            wild.clamped(),
        )
        assertEquals(EqSettings(), EqSettings().clamped())
    }

    @Test
    fun inRangeNeedsFourBandsEachInsideItsRanges() {
        assertTrue(EqSettings().inRange)
        assertFalse(EqSettings(EqSettings.Default.bands.removingAt(0)).inRange)
        assertFalse(EqSettings(EqSettings.Default.bands.adding(EqBand(type = EqBandType.Bell, frequencyHz = 1000f))).inRange)
        assertFalse(EqSettings().withBand(2) { it.copy(gainDb = 18.5f) }.inRange)
        assertFalse(EqSettings().withBand(0) { it.copy(frequencyHz = 19f) }.inRange)
        assertFalse(EqSettings().withBand(3) { it.copy(width = 12.1f) }.inRange)
        assertTrue(EqSettings().withBand(1) { it.copy(frequencyHz = 20f, gainDb = -18f, width = 0.3f) }.inRange)
    }

    @Test
    fun withBandChangesOneBandAndLeavesAnUnknownOneAlone() {
        val settings = EqSettings()
        val next = settings.withBand(1) { it.copy(on = false, type = EqBandType.Notch) }
        assertEquals(EqBand(on = false, type = EqBandType.Notch, frequencyHz = 400f), next.bands[1])
        assertEquals(settings.bands.filterIndexed { index, _ -> index != 1 }, next.bands.filterIndexed { index, _ -> index != 1 })
        assertSame(settings, settings.withBand(4) { it.copy(on = false) })
        assertSame(settings, settings.withBand(-1) { it.copy(on = false) })
    }

    @Test
    fun aSettingATypeDoesNotUseIsKept() {
        // The gain returns with a type that has one (data-model.md §1).
        val boosted = EqSettings().withBand(1) { it.copy(gainDb = 4f) }
        val cut = boosted.withBand(1) { it.copy(type = EqBandType.LowCut) }
        assertEquals(4f, cut.bands[1].gainDb)
        assertEquals(4f, cut.withBand(1) { it.copy(type = EqBandType.Bell) }.bands[1].gainDb)
    }

    @Test
    fun eachBandHasItsFrequencyGainAndWidth() {
        val settings = EqSettings().withBand(2) { it.copy(frequencyHz = 3200f, gainDb = 4.2f, width = 1.4f) }
        assertEquals(3200f, EqSettings.frequency(2).valueIn(settings))
        assertEquals(4.2f, EqSettings.gain(2).valueIn(settings))
        assertEquals(1.4f, EqSettings.width(2).valueIn(settings))
        assertEquals(100f, EqSettings.frequency(0).valueIn(settings))
        assertEquals(settings.withBand(0) { it.copy(frequencyHz = 90f) }, EqSettings.frequency(0).withValue(settings, 90f))
        assertEquals(settings.withBand(3) { it.copy(gainDb = -6f) }, EqSettings.gain(3).withValue(settings, -6f))
        assertEquals(settings.withBand(1) { it.copy(width = 0.7f) }, EqSettings.width(1).withValue(settings, 0.7f))
        assertEquals(listOf(EqSettings.frequency(2), EqSettings.gain(2), EqSettings.width(2)), EqSettings.settingsOf(band = 2))
        assertEquals(emptyList(), EqSettings.settingsOf(band = 4))
    }

    @Test
    fun aBandsFrequencyDefaultsToItsOwnPlace() {
        assertEquals(listOf(100f, 400f, 2500f, 8000f), (0 until EqSettings.BANDS).map { EqSettings.frequency(it).default })
        assertEquals(listOf(0f, 0f, 0f, 0f), (0 until EqSettings.BANDS).map { EqSettings.gain(it).default })
        assertEquals(listOf(1f, 1f, 1f, 1f), (0 until EqSettings.BANDS).map { EqSettings.width(it).default })
    }

    @Test
    fun aBandTheSettingsDoNotHoldReadsItsDefaultAndIsNotWritten() {
        val two = EqSettings(EqSettings.Default.bands.take(2).toPersistentList())
        assertEquals(2500f, EqSettings.frequency(2).valueIn(two))
        assertSame(two, EqSettings.gain(3).withValue(two, 6f))
    }

    @Test
    fun theRangesAndUnitsAreTheContracts() {
        assertEquals(20f..20_000f, EqSettings.frequency(0).range)
        assertEquals(SettingLaw.Logarithmic, EqSettings.frequency(0).law)
        assertEquals(SettingUnit.Hertz, EqSettings.frequency(0).unit)
        assertEquals(-18f..18f, EqSettings.gain(0).range)
        assertEquals(SettingLaw.Linear, EqSettings.gain(0).law)
        assertEquals(SettingUnit.Decibel, EqSettings.gain(0).unit)
        assertEquals(0.3f..12f, EqSettings.width(0).range)
        assertEquals(SettingLaw.Logarithmic, EqSettings.width(0).law)
        assertEquals(SettingUnit.Width, EqSettings.width(0).unit)
    }

    @Test
    fun aBandsThreeSettingsAreTheSameListEveryTime() {
        // The band's knobs take the list as a parameter and are composed again with every change of the rack: a list
        // built per call would be another instance each time, and the knobs could never be skipped.
        for (band in 0 until 4) {
            assertSame(EqSettings.settingsOf(band), EqSettings.settingsOf(band))
            assertEquals(listOf("frequency", "gain", "width"), EqSettings.settingsOf(band).map { it.id })
            assertTrue(EqSettings.settingsOf(band).all { it.band == band })
        }
        assertTrue(EqSettings.settingsOf(4).isEmpty())
        assertTrue(EqSettings.settingsOf(-1).isEmpty())
    }
}
