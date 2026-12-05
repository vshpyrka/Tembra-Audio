package audio.tembra.ui.tuner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import audio.tembra.core.tuner.GuitarStringCount
import audio.tembra.core.tuner.TargetString
import audio.tembra.core.tuner.TuningPreset
import audio.tembra.ui.designsystem.TembraGradientCard
import audio.tembra.ui.designsystem.verticalScrollWithScrollbar
import audio.tembra.ui.theme.TembraTheme

/**
 * The By Ear card (spec FR-017, contracts/tuner-screen.md): the phone form puts one row above the cards with the string
 * count (as numbers), the preset picker and the loop icon toggle, and shows no audio-state pill (the playing card says
 * "Playing"); in the stacked and wide layouts the string
 * count (guitar only, [guitarStrings] null hides it), the preset picker and the loop toggle sit above the string cards; in phone
 * landscape those live in the settings column and the cards fill the card in two rows (research R9); above a tabletop
 * fold (feature 005, FR-004) the cards fill the card the same way and the settings sit below the fold. Wide, the
 * square cards shrink to fit the card's height ([FittedByEarBlock], feature 005) and the block sits in its middle; the
 * stacked (phone portrait) column scrolls instead. It takes only
 * the fields it renders, so a reading-only state change leaves it untouched.
 */
