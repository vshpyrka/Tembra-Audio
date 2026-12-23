package audio.tembra.ui.automation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.SettingScale
import audio.tembra.ui.designsystem.TembraToggle
import audio.tembra.ui.designsystem.TembraTooltip
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.hoverArea
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.designsystem.testTagIfSet
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.transport.TransportButton
import kotlin.math.max
import kotlin.math.roundToInt

// The parts of a lane's header (feature 015, contracts/automation-ui.md §2 and §5; spec FR-011, FR-016, FR-031,
// FR-042): the setting button, the automation switch, "Record moves" and Close. Each is stateless and stands by itself,
// so the 48 dp strip (`LaneStrip`) and the header column (`LaneColumn`) arrange the same parts, each its own way. Every
// part has a touch area of 44 dp and a hover state through its interaction source; those that show no words carry a
// tooltip with their name, which is their name for a screen reader too.

/**
 * The lane's setting: its [name] ("Volume", "Distortion · Tone") and its [value] in the setting's own unit as [scale]
 * writes it, on a button that opens the list of settings ([onClick]). Where the button is given less room than its
 * content, the name is shortened with its beginning and its end kept; the value is never shortened. A screen reader
 * is given both with what the button does ("Volume, −6.0dB, choose a setting").
 *
 * With [live] (spec FR-040) the value is written in the draw phase from what the source says at each frame, in the
 * composed value's place, and made again only when a figure of its readout changes; nothing composes for it, and the
 * words a screen reader is given stay the composed ones. The caller passes the source only while the project plays and the
 * setting follows its curve.
 */
@Composable
internal fun LaneSettingButton(
    name: String,
    value: Float,
    scale: SettingScale,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    live: LiveValue? = null,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val fill = colors.surfaceContainerHigh
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val written = scale.format(value)
    val valueStyle = TembraTheme.typographyExtras.tabularParam
    // No tick and no second layout without a source: a value that follows no curve is the composed text alone.
    val drawn = if (live != null) rememberDrawnValue(live, scale, valueStyle, colors.onSurface) else null
    Row(
        modifier = modifier
            .testTagIfSet(testTag)
            .focusIdentity(testTag)
            .hoverArea(hovered, TembraShapes.small)
            .heightIn(min = spacing.touchTargetMin)
            .widthIn(min = spacing.touchTargetMin)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .drawBehind {
                val radius = CornerRadius(TembraShapes.small.toPx())
                drawRoundRect(fill, cornerRadius = radius)
                if (focused) drawFocusRing(ringColor, ring.toPx(), radius)
            }
            .semantics { contentDescription = AutomationCopy.settingButton(name, written) }
            .padding(horizontal = spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The value is measured first and whole; the name has what is left and gives way in its middle.
        Text(
            text = name,
            modifier = Modifier.weight(1f, fill = false).semantics { hideFromAccessibility() },
            style = TembraTheme.typography.labelMedium,
            color = if (hovered || pressed) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        // The composed value keeps its room in either case; with a source it is not drawn and the source's is, in its place.
        // The node's bounds are the value's whole place, the room a longer playing value was given with it.
        Text(
            text = written,
            modifier = Modifier.semantics { hideFromAccessibility() }.then(drawn?.modifier ?: Modifier),
            style = valueStyle,
            color = colors.onSurface,
            maxLines = 1,
        )
    }
}

/**
 * The lane's automation switch (spec FR-042): the app's switch in a 44 dp target, [on] while the setting follows its
 * curve; [onChange] is given what a tap asks for. Not [enabled] for a setting without a curve, which has nothing to
 * switch: it is drawn dimmed, reads as unavailable and reports nothing. Named "Automation" by its tooltip and for a
 * screen reader, which adds the switch's state ("Automation, on").
 */
@Composable
internal fun LaneSwitch(
    on: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    // The design's switch has a 48 dp target by Material's default; the project's is 44 dp, as on an effect's card.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides TembraTheme.spacing.touchTargetMin) {
        TembraToggle(
            checked = on,
            onCheckedChange = { if (enabled) onChange(it) },
            modifier = modifier
                .then(if (enabled) Modifier else Modifier.alpha(UNAVAILABLE_ALPHA))
                .semantics {
                    contentDescription = AutomationCopy.automation
                    if (!enabled) disabled()
                },
            testTag = testTag,
            tooltip = AutomationCopy.automation,
            interactionSource = interactionSource,
        )
    }
}

/**
 * "Record moves" (spec FR-031): arms the lane's setting, so that the moves of its control are written while the
 * project plays, or disarms it; [onChange] is given what a press asks for. A 44 dp round target, as the app's icon
 * buttons are, with the record ring drawn in it: a ring round a dot, in `onSurfaceVariant` at rest (`onSurface` over
 * a `surfaceContainerHigh` disc on hover) and lit in the record colour while [armed]. Not [enabled] while a count-in
 * or a take runs (spec FR-038): drawn dimmed, it reads as unavailable and reports nothing, and still names itself on
 * hover. Named "Record moves" by its tooltip; a screen reader hears its state with it ("Record moves, armed").
 */
@Composable
internal fun LaneRecord(
    armed: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val lifted = enabled && (hovered || pressed)
    val disc = colors.surfaceContainerHigh
    val glyph = when {
        armed -> TembraTheme.daw.record
        lifted -> colors.onSurface
        else -> colors.onSurfaceVariant
    }.let { if (enabled) it else it.copy(alpha = UNAVAILABLE_ALPHA) }
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val name = AutomationCopy.recordState(armed)
    TembraTooltip(text = AutomationCopy.recordMoves, interactionSource = source, modifier = modifier) {
        Box(
            modifier = Modifier
                .testTagIfSet(testTag)
                .focusIdentity(testTag)
                .size(spacing.touchTargetMin)
                .drawBehind {
                    val radius = size.minDimension / 2
                    if (lifted) drawCircle(color = disc, radius = radius)
                    drawCircle(color = glyph, radius = RecordRingRadius.toPx(), style = Stroke(width = RecordRingStroke.toPx()))
                    drawCircle(color = glyph, radius = RecordDotRadius.toPx())
                    if (focused) drawFocusRing(ringColor, ring.toPx(), CornerRadius(radius))
                }
                // A disabled clickable reports no hover: an unavailable button tracks it itself, so it still names itself (FR-011).
                .then(if (enabled) Modifier else Modifier.hoverable(source))
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button) { onChange(!armed) }
                .semantics { contentDescription = name },
        )
    }
}

