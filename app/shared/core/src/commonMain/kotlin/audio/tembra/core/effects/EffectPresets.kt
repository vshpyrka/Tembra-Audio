package audio.tembra.core.effects

import kotlinx.collections.immutable.persistentListOf

/**
 * The built-in presets of every effect (feature 013, spec FR-061, FR-062), "Default" first, with the values of
 * contracts/effect-dsp.md "Presets". A value the table does not name is the default's. Built in and fixed: the
 * owner tunes them by ear, and a changed value changes that table, the oracle's and this one.
 */
object EffectPresets {

    /** The name of every type's first preset: a new or reset effect's settings. */
    const val DEFAULT = "Default"

    /** The presets of [type] in the menu's order. */
    fun of(type: EffectType): List<EffectPreset> = when (type) {
        EffectType.Distortion -> distortion
        EffectType.ParametricEq -> equaliser
        EffectType.Compressor -> compressor
        EffectType.Reverb -> reverb
        EffectType.Delay -> delay
    }

    /**
     * The name of the preset whose values [settings] hold, so a card's caption needs no stored field (spec FR-062);
     * null when they hold no preset's values ("Custom") or are an unknown effect's.
     */
    fun nameOf(settings: EffectSettings): String? {
        val type = settings.type ?: return null
        return of(type).firstOrNull { it.settings == settings }?.name
    }

    private val distortion = listOf(
        EffectPreset(DEFAULT, DistortionSettings()),
        EffectPreset("Warm Tube", DistortionSettings(DistortionCharacter.Tube, drive = 0.25f, toneHz = 5000f, mix = 0.8f, outputDb = 0f)),
        EffectPreset("Tape Glue", DistortionSettings(DistortionCharacter.Tape, drive = 0.2f, toneHz = 12_000f, mix = 1f, outputDb = 0f)),
        EffectPreset("Crunch", DistortionSettings(DistortionCharacter.Tube, drive = 0.6f, toneHz = 6500f, mix = 1f, outputDb = -2f)),
        EffectPreset("Hard Clip", DistortionSettings(DistortionCharacter.Clip, drive = 0.75f, toneHz = 9000f, mix = 1f, outputDb = -3f)),
    )

    private val equaliser = listOf(
        EffectPreset(DEFAULT, EqSettings.Default),
        EffectPreset(
            "Vocal Presence",
            EqSettings(
                persistentListOf(
                    EqBand(type = EqBandType.LowCut, frequencyHz = 90f, slope = EqSlope.Db12),
                    EqBand(type = EqBandType.Bell, frequencyHz = 300f, gainDb = -2.5f, width = 1.2f),
                    EqBand(type = EqBandType.Bell, frequencyHz = 3500f, gainDb = 3.5f, width = 1f),
                    EqBand(type = EqBandType.HighShelf, frequencyHz = 10_000f, gainDb = 2f),
                ),
            ),
        ),
        EffectPreset(
            "Guitar Cut",
            EqSettings(
                persistentListOf(
                    EqBand(type = EqBandType.LowCut, frequencyHz = 80f, slope = EqSlope.Db24),
                    EqBand(type = EqBandType.Bell, frequencyHz = 450f, gainDb = -3f, width = 1.4f),
                    EqBand(type = EqBandType.Bell, frequencyHz = 3200f, gainDb = 4f, width = 1f),
                    EqBand(type = EqBandType.HighShelf, frequencyHz = 10_000f, gainDb = 1.5f),
                ),
            ),
        ),
        EffectPreset(
            "Bass Boost",
            EqSettings(
                persistentListOf(
                    EqBand(type = EqBandType.LowShelf, frequencyHz = 90f, gainDb = 6f),
                    EqBand(type = EqBandType.Bell, frequencyHz = 250f, gainDb = -2f, width = 1f),
                    EqBand(type = EqBandType.Bell, frequencyHz = 2500f, gainDb = 0f),
                    EqBand(type = EqBandType.HighShelf, frequencyHz = 8000f, gainDb = 0f),
                ),
            ),
        ),
        EffectPreset("Low Cut", EqSettings.Default.withBand(0) { EqBand(type = EqBandType.LowCut, frequencyHz = 80f, slope = EqSlope.Db24) }),
        EffectPreset(
            "Air",
            EqSettings(
                persistentListOf(
                    EqBand(type = EqBandType.LowShelf, frequencyHz = 100f, gainDb = 0f),
                    EqBand(type = EqBandType.Bell, frequencyHz = 400f, gainDb = 0f),
                    EqBand(type = EqBandType.Bell, frequencyHz = 5000f, gainDb = 1.5f, width = 0.7f),
                    EqBand(type = EqBandType.HighShelf, frequencyHz = 12_000f, gainDb = 5f),
                ),
            ),
        ),
    )

    private val compressor = listOf(
        EffectPreset(DEFAULT, CompressorSettings()),
        EffectPreset("Gentle Glue", CompressorSettings(thresholdDb = -20f, ratio = 2f, attackMs = 30f, releaseMs = 250f, kneeDb = 12f, makeupDb = 2f)),
        EffectPreset("Vocal Leveller", CompressorSettings(thresholdDb = -24f, ratio = 3f, attackMs = 5f, releaseMs = 120f, kneeDb = 8f, makeupDb = 5f)),
        EffectPreset("Punchy", CompressorSettings(thresholdDb = -18f, ratio = 5f, attackMs = 30f, releaseMs = 80f, kneeDb = 3f, makeupDb = 4f)),
        EffectPreset("Limit Peaks", CompressorSettings(thresholdDb = -6f, ratio = 20f, attackMs = 0.5f, releaseMs = 60f, kneeDb = 0f, makeupDb = 0f)),
    )

    private val reverb = listOf(
        EffectPreset(DEFAULT, ReverbSettings()),
        EffectPreset("Small Room", ReverbSettings(decaySeconds = 0.5f, preDelayMs = 5f, damping = 0.55f, mix = 0.18f)),
        EffectPreset("Plate", ReverbSettings(decaySeconds = 2.4f, preDelayMs = 35f, damping = 0.45f, mix = 0.38f)),
        EffectPreset("Large Hall", ReverbSettings(decaySeconds = 4.5f, preDelayMs = 40f, damping = 0.35f, mix = 0.3f)),
        EffectPreset("Dreamy Space", ReverbSettings(decaySeconds = 8f, preDelayMs = 80f, damping = 0.15f, mix = 0.5f)),
    )

    private val delay = listOf(
        EffectPreset(DEFAULT, DelaySettings()),
        EffectPreset("Slapback", DelaySettings(sync = false, timeMs = 110f, feedback = 0f, damping = 0.2f, pingPong = false, mix = 0.35f)),
        EffectPreset("Quarter Echo", DelaySettings(sync = true, note = NoteValue.Quarter, feedback = 0.55f, damping = 0.4f, pingPong = false, mix = 0.25f)),
        EffectPreset("Dotted Eighth", DelaySettings(sync = true, note = NoteValue.DottedEighth, feedback = 0.4f, damping = 0.3f, pingPong = false, mix = 0.3f)),
        EffectPreset("Ping-Pong", DelaySettings(sync = true, note = NoteValue.Eighth, feedback = 0.45f, damping = 0.25f, pingPong = true, mix = 0.35f)),
    )
}
