package audio.tembra.core.effects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One band of the equaliser (feature 013, spec FR-024): its switch, its type, a frequency 20 Hz…20 kHz, a gain
 * −18…+18 dB, a width 0.3…12 (a higher figure is narrower) and a slope. A setting the band's type does not use is
 * kept, so a gain returns with a type that has one. Field order is the wire order and the ABI's.
 */
@Serializable
data class EqBand(
    @SerialName("on") val on: Boolean = true,
    @SerialName("type") val type: EqBandType,
    @SerialName("frequency") val frequencyHz: Float,
    @SerialName("gain") val gainDb: Float = 0f,
    @SerialName("width") val width: Float = 1f,
    @SerialName("slope") val slope: EqSlope = EqSlope.Db12,
)
