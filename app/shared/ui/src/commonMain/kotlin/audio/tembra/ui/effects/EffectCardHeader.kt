package audio.tembra.ui.effects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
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
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme

/**
 * The row at the top of an effect's card, and all of a collapsed card (feature 013, contracts/effects-ui.md
 * "EffectCardHeader"; spec FR-013, FR-016, FR-017, FR-066): the effect's glyph, its name over the preset caption, the
 * small picture of its curve while the card is collapsed, and the effect's switch. A row of 56 dp, taller only when a
 * large font needs it. A tap on the row outside its controls is [onToggleCard]; the switch is [onOn]. The row is a
 * heading for screen readers and says whether its card is open; the switch is named with the effect.
 *
 * An effect of a type this version does not know reads "Unavailable effect" (spec FR-038): it has no glyph, no
 * picture and no switch, and its row opens nothing. [tempo] and [signature] are the rack's, for the small picture.
 */
@Composable
internal fun EffectCardHeader(
    effect: EffectUi,
    onToggleCard: () -> Unit,
    onOn: (Boolean) -> Unit,
    tempo: Tempo,
    signature: TimeSignature,
    modifier: Modifier = Modifier,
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
            .heightIn(min = RowHeight)
            .testTag(tag)
            .semantics {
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
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Box(modifier = Modifier.size(GlyphSize), contentAlignment = Alignment.Center) {
            if (type != null) Icon(imageVector = TembraIcons.vector(type.glyph), contentDescription = null, tint = colors.primary)
        }
        Column(modifier = Modifier.weight(1f).padding(vertical = spacing.xs)) {
            Text(text = name, style = TembraTheme.typography.labelLarge, color = colors.onSurface)
            if (effect.caption.isNotBlank()) {
                Text(text = effect.caption, style = TembraTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        if (type != null) {
            if (!effect.open) EffectMiniature(effect = effect, modifier = Modifier.size(MiniatureWidth, MiniatureHeight), tempo = tempo, signature = signature)
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides spacing.touchTargetMin) {
                TembraToggle(
                    checked = effect.on,
                    onCheckedChange = onOn,
                    modifier = Modifier.semantics { contentDescription = name },
                    testTag = EffectsTestTags.cardOn(effect.index),
                )
            }
        }
    }
}

/** A collapsed card is this row (contracts/effects-ui.md "Layout rules"). */
private val RowHeight = 56.dp
private val GlyphSize = 24.dp

/** The small picture of the curve in a collapsed row (contracts/effects-ui.md "EffectMiniature"). */
private val MiniatureWidth = 72.dp
private val MiniatureHeight = 24.dp
