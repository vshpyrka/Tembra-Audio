package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.AutomationChange
import audio.tembra.core.project.Beats
import audio.tembra.core.project.EditRejection
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.TrackId
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.DemoProjectIds
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.timeline.TimelineCopy
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Automation's words (feature 015, contracts/automation-ui.md §12, §5 and §7; T006): every string of the lane, its
 * header, the point bar, the menus, the list of settings, the notices, the steps of undo and redo, the names a screen
 * reader is given, the shortcut sheet's group and the texts of the four new rejections. Written before the copy
 * exists; it is the copy's contract.
 */
class AutomationCopyTest {

    private val eq1 = EffectId("fx-eq-1")
    private val reverb = EffectId("fx-reverb")
    private val eq2 = EffectId("fx-eq-2")
    private val distortion = EffectId("fx-distortion")
    private val compressor = EffectId("fx-compressor")

    private val demo = DemoProject.build(DemoProjectIds.fixed())
    private val trackId = demo.tracks[0].id
    private val track = RackTarget.Track(trackId)

    /**
     * The demo with its first track named as a new track is, two equalisers, a reverb and a distortion on that track
     * and a compressor on the master.
     */
    private val project: Project = demo
        .copy(tracks = demo.tracks.mapIndexed { index, each -> if (index == 0) each.copy(name = "Track 1") else each }.toPersistentList())
        .with(AddEffect(track, EffectType.ParametricEq, eq1))
        .with(AddEffect(track, EffectType.Reverb, reverb))
        .with(AddEffect(track, EffectType.ParametricEq, eq2))
        .with(AddEffect(track, EffectType.Distortion, distortion))
        .with(AddEffect(RackTarget.Master, EffectType.Compressor, compressor))

    private fun Project.with(edit: ProjectEdit): Project = assertIs<EditResult.Applied>(ProjectEditor.apply(this, edit)).project

    private val volume = AutomationTarget.TrackVolume(trackId)
    private val pan = AutomationTarget.TrackPan(trackId)
    private val master = AutomationTarget.MasterVolume
    private val tone = AutomationTarget.EffectKnob(track, distortion, SettingKey("tone"))
    private val mix = AutomationTarget.EffectKnob(track, distortion, SettingKey("mix"))
    private val reverbMix = AutomationTarget.EffectKnob(track, reverb, SettingKey("mix"))
    private val bandThreeFrequency = AutomationTarget.EffectKnob(track, eq1, SettingKey("frequency", band = 2))
    private val secondEqBandOneGain = AutomationTarget.EffectKnob(track, eq2, SettingKey("gain", band = 0))
    private val masterThreshold = AutomationTarget.EffectKnob(RackTarget.Master, compressor, SettingKey("threshold"))

    // --- The menus' entries (§12, §9) --------------------------------------------------------------------------------

    @Test
    fun theTrackMenusEntryCountsTheCurvesAndHidesAnOpenLane() {
        assertEquals("Automation", AutomationCopy.automation)
        assertEquals("Hide automation", AutomationCopy.hideAutomation)
        assertEquals("Automation", AutomationCopy.trackMenuEntry(open = false, curves = 0))
        assertEquals("Automation · 3", AutomationCopy.trackMenuEntry(open = false, curves = 3))
        assertEquals("Automation · 1", AutomationCopy.trackMenuEntry(open = false, curves = 1))
        assertEquals("Hide automation", AutomationCopy.trackMenuEntry(open = true, curves = 3))
        assertEquals("Hide automation", AutomationCopy.trackMenuEntry(open = true, curves = 0))
    }

    @Test
    fun theOverflowsEntryForTheMasterReadsTheSameWay() {
        assertEquals("Master automation", AutomationCopy.masterAutomation)
        assertEquals("Hide master automation", AutomationCopy.hideMasterAutomation)
        assertEquals("Master automation", AutomationCopy.overflowEntry(open = false, curves = 0))
        assertEquals("Master automation · 2", AutomationCopy.overflowEntry(open = false, curves = 2))
        assertEquals("Hide master automation", AutomationCopy.overflowEntry(open = true, curves = 2))
    }

