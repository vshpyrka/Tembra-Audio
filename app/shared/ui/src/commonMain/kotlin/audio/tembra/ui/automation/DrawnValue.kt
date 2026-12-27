package audio.tembra.ui.automation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainWidth
import audio.tembra.core.automation.SettingScale
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.session.LiveValue
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A setting's value written in the draw phase in the composed value's place (spec FR-040): [modifier] goes on the
 * composed text, which then keeps its room and is not drawn, and writes what [live] says at each frame from the
 * room's leading edge, in its middle, or at its trailing edge. The source is asked once a frame, its words are
 * written out again only when a figure of the readout changes ([SettingScale.shownAs]), and nothing composes. A
 * source that says no number at a frame leaves the composed text on show.
 *
 * The words are the scale's own ([SettingScale.format]) unless [words] writes them: a readout whose composed text is
 * not the scale's reading (the master volume's "80%" beside its slider, where the scale writes "80 %"). What [words]
 * writes may change only where [SettingScale.shownAs] does.
 *
 * [align] is the composed text's own `textAlign` where that is not the one its place says (`TextAlign.Center` with
 * [centred], none without): the words are measured with it, so that they stand at the same part of a pixel as the
 * composed ones. With `TextAlign.End` and not [centred] they are written at the trailing edge of the room, as a
 * composed text that is aligned to the end of a fixed width stands: the right-hand edge left to right, the left-hand
 * one right to left.
 *
 * A value longer than the composed one (a fade that leaves silence, "−∞", for "−45.3dB") is given its room: the
 * frame's tick is read where the text's place is measured as well as where it is drawn, so the widest value so far is
 * the least width of that place, and what holds it is measured again (a lane's setting button, whose name gives way).
 * The room only grows while the source is read, so a value that crosses a figure back and forth moves nothing a second
 * time. `compose-performance`: both reads are deferred ones, in the layout and the draw phase, and no snapshot state
 * is written in either; a frame measures this one node again, whose size is then the same but for the few frames at
 * which the room grows.
 */
internal class DrawnValue(
    private val live: LiveValue,
    private val frame: LongState,
    private val scale: SettingScale,
    private val measurer: TextMeasurer,
    private val style: TextStyle,
    private val color: Color,
    private val centred: Boolean,
    private val align: TextAlign,
    private val words: ((Float) -> String)?,
) {
    /** What the source said at the frame asked last: the layout and the draw of one frame ask it once between them. */
    private var read = Float.NaN
    private var readAt = 0L
    private var asked = false

    /** The words on show, the number the scale shows their value as, and their layout. */
    private var shown = 0
    private var layout: TextLayoutResult? = null

    /** The widest value written so far, in pixels: the least width of the text's place. */
    private var widest = 0

    /**
     * The style the words are measured in: the composed text's own alignment ([align] where one is given, the middle
     * with [centred]), so that the line stands within its width at the same part of a pixel as the composed one and
     * the two read alike to the pixel.
     */
    private val writtenStyle = when {
        align != TextAlign.Unspecified -> style.copy(textAlign = align)
        centred -> style.copy(textAlign = TextAlign.Center)
        else -> style
    }

    /**
     * The draw stands outside the layout, so the size it draws in is the value's whole room, the composed text's and
     * what a longer playing value was given: a value in the middle of its room is measured from that, not from the
     * composed words, which may be the shorter ones.
     */
    val modifier: Modifier = Modifier
        .drawWithContent {
            // The frame's tick is read here, in the draw phase: a frame redraws the value and composes nothing.
            val written = writtenAt(frame.longValue)
            if (written == null) {
                // A source that has no number to say: the composed value stands.
                drawContent()
                return@drawWithContent
            }
            val left = when {
                centred -> ((size.width - written.size.width) / 2f).roundToInt().toFloat()
                // The room's right-hand edge: its leading one right to left, its trailing one left to right.
                (layoutDirection == LayoutDirection.Rtl) != (align == TextAlign.End) -> size.width - written.size.width
                else -> 0f
            }
            drawText(textLayoutResult = written, color = color, topLeft = Offset(left, ((size.height - written.size.height) / 2f).roundToInt().toFloat()))
        }
        .layout { measurable, constraints ->
            val composed = measurable.measure(constraints)
            val written = writtenAt(frame.longValue)
            if (written != null && written.size.width > widest) widest = written.size.width
            val width = constraints.constrainWidth(max(composed.width, widest))
            // The composed words stand where the playing ones do, for a frame at which the source says no number.
            val before = when {
                centred -> (width - composed.width) / 2
                align == TextAlign.End -> width - composed.width
                else -> 0
            }
            layout(width, composed.height) { composed.placeRelative(before, 0) }
        }

    /** The source's value at [frameNanos] as it is written; null when the source says no number. */
    private fun writtenAt(frameNanos: Long): TextLayoutResult? {
        if (!asked || frameNanos != readAt) {
            read = live.read(frameNanos)
            readAt = frameNanos
            asked = true
        }
        val value = read
        if (value.isNaN()) return null
        val held = layout
        val number = scale.shownAs(value)
        // A value that moved by less than its readout shows keeps the words it has: nothing is written for it.
        if (held != null && number == shown) return held
        shown = number
        return measurer.measure(words?.invoke(value) ?: scale.format(value), writtenStyle, maxLines = 1).also { layout = it }
    }
}

/**
 * [DrawnValue] for [live], kept while the source, the scale, the style, the colour, the place and the words' writer
 * are the same; its frames tick only while it is composed. With [centred] the words stand in the middle of their
 * room, as a value under a knob does; with [align] `TextAlign.End` at its trailing edge, as a percentage beside a
 * slider does; else at its leading edge. [align] is the composed text's own `textAlign` where it is another than its
 * place says, and [words] writes the value where the scale's own reading is not what the composed text shows
 * ([DrawnValue]); the caller hands over the same [words] at every composition, since another one makes the value anew.
 */
@Composable
internal fun rememberDrawnValue(
    live: LiveValue,
    scale: SettingScale,
    style: TextStyle,
    color: Color,
    centred: Boolean = false,
    align: TextAlign = TextAlign.Unspecified,
    words: ((Float) -> String)? = null,
): DrawnValue {
    val frame = rememberFrameTick(active = true)
    // The one text on show is kept by the value itself: the measurer's own cache would hold what is never asked again.
    val measurer = rememberTextMeasurer(cacheSize = 0)
    return remember(live, frame, scale, measurer, style, color, centred, align, words) {
        DrawnValue(live, frame, scale, measurer, style, color, centred, align, words)
    }
}

/**
 * The room a setting's value is given beside its name, in pixels: the width of the widest of its scale's readings, so
 * that the value's place, and with it what stands after it in a lane's header, stays where it is while the value
 * changes (a fader moved while the project is stopped, a value that plays). The readings are taken at [ROOM_STEPS]
 * places along the control's travel and measured by their shape, every figure written as a nought: the style's
 * figures are all one width, so a reading is wider or narrower only with the number of its figures, its sign and its
 * unit, and a scale has a handful of shapes. A reading wider still is given its room when it comes (the composed text
 * its own width, a playing value through [DrawnValue]).
 */
@Composable
internal fun rememberValueRoom(scale: SettingScale, style: TextStyle): Int {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    return remember(scale, style, measurer) {
        val shapes = HashSet<String>()
        for (step in 0..ROOM_STEPS) shapes += shapeOf(scale.format(scale.valueAt(step.toFloat() / ROOM_STEPS)))
        shapes.maxOf { measurer.measure(it, style, maxLines = 1).size.width }
    }
}

/** [reading] with every figure a nought: readings of one shape are as wide as each other in a style of tabular figures. */
private fun shapeOf(reading: String): String = buildString(reading.length) {
    for (char in reading) append(if (char.isDigit()) '0' else char)
}

/** At least [px] wide, where the constraints allow it; the content stands at the leading edge of what it is given. */
internal fun Modifier.leastWidth(px: Int): Modifier = layout { measurable, constraints ->
    val least = max(constraints.minWidth, min(px, constraints.maxWidth))
    val placeable = measurable.measure(constraints.copy(minWidth = least))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/** The places along a control's travel whose readings give the value its room: enough to meet every shape a scale writes. */
private const val ROOM_STEPS = 32
