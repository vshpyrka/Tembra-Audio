package audio.tembra.ui.effects

import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Project
import audio.tembra.core.project.findTrack

/**
 * The effects' user-facing strings (feature 013, contracts/effects-ui.md "Copy"), kept as data so tests assert the exact
 * text. The values' readouts ("3.2 kHz", "+4.2dB", "4:1") are the core settings' (spec FR-019) and the presets' names
 * the core preset table's (spec FR-061); of the presets only the caption's "Default" and "Custom" are here.
 */
object EffectsCopy {
    /** The section's title, and the track menu's entry while the rack is empty (spec FR-003, FR-057). */
    const val effects = "Effects"

    /** The rack's switch, as a screen reader names it (spec FR-013, FR-066). */
    const val allEffects = "All effects"
    const val addEffect = "Add effect"

    /** "Add effect" at eight effects: the reason is the button's text (spec FR-011). */
    const val rackFull = "A rack holds eight effects"

    /** The one sentence of an empty rack, on a track and on the master (spec FR-008). */
    const val emptyTrackRack = "No effects yet. Add one to shape this track."
    const val emptyMasterRack = "No effects yet. Add one to shape the whole mix."

    /** The master effects screen's title, and the master's name where a control is announced (spec FR-004, FR-066). */
    const val master = "Master"

    // The card's menu (spec FR-012) and the preset caption under an effect's name (spec FR-062).
    const val presets = "Presets"
    const val presetDefault = "Default"
    const val presetCustom = "Custom"
    const val moveUp = "Move up"
    const val moveDown = "Move down"
    const val resetToDefault = "Reset to default"
    const val remove = "Remove"

    /** The message after Remove, shown with the [undo] action: "Distortion removed" (spec FR-012). */
    fun removed(effect: String): String = "$effect removed"

    // The section header's history buttons where the Timeline's toolbar is not on show (spec FR-003, FR-015).
    const val undo = "Undo"
    const val redo = "Redo"

    /** The message for a step that is not on show: "Undone: Drive, Track 1" (spec FR-015). */
    fun undone(step: String): String = "Undone: $step"
    fun redone(step: String): String = "Redone: $step"

    /** The card of an effect whose type this version does not know (spec FR-038). */
    const val unavailableEffect = "Unavailable effect"

    /** The notice, once per opened project, when the device cannot finish the sound in time (spec FR-056). */
    const val overload = "This device can't keep up with all the effects. Turn some off to stop the crackling."

    // The five effects and the picker's one line for each (spec FR-011).
    const val distortion = "Distortion"
    const val distortionLine = "Adds grit and warmth"
    const val parametricEq = "Parametric EQ"
    const val parametricEqLine = "Boosts or cuts chosen pitches"
    const val compressor = "Compressor"
    const val compressorLine = "Evens out loud and quiet"
    const val reverb = "Reverb"
    const val reverbLine = "Puts the sound in a room"
    const val delay = "Delay"
    const val delayLine = "Repeats the sound as echoes"

    /** An effect's name on its card and in every message; [unavailableEffect] for a type this version does not know (spec FR-038). */
    fun name(type: EffectType?): String = when (type) {
        EffectType.Distortion -> distortion
        EffectType.ParametricEq -> parametricEq
        EffectType.Compressor -> compressor
        EffectType.Reverb -> reverb
        EffectType.Delay -> delay
        null -> unavailableEffect
    }

    /**
     * Whose rack [target] is, in words (spec FR-015, FR-066): the track's name in [project], or [master]. A track the
     * project does not hold, or no project, reads as plain "Track".
     */
    fun name(target: RackTarget, project: Project?): String = when (target) {
        is RackTarget.Track -> project?.findTrack(target.id)?.name ?: track
        RackTarget.Master -> master
    }

    private const val track = "Track"

    // The settings' names under their knobs, in the DSP contract's order per effect (spec FR-021, FR-024, FR-028,
    // FR-031, FR-034); Mix and Damping are shared.
    const val drive = "Drive"
    const val tone = "Tone"
    const val mix = "Mix"
    const val output = "Output"
    const val frequency = "Frequency"
    const val gain = "Gain"
    const val width = "Width"
    const val threshold = "Threshold"
    const val ratio = "Ratio"
    const val attack = "Attack"
    const val release = "Release"
    const val knee = "Knee"
    const val makeUp = "Make-up"
    const val decay = "Decay"
    const val preDelay = "Pre-delay"
    const val damping = "Damping"
    const val time = "Time"
    const val feedback = "Feedback"

    // The choices on chips: the distortion's character (spec FR-021), a band's type and a cut's slope (spec FR-024), the
    // delay's two modes (spec FR-034).
    const val tube = "Tube"
    const val tape = "Tape"
    const val clip = "Clip"
    const val lowCut = "Low cut"
    const val lowShelf = "Low shelf"
    const val bell = "Bell"
    const val notch = "Notch"
    const val highShelf = "High shelf"
    const val highCut = "High cut"
    const val slope12 = "12 dB/oct"
    const val slope24 = "24 dB/oct"
    const val sync = "Sync"
    const val pingPong = "Ping-pong"

    // The ten note values of a delay in time with the project (spec FR-034), in the DSP contract's order.
    const val noteHalf = "1/2"
    const val noteQuarter = "1/4"
    const val noteEighth = "1/8"
    const val noteSixteenth = "1/16"
    const val noteDottedQuarter = "Dotted 1/4"
    const val noteDottedEighth = "Dotted 1/8"
    const val noteDottedSixteenth = "Dotted 1/16"
    const val noteTripletQuarter = "Triplet 1/4"
    const val noteTripletEighth = "Triplet 1/8"
    const val noteTripletSixteenth = "Triplet 1/16"

    /** The track menu's entry: "Effects" for an empty rack, "Effects · 3" for a rack of three (spec FR-057). */
    fun trackMenuEffects(count: Int): String = if (count > 0) "$effects · $count" else effects

    /** The accessible name of the master strip's "FX" button (spec FR-059). */
    const val masterEffects = "Master effects"

    /** The shortcut sheet's line for the key "E" (spec FR-057, FR-065). */
    const val openEffects = "Open effects"
}
