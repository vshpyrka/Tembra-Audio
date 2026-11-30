package audio.tembra.core.effects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * How steeply a low or high cut falls (feature 013, spec FR-024): 12 or 24 dB per octave. The declaration order is
 * the ABI's choice number (0 and 1; contracts/effect-dsp.md).
 */
@Serializable
enum class EqSlope {
    @SerialName("db12")
    Db12,

    @SerialName("db24")
    Db24,
}
