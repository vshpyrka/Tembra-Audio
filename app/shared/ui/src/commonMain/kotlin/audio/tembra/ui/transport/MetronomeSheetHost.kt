package audio.tembra.ui.transport

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import audio.tembra.ui.timeline.TimelineCopy
import audio.tembra.ui.timeline.components.MetronomeSettingsSheet
import kotlinx.coroutines.launch

/**
 * The metronome settings sheet on a screen whose transport bar opens it (spec FR-037, FR-038, FR-039): the same sheet,
 * with the click's switch, as on the Timeline, bound to the screen's [controller]. The screen owns whether it shows
 * ([open], set by the bar's metronome button and cleared by [onDismiss]); nothing shows while no project is open
 * ([ui] is null). Custom click sounds are imported from the Metronome, which the sheet says in [snackbarHostState] as
 * the Timeline does.
 */
@Composable
internal fun MetronomeSheetHost(
    open: Boolean,
    onDismiss: () -> Unit,
    ui: MetronomeSheetUi?,
    controller: MetronomeSheetController,
    snackbarHostState: SnackbarHostState,
) {
    if (!open || ui == null) return
    val scope = rememberCoroutineScope()
    MetronomeSettingsSheet(
        settings = ui.settings,
        tempo = ui.tempo,
        signature = ui.signature,
        onTimeSignature = controller::setTimeSignature,
        onClickSound = controller::selectClickSound,
        onImportCustomSound = { scope.launch { snackbarHostState.showSnackbar(TimelineCopy.customSoundFromMetronome) } },
        onSubdivision = controller::selectSubdivision,
        onCycleBeat = controller::cycleBeat,
        onStyle = controller::selectStyle,
        onDismiss = onDismiss,
        countIn = ui.countIn,
        countInEnabled = ui.canEditCountIn,
        onCountIn = controller::setCountIn,
        on = ui.on,
        onToggle = controller::toggle,
    )
}