    @Test
    fun aControlsMenuAndTheLanesMenuHaveTheirWords() {
        assertEquals("Show automation", AutomationCopy.showAutomation)
        assertEquals("Record moves", AutomationCopy.recordMoves)
        assertEquals("Turn automation off", AutomationCopy.turnOff)
        assertEquals("Turn automation on", AutomationCopy.turnOn)
        assertEquals("Turn automation off", AutomationCopy.switchEntry(on = true))
        assertEquals("Turn automation on", AutomationCopy.switchEntry(on = false))
        assertEquals("Clear automation", AutomationCopy.clearAutomation)
        assertEquals("Select all", AutomationCopy.selectAll)
        assertEquals("Add point here", AutomationCopy.addPointHere)
        assertEquals("Delete", AutomationCopy.delete)
    }

    // --- The lane's header, the empty lane, the list (§5, §6, §12) ---------------------------------------------------

    @Test
    fun theHeadersControlsAreNamedForTooltipsAndScreenReaders() {
        assertEquals("Automation", AutomationCopy.automation)
        assertEquals("Record moves", AutomationCopy.recordMoves)
        assertEquals("More", AutomationCopy.more)
        assertEquals("Hide automation", AutomationCopy.close(master = false))
        assertEquals("Hide master automation", AutomationCopy.close(master = true))
    }

    @Test
    fun theEmptyLaneTheListAndASettingNotInUseHaveTheirLines() {
        assertEquals("Tap the line to add a point", AutomationCopy.emptyLane)
        assertEquals("Automated", AutomationCopy.automated)
        assertEquals("No effects on this track", AutomationCopy.noEffects(master = false))
        assertEquals("No effects on the master", AutomationCopy.noEffects(master = true))
        assertEquals("Not in use: this band is a cut", AutomationCopy.unusedCut)
        assertEquals("Not in use: the delay follows the tempo", AutomationCopy.unusedSync)
    }

    /** Spec FR-050: the line of a lane whose setting its effect is not using at the moment, and no line for any other. */
    @Test
    fun aSettingItsEffectIsNotUsingSaysWhy() {
        val delay = EffectId("fx-delay")
        val time = AutomationTarget.EffectKnob(track, delay, SettingKey("timeMs"))
        val bandThreeGain = AutomationTarget.EffectKnob(track, eq1, SettingKey("gain", band = 2))

        // A new delay is in time with the project: it reads its note value, not its free time.
        val inTime = project.with(AddEffect(track, EffectType.Delay, delay))
        assertEquals("Not in use: the delay follows the tempo", AutomationCopy.unusedReason(time, inTime))
        assertNull(AutomationCopy.unusedReason(AutomationTarget.EffectKnob(track, delay, SettingKey("feedback")), inTime), "its other knobs are in use")
        val free = inTime.with(SetEffectSettings(track, delay, DelaySettings(sync = false)))
        assertNull(AutomationCopy.unusedReason(time, free))

        assertNull(AutomationCopy.unusedReason(bandThreeGain, project), "a bell has a gain")
        val cut = project.with(SetEffectSettings(track, eq1, EqSettings.Default.withBand(2) { it.copy(type = EqBandType.HighCut) }))
        assertEquals("Not in use: this band is a cut", AutomationCopy.unusedReason(bandThreeGain, cut))
        assertNull(AutomationCopy.unusedReason(bandThreeFrequency, cut), "the cut's own frequency is in use")
        assertNull(AutomationCopy.unusedReason(secondEqBandOneGain, cut), "and so is the gain of the equaliser beside it")
        assertNull(AutomationCopy.unusedReason(reverbMix, cut))

        // A row's own settings are always in use; a setting that names nothing, and no project, give no reason.
        assertNull(AutomationCopy.unusedReason(volume, cut))
        assertNull(AutomationCopy.unusedReason(pan, cut))
        assertNull(AutomationCopy.unusedReason(master, cut))
        assertNull(AutomationCopy.unusedReason(AutomationTarget.EffectKnob(track, EffectId("gone"), SettingKey("gain", band = 2)), cut))
        assertNull(AutomationCopy.unusedReason(AutomationTarget.EffectKnob(track, eq1, SettingKey("slope", band = 2)), cut), "a choice is no setting of the equaliser")
        assertNull(AutomationCopy.unusedReason(bandThreeGain, null))
    }

    // --- The settings' names (§12 "Settings", §6) --------------------------------------------------------------------

