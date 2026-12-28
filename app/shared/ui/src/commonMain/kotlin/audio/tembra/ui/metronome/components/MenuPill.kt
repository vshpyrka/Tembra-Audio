package audio.tembra.ui.metronome.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import audio.tembra.ui.designsystem.AnchoredDropdownMenu
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.metronome.MetronomeCopy
import audio.tembra.ui.perf.anchorRoot
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.shortcuts.RegisterOverlay

/** How a [MenuPill] is drawn. */
internal enum class MenuPillLook {
    /** The filled selected-chip look (`secondaryContainer`); the default. */
    Accent,

    /** The click sound pill's look, for a pill that sits at the end of a labelled row. */
    Plain,
}

/**
 * The compact layouts' menu pill (design iteration D1): a fully rounded pill in the selected-chip accent
 * (`secondaryContainer`, hover and press `secondary`) showing [label] with an `expand_more` chevron, drawn 32 dp tall
 * inside a 44 dp target, a button described by [description] whose state reads "Collapsed" or "Expanded" with its menu.
 * The menu on `surfaceContainerHighest` lists [entries] with a trailing check on [selectedId]; choosing another calls
 * [onSelect], the current one selects nothing again. The pill carries [testTag], its drawn label `<testTag>.label` and
 * each entry `<testTag>.<id>` with its check `<testTag>.<id>.check`. Keyboard focus draws the `primary` ring; Enter
 * opens the menu. [look] picks the drawing: [MenuPillLook.Accent] (the default) is the filled chip above,
 * [MenuPillLook.Plain] the click sound pill's quiet look (`surfaceContainerHigh`, hover and press
 * `surfaceContainerHighest`, `onSurface` text, `outline` chevron, no minimum height), for a pill at the end of a
 * labelled row. The menu is the same for both and opens at the pill, under it or above it
 * ([AnchoredDropdownMenu]). [TimeSignatureMenu] and [StyleMenu] are this pill for their values.
 */
@Composable
internal fun MenuPill(
    label: String,
    description: String,
    entries: List<MenuEntry>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    /** False draws the pill dimmed and read-only (the count-in while a take runs, feature 010 FR-018). */
    enabled: Boolean = true,
    look: MenuPillLook = MenuPillLook.Accent,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    var open by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val raised = enabled && (hovered || pressed)
    val plain = look == MenuPillLook.Plain
    val dim = if (enabled) 1f else DISABLED_ALPHA
    val fill = when {
        plain -> if (raised) colors.surfaceContainerHighest else colors.surfaceContainerHigh
        raised -> colors.secondary
        else -> colors.secondaryContainer.copy(alpha = dim)
    }
    val content = when {
        plain -> colors.onSurface.copy(alpha = dim)
        raised -> colors.onSecondary
        else -> colors.onSecondaryContainer.copy(alpha = dim)
    }
    val chevron = if (plain) colors.outline.copy(alpha = dim) else content
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary

    Box(modifier = modifier) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides spacing.touchTargetMin) {
            Box(
                modifier = Modifier
                    .testTag(testTag)
                    .pointerHoverIcon(PointerIcon.Hand).clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button) { open = true }
                    .semantics {
                        contentDescription = description
                        stateDescription = if (open) MetronomeCopy.expanded else MetronomeCopy.collapsed
                        if (!enabled) disabled()
                    }
                    .minimumInteractiveComponentSize(),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .then(if (plain) Modifier else Modifier.heightIn(min = spacing.chipHeight))
                        .drawBehind {
                            val radius = CornerRadius(size.height / 2)
                            drawRoundRect(color = fill, cornerRadius = radius)
                            if (focused) drawFocusRing(ringColor, ring.toPx(), radius)
                        }
                        .then(
                            if (plain) {
                                Modifier.padding(horizontal = spacing.md, vertical = MetronomeDefaults.SoundPillVerticalPadding)
                            } else {
                                Modifier.padding(start = spacing.md, end = spacing.sm)
                            },
                        ),
                    horizontalArrangement = Arrangement.spacedBy(if (plain) spacing.sm else spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The pill's description already names the value: the drawn label stays out of the merged node.
                    Text(
                        text = label,
                        style = TembraTheme.typography.labelMedium,
                        color = content,
                        maxLines = 1,
                        modifier = Modifier.testTag("$testTag.label").clearAndSetSemantics {},
                    )
                    Icon(
                        imageVector = TembraIcons.vector(TembraIcon.ExpandMore),
                        contentDescription = null,
                        tint = chevron,
                        modifier = Modifier.size(MetronomeDefaults.SoundPillChevronSize),
                    )
                }
            }
        }
        // Escape's close-overlay action closes it (feature 011, contracts/keyboard-shortcuts.md rule 4).
        if (open) RegisterOverlay { open = false }
        AnchoredDropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            // Bounded height: see MetronomeDefaults.MenuMaxHeight (iOS popup layers can offer infinite height).
            modifier = Modifier.anchorRoot().width(spacing.soundMenuWidth).heightIn(max = MetronomeDefaults.MenuMaxHeight),
            shape = RoundedCornerShape(TembraShapes.medium),
            containerColor = colors.surfaceContainerHighest,
        ) {
            for (entry in entries) {
                val current = entry.id == selectedId
                DropdownMenuItem(
                    text = {
                        Text(
                            text = entry.label,
                            style = TembraTheme.typography.labelMedium,
                            color = if (current) colors.primary else colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    },
                    onClick = {
                        open = false
                        if (!current) onSelect(entry.id)
                    },
                    modifier = Modifier
                        .testTag("$testTag.${entry.id}")
                        .semantics { this.selected = current },
                    trailingIcon = if (current) {
                        {
                            Icon(
                                imageVector = TembraIcons.vector(TembraIcon.Check),
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(MetronomeDefaults.SoundGlyphSize).testTag("$testTag.${entry.id}.check"),
                            )
                        }
                    } else {
                        null
                    },
                    contentPadding = PaddingValues(horizontal = spacing.md),
                )
            }
        }
    }
}

private const val DISABLED_ALPHA = 0.38f
