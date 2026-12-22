package audio.tembra.ui.pads

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.Swing
import audio.tembra.ui.designsystem.TembraTooltipOverlay
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.platform.wheelDelta
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.roundToInt

/**
 * The swing's stepper (feature 014, contracts/pads-ui.md §4; spec FR-050): the readout "Swing N %" as a field that is
 * moved, 0 to 100 in whole numbers. A horizontal drag changes it by one for every [DragPerPercent] from where the drag
 * began; the wheel and the arrow keys by one, the Page keys by [PAGE]; Home and a double tap return it to 0. Every
 * value goes to [onSwing] as it comes and every gesture, a single key too, ends with one [onSwingEnd], which is where
 * an undo step is complete. Named "Swing" with "N %" as its state and a range for assistive technology; the name is
 * also its hover and focus hint. While not [enabled] it shows the value and takes nothing.
 */
@Composable
internal fun SwingStepper(
    percent: Int,
    onSwing: (Int) -> Unit,
    onSwingEnd: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val current by rememberUpdatedState(percent)
    val currentOnSwing by rememberUpdatedState(onSwing)
    val currentOnSwingEnd by rememberUpdatedState(onSwingEnd)
    val fill = if (hovered && enabled) colors.surfaceContainerHighest else colors.surfaceContainerHigh
    val content = if (enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = DISABLED_ALPHA)
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary

    fun offer(next: Int) {
        val held = next.coerceIn(0, Swing.MAX)
        if (held != current) currentOnSwing(held)
    }

    fun step(delta: Int) {
        offer(current + delta)
        currentOnSwingEnd()
    }

    Box(
        modifier = modifier
            .testTag(PadsTestTags.SWING)
            .focusIdentity(PadsTestTags.SWING)
            .defaultMinSize(minWidth = SwingStepperWidth, minHeight = spacing.touchTargetMin)
            .then(
                if (!enabled) {
                    Modifier
                } else {
                    Modifier
                        .hoverable(source)
                        .focusable(interactionSource = source)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .pointerInput(Unit) {
                            val perPercent = DragPerPercent.toPx()
                            awaitEachGesture {
                                // The tap detector below consumes the down; the drag still starts from it.
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var from = 0
                                var startX = 0f
                                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                                    change.consume()
                                    from = current
                                    startX = change.position.x - overSlop
                                    offer(from + (overSlop / perPercent).roundToInt())
                                } ?: return@awaitEachGesture
                                drag(start.id) { change ->
                                    change.consume()
                                    offer(from + ((change.position.x - startX) / perPercent).roundToInt())
                                }
                                currentOnSwingEnd()
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = { step(-current) })
                        }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val delta = event.wheelDelta()?.y ?: continue
                                    if (delta == 0f) continue
                                    step(if (delta < 0) 1 else -1)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                        .onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (event.key) {
                                Key.DirectionUp, Key.DirectionRight -> step(1)
                                Key.DirectionDown, Key.DirectionLeft -> step(-1)
                                Key.PageUp -> step(PAGE)
                                Key.PageDown -> step(-PAGE)
                                Key.MoveHome -> step(-current)
                                else -> return@onKeyEvent false
                            }
                            true
                        }
                },
            )
            .semantics(mergeDescendants = true) {
                contentDescription = PadsCopy.swingName
                stateDescription = PadsCopy.percent(percent)
                progressBarRangeInfo = ProgressBarRangeInfo(percent.toFloat(), 0f..Swing.MAX.toFloat(), 0)
                if (enabled) {
                    setProgress { value ->
                        step(value.roundToInt() - current)
                        true
                    }
                } else {
                    disabled()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = SwingStepperWidth)
                .heightIn(min = spacing.chipHeight)
                .drawBehind {
                    val radius = CornerRadius(TembraShapes.small.toPx())
                    drawRoundRect(fill, cornerRadius = radius)
                    if (focused) drawFocusRing(ringColor, ring.toPx(), radius)
                }
                .padding(horizontal = spacing.sm),
            contentAlignment = Alignment.Center,
        ) {
            Text(PadsCopy.swing(percent), style = TembraTheme.typographyExtras.tabularParam, color = content, maxLines = 1)
        }
        if (enabled) TembraTooltipOverlay(text = PadsCopy.swingName, interactionSource = source)
    }
}

/** The room the stepper asks for in the controls row: "Swing 100 %" in the readout's type with its padding. */
internal val SwingStepperWidth: Dp = 132.dp

/** How far a drag goes for one percent: the whole range in 200 dp. */
private val DragPerPercent: Dp = 2.dp
private const val PAGE = 10
private const val DISABLED_ALPHA = 0.38f