    @Test
    fun aSettingIsNamedByItsControl() {
        assertEquals("Volume", AutomationCopy.volume)
        assertEquals("Pan", AutomationCopy.pan)
        assertEquals("Master volume", AutomationCopy.masterVolume)
        assertEquals("Volume", AutomationCopy.title(volume, project))
        assertEquals("Pan", AutomationCopy.title(pan, project))
        assertEquals("Master volume", AutomationCopy.title(master, project))
        // An effect's setting by its knob's word; an equaliser's with its band, counted from 1.
        assertEquals("Tone", AutomationCopy.title(tone, project))
        assertEquals("Mix", AutomationCopy.title(reverbMix, project))
        assertEquals("Band 3 · Frequency", AutomationCopy.title(bandThreeFrequency, project))
        assertEquals("Band 1 · Gain", AutomationCopy.title(secondEqBandOneGain, project))
        assertEquals("Threshold", AutomationCopy.title(masterThreshold, project))
    }

    @Test
    fun anEqualiserListsItsTwelveSettingsByBand() {
        val titles = (0..3).flatMap { band ->
            listOf("frequency", "gain", "width").map { name -> AutomationCopy.title(AutomationTarget.EffectKnob(track, eq1, SettingKey(name, band)), project) }
        }
        assertEquals(
            listOf(
                "Band 1 · Frequency", "Band 1 · Gain", "Band 1 · Width", "Band 2 · Frequency", "Band 2 · Gain", "Band 2 · Width",
                "Band 3 · Frequency", "Band 3 · Gain", "Band 3 · Width", "Band 4 · Frequency", "Band 4 · Gain", "Band 4 · Width",
            ),
            titles,
        )
    }

    @Test
    fun aSecondEffectOfOneTypeIsNumbered() {
        assertEquals("Parametric EQ", AutomationCopy.effect(track, eq1, project))
        assertEquals("Reverb", AutomationCopy.effect(track, reverb, project))
        assertEquals("Parametric EQ 2", AutomationCopy.effect(track, eq2, project))
        assertEquals("Distortion", AutomationCopy.effect(track, distortion, project))
        assertEquals("Compressor", AutomationCopy.effect(RackTarget.Master, compressor, project))
    }

    @Test
    fun amongTheAutomatedOnesASettingIsNamedWithItsEffect() {
        assertEquals("Reverb · Mix", AutomationCopy.listed(reverbMix, project))
        assertEquals("Distortion · Tone", AutomationCopy.listed(tone, project))
        assertEquals("Parametric EQ · Band 3 · Frequency", AutomationCopy.listed(bandThreeFrequency, project))
        assertEquals("Parametric EQ 2 · Band 1 · Gain", AutomationCopy.listed(secondEqBandOneGain, project))
        assertEquals("Compressor · Threshold", AutomationCopy.listed(masterThreshold, project))
        // Volume, pan and the master volume have no effect to be named with.
        assertEquals("Volume", AutomationCopy.listed(volume, project))
        assertEquals("Pan", AutomationCopy.listed(pan, project))
        assertEquals("Master volume", AutomationCopy.listed(master, project))
    }

    @Test
    fun aSettingsRowIsItsTrackOrTheMaster() {
        assertEquals("Track 1", AutomationCopy.owner(volume, project))
        assertEquals("Track 1", AutomationCopy.owner(tone, project))
        assertEquals("Master", AutomationCopy.owner(master, project))
        assertEquals("Master", AutomationCopy.owner(masterThreshold, project))
        assertEquals("Drums", AutomationCopy.owner(volume, demo), "the track's own name")
    }

    @Test
    fun aSettingThatNoLongerResolvesStillReadsAsSomething() {
        val gone = AutomationTarget.EffectKnob(track, EffectId("gone"), SettingKey("mix"))
        assertEquals("Mix", AutomationCopy.title(gone, project), "the knob's word of whichever effect has it")
        assertEquals("Unavailable effect · Mix", AutomationCopy.listed(gone, project))
        assertEquals("Track", AutomationCopy.owner(AutomationTarget.TrackVolume(TrackId("gone")), project))
        assertEquals("Volume", AutomationCopy.title(volume, null))
        assertEquals("Track", AutomationCopy.owner(volume, null))
    }

    // --- The point bar (§5) ------------------------------------------------------------------------------------------

    @Test
    fun thePointBarsButtonsAreNamedAndCountWhatIsSelected() {
        assertEquals("Lower", AutomationCopy.lower)
        assertEquals("Raise", AutomationCopy.raise)
        assertEquals("Earlier", AutomationCopy.earlier)
        assertEquals("Later", AutomationCopy.later)
        assertEquals("Delete point", AutomationCopy.deletePoints(1))
        assertEquals("Delete 4 points", AutomationCopy.deletePoints(4))
        assertEquals("4 points", AutomationCopy.points(4))
        assertEquals("2 points", AutomationCopy.points(2))
    }