/**
 * Close: hides the lane ([onClick]). The app's icon button with the close glyph, named "Hide automation" by its
 * tooltip and for a screen reader, and "Hide master automation" on the [master] row.
 */
@Composable
internal fun LaneClose(
    master: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    TransportButton(
        icon = TembraIcon.Close,
        description = AutomationCopy.close(master),
        onClick = onClick,
        modifier = modifier,
        interactionSource = interactionSource,
        testTag = testTag,
    )
}

/**
 * A setting's value written in the draw phase in the composed value's place (spec FR-040): [modifier] goes on the
 * composed text, which then keeps its room and is not drawn, and writes what [live] says at each frame from the
 * room's leading edge. The source is asked once a frame, its words are written out again only when a figure of the
 * readout changes ([SettingScale.shownAs]), and nothing composes. A source that says no number at a frame leaves the
 * composed text on show.
 *
 * A value longer than the composed one (a fade that leaves silence, "−∞", for "−45.3dB") is given its room: the
 * frame's tick is read where the text's place is measured as well as where it is drawn, so the widest value so far is
 * the least width of that place, the button is measured again and the name gives way. The room only grows while the
 * source is read, so a value that crosses a figure back and forth moves nothing a second time. `compose-performance`:
 * both reads are deferred ones, in the layout and the draw phase, and no snapshot state is written in either; a frame
 * measures this one node again, whose size is then the same but for the few frames at which the room grows.
 */
private class DrawnValue(
    private val live: LiveValue,
    private val frame: LongState,
    private val scale: SettingScale,
    private val measurer: TextMeasurer,
    private val style: TextStyle,
    private val color: Color,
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

    val modifier: Modifier = Modifier
        .layout { measurable, constraints ->
            val composed = measurable.measure(constraints)
            val written = writtenAt(frame.longValue)
            if (written != null && written.size.width > widest) widest = written.size.width
            val width = constraints.constrainWidth(max(composed.width, widest))
            layout(width, composed.height) { composed.placeRelative(0, 0) }
        }
        .drawWithContent {
            // The frame's tick is read here, in the draw phase: a frame redraws the value and composes nothing.
            val written = writtenAt(frame.longValue)
            if (written == null) {
                // A source that has no number to say: the composed value stands.
                drawContent()
                return@drawWithContent
            }
            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - written.size.width else 0f
            drawText(textLayoutResult = written, color = color, topLeft = Offset(left, ((size.height - written.size.height) / 2f).roundToInt().toFloat()))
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
        return measurer.measure(scale.format(value), style, maxLines = 1).also { layout = it }
    }
}

/** [DrawnValue] for [live], kept while the source, the scale, the style and the colour are the same; its frames tick only while it is composed. */
@Composable
private fun rememberDrawnValue(live: LiveValue, scale: SettingScale, style: TextStyle, color: Color): DrawnValue {
    val frame = rememberFrameTick(active = true)
    // The one text on show is kept by the value itself: the measurer's own cache would hold what is never asked again.
    val measurer = rememberTextMeasurer(cacheSize = 0)
    return remember(live, frame, scale, measurer, style, color) { DrawnValue(live, frame, scale, measurer, style, color) }
}

/** How an unavailable control is drawn, as the app's other controls are. */
private const val UNAVAILABLE_ALPHA = 0.38f

/** The record ring of "Record moves": a ring as wide as the track's arm circle, round a dot. */
private val RecordRingRadius = 8.dp
private val RecordRingStroke = 2.dp
private val RecordDotRadius = 3.dp
