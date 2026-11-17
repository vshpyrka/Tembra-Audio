package audio.tembra.core.effects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What an equaliser band does (feature 013, spec FR-024), with the settings each type uses: a gain for the shelves
 * and the bell, a width for the bell and the notch, a slope for the two cuts. The declaration order is the ABI's
 * choice number (0 Low cut … 5 High cut; contracts/effect-dsp.md).
 */
@Serializable
enum class EqBandType(val hasGain: Boolean, val hasWidth: Boolean, val hasSlope: Boolean) {
    @SerialName("lowCut")
    LowCut(hasGain = false, hasWidth = false, hasSlope = true),

    @SerialName("lowShelf")
    LowShelf(hasGain = true, hasWidth = false, hasSlope = false),

    @SerialName("bell")
    Bell(hasGain = true, hasWidth = true, hasSlope = false),

    @SerialName("notch")
    Notch(hasGain = false, hasWidth = true, hasSlope = false),

    @SerialName("highShelf")
    HighShelf(hasGain = true, hasWidth = false, hasSlope = false),

    @SerialName("highCut")
    HighCut(hasGain = false, hasWidth = false, hasSlope = true),
}
