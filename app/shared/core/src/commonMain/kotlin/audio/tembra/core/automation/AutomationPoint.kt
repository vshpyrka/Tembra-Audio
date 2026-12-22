package audio.tembra.core.automation

import audio.tembra.core.curve.Bend
import audio.tembra.core.project.Beats
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One point of a curve (feature 015, spec FR-001, FR-027; data-model.md §1.3): its place in [beats], at or after zero,
 * the setting's [value] there in the control's own unit (a volume in dB, a pan from −100 to 100, a frequency in Hz;
 * never a fraction of the travel, spec FR-060), and the [bend] of the stretch that follows it. No bend is the straight
 * line; the last point of a curve has none.
 */
@Serializable
data class AutomationPoint(
    @SerialName("beats") val beats: Beats,
    @SerialName("value") val value: Float,
    @SerialName("bend") val bend: Bend? = null,
)
