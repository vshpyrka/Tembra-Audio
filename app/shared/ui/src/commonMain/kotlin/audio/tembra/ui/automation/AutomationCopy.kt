package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.effect
import audio.tembra.core.project.rack
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.session.AutomationNotice

/**
 * Automation's user-facing strings (feature 015, contracts/automation-ui.md §12, §5 and §7), kept as data so tests
 * assert the exact text. A value's readout and the words a screen reader is given for it are the setting's scale's
 * (`SettingScale.format`, `words`); an effect's name and its rack's are the effects' copy's.
 */
object AutomationCopy {
    // --- The menus' entries (§9, §12) --------------------------------------------------------------------------------

    /** The track menu's entry, the lane's switch as it is named, and the shortcut sheet's group. */
    const val automation = "Automation"
    const val hideAutomation = "Hide automation"
    const val masterAutomation = "Master automation"
    const val hideMasterAutomation = "Hide master automation"

    /** The track menu's entry (spec FR-005): "Automation", "Automation · 3" with the track's curves counted, "Hide automation" while its lane is open. */
    fun trackMenuEntry(open: Boolean, curves: Int): String = if (open) hideAutomation else counted(automation, curves)

    /** The toolbar overflow's entry for the master's lane (spec FR-006), worded as the track menu's. */
    fun overflowEntry(open: Boolean, curves: Int): String = if (open) hideMasterAutomation else counted(masterAutomation, curves)

    private fun counted(entry: String, curves: Int): String = if (curves > 0) "$entry · $curves" else entry

    // A control's menu (spec FR-039 to FR-044), the lane's menu, a point's menu on a secondary click.
    const val showAutomation = "Show automation"
    const val recordMoves = "Record moves"
    const val turnOff = "Turn automation off"
    const val turnOn = "Turn automation on"
    const val clearAutomation = "Clear automation"
    const val selectAll = "Select all"
    const val addPointHere = "Add point here"
    const val delete = "Delete"

    /** The menu's entry for a curve's switch: what choosing it does. */
    fun switchEntry(on: Boolean): String = if (on) turnOff else turnOn

    // --- The lane's header, the empty lane, the list (§5, §6) --------------------------------------------------------

    /** The header's menu button. */
    const val more = "More"

    /** The header's Close, as a tooltip and to a screen reader: the lane of a track, or of the Master row. */
    fun close(master: Boolean): String = if (master) hideMasterAutomation else hideAutomation

    /** The one line of a lane whose setting has no curve yet (spec FR-018). */
    const val emptyLane = "Tap the line to add a point"

    /** A selected point's readout (spec FR-023): its value in the setting's unit, then its place as bar and beat: "−6.0 dB · 9.1". */
    fun pointReadout(readout: PointReadout): String = "${readout.value}$readoutSeparator${readout.place}"

    /** What stands between a readout's value and its place. */
    private const val readoutSeparator = " · "

    /** The list's first group: the settings that have a curve (spec FR-012). */
    const val automated = "Automated"

    /** "No effects on this track"; the master's list says "No effects on the master". */
    fun noEffects(master: Boolean): String = if (master) "No effects on the master" else "No effects on this track"

    // Why a setting's curve changes nothing just now (spec FR-050).
    const val unusedCut = "Not in use: this band is a cut"
    const val unusedSync = "Not in use: the delay follows the tempo"

    /**
     * The reason of FR-050 for [target] in [project]: [unusedCut] for a band's gain while the band is a cut,
     * [unusedSync] for a delay's free time while "Sync" is on; null for a setting that is in use, and for one that
     * names nothing. It reads what the engine and the lane's grey curve go by, `EffectSetting.usedBy`, so a setting
     * has a reason exactly when it plays nothing.
     */
    fun unusedReason(target: AutomationTarget, project: Project?): String? = when (target) {
        is AutomationTarget.TrackVolume, is AutomationTarget.TrackPan, AutomationTarget.MasterVolume -> null
        is AutomationTarget.EffectKnob -> effect(target, project)?.let { unusedReason(target.key, it) }
    }

    /** Why [effect] is not using its knob [key] at the moment; null while it is, and for a key its type has no knob for. */
    private fun unusedReason(key: SettingKey, effect: Effect): String? {
        val type = effect.type ?: return null
        val setting = key.settingOf(type) ?: return null
        if (setting.usedBy(effect.settings)) return null
        return when (type) {
            EffectType.ParametricEq -> unusedCut
            EffectType.Delay -> unusedSync
            // Every knob of these is in use at all times.
            EffectType.Distortion, EffectType.Compressor, EffectType.Reverb -> null
        }
    }

    // --- The settings' names (§6, §12) -------------------------------------------------------------------------------

