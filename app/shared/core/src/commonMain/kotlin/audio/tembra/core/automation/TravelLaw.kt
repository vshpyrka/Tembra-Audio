package audio.tembra.core.automation

/**
 * How a control's travel (0…1) becomes its setting's value (feature 015, spec FR-045; research R4, R6;
 * contracts/automation-sound-and-timing.md §2). A curve moves evenly in the travel between two points, so a volume
 * fade is even in the fader's throw and a frequency sweep even in octaves. The declaration order is the engine's
 * number for the law (`TEMBRA_LAW_LINEAR` 0 … `TEMBRA_LAW_FADER` 3).
 */
enum class TravelLaw {
    /** In equal parts over the range. */
    Linear,

    /** The same travel for every doubling: frequencies, times, an equaliser's width. */
    Logarithmic,

    /** Cubed, so the low figures are fine: a compressor's ratio. */
    RatioCubic,

    /** Feature 012's console taper: straight lines in dB between its knots, silence below the last. A track's volume. */
    Fader,
}
