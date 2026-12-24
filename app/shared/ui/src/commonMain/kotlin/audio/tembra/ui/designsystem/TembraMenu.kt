package audio.tembra.ui.designsystem

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import audio.tembra.ui.perf.anchorRoot
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.shortcuts.RegisterOverlay

/**
 * The app's dropdown (contracts/design-system-additions.md, feature 009): [anchor] is the caller's control that opens
 * it (the slot is rendered in place, so the menu drops from the anchor); while [expanded] the [items] are listed on
 * `surfaceContainerHighest` as 44 dp rows whose hover and focus tint the row (`surfaceContainerHigh` on hover, the
 * `primary` focus ring on keyboard focus); choosing a row calls [onSelect] with its id and the caller closes the
 * menu through [onDismiss]. Disabled rows stay listed in `onSurfaceVariant` at the disabled alpha and select nothing.
 * A choice row ([MenuItemSpec.selected] not null) reads selected or not; the current one is drawn in `primary` with a
 * trailing check (`<testTag>.<id>.check`). A row that carries a [MenuItemSpec.modifier] has it before its own
 * modifiers, and one with a [MenuItemSpec.description] is read by it in its label's place. The menu carries [testTag]
 * and each row `<testTag>.<id>`; a caller whose rows are named after something else than the list (a kit's rows after
 * the picker's pill) gives [rowTagPrefix].
 *
 * [offset] is where a pointer opened the menu, counted from the anchor's bottom-left ([menuOffsetAt] turns a pointer
 * position into it): a menu opened by a secondary click has a corner at the pointer (feature 011, FR-012). The list
 * opens to the pointer's right and below it where the window has the room, to its left where it would pass the
 * window's right edge and above it where it would pass the foot, that corner at the pointer either way, and it never
 * leaves the window. Without an offset the list drops from the anchor.
 *
 * One exception, which is Material's and every dropdown's: a list keeps 48 dp away from the top and the foot of the
 * room the system's bars leave in the window. A pointer nearer the window's edge than that (at the foot of a desktop
 * window above the taskbar, 96 dp; of the fold's screen, 136 dp) can have no corner of the list at it: the list rests
 * against that limit, as near the pointer as it may be.
 */
@Composable
fun TembraMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    items: List<MenuItemSpec>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
    offset: DpOffset = DpOffset.Zero,
    rowTagPrefix: String? = testTag,
    anchor: @Composable () -> Unit,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    Box(modifier = modifier) {
        anchor()
        // Escape's close-overlay action closes it (feature 011, contracts/keyboard-shortcuts.md rule 4).
        if (expanded) RegisterOverlay(onDismiss)
        // What the list drops from: its control, or, opened at a pointer, that one point. Material places a dropdown
        // from the four edges of what it drops from, so only something without a size keeps a corner of the list at
        // the pointer when the list has to open leftward or upward; from the control's own box it ended a control's
        // width or height off the pointer, and lay that much over it.
        val from = if (offset == DpOffset.Zero) {
            Modifier.matchParentSize()
        } else {
            Modifier.align(AbsoluteAlignment.BottomLeft).absoluteOffset(offset.x, offset.y).requiredSize(0.dp)
        }
        Box(modifier = from) {
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = onDismiss,
                modifier = Modifier.anchorRoot().testTagIfSet(testTag).widthIn(min = spacing.soundMenuWidth).heightIn(max = MenuMaxHeight),
                shape = RoundedCornerShape(TembraShapes.medium),
                containerColor = colors.surfaceContainerHighest,
            ) {
                for (item in items) {
                    val rowTag = rowTagPrefix?.let { "$it.${item.id}" }
                    TembraMenuRow(
                        item = item,
                        onClick = {
                            onDismiss()
                            onSelect(item.id)
                        },
                        checkTag = rowTag?.let { "$it.check" },
                        modifier = Modifier.testTagIfSet(rowTag),
                    )
                }
            }
        }
    }
}

/** One 44 dp row; hover and focus come from the item's injected source or a remembered one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TembraMenuRow(item: MenuItemSpec, onClick: () -> Unit, checkTag: String?, modifier: Modifier = Modifier) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = item.interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val current = item.selected == true
    val content = when {
        !item.enabled -> colors.onSurfaceVariant.copy(alpha = DisabledAlpha)
        current -> colors.primary
        hovered || pressed -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    val fill = if ((hovered || pressed) && item.enabled) colors.surfaceContainerHigh else colors.surfaceContainerHighest
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    // Material's ripple would lay its lighter hover overlay over the row's own tint; the row draws its states itself.
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
    DropdownMenuItem(
        text = {
            Text(
                text = item.label,
                // What a screen reader is given in the label's place, where the row says more than its label shows.
                modifier = item.description?.let { words -> Modifier.semantics { contentDescription = words } } ?: Modifier,
                style = TembraTheme.typography.labelMedium,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        onClick = onClick,
        modifier = modifier
            .then(item.modifier)
            .pointerHoverIcon(PointerIcon.Hand)
            .heightIn(min = spacing.touchTargetMin)
            .then(if (item.selected != null) Modifier.semantics { selected = current } else Modifier)
            .drawBehind {
                drawRect(color = fill)
                if (focused) drawFocusRing(ringColor, ring.toPx(), CornerRadius(0f))
            },
        leadingIcon = item.icon?.let { icon ->
            {
                Icon(
                    imageVector = TembraIcons.vector(icon),
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(spacing.pickerIconSize),
                )
            }
        },
        trailingIcon = if (current) {
            {
                Icon(
                    imageVector = TembraIcons.vector(TembraIcon.Check),
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(spacing.pickerIconSize).testTagIfSet(checkTag),
                )
            }
        } else {
            null
        },
        enabled = item.enabled,
        interactionSource = source,
        contentPadding = PaddingValues(horizontal = spacing.md),
    )
    }
}

private val MenuMaxHeight = androidx.compose.ui.unit.Dp(360f)
private const val DisabledAlpha = 0.38f

/**
 * The [TembraMenu] offset that drops the menu at [pointer], a position in the anchor's own coordinates (as
 * `onSecondaryClick` reports it), for an anchor [anchorHeight] pixels tall: the dropdown's offset counts from the
 * anchor's bottom-left.
 */
internal fun Density.menuOffsetAt(pointer: Offset, anchorHeight: Int): DpOffset =
    DpOffset(pointer.x.toDp(), (pointer.y - anchorHeight).toDp())
