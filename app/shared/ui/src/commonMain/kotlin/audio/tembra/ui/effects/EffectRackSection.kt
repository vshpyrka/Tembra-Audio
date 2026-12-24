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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.perf.traceFirstDraw
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.ui.theme.TembraTheme
import kotlinx.coroutines.flow.first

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
    spectrum: SpectrumTelemetry,
    layout: RackLayout,
    modifier: Modifier = Modifier,
    showHistory: Boolean = false,
    viewportHeight: Dp = Dp.Unspecified,
    /** The automation its screen shares with the knobs of the cards (feature 015); none, and they are what they were. */
    controls: ControlAutomation = ControlAutomation.None,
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
                // "Effects" on every host (spec FR-003): the master's screen carries "Master" in its own title.
                title = EffectsCopy.effects,
                on = rack.on,
                onOn = callbacks.onRackOn,
                canUndo = rack.canUndo,
                canRedo = rack.canRedo,
                onUndo = callbacks.onUndo,
                onRedo = callbacks.onRedo,
                showHistory = showHistory,
                // The first frame with the rack drawn (contracts/perf-instrumentation.md): a track's, or the master's.
                modifier = Modifier.padding(bottom = spacing.sm).traceFirstDraw(
                    when (rack.target) {
                        is RackTarget.Track -> PerfSection.TIMELINE_RACK_OPEN
                        RackTarget.Master -> PerfSection.TIMELINE_MASTER_RACK_OPEN
                    },
                ),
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
                spectrum = spectrum,
                layout = layout,
                viewportHeight = viewportHeight,
                controls = controls,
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
    spectrum: SpectrumTelemetry,
    layout: RackLayout,
    viewportHeight: Dp,
    controls: ControlAutomation,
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
    // A move: the cards that were here and still are stand in another order. The layout that places them anew is what
    // `RackController.move` began (contracts/perf-instrumentation.md, `timeline.cardMove`).
    val moved = remember(rack.target) { booleanArrayOf(false) }
    if (order.filter { it in shown } != shown.filter { it in order }) moved[0] = true
    for (id in leaving) {
        visible[id]?.targetState = false
        // Where it stood, so it closes in its place.
        shown.add(order.indexOf(id).coerceAtMost(shown.size), id)
    }
    order.clear()
    order.addAll(shown)
    CardColumns(columns = layout.columns, moved = moved) {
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
                    spectrum = spectrum,
                    layout = layout,
                    viewportHeight = viewportHeight,
                    controls = controls,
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
 * host to bring it into view once it has grown to its size.
 */
@Composable
private fun RackCard(
    effect: EffectUi,
    rack: RackUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    spectrum: SpectrumTelemetry,
    layout: RackLayout,
    viewportHeight: Dp,
    controls: ControlAutomation,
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
    if (added) {
        LaunchedEffect(requester) {
            picked[0] = false
            // Once the card has grown to its size: a host scrolls no farther than its content reaches at that moment.
            snapshotFlow { visible.isIdle && visible.currentState }.first { it }
            // A frame, so the card is measured where it stands before its host is asked to scroll to it.
            withFrameNanos { }
            requester.bringIntoView()
        }
    }
    // The slot travels; the card inside it grows in and closes.
    Box(
        modifier = (if (leaving) Modifier.clearAndSetSemantics { } else glide)
            .absentAhead(leaving)
            .bringIntoViewRequester(requester)
            // The card the picker brought: its first draw ends what `RackController.add` began (`timeline.effectAdd`).
            .then(if (added) Modifier.traceFirstDraw(PerfSection.TIMELINE_EFFECT_ADD) else Modifier),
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
                spectrum = spectrum,
                layout = layout,
                tempo = rack.tempo,
                signature = rack.signature,
                modifier = Modifier.fillMaxWidth(),
                owner = rack.owner,
                viewportHeight = viewportHeight,
                controls = controls,
                rack = rack.target,
            )
        }
    }
}

/**
 * The cards side by side in [columns] columns of equal width, filled row by row (the first card in the first column,
 * the second in the second, the third under the first), each column as tight as its own cards allow. Every card is
 * followed by the rack's gap, which a card that is still growing from nothing takes on with its first pixels, so what
 * comes after the cards never jumps. [moved] is raised by the composition that reordered the cards: the measure that
 * follows it, which settles where each card will stand, is the `timeline.cardMove` section, and lowers it again.
 */
@Composable
private fun CardColumns(columns: Int, moved: BooleanArray, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val gap = TembraTheme.spacing.sm
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val count = columns.coerceAtLeast(1)
        val between = gap.roundToPx()
        if (moved[0]) {
            moved[0] = false
            PerfTrace.section(PerfSection.TIMELINE_CARD_MOVE) { arrange(measurables, constraints, count, between) }
        } else {
            arrange(measurables, constraints, count, between)
        }
    }
}

/** Measures the cards at the width of one of [count] columns [between] apart and stacks each column from its top. */
private fun MeasureScope.arrange(measurables: List<Measurable>, constraints: Constraints, count: Int, between: Int): MeasureResult {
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
    // Inside what the host allows: a layout that reports more is centred on the room it was given, and in a host that
    // does not scroll and is shorter than its rack the cards then rose over the section's header (a tap on the rack's
    // switch opened the first card). The cards keep their places from the top and run out of such a host at its foot.
    return layout(width, constraints.constrainHeight(heights.max())) {
        placeables.forEachIndexed { place, placeable -> placeable.placeRelative((place % count) * (cell + between), tops[place]) }
    }
}
