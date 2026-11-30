package audio.tembra.ui.effects

import androidx.compose.runtime.Immutable
import audio.tembra.core.effects.RackTarget
import audio.tembra.ui.transport.TransportUiState

/**
 * What the master effects screen renders (feature 013, data-model.md §4; spec FR-004, FR-005): the master's [rack],
 * titled "Master", and the Timeline's [transport] bar at its bottom. The defaults are what the screen shows before a
 * project is read: the master's empty rack.
 */
@Immutable
data class MasterEffectsUiState(
    val rack: RackUi = RackUi(target = RackTarget.Master, title = EffectsCopy.master, owner = EffectsCopy.master),
    val transport: TransportUiState = TransportUiState(),
    /** The project's one history (spec FR-015) for the screen's undo and redo chords; both false while a take runs. */
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)
