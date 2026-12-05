package audio.tembra.ui.metronome.components

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.testTagIfSet
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * One sound in the expanded layout's "Click Timbre" grid (contracts/design-system-additions.md, research R10): a 44 dp
 * tile with a 28 dp glyph box and the sound's name, one choice among the sounds (`selected` semantics).
 *
 * Selected: `secondaryContainer` at 20 % with a `secondary` border, glyph and name. Otherwise `surfaceContainerHigh`
 * with a faint `outlineVariant` border that hover raises to `outline`, and hover turns the glyph and name `primary`.
 * [dashed] is the design system's state of the empty Custom tile: a dashed border (hover `primary`) around a `primary`
 * "+". [muted] is the state of a Custom tile whose sound could not be loaded: the name and glyph in `onSurfaceVariant`,
 * still clickable. A tile that is not [enabled] (the Custom tile while a file is imported) ignores clicks and draws its
 * name and glyph at the disabled alpha. [trailing] holds an action beside the name, such as the filled Custom tile's
 * Replace button. Keyboard focus draws a `primary` ring.
 *
 * Without a [plate] the selected look switches at once. With one, the tile is a piece of a grid whose selection glides:
 * the selected fill and border are not drawn by the tile but by the [plate], a single element the grid moves from the
 * old tile to the new one (see [SoundSelectionPlate]); the tile invokes it first, under its glyph and name, only while it
 * is selected. One progress value then fades the tile's own base fill and border away as it becomes selected (and back
 * in as it is deselected) and blends the glyph box, glyph and name between their resting and selected colours, so the
 * whole tile settles in step with the plate without a motion system of its own. Hover, press, dashed, muted and
 * disabled states are not part of that blend: they colour the resting side and stay instant. A selected tile also
 * draws above its siblings (`zIndex`), so the plate is not covered by later tiles while it passes over them.
 */
@Composable
internal fun ClickSoundTile(
    label: String,
    icon: TembraIcon,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dashed: Boolean = false,
    enabled: Boolean = true,
    muted: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
    plate: (@Composable () -> Unit)? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val raised = enabled && (hovered || pressed)
    val disabled = colors.onSurface.copy(alpha = MetronomeDefaults.DISABLED_ALPHA)
    val glides = plate != null

    // 0 = resting, 1 = selected. Without a plate the selected look is not a blend, so the value only follows the flag.
    val target = if (selected) 1f else 0f
    val animated by animateFloatAsState(target, tween(motion.effectiveDuration, easing = motion.standardEasing), label = "soundTileSelection")
    val progress = if (glides) animated else target

    val restingFill = colors.surfaceContainerHigh
    val restingBorder = when {
        dashed && raised -> colors.primary
        dashed -> colors.outlineVariant.copy(alpha = MetronomeDefaults.DASHED_BORDER_ALPHA)
        raised -> colors.outline
        else -> colors.outlineVariant.copy(alpha = MetronomeDefaults.SOUND_TINT_ALPHA)
    }
    val selectedFill = colors.secondaryContainer.copy(alpha = MetronomeDefaults.SOUND_TINT_ALPHA)
    val restingGlyphBox = if (dashed) colors.primaryContainer.copy(alpha = MetronomeDefaults.SOUND_TINT_ALPHA) else colors.surfaceContainerHighest
    val restingGlyph = when {
        !enabled -> disabled
        dashed || raised -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val restingText = when {
        !enabled -> disabled
        dashed || raised -> colors.primary
        muted -> colors.onSurfaceVariant
        else -> colors.onSurface
    }
    val glyphBox = lerp(restingGlyphBox, colors.secondaryContainer, progress)
    val glyph = if (enabled) lerp(restingGlyph, colors.secondary, progress) else restingGlyph
    val text = if (enabled) lerp(restingText, colors.secondary, progress) else restingText
    val seam = spacing.seam
    val dash = MetronomeDefaults.DashLength
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val secondary = colors.secondary

    Box(
        modifier = modifier
            .testTagIfSet(testTag)
            .height(spacing.soundTileHeight)
            .then(if (glides && selected) Modifier.zIndex(1f) else Modifier)
            .pointerHoverIcon(PointerIcon.Hand).selectable(selected = selected, interactionSource = source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .drawBehind {
                val radius = CornerRadius(TembraShapes.default.toPx())
                // With a plate the selected side is the plate's: the base only fades out as the tile becomes selected.
                val fillColor = if (glides) restingFill.faded(1f - progress) else if (selected) selectedFill else restingFill
                val borderColor = if (glides) restingBorder.faded(1f - progress) else if (selected) secondary else restingBorder
                drawRoundRect(color = fillColor, cornerRadius = radius)
                val width = seam.toPx()
                val dashPx = dash.toPx()
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(width / 2, width / 2),
                    size = Size(size.width - width, size.height - width),
                    cornerRadius = CornerRadius(radius.x - width / 2),
                    style = Stroke(width = width, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(dashPx, dashPx)) else null),
                )
            }
            // After the children, so the plate does not paint over the ring.
            .drawWithContent {
                drawContent()
                if (focused) drawFocusRing(ringColor, ring.toPx(), CornerRadius(TembraShapes.default.toPx()))
            },
    ) {
        if (glides && selected) plate()
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = MetronomeDefaults.SoundTilePadding),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(spacing.soundTileGlyphBox)
                    .background(glyphBox, RoundedCornerShape(TembraShapes.small)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = TembraIcons.vector(icon),
                    contentDescription = null,
                    tint = glyph,
                    modifier = Modifier.size(MetronomeDefaults.SoundGlyphSize),
                )
            }
            Text(
                text = label,
                style = TembraTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (trailing != null) trailing()
        }
    }
}

/**
 * The selected tile's fill and border as one element that glides (the owner's request, 2026-12-05): `secondaryContainer`
 * at 20 % with a `secondary` border, the same radius and inset the tile drew itself before. The grid creates it once as
 * movable content inside a [LookaheadScope], and only the selected tile invokes it, so a new selection moves the content
 * to the new tile and [animateBounds] animates its bounds from the old tile's to the new one's (tiles in the two columns
 * differ in position, and in width when their labels do). The animation sits on the plate alone, never on a tile or a
 * weighted row child, because `animateBounds` changes the size its node reports to its parent and the grid's layout must
 * not move. The plate draws only, takes no input and has no semantics beyond [testTag].
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun SoundSelectionPlate(lookaheadScope: LookaheadScope, testTag: String) {
    val colors = TembraTheme.colors
    val motion = TembraTheme.motion
    val seam = TembraTheme.spacing.seam
    val fill = colors.secondaryContainer.copy(alpha = MetronomeDefaults.SOUND_TINT_ALPHA)
    val border = colors.secondary
    Box(
        modifier = Modifier
            .testTag(testTag)
            .animateBounds(lookaheadScope, boundsTransform = { _, _ -> tween<Rect>(motion.effectiveDuration, easing = motion.standardEasing) })
            .fillMaxSize()
            .drawBehind {
                val radius = CornerRadius(TembraShapes.default.toPx())
                drawRoundRect(color = fill, cornerRadius = radius)
                val width = seam.toPx()
                drawRoundRect(
                    color = border,
                    topLeft = Offset(width / 2, width / 2),
                    size = Size(size.width - width, size.height - width),
                    cornerRadius = CornerRadius(radius.x - width / 2),
                    style = Stroke(width = width),
                )
            },
    )
}

private fun Color.faded(by: Float): Color = copy(alpha = alpha * by)
