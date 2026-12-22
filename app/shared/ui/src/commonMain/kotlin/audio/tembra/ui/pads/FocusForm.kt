package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import audio.tembra.engine.perf.PerfSection
import audio.tembra.ui.designsystem.verticalScrollWithScrollbar
import audio.tembra.ui.perf.traceFirstDraw
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.shortcuts.PadsShortcuts
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.roundToInt
import kotlinx.collections.immutable.persistentListOf

/**
 * The focus form (feature 014, contracts/pads-ui.md §5; spec FR-032, FR-036): one sound at a time on large pads. Its
 * parts are the eight sound pads, the overview of all eight sounds in the bar on show, the selected sound's row (its
 * name and the place for its controls, [soundControls]) and that sound's steps. [form] says where they stand and how
 * large: the pads above the rest or beside it, the overview only where the height allows it, and the whole form
 * scrolling as the last resort, when its room is lower than everything at 44 dp.
 *
 * One layout places the parts by [form]'s numbers, so a change of arrangement moves them and builds none of them
 * again: a touch on the steps, the pads' pulses and the field's state go on through it. The step field's first draw
 * is the second slice of `pads.open`. Another bar on show turns the field's page ([BarPage]) and nothing else; the
 * field counts its pointers in [presses] for Follow, and answers the keyboard through [keys] (spec FR-066).
 */
@Composable
internal fun FocusForm(
    state: PadsUiState.Sequencer,
    form: PadsForm.Focus,
    callbacks: PadsCallbacks,
    telemetry: TransportTelemetry,
    modifier: Modifier = Modifier,
    presses: StepFieldPresses? = null,
    keys: PadsShortcuts? = null,
    soundControls: @Composable (SoundUi) -> Unit = {},
) {
    val selected = state.selected
    val row = remember(selected) { persistentListOf(selected) }
    val scroll = rememberScrollState()
    Layout(
        content = {
            SoundPadGrid(
                sounds = state.sounds,
                selected = state.selectedSound,
                timing = state.timing,
                playing = state.playing,
                telemetry = telemetry,
                onPress = callbacks.onSoundPress,
                modifier = Modifier.layoutId(FocusPart.Pads),
                columns = form.padColumns,
            )
            if (form.overview) {
                PatternOverview(
                    steps = state.steps,
                    selected = state.selectedSound,
                    grid = state.grid,
                    bar = state.barOnShow,
                    timing = state.timing,
                    playing = state.playing,
                    telemetry = telemetry,
                    modifier = Modifier.layoutId(FocusPart.Overview),
                )
            }
            Row(
                modifier = Modifier.layoutId(FocusPart.Sound),
                horizontalArrangement = Arrangement.spacedBy(TembraTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = selected.name,
                    style = TembraTheme.typography.titleMedium,
                    color = TembraTheme.colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag(PadsTestTags.SOUND_NAME),
                )
                soundControls(selected)
            }
            // The first draw is traced on the page's root, which stays while the bars come and go, so a bar turned
            // never counts as a second `pads.open`.
            BarPage(BarOnShow(state.barOnShow, state.steps), Modifier.layoutId(FocusPart.Steps).traceFirstDraw(PerfSection.PADS_OPEN)) { page ->
                StepField(
                    steps = page.steps,
                    rows = row,
                    grid = state.grid,
                    columns = form.stepColumns,
                    bar = page.bar,
                    bars = state.bars,
                    timing = state.timing,
                    playing = state.playing,
                    telemetry = telemetry,
                    callbacks = callbacks,
                    editable = state.editable,
                    // In a form that scrolls, a touch that goes up or down first is the scroll's.
                    paintAnyDirection = !form.scrolls,
                    mode = state.mode,
                    presses = presses,
                    cursor = state.cursor,
                    selected = state.selectedSound,
                    keys = keys,
                )
            }
        },
        modifier = modifier.testTag(PadsTestTags.FORM_FOCUS).then(if (form.scrolls) Modifier.verticalScrollWithScrollbar(scroll) else Modifier),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else form.contentHeight.roundToPx()
        val margin = PadsLayout.Margin.roundToPx()
        val gap = PadsLayout.Gap.roundToPx()
        val foot = PadsLayout.Foot.roundToPx()
        val soundRow = PadsLayout.SoundRowHeight.roundToPx()
        val inner = (width - margin * 2).coerceAtLeast(0)
        val padLines = (state.sounds.size + form.padColumns - 1) / form.padColumns

        // The pads first: above they take the whole width and say where the rest begins, beside they take the start.
        val padsWidth: Int
        val padsHeight: Int
        val left: Int
        var top: Int
        when (form.pads) {
            PadsPlace.Above -> {
                padsWidth = inner
                padsHeight = (form.padSize.height.toPx() * padLines).roundToInt() + gap * (padLines - 1)
                left = margin
                top = padsHeight + gap
            }
            PadsPlace.Beside -> {
                padsWidth = (form.padSize.width.toPx() * form.padColumns).roundToInt() + gap * (form.padColumns - 1)
                // What the foot leaves, and never less than the pads' lines at the form's height in whole pixels: each
                // gap and the foot are made whole on their own (8 dp are 19.5 px at 390 dpi), which a height counted in
                // dp does not see. The pads may then reach a pixel or two into the foot, never under 44 dp.
                val padLinesHeight = (form.padSize.height.toPx() * padLines).roundToInt() + gap * (padLines - 1)
                padsHeight = maxOf(height - foot, padLinesHeight).coerceAtLeast(0)
                left = margin + padsWidth + gap
                top = 0
            }
        }
        val room = (width - margin - left).coerceAtLeast(0)
        val pads = measurables.first { it.layoutId == FocusPart.Pads }.measure(Constraints.fixed(padsWidth, padsHeight))

        var overview: Placeable? = null
        var overviewTop = 0
        val overviewPart = measurables.firstOrNull { it.layoutId == FocusPart.Overview }
        if (overviewPart != null) {
            overview = overviewPart.measure(Constraints.fixed(room, form.overviewHeight.roundToPx()))
            overviewTop = top
            top += overview.height + gap
        }
        val sound = measurables.first { it.layoutId == FocusPart.Sound }.measure(Constraints.fixed(room, soundRow))
        val soundTop = top
        top += soundRow + gap
        // The steps take what is left above the foot: their lines at the height the form counted.
        val steps = measurables.first { it.layoutId == FocusPart.Steps }.measure(Constraints.fixed(room, (height - foot - top).coerceAtLeast(0)))
        val stepsTop = top

        layout(width, height) {
            pads.place(margin, 0)
            overview?.place(left, overviewTop)
            sound.place(left, soundTop)
            steps.place(left, stepsTop)
        }
    }
}

/** The parts the focus form's layout places. */
private enum class FocusPart { Pads, Overview, Sound, Steps }
