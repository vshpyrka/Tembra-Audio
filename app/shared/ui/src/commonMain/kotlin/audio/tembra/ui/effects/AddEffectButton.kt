package audio.tembra.ui.effects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * "Add effect" after a rack's last card (feature 013, contracts/effects-ui.md "AddEffectButton"; spec FR-011, FR-064):
 * a full-width button at least 44 dp tall inside the design's dashed outline, which opens the picker ([onAdd]). At
 * eight effects it is not [enabled] and its text is the reason, "A rack holds eight effects". Hover fills it, keyboard
 * focus draws the `primary` ring, both through [interactionSource].
 */
@Composable
internal fun AddEffectButton(
    enabled: Boolean,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val fill = if (enabled && (hovered || pressed)) colors.surfaceContainerHigh else null
    val outline = colors.outlineVariant
    val content = if (enabled) colors.primary else colors.onSurfaceVariant.copy(alpha = DISABLED_ALPHA)
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val seam = spacing.seam
    val dash = spacing.xs
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = spacing.touchTargetMin)
            .testTag(EffectsTestTags.ADD)
            .focusIdentity(EffectsTestTags.ADD)
            .drawWithCache {
                val radius = CornerRadius(TembraShapes.medium.toPx())
                val width = seam.toPx()
                val dashed = Stroke(width = width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), dash.toPx())))
                onDrawBehind {
                    if (fill != null) drawRoundRect(color = fill, cornerRadius = radius)
                    drawRoundRect(
                        color = outline,
                        topLeft = Offset(width / 2, width / 2),
                        size = Size(size.width - width, size.height - width),
                        cornerRadius = radius,
                        style = dashed,
                    )
                    if (focused) drawFocusRing(ringColor, ring.toPx(), radius)
                }
            }
            // A disabled clickable reports no hover: the button tracks it itself, as the transport's buttons do.
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier.hoverable(source))
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onAdd)
            .padding(horizontal = spacing.md, vertical = spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (enabled) {
            Icon(imageVector = TembraIcons.vector(TembraIcon.Add), contentDescription = null, tint = content, modifier = Modifier.size(spacing.pickerIconSize))
        }
        Text(
            text = if (enabled) EffectsCopy.addEffect else EffectsCopy.rackFull,
            style = TembraTheme.typography.labelLarge,
            color = content,
            textAlign = TextAlign.Center,
        )
    }
}

private const val DISABLED_ALPHA = 0.38f