    const val volume = "Volume"
    const val pan = "Pan"
    const val masterVolume = "Master volume"

    /**
     * A setting as its lane's header and the list name it: "Volume", "Pan", "Master volume", an effect's knob by its
     * word ("Tone"), an equaliser's with its band counted from 1 ("Band 3 · Frequency"). A knob whose effect [project]
     * no longer holds reads by the word any effect has for it, so that a message about it still says something.
     */
    fun title(target: AutomationTarget, project: Project?): String = when (target) {
        is AutomationTarget.TrackVolume -> volume
        is AutomationTarget.TrackPan -> pan
        AutomationTarget.MasterVolume -> masterVolume
        is AutomationTarget.EffectKnob -> knob(target.key, effect(target, project)?.type)
    }

    /**
     * A setting among the automated ones, where settings of several effects stand together: with its effect
     * ("Reverb · Mix", "Parametric EQ 2 · Band 1 · Gain"). Volume, pan and the master volume read as [title].
     */
    fun listed(target: AutomationTarget, project: Project?): String = when (target) {
        is AutomationTarget.TrackVolume, is AutomationTarget.TrackPan, AutomationTarget.MasterVolume -> title(target, project)
        is AutomationTarget.EffectKnob -> "${effect(target.rack, target.effect, project)} · ${title(target, project)}"
    }

    /**
     * The effect [id] of [rack] as the list names its group: its type's name, numbered from the second of one type in
     * the rack on ("Parametric EQ", "Parametric EQ 2"). An effect the rack does not hold, or of a type this version
     * does not know, reads as the effects' "Unavailable effect".
     */
    fun effect(rack: RackTarget, id: EffectId, project: Project?): String {
        val chain = project?.rack(rack)?.chain.orEmpty()
        val index = chain.indexOfFirst { it.id == id }
        val type = chain.getOrNull(index)?.type ?: return EffectsCopy.name(null)
        val earlier = chain.subList(0, index).count { it.type == type }
        return if (earlier == 0) EffectsCopy.name(type) else "${EffectsCopy.name(type)} ${earlier + 1}"
    }

    /** The row a setting belongs to: its track's name, "Master", or plain "Track" for a track [project] does not hold. */
    fun owner(target: AutomationTarget, project: Project?): String = EffectsCopy.name(target.owner, project)

    private fun effect(target: AutomationTarget.EffectKnob, project: Project?): Effect? = project?.effect(target.rack, target.effect)

    /** The word under the knob [key] names, with its band; of an effect of [type], or of whichever type has such a knob. */
    private fun knob(key: SettingKey, type: EffectType?): String {
        val found = type?.let(key::settingOf) ?: EffectType.entries.firstNotNullOfOrNull { each -> EffectSettings.settingsOf(each).firstOrNull { it.id == key.name } }
        val word = found?.name ?: unknownSetting
        val band = key.band ?: return word
        return "Band ${band + 1} · $word"
    }

    /** A knob this version has no word for; only a document from a later version can name one. */
    private const val unknownSetting = "Setting"

    // --- The point bar (§5) ------------------------------------------------------------------------------------------

    // The steppers' names, which are their tooltips as well.
    const val lower = "Lower"
    const val raise = "Raise"
    const val earlier = "Earlier"
    const val later = "Later"

    /** The bar's Delete: "Delete point", "Delete 4 points". */
    fun deletePoints(count: Int): String = if (count == 1) "Delete point" else "Delete $count points"

    /** The bar's readout for a selection of several: "4 points". */
    fun points(count: Int): String = if (count == 1) "1 point" else "$count points"

    /**
     * The bar's readout as it is set in two lines where one is too wide for its room (spec FR-024, FR-053): a point's
     * value over its place ("−6.0 dB", "9.1"), a number of points over the word ("12", "points"). One part for words
     * that have no two.
     */
    fun readoutLines(readout: String): List<String> {
        val parts = readout.split(readoutSeparator, limit = 2)
        return if (parts.size == 2) parts else readout.split(' ', limit = 2)
    }

    // --- The notices (§12; contracts/document-and-session.md §7) -----------------------------------------------------

    const val curveFull = "A curve holds at most 4,000 points"
    const val cleared = "Automation cleared"
    const val undo = "Undo"
    const val turnOnAction = "Turn on"
    const val show = "Show"