    /** Where the bar is too narrow for its readout on one line (spec FR-024, FR-053): the value over the place, the number over the word. */
    @Test
    fun theBarsReadoutIsSetInTwoLinesAtTheMarkBetweenItsValueAndItsPlace() {
        assertEquals(listOf("−6.0dB", "9.1"), AutomationCopy.readoutLines(AutomationCopy.pointReadout(PointReadout("−6.0dB", "9.1"))))
        // A value in two words is kept in one line: the pan's side and its amount, a frequency and its unit.
        assertEquals(listOf("L 35", "1.3.3"), AutomationCopy.readoutLines(AutomationCopy.pointReadout(PointReadout("L 35", "1.3.3"))))
        assertEquals(listOf("3.2 kHz", "12.4"), AutomationCopy.readoutLines(AutomationCopy.pointReadout(PointReadout("3.2 kHz", "12.4"))))
        assertEquals(listOf("12", "points"), AutomationCopy.readoutLines(AutomationCopy.points(12)))
        assertEquals(listOf("1", "point"), AutomationCopy.readoutLines(AutomationCopy.points(1)))
        // Words with nothing to part at stay as they are.
        assertEquals(listOf("−∞"), AutomationCopy.readoutLines("−∞"))
    }

    // --- The notices (§12; contracts/document-and-session.md §7) -----------------------------------------------------

    @Test
    fun aSettingTakenByHandIsNamedWithItsRowAndOffersTurnOn() {
        val one = AutomationNotice.HandedOver(persistentListOf(volume), step = 4)
        assertEquals("Automation off: Volume, Track 1", AutomationCopy.notice(one, project))
        assertEquals("Turn on", AutomationCopy.action(one))
        val two = AutomationNotice.HandedOver(persistentListOf(volume, pan), step = 4)
        assertEquals("Automation off: Volume and Pan, Track 1", AutomationCopy.notice(two, project))
        val three = AutomationNotice.HandedOver(persistentListOf(tone, mix, volume), step = 4)
        assertEquals("Automation off: 3 settings", AutomationCopy.notice(three, project))
        assertEquals("Turn on", AutomationCopy.action(three))
        val masters = AutomationNotice.HandedOver(persistentListOf(master), step = 4)
        assertEquals("Automation off: Master volume, Master", AutomationCopy.notice(masters, project))
        val band = AutomationNotice.HandedOver(persistentListOf(bandThreeFrequency, AutomationTarget.EffectKnob(track, eq1, SettingKey("gain", band = 2))), step = 4)
        assertEquals("Automation off: Band 3 · Frequency and Band 3 · Gain, Track 1", AutomationCopy.notice(band, project))
    }

    @Test
    fun aPassIsNamedTheSameWayAndOffersShow() {
        val one = AutomationNotice.Recorded(persistentListOf(tone), from = Beats(32.0), to = Beats(48.0), step = 7)
        assertEquals("Recorded: Tone, Track 1", AutomationCopy.notice(one, project))
        assertEquals("Show", AutomationCopy.action(one))
        val two = AutomationNotice.Recorded(persistentListOf(tone, mix), from = Beats(32.0), to = Beats(48.0), step = 7)
        assertEquals("Recorded: Tone and Mix, Track 1", AutomationCopy.notice(two, project))
        val three = AutomationNotice.Recorded(persistentListOf(tone, mix, volume), from = Beats(32.0), to = Beats(48.0), step = 7)
        assertEquals("Recorded: 3 settings", AutomationCopy.notice(three, project))
        assertEquals("Show", AutomationCopy.action(three))
    }

    @Test
    fun twoSettingsOfTwoRowsAreCounted() {
        // "%s and %s, %s" names one row: two settings that do not share theirs are counted, as more than two are.
        val handed = AutomationNotice.HandedOver(persistentListOf(volume, master), step = 4)
        assertEquals("Automation off: 2 settings", AutomationCopy.notice(handed, project))
        val recorded = AutomationNotice.Recorded(persistentListOf(tone, masterThreshold), from = Beats.Zero, to = Beats(4.0), step = 7)
        assertEquals("Recorded: 2 settings", AutomationCopy.notice(recorded, project))
    }

