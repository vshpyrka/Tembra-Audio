package audio.tembra.ui.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The tuner's noise gate and the developer gallery's sliders (feature 006 research R9): the 6 dp track and the 16 dp
 * handle with its state layer, whose strength the Expressive handle shares. The other sliders take
 * [ExpressiveSliderDefaults].
 */
internal object TembraSliderDefaults {
    val TrackHeight: Dp = 6.dp
    val ThumbSize: Dp = 16.dp

    /** The handle's state layer on hover, press, drag and focus: `primary` at 16 %, twice the handle's diameter. */
    const val THUMB_HALO_ALPHA = 0.16f
    const val THUMB_HALO_SCALE = 2f
}
