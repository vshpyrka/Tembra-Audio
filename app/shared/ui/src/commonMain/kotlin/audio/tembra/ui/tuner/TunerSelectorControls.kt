package audio.tembra.ui.tuner

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import audio.tembra.core.tuner.GuitarStringCount
import audio.tembra.core.tuner.Instrument
import audio.tembra.core.tuner.TunerMode
import audio.tembra.ui.designsystem.SegmentSpec
import audio.tembra.ui.designsystem.SegmentWidths
import audio.tembra.ui.designsystem.SegmentedStyle
import audio.tembra.ui.designsystem.TembraSegmentedControl
import audio.tembra.ui.designsystem.TembraStatusPill
import audio.tembra.ui.designsystem.TembraTooltipOverlay
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.resources.Res
import audio.tembra.ui.resources.ic_instrument_cello_active
import audio.tembra.ui.resources.ic_instrument_cello_inactive
import audio.tembra.ui.resources.ic_instrument_cello_selected
import audio.tembra.ui.resources.ic_instrument_guitar_active
import audio.tembra.ui.resources.ic_instrument_guitar_inactive
import audio.tembra.ui.resources.ic_instrument_guitar_selected
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import kotlin.math.max
import kotlin.math.min

// The mode selector's segments depend only on the enum, so they are built once rather than on every recomposition.
private val modeItems = TunerMode.entries.map { SegmentSpec(it.id, it.label, if (it == TunerMode.AutoListen) TembraIcon.Mic else TembraIcon.Hearing) }

private val STRING_KEYCAP_GAP = 4.dp
private val STRING_KEYCAP_HEIGHT = 44.dp
private val STRING_KEYCAP_MIN_WIDTH = 42.dp
private val STRING_KEYCAP_RADIUS = 9.dp
private val STRING_KEYCAP_PAD_COMPACT = 9.dp
private val STRING_KEYCAP_PAD_WIDE = 12.dp
private val STRING_KEYCAP_LED_WIDTH_OFF = 14.dp
private val STRING_KEYCAP_LED_WIDTH_ON = 18.dp
private val STRING_KEYCAP_LED_HEIGHT = 2.5.dp
private val STRING_KEYCAP_LED_TOP = 5.dp
private val STRING_KEYCAP_CONTENT_TOP_OFFSET = 4.dp
private val STRING_KEYCAP_BEVEL_HEIGHT = 2.dp
private val STRING_PEG_GLYPH_WIDTH = 10.dp
private val STRING_PEG_GLYPH_HEIGHT = 15.dp
private val PEG_YS_SIX = floatArrayOf(0.22f, 0.50f, 0.78f)
private val PEG_YS_SEVEN = floatArrayOf(0.15f, 0.38f, 0.61f, 0.85f)

private val INSTRUMENT_PILL_HEIGHT = 38.dp
private val INSTRUMENT_SEGMENT_HEIGHT = 30.dp
private val INSTRUMENT_SEGMENT_WIDTH = 52.dp
private val INSTRUMENT_ICON_SIZE = 24.dp
private val INSTRUMENT_CONTAINER_PAD = 4.dp
private val INSTRUMENT_DIVIDER_HEIGHT = 18.dp

private fun instrumentIcon(instrument: Instrument, selected: Boolean, active: Boolean): DrawableResource =
    when (instrument) {
        Instrument.Guitar -> when {
            selected -> Res.drawable.ic_instrument_guitar_selected
            active -> Res.drawable.ic_instrument_guitar_active
            else -> Res.drawable.ic_instrument_guitar_inactive
        }
        Instrument.Cello -> when {
            selected -> Res.drawable.ic_instrument_cello_selected
            active -> Res.drawable.ic_instrument_cello_active
            else -> Res.drawable.ic_instrument_cello_inactive
        }
    }

/**
 * The instrument selector (spec FR-002): segmented outline pill with custom Guitar headstock and Cello PNG icons
 * in three states (selected, active/hovered/pressed, and inactive), `tuner.instrument`.
 * The icons show no name, so hover and keyboard focus show it as a tooltip (feature 011, FR-011).
 *
 * Transitions between instruments animate as a cohesive unit:
 * - The selected lavender pill slides across with an elastic leading/trailing edge stretch.
 * - The outer `primaryContainer` outline border (with a soft halo) glides along the capsule in lockstep.
 * - The center divider parts/fades while the sliding pill crosses it.
 * - Each icon's dark selected artwork reveals pixel-by-pixel inside the passing pill mask with a subtle settle scale.
 */
