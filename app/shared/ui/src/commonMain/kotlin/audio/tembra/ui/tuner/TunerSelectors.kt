package audio.tembra.ui.tuner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import audio.tembra.core.tuner.Instrument
import audio.tembra.core.tuner.TunerMode
import audio.tembra.ui.theme.TembraTheme

/**
 * The selector bar above both modes (spec FR-002, FR-023): instrument and mode, and for the forms that keep it the
 * audio-state pill. The string count is not here: it only matters to By Ear, so it sits beside the tuning preset in
 * that card (clarified 2026-09-28). [TunerLayout.Wide] puts instrument at the start and mode at the end of one row;
 * the stacked and pocket forms put the same two on one row that wraps only at large fonts; none of the three shows the
 * pill; wide and stacked have it in the Auto Listen card's top strip as on the phone, while the pocket form leaves it
 * out entirely (its meter's own status says the same). The tabletop form uses [TunerTabletopSettings]
 * instead and takes a one-row branch with the pill should it ever be passed; the phone form has one row of the
 * instrument icons and the button to the other mode ([ModeSwitchButton]). Phone landscape does not use this bar:
 * [TunerSettingsColumn] holds the same controls in a column, pill included. It takes only the fields it renders, so
 * the 10 Hz reading never recomposes it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TunerSelectors(
    instrument: Instrument,
    mode: TunerMode,
    pill: AudioStatePill?,
    callbacks: TunerCallbacks,
    layout: TunerLayout,
    modifier: Modifier = Modifier,
) {
    val spacing = TembraTheme.spacing
    when (layout) {
        TunerLayout.Tabletop -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InstrumentControl(instrument = instrument, onInstrument = callbacks.onInstrument)
            if (pill != null) AudioStatePillView(pill)
            Spacer(modifier = Modifier.weight(1f))
            ModeControl(mode = mode, onMode = callbacks.onMode)
        }
        // Instrument at the start and mode at the end of one row: the pill, which only reports, is in the Auto Listen
        // card's top strip (as on the phone) in the wide form, and left out of the pocket form, whose meter says the same.
        TunerLayout.Wide -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InstrumentControl(instrument = instrument, onInstrument = callbacks.onInstrument)
            Spacer(modifier = Modifier.weight(1f))
            ModeControl(mode = mode, onMode = callbacks.onMode)
        }
        // Instrument and mode share one row (wrapping only at large fonts), as the stacked form's pill is in the card
        // and the pocket form's screen is too short for a second row.
        TunerLayout.Stacked, TunerLayout.Pocket -> FlowRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            InstrumentControl(instrument = instrument, onInstrument = callbacks.onInstrument)
            ModeControl(mode = mode, onMode = callbacks.onMode)
        }
        // The phone: the instrument icons and the one button that switches to the other mode, on one row (wrapping only at
        // large fonts); the icons stay put whatever the button's width, and the pill is in the Auto Listen card.
        TunerLayout.Phone -> FlowRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            InstrumentControl(instrument = instrument, onInstrument = callbacks.onInstrument)
            ModeSwitchButton(to = if (mode == TunerMode.AutoListen) TunerMode.ByEar else TunerMode.AutoListen, onMode = callbacks.onMode)
        }
        TunerLayout.Landscape -> Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            // The first row wraps onto a further line when large fonts make its controls wider than the window.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                InstrumentControl(instrument = instrument, onInstrument = callbacks.onInstrument)
                if (pill != null) AudioStatePillView(pill)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ModeControl(mode = mode, onMode = callbacks.onMode)
            }
        }
    }
}
