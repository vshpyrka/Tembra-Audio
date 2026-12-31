package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import kotlin.math.floor
import kotlin.math.nextDown
import kotlin.math.roundToInt

/**
 * A box of [size] dp at the window's top left for a Pads test that needs more room than a phone's window has (the grid
 * form asks for 1 012 dp): where the window is smaller, the density is lowered until the box fits, so everything in it
 * lies inside the window, takes pointer input and shows in a capture. The dp sizes that the layout's rules count with
 * are untouched ([fittedDensity]). [density] asks for a density of the test's own instead of the platform's, which the
 * host keeps where the window holds the box at it. [onDensity] tells the test the pixels of a dp it ended with.
 *
 * With [wholeTargets] a lowered density goes on down to a quarter, at which the dp the layout counts in fours (a target's
 * 44, a sound's pad, the sound column) are whole pixels. A fitted density is no device's, and at one like 0.809 the
 * column, the pad and two of its buttons, each rounded on its own, leave the third button 1.6 px short of 44 dp.
 */
@Composable
internal fun PadsHost(size: DpSize, fontScale: Float = 1f, density: Float? = null, wholeTargets: Boolean = false, onDensity: (Float) -> Unit = {}, content: @Composable () -> Unit) {
    val platform = density ?: LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fitted = fittedDensity(platform, constraints.maxWidth, constraints.maxHeight, size)
        val fit = if (wholeTargets && fitted < platform) floor(fitted * 4) / 4 else fitted
        onDensity(fit)
        CompositionLocalProvider(LocalDensity provides Density(fit, fontScale)) {
            Box(Modifier.size(size)) { content() }
        }
    }
}

/**
 * The density at which a box of [size] dp lies in [maxWidth] × [maxHeight] px: at most [platform], and one at which the
 * box's pixels read back as at least its dp. A box's dp become whole pixels, and a layout inside it reads its room back
 * by dividing them by the density: on the fold's inner screen, 2 076 px at the 2.0513835 that fits 1 012 dp read back
 * as 1 011.99994 dp, under the line the grid form's rule draws at 1 012 dp. The density steps down until both sides
 * read back whole; the box still fits, its pixels being no more.
 */
internal fun fittedDensity(platform: Float, maxWidth: Int, maxHeight: Int, size: DpSize): Float {
    var fit = minOf(platform, maxWidth / size.width.value, maxHeight / size.height.value)
    while (!readsBack(size.width.value, fit) || !readsBack(size.height.value, fit)) fit = fit.nextDown()
    return fit
}

/** Whether [dp] at [density], made whole pixels as a layout makes them, read back as at least [dp]. */
private fun readsBack(dp: Float, density: Float): Boolean = (dp * density).roundToInt() / density >= dp