    @Test
    fun aFullCurveAndAClearedOneHaveTheirMessages() {
        assertEquals("A curve holds at most 4,000 points", AutomationCopy.curveFull)
        val full = AutomationNotice.CurveFull(volume)
        assertEquals("A curve holds at most 4,000 points", AutomationCopy.notice(full, project))
        assertNull(AutomationCopy.action(full))
        assertEquals("Automation cleared", AutomationCopy.cleared)
        assertEquals("Undo", AutomationCopy.undo)
        assertEquals("Turn on", AutomationCopy.turnOnAction)
        assertEquals("Show", AutomationCopy.show)
        // A cleared curve is not named: the message follows the choice of "Clear automation" on that setting (spec FR-044).
        val cleared = AutomationNotice.Cleared(volume, step = 5)
        assertEquals("Automation cleared", AutomationCopy.notice(cleared, project))
        assertEquals("Automation cleared", AutomationCopy.notice(AutomationNotice.Cleared(masterThreshold, step = 5), null))
        assertEquals("Undo", AutomationCopy.action(cleared))
    }

    // --- Undo and redo elsewhere (§12; FR-030) -----------------------------------------------------------------------

    @Test
    fun aStepIsNamedByItsSettingAndItsRowForEachKindOfTarget() {
        fun step(target: AutomationTarget, what: AutomationChange = AutomationChange.Points) = ProjectChange.AutomationChanged(target, what)

        assertEquals("Volume automation, Track 1", AutomationCopy.step(step(volume), project))
        assertEquals("Pan automation, Track 1", AutomationCopy.step(step(pan), project))
        assertEquals("Master volume automation, Master", AutomationCopy.step(step(master), project))
        assertEquals("Tone automation, Track 1", AutomationCopy.step(step(tone), project))
        assertEquals("Band 3 · Frequency automation, Track 1", AutomationCopy.step(step(bandThreeFrequency), project))
        assertEquals("Threshold automation, Master", AutomationCopy.step(step(masterThreshold), project))
        // Every kind of change is worded alike: the words say what the step concerned, not which way it went.
        assertEquals("Volume automation, Track 1", AutomationCopy.step(step(volume, AutomationChange.Switched(on = false)), project))
        assertEquals("Volume automation, Track 1", AutomationCopy.step(step(volume, AutomationChange.Switched(on = true)), project))
        assertEquals("Volume automation, Track 1", AutomationCopy.step(step(volume, AutomationChange.Cleared), project))
    }

    @Test
    fun anUndoneOrRedoneStepReadsTheSameOnEveryScreen() {
        for ((target, words) in listOf(
            volume to "Volume automation, Track 1",
            pan to "Pan automation, Track 1",
            master to "Master volume automation, Master",
            tone to "Tone automation, Track 1",
        )) {
            val change = ProjectChange.AutomationChanged(target, AutomationChange.Points)
            assertEquals("Undone: $words", EffectsCopy.undone(change, project))
            assertEquals("Redone: $words", EffectsCopy.redone(change, project))
            // The racks' and the Timeline's messages go through the same words.
            assertEquals(words, EffectsCopy.step(change, project))
            assertEquals("Undone: $words", EffectsCopy.undone(change, project))
            assertEquals("Redone: $words", EffectsCopy.redone(change, project))
        }
    }

    // --- What a screen reader is given (§7; FR-058) ------------------------------------------------------------------

    @Test
    fun aLaneIsAGroupNamedWithItsRowItsSettingItsPointsAndItsState() {
        assertEquals("Track 1, Volume automation, 4 points, on", AutomationCopy.lane("Track 1", "Volume", points = 4, on = true, unused = false))
        assertEquals("Track 1, Volume automation, 4 points, off", AutomationCopy.lane("Track 1", "Volume", points = 4, on = false, unused = false))
        assertEquals("Track 1, Band 3 · Gain automation, 2 points, not in use", AutomationCopy.lane("Track 1", "Band 3 · Gain", points = 2, on = true, unused = true))
        assertEquals("Track 1, Volume automation, 1 point, on", AutomationCopy.lane("Track 1", "Volume", points = 1, on = true, unused = false))
        assertEquals("Track 1, Volume automation, no points", AutomationCopy.lane("Track 1", "Volume", points = 0, on = false, unused = false))
        assertEquals("Master, Master volume automation, no points", AutomationCopy.lane("Master", "Master volume", points = 0, on = true, unused = false))
    }

