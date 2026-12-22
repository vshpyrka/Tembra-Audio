package audio.tembra.ui.pads

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import audio.tembra.ui.designsystem.SegmentSpec
import audio.tembra.ui.designsystem.SegmentedStyle
import audio.tembra.ui.designsystem.TembraSegmentedControl

/**
 * The mode switch (feature 014, contracts/pads-ui.md §4; spec FR-039): the two segments "Steps" and "Level", which
 * say what a tap on a step does. The segments are tagged `pads.mode.steps` and `pads.mode.level`.
 */
@Composable
internal fun ModeSwitch(mode: PadsMode, onMode: (PadsMode) -> Unit, modifier: Modifier = Modifier) {
    TembraSegmentedControl(
        items = Segments,
        selectedId = idOf(mode),
        onSelect = { id -> onMode(PadsMode.entries.first { idOf(it) == id }) },
        style = SegmentedStyle.Small,
        modifier = modifier,
        testTag = PadsTestTags.MODE,
    )
}

private fun idOf(mode: PadsMode): String = when (mode) {
    PadsMode.Steps -> "steps"
    PadsMode.Level -> "level"
}

private val Segments = listOf(SegmentSpec(idOf(PadsMode.Steps), PadsCopy.steps), SegmentSpec(idOf(PadsMode.Level), PadsCopy.level))
