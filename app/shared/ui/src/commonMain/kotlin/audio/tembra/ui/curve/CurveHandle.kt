package audio.tembra.ui.curve

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import audio.tembra.core.curve.HandleLimit
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.designsystem.TembraTooltip
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.hoverArea
import audio.tembra.ui.designsystem.testTagIfSet
import audio.tembra.ui.shortcuts.EffectShortcuts
import audio.tembra.ui.shortcuts.KeyInput
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.ShortcutCatalogue
import audio.tembra.ui.shortcuts.ShortcutDispatcher
import audio.tembra.ui.shortcuts.ShortcutScope
import audio.tembra.ui.shortcuts.ShortcutTargets
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.roundToInt

/**
 * The handle of one point on a plot (feature 013, contracts/curve-toolkit.md §B, contracts/effects-ui.md "Gestures",
 * "Keyboard", "Semantics and anchors", "Design conformance"; spec FR-006, FR-014, FR-020, FR-043, FR-046, FR-048,
 * FR-064 to FR-066; research R4): a focusable 44 dp box laid over the plot, centred on [position], a point of the
 * plot's unit square (`x` from the left, `y` from the bottom) that [transform] turns into pixels. It knows points and
 * nothing of effects: the caller says where it stands and what its moves mean.
 *
 * **Where it stands.** [position] is read when the box is placed (`offset { }`), never while composing, so a point that
 * moves each frame (a drag, a glide) moves the box without recomposing it. The plot sets [transform] when it is
 * measured, before its handles are placed, and lays its handles out from its own top left corner (a `Box` over the
 * plot does); a handle takes no room there, its root is a point at that corner.
 *
 * **Drag.** A drag in any direction past the touch slop is the handle's and its moves are consumed from then on, so
 * nothing scrolls under it; a move inside the slop is not consumed, and a drag that starts beside the box never reaches
 * it. Each move reports through [onDrag] where the finger has carried the point, in the unit square and as [limit] allows it:
 * the finger's own place on the plot, less its distance from the point at the touch, whatever point the caller shows in
 * answer (one held on a curve or in a range does not pull the finger's count with it). Every move arrives, also while
 * the box keeps pace with the finger. The drag runs inside the `timeline.curveDrag` animation section and ends with one
 * [onSettled], also when the handle leaves the composition under the finger (FR-006). A double tap calls [onHome] and
 * settles.
 *
 * **Steps.** Left and Right call [onStep] with -1 or 1 along the first direction, Up and Down along the second, for a
 * handle that has that direction ([horizontal], [vertical]); the arrows of a direction it lacks are not consumed. Page
 * Up and Page Down call [onPage] with 1 and -1, Home calls [onHome]. A wheel notch is one step, away from the user for
 * more, along the vertical direction or along the horizontal one where that is the only one; a notch the host has
 * consumed is not the handle's. Every key and notch ends with [onStepped] and is consumed.
 *
 * **Look.** The node is `lavenderPrimary` with an `onSurface` centre, a ring alone while its subject is not [on], with
 * [number] drawn in its middle when given. Pressed, dragged or focused it grows and is surrounded by the `clipGlow`
 * over the motion token's standard time, at once under reduce motion (FR-048), and shows [readout] by it in
 * `tabularParam` on `surfaceLevel4` with a `seam` border: above it, or under it, or beside it, the first of these that
 * lies inside the plot and over none of the plot's [others] handles ([readoutPlace]). Hover shows the hover
 * layer and, as focus does, the tooltip ([description]); keyboard focus draws the `primary` ring. All four states come
 * through [interactionSource], which the handle's own touch feeds with press and drag interactions.
 *
 * **Semantics.** [description] names it and [words], the readout as it is said, is its state; `progressBarRangeInfo` and `setProgress` work over
 * its first direction, the horizontal one unless it only moves up and down, and a set is a settled gesture. A handle
 * with both directions offers its second one as the two custom actions [raiseLabel] and [lowerLabel], each a step. A
 * handle that is not [enabled] says so, takes no input and still names itself under a pointer. The readout carries the
 * tag `<testTag>.readout`.
 */
