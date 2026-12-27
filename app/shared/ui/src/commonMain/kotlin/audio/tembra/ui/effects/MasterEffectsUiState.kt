package audio.tembra.ui.effects

import androidx.compose.runtime.Immutable
import audio.tembra.core.effects.RackTarget
import audio.tembra.ui.transport.TransportUiState

/**
 * What the master effects screen renders (feature 013, data-model.md §4; spec FR-004, FR-005): the master's [rack],
 * titled "Master", and the Timeline's [transport] bar at its bottom. The defaults are what the screen shows before a
 * project is read: the master's empty rack. Since feature 015 the knobs of the rack's cards and the bar's master volume
 * carry their automation (`EffectUi.automation`, `TransportUiState.master`), and the state says the two things the
 * screen itself needs of it.
 */
@Immutable
data class MasterEffectsUiState(
    val rack: RackUi = RackUi(target = RackTarget.Master, title = EffectsCopy.master, owner = EffectsCopy.master),
    val transport: TransportUiState = TransportUiState(),
    /** The project's one history (spec FR-015) for the screen's undo and redo chords; both false while a take runs. */
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /** A count-in or a take runs: no setting is armed (feature 015, spec FR-038). */
    val automationLocked: Boolean = false,
    /**
     * A request to show a setting's curve waits in the application's store (feature 015, spec FR-010): left by "Show
     * automation" on a knob of the master's rack or on the bar's master volume, or by a notice's "Show". The screen
     * steps back, and the Timeline, in front again, acts on it.
     */
    val showRequested: Boolean = false,
)
