package audio.tembra.core.drums

import audio.tembra.core.project.GainDb
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One sound's settings on a drum track (feature 014, spec FR-048): its level, silence to +6 dB, and its mute and solo
 * switches, which act among the sounds of that track only. Field order is the contract's wire order
 * (contracts/document-and-session.md §1.1). The level is held as it was written: like a pan, its range is a rule of
 * `ProjectEditor` (rejecting) and `ProjectValidator` (reporting), not of the constructor, so a document with a bad
 * level can still be reported; [gain] is the level everything else reads.
 */
@Serializable
data class SoundSetting(
    @SerialName("gainDb") val gainDb: Float = 0f,
    @SerialName("muted") val muted: Boolean = false,
    @SerialName("soloed") val soloed: Boolean = false,
) {
    /** True when the level is one the document may hold: silence to +6 dB. */
    val gainInRange: Boolean get() = isValidGain(gainDb)

    /** The level as a gain, held inside the range. */
    val gain: GainDb get() = GainDb.clamped(gainDb)

    companion object {
        val Default: SoundSetting = SoundSetting()

        fun isValidGain(gainDb: Float): Boolean = !gainDb.isNaN() && gainDb <= GainDb.MAX
    }
}
