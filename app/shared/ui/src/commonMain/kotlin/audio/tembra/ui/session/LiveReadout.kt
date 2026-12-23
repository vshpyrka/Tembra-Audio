package audio.tembra.ui.session

import androidx.compose.runtime.Stable
import audio.tembra.core.automation.SettingScale

/**
 * A setting's value as it sounds and the scale that writes it (feature 015, spec FR-040): what a readout needs to
 * write the value under its control at every frame while the project plays, where the control itself draws its handle
 * from a [LiveValue] on its own travel. [value] is in the setting's unit, as [AutomationTelemetry.valueOf] gives it.
 *
 * `compose-performance`: stable, and compared by identity as its source is. Whoever passes one down remembers it for
 * the source and the setting; what the source says is read in the layout and the draw phase only.
 */
@Stable
class LiveReadout(val value: LiveValue, val scale: SettingScale)
