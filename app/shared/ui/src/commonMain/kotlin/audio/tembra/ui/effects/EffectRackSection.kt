package audio.tembra.ui.effects

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.theme.TembraTheme

/**
 * A rack as the user meets it (feature 013, contracts/effects-ui.md "EffectRackSection", "Layout rules"; spec FR-002,
 * FR-003, FR-008, FR-011, FR-016, FR-045, FR-048, FR-063): the header, one card per effect in the rack's order, and
 * "Add effect" with its picker. An empty rack shows the one sentence that invites the first effect. The plain content
 * composable of both hosts (the track settings in their two forms and the master's screen) and of every test: state
 * in, [callbacks] out.
 *
 * The section takes the width it is given and the height its content needs, and never scrolls by itself: its host
 * scrolls it. [layout] is the host's (`RackLayout.from` of the section's own width and the window's height): the cards
 * stand in one column or, from 840 dp, in two, filled row by row; in a window shorter than 480 dp the open card puts
 * its plot beside its knobs, and [viewportHeight], the height of the host's viewport between the screen's header and
 * the transport bar, is what that card then fits into. [showHistory] puts Undo and Redo in the header, for the hosts
 * where Timeline's toolbar is not on show.
 *
 * The cards are composed by their effects, not their places, inside a `LookaheadScope`: a moved card, the cards that
 * make room for one that opens, closes, enters or leaves, and "Add effect" under them travel to their places over the
 * motion token's time (`Modifier.animateBounds`); an added card grows in and a removed one closes before it leaves
 * composition. Under reduce motion all of it is the new state at once.
 *
 * A card that enters after the user chose an effect in this section's picker is brought into its host's view (spec
 * FR-011), through the card's own `BringIntoViewRequester`: the state says nothing about it. A rack that arrives after
 * the section, and a card that returns by Undo, scroll nothing.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun EffectRackSection(
    rack: RackUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    layout: RackLayout,
    modifier: Modifier = Modifier,
    showHistory: Boolean = false,
    viewportHeight: Dp = Dp.Unspecified,
) {
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val animated = !motion.reduceMotion
    var pickerOpen by remember { mutableStateOf(false) }
    // Set by the picker, cleared by the card it brings: plain, another rack starts without it.
    val picked = remember(rack.target) { booleanArrayOf(false) }
    // The same time and easing as a card's body and an entering card take, so what moves keeps step with what grows.
    val travel = remember(motion) { BoundsTransform { _, _ -> tween(motion.standardDuration, easing = motion.standardEasing) } }
    LookaheadScope {
        val glide = if (animated) Modifier.animateBounds(lookaheadScope = this, boundsTransform = travel) else Modifier
        Column(modifier = modifier.fillMaxWidth()) {
            RackHeader(
                title = rack.title,
                on = rack.on,
                onOn = callbacks.onRackOn,
                canUndo = rack.canUndo,
                canRedo = rack.canRedo,
                onUndo = callbacks.onUndo,
                onRedo = callbacks.onRedo,
                showHistory = showHistory,
                modifier = Modifier.padding(bottom = spacing.sm),
            )
            if (rack.effects.isEmpty()) {
                Text(
                    text = when (rack.target) {
                        is RackTarget.Track -> EffectsCopy.emptyTrackRack
                        RackTarget.Master -> EffectsCopy.emptyMasterRack
                    },
                    style = TembraTheme.typography.bodyMedium,
                    color = TembraTheme.colors.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = spacing.sm),
                )
            }
            RackCards(
                rack = rack,
                callbacks = callbacks,
                telemetry = telemetry,
                layout = layout,
                viewportHeight = viewportHeight,
                picked = picked,
                animated = animated,
                glide = glide,
            )
            EffectPicker(
                expanded = pickerOpen,
                onDismiss = { pickerOpen = false },
                onPick = { type ->
                    picked[0] = true
                    callbacks.onAdd(type)
                },
                modifier = glide,
            ) {
                AddEffectButton(enabled = rack.canAdd, onAdd = { pickerOpen = true })
            }
        }
    }
}

/**
 * The rack's cards in their columns, and with motion the cards that have left the rack until they have closed.
 *
 * What is on show outlives the state for the length of an exit, so it is kept here, per rack, in plain holders that
 * each composition brings up to date from [rack]: the cards in their order, the last state of each, and what makes
 * each enter and leave. A card enters with motion when the picker brought it, or when it joins cards already on show
 * (a removal undone); a rack that arrives whole is simply there.
 */
