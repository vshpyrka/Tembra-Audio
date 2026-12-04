package audio.tembra.ui.tuner

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalFlexBoxApi
import androidx.compose.foundation.layout.FlexAlignItems
import androidx.compose.foundation.layout.FlexBox
import androidx.compose.foundation.layout.FlexJustifyContent
import androidx.compose.foundation.layout.FlexWrap
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import audio.tembra.core.tuner.TargetString
import audio.tembra.ui.theme.TembraTheme

/**
 * At most seven cards, lowest string first (spec FR-017, FR-023): two columns when stacked; three when wide, or two
 * when that fills every row (the cello), the grid narrowing so the cards keep their size, a short last row centred,
 * and with a [heightBudget] and a [widthBudget] the square cards shrinking, or spreading over more columns, until the
 * grid fits them ([WideStringGrid], feature 005); in phone landscape and above a tabletop fold as many as fill two rows. A specified [rowMinHeight] (landscape) makes every row at least that tall
 * and its cards equally tall, so the rows fill the card. A change of strings moves the cards as [travel] says.
 */
@OptIn(ExperimentalFlexBoxApi::class)
@Composable
internal fun StringCardGrid(
    strings: List<TargetString>,
    travel: StringTravel,
    playingIndex: Int?,
    layout: TunerLayout,
    onAudition: (Int) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    rowMinHeight: Dp = Dp.Unspecified,
    heightBudget: Dp = Dp.Unspecified,
    widthBudget: Dp = Dp.Unspecified,
) {
    val spacing = TembraTheme.spacing
    val gap = when (layout) {
        TunerLayout.Stacked, TunerLayout.Pocket, TunerLayout.Landscape, TunerLayout.Tabletop -> spacing.sm
        TunerLayout.Wide -> spacing.lg
    }
    // Wide: three columns, or two when that fills every row and three would not (the cello's four strings: 2 + 2),
    // each card the size three columns across `byEarGridMaxWidthWide` give it; with budgets the cards shrink, or spread
    // over more columns, to fit them (WideStringGrid).
    val wideBase = if (strings.size % WIDE_COLUMNS != 0 && strings.size % 2 == 0) 2 else WIDE_COLUMNS
    val wideFull = (spacing.byEarGridMaxWidthWide - gap * (WIDE_COLUMNS - 1)) / WIDE_COLUMNS
    val wide = if (heightBudget.isSpecified && widthBudget.isSpecified) {
        WideStringGrid.arrange(strings.size, wideBase, wideFull, gap, widthBudget, heightBudget, spacing.stringCardMinWide)
    } else {
        WideStringGrid(wideBase, wideFull)
    }
    val columns = when (layout) {
        TunerLayout.Stacked, TunerLayout.Pocket -> 2
        TunerLayout.Wide -> wide.columns
        TunerLayout.Landscape, TunerLayout.Tabletop -> ((strings.size + 1) / 2).coerceAtLeast(1)
    }
    val maxWidth = when (layout) {
        TunerLayout.Stacked, TunerLayout.Pocket -> spacing.byEarGridMaxWidth
        // In whole pixels, so that a card's share of the row is the arranged size and not half a pixel less.
        TunerLayout.Wide -> with(LocalDensity.current) { (wide.card.roundToPx() * columns + gap.roundToPx() * (columns - 1)).toDp() }
        TunerLayout.Landscape, TunerLayout.Tabletop -> Dp.Unspecified
    }
    val stretched = rowMinHeight.isSpecified
    LookaheadScope {
        Box(modifier = Modifier.widthIn(max = maxWidth).then(modifier)) {
            // Under the cards that stay, which slide over them.
            for (string in travel.leaving) {
                key(string.numeral) {
                    StringCard(string = string, playing = false, layout = layout, onAudition = {}, onStop = {}, modifier = travel.gone(this@LookaheadScope, string))
                }
            }
            FlexBox(
                modifier = Modifier.fillMaxWidth(),
                config = {
                    wrap(FlexWrap.Wrap)
                    gap(gap)
                    // A short last row: centred when wide, otherwise its empty slots stay empty.
                    justifyContent(if (layout == TunerLayout.Wide) FlexJustifyContent.Center else FlexJustifyContent.Start)
                    alignItems(if (stretched) FlexAlignItems.Stretch else FlexAlignItems.Start)
                },
            ) {
                strings.forEachIndexed { index, string ->
                    key(string.numeral) {
                        StringCard(
                            string = string,
                            playing = playingIndex == index,
                            layout = layout,
                            onAudition = { onAudition(index) },
                            onStop = onStop,
                            modifier = Modifier
                                .flex {
                                    // An equal share of a full row, in whole pixels: `columns` cards always fit a row and one more never does.
                                    basis(((flexBoxMainAxisMax - gap.roundToPx() * (columns - 1)) / columns).toDp())
                                    shrink(0f)
                                }
                                .withoutMinimumWidth()
                                .then(if (stretched) Modifier.heightIn(min = rowMinHeight) else Modifier)
                                .then(travel.present(this@LookaheadScope, string)),
                        )
                    }
                }
            }
        }
    }
}

/**
 * `FlexBox` never makes an item narrower than its least intrinsic width, which it asks for with unbounded constraints:
 * the answer is none, so a card takes its share of the row whatever its content (large fonts grow it taller instead).
 */
private fun Modifier.withoutMinimumWidth(): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) return@layout layout(0, 0) {}
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

private const val WIDE_COLUMNS = 3
