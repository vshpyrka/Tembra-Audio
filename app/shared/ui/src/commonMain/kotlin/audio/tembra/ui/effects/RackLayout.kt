package audio.tembra.ui.effects

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The form a rack's section takes (feature 013, contracts/effects-ui.md "Layout rules"; spec FR-017, FR-063), derived
 * from its size and never stored: in how many [columns] the cards stand, whether one card or any number may be open
 * ([singleOpen]), and whether an open card places its plot beside its knobs instead of above them ([plotBeside]).
 */
@Immutable
data class RackLayout(
    val columns: Int,
    val singleOpen: Boolean,
    val plotBeside: Boolean,
) {
    companion object {
        private val ANY_OPEN_MIN = 600.dp
        private val TWO_COLUMNS_MIN = 840.dp
        private val SHORT_MAX = 480.dp

        /**
         * The layout for a section [width] wide (the window's width on the two screens, the Timeline's content width
         * for the inline row) in a window [height] tall. The window's height is asked first: under 480 dp one card is
         * open with its plot beside its knobs at any width, a narrow window included, so that both fit between the
         * screen's header and the transport bar (spec FR-063). From 480 dp the width decides: one card at a time under
         * 600 dp, any number from 600 dp, two columns from 840 dp, the plot above the knobs in all three.
         */
        fun from(width: Dp, height: Dp): RackLayout = when {
            height < SHORT_MAX -> RackLayout(columns = 1, singleOpen = true, plotBeside = true)
            width < ANY_OPEN_MIN -> RackLayout(columns = 1, singleOpen = true, plotBeside = false)
            width < TWO_COLUMNS_MIN -> RackLayout(columns = 1, singleOpen = false, plotBeside = false)
            else -> RackLayout(columns = 2, singleOpen = false, plotBeside = false)
        }
    }
}
