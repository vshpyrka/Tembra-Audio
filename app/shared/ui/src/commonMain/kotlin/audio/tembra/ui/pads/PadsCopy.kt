package audio.tembra.ui.pads

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSetting
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.KitRef

/**
 * The drum sequencer's user-facing strings (specs/014-drum-sequencer/contracts/pads-ui.md §3, §4, §7, §9;
 * contracts/document-and-session.md §3), kept as data so tests assert the exact text.
 */
object PadsCopy {
    /** The destination's name and tooltip (spec FR-001). */
    const val pads = "Pads"

    // Without a pattern (spec FR-006): one sentence and one action.
    const val noProject = "Open a project to make a beat."
    const val openProjects = "Open Projects"
    const val noDrumTrack = "This project has no drum track yet."
    const val addDrumTrack = "Add drum track"
    const val addPattern = "Add pattern"

    /** "Drums 2 has no pattern yet.": the empty state of the track that was asked for, or of the uppermost drum track. */
    fun noPattern(track: String): String = "$track has no pattern yet."

    // The eight sounds, in the kit's order.
    const val kick = "Kick"
    const val snare = "Snare"
    const val clap = "Clap"
    const val closedHat = "Closed Hat"
    const val openHat = "Open Hat"
    const val lowTom = "Low Tom"
    const val highTom = "High Tom"
    const val crash = "Crash"

    /** A sound's name, as its row, its pad and its messages say it. */
    fun sound(sound: DrumSound): String = when (sound) {
        DrumSound.Kick -> kick
        DrumSound.Snare -> snare
        DrumSound.Clap -> clap
        DrumSound.ClosedHat -> closedHat
        DrumSound.OpenHat -> openHat
        DrumSound.LowTom -> lowTom
        DrumSound.HighTom -> highTom
        DrumSound.Crash -> crash
    }

    // The four kits.
    const val kit = "Kit"
    const val kitStudio = "Studio"
    const val kitVintage = "Vintage"
    const val kitElectro = "Electro"
    const val kitLoFi = "Lo-Fi"

    /** A kit this version does not know, shown disabled above the four: "Unknown kit: tape". */
    fun unknownKit(wireName: String): String = "Unknown kit: $wireName"

    fun kitName(kit: DrumKit): String = when (kit) {
        DrumKit.Studio -> kitStudio
        DrumKit.Vintage -> kitVintage
        DrumKit.Electro -> kitElectro
        DrumKit.LoFi -> kitLoFi
    }

    /** A track's kit as the document names it: one of the four, or [unknownKit] (spec FR-063). */
    fun kitName(kit: KitRef): String = kit.kit?.let(::kitName) ?: unknownKit(kit.wireName)

    // The controls (spec FR-029, FR-030, FR-035).
    const val mode = "Mode"
    const val steps = "Steps"
    const val level = "Level"
    const val loop = "Loop"
    const val follow = "Follow"
    const val swingName = "Swing"

    /** The swing's readout: "Swing 33 %". */
    fun swing(percent: Int): String = "$swingName ${percent(percent)}"

    /** A value in percent as it is said: "33 %". */
    fun percent(value: Int): String = "$value %"

    /** The kit picker's name for assistive technology: "Kit, Studio". */
    fun kitPill(name: String): String = "$kit, $name"
    const val patternLength = "Pattern length"
    const val oneBar = "1 bar"
    const val twoBars = "2 bars"
    const val fourBars = "4 bars"

    /** The entry of "Pattern length" for [bars]: 1, 2 or 4. */
    fun bars(bars: Int): String = if (bars == 1) oneBar else "$bars bars"

    /** The length pill as assistive technology reads it: "Pattern length, 2 bars". */
    fun lengthPill(count: Int): String = "$patternLength, ${bars(count)}"
    const val overflow = "More"

    // Beats (spec FR-058, research R24): eight for 4/4 and one for each other signature. Each beat's name is its own
    // (`BeatPresets`), which owns the beats as the product's content.
    const val beats = "Beats"

    /**
     * Where the pattern lies: "On Timeline: bars 9–16", the project bars the clip starts in and ends in; a clip inside
     * one bar reads "On Timeline: bar 9".
     */
    fun placement(firstBar: Int, lastBar: Int): String = "On Timeline: ${barRange(firstBar, lastBar)}"
    const val shorterByOneBar = "Shorter by one bar"
    const val longerByOneBar = "Longer by one bar"

    const val clearPattern = "Clear pattern"
    const val patternCleared = "Pattern cleared"
    const val undo = "Undo"
    const val redo = "Redo"

