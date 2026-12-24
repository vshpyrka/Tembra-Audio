package audio.tembra.ui.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import audio.tembra.core.project.FaderTick
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.curve.rememberValueGlide
import audio.tembra.ui.platform.wheelDelta
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.session.liveFrame
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import kotlinx.coroutines.launch

/**
 * The fader (feature 012, spec FR-003, FR-004, FR-027 to FR-030; research R3; contracts/mixer-ui.md "Fader"), upright
 * unless [form] says otherwise:
 * a rail with the lit track below the handle, the 44 × 28 dp handle and the scale marks of [scale], drawn in the draw
 * phase from [value]. A drag anywhere on it moves the value 1:1 in throw space from where the drag began and keeps
 * following after the finger strays sideways (`awaitEachGesture` + `drag`); every gesture ends with one [onSettled].
 * In its [FaderForm.Compact] form it is a flat bar with [readout] over it, moved by a horizontal drag.
 * A double tap returns to the scale's unity through an [Animatable] (a jump under reduce motion); the wheel moves one
 * step per notch, the arrows one step, Page a page, Home to unity, each a settled gesture of its own. Hover shows the
 * tooltip ([description]) and the hover layer over the whole control and tints the
 * handle, keyboard focus draws the `primary` ring around it. Semantics: [description] names the control, [readout]
 * is its state, `progressBarRangeInfo` and `setProgress` work in the scale's own domain (decibels, percent).
 *
 * With [live] (feature 015, spec FR-040; contracts/automation-ui.md §10) the handle stands where the source says at
 * each frame, read in the draw phase, so a setting that follows a curve moves its fader at the display's rate and
 * nothing composes for it. A drag, a key, the wheel and the double tap then start from the value on show, and report
 * values as ever. Without a source the fader is what it was before: its place comes from [value] alone.
 *
 * When the setting's automation goes on ([followsCurve]; spec FR-042, FR-057) the handle glides along the throw from
 * where it stood to the curve's value over the motion token's standard time, joining a source that moves without a
 * jump, and is there at once under reduce motion. A hand that moves the fader under the glide ends it and takes the
 * handle from where it is seen. Nothing else glides: every other change of [value] is shown as it comes, and when the
 * automation goes off the handle stays where it is.
 */