@Composable
internal fun InstrumentControl(
    instrument: Instrument,
    onInstrument: (Instrument) -> Unit,
    modifier: Modifier = Modifier,
    widths: SegmentWidths = SegmentWidths.Content,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val equalWidth = widths == SegmentWidths.Equal
    val containerFill = colors.surfaceContainerLowest
    val activeFill = colors.primaryContainer
    val activeBorder = colors.primaryContainer
    val activeHalo = colors.primaryContainer.copy(alpha = 0.28f)
    val inactiveBorder = colors.outlineVariant
    val dividerColor = colors.outlineVariant
    val selectedIndex = Instrument.entries.indexOf(instrument).coerceAtLeast(0)
    val targetFraction = selectedIndex.toFloat()
    val goingRight = selectedIndex > 0

    // Leading edge runs faster than trailing edge for a subtle tactile stretch-and-settle.
    val leftEdge by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (motion.reduceMotion) snap() else spring(
            dampingRatio = if (goingRight) 0.90f else 0.78f,
            stiffness = if (goingRight) 220f else 520f,
        ),
        label = "instrumentPillLeft",
    )
    val rightEdge by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (motion.reduceMotion) snap() else spring(
            dampingRatio = if (goingRight) 0.78f else 0.90f,
            stiffness = if (goingRight) 520f else 220f,
        ),
        label = "instrumentPillRight",
    )

    Row(
        modifier = modifier
            .testTag("tuner.instrument")
            .drawBehind {
                val pillHeight = INSTRUMENT_PILL_HEIGHT.toPx()
                val top = (size.height - pillHeight) / 2f
                val radius = pillHeight / 2f
                val strokeWidth = spacing.seam.toPx()
                val inset = strokeWidth / 2f
                val outerCorner = CornerRadius(radius - inset)
                val outerTopLeft = Offset(inset, top + inset)
                val outerSize = Size(size.width - strokeWidth, pillHeight - strokeWidth)
                val midX = size.width / 2f

                // Sliding fraction span clamped defensively in case of subtle spring overshoot.
                val startFrac = min(leftEdge, rightEdge)
                val endFrac = max(leftEdge, rightEdge)

                // Outer capsule background and full muted outline.
                drawRoundRect(color = containerFill, topLeft = outerTopLeft, size = outerSize, cornerRadius = outerCorner)
                drawRoundRect(color = inactiveBorder, topLeft = outerTopLeft, size = outerSize, cornerRadius = outerCorner, style = Stroke(width = strokeWidth))

                // Traveling active border arc clipped smoothly from left half to right half (with soft halo).
                val borderLeft = (startFrac * midX).coerceIn(0f, size.width)
                val borderRight = (midX + endFrac * midX).coerceIn(0f, size.width)
                clipRect(left = borderLeft, top = top - strokeWidth * 2f, right = borderRight, bottom = top + pillHeight + strokeWidth * 2f) {
                    drawRoundRect(color = activeHalo, topLeft = outerTopLeft, size = outerSize, cornerRadius = outerCorner, style = Stroke(width = strokeWidth * 3.5f))
                    drawRoundRect(color = activeBorder, topLeft = outerTopLeft, size = outerSize, cornerRadius = outerCorner, style = Stroke(width = strokeWidth * 1.35f))
                }

                // Sliding inner lavender pill indicator (uniform concentric 4 dp inset around the active segment).
                val padPx = INSTRUMENT_CONTAINER_PAD.toPx()
                val segHeight = INSTRUMENT_SEGMENT_HEIGHT.toPx()
                val segTop = (size.height - segHeight) / 2f
                val segW = (size.width - padPx * 4f) / 2f
                val pillLeft = (padPx + startFrac * midX).coerceIn(padPx * 0.6f, size.width - padPx * 0.6f)
                val pillRight = (padPx + segW + endFrac * midX).coerceIn(pillLeft + segHeight, size.width - padPx * 0.6f)

                // Fade the center divider away gracefully while the pill glides across the middle.
                val crossWidth = 10.dp.toPx()
                val overlap = (min(pillRight, midX + crossWidth / 2f) - max(pillLeft, midX - crossWidth / 2f)).coerceAtLeast(0f)
                val dividerAlpha = 0.6f * (1f - (overlap / crossWidth).coerceIn(0f, 1f))
                if (dividerAlpha > 0.01f) {
                    val divHeight = INSTRUMENT_DIVIDER_HEIGHT.toPx()
                    val divTop = (size.height - divHeight) / 2f
                    drawLine(
                        color = dividerColor.copy(alpha = dividerAlpha),
                        start = Offset(midX, divTop),
                        end = Offset(midX, divTop + divHeight),
                        strokeWidth = strokeWidth,
                    )
                }

                drawRoundRect(
                    color = activeFill,
                    topLeft = Offset(pillLeft, segTop),
                    size = Size(pillRight - pillLeft, segHeight),
                    cornerRadius = CornerRadius(segHeight / 2f),
                )
            }
            .padding(horizontal = INSTRUMENT_CONTAINER_PAD),
        horizontalArrangement = Arrangement.spacedBy(INSTRUMENT_CONTAINER_PAD * 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((index, entry) in Instrument.entries.withIndex()) {
            InstrumentSegment(
                entry = entry,
                index = index,
                selected = entry == instrument,
                equalWidth = equalWidth,
                pillStartFraction = { min(leftEdge, rightEdge) },
                pillEndFraction = { max(leftEdge, rightEdge) },
                onSelect = onInstrument,
            )
        }
    }
}

