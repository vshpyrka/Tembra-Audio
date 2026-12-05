package audio.tembra.ui.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * Content-width tabs with no container: each shows its text with a `focusRingWidth` underline in `primary` under the
 * selected one, whose text is `primary` too; the others are `onSurfaceVariant` and rise to `onSurface` on hover or
 * press. Colours fade over the motion token, keyboard focus draws a `primary` ring, and every tab's interactive box is
 * at least 44 dp. The [items] are [SegmentSpec]s (the label is the node's description, `text` is drawn); selecting
 * the selected tab calls nothing. With a [testTag], every tab carries `<tag>.<id>`.
 */
@Composable
fun TembraTabs(
    items: List<SegmentSpec>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    Row(
        modifier = modifier.testTagIfSet(testTag),
        horizontalArrangement = Arrangement.spacedBy(TembraTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (item in items) {
            Tab(item = item, selected = item.id == selectedId, onSelect = onSelect, testTag = testTag?.let { "$it.${item.id}" })
        }
    }
}

@Composable
private fun Tab(item: SegmentSpec, selected: Boolean, onSelect: (String) -> Unit, testTag: String?) {
    val spacing = TembraTheme.spacing
    val colors = TembraTheme.colors
    val motion = TembraTheme.motion
    val interactionSource = item.interactionSource ?: remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val target = when {
        selected -> colors.primary
        hovered || pressed -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    val content by animateColorAsState(target, tween(motion.effectiveDuration, easing = motion.standardEasing), label = "tabContent")
    val underline by animateColorAsState(
        targetValue = if (selected) colors.primary else Color.Transparent,
        animationSpec = tween(motion.effectiveDuration, easing = motion.standardEasing),
        label = "tabUnderline",
    )
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    Box(
        modifier = Modifier
            .testTagIfSet(testTag)
            .focusIdentity(testTag)
            .hoverArea(hovered, TembraShapes.small)
            .pointerHoverIcon(PointerIcon.Hand)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = { if (!selected) onSelect(item.id) },
            )
            .semantics { contentDescription = item.label }
            .minimumInteractiveComponentSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .drawBehind { if (focused) drawFocusRing(ringColor, ring.toPx(), CornerRadius(TembraShapes.small.toPx())) }
                .padding(horizontal = spacing.xs)
                // The underline is drawn at the content's width, below the text's own padding, so the tab hugs its text.
                .drawBehind { drawRect(underline, topLeft = Offset(0f, size.height - ring.toPx()), size = Size(size.width, ring.toPx())) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = item.text,
                style = TembraTheme.typography.labelLarge,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = spacing.xs),
            )
            Spacer(modifier = Modifier.height(ring))
        }
    }
}
