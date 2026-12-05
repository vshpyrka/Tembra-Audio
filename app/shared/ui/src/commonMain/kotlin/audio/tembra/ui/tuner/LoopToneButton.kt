package audio.tembra.ui.tuner

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import audio.tembra.ui.designsystem.TembraTooltip
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.hoverArea
import audio.tembra.ui.designsystem.testTagIfSet
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * The phone form's loop toggle (spec FR-017): only the repeat glyph, drawn as a `touchTargetMin` square inside the
 * platform's minimum interactive size, which is also what keeps the controls row equally tall with or without the
 * string count (its segments take the same size). Lit (`primaryContainer`
 * fill, `onPrimaryContainer` glyph) while [checked], `surfaceContainerHigh` and `onSurfaceVariant` when off; hover tints
 * it and keyboard focus draws the `primary` ring, and hover or focus shows the name "Loop Tone" in a tooltip (spec 003 FR-024). A `Switch` named "Loop Tone", tagged `tuner.loop`.
 */
@Composable
internal fun LoopToneButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
) {
    val spacing = TembraTheme.spacing
    val colors = TembraTheme.colors
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val fill: Color = if (checked) colors.primaryContainer else colors.surfaceContainerHigh
    val content: Color = if (checked) colors.onPrimaryContainer else colors.onSurfaceVariant
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    TembraTooltip(text = TunerCopy.loopTone, interactionSource = source, modifier = modifier) {
        Box(
            modifier = Modifier
                .testTagIfSet("tuner.loop")
                .focusIdentity("tuner.loop")
                .minimumInteractiveComponentSize()
                .size(spacing.touchTargetMin)
                .drawBehind {
                    val radius = CornerRadius(TembraShapes.medium.toPx())
                    drawRoundRect(fill, cornerRadius = radius)
                    if (focused) drawFocusRing(ringColor, ring.toPx(), radius)
                }
                .hoverArea(hovered, TembraShapes.medium)
                .pointerHoverIcon(PointerIcon.Hand)
                .toggleable(value = checked, interactionSource = source, indication = null, role = Role.Switch, onValueChange = onCheckedChange)
                .semantics { contentDescription = TunerCopy.loopTone },
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = TembraIcons.vector(TembraIcon.Repeat), contentDescription = null, tint = content, modifier = Modifier.size(spacing.pickerIconSize))
        }
    }
}