@Composable
internal fun CurveHandle(
    position: () -> Offset,
    transform: PlotTransform,
    onDrag: (x: Float, y: Float) -> Unit,
    onSettled: () -> Unit,
    onStep: (dx: Int, dy: Int) -> Unit,
    onPage: (direction: Int) -> Unit,
    onHome: () -> Unit,
    description: String,
    readout: String,
    modifier: Modifier = Modifier,
    /** Whether the handle's subject changes along the plot's width: Left, Right and the semantics' progress. */
    horizontal: Boolean = true,
    /** Whether the handle's subject changes along the plot's height: Up, Down and the wheel. */
    vertical: Boolean = true,
    limit: HandleLimit = HandleLimit.None,
    /** What ends a key or wheel step: [onSettled], unless the caller closes a run of steps itself (spec FR-014). */
    onStepped: () -> Unit = onSettled,
    /** The handle's state as a screen reader says it: [readout], unless its words differ from what is written ("+4.2 dB" for "+4.2dB"). */
    words: String = readout,
    /** The plot's other handles, which the readout keeps clear of (spec SC-010). */
    others: HandlePlaces = HandlePlaces.None,
    raiseLabel: String? = null,
    lowerLabel: String? = null,
    number: Int? = null,
    on: Boolean = true,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    require(horizontal || vertical) { "A handle moves along at least one direction" }
    val colors = TembraTheme.colors
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val numberStyle = TembraTheme.typographyExtras.tabularParam
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val pressed by source.collectIsPressedAsState()
    val dragged by source.collectIsDraggedAsState()
    val marked = enabled && (pressed || dragged || focused)
    val currentPosition by rememberUpdatedState(position)
    val currentLimit by rememberUpdatedState(limit)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnSettled by rememberUpdatedState(onSettled)
    val currentOnStep by rememberUpdatedState(onStep)
    val currentOnPage by rememberUpdatedState(onPage)
    val currentOnStepped by rememberUpdatedState(onStepped)
    val currentOnHome by rememberUpdatedState(onHome)
    val currentHorizontal by rememberUpdatedState(horizontal)
    val currentVertical by rememberUpdatedState(vertical)
    // The readout changes with every frame of a drag: it is read where it is shown and said, so that alone follows it.
    val currentReadout = rememberUpdatedState(readout)
    val currentWords = rememberUpdatedState(words)
    val held = remember { mutableStateOf(false) }
    val limited = remember { FloatArray(2) }
    val reported = remember { FloatArray(2) }
    // Where the box was last placed on the plot, in pixels: written when it is placed, read by the drag.
    val placedAt = remember { IntArray(2) }
    val box = spacing.touchTargetMin
    val node = daw.lavenderPrimary
    val centre = colors.onSurface
    val digit = if (on) colors.inverseOnSurface else daw.lavenderPrimary
    val glow = daw.clipGlow
    val glowReach = daw.clipGlowBlur
    val ringColor = colors.primary
    val ringWidth = spacing.focusRingWidth

    /** Reports the plot position ([x], [y]) as the limit allows it. */
    fun report(x: Float, y: Float) {
        currentLimit.apply(x, y, limited)
        currentOnDrag(limited[0], limited[1])
    }

    /** The finger's place on the plot in pixels: reported as the limit allows it, unless that is the point just reported. */
    fun follow(pixelX: Float, pixelY: Float) {
        currentLimit.apply(transform.unitX(pixelX), transform.unitY(pixelY), limited)
        if (limited[0] == reported[0] && limited[1] == reported[1]) return
        reported[0] = limited[0]
        reported[1] = limited[1]
        currentOnDrag(limited[0], limited[1])
    }

    fun stepBy(dx: Int, dy: Int) {
        currentOnStep(dx, dy)
        currentOnStepped()
    }

    fun pageBy(direction: Int) {
        currentOnPage(direction)
        currentOnStepped()
    }

    /** Ends the gesture that holds the handle, once: the finger lifted, or the handle left under it (FR-006). */
    fun release() {
        if (!held.value) return
        held.value = false
        currentOnSettled()
    }

    DisposableEffect(held) {
        onDispose { release() }
    }

    // What the handle's keys do, as the target of the catalogue's `Effects` scope (FR-065): a step along a direction
    // the handle has; the arrows of a direction it lacks are declined, so they stay with what lies behind it. Built
    // once; it reads the handle's latest directions and callbacks when a key arrives.
    val platform = LocalShortcutPlatform.current
    val keys = remember {
        object : EffectShortcuts {
            override fun step(dx: Int, dy: Int): Boolean {
                if ((dx != 0 && !currentHorizontal) || (dy != 0 && !currentVertical)) return false
                stepBy(dx, dy)
                return true
            }

            override fun page(direction: Int): Boolean = true.also { pageBy(direction) }

            override fun home(): Boolean = true.also {
                currentOnHome()
                currentOnStepped()
            }
        }
    }

    // One value follows one state, read in the draw phase only: 0 at rest, 1 when the handle is marked.
    val mark = animateFloatAsState(
        targetValue = if (marked) 1f else 0f,
        animationSpec = if (motion.reduceMotion) snap() else tween(motion.standardDuration, easing = motion.standardEasing),
        label = "curveHandleMark",
    )
    val numberLayout = if (number == null) {
        null
    } else {
        val measurer = rememberTextMeasurer()
        val fontScale = LocalDensity.current.fontScale
        // The number is part of the picture, as the node is: it keeps its size at every font scale (the description names it).
        remember(number, numberStyle, fontScale, measurer) {
            measurer.measure(
                text = number.toString(),
                style = numberStyle.copy(fontSize = numberStyle.fontSize / fontScale, lineHeight = numberStyle.lineHeight / fontScale),
            )
        }
    }
    // The second direction of a handle that has both, for a screen reader: its first one is the progress.
    val actions = remember(horizontal, vertical, raiseLabel, lowerLabel) {
        if (!horizontal || !vertical) {
            null
        } else {
            listOfNotNull(
                raiseLabel?.let { label ->
                    CustomAccessibilityAction(label) {
                        stepBy(0, 1)
                        true
                    }
                },
                lowerLabel?.let { label ->
                    CustomAccessibilityAction(label) {
                        stepBy(0, -1)
                        true
                    }
                },
            ).takeIf { it.isNotEmpty() }
        }
    }

    // The caller's modifier and the handle's place sit on the tooltip's own root, so the tooltip is anchored to the box.
    TembraTooltip(
        text = description,
        interactionSource = source,
        modifier = modifier
            // A marked handle and its readout are drawn over the plot's other handles.
            .zIndex(if (marked) 1f else 0f)
            .then(if (enabled) SteadyPointerElement else Modifier)
            // The handle takes no room in the plot: its root stays a point at the plot's corner, the box is placed from there.
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(0, 0) { placeable.place(0, 0) }
            }
            .offset {
                val at = position()
                val half = box.toPx() / 2
                placedAt[0] = (transform.pixelX(at.x) - half).toPixel()
                placedAt[1] = (transform.pixelY(at.y) - half).toPixel()
                IntOffset(placedAt[0], placedAt[1])
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .testTagIfSet(testTag)
                    .focusIdentity(testTag)
                    .hoverArea(hovered && enabled, box / 2)
                    .size(box)
                    // A disabled handle still reports hover, so it still names itself.
                    .hoverable(source)
                    .focusable(enabled = enabled, interactionSource = source)
                    .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier.alpha(DISABLED_ALPHA))
                    .drawWithCache {
                        val middle = Offset(size.width / 2, size.height / 2)
                        val rest = RestRadius.toPx()
                        val grown = MarkedRadius.toPx()
                        val rim = RimWidth.toPx()
                        val rimStroke = Stroke(rim)
                        val glowRadius = grown + glowReach.toPx()
                        // Solid under the marked node, fading to nothing at its reach: drawn, never a shadow.
                        val glowBrush = Brush.radialGradient(
                            0f to glow,
                            grown / glowRadius to glow,
                            1f to glow.copy(alpha = 0f),
                            center = middle,
                            radius = glowRadius,
                        )
                        val ring = ringWidth.toPx()
                        val ringStroke = Stroke(ring)
                        val numberAt = numberLayout?.let { Offset(middle.x - it.size.width / 2f, middle.y - it.size.height / 2f) }
                        onDrawBehind {
                            val amount = mark.value
                            val radius = rest + (grown - rest) * amount
                            if (amount > 0f) drawCircle(glowBrush, radius = glowRadius, center = middle, alpha = amount)
                            if (on) {
                                drawCircle(node, radius = radius, center = middle)
                                drawCircle(centre, radius = radius - rim, center = middle)
                            } else {
                                drawCircle(node, radius = radius - rim / 2, center = middle, style = rimStroke)
                            }
                            if (numberLayout != null && numberAt != null) drawText(numberLayout, color = digit, topLeft = numberAt)
                            if (focused) drawCircle(ringColor, radius = size.minDimension / 2 - ring / 2, center = middle, style = ringStroke)
                        }
                    }
                    .then(
                        if (!enabled) {
                            Modifier
                        } else {
                            Modifier
                                // The handlers read the latest callbacks through `rememberUpdatedState`: a caller's new lambdas never restart them.
                                .pointerInput(transform, source) {
                                    awaitEachGesture {
                                        // The tap detector below consumes the down; the drag still starts from it (the knob's pattern).
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        // A secondary press is its host's (a card's menu at the pointer), never a press of the handle.
                                        if (currentEvent.buttons.isSecondaryPressed) return@awaitEachGesture
                                        val press = PressInteraction.Press(down.position)
                                        source.tryEmit(press)
                                        var dragging: DragInteraction.Start? = null
                                        // From the point to the finger, in the plot's pixels, as it was when the slop was passed.
                                        var grabX = 0f
                                        var grabY = 0f
                                        try {
                                            val start = awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                                                change.consume()
                                                val at = currentPosition()
                                                // The finger's place on the plot is the box's place there plus the finger's place in the box.
                                                grabX = placedAt[0] + change.position.x - overSlop.x - transform.pixelX(at.x)
                                                grabY = placedAt[1] + change.position.y - overSlop.y - transform.pixelY(at.y)
                                                reported[0] = Float.NaN
                                                reported[1] = Float.NaN
                                                held.value = true
                                                follow(placedAt[0] + change.position.x - grabX, placedAt[1] + change.position.y - grabY)
                                            }
                                            if (start != null) {
                                                dragging = DragInteraction.Start().also { source.tryEmit(it) }
                                                PerfTrace.animation(PerfSection.TIMELINE_CURVE_DRAG) {
                                                    drag(start.id) { change ->
                                                        change.consume()
                                                        follow(placedAt[0] + change.position.x - grabX, placedAt[1] + change.position.y - grabY)
                                                    }
                                                }
                                            }
                                        } finally {
                                            // Also when the gesture is cut short: the handler restarted, the handle disabled under the finger.
                                            dragging?.let { source.tryEmit(DragInteraction.Stop(it)) }
                                            source.tryEmit(PressInteraction.Release(press))
                                            release()
                                        }
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectTapGestures(onDoubleTap = {
                                        currentOnHome()
                                        currentOnSettled()
                                    })
                                }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            if (event.type != PointerEventType.Scroll) continue
                                            // A host that takes the wheel over its handles (a band's width) consumes it on the way down.
                                            if (event.changes.any { it.isConsumed }) continue
                                            val delta = event.changes.sumOf { it.scrollDelta.y.toDouble() }
                                            if (delta == 0.0) continue
                                            val direction = if (delta < 0) 1 else -1
                                            if (currentVertical) stepBy(0, direction) else stepBy(direction, 0)
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                }
                                // The handle's keys are the catalogue's `Effects` scope, and the handle is their target.
                                .onKeyEvent { event ->
                                    val action = ShortcutCatalogue.match(KeyInput.of(event), ShortcutScope.Effects, platform) ?: return@onKeyEvent false
                                    ShortcutDispatcher.dispatch(action, ShortcutTargets(effects = keys))
                                }
                        },
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = description
                        stateDescription = currentWords.value
                        val at = position()
                        progressBarRangeInfo = ProgressBarRangeInfo((if (horizontal) at.x else at.y).toProgress(), 0f..1f, 0)
                        if (enabled) {
                            setProgress { next ->
                                val now = position()
                                if (horizontal) report(next.toProgress(), now.y) else report(now.x, next.toProgress())
                                currentOnSettled()
                                true
                            }
                            if (actions != null) customActions = actions
                        } else {
                            disabled()
                        }
                    },
            )
            if (marked) {
                HandleReadout(
                    readout = { currentReadout.value },
                    position = position,
                    transform = transform,
                    others = others,
                    testTag = testTag?.let { "$it.readout" },
                )
            }
        }
    }
}