@Composable
internal fun Fader(
    value: Float,
    onValue: (Float) -> Unit,
    onSettled: () -> Unit,
    description: String,
    readout: String,
    modifier: Modifier = Modifier,
    scale: FaderScale = FaderScale.Gain,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
    /** The animation section spanning a drag: a strip's `timeline.faderDrag`, the master's `transport.masterDrag`; null for a drag that is not measured. */
    section: PerfSection? = PerfSection.TIMELINE_FADER_DRAG,
    form: FaderForm = FaderForm.Full,
    /** False where the fader shows its value and takes nothing: no gesture, no key and no request moves it. */
    enabled: Boolean = true,
    /**
     * The setting's value while the project plays and the setting follows a curve, in [scale]'s own domain (for
     * [FaderScale.Gain] decibels, where anything at or below −60 is silence); null at every other time. The caller
     * remembers it; the flat form's [readout] stays the caller's words.
     */
    live: LiveValue? = null,
    /**
     * Whether the setting follows its curve now (feature 015, spec FR-042; contracts/automation-ui.md §10): false while
     * its curve is switched off, null for a setting without a curve. When it turns from false to true while the fader
     * is on show, the automation has gone on and the handle glides to the curve's value.
     */
    followsCurve: Boolean? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val current by rememberUpdatedState(value)
    val currentOnValue by rememberUpdatedState(onValue)
    val currentOnSettled by rememberUpdatedState(onSettled)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentLive by rememberUpdatedState(live)
    // No tick without a source: a fader that follows no curve asks for no frame, and one whose setting has no curve
    // reads no state in its draw phase.
    val frame = if (live != null) rememberFrameTick(active = true) else null
    val shown = remember { ShownValue() }
    val scope = rememberCoroutineScope()
    val returning = remember { Animatable(value) }
    val textMeasurer = rememberTextMeasurer()
    val tickStyle = TembraTheme.typographyExtras.microLabel
    val compact = form == FaderForm.Compact
    // The upright form's marks; the flat one draws its readout in their place.
    val ticks = remember(scale, tickStyle, textMeasurer, compact) {
        if (compact) emptyList() else scale.ticks.map { MeasuredTick(it, textMeasurer.measure(it.label, tickStyle)) }
    }
    val readoutStyle = TembraTheme.typographyExtras.tabularParam
    val readoutLayout = if (compact) remember(readout, readoutStyle, textMeasurer) { textMeasurer.measure(readout, readoutStyle, maxLines = 1) } else null
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val rail = colors.surfaceContainerHighest
    val lit = colors.primary
    val handleFill = if (hovered) colors.surfaceContainerHighest else colors.surfaceContainerHigh
    val handleLine = colors.onSurface
    val tickColor = colors.onSurfaceVariant
    val ringColor = colors.primary
    val ringWidth = spacing.focusRingWidth
    val composedThrow = scale.throwOf(value)
    // The glide to the curve when the setting's automation goes on, along the throw; a setting without a curve has none.
    // The handle is drawn through it at all times, so it knows where the handle stands when it sets out.
    val glide = if (followsCurve != null) rememberValueGlide(follows = followsCurve, composed = composedThrow) else null
    val currentGlide by rememberUpdatedState(glide)

    fun offer(next: Float): Boolean {
        if (!currentEnabled) return false
        val quantized = scale.quantize(next.coerceIn(scale.range))
        if (quantized == current) return false
        // A hand has the handle: a glide to the curve is over (contracts/automation-ui.md §10).
        currentGlide?.take(sourced = currentLive != null)
        currentOnValue(quantized)
        return true
    }

    fun settle() {
        if (currentEnabled) currentOnSettled()
    }

    /**
     * The value the handle is drawn at: where a glide to the curve has brought it, else the source's at the last drawn
     * frame while there is one, else the composed one.
     */
    fun onShow(): Float {
        val gliding = currentGlide?.place ?: Float.NaN
        if (!gliding.isNaN()) return scale.valueOf(gliding)
        val drawn = shown.value
        return if (currentLive != null && !drawn.isNaN()) drawn else current
    }

    fun step(delta: Float) {
        offer(onShow() + delta)
        settle()
    }

    fun returnToUnity() {
        scope.launch {
            if (motion.reduceMotion) {
                offer(scale.unity)
            } else {
                returning.snapTo(onShow())
                returning.animateTo(scale.unity, tween(motion.standardDuration, easing = motion.standardEasing)) { offer(this.value) }
                offer(scale.unity)
            }
            settle()
        }
    }

    TembraTooltip(text = description, interactionSource = source) {
        Box(
            modifier = modifier
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                .focusIdentity(testTag)
                .then(if (enabled) Modifier else Modifier.alpha(DISABLED_ALPHA))
                .hoverArea(hovered && enabled, TembraShapes.default)
                .defaultMinSize(minWidth = FaderDefaults.HandleWidth)
                .hoverable(source)
                .focusable(interactionSource = source)
                .pointerHoverIcon(PointerIcon.Hand)
                .drawBehind {
                    // A fader that follows is measured as a lane's frame is: the source's read and the handle's drawing (spec FR-040).
                    // So is a frame of its glide to the curve, with a source or without one (spec FR-042).
                    liveFrame(following = (live != null && frame != null) || (glide != null && glide.gliding)) {
                        // With a source the handle stands where it says at this frame: the frame's tick is read here, in the draw
                        // phase, so a frame redraws the fader and composes nothing. What was drawn is kept for the gestures.
                        val valueThrow = if (live != null && frame != null) {
                            val read = live.read(frame.longValue)
                            val drawn = if (read.isNaN()) value else read
                            shown.value = drawn
                            scale.throwOf(drawn)
                        } else {
                            shown.value = Float.NaN
                            composedThrow
                        }
                        // What is left of a glide to the curve is laid over the value's place; at rest that is the place itself.
                        val throwPosition = if (glide != null) glide.over(valueThrow) else valueThrow
                        if (readoutLayout != null) {
                            // The bar is no higher than a small control; what the node has beyond it is the finger's.
                            inset(horizontal = 0f, vertical = ((size.height - FaderDefaults.CompactBarHeight.toPx()) / 2).coerceAtLeast(0f)) {
                                drawCompactFader(throwPosition, scale.throwOf(scale.unity), rtl, handleFill, lit, tickColor, handleLine, readoutLayout)
                                if (focused) drawFocusRing(ringColor, ringWidth.toPx(), CornerRadius(TembraShapes.small.toPx()))
                            }
                            return@liveFrame
                        }
                        val handleHeight = FaderDefaults.HandleHeight.toPx()
                        val throwPx = (size.height - handleHeight).coerceAtLeast(0f)
                        val centreX = size.width / 2
                        val railWidth = FaderDefaults.RailWidth.toPx()
                        val railTop = handleHeight / 2
                        val handleTop = (1f - throwPosition) * throwPx
                        val handleCentre = handleTop + handleHeight / 2
                        val railRadius = CornerRadius(railWidth / 2)
                        drawRoundRect(rail, topLeft = Offset(centreX - railWidth / 2, railTop), size = Size(railWidth, throwPx), cornerRadius = railRadius)
                        drawRoundRect(lit, topLeft = Offset(centreX - railWidth / 2, handleCentre), size = Size(railWidth, railTop + throwPx - handleCentre), cornerRadius = railRadius)
                        val tickStart = centreX + railWidth / 2 + FaderDefaults.TickGap.toPx()
                        val tickLength = FaderDefaults.TickLength.toPx()
                        val labelled = size.width >= FaderDefaults.LabelledFrom.toPx()
                        for (tick in ticks) {
                            val y = railTop + (1f - tick.tick.throwPosition) * throwPx
                            val length = if (tick.tick.throwPosition == scale.throwOf(scale.unity)) tickLength * 2 else tickLength
                            drawRect(tickColor, topLeft = Offset(tickStart, y - TICK_THICKNESS_PX / 2), size = Size(length, TICK_THICKNESS_PX))
                            if (labelled) drawText(tick.layout, color = tickColor, topLeft = Offset(tickStart + tickLength * 2 + FaderDefaults.TickGap.toPx(), y - tick.layout.size.height / 2))
                        }
                        val handleRadius = CornerRadius(TembraShapes.default.toPx())
                        drawRoundRect(handleFill, topLeft = Offset(0f, handleTop), size = Size(size.width, handleHeight), cornerRadius = handleRadius)
                        val lineHeight = HANDLE_LINE_DP.dp.toPx()
                        drawRect(handleLine, topLeft = Offset(size.width * HANDLE_LINE_INSET, handleCentre - lineHeight / 2), size = Size(size.width * (1f - 2 * HANDLE_LINE_INSET), lineHeight))
                        if (focused) {
                            val ring = ringWidth.toPx()
                            drawRoundRect(
                                color = ringColor,
                                topLeft = Offset(ring / 2, handleTop + ring / 2),
                                size = Size(size.width - ring, handleHeight - ring),
                                cornerRadius = CornerRadius(handleRadius.x - ring / 2),
                                style = Stroke(width = ring),
                            )
                        }
                    }
                }
                .pointerInput(scale, compact, rtl, section) {
                    awaitEachGesture {
                        // The tap detector below consumes the down; the drag still starts from it (the `GainReadout` pattern).
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // The throw in pixels and the way it rises: up the rail, or along the bar from its start.
                        val throwPx = if (compact) size.width.toFloat().coerceAtLeast(1f) else (size.height - FaderDefaults.HandleHeight.toPx()).coerceAtLeast(1f)
                        val rise = if (compact && !rtl) 1f else -1f
                        var startThrow = 0f
                        var startAt = 0f
                        val begin: (PointerInputChange, Float) -> Unit = { change, overSlop ->
                            change.consume()
                            startThrow = scale.throwOf(onShow())
                            startAt = (if (compact) change.position.x else change.position.y) - overSlop
                            offer(scale.valueOf((startThrow + rise * overSlop / throwPx).coerceIn(0f, 1f)))
                        }
                        val start = (if (compact) awaitHorizontalTouchSlopOrCancellation(down.id, begin) else awaitVerticalTouchSlopOrCancellation(down.id, begin))
                            ?: return@awaitEachGesture
                        val follow: (PointerInputChange) -> Unit = { change ->
                            change.consume()
                            val at = if (compact) change.position.x else change.position.y
                            offer(scale.valueOf((startThrow + rise * (at - startAt) / throwPx).coerceIn(0f, 1f)))
                        }
                        if (section != null) PerfTrace.animation(section) { drag(start.id, follow) } else drag(start.id, follow)
                        settle()
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { returnToUnity() })
                }
                .pointerInput(scale) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val delta = event.wheelDelta()?.y ?: continue
                            if (delta == 0f) continue
                            step(if (delta < 0) scale.step else -scale.step)
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.key) {
                        Key.DirectionUp, Key.DirectionRight -> step(scale.step)
                        Key.DirectionDown, Key.DirectionLeft -> step(-scale.step)
                        Key.PageUp -> step(scale.page)
                        Key.PageDown -> step(-scale.page)
                        Key.MoveHome -> {
                            offer(scale.unity)
                            settle()
                        }
                        else -> return@onKeyEvent false
                    }
                    true
                }
                .semantics(mergeDescendants = true) {
                    contentDescription = description
                    stateDescription = readout
                    progressBarRangeInfo = ProgressBarRangeInfo(value, scale.range, 0)
                    if (!enabled) disabled()
                    setProgress { next ->
                        offer(next)
                        settle()
                        true
                    }
                },
        )
    }
}

