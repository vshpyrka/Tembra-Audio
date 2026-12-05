package audio.tembra.ui.tuner

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import audio.tembra.core.tuner.TunerMode
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.hoverArea
import audio.tembra.ui.designsystem.testTagIfSet
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * The phone form's mode button: it names only the mode a tap switches [to] (Auto Listen shows "By Ear", By Ear shows
 * "Auto Listen"), drawn as a rounded button with the mode's glyph so it reads as tappable; at least 44 dp tall, hover
 * tints it, keyboard focus draws a `primary` ring. A `Button` tagged `tuner.mode.<id of [to]>`. When [to] changes, the label
 * and glyph crossfade while the button's width glides to the new content, so its right edge and the tabs beside it stay put.
 */
@Composable
internal fun ModeSwitchButton(
    to: TunerMode,
    onMode: (TunerMode) -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
) {
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val colors = TembraTheme.colors
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(TembraShapes.medium)
    val tag = "tuner.mode.${to.id}"
    Row(
        modifier = modifier
            .testTagIfSet(tag)
            .focusIdentity(tag)
            .defaultMinSize(minHeight = spacing.touchTargetMin)
            .clip(shape)
            .background(colors.primaryContainer, shape)
            .border(if (focused) spacing.focusRingWidth else spacing.seam, if (focused) colors.primary else colors.primary.copy(alpha = BORDER_ALPHA), shape)
            .hoverArea(hovered, TembraShapes.medium)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = { onMode(to) })
            .padding(horizontal = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = to,
            transitionSpec = {
                fadeIn(tween(motion.effectiveDuration, easing = motion.standardEasing)) togetherWith
                    fadeOut(tween(motion.effectiveDuration, easing = motion.standardEasing)) using
                    SizeTransform(clip = false) { _, _ -> tween(motion.effectiveDuration, easing = motion.standardEasing) }
            },
            contentAlignment = Alignment.Center,
            label = "modeButton",
        ) { target ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = TembraIcons.vector(if (target == TunerMode.AutoListen) TembraIcon.Mic else TembraIcon.Hearing),
                    contentDescription = null,
                    tint = colors.onPrimaryContainer,
                    modifier = Modifier.size(spacing.segmentIconLarge),
                )
                Text(text = target.label, style = TembraTheme.typography.labelMedium, color = colors.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private const val BORDER_ALPHA = 0.4f