@Composable
private fun RowScope.InstrumentSegment(
    entry: Instrument,
    index: Int,
    selected: Boolean,
    equalWidth: Boolean,
    pillStartFraction: () -> Float,
    pillEndFraction: () -> Float,
    onSelect: (Instrument) -> Unit,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val active = hovered || pressed || focused

    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.0f else 0.94f,
        animationSpec = if (motion.reduceMotion) snap() else spring(
            dampingRatio = 0.55f,
            stiffness = 420f,
        ),
        label = "instrumentIconScale",
    )
    val hoverAlpha by animateFloatAsState(
        targetValue = if (!selected && active) 1f else 0f,
        animationSpec = if (motion.reduceMotion) snap() else spring(stiffness = 500f),
        label = "instrumentHoverAlpha",
    )
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val hoverFill = colors.surfaceContainerHigh
    val tag = "tuner.instrument.${entry.id}"

    Box(
        modifier = Modifier
            .then(if (equalWidth) Modifier.weight(1f) else Modifier)
            .testTag(tag)
            .focusIdentity(tag)
            .pointerHoverIcon(PointerIcon.Hand)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = { if (!selected) onSelect(entry) },
            )
            .semantics { contentDescription = entry.label }
            .minimumInteractiveComponentSize(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .testTag("$tag.surface")
                .then(if (equalWidth) Modifier.fillMaxWidth() else Modifier.width(INSTRUMENT_SEGMENT_WIDTH))
                .height(INSTRUMENT_SEGMENT_HEIGHT)
                .drawBehind {
                    val radius = CornerRadius(size.height / 2f)
                    if (hoverAlpha > 0.01f) {
                        drawRoundRect(color = hoverFill.copy(alpha = hoverAlpha), cornerRadius = radius)
                    }
                    if (focused) {
                        val width = ring.toPx()
                        drawRoundRect(
                            color = ringColor,
                            topLeft = Offset(width / 2f, width / 2f),
                            size = Size(size.width - width, size.height - width),
                            cornerRadius = CornerRadius(radius.x - width / 2f),
                            style = Stroke(width = width),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val iconModifier = Modifier
                .size(INSTRUMENT_ICON_SIZE)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                }

            // Compute exact horizontal mask of the sliding lavender pill across this icon so the
            // dark selected outline reveals cleanly inside the pill as it glides underneath,
            // while the light outline clips away inside the same edge with zero overlap fringe.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawWithContent {
                        val segW = size.width
                        val stride = segW + INSTRUMENT_CONTAINER_PAD.toPx() * 2f
                        val selfLeft = index * stride
                        val pillLeft = pillStartFraction() * stride - selfLeft
                        val pillRight = segW + pillEndFraction() * stride - selfLeft
                        val clipLeft = pillLeft.coerceIn(0f, segW)
                        val clipRight = pillRight.coerceIn(clipLeft, segW)
                        if (clipLeft > 0.5f) {
                            clipRect(left = 0f, top = 0f, right = clipLeft, bottom = size.height) {
                                this@drawWithContent.drawContent()
                            }
                        }
                        if (segW - clipRight > 0.5f) {
                            clipRect(left = clipRight, top = 0f, right = segW, bottom = size.height) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(instrumentIcon(entry, selected = false, active = active)),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = iconModifier,
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawWithContent {
                        val segW = size.width
                        val stride = segW + INSTRUMENT_CONTAINER_PAD.toPx() * 2f
                        val selfLeft = index * stride
                        val pillLeft = pillStartFraction() * stride - selfLeft
                        val pillRight = segW + pillEndFraction() * stride - selfLeft
                        val clipLeft = pillLeft.coerceIn(0f, segW)
                        val clipRight = pillRight.coerceIn(clipLeft, segW)
                        if (clipRight - clipLeft > 0.5f) {
                            clipRect(left = clipLeft, top = 0f, right = clipRight, bottom = size.height) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(instrumentIcon(entry, selected = true, active = active)),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = iconModifier,
                )
            }
        }
        TembraTooltipOverlay(text = entry.label, interactionSource = interactionSource)
    }
}

/**
 * The string-count selector (spec FR-003): two separate DAW hardware keycaps (`tuner.strings`) with an illuminated
 * top LED strip, subtle recessed bottom bevel, and mini tuning-peg dot pattern (3+3 for 6-string, 4+3 for 7-string).
 * Intentionally distinct from the sliding capsule [InstrumentControl] above it. Callers show it for guitars only;
 * [numbersOnly] draws "6" and "7" (the phone form), still announced as the full labels.
 */
@Composable
internal fun StringCountControl(
    guitarStrings: GuitarStringCount,
    onGuitarStrings: (GuitarStringCount) -> Unit,
    modifier: Modifier = Modifier,
    widths: SegmentWidths = SegmentWidths.Content,
    numbersOnly: Boolean = false,
) {
    val equalWidth = widths == SegmentWidths.Equal
    Row(
        modifier = modifier.testTag("tuner.strings"),
        horizontalArrangement = Arrangement.spacedBy(STRING_KEYCAP_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (entry in GuitarStringCount.entries) {
            StringCountKeycap(
                entry = entry,
                selected = entry == guitarStrings,
                equalWidth = equalWidth,
                numbersOnly = numbersOnly,
                onSelect = onGuitarStrings,
            )
        }
    }
}

@Composable
private fun RowScope.StringCountKeycap(
    entry: GuitarStringCount,
    selected: Boolean,
    equalWidth: Boolean,
    numbersOnly: Boolean,
    onSelect: (GuitarStringCount) -> Unit,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val active = hovered || pressed

    val animSpec = if (motion.reduceMotion) snap<Color>() else tween<Color>(motion.effectiveDuration, easing = motion.standardEasing)
    val selectedFill = lerp(colors.surfaceContainerHigh, colors.primaryContainer, 0.14f)
    val idleFill = lerp(colors.surfaceContainerLowest, colors.surfaceContainerLow, 0.55f)
    val targetFill = when {
        selected -> selectedFill
        pressed -> colors.surfaceContainer
        hovered -> colors.surfaceContainerLow
        else -> idleFill
    }
    val fill by animateColorAsState(targetValue = targetFill, animationSpec = animSpec, label = "stringKeycapFill")

    val targetBorder = when {
        focused -> colors.primary
        selected -> colors.primaryContainer.copy(alpha = 0.65f)
        active -> colors.outline.copy(alpha = 0.72f)
        else -> colors.outlineVariant.copy(alpha = 0.55f)
    }
    val border by animateColorAsState(targetValue = targetBorder, animationSpec = animSpec, label = "stringKeycapBorder")

    val targetLed = if (selected) colors.primary else colors.outlineVariant.copy(alpha = 0.55f)
    val ledColor by animateColorAsState(targetValue = targetLed, animationSpec = animSpec, label = "stringKeycapLed")

    val ledGlowAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (motion.reduceMotion) snap() else tween(motion.effectiveDuration, easing = motion.standardEasing),
        label = "stringKeycapLedGlow",
    )

    val targetContent = when {
        selected -> colors.onSurface
        active -> colors.onSurfaceVariant
        else -> colors.outline
    }
    val contentColor by animateColorAsState(targetValue = targetContent, animationSpec = animSpec, label = "stringKeycapContent")

    val tag = "tuner.strings.${entry.count}"
    val drawnText = if (numbersOnly) entry.count.toString() else entry.label
    val primaryGlow = colors.primaryContainer
    val ledGlow = colors.primary
    val focusStroke = spacing.focusRingWidth
    val seamStroke = spacing.seam

    Box(
        modifier = Modifier
            .then(if (equalWidth) Modifier.weight(1f) else Modifier)
            .testTag(tag)
            .focusIdentity(tag)
            .pointerHoverIcon(PointerIcon.Hand)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = { if (!selected) onSelect(entry) },
            )
            .semantics { contentDescription = entry.label }
            .minimumInteractiveComponentSize(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .testTag("$tag.surface")
                .then(
                    if (equalWidth) {
                        Modifier.fillMaxWidth()
                    } else {
                        Modifier.widthIn(min = STRING_KEYCAP_MIN_WIDTH)
                    },
                )
                .height(STRING_KEYCAP_HEIGHT)
                .drawBehind {
                    val cornerPx = STRING_KEYCAP_RADIUS.toPx()
                    val outerCorner = CornerRadius(cornerPx)

                    // Subtle outer halo behind the lit keycap.
                    if (ledGlowAlpha > 0.01f) {
                        drawRoundRect(
                            color = primaryGlow.copy(alpha = 0.14f * ledGlowAlpha),
                            topLeft = Offset(-1.dp.toPx(), -1.dp.toPx()),
                            size = Size(size.width + 2.dp.toPx(), size.height + 2.dp.toPx()),
                            cornerRadius = CornerRadius(cornerPx + 1.dp.toPx()),
                        )
                    }

                    // Keycap body.
                    drawRoundRect(color = fill, cornerRadius = outerCorner)

                    // Recessed bottom bevel lip for tactile hardware depth.
                    val bevelH = STRING_KEYCAP_BEVEL_HEIGHT.toPx()
                    val bevelAlpha = if (selected) 0.28f else 0.44f
                    drawRoundRect(
                        color = Color.Black.copy(alpha = bevelAlpha),
                        topLeft = Offset(1.dp.toPx(), size.height - bevelH - 0.5.dp.toPx()),
                        size = Size(size.width - 2.dp.toPx(), bevelH),
                        cornerRadius = CornerRadius(cornerPx / 2f),
                    )

                    // Border stroke (thickens cleanly on keyboard focus).
                    val strokeW = if (focused) focusStroke.toPx() else seamStroke.toPx()
                    val inset = strokeW / 2f
                    drawRoundRect(
                        color = border,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - strokeW, size.height - strokeW),
                        cornerRadius = CornerRadius(cornerPx - inset),
                        style = Stroke(width = strokeW),
                    )

                    // Top illuminated LED bar (widens and glows softly when selected).
                    val ledW = lerp(STRING_KEYCAP_LED_WIDTH_OFF.toPx(), STRING_KEYCAP_LED_WIDTH_ON.toPx(), ledGlowAlpha)
                    val ledH = STRING_KEYCAP_LED_HEIGHT.toPx()
                    val ledLeft = (size.width - ledW) / 2f
                    val ledTop = STRING_KEYCAP_LED_TOP.toPx()
                    val ledCorner = CornerRadius(ledH / 2f)
                    if (ledGlowAlpha > 0.01f) {
                        val haloExpand = 2.dp.toPx()
                        drawRoundRect(
                            color = ledGlow.copy(alpha = 0.34f * ledGlowAlpha),
                            topLeft = Offset(ledLeft - haloExpand, ledTop - haloExpand * 0.65f),
                            size = Size(ledW + haloExpand * 2f, ledH + haloExpand * 1.3f),
                            cornerRadius = CornerRadius((ledH + haloExpand * 1.3f) / 2f),
                        )
                    }
                    drawRoundRect(
                        color = ledColor,
                        topLeft = Offset(ledLeft, ledTop),
                        size = Size(ledW, ledH),
                        cornerRadius = ledCorner,
                    )
                }
                .padding(
                    start = if (numbersOnly) STRING_KEYCAP_PAD_COMPACT else STRING_KEYCAP_PAD_WIDE,
                    end = if (numbersOnly) STRING_KEYCAP_PAD_COMPACT else STRING_KEYCAP_PAD_WIDE,
                    top = STRING_KEYCAP_CONTENT_TOP_OFFSET,
                ),
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeadstockPegGlyph(
                isSevenString = entry == GuitarStringCount.Seven,
                tint = contentColor,
                accentDot = if (selected) colors.primary else contentColor,
            )
            Text(
                text = drawnText,
                style = TembraTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "\"tnum\" 1"),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Mini headstock tuning-peg dots: 3+3 for 6-string, 4+3 for 7-string (the extra low-B peg sits at bottom-left). */
@Composable
private fun HeadstockPegGlyph(
    isSevenString: Boolean,
    tint: Color,
    accentDot: Color,
) {
    Canvas(modifier = Modifier.size(width = STRING_PEG_GLYPH_WIDTH, height = STRING_PEG_GLYPH_HEIGHT)) {
        val leftX = size.width * 0.25f
        val rightX = size.width * 0.75f
        val radius = 1.2.dp.toPx()
        if (isSevenString) {
            for (i in 0..2) {
                val y = size.height * PEG_YS_SEVEN[i]
                drawCircle(color = tint, radius = radius, center = Offset(leftX, y))
                drawCircle(color = tint, radius = radius, center = Offset(rightX, y))
            }
            // Extra 7th low-B peg dot.
            drawCircle(color = accentDot, radius = radius, center = Offset(leftX, size.height * PEG_YS_SEVEN[3]))
        } else {
            for (f in PEG_YS_SIX) {
                val y = size.height * f
                drawCircle(color = tint, radius = radius, center = Offset(leftX, y))
                drawCircle(color = tint, radius = radius, center = Offset(rightX, y))
            }
        }
    }
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

/** The mode selector (spec FR-001): small, primary accent, `tuner.mode`. */
@Composable
internal fun ModeControl(
    mode: TunerMode,
    onMode: (TunerMode) -> Unit,
    modifier: Modifier = Modifier,
    widths: SegmentWidths = SegmentWidths.Content,
) {
    TembraSegmentedControl(
        items = modeItems,
        selectedId = mode.id,
        onSelect = { id -> TunerMode.entries.firstOrNull { it.id == id }?.let(onMode) },
        style = SegmentedStyle.Small,
        modifier = modifier,
        widths = widths,
        testTag = "tuner.mode",
    )
}

/**
 * The top strip of the Auto Listen card in the phone, stacked and wide forms (`TunerLayout.pillInCard`): the [pill] at its right end; the strip keeps its
 * height without one, so nothing under it moves when a pill appears.
 */
@Composable
internal fun PillStrip(pill: AudioStatePill?) {
    val spacing = TembraTheme.spacing
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = spacing.sm, end = spacing.md).heightIn(min = spacing.pillHeight),
        contentAlignment = Alignment.CenterEnd,
    ) {
        if (pill != null) AudioStatePillView(pill)
    }
}

/** The audio-state pill in its three states: colour, glyph and pulse per contracts/tuner-screen.md; `tuner.pill`. */
@Composable
internal fun AudioStatePillView(pill: AudioStatePill, modifier: Modifier = Modifier) {
    val colors = TembraTheme.colors
    when (pill) {
        AudioStatePill.MicActive -> TembraStatusPill(text = pill.label, color = colors.primary, modifier = modifier, icon = TembraIcon.Mic, pulsing = true, testTag = "tuner.pill")
        AudioStatePill.ToneOut -> TembraStatusPill(text = pill.label, color = colors.secondary, modifier = modifier, icon = TembraIcon.VolumeUp, testTag = "tuner.pill")
        AudioStatePill.TestSignal -> TembraStatusPill(text = pill.label, color = colors.tertiary, modifier = modifier, icon = TembraIcon.Timeline, testTag = "tuner.pill")
    }
}
