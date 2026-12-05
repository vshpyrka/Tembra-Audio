package audio.tembra.ui.tuner

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import audio.tembra.core.tuner.GuitarStringCount
import audio.tembra.core.tuner.Instrument
import audio.tembra.core.tuner.TunerMode
import audio.tembra.ui.designsystem.SegmentAccent
import audio.tembra.ui.designsystem.SegmentSpec
import audio.tembra.ui.designsystem.SegmentWidths
import audio.tembra.ui.designsystem.SegmentedStyle
import audio.tembra.ui.designsystem.TembraSegmentedControl
import audio.tembra.ui.designsystem.TembraStatusPill
import audio.tembra.ui.designsystem.TembraTabs
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme

// The three selectors' segments depend only on the enums, so they are built once rather than on every recomposition.
private val instrumentItems = Instrument.entries.map { SegmentSpec(it.id, it.label) }
private val stringItems = GuitarStringCount.entries.map { SegmentSpec(it.count.toString(), it.label) }
// Phone: the numbers alone, announced as before.
private val stringNumberItems = GuitarStringCount.entries.map { SegmentSpec(it.count.toString(), it.label, text = it.count.toString()) }
private val modeItems = TunerMode.entries.map { SegmentSpec(it.id, it.label, if (it == TunerMode.AutoListen) TembraIcon.Mic else TembraIcon.Hearing) }

/** The instrument selector (spec FR-002): the large style, `tuner.instrument`. */
@Composable
internal fun InstrumentControl(
    instrument: Instrument,
    onInstrument: (Instrument) -> Unit,
    modifier: Modifier = Modifier,
    widths: SegmentWidths = SegmentWidths.Content,
) {
    TembraSegmentedControl(
        items = instrumentItems,
        selectedId = instrument.id,
        onSelect = { id -> Instrument.entries.firstOrNull { it.id == id }?.let(onInstrument) },
        style = SegmentedStyle.Large,
        modifier = modifier,
        widths = widths,
        testTag = "tuner.instrument",
    )
}

/** The instrument as tabs (the phone form): the same ids, `tuner.instrument.<id>`. */
@Composable
internal fun InstrumentTabs(instrument: Instrument, onInstrument: (Instrument) -> Unit, modifier: Modifier = Modifier) {
    TembraTabs(
        items = instrumentItems,
        selectedId = instrument.id,
        onSelect = { id -> Instrument.entries.firstOrNull { it.id == id }?.let(onInstrument) },
        modifier = modifier,
        testTag = "tuner.instrument",
    )
}

/** The string-count selector (spec FR-003): small, subtle accent, `tuner.strings`; callers show it for guitars only; [numbersOnly] draws "6" and "7" (the phone form), still announced as the labels. */
@Composable
internal fun StringCountControl(
    guitarStrings: GuitarStringCount,
    onGuitarStrings: (GuitarStringCount) -> Unit,
    modifier: Modifier = Modifier,
    widths: SegmentWidths = SegmentWidths.Content,
    numbersOnly: Boolean = false,
) {
    TembraSegmentedControl(
        items = if (numbersOnly) stringNumberItems else stringItems,
        selectedId = guitarStrings.count.toString(),
        onSelect = { id -> GuitarStringCount.entries.firstOrNull { it.count.toString() == id }?.let(onGuitarStrings) },
        style = SegmentedStyle.Small,
        modifier = modifier,
        accent = SegmentAccent.Subtle,
        widths = widths,
        testTag = "tuner.strings",
    )
}

/** The mode selector (spec FR-001): small, primary accent, `tuner.mode`. */
@Composable
internal fun ModeControl(
    mode: TunerMode,
    onMode: (TunerMode) -> Unit,
    modifier: Modifier = Modifier,
    widths: SegmentWidths = SegmentWidths.Content,
) {
    TembraSegmentedControl(
        items = modeItems,
        selectedId = mode.id,
        onSelect = { id -> TunerMode.entries.firstOrNull { it.id == id }?.let(onMode) },
        style = SegmentedStyle.Small,
        modifier = modifier,
        widths = widths,
        testTag = "tuner.mode",
    )
}

/**
 * The top strip of the Auto Listen card in the phone, stacked and wide forms (`TunerLayout.pillInCard`): the [pill] at its right end; the strip keeps its
 * height without one, so nothing under it moves when a pill appears.
 */
@Composable
internal fun PillStrip(pill: AudioStatePill?) {
    val spacing = TembraTheme.spacing
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = spacing.sm, end = spacing.md).heightIn(min = spacing.pillHeight),
        contentAlignment = Alignment.CenterEnd,
    ) {
        if (pill != null) AudioStatePillView(pill)
    }
}

/** The audio-state pill in its three states: colour, glyph and pulse per contracts/tuner-screen.md; `tuner.pill`. */
@Composable
internal fun AudioStatePillView(pill: AudioStatePill, modifier: Modifier = Modifier) {
    val colors = TembraTheme.colors
    when (pill) {
        AudioStatePill.MicActive -> TembraStatusPill(text = pill.label, color = colors.primary, modifier = modifier, icon = TembraIcon.Mic, pulsing = true, testTag = "tuner.pill")
        AudioStatePill.ToneOut -> TembraStatusPill(text = pill.label, color = colors.secondary, modifier = modifier, icon = TembraIcon.VolumeUp, testTag = "tuner.pill")
        AudioStatePill.TestSignal -> TembraStatusPill(text = pill.label, color = colors.tertiary, modifier = modifier, icon = TembraIcon.Timeline, testTag = "tuner.pill")
    }
}
