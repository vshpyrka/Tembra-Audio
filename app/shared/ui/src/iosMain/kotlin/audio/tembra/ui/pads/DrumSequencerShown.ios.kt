package audio.tembra.ui.pads

import audio.tembra.engine.perf.PerfBuild
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform

/**
 * Whether this iOS build shows the drum sequencer ([drumSequencerShown]): Xcode's Debug configuration links a debug
 * framework and Perf a measurement one, so Release alone hides it. Read by the app's root and by the iPad's menu bar.
 */
@OptIn(ExperimentalNativeApi::class)
internal val IosDrumSequencerShown: Boolean = drumSequencerShown(debugBuild = Platform.isDebugBinary, measurementBuild = PerfBuild.PERF_ENABLED)
