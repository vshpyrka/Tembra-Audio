package audio.tembra.ui.pads

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Whether the drum sequencer of feature 014 shows (the owner's decision of 2026-12-25: hidden from release builds while
 * it is tested by hand). Hidden, the navigation has no Pads, "+ Track" adds an audio track at once, and no button, menu
 * entry, key or assistive action leads into the sequencer; a drum track or pattern clip already in a project still
 * plays, moves and is deleted on the Timeline. The default is the feature as built, for tests and previews; the apps
 * provide [drumSequencerShown] at their composition roots.
 */
val LocalDrumSequencerShown = staticCompositionLocalOf { true }

/**
 * Whether a release build shows the drum sequencer. False until the owner's manual testing is done; set it to true to
 * bring the sequencer back to every build (and to the Play testing track).
 */
internal val DrumSequencerInRelease: Boolean = false

/**
 * Whether this build shows the drum sequencer: debug builds, whose UI tests drive it, and measurement builds, whose
 * journeys and baseline profile go through Pads, always do; a release build does when [DrumSequencerInRelease] says so.
 */
fun drumSequencerShown(debugBuild: Boolean, measurementBuild: Boolean): Boolean =
    debugBuild || measurementBuild || DrumSequencerInRelease
