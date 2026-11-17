package audio.tembra.core.effects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The distortion's character (feature 013, spec FR-021): rounded and lopsided, rounded and even, or straight with
 * flat tops. The declaration order is the ABI's choice number (0 Tube, 1 Tape, 2 Clip; contracts/effect-dsp.md).
 */
@Serializable
enum class DistortionCharacter {
    @SerialName("tube")
    Tube,

    @SerialName("tape")
    Tape,

    @SerialName("clip")
    Clip,
}