/**
 * The fader as a flat bar ([FaderForm.Compact]): the ground, the part from the bar's start to [throwPosition] lit, a
 * mark at the foot where the scale's unity lies ([unity]) and the readout in the middle.
 */
private fun DrawScope.drawCompactFader(
    throwPosition: Float,
    unity: Float,
    rtl: Boolean,
    ground: Color,
    lit: Color,
    mark: Color,
    text: Color,
    readout: TextLayoutResult,
) {
    val radius = TembraShapes.small.toPx()
    drawRoundRect(ground, cornerRadius = CornerRadius(radius))
    val litWidth = size.width * throwPosition.coerceIn(0f, 1f)
    if (litWidth > 0f) {
        drawRoundRect(
            color = lit.copy(alpha = COMPACT_LIT_ALPHA),
            topLeft = Offset(if (rtl) size.width - litWidth else 0f, 0f),
            size = Size(litWidth, size.height),
            cornerRadius = CornerRadius(minOf(radius, litWidth / 2)),
        )
    }
    val markHeight = FaderDefaults.TickLength.toPx()
    val unityX = size.width * (if (rtl) 1f - unity else unity)
    drawRect(mark, topLeft = Offset(unityX - TICK_THICKNESS_PX / 2, size.height - markHeight), size = Size(TICK_THICKNESS_PX, markHeight))
    drawText(readout, color = text, topLeft = Offset((size.width - readout.size.width) / 2, (size.height - readout.size.height) / 2))
}

private const val DISABLED_ALPHA = 0.38f

/** How strongly the flat form's lit part is drawn: the readout stays the plainest thing on the bar. */
private const val COMPACT_LIT_ALPHA = 0.38f

/**
 * What a fader's source read at the frame drawn last, for the gestures to start from; NaN while no source is read. A
 * plain holder written in the draw phase: no snapshot state, so writing it invalidates nothing.
 */
private class ShownValue {
    var value = Float.NaN
}

/** One scale mark with its label laid out once per scale and style. */
private class MeasuredTick(val tick: FaderTick, val layout: TextLayoutResult)

private const val TICK_THICKNESS_PX = 1f
private const val HANDLE_LINE_DP = 2
private const val HANDLE_LINE_INSET = 0.2f
