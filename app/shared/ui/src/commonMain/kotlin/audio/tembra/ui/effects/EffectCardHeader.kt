package audio.tembra.ui.effects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.designsystem.TembraToggle
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.hoverArea
import audio.tembra.ui.designsystem.pointerMenuAnchor
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.transport.TransportButton

/**
 * The row at the top of an effect's card, and all of a collapsed card (feature 013, contracts/effects-ui.md
 * "EffectCardHeader"; spec FR-012, FR-013, FR-016, FR-017, FR-064, FR-066): the effect's glyph, its name over the
 * preset caption, the small picture of its curve while the card is collapsed, the effect's switch and the button of
 * the card's menu. A row of 56 dp, taller only when a large font needs it. A tap on the row outside its two controls is
 * [onToggleCard]; the switch is [onOn]; a row of the menu is [onMenu] with its id (`EffectsTestTags.ENTRY_REMOVE` and
 * the others) and a preset [onPreset] with its name. The row is a heading for screen readers and says whether its card
 * is open; the switch is named with the effect, the button with the effect and "menu", which is also its tooltip.
 *
 * Keyboard focus meets the row itself first, then its switch, then its menu button, and after them the card's body in
 * the contract's order (handles, chips, knobs; spec FR-065). The contract's list of a card's stops begins with the
 * switch; the row stands before it because it is where the card begins on screen and for a screen reader, and because
 * Enter or Space on it is the only way to open or collapse the card without a pointer (SC-011): a collapsed card's
 * handles and knobs are reached through it.
 *
 * [menu] is the menu's state: the card passes its own, so that a secondary click anywhere on the card opens the same
 * menu at the pointer.
 *
 * An effect of a type this version does not know reads "Unavailable effect" (spec FR-038): it has no glyph, no
 * picture and no switch, its row opens nothing, and its menu offers the moves and Remove. [tempo] and [signature] are
 * the rack's, for the small picture.
 */
@Composable
internal fun EffectCardHeader(
    effect: EffectUi,
    onToggleCard: () -> Unit,
    onOn: (Boolean) -> Unit,
    onMenu: (entry: String) -> Unit,
    onPreset: (name: String) -> Unit,
    tempo: Tempo,
    signature: TimeSignature,
    modifier: Modifier = Modifier,
    menu: EffectMenuState = rememberEffectMenuState(),
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val type = effect.type
    val name = if (type == null) EffectsCopy.unavailableEffect else effect.name
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val tag = EffectsTestTags.cardHeader(effect.index)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = EffectCardDefaults.RowHeight)
            .testTag(tag)
            // One node for screen readers also where the row is no button: the unknown effect's name is its heading.
            .semantics(mergeDescendants = true) {
                heading()
                if (type != null) {
                    if (effect.open) collapse { onToggleCard(); true } else expand { onToggleCard(); true }
                }
            }
            .then(
                if (type == null) {
                    Modifier
                } else {
                    Modifier
                        .focusIdentity(tag)
                        .hoverArea(hovered, TembraShapes.large)
                        .drawBehind { if (focused) drawFocusRing(ringColor, ring.toPx(), CornerRadius(TembraShapes.large.toPx())) }
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = source, indication = null, onClick = onToggleCard)
                },
            )
            .padding(start = spacing.md, end = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.padding(end = spacing.sm).size(GlyphSize), contentAlignment = Alignment.Center) {
            if (type != null) Icon(imageVector = TembraIcons.vector(type.glyph), contentDescription = null, tint = colors.primary)
        }
        Column(modifier = Modifier.weight(1f).padding(vertical = spacing.xs)) {
            Text(text = name, style = TembraTheme.typography.labelLarge, color = colors.onSurface)
            if (effect.caption.isNotBlank()) {
                Text(text = effect.caption, style = TembraTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        if (type != null) {
            if (!effect.open) {
                EffectMiniature(
                    effect = effect,
                    modifier = Modifier.padding(start = spacing.sm, end = spacing.xs).size(EffectCardDefaults.MiniatureWidth, EffectCardDefaults.MiniatureHeight),
                    tempo = tempo,
                    signature = signature,
                )
            }
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides spacing.touchTargetMin) {
                TembraToggle(
                    checked = effect.on,
                    onCheckedChange = onOn,
                    modifier = Modifier.semantics { contentDescription = name },
                    testTag = EffectsTestTags.cardOn(effect.index),
                )
            }
        }
        EffectCardMenu(
            expanded = menu.expanded,
            effect = effect,
            onDismiss = menu::close,
            onSelect = onMenu,
            onPreset = onPreset,
            offset = menu.offset,
        ) {
            TransportButton(
                icon = TembraIcon.MoreVert,
                description = EffectsCopy.menuOf(name),
                onClick = menu::open,
                modifier = Modifier.pointerMenuAnchor(menu.anchor),
                testTag = EffectsTestTags.cardMenu(effect.index),
            )
        }
    }
}

private val GlyphSize = 24.dp
