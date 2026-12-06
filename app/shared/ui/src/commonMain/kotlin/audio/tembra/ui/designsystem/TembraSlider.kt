package audio.tembra.ui.designsystem

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import audio.tembra.ui.platform.wheelDelta
import kotlin.math.abs

/**
 * Material's slider with the design system's own [thumb] and [track]. Material 1.5 moves a horizontal slider with Left
 * and Right only, where 1.4 also took Up and Down; the design's sliders answer every arrow key (feature 004's keyboard
 * scenario, feature 006 FR-018), so Up and Down move one step here when Material leaves them unhandled, and their
 * release ends the change as Material's keys do. The wheel moves it the same step per notch, up (away from the user)
 * raising it (feature 011, spec FR-014): one step per wheel event whatever its magnitude, so a mouse notch and a
 * trackpad flick each move it once, on both platforms.
 *
 * The whole slider reports hover to [interactionSource], so the thumb's hover state shows wherever the pointer is over
 * the slider, and [tooltip] names the slider above the thumb on hover and keyboard focus (feature 011, FR-011): a
 * slider shows its value, not what it sets.
 */
@Composable
internal fun TembraSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    tooltip: String,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource,
    thumb: @Composable (SliderState) -> Unit,
    track: @Composable (SliderState) -> Unit,
) {
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    // Material's keyboard step: one of the steps when the slider has them, else a hundredth of the range.
    val step = abs(valueRange.endInclusive - valueRange.start) / (if (steps > 0) steps + 1 else 100)
    // Wired the way Material's own value-based slider wires its state.
    val state = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    state.value = value
    Slider(
        state = state,
        onValueChange = onValueChange,
        modifier = modifier.hoverable(interactionSource).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val delta = event.wheelDelta()?.y ?: continue
                    if (delta == 0f) continue
                    val direction = if (delta < 0) 1 else -1
                    currentOnValueChange((currentValue + direction * step).coerceIn(valueRange))
                    currentOnValueChangeFinished?.invoke()
                    event.changes.forEach { it.consume() }
                }
            }
        }.onKeyEvent { event ->
            val direction = when (event.key) {
                Key.DirectionUp, Key.NumPadDirectionUp -> 1
                Key.DirectionDown, Key.NumPadDirectionDown -> -1
                else -> 0
            }
            when {
                direction == 0 -> false
                event.type == KeyEventType.KeyDown -> {
                    currentOnValueChange((currentValue + direction * step).coerceIn(valueRange))
                    true
                }
                event.type == KeyEventType.KeyUp -> {
                    currentOnValueChangeFinished?.invoke()
                    true
                }
                else -> false
            }
        },
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interactionSource,
        thumb = { sliderState -> TembraTooltip(text = tooltip, interactionSource = interactionSource) { thumb(sliderState) } },
        track = track,
    )
}