    // A sound's menu (spec FR-059, FR-033) and its switches.
    const val soundMenu = "Sound options"
    const val fill = "Fill"
    const val everyStep = "Every step"
    const val everySecondStep = "Every 2nd step"
    const val everyFourthStep = "Every 4th step"
    const val clear = "Clear"
    const val levelEntry = "Level…"
    const val mute = "Mute"
    const val solo = "Solo"

    /** A sound's level control: "Snare level". */
    fun soundLevel(sound: String): String = "$sound level"

    // A step's menu (spec FR-039) and the three levels.
    const val soft = "Soft"
    const val normal = "Normal"
    const val accent = "Accent"
    const val remove = "Remove"

    // Patterns: the picker's rows and its two actions (a new clip's name, "Pattern 3", is made in :shared:core).
    /** A row of the picker: "Pattern 2 · bars 9–16". */
    fun pickerEntry(name: String, firstBar: Int, lastBar: Int): String = "$name · ${barRange(firstBar, lastBar)}"
    const val duplicate = "Duplicate"
    const val pattern = "Pattern"

    /** The toolbar's pill: the pattern's name, after its track's when the project has more than one drum track: "Drums 2 · Pattern 1" (spec FR-030). */
    fun patternLabel(pattern: String, track: String?): String = if (track == null) pattern else "$track · $pattern"

    /** The pill for a screen reader: "Pattern: Drums 2 · Pattern 1". */
    fun patternOnShow(label: String): String = "$pattern: $label"

    // What an undone or redone step changed when it is not on show (contracts/document-and-session.md §3).
    const val show = "Show"
    const val undidOnTimeline = "Undid a change on Timeline"
    const val redidOnTimeline = "Redid a change on Timeline"
    const val settingKit = "kit"
    const val settingSwing = "swing"

    /** A pattern whose name is not at hand: "Undid a change to a pattern". */
    const val aPattern = "a pattern"

    /** "Snare mute", "Snare solo": a sound's switches in a message. */
    fun soundMute(sound: String): String = "$sound mute"
    fun soundSolo(sound: String): String = "$sound solo"

    /** What a drum track's changed setting is called after "Undid:" and "Redid:": "kit", "swing", "Snare level". */
    fun setting(setting: DrumSetting): String = when (setting) {
        DrumSetting.Kit -> settingKit
        DrumSetting.Swing -> settingSwing
        is DrumSetting.SoundLevel -> soundLevel(sound(setting.sound))
        is DrumSetting.SoundMute -> soundMute(sound(setting.sound))
        is DrumSetting.SoundSolo -> soundSolo(sound(setting.sound))
    }

    /** "Undid a change to Pattern 2", shown with [show]. */
    fun undidPattern(name: String): String = "Undid a change to $name"
    fun redidPattern(name: String): String = "Redid a change to $name"

    /** "Undid: kit", "Undid: swing", "Undid: Snare level". */
    fun undidSetting(what: String): String = "Undid: $what"
    fun redidSetting(what: String): String = "Redid: $what"

    /** After the kits' one load: "1 drum sound could not be loaded", "3 drum sounds could not be loaded" (they are silent). */
    fun soundsFailed(count: Int): String = if (count == 1) "1 drum sound could not be loaded" else "$count drum sounds could not be loaded"

    // Semantics (contracts/pads-ui.md §9).
    const val on = "on"
    const val off = "off"
    const val selected = "selected"
    const val muted = "muted"
    const val soloed = "soloed"
    const val playsTheSound = "plays the sound"

    /** A step's state: "on, Accent", or [off]. */
    fun stepOn(level: String): String = "$on, $level"

    /**
     * A step's name in a one-bar pattern: "Kick, step 5 of 16". [step] counts from 1. The state follows it as the
     * switch's own state ([stepOn] or [off]), so a screen reader says "Kick, step 5 of 16, on, Accent".
     */
    fun stepName(sound: String, step: Int, steps: Int): String = "$sound, step $step of $steps"

    /** A step's name in a longer pattern: "Kick, bar 2, step 5 of 16". [bar] and [step] count from 1. */
    fun stepNameInBar(sound: String, bar: Int, step: Int, steps: Int): String = "$sound, bar $bar, step $step of $steps"

    /** A level's name: "Soft", "Normal", "Accent". */
    fun levelName(level: HitLevel): String = when (level) {
        HitLevel.Soft -> soft
        HitLevel.Normal -> normal
        HitLevel.Accent -> accent
    }

    /** A bar's chip: "Bar 2". */
    fun bar(bar: Int): String = "Bar $bar"

    /** The overview's one description: "Overview of bar 1". */
    fun overviewOfBar(bar: Int): String = "Overview of bar $bar"

    /** "bars 9–16", or "bar 9" for a clip inside one bar. */
    private fun barRange(firstBar: Int, lastBar: Int): String = if (firstBar == lastBar) "bar $firstBar" else "bars $firstBar–$lastBar"
}
