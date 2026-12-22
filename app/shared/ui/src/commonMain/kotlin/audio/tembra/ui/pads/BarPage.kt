package audio.tembra.ui.pads

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import audio.tembra.ui.theme.TembraTheme

/**
 * The step field's page (feature 014, contracts/pads-ui.md §5; spec FR-034, FR-068): [content] for the bar on show,
 * and, when another bar comes on show, the new bar's page coming in from the side it lies on while the old one fades
 * out the other way; at once under reduce motion. The pads, the sounds' controls and the chips stay where they are.
 *
 * `compose-animations`: each page is drawn from the target its lambda receives, so the bar that leaves keeps its own
 * steps while it goes; the pages are told apart by the bar alone ([BarOnShow.bar] as the content key), so a hit added
 * to the bar on show changes its page in place and animates nothing.
 */
@Composable
internal fun BarPage(page: BarOnShow, modifier: Modifier = Modifier, content: @Composable (BarOnShow) -> Unit) {
    val motion = TembraTheme.motion
    AnimatedContent(
        targetState = page,
        modifier = modifier.clipSideways(),
        transitionSpec = {
            val change = if (motion.reduceMotion) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                val forward = targetState.bar > initialState.bar
                val enter = slideInHorizontally(tween(motion.standardDuration, easing = motion.standardEasing)) { width -> if (forward) width / PAGE_SHIFT else -width / PAGE_SHIFT }
                val exit = slideOutHorizontally(tween(motion.standardDuration, easing = motion.standardEasing)) { width -> if (forward) -width / PAGE_SHIFT else width / PAGE_SHIFT }
                (enter + fadeIn(tween(motion.standardDuration))) togetherWith (exit + fadeOut(tween(motion.standardDuration)))
            }
            // Both pages fill the field's place: there is no size to animate.
            change using null
        },
        contentKey = { it.bar },
        label = "padsBar",
    ) { shown -> content(shown) }
}

/** How far a page moves while it comes or goes: an eighth of the field, enough to say which way the bars lie. */
private const val PAGE_SHIFT = 8

/**
 * The pages are cut at the field's sides, where they come and go, and nowhere else: a clip in the draw phase, not a
 * layer's, so the steps' last line, which may reach a pixel past the field where the form's measures round, is drawn
 * and reported whole, as it was before the pages.
 */
private fun Modifier.clipSideways(): Modifier = drawWithContent {
    clipRect(left = 0f, top = -size.height, right = size.width, bottom = size.height * 2) { this@drawWithContent.drawContent() }
}
