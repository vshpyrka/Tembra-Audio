package audio.tembra.ui.pads

import androidx.compose.runtime.Immutable

/** The bar on show, from 0, with its [steps] (feature 014, spec FR-034): what one page of the step field draws. */
@Immutable
internal data class BarOnShow(val bar: Int, val steps: BarSteps)
