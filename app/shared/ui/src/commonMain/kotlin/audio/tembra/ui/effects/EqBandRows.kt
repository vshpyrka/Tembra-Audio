package audio.tembra.ui.effects

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.SettingUnit
import audio.tembra.ui.designsystem.TembraToggle
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.hoverArea
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import kotlinx.collections.immutable.ImmutableList

/**
 * The equaliser's bands under its plot (feature 013, contracts/effects-ui.md "EqBandRows"; spec FR-024, FR-026): one
 * row per band with its number, its type and its values ("3 · Bell · 3.2 kHz · +4.2dB", a cut's slope in the gain's
 * place, a notch's frequency alone) and the band's switch. A tap on a row selects its band ([onSelect], from 0); the
 * [selected] row is marked. The rows stand in one column, and in two from 480 dp of their own width, filled row by
 * row as the design's four tiles are. [index] is the card's place in its rack, which the rows' tags carry.
 */
@Composable
internal fun EqBandRows(
    bands: ImmutableList<EqBand>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    onBandOn: (band: Int, on: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    index: Int = 0,
) {
    val spacing = TembraTheme.spacing
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides spacing.touchTargetMin) {
        Layout(
            content = {
                bands.forEachIndexed { band, value ->
                    BandRow(
                        band = band,
                        value = value,
                        selected = band == selected,
                        onSelect = onSelect,
                        onBandOn = onBandOn,
                        index = index,
                    )
                }
            },
            modifier = modifier,
        ) { measurables, constraints ->
            val gap = spacing.sm.roundToPx()
            val bounded = constraints.hasBoundedWidth
            val columns = if (bounded && constraints.maxWidth >= TwoColumnsFrom.roundToPx()) 2 else 1
            val width = if (bounded) constraints.maxWidth else measurables.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0
            val cell = ((width - gap * (columns - 1)) / columns).coerceAtLeast(0)
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(cell)) }
            val lines = placeables.chunked(columns)
            val heights = lines.map { line -> line.maxOf { it.height } }
            layout(width, heights.sum()) {
                var y = 0
                lines.forEachIndexed { line, row ->
                    row.forEachIndexed { column, placeable -> placeable.placeRelative(column * (cell + gap), y) }
                    y += heights[line]
                }
            }
        }
    }
}

/** One band's row: the words select the band, the switch at its end turns the band on and off. */
@Composable
private fun BandRow(
    band: Int,
    value: EqBand,
    selected: Boolean,
    onSelect: (Int) -> Unit,
    onBandOn: (band: Int, on: Boolean) -> Unit,
    index: Int,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val fill = colors.surfaceContainerHigh
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    val tag = EffectsTestTags.band(index, band)
    Row(
        modifier = Modifier
            .heightIn(min = spacing.touchTargetMin)
            .testTag(tag)
            .focusIdentity(tag)
            .hoverArea(hovered, TembraShapes.default)
            .drawBehind {
                val radius = CornerRadius(TembraShapes.default.toPx())
                if (selected) drawRoundRect(color = fill, cornerRadius = radius)
                if (focused) drawFocusRing(ringColor, ring.toPx(), radius)
            }
            .pointerHoverIcon(PointerIcon.Hand)
            .selectable(selected = selected, interactionSource = source, indication = null, onClick = { onSelect(band) })
            .padding(start = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = words(band, value),
            style = TembraTheme.typographyExtras.tabularParam,
            color = when {
                !value.on -> colors.onSurfaceVariant.copy(alpha = OFF_ALPHA)
                selected -> colors.onSurface
                else -> colors.onSurfaceVariant
            },
            modifier = Modifier.weight(1f),
        )
        TembraToggle(
            checked = value.on,
            onCheckedChange = { on -> onBandOn(band, on) },
            modifier = Modifier.semantics { contentDescription = EffectsCopy.bandName(band + 1) },
            testTag = EffectsTestTags.bandOn(index, band),
            tooltip = EffectsCopy.bandName(band + 1),
        )
    }
}

/** "3 · Bell · 3.2 kHz · +4.2dB": the number, the type, the frequency and what the type reads besides (spec FR-026). */
private fun words(band: Int, value: EqBand): String {
    val frequency = SettingUnit.Hertz.format(value.frequencyHz)
    val further = when (value.type) {
        EqBandType.LowShelf, EqBandType.Bell, EqBandType.HighShelf -> SettingUnit.Decibel.format(value.gainDb)
        EqBandType.LowCut, EqBandType.HighCut -> value.slope.label
        EqBandType.Notch -> null
    }
    return listOfNotNull((band + 1).toString(), value.type.label, frequency, further).joinToString(SEPARATOR)
}

/** The rows' own width from which they stand in two columns (contracts/effects-ui.md "EqBandRows"). */
private val TwoColumnsFrom = 480.dp
private const val SEPARATOR = " · "

/** The words of a band that is off: Material's disabled content. */
private const val OFF_ALPHA = 0.38f
