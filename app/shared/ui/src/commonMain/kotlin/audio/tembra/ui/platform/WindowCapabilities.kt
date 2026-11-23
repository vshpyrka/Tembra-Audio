package audio.tembra.ui.platform

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Whether the platform gives the app a second window and how the mixer gets one (feature 012, spec FR-021a, research
 * R10; the `AudioRouteMonitor` pattern). Android binds it to free-form window management (desktop windowing, a
 * Chromebook, a tablet in desktop mode) and a second activity of the app; iOS has no second host, so its binding is
 * never available. The Timeline's ViewModel reads it for the handle's "Open in a window" button and for the Mixer
 * button's meaning while the window is open (bring it to the front, not the sheet).
 *
 * The mixer's window has no navigation of its own, so its master strip's "FX" button crosses to the main window through
 * here (feature 013, spec FR-059): [openMasterEffects] brings that window to the front, and the shell, the one
 * collector of [masterEffectsRequests], shows the master effects screen in it.
 */
interface WindowCapabilities {
    /** True where the app may open a second window of its own. */
    val multipleWindows: Boolean

    /** True while the mixer window is open; the Mixer button and X bring it to the front then. */
    val mixerWindowOpen: StateFlow<Boolean>

    /**
     * One emission per [openMasterEffects] that reached the main window, for one collector, the shell. Each is handed
     * over once and waits for the collector while there is none; nothing where [multipleWindows] is false.
     */
    val masterEffectsRequests: Flow<Unit>

    /** Opens the mixer window, or brings it to the front while it is open; nothing where [multipleWindows] is false. */
    fun openMixerWindow()

    /**
     * From the mixer's own window: brings the main window to the front with a request to show the master effects
     * screen ([masterEffectsRequests]); nothing where [multipleWindows] is false.
     */
    fun openMasterEffects()
}