    @Test
    fun aPointIsNamedWithItsRowSettingNumberPlaceAndValue() {
        assertEquals(
            "Track 1, Volume automation, point 2 of 4, bar 9 beat 1, −6 dB",
            AutomationCopy.point("Track 1", "Volume", index = 2, count = 4, bar = 9, beat = 1, value = "−6 dB"),
        )
        assertEquals(
            "Master, Threshold automation, point 1 of 1, bar 1 beat 3, −18 dB",
            AutomationCopy.point("Master", "Threshold", index = 1, count = 1, bar = 1, beat = 3, value = "−18 dB"),
        )
    }

    @Test
    fun aBendHandleIsNamedWithItsTwoPoints() {
        assertEquals("Bend between point 2 and point 3, 30 %", AutomationCopy.bend(first = 2, second = 3, percent = 30))
        assertEquals("Bend between point 1 and point 2, 50 %", AutomationCopy.bend(first = 1, second = 2, percent = 50))
        assertEquals("Make straight", AutomationCopy.makeStraight)
    }

    @Test
    fun thePointsAndTheLanesActionsHaveTheirWords() {
        assertEquals("Add point at playhead", AutomationCopy.addPointAtPlayhead)
        assertEquals("Add point here", AutomationCopy.addPointHere)
        assertEquals("Add point after", AutomationCopy.addPointAfter)
        assertEquals("Move earlier", AutomationCopy.moveEarlier)
        assertEquals("Move later", AutomationCopy.moveLater)
        assertEquals("Select up to here", AutomationCopy.selectUpToHere)
        assertEquals("Delete", AutomationCopy.delete)
    }

    @Test
    fun theHeadersControlsSayTheirState() {
        assertEquals("Volume, −6.0 dB, choose a setting", AutomationCopy.settingButton("Volume", "−6.0 dB"))
        assertEquals("Band 3 · Frequency, 3.2 kHz, choose a setting", AutomationCopy.settingButton("Band 3 · Frequency", "3.2 kHz"))
        assertEquals("Automation, on", AutomationCopy.switchState(on = true))
        assertEquals("Automation, off", AutomationCopy.switchState(on = false))
        assertEquals("Record moves, armed", AutomationCopy.recordState(armed = true))
        assertEquals("Record moves", AutomationCopy.recordState(armed = false))
    }

    @Test
    fun aMarkIsPartOfItsControlsName() {
        assertEquals("automated", AutomationCopy.mark(AutomationMark.On, armed = false))
        assertEquals("automation off", AutomationCopy.mark(AutomationMark.Off, armed = false))
        assertEquals("", AutomationCopy.mark(AutomationMark.None, armed = false))
        assertEquals("armed", AutomationCopy.mark(AutomationMark.None, armed = true))
        assertEquals("automated, armed", AutomationCopy.mark(AutomationMark.On, armed = true))
        assertEquals("automation off, armed", AutomationCopy.mark(AutomationMark.Off, armed = true))
        // The control's own words lead: "Volume, −6.0 dB, automated".
        assertEquals("−6.0 dB, automated", AutomationCopy.marked("−6.0 dB", AutomationMark.On, armed = false))
        assertEquals("−6.0 dB, automation off", AutomationCopy.marked("−6.0 dB", AutomationMark.Off, armed = false))
        assertEquals("−6.0 dB, armed", AutomationCopy.marked("−6.0 dB", AutomationMark.None, armed = true))
        assertEquals("−6.0 dB", AutomationCopy.marked("−6.0 dB", AutomationMark.None, armed = false), "a control without automation reads as before")
    }

    // --- The shortcut sheet (§8, §12) --------------------------------------------------------------------------------

    @Test
    fun theShortcutSheetsGroupAndItsTwoTimelineEntries() {
        assertEquals("Automation", AutomationCopy.shortcutGroup)
        assertEquals("Show or hide automation", AutomationCopy.showOrHide)
        assertEquals("Add point at playhead", AutomationCopy.addPointAtPlayhead)
    }

    // --- The editor's refusals (data-model.md §1.7) ------------------------------------------------------------------

    @Test
    fun aFullCurveIsSaidAndTheRefusalsOnlyABadCallerSeesAreSilent() {
        assertEquals("A curve holds at most 4,000 points", TimelineCopy.rejected(EditRejection.AutomationPointLimit))
        // The UI asks `PointPlacement` and the project before it edits, so these three never reach a user.
        assertEquals("", TimelineCopy.rejected(EditRejection.UnknownAutomationSetting))
        assertEquals("", TimelineCopy.rejected(EditRejection.NoAutomation))
        assertEquals("", TimelineCopy.rejected(EditRejection.AutomationOutOfRange))
    }
}
