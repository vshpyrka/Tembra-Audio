package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * The step field's one haptic (feature 014, spec FR-042; contracts/pads-ui.md §6.3): the platform's lightest tick,
 * once for each step a touch adds, removes or changes. Nothing else in the sequencer calls it: not a mouse, not a key,
 * not a sounding hit.
 */
@Stable
internal class StepHaptics(private val feedback: HapticFeedback) {
    fun tick() = feedback.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
}

@Composable
internal fun rememberStepHaptics(): StepHaptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback) { StepHaptics(feedback) }
}
