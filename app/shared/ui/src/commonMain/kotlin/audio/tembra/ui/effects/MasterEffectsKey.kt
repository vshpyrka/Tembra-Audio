package audio.tembra.ui.effects

import androidx.navigation3.runtime.NavKey

/**
 * The master effects screen's entry above the Timeline at every window width (feature 013, spec FR-004, FR-060;
 * research R1), opened by the "FX" button of the mixer's master strip and left by Back. It carries nothing: there is
 * one master.
 */
data object MasterEffectsKey : NavKey
