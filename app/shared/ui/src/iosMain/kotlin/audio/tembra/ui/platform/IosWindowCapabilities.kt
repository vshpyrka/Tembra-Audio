package audio.tembra.ui.platform

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * The iOS shell hosts one Compose view in one window and declares no second scene (feature 012, research R10: "Android
 * first; iPad later"), so the mixer's window is never offered here, and with it no request ever crosses from that
 * window to the main one (feature 013, spec FR-059).
 */
class IosWindowCapabilities : WindowCapabilities {
    override val multipleWindows: Boolean = false
    override val mixerWindowOpen: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val masterEffectsRequests: Flow<Unit> = emptyFlow()

    override fun openMixerWindow() = Unit

    override fun openMasterEffects() = Unit
}
