package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import audio.tembra.engine.perf.PerfSection
import audio.tembra.ui.designsystem.verticalScrollWithScrollbar
import audio.tembra.ui.perf.traceFirstDraw
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.shortcuts.PadsShortcuts
import kotlin.math.roundToInt

/**
 * The grid form (feature 014, contracts/pads-ui.md §5; spec FR-033): the whole bar of all eight sounds at once. A
 * header row numbers the beats; under it lie eight rows in the kit's order, each a sound's pad, the place for its
 * controls ([soundControls]) and its steps in one line. The sizes are [form]'s; where eight rows do not fit under the
 * header they scroll under it, and a touch that moves up or down first scrolls them and changes no step.
 *
 * The steps of all eight rows are one [StepField], one draw node and one pointer input, and the pads' column is laid
 * out beside it by the field's own arithmetic, so a pad lies beside its steps to the pixel. The field's first draw is
 * the second slice of `pads.open`. Like the focus form it shows what [state] says and keeps nothing of its own but
 * how far the rows have scrolled. Another bar on show turns the field's page ([BarPage]) and nothing else; the field
 * counts its pointers in [presses] for Follow, and answers the keyboard through [keys] (spec FR-066).
 */
@Composable
internal fun GridForm(
    state: PadsUiState.Sequencer,
    form: PadsForm.Grid,
    callbacks: PadsCallbacks,
    telemetry: TransportTelemetry,
    modifier: Modifier = Modifier,
    presses: StepFieldPresses? = null,
    keys: PadsShortcuts? = null,
    soundControls: @Composable (SoundUi) -> Unit = {},
) {
    val scroll = rememberScrollState()
    Column(modifier = modifier.testTag(PadsTestTags.FORM_GRID).padding(horizontal = PadsLayout.Margin).padding(bottom = PadsLayout.Foot)) {
        GridHeaderRow(grid = state.grid, columnWidth = form.columnWidth, modifier = Modifier.height(PadsLayout.HeaderHeight))
        Layout(
            content = {
                for (sound in state.sounds) {
                    key(sound.sound) {
                        SoundRow(sound, selected = sound.sound == state.selectedSound, state.timing, state.playing, telemetry, callbacks.onSoundPress) {
                            soundControls(sound)
                        }
                    }
                }
                // The first draw is traced on the page's root, which stays while the bars come and go, so a bar
                // turned never counts as a second `pads.open`.
                BarPage(BarOnShow(state.barOnShow, state.steps), Modifier.traceFirstDraw(PerfSection.PADS_OPEN)) { page ->
                    StepField(
                        steps = page.steps,
                        rows = state.sounds,
                        grid = state.grid,
                        columns = state.grid.stepsPerBar,
                        bar = page.bar,
                        bars = state.bars,
                        timing = state.timing,
                        playing = state.playing,
                        telemetry = telemetry,
                        callbacks = callbacks,
                        editable = state.editable,
                        numbered = false,
                        // A touch that goes up or down first is the rows' scroll, never a paint across the sounds.
                        paintAnyDirection = false,
                        beatsApart = true,
                        mode = state.mode,
                        presses = presses,
                        cursor = state.cursor,
                        selected = state.selectedSound,
                        keys = keys,
                    )
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth().testTag(PadsTestTags.GRID_ROWS).verticalScrollWithScrollbar(scroll),
        ) { measurables, constraints ->
            val count = measurables.size - 1
            val column = form.columnWidth.roundToPx()
            val gap = PadsLayout.GridRowGap.toPx()
            val natural = (form.stepHeight.toPx() * count + gap * (count - 1)).roundToInt()
            // Rows the form says fit stay within the column's height: the form counts in dp and the column's other
            // parts round to pixels, which could leave the rows a pixel to scroll in a window with room for them.
            val height = if (!form.rowsScroll && constraints.minHeight > 0) natural.coerceAtMost(constraints.minHeight) else natural
            // The column takes its width and the steps the rest: the bar at the width the form counted.
            val field = measurables.last().measure(Constraints.fixed((constraints.maxWidth - column).coerceAtLeast(0), height))
            // A row is as high as the field makes a step, and lies where the field puts that row's steps.
            val rowHeight = (height - gap * (count - 1)) / count
            val rows = List(count) { measurables[it].measure(Constraints.fixed(column, rowHeight.roundToInt())) }
            // At least the height the column gives: a smaller size would be centred in it, the rows far from the header.
            layout(constraints.maxWidth, height.coerceAtLeast(constraints.minHeight)) {
                rows.forEachIndexed { index, placeable -> placeable.place(0, (index * (rowHeight + gap)).roundToInt()) }
                field.place(column, 0)
            }
        }
    }
}
