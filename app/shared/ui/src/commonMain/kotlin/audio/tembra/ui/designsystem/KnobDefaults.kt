package audio.tembra.ui.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The knob's fixed sizes and default steps (feature 013, research R20; spec FR-018, FR-019): the 40 dp dial feature 012
 * drew for the pan knob, 200 dp of drag from the origin to the end of the travel, a hundredth of the travel per step
 * and a tenth per page. A knob's default home is its origin ([KnobOrigin.travel]).
 */
internal object KnobDefaults {
    val Size: Dp = 40.dp
    val ArcStroke: Dp = 3.dp
    val PointerStroke: Dp = 2.dp

    /** A vertical drag of this length turns the knob from its origin to the end of its travel ([KnobOrigin.reach]). */
    val DragDistance: Dp = 200.dp

    /** One arrow key or wheel notch: a hundredth of the travel (spec FR-019's step for times and ratios). */
    const val Step: Float = 0.01f

    /** Page Up or Page Down: a tenth of the travel. */
    const val Page: Float = 0.1f
}
