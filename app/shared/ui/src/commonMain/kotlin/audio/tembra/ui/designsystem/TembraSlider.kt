package audio.tembra.ui.designsystem

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.platform.wheelDelta
import audio.tembra.ui.session.LiveValue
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
 *
 * With [live] (feature 015, spec FR-040; research R19) the handle stands where the source says at each frame. Material
 * places the handle from the composed [value], which this leaves alone: the handle, with its state layer, its focus
 * ring and its tooltip's anchor, is on a layer that is moved from that place to the source's, and the layer's block
 * reads the frame's tick, so a frame moves the layer and neither composes nor measures anything. The slider's range
 * semantics and its state therefore stay the composed ones, which a screen reader reads on focus and never hears
 * change by themselves. While a drag holds the handle it stands at the composed value, the hand's; a tap, a key and
 * the wheel set a value as ever, from the composed one. Without a source the slider is what it was: no layer, no tick.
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
    /**
     * The value of the slider's setting while it follows a curve, in [valueRange]'s unit; null at every other time. The
     * caller remembers it; the handle's layer reads it, once a frame.
     */
    live: LiveValue? = null,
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
    // No tick without a source: a slider that follows no curve asks for no frame and has no layer.
    val frame = if (live != null) rememberFrameTick(active = true) else null
    val follow = if (live != null && frame != null) remember(live, frame) { HandleFollow(live, frame) } else null
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val handle = if (follow == null) {
        Modifier
    } else {
        Modifier.graphicsLayer {
            val read = follow.read()
            // A source without a number leaves the handle where Material placed it, and so does a drag: the hand owns it.
            translationX = if (read.isNaN() || state.isDragging) {
                0f
            } else {
                val span = valueRange.endInclusive - valueRange.start
                // Material lays the track out between the handle's middle at one end and its middle at the other.
                val way = if (span > 0f) (read.coerceIn(valueRange) - currentValue.coerceIn(valueRange)) / span * (follow.width - size.width) else 0f
                if (rtl) -way else way
            }
        }
    }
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
        }.then(if (follow == null) Modifier else Modifier.onSizeChanged { follow.width = it.width }),
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interactionSource,
        thumb = { sliderState -> TembraTooltip(text = tooltip, interactionSource = interactionSource, modifier = handle) { thumb(sliderState) } },
        track = track,
    )
}

/**
 * What the handle of a slider that follows [live] keeps between its frames (feature 015, spec FR-040): the slider's
 * width, from its layout, and the source's value at the frame asked last. The handle's layer may ask more than once in
 * a frame (a new composed value, a drag that begins); the source is asked once for each frame's time, inside the
 * section `automation.laneFrame`.
 */
private class HandleFollow(private val live: LiveValue, private val frame: LongState) {
    /** The slider's width in pixels: snapshot state, so the layer is moved again when the slider is given another width. */
    private val measured = mutableIntStateOf(0)
    var width: Int
        get() = measured.intValue
        set(value) {
            measured.intValue = value
        }

    private var asked = false
    private var askedAt = 0L
    private var said = Float.NaN

    /** The source's value at this frame; not a number where it has none to say. Reads the frame's tick: for the layer's block alone. */
    fun read(): Float {
        val frameNanos = frame.longValue
        if (!asked || frameNanos != askedAt) {
            asked = true
            askedAt = frameNanos
            said = PerfTrace.section(PerfSection.AUTOMATION_LANE_FRAME) { live.read(frameNanos) }
        }
        return said
    }
}