@Composable
internal fun ByEarPane(
    guitarStrings: GuitarStringCount?,
    preset: TuningPreset,
    presets: List<TuningPreset>,
    loopTone: Boolean,
    playingIndex: Int?,
    callbacks: TunerCallbacks,
    layout: TunerLayout,
    modifier: Modifier = Modifier,
) {
    val spacing = TembraTheme.spacing
    val gradients = TembraTheme.gradients
    val strings = remember(preset) { preset.strings }
    val travel = rememberStringTravel(strings)
    when (layout) {
        TunerLayout.Landscape, TunerLayout.Tabletop -> TembraGradientCard(glow = gradients.byEarWide, modifier = modifier, testTag = "tuner.byEar") {
            FilledStringCards(strings = strings, travel = travel, playingIndex = playingIndex, layout = layout, onAudition = callbacks.onAudition, onStop = callbacks.onStopAudition)
        }
        // The phone: one scrolling column with the controls row (string count, preset, loop icon) over the cards.
        TunerLayout.Phone -> TembraGradientCard(glow = gradients.byEarCompact, modifier = modifier, testTag = "tuner.byEar") {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScrollWithScrollbar(rememberScrollState())
                    .padding(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PhoneByEarControls(guitarStrings, preset, presets, loopTone, callbacks, maxWidth = spacing.byEarGridMaxWidth)
                StringCardGrid(
                    strings = strings,
                    travel = travel,
                    playingIndex = playingIndex,
                    layout = layout,
                    onAudition = callbacks.onAudition,
                    onStop = callbacks.onStopAudition,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        TunerLayout.Stacked, TunerLayout.Pocket -> TembraGradientCard(glow = gradients.byEarCompact, modifier = modifier, testTag = "tuner.byEar") {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScrollWithScrollbar(rememberScrollState())
                    .padding(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ByEarControls(guitarStrings, preset, presets, loopTone, callbacks, maxWidth = spacing.byEarGridMaxWidth)
                StringCardGrid(
                    strings = strings,
                    travel = travel,
                    playingIndex = playingIndex,
                    layout = layout,
                    onAudition = callbacks.onAudition,
                    onStop = callbacks.onStopAudition,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        TunerLayout.Wide -> WideByEarCard(
            strings = strings,
            travel = travel,
            playingIndex = playingIndex,
            callbacks = callbacks,
            modifier = modifier,
            controls = { ByEarControls(guitarStrings, preset, presets, loopTone, callbacks, maxWidth = spacing.byEarGridMaxWidthWide) },
        )
    }
}

/**
 * The string cards alone in the wide By Ear card, for the pane beside a book-posture hinge (design iteration D3): the
 * string count, the preset and the loop tone are in the tuner's controls card on the other side of the hinge.
 */
@Composable
internal fun ByEarCardsPane(preset: TuningPreset, playingIndex: Int?, callbacks: TunerCallbacks, modifier: Modifier = Modifier) {
    val strings = remember(preset) { preset.strings }
    WideByEarCard(strings = strings, travel = rememberStringTravel(strings), playingIndex = playingIndex, callbacks = callbacks, modifier = modifier, controls = {})
}

/** The wide By Ear card: [controls] over the fitted grid of square cards ([FittedByEarBlock]). */
@Composable
private fun WideByEarCard(
    strings: List<TargetString>,
    travel: StringTravel,
    playingIndex: Int?,
    callbacks: TunerCallbacks,
    modifier: Modifier,
    controls: @Composable () -> Unit,
) {
    val spacing = TembraTheme.spacing
    TembraGradientCard(glow = TembraTheme.gradients.byEarWide, modifier = modifier, testTag = "tuner.byEar") {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val viewport = maxHeight - spacing.md * 2
            // The block is centred, so another row of cards moves it, the controls with the cards. The scope holds the box
            // that centres it: outside, the place it glides to would follow its height on the way.
            LookaheadScope {
                Box(modifier = Modifier.fillMaxSize().verticalScrollWithScrollbar(rememberScrollState()).padding(spacing.md), contentAlignment = Alignment.Center) {
                    FittedByEarBlock(
                        modifier = travel.glide(this@LookaheadScope),
                        viewportHeight = viewport,
                        gap = spacing.md,
                        controls = controls,
                        grid = { width, height ->
                            StringCardGrid(
                                strings = strings,
                                travel = travel,
                                playingIndex = playingIndex,
                                layout = TunerLayout.Wide,
                                onAudition = callbacks.onAudition,
                                onStop = callbacks.onStopAudition,
                                modifier = Modifier.fillMaxWidth(),
                                heightBudget = height,
                                widthBudget = width,
                            )
                        },
                    )
                }
            }
        }
    }
}

/**
 * The string count (guitar only, [guitarStrings] null hides it), the preset picker and the loop toggle in one row no
 * wider than [maxWidth]; the picker and the toggle wrap onto further lines when the width or large fonts leave them no
 * room (spec FR-023).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByEarControls(
    guitarStrings: GuitarStringCount?,
    preset: TuningPreset,
    presets: List<TuningPreset>,
    loopTone: Boolean,
    callbacks: TunerCallbacks,
    maxWidth: Dp,
) {
    val spacing = TembraTheme.spacing
    FlowRow(
        modifier = Modifier.widthIn(max = maxWidth).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (guitarStrings != null) StringCountControl(guitarStrings = guitarStrings, onGuitarStrings = callbacks.onGuitarStrings)
        TuningPresetPicker(
            current = preset,
            presets = presets,
            onPreset = callbacks.onPreset,
            modifier = Modifier.weight(1f).widthIn(min = spacing.presetPickerMinWidth),
        )
        LoopToneToggle(checked = loopTone, onCheckedChange = callbacks.onLoopTone)
    }
}

/**
 * The phone's controls row: the string count as numbers (guitar only), the picker with the width the others leave (never
 * under `presetPickerMinWidthCompact`, so the three share one row on a 360 dp wide phone) and the loop icon; when the
 * count comes or goes it fades in where it stands or out where it stood, taking no room on its way out, and the picker
 * is drawn gliding to its new place and width while the row's layout stays put ([StringCountMotion]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneByEarControls(
    guitarStrings: GuitarStringCount?,
    preset: TuningPreset,
    presets: List<TuningPreset>,
    loopTone: Boolean,
    callbacks: TunerCallbacks,
    maxWidth: Dp,
) {
    val spacing = TembraTheme.spacing
    val motion = rememberStringCountMotion(guitarStrings)
    LookaheadScope {
        Box(modifier = Modifier.widthIn(max = maxWidth).fillMaxWidth()) {
            // Under the row, so the picker glides over it.
            motion.leaving?.let {
                StringCountControl(guitarStrings = it, onGuitarStrings = {}, numbersOnly = true, modifier = motion.gone(this@LookaheadScope))
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (guitarStrings != null) {
                    StringCountControl(guitarStrings = guitarStrings, onGuitarStrings = callbacks.onGuitarStrings, numbersOnly = true, modifier = motion.present(this@LookaheadScope))
                }
                TuningPresetPicker(
                    current = preset,
                    presets = presets,
                    onPreset = callbacks.onPreset,
                    modifier = Modifier.weight(1f).widthIn(min = spacing.presetPickerMinWidthCompact).then(motion.beside(spacing.sm)),
                )
                LoopToneButton(checked = loopTone, onCheckedChange = callbacks.onLoopTone)
            }
        }
    }
}

/**
 * The wide By Ear block (feature 005): [controls] at their own height, then [grid] [gap] under them, handed the width
 * and the height left of [viewportHeight] as its budgets so the cards fit rather than scroll. Both are centred horizontally,
 * and the parent centres the block in the viewport when it is shorter than it; only when the grid cannot shrink enough
 * (its cards at their minimum) is the block taller than the viewport, and its scrolling parent scrolls. The budget is
 * worked out in layout from the measured controls; nothing measured is written back to composition.
 */
@Composable
private fun FittedByEarBlock(
    viewportHeight: Dp,
    gap: Dp,
    controls: @Composable () -> Unit,
    grid: @Composable (width: Dp, height: Dp) -> Unit,
    modifier: Modifier = Modifier,
) {
    SubcomposeLayout(modifier = modifier) { constraints ->
        val width = constraints.maxWidth
        val loose = Constraints(maxWidth = width)
        val controlPlaceables = subcompose(ByEarSlot.Controls, controls).map { it.measure(loose) }
        val controlsHeight = controlPlaceables.maxOfOrNull { it.height } ?: 0
        // No controls (the pane beside a hinge): no gap above the grid either.
        val gapPx = if (controlsHeight > 0) gap.roundToPx() else 0
        val budget = (viewportHeight.roundToPx() - controlsHeight - gapPx).coerceAtLeast(0).toDp()
        val gridPlaceables = subcompose(ByEarSlot.Grid) { grid(width.toDp(), budget) }.map { it.measure(loose) }
        val gridHeight = gridPlaceables.maxOfOrNull { it.height } ?: 0
        // Constrained: while the block glides it is measured at the height it is passing through.
        layout(width, constraints.constrainHeight(controlsHeight + gapPx + gridHeight)) {
            controlPlaceables.forEach { it.place((width - it.width) / 2, 0) }
            gridPlaceables.forEach { it.place((width - it.width) / 2, controlsHeight + gapPx) }
        }
    }
}

/** The two slots of [FittedByEarBlock]. */
private enum class ByEarSlot { Controls, Grid }

/**
 * The landscape grid: two rows that share the card's inner height (never under `stringCardHeightLandscape`), scrolling
 * only when large fonts make the cards taller than that.
 */
@Composable
private fun FilledStringCards(
    strings: List<TargetString>,
    travel: StringTravel,
    playingIndex: Int?,
    layout: TunerLayout,
    onAudition: (Int) -> Unit,
    onStop: () -> Unit,
) {
    val spacing = TembraTheme.spacing
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val rowMinHeight = maxOf(spacing.stringCardHeightLandscape, (maxHeight - spacing.md * 2 - spacing.sm) / 2)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollWithScrollbar(rememberScrollState())
                .padding(spacing.md),
        ) {
            StringCardGrid(
                strings = strings,
                travel = travel,
                playingIndex = playingIndex,
                layout = layout,
                onAudition = onAudition,
                onStop = onStop,
                rowMinHeight = rowMinHeight,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
