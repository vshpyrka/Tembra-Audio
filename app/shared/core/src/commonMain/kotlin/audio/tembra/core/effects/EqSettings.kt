package audio.tembra.core.effects

import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.PersistentListSerializer
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The equaliser's settings (feature 013, spec FR-024; contracts/effect-dsp.md "Settings", kind 2): four bands,
 * numbered 1 to 4 on screen and 0 to 3 here. A new equaliser is flat ([Default]). The count is a rule of the
 * document's validator and of `ProjectEditor`, not of the constructor, so a document with another count can still be
 * reported; nothing here throws for any count.
 */
@Serializable
data class EqSettings(
    @SerialName("bands") @Serializable(with = PersistentListSerializer::class) val bands: PersistentList<EqBand> = DefaultBands,
) : EffectSettings {

    override val type: EffectType get() = EffectType.ParametricEq

    /** Four bands, each inside its ranges. */
    override val inRange: Boolean get() = bands.size == BANDS && clamped() == this

    /** Band `b` setting `n` at `6·b + n`: on, type, frequency, gain, width, slope. Always four bands' worth: a missing band is sent as the flat one of its place. */
    override fun values(signature: TimeSignature): FloatArray {
        val values = FloatArray(BANDS * VALUES_PER_BAND)
        for (index in 0 until BANDS) {
            val band = bands.getOrNull(index) ?: DefaultBands[index]
            val at = index * VALUES_PER_BAND
            values[at] = if (band.on) 1f else 0f
            values[at + 1] = band.type.ordinal.toFloat()
            values[at + 2] = band.frequencyHz
            values[at + 3] = band.gainDb
            values[at + 4] = band.width
            values[at + 5] = band.slope.ordinal.toFloat()
        }
        return values
    }

    /** Every band's frequency, gain and width held inside its range; the count is left as it is. */
    override fun clamped(): EqSettings = EqSettings(
        bands.mapIndexed { index, band ->
            val place = index.coerceAtMost(BANDS - 1)
            band.copy(frequencyHz = frequency(place).clamp(band.frequencyHz), gainDb = gain(place).clamp(band.gainDb), width = width(place).clamp(band.width))
        }.toPersistentList(),
    )

    /** These settings with the band at [index] (0…3) replaced by [transform]'s; unchanged where there is no such band. */
    fun withBand(index: Int, transform: (EqBand) -> EqBand): EqSettings {
        val band = bands.getOrNull(index) ?: return this
        return copy(bands = bands.replacingAt(index, transform(band)))
    }

    companion object {
        /** The equaliser has four bands (spec FR-024). */
        const val BANDS = 4
        private const val VALUES_PER_BAND = 6

        /** A new equaliser's bands: a low shelf at 100 Hz, bells at 400 Hz and 2.5 kHz, a high shelf at 8 kHz, every gain at 0 dB. */
        private val DefaultBands: PersistentList<EqBand> = persistentListOf(
            EqBand(type = EqBandType.LowShelf, frequencyHz = 100f),
            EqBand(type = EqBandType.Bell, frequencyHz = 400f),
            EqBand(type = EqBandType.Bell, frequencyHz = 2500f),
            EqBand(type = EqBandType.HighShelf, frequencyHz = 8000f),
        )

        /** The flat four of spec FR-024. */
        val Default: EqSettings = EqSettings(DefaultBands)

        /** Frequency, gain and width for each band, band by band: the knobs act on the selected band's three ([settingsOf]). */
        val Settings: List<EffectSetting> = DefaultBands.flatMapIndexed { band, flat ->
            listOf(
                EffectSetting.of<EqSettings>(
                    id = "frequency", name = "Frequency", range = 20f..20_000f, default = flat.frequencyHz, law = SettingLaw.Logarithmic, unit = SettingUnit.Hertz, band = band,
                    read = { it.bands.getOrNull(band)?.frequencyHz },
                    write = { settings, value -> settings.withBand(band) { it.copy(frequencyHz = value) } },
                ),
                EffectSetting.of<EqSettings>(
                    id = "gain", name = "Gain", range = -18f..18f, default = flat.gainDb, law = SettingLaw.Linear, unit = SettingUnit.Decibel, band = band,
                    read = { it.bands.getOrNull(band)?.gainDb },
                    write = { settings, value -> settings.withBand(band) { it.copy(gainDb = value) } },
                    // A cut has no gain to move (feature 015, spec FR-050).
                    used = { it.bands.getOrNull(band)?.type?.hasSlope != true },
                ),
                EffectSetting.of<EqSettings>(
                    id = "width", name = "Width", range = 0.3f..12f, default = flat.width, law = SettingLaw.Logarithmic, unit = SettingUnit.Width, band = band,
                    read = { it.bands.getOrNull(band)?.width },
                    write = { settings, value -> settings.withBand(band) { it.copy(width = value) } },
                ),
            )
        }

        /** The frequency of the band at [band] (0…3). */
        fun frequency(band: Int): EffectSetting = Settings[band * SETTINGS_PER_BAND]

        /** The gain of the band at [band] (0…3); unused by a type without one, and kept. */
        fun gain(band: Int): EffectSetting = Settings[band * SETTINGS_PER_BAND + 1]

        /** The width of the band at [band] (0…3). */
        fun width(band: Int): EffectSetting = Settings[band * SETTINGS_PER_BAND + 2]

        /** [Settings] band by band, built once: a caller that asks twice is given the same list. */
        private val SettingsByBand: List<List<EffectSetting>> = List(DefaultBands.size) { band -> Settings.filter { it.band == band } }

        /** Frequency, gain and width of the band at [band]; empty for a band the equaliser does not have. */
        fun settingsOf(band: Int): List<EffectSetting> = SettingsByBand.getOrElse(band) { emptyList() }

        private const val SETTINGS_PER_BAND = 3
    }
}
