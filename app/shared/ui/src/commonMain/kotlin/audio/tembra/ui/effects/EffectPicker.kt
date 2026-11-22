package audio.tembra.ui.effects

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import audio.tembra.core.effects.EffectType
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.perf.anchorRoot
import audio.tembra.ui.shortcuts.RegisterOverlay
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * The list "Add effect" opens (feature 013, contracts/effects-ui.md "EffectPicker"; spec FR-011): the five effects in
 * their order, each row its glyph, its name and one line saying what it does in plain words. Choosing a row closes the
 * list ([onDismiss]) and reports the type ([onPick]); Escape and a tap outside close it. [anchor] is the control that
 * opens it, rendered in place, so the list drops from it.
 *
 * The list is the design system's dropdown in every part (`TembraMenu`: the `medium` radius on
 * `surfaceContainerHighest`, rows of at least 44 dp whose hover tints them and whose keyboard focus draws the
 * `primary` ring, the overlay Escape closes), except that a row here holds two lines, which `MenuItemSpec` cannot say.
 * The rows carry `effects.picker.<type>`.
 */
@Composable
internal fun EffectPicker(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onPick: (EffectType) -> Unit,
    modifier: Modifier = Modifier,
    anchor: @Composable () -> Unit,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    Box(modifier = modifier) {
        anchor()
        if (expanded) RegisterOverlay(onDismiss)
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            modifier = Modifier.anchorRoot().testTag(PICKER).widthIn(min = spacing.soundMenuWidth),
            shape = RoundedCornerShape(TembraShapes.medium),
            containerColor = colors.surfaceContainerHighest,
        ) {
            for (type in EffectType.entries) {
                PickerRow(
                    type = type,
                    onClick = {
                        onDismiss()
                        onPick(type)
                    },
                )
            }
        }
    }
}

/** One effect: its glyph, its name and its line. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickerRow(type: EffectType, onClick: () -> Unit) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val fill = if (hovered || pressed) colors.surfaceContainerHigh else colors.surfaceContainerHighest
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    // The row draws its own states: Material's ripple would lay a lighter overlay over the hover tint.
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        DropdownMenuItem(
            text = {
                Column(modifier = Modifier.padding(vertical = spacing.xs)) {
                    Text(text = type.label, style = TembraTheme.typography.labelLarge, color = colors.onSurface)
                    Text(text = type.line, style = TembraTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            },
            onClick = onClick,
            modifier = Modifier
                .testTag(EffectsTestTags.picker(type.wire))
                .pointerHoverIcon(PointerIcon.Hand)
                .heightIn(min = spacing.touchTargetMin)
                .drawBehind {
                    drawRect(color = fill)
                    if (focused) drawFocusRing(ringColor, ring.toPx(), CornerRadius(0f))
                },
            leadingIcon = {
                Icon(imageVector = TembraIcons.vector(type.glyph), contentDescription = null, tint = colors.primary, modifier = Modifier.size(spacing.pickerIconSize))
            },
            interactionSource = source,
            contentPadding = PaddingValues(horizontal = spacing.md),
        )
    }
}

/** The open list itself; a row continues it with its type (`effects.picker.reverb`). */
private val PICKER = EffectsTestTags.picker("").removeSuffix(".")