@Composable
private fun RackCards(
    rack: RackUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    layout: RackLayout,
    viewportHeight: Dp,
    picked: BooleanArray,
    animated: Boolean,
    glide: Modifier,
) {
    val order = remember(rack.target) { ArrayList<EffectId>() }
    val last = remember(rack.target) { HashMap<EffectId, EffectUi>() }
    val visible = remember(rack.target) { HashMap<EffectId, MutableTransitionState<Boolean>>() }
    val present = rack.effects
    // Gone for good: at once without motion, and with it when the card has closed.
    val closed = order.filter { id ->
        present.none { it.id == id } && (!animated || visible[id].let { it == null || (it.isIdle && !it.currentState) })
    }
    for (id in closed) {
        order.remove(id)
        last.remove(id)
        visible.remove(id)
    }
    val entering = animated && (picked[0] || order.isNotEmpty())
    for (effect in present) {
        last[effect.id] = effect
        visible.getOrPut(effect.id) { MutableTransitionState(!entering) }.targetState = true
    }
    val leaving = order.filter { id -> present.none { it.id == id } }
    val shown = present.mapTo(ArrayList()) { it.id }
    for (id in leaving) {
        visible[id]?.targetState = false
        // Where it stood, so it closes in its place.
        shown.add(order.indexOf(id).coerceAtMost(shown.size), id)
    }
    order.clear()
    order.addAll(shown)
    CardColumns(columns = layout.columns) {
        for (id in shown) {
            // By the effect, not by its place: a card that moves stays the card it was. The key is the loop's whole
            // body: a `continue` before it puts every pass in a group of its own, and a reordered card is then built
            // anew in its new place instead of being moved there (seen on the simulator, 2026-11-22).
            key(id) {
                RackCard(
                    effect = last.getValue(id),
                    rack = rack,
                    callbacks = callbacks,
                    telemetry = telemetry,
                    layout = layout,
                    viewportHeight = viewportHeight,
                    picked = picked,
                    visible = visible.getValue(id),
                    leaving = id in leaving,
                    animated = animated,
                    glide = glide,
                )
            }
        }
    }
}

/**
 * One card in its place. It grows in and closes by [visible]; while it is [leaving] it takes no room in the layout
 * aimed at, travels nowhere and is nothing to a screen reader or a test. The card the picker has just added asks its
 * host to bring all of it into view: the size it will have, which the pass that looks ahead has measured.
 */
@Composable
private fun RackCard(
    effect: EffectUi,
    rack: RackUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    layout: RackLayout,
    viewportHeight: Dp,
    picked: BooleanArray,
    visible: MutableTransitionState<Boolean>,
    leaving: Boolean,
    animated: Boolean,
    glide: Modifier,
) {
    val motion = TembraTheme.motion
    val requester = remember { BringIntoViewRequester() }
    // True for the card that enters while the picker's choice waits for it; the cards already here never ask.
    val added = remember { picked[0] }
    // The card's whole width and height in pixels, as the pass that looks ahead measured them; zero until it has.
    val whole = remember { IntArray(2) }
    if (added) {
        LaunchedEffect(requester) {
            picked[0] = false
            // A frame, so the card is measured where it stands before its host is asked to scroll to it.
            withFrameNanos { }
            val target = if (whole[0] > 0 && whole[1] > 0) Rect(0f, 0f, whole[0].toFloat(), whole[1].toFloat()) else null
            requester.bringIntoView(target)
        }
    }
    // The slot travels; the card inside it grows in and closes.
    Box(
        modifier = (if (leaving) Modifier.clearAndSetSemantics { } else glide)
            .absentAhead(leaving)
            .bringIntoViewRequester(requester),
    ) {
        AnimatedVisibility(
            visibleState = visible,
            enter = if (animated) {
                expandVertically(tween(motion.standardDuration, easing = motion.standardEasing)) + fadeIn(tween(motion.standardDuration, easing = motion.standardEasing))
            } else {
                EnterTransition.None
            },
            exit = if (animated) {
                shrinkVertically(tween(motion.standardDuration, easing = motion.standardEasing)) + fadeOut(tween(motion.standardDuration, easing = motion.standardEasing))
            } else {
                ExitTransition.None
            },
        ) {
            EffectCard(
                effect = effect,
                index = effect.index,
                callbacks = callbacks,
                telemetry = telemetry,
                layout = layout,
                tempo = rack.tempo,
                signature = rack.signature,
                modifier = Modifier.fillMaxWidth().layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    if (isLookingAhead) {
                        whole[0] = placeable.width
                        whole[1] = placeable.height
                    }
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                },
                owner = rack.owner,
                viewportHeight = viewportHeight,
            )
        }
    }
}

/**
 * The cards side by side in [columns] columns of equal width, filled row by row (the first card in the first column,
 * the second in the second, the third under the first), each column as tight as its own cards allow. Every card is
 * followed by the rack's gap, which a card that is still growing from nothing takes on with its first pixels, so what
 * comes after the cards never jumps.
 */
@Composable
private fun CardColumns(columns: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val gap = TembraTheme.spacing.sm
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val count = columns.coerceAtLeast(1)
        val between = gap.roundToPx()
        val width = when {
            constraints.hasBoundedWidth -> constraints.maxWidth
            else -> (measurables.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0) * count + between * (count - 1)
        }
        val cell = ((width - between * (count - 1)) / count).coerceAtLeast(0)
        val placeables = measurables.map { it.measure(Constraints.fixedWidth(cell)) }
        val tops = IntArray(placeables.size)
        val heights = IntArray(count)
        placeables.forEachIndexed { place, placeable ->
            val column = place % count
            tops[place] = heights[column]
            heights[column] += placeable.height + minOf(between, placeable.height)
        }
        layout(width, heights.max()) {
            placeables.forEachIndexed { place, placeable -> placeable.placeRelative((place % count) * (cell + between), tops[place]) }
        }
    }
}
