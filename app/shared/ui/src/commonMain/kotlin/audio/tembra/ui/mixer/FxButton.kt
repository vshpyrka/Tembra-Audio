package audio.tembra.ui.mixer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import audio.tembra.ui.designsystem.TembraTooltip
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * The master strip's door to the master's rack (feature 013, contracts/effects-ui.md "FxButton"; spec FR-059, FR-064):
 * the letters "FX" and, while the rack holds effects, their [count], on a button 36 dp tall like the strips' Solo and
 * Mute, whose row of the master strip it takes, so the fader keeps its throw. It is [lit] in the `primary` lavender
 * while at least one effect sounds, as a strip's Solo lights. Hover raises the fill, keyboard focus draws the `primary`
 * ring, and a pointer at rest shows [description], the button's accessible name ("Master effects").
 */
@Composable
internal fun FxButton(
    count: Int,
    lit: Boolean,
    onClick: () -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val fill = when {
        lit -> colors.primary
        hovered -> colors.surfaceContainerHighest
        else -> colors.surfaceContainerHigh
    }
    val content = if (lit) colors.scrim else colors.onSurfaceVariant
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    TembraTooltip(text = description, interactionSource = source, modifier = modifier) {
        Row(
            modifier = Modifier
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                .height(MixerStripDefaults.ToggleSize)
                .widthIn(min = MixerStripDefaults.ToggleSize)
                .drawBehind {
                    val radius = CornerRadius(TembraShapes.small.toPx())
                    drawRoundRect(fill, cornerRadius = radius)
                    if (focused) drawFocusRing(ringColor, ring.toPx(), radius)
                }
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description }
                .padding(horizontal = spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(MixerCopy.fx, style = TembraTheme.typography.labelLarge, color = content, maxLines = 1, softWrap = false)
            if (count > 0) {
                Text(count.toString(), style = TembraTheme.typographyExtras.tabularParam, color = content, maxLines = 1, softWrap = false)
            }
        }
    }
}
