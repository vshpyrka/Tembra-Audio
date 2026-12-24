package audio.tembra.core.effects

import kotlin.math.pow

/**
 * One continuous setting of an effect (feature 013, spec FR-018, FR-019; data-model.md §1): what its knob, its key
 * steps and its readout need. [id] is the setting's key in the project document, [name] the word under its knob,
 * [range] and [default] the values of contracts/effect-dsp.md, [law] how the knob's travel maps to the value and
 * [unit] how the value reads. [band] is the equaliser band (0…3) the setting belongs to and null for every other
 * effect. Each settings class declares its own in its companion; `EffectSettings.settingsOf(type)` lists them.
 *
 * A setting also reads its value from its effect's settings ([valueIn]) and returns them with a new one
 * ([withValue]); settings of another effect read as [default] and come back unchanged. Nothing here throws.
 */
class EffectSetting internal constructor(
    val id: String,
    val name: String,
    val range: ClosedFloatingPointRange<Float>,
    val default: Float,
    val law: SettingLaw,
    val unit: SettingUnit,
    val band: Int?,
    private val read: (EffectSettings) -> Float?,
    private val write: (EffectSettings, Float) -> EffectSettings?,
    private val used: (EffectSettings) -> Boolean?,
) {
    /**
     * The ends of [range] as plain numbers. Read through the range each comes boxed, and a knob that follows a curve
     * is converted for every frame it is drawn (feature 015, spec FR-040), so the conversions below read these.
     */
    private val lowest: Float = range.start
    private val highest: Float = range.endInclusive

    /** The knob's travel 0…1 at [value]; a value outside the range reads as the nearer end. Allocates nothing. */
    fun travelOf(value: Float): Float = law.travelOf(clamp(value), lowest, highest)

    /** The value at [travel], which is held inside 0…1. Allocates nothing. */
    fun valueOf(travel: Float): Float = if (travel.isNaN()) default else law.valueAt(travel, lowest, highest)

    /**
     * [value] moved by [steps] steps of an arrow key or a wheel notch (spec FR-019): 0.5 dB, 1 %, one semitone for a
     * frequency, a hundredth of the travel for times, ratios and widths; held inside the range.
     */
    fun step(value: Float, steps: Int = 1): Float = moved(value, steps, decibels = STEP_DB, percent = STEP_PERCENT, semitones = 1, travel = STEP_TRAVEL)

    /** [value] moved by [pages] pages (Page Up, Page Down; spec FR-019): 6 dB, 10 %, one octave, a tenth of the travel. */
    fun page(value: Float, pages: Int = 1): Float = moved(value, pages, decibels = PAGE_DB, percent = PAGE_PERCENT, semitones = SEMITONES_PER_OCTAVE, travel = PAGE_TRAVEL)

    /** The readout of [value] in the setting's unit: "450 Hz", "+4.2dB", "4:1". */
    fun format(value: Float): String = unit.format(value)

    /** [value] as a screen reader says it (spec FR-066): "+4.2 dB" and "4 to 1" where the readout writes "+4.2dB" and "4:1". */
    fun words(value: Float): String = unit.words(value)

    /** [value] held inside [range]; a value that is not a number becomes [default]. */
    fun clamp(value: Float): Float = if (value.isNaN()) default else value.coerceIn(lowest, highest)

    /** True when [value] is one the document may hold. */
    fun holds(value: Float): Boolean = value >= lowest && value <= highest

    /** This setting's value in [settings]; [default] where they are another effect's or lack this setting's band. */
    fun valueIn(settings: EffectSettings): Float = read(settings) ?: default

    /** [settings] with this setting at [value], held inside [range]; unchanged where they are another effect's or lack this setting's band. */
    fun withValue(settings: EffectSettings, value: Float): EffectSettings = write(settings, clamp(value)) ?: settings

    /**
     * False while the effect with [settings] is not using this setting (feature 015, spec FR-050): the gain of an
     * equaliser band whose type is a cut, a delay's free time while it follows the tempo. A curve on such a setting is
     * kept and plays nothing. Settings of another effect are not this setting's concern and read as used.
     */
    fun usedBy(settings: EffectSettings): Boolean = used(settings) ?: true

    override fun toString(): String = if (band == null) id else "$id[$band]"

    private fun moved(value: Float, count: Int, decibels: Float, percent: Float, semitones: Int, travel: Float): Float {
        val from = clamp(value)
        val to = when (unit) {
            SettingUnit.Decibel -> from + count * decibels
            SettingUnit.Percent -> from + count * percent
            SettingUnit.Hertz -> (from * 2.0.pow(count * semitones / SEMITONES_PER_OCTAVE.toDouble())).toFloat()
            SettingUnit.Milliseconds, SettingUnit.Seconds, SettingUnit.Ratio, SettingUnit.Width -> law.valueAt(law.travelOf(from, lowest, highest) + count * travel, lowest, highest)
        }
        return clamp(to)
    }

    companion object {
        private const val STEP_DB = 0.5f
        private const val PAGE_DB = 6f
        private const val STEP_PERCENT = 0.01f
        private const val PAGE_PERCENT = 0.1f
        private const val STEP_TRAVEL = 0.01f
        private const val PAGE_TRAVEL = 0.1f
        private const val SEMITONES_PER_OCTAVE = 12

        /**
         * A setting of the settings class [S]: [read] and [write] see only settings of that class, so a settings class
         * describes its own values without a cast. [read] and [write] answer null where [S] lacks the setting's band.
         * [used] says whether the effect is using the setting at the moment; most settings always are.
         */
        internal inline fun <reified S : EffectSettings> of(
            id: String,
            name: String,
            range: ClosedFloatingPointRange<Float>,
            default: Float,
            law: SettingLaw,
            unit: SettingUnit,
            band: Int? = null,
            crossinline read: (S) -> Float?,
            crossinline write: (S, Float) -> S?,
            crossinline used: (S) -> Boolean = { true },
        ): EffectSetting = EffectSetting(
            id = id,
            name = name,
            range = range,
            default = default,
            law = law,
            unit = unit,
            band = band,
            read = { settings -> (settings as? S)?.let { read(it) } },
            write = { settings, value -> (settings as? S)?.let { write(it, value) } },
            used = { settings -> (settings as? S)?.let { used(it) } },
        )
    }
}
