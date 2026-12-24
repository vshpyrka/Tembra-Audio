package audio.tembra.ui.tracksettings

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.PanScale
import audio.tembra.core.project.Pan
import audio.tembra.ui.curve.rememberGlidingSource
import audio.tembra.ui.curve.rememberValueGlide
import audio.tembra.ui.designsystem.TembraSlider
import audio.tembra.ui.designsystem.TembraSliderDefaults
import audio.tembra.ui.designsystem.TembraSliderThumb
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.roundToInt

/**
 * The track's pan in the settings form (feature 012, spec FR-007; contracts/mixer-ui.md "PanSlider"): a slider over
 * −100 … 100 in whole percent on the design system's track and handle, hard left at its left end, the centre in the
 * middle, with the readout ("L 35", "C", "R 20") after it. Reads "Pan, L 35" and keeps Material's range semantics for
 * `setProgress`; changes reach [onPan] while dragging, the release [onSettled] (one undo step, FR-005).
 *
 * With [live] (feature 015, spec FR-040; contracts/automation-ui.md §10) the handle stands where the source says at
 * each frame, in percent, and the readout is written from it in the draw phase, in the composed readout's place and
 * as it is written there; nothing composes for either. What the slider and the readout say of themselves stays the
 * composed [pan], and a drag owns the handle while it lasts ([TembraSlider]). Without a source both are what they were.
 *
 * When the pan's automation goes on ([followsCurve]; spec FR-042, FR-057) the handle glides from where it stood to the
 * curve's value over the motion token's standard time, as the gain slider's does and by the same means, and is there
 * at once under reduce motion; a hand that sets a value ends it. The readout says the curve's value from the first
 * frame: what glides is the handle. Nothing else glides, and when the automation goes off the handle stays where it is.
 */
@Composable
internal fun PanSlider(
    pan: Pan,
    onPan: (Pan) -> Unit,
    onSettled: () -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
    /** The setting's playing value while it follows a curve: the handle and the value are drawn from it, once a frame (spec FR-040). */
    live: LiveValue? = null,
    /**
     * Whether the pan follows its curve now (feature 015, spec FR-042; contracts/automation-ui.md §10): false while its
     * curve is switched off, null without a curve. When it turns from false to true while the slider is on show, the
     * automation has gone on and the handle glides to the curve's value.
     */
    followsCurve: Boolean? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val readoutStyle = TembraTheme.typographyExtras.tabularParam
    val written = if (live != null) rememberWrittenPan(live, readoutStyle, colors.onSurface) else null
    val percent = pan.percent.toFloat()
    // The glide to the curve when the pan's automation goes on, in percent; a pan without a curve has none.
    val glide = if (followsCurve != null) rememberValueGlide(follows = followsCurve, composed = percent) else null
    // What moves the handle: the pan's source, and for a glide's time the gliding value over it.
    val handleLive = if (glide != null && followsCurve != null) rememberGlidingSource(glide, followsCurve, live, percent) else live
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
        TembraSlider(
            tooltip = TrackSettingsCopy.pan,
            value = percent,
            onValueChange = { raw ->
                val next = Pan.clamped(raw.roundToInt())
                if (next != pan) {
                    // A hand has the handle: a glide to the curve is over (contracts/automation-ui.md §10).
                    glide?.take(sourced = live != null)
                    onPan(next)
                }
            },
            modifier = Modifier
                .weight(1f)
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                .semantics {
                    contentDescription = TrackSettingsCopy.pan
                    stateDescription = pan.readout
                },
            valueRange = -Pan.MAX.toFloat()..Pan.MAX.toFloat(),
            steps = 2 * Pan.MAX - 1,
            onValueChangeFinished = onSettled,
            interactionSource = source,
            live = handleLive,
            thumb = { TembraSliderThumb(source) },
            track = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(TembraSliderDefaults.TrackHeight)
                        .background(colors.surfaceContainerHighest, CircleShape),
                )
            },
        )
        Text(
            text = pan.readout,
            style = readoutStyle,
            color = colors.onSurface,
            maxLines = 1,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = ReadoutMinWidth).then(written?.modifier ?: Modifier),
        )
    }
}

private val ReadoutMinWidth = 48.dp

/**
 * The pan's playing value written in the draw phase in the composed readout's place (feature 015, spec FR-040):
 * [modifier] goes on the composed text, which keeps its room and is not drawn while the source has a number to say.
 * The words end where the composed ones do, at the room's end, in the same style, so a playing readout reads as the
 * composed one of its value to the pixel. The source is asked once a frame; its words are written out again only when
 * the whole percent they show changes ([PanScale.shownAs]) or the room does, and nothing composes or is measured in
 * the layout for them. Words wider than the room keep their end and run out of it at their start, until the next
 * composed value gives them their room.
 */
private class WrittenPan(
    private val live: LiveValue,
    private val frame: LongState,
    private val measurer: TextMeasurer,
    style: TextStyle,
    private val color: Color,
) {
    /** The composed text's own alignment, so that the line stands within the room as the composed one does. */
    private val writtenStyle = style.copy(textAlign = TextAlign.End)

    /** The words on show: the percent they show, the room they were laid out in and their layout. */
    private var shown = 0
    private var room = 0
    private var layout: TextLayoutResult? = null

    val modifier: Modifier = Modifier.drawWithContent {
        // The frame's tick is read here, in the draw phase: a frame redraws the readout and composes nothing.
        val read = live.read(frame.longValue)
        if (read.isNaN()) {
            // A source that has no number to say: the composed readout stands.
            drawContent()
            return@drawWithContent
        }
        val percent = PanScale.shownAs(read)
        val width = size.width.roundToInt()
        val held = layout
        val words = if (held != null && percent == shown && width == room) {
            held
        } else {
            shown = percent
            room = width
            measurer.measure(PanScale.format(read), writtenStyle, maxLines = 1, constraints = Constraints(minWidth = width)).also { layout = it }
        }
        val left = if (layoutDirection == LayoutDirection.Rtl) 0f else size.width - words.size.width
        drawText(textLayoutResult = words, color = color, topLeft = Offset(left, ((size.height - words.size.height) / 2f).roundToInt().toFloat()))
    }
}

/** [WrittenPan] for [live], kept while the source, the style and the colour are the same; its frames tick only while it is composed. */
@Composable
private fun rememberWrittenPan(live: LiveValue, style: TextStyle, color: Color): WrittenPan {
    val frame = rememberFrameTick(active = true)
    // The one text on show is kept by the value itself: the measurer's own cache would hold what is never asked again.
    val measurer = rememberTextMeasurer(cacheSize = 0)
    return remember(live, frame, measurer, style, color) { WrittenPan(live, frame, measurer, style, color) }
}
