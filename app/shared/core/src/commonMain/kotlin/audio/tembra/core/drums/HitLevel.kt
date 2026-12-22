package audio.tembra.core.drums

/**
 * How hard a hit is played (feature 014, spec FR-039; data-model §1.5): Soft at −12 dB, Normal at −4 dB, Accent at
 * 0 dB. [gain] is the linear factor, [code] the engine's (1, 2, 3; 0 is an empty step) and [symbol] the character of
 * the pattern's wire form.
 */
enum class HitLevel(val gain: Float, val code: Int, val symbol: Char) {
    Soft(0.251f, 1, 's'),
    Normal(0.631f, 2, 'n'),
    Accent(1.0f, 3, 'a');

    /** The level a tap in Level mode moves to: Normal, Accent, Soft, and round again (spec FR-039). */
    fun next(): HitLevel = when (this) {
        Normal -> Accent
        Accent -> Soft
        Soft -> Normal
    }

    companion object {
        /** The level of a wire [symbol]; null for any other character. */
        fun fromSymbol(symbol: Char): HitLevel? = entries.firstOrNull { it.symbol == symbol }

        /** The level of an engine [code]; null for 0 and for anything else. */
        fun fromCode(code: Int): HitLevel? = entries.firstOrNull { it.code == code }
    }
}
