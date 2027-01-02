package audio.tembra.ui.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The 6 dp track of the tuner's noise gate (feature 006 research R9) and of the developer gallery's sliders, with the
 * gallery's 16 dp handle and the state layer's strength, which the Expressive handle shares. The other sliders take
 * [ExpressiveSliderDefaults].
 */
internal object TembraSliderDefaults {
    val TrackHeight: Dp = 6.dp
    val ThumbSize: Dp = 16.dp

    /** The handle's state layer on hover, press, drag and focus: `primary` at 16 %, twice the handle's diameter. */
    const val THUMB_HALO_ALPHA = 0.16f
    const val THUMB_HALO_SCALE = 2f
}
