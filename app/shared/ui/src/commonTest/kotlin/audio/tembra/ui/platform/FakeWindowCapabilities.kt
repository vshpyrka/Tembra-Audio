package audio.tembra.ui.platform

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Scripted window capabilities for the mixer's second window (feature 012, spec FR-021a): counts the open requests.
 * [openMasterEffects] counts too and, as the Android binding does once the main window has the request, hands it to
 * the collector of [masterEffectsRequests] (feature 013, spec FR-059).
 */
class FakeWindowCapabilities(override val multipleWindows: Boolean = false) : WindowCapabilities {
    override val mixerWindowOpen = MutableStateFlow(false)
    private val requests = Channel<Unit>(Channel.BUFFERED)
    override val masterEffectsRequests: Flow<Unit> = requests.receiveAsFlow()
    var opens = 0
        private set
    var masterEffectsOpens = 0
        private set

    override fun openMixerWindow() {
        opens++
    }

    override fun openMasterEffects() {
        masterEffectsOpens++
        requests.trySend(Unit)
    }
}