/**
 * The value of a marked handle by it (spec FR-046, SC-010): `tabularParam` on `surfaceLevel4` with a `seam` border,
 * above the handle's box, or under it, or beside it: the first of these that lies inside the plot and over none of the
 * plot's [others] handles ([readoutPlace]). It is the one text that follows a held control's value, read here so that
 * nothing else is composed again with it; it adds nothing to the handle's size, takes no pointer, and is kept from
 * screen readers, which hear the same value as the handle's state. An empty readout shows nothing.
 */
@Composable
private fun HandleReadout(readout: () -> String, position: () -> Offset, transform: PlotTransform, others: HandlePlaces, testTag: String?) {
    val text = readout()
    if (text.isEmpty()) return
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val shape = TembraTheme.shapes.extraSmall
    val box = spacing.touchTargetMin
    val gap = spacing.xs
    Text(
        text = text,
        style = TembraTheme.typographyExtras.tabularParam,
        color = TembraTheme.colors.onSurface,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .layout { measurable, _ ->
                val bubble = measurable.measure(Constraints())
                // Placed from the box's centre, where its parent stands it.
                layout(0, 0) {
                    val at = position()
                    val x = transform.pixelX(at.x)
                    val y = transform.pixelY(at.y)
                    val place = transform.readoutPlace(x, y, box.toPx() / 2 + gap.toPx(), bubble.width, bubble.height, others, box.toPx())
                    bubble.place(place.x - x.toPixel(), place.y - y.toPixel())
                }
            }
            .testTagIfSet(testTag)
            .semantics { hideFromAccessibility() }
            .background(daw.surfaceLevel4, shape)
            .border(spacing.seam, daw.surfaceLevel2Border, shape)
            .padding(horizontal = spacing.sm, vertical = spacing.xs),
    )
}

