package audio.tembra.ui.tuner

import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.round
import audio.tembra.core.tuner.GuitarStringCount
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.roundToInt

/**
 * The motion of the string count coming or going in the phone's controls row (guitar to cello and back), with the
 * cards' timing: the count fades in where it stands or out where it stood, and the picker is drawn gliding to its new
 * place and width while the row's layout is always the settled one, so nothing else in the row moves. Six strings to
 * seven moves nothing.
 */
@Composable
internal fun rememberStringCountMotion(guitarStrings: GuitarStringCount?): StringCountMotion {
    val motion = TembraTheme.motion
    val transition = updateTransition(guitarStrings, label = "stringCount")
    return remember(transition, motion) { StringCountMotion(transition, motion) }
}

/** The modifiers of [rememberStringCountMotion]; only the count coming or going travels, a resized window lays out at once. */
@Stable
internal class StringCountMotion(private val transition: Transition<GuitarStringCount?>, private val motion: TembraMotion) {
    // Where the count was last placed, in its scope's coordinates: written and read in placement only, so not state.
    private var place = IntRect.Zero

    // The count's last measured width, in every pass (lookahead included): written and read in layout only, so not state.
    private var countWidth = 0

    /** The count on its way out, until it has faded. */
    val leaving: GuitarStringCount?
        get() = if (transition.targetState == null) transition.currentState else null

    /**
     * The picker beside the count: laid out where the row puts it, so nothing else in the row moves, but drawn from where
     * the count's room ends while the count comes or goes; [gap] is the row's gap after the count.
     */
    @Composable
    fun beside(gap: Dp): Modifier {
        val presence = transition.animateFloat({ tween(motion.effectiveDuration, easing = motion.standardEasing) }, label = "picker") { if (it != null) 1f else 0f }
        return Modifier.layout { measurable, constraints ->
            val settled = if (transition.targetState != null) 1f else 0f
            // How far the drawn picker reaches past (positive) or stops short of (negative) its start edge.
            val extension = if (isLookingAhead || !constraints.hasFixedWidth) 0 else ((settled - presence.value) * (countWidth + gap.roundToPx())).roundToInt()
            if (extension == 0) {
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            } else {
                val width = constraints.maxWidth
                val drawn = (width + extension).coerceAtLeast(0)
                val placeable = measurable.measure(constraints.copy(minWidth = drawn, maxWidth = drawn))
                layout(width, placeable.height) { placeable.placeRelative(-extension, 0) }
            }
        }
    }

    /** The count in the row: it fades in when it joins, and records where it stands in [scope]. */
    @Composable
    fun present(scope: LookaheadScope): Modifier = fade().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        countWidth = placeable.width
        val approaching = !isLookingAhead
        layout(placeable.width, placeable.height) {
            val own = coordinates
            if (approaching && own != null) {
                val topLeft = with(scope) { lookaheadScopeCoordinates }.localPositionOf(own, Offset.Zero).round()
                place = IntRect(topLeft, IntSize(placeable.width, placeable.height))
            }
            placeable.place(0, 0)
        }
    }

    /** The count on its way out: it fades where it last stood in [scope], takes no room and says nothing to accessibility. */
    @Composable
    fun gone(scope: LookaheadScope): Modifier = Modifier.clearAndSetSemantics {}.layout { measurable, _ ->
        val at = place
        val placeable = measurable.measure(Constraints.fixed(at.width, at.height))
        layout(0, 0) {
            val own = coordinates ?: return@layout
            placeable.place(at.topLeft - with(scope) { lookaheadScopeCoordinates }.localPositionOf(own, Offset.Zero).round())
        }
    }.then(fade())

    @Composable
    private fun fade(): Modifier {
        val alpha = transition.animateFloat({ tween(motion.effectiveDuration, easing = motion.standardEasing) }, label = "stringCount") { count ->
            if (count != null) 1f else 0f
        }
        return Modifier.graphicsLayer { this.alpha = alpha.value }
    }
}
