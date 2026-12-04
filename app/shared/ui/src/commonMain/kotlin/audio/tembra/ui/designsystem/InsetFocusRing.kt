package audio.tembra.ui.designsystem

import androidx.compose.material3.RippleDefaults
import androidx.compose.material3.RippleThemeConfiguration

/**
 * Material's inset focus ring for its own components: keyboard focus strokes a ring inside the focused item's
 * indicator instead of Material's default faint state layer, so the icon-only navigation items keep a visible focus
 * indicator (Constitution IV, spec FR-014).
 */
internal val InsetFocusRing: RippleThemeConfiguration
    get() = RippleDefaults.InsetFocusRingThemeConfiguration