/**
 * Keeps every move of a finger coming to a handle that follows it. A move is delivered only when it changes the
 * finger's place for some pointer input under it, and seen from a box that has moved as far as the finger did, the
 * finger stands still: without this, alone under the finger, a handle dragged at a steady pace would hear of every
 * other move only. The node sits on the handle's root, which stays at the plot's corner and has no size, so it is never
 * touched itself; it listens with the box placed out of it, takes nothing and consumes nothing.
 */
private data object SteadyPointerElement : ModifierNodeElement<SteadyPointerNode>() {
    override fun create() = SteadyPointerNode()

    override fun update(node: SteadyPointerNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "steadyPointer"
    }
}

private class SteadyPointerNode : Modifier.Node(), PointerInputModifierNode {
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) = Unit

    override fun onCancelPointerInput() = Unit

    override fun interceptOutOfBoundsChildEvents(): Boolean = true
}

/** A pixel position as a whole pixel; a position that is not a number (a point read from an empty curve) is the origin. */
private fun Float.toPixel(): Int = if (isNaN()) 0 else roundToInt()

/** A plot coordinate as the semantics' progress: inside `0..1`, and 0 for one that is not a number. */
private fun Float.toProgress(): Float = if (isNaN()) 0f else coerceIn(0f, 1f)

/** The node at rest and marked (pressed, dragged or focused), and the lavender rim around its centre. */
private val RestRadius = 9.dp
private val MarkedRadius = 12.dp
private val RimWidth = 3.dp

/** The opacity of a disabled handle: Material's disabled content. */
private const val DISABLED_ALPHA = 0.38f
