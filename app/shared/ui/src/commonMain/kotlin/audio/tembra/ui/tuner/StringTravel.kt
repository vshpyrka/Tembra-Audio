package audio.tembra.ui.tuner

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.round
import audio.tembra.core.tuner.TargetString
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme

/**
 * The motion of a change of [strings] (six strings to seven and back, guitar to cello): what stays glides to its new
 * place, a string that joins fades in and one that leaves fades out where it stood.
 */
@Composable
internal fun rememberStringTravel(strings: List<TargetString>): StringTravel {
    val motion = TembraTheme.motion
    val transition = updateTransition(strings, label = "strings")
    return remember(transition, motion) { StringTravel(transition, motion) }
}

/** The modifiers of [rememberStringTravel]; only a change of strings travels, a resized window lays out at once. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Stable
internal class StringTravel(private val transition: Transition<List<TargetString>>, private val motion: TembraMotion) {
    // Where each card was last drawn, in its scope's coordinates: written and read in placement only, so not state.
    private val places = HashMap<String, IntRect>()

    private val bounds = BoundsTransform { _, _ ->
        if (transition.currentState != transition.targetState) tween(motion.effectiveDuration, easing = motion.standardEasing) else snap()
    }

    /** Moves what it modifies to its new place in [scope] when the strings change. */
    fun glide(scope: LookaheadScope): Modifier = Modifier.animateBounds(lookaheadScope = scope, boundsTransform = bounds)

    /** The strings on their way out, until they have faded. */
    val leaving: List<TargetString>
        get() = transition.currentState.filter { old -> transition.targetState.none { it.numeral == old.numeral } }

    /** A card in the grid: it glides in [scope], and fades in when its string joins. */
    @Composable
    fun present(scope: LookaheadScope, string: TargetString): Modifier = glide(scope).then(fade(string)).layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val approaching = !isLookingAhead
        layout(placeable.width, placeable.height) {
            val own = coordinates
            if (approaching && own != null) {
                val topLeft = with(scope) { lookaheadScopeCoordinates }.localPositionOf(own, Offset.Zero).round()
                places[string.numeral] = IntRect(topLeft, IntSize(placeable.width, placeable.height))
            }
            placeable.place(0, 0)
        }
    }

    /** A card on its way out: it fades where it last stood in [scope], takes no room and says nothing to accessibility. */
    @Composable
    fun gone(scope: LookaheadScope, string: TargetString): Modifier = Modifier.clearAndSetSemantics {}.layout { measurable, _ ->
        val place = places[string.numeral] ?: IntRect.Zero
        val placeable = measurable.measure(Constraints.fixed(place.width, place.height))
        layout(0, 0) {
            val own = coordinates ?: return@layout
            placeable.place(place.topLeft - with(scope) { lookaheadScopeCoordinates }.localPositionOf(own, Offset.Zero).round())
        }
    }.then(fade(string))

    @Composable
    private fun fade(string: TargetString): Modifier {
        val alpha = transition.animateFloat({ tween(motion.effectiveDuration, easing = motion.standardEasing) }, label = "card") { strings ->
            if (strings.any { it.numeral == string.numeral }) 1f else 0f
        }
        return Modifier.graphicsLayer { this.alpha = alpha.value }
    }
}