    /**
     * What the snackbar of [notice] reads: "Automation off: Volume, Track 1", "Recorded: Tone and Mix, Track 1". One
     * setting is named with its row, two of one row are both named, and more, or two of two rows, are counted
     * ("Automation off: 3 settings"). A cleared curve is not named: "Automation cleared" follows the choice of "Clear
     * automation" on that very setting (spec FR-044).
     */
    fun notice(notice: AutomationNotice, project: Project?): String = when (notice) {
        is AutomationNotice.HandedOver -> "Automation off: ${settings(notice.targets, project)}"
        is AutomationNotice.Recorded -> "Recorded: ${settings(notice.targets, project)}"
        is AutomationNotice.CurveFull -> curveFull
        is AutomationNotice.Cleared -> cleared
    }

    /** The action offered with [notice]; none for a full curve, which only says why. */
    fun action(notice: AutomationNotice): String? = when (notice) {
        is AutomationNotice.HandedOver -> turnOnAction
        is AutomationNotice.Recorded -> show
        is AutomationNotice.CurveFull -> null
        is AutomationNotice.Cleared -> undo
    }

    private fun settings(targets: List<AutomationTarget>, project: Project?): String {
        val first = targets.firstOrNull() ?: return "0 settings"
        val second = targets.getOrNull(1)
        return when {
            second == null -> "${title(first, project)}, ${owner(first, project)}"
            targets.size == 2 && first.owner == second.owner -> "${title(first, project)} and ${title(second, project)}, ${owner(first, project)}"
            else -> "${targets.size} settings"
        }
    }

    // --- Undo and redo elsewhere (§12; spec FR-030) ------------------------------------------------------------------

    /**
     * What an undone or redone step of a curve concerned: "Volume automation, Track 1". Every kind of change is worded
     * alike, so the words read the same after "Undone:" and after "Redone:".
     */
    fun step(change: ProjectChange.AutomationChanged, project: Project?): String = "${title(change.target, project)} automation, ${owner(change.target, project)}"

    // --- What a screen reader is given (§7; spec FR-058) -------------------------------------------------------------

    /**
     * A lane as a group: "Track 1, Volume automation, 4 points, on"; "off" for a curve that is switched off, "not in
     * use" for one whose setting its effect is not using, and "no points" alone for a setting without a curve.
     */
    fun lane(row: String, setting: String, points: Int, on: Boolean, unused: Boolean): String {
        val name = "$row, $setting automation"
        if (points == 0) return "$name, no points"
        val state = when {
            unused -> "not in use"
            on -> "on"
            else -> "off"
        }
        return "$name, ${points(points)}, $state"
    }

    /** A point: "Track 1, Volume automation, point 2 of 4, bar 9 beat 1, −6 dB", with [value] in the scale's words. */
    fun point(row: String, setting: String, index: Int, count: Int, bar: Int, beat: Int, value: String): String =
        "$row, $setting automation, point $index of $count, bar $bar beat $beat, $value"

    /** A stretch's bend handle: "Bend between point 2 and point 3, 30 %". */
    fun bend(first: Int, second: Int, percent: Int): String = "Bend between point $first and point $second, $percent %"

    // The actions a point, a bend handle and a lane offer a screen reader, and the keys' entries in the shortcut sheet.
    const val makeStraight = "Make straight"
    const val addPointAtPlayhead = "Add point at playhead"
    const val addPointAfter = "Add point after"
    const val moveEarlier = "Move earlier"
    const val moveLater = "Move later"
    const val selectUpToHere = "Select up to here"

    /** The header's setting button: "Volume, −6.0 dB, choose a setting". */
    fun settingButton(setting: String, value: String): String = "$setting, $value, choose a setting"

    /** The header's switch with its state: "Automation, on". */
    fun switchState(on: Boolean): String = if (on) "$automation, on" else "$automation, off"

    /** The header's Record button: "Record moves, armed" while its setting is armed. */
    fun recordState(armed: Boolean): String = if (armed) "$recordMoves, armed" else recordMoves

    /**
     * What a control's mark adds to its name (spec FR-008, FR-058): "automated", "automation off", "armed", or two of
     * them; nothing for a control without automation.
     */
    fun mark(mark: AutomationMark, armed: Boolean): String {
        val word = when (mark) {
            AutomationMark.None -> ""
            AutomationMark.On -> "automated"
            AutomationMark.Off -> "automation off"
        }
        return when {
            !armed -> word
            word.isEmpty() -> "armed"
            else -> "$word, armed"
        }
    }

    /** [words], a control's own, followed by its mark's: "−6.0 dB, automated". Unchanged for a control without automation. */
    fun marked(words: String, mark: AutomationMark, armed: Boolean): String {
        val added = mark(mark, armed)
        return if (added.isEmpty()) words else "$words, $added"
    }

    // --- The shortcut sheet (§8) -------------------------------------------------------------------------------------

    const val shortcutGroup = automation
    const val showOrHide = "Show or hide automation"
}
