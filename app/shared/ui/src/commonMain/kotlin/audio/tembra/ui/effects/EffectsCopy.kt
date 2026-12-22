package audio.tembra.ui.effects

import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.SettingUnit
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.ProjectField
import audio.tembra.core.project.TrackField
import audio.tembra.core.project.findPatternClip
import audio.tembra.core.project.findTrack
import audio.tembra.core.project.hasDrums
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.pads.PadsCopy
import audio.tembra.ui.projects.ProjectsCopy
import audio.tembra.ui.timeline.TimelineCopy
import audio.tembra.ui.tracksettings.TrackSettingsCopy
import audio.tembra.ui.transport.TransportCopy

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

    /**
     * What an undone or redone step changed, in the words of its message (spec FR-015): an effect's setting with its
     * rack ("Drive, Track 1"; "Drive, Master"), an effect that was added, removed, moved or switched by its name with
     * its rack ("Reverb, Track 1"), a rack's switch as "All effects, Track 1", and a step of the Timeline named plainly
     * ("Clips", "Tracks", "Gain, Track 1", "Tempo"). The words say what the step concerned, not which way it went, so
     * they read the same after "Undone:" and after "Redone:". [project] gives the tracks their names.
     */
    fun step(change: ProjectChange, project: Project?): String = when (change) {
        // Feature 015: a curve by its setting and its row ("Volume automation, Track 1").
        is ProjectChange.AutomationChanged -> AutomationCopy.step(change, project)
        is ProjectChange.EffectAdded -> placed(name(change.type), change.target, project)
        is ProjectChange.EffectRemoved -> placed(name(change.type), change.target, project)
        is ProjectChange.EffectMoved -> placed(name(change.type), change.target, project)
        is ProjectChange.EffectSwitched -> placed(name(change.type), change.target, project)
        is ProjectChange.RackSwitched -> placed(allEffects, change.target, project)
        is ProjectChange.EffectSettingChanged -> placed(setting(change.type, change.setting), change.target, project)
        ProjectChange.ClipsChanged -> clips
        // Feature 014: a pattern by its clip's name, a drum track's setting with its track ("Kit, Drums").
        is ProjectChange.PatternChanged -> patternName(change, project)
        is ProjectChange.DrumSettingChanged -> placed(PadsCopy.setting(change.setting).replaceFirstChar { it.uppercase() }, RackTarget.Track(change.id), project)
        ProjectChange.TracksChanged -> tracks
        is ProjectChange.TrackChanged -> placed(trackField(change.field), RackTarget.Track(change.id), project)
        is ProjectChange.ProjectFieldChanged -> projectField(change.field)
    }

    /**
     * The whole message for an undone step that is not on show. A pattern's and a drum setting's are the sequencer's
     * sentences ("Undid a change to Pattern 2", "Undid: kit"; feature 014, contracts/document-and-session.md §3), so
     * such a step reads the same on whichever screen it is undone; every other step is [undone] of its [step].
     */
    fun undone(change: ProjectChange, project: Project?): String = when (change) {
        is ProjectChange.PatternChanged -> PadsCopy.undidPattern(patternName(change, project))
        is ProjectChange.DrumSettingChanged -> PadsCopy.undidSetting(PadsCopy.setting(change.setting))
        is ProjectChange.AutomationChanged, is ProjectChange.EffectAdded, is ProjectChange.EffectRemoved, is ProjectChange.EffectMoved,
        is ProjectChange.EffectSwitched, is ProjectChange.RackSwitched, is ProjectChange.EffectSettingChanged, ProjectChange.ClipsChanged,
        ProjectChange.TracksChanged, is ProjectChange.TrackChanged, is ProjectChange.ProjectFieldChanged -> undone(step(change, project))
    }

    /** [undone]'s counterpart for a step made again. */
    fun redone(change: ProjectChange, project: Project?): String = when (change) {
        is ProjectChange.PatternChanged -> PadsCopy.redidPattern(patternName(change, project))
        is ProjectChange.DrumSettingChanged -> PadsCopy.redidSetting(PadsCopy.setting(change.setting))
        is ProjectChange.AutomationChanged, is ProjectChange.EffectAdded, is ProjectChange.EffectRemoved, is ProjectChange.EffectMoved,
        is ProjectChange.EffectSwitched, is ProjectChange.RackSwitched, is ProjectChange.EffectSettingChanged, ProjectChange.ClipsChanged,
        ProjectChange.TracksChanged, is ProjectChange.TrackChanged, is ProjectChange.ProjectFieldChanged -> redone(step(change, project))
    }

    /** What the snackbar of [message] reads; [RackMessage.Removed] is shown with the [undo] action. */
    fun message(message: RackMessage, project: Project?): String = when (message) {
        is RackMessage.Removed -> removed(message.name)
        is RackMessage.Undone -> undone(message.change, project)
        is RackMessage.Redone -> redone(message.change, project)
        RackMessage.Overloaded -> overload(project?.hasDrums == true)
    }

    /** The name of the pattern clip a step changed; [PadsCopy.aPattern] when the project does not hold it. */
    private fun patternName(change: ProjectChange.PatternChanged, project: Project?): String = project?.findPatternClip(change.clipId)?.name ?: PadsCopy.aPattern

    /** "Drive, Track 1": [what] changed, and whose rack or which track it is. */
    private fun placed(what: String, target: RackTarget, project: Project?): String = "$what, ${name(target, project)}"

    /**
     * The word for the setting `ProjectChange.EffectSettingChanged` names by its wire key (`EffectType.parameters`): the
     * knob's name where the setting has a knob, the chip's or the band row's otherwise. A delay's two times are both
     * "Time". A key this version does not know reads as the effect itself.
     */
    private fun setting(type: EffectType, key: String): String = when (key) {
        "character" -> character
        "drive" -> drive
        "tone" -> tone
        "mix" -> mix
        "output" -> output
        "on" -> band
        "type" -> bandType
        "frequency" -> frequency
        "gain" -> gain
        "width" -> width
        "slope" -> slope
        "bands" -> bands
        "threshold" -> threshold
        "ratio" -> ratio
        "attack" -> attack
        "release" -> release
        "knee" -> knee
        "makeup" -> makeUp
        "decay" -> decay
        "preDelay" -> preDelay
        "damping" -> damping
        "sync" -> sync
        "timeMs", "note" -> time
        "feedback" -> feedback
        "pingPong" -> pingPong
        else -> name(type)
    }

    /** A track's own field as its form labels it. */
    private fun trackField(field: TrackField): String = when (field) {
        TrackField.Name -> TrackSettingsCopy.name
        TrackField.Label -> TrackSettingsCopy.label
        TrackField.Color -> colour
        TrackField.Gain -> TrackSettingsCopy.gain
        TrackField.Muted -> TrackSettingsCopy.mute
        TrackField.Soloed -> TrackSettingsCopy.solo
        TrackField.Pan -> TrackSettingsCopy.pan
    }

    /** One of the project's own fields as the screen that edits it labels it. */
    private fun projectField(field: ProjectField): String = when (field) {
        ProjectField.Tempo -> TimelineCopy.tempo
        ProjectField.TimeSignature -> timeSignature
        ProjectField.MasterVolume -> TransportCopy.masterVolume
        ProjectField.Name -> projectName
        ProjectField.Description -> ProjectsCopy.description
        ProjectField.Key -> ProjectsCopy.key
        ProjectField.CountIn -> TimelineCopy.countIn
        ProjectField.Metronome -> metronome
    }

    // Words only the message of an undone or redone step uses: the settings without a knob, and the Timeline's steps.
    private const val character = "Character"
    private const val band = "Band"
    private const val bandType = "Band type"
    private const val slope = "Slope"
    private const val bands = "Bands"
    private const val clips = "Clips"
    private const val tracks = "Tracks"
    private const val colour = "Colour"
    private const val timeSignature = "Time signature"
    private const val projectName = "Project name"
    private const val metronome = "Metronome"

    /** The card of an effect whose type this version does not know (spec FR-038). */
    const val unavailableEffect = "Unavailable effect"

    private const val overloadOfEffects = "This device can't keep up with all the effects. Turn some off to stop the crackling."
    private const val overloadOfDrumsAndEffects = "This device can't keep up with all the drums and effects. Mute a track or turn some effects off to stop the crackling."

    /**
     * The notice, once per opened project, when the device cannot finish the sound in time (spec FR-056). A project
     * with a drum track ([hasDrums]) is told of its drums too, which alone can be the load (feature 014,
     * contracts/document-and-session.md §4.4).
     */
    fun overload(hasDrums: Boolean): String = if (hasDrums) overloadOfDrumsAndEffects else overloadOfEffects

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

    // What a card's controls and its plot say and write besides their values (spec FR-035, FR-066).

    /** A control as a screen reader names it: whose rack, the effect, then the band and the setting where there are any: "Track 1, Parametric EQ, band 3", "Master, Reverb, Decay". An effect without a named owner starts with itself. */
    fun control(owner: String, effect: String, vararg parts: String?): String =
        (listOf(owner.ifBlank { null }, effect) + parts).filterNotNull().joinToString(", ")

    /** An equaliser's band as its node, its switch and its knobs name it, from 1: "band 3". */
    fun bandName(number: Int): String = "band $number"

    /** The two actions that reach a handle's second setting: "Raise gain", "Lower gain". */
    fun raise(setting: String): String = "Raise ${setting.lowercase()}"
    fun lower(setting: String): String = "Lower ${setting.lowercase()}"

    /** The button of a card's menu, which is also its tooltip: "Reverb menu". */
    fun menuOf(effect: String): String = "$effect menu"

    /** A compressor's meter as a screen reader names it, and its value in words: "−4.5 dB", "0 dB" (spec FR-030). */
    const val gainReduction = "Gain reduction"
    fun reduction(decibels: Float): String = "${SettingUnit.Width.format(decibels)} dB"

    /** The two sides of a delay's ping-pong, above and below the middle line of its plot (spec FR-035). */
    const val left = "L"
    const val right = "R"

    /** The track menu's entry: "Effects" for an empty rack, "Effects · 3" for a rack of three (spec FR-057). */
    fun trackMenuEffects(count: Int): String = if (count > 0) "$effects · $count" else effects

    /** The accessible name of the master strip's "FX" button (spec FR-059). */
    const val masterEffects = "Master effects"

    /** The shortcut sheet's line for the key "E" (spec FR-057, FR-065). */
    const val openEffects = "Open effects"
}
