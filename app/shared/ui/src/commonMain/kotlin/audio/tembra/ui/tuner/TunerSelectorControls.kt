package audio.tembra.ui.tuner

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import audio.tembra.core.tuner.GuitarStringCount
import audio.tembra.core.tuner.Instrument
import audio.tembra.core.tuner.TunerMode
import audio.tembra.ui.designsystem.SegmentAccent
import audio.tembra.ui.designsystem.SegmentSpec
import audio.tembra.ui.designsystem.SegmentWidths
import audio.tembra.ui.designsystem.SegmentedStyle
import audio.tembra.ui.designsystem.TembraSegmentedControl
import audio.tembra.ui.designsystem.TembraStatusPill
import audio.tembra.ui.designsystem.TembraTabs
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

// The three selectors' segments depend only on the enums, so they are built once rather than on every recomposition.
private val instrumentItems = Instrument.entries.map { SegmentSpec(it.id, it.label) }
private val stringItems = GuitarStringCount.entries.map { SegmentSpec(it.count.toString(), it.label) }
// Phone: the numbers alone, announced as before.
private val stringNumberItems = GuitarStringCount.entries.map { SegmentSpec(it.count.toString(), it.label, text = it.count.toString()) }
private val modeItems = TunerMode.entries.map { SegmentSpec(it.id, it.label, if (it == TunerMode.AutoListen) TembraIcon.Mic else TembraIcon.Hearing) }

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

/** The instrument as tabs (the phone form): the same ids, `tuner.instrument.<id>`. */
@Composable
internal fun InstrumentTabs(instrument: Instrument, onInstrument: (Instrument) -> Unit, modifier: Modifier = Modifier) {
    TembraTabs(
        items = instrumentItems,
        selectedId = instrument.id,
        onSelect = { id -> Instrument.entries.firstOrNull { it.id == id }?.let(onInstrument) },
        modifier = modifier,
        testTag = "tuner.instrument",
    )
}

/** The string-count selector (spec FR-003): small, subtle accent, `tuner.strings`; callers show it for guitars only; [numbersOnly] draws "6" and "7" (the phone form), still announced as the labels. */
@Composable
internal fun StringCountControl(
    guitarStrings: GuitarStringCount,
    onGuitarStrings: (GuitarStringCount) -> Unit,
    modifier: Modifier = Modifier,
    widths: SegmentWidths = SegmentWidths.Content,
    numbersOnly: Boolean = false,
) {
    TembraSegmentedControl(
        items = if (numbersOnly) stringNumberItems else stringItems,
        selectedId = guitarStrings.count.toString(),
        onSelect = { id -> GuitarStringCount.entries.firstOrNull { it.count.toString() == id }?.let(onGuitarStrings) },
        style = SegmentedStyle.Small,
        modifier = modifier,
        accent = SegmentAccent.Subtle,
        widths = widths,
        testTag = "tuner.strings",
    )
}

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
