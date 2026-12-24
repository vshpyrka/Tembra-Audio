package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automation
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClearAutomation
import audio.tembra.core.project.EditRejection
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Percent
import audio.tembra.core.project.Project
import audio.tembra.core.project.RemoveAutomationPoints
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetMasterVolume
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.effect
import audio.tembra.core.project.findTrack
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.session.AutomationProjects.with
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * The session's notice about automation (feature 015, T064; contracts/document-and-session.md §7): one at a time on
 * `SessionState.automationNotice`, state that stays until the screen in front has shown it, and the words a recorded
 * pass is named with (spec FR-036 d). Each notice here is posted the way the app posts it: by a pass recorded on the
 * fake engine, whose transport the test scripts.
 *
 * Since T094 (spec FR-041, FR-044; contracts/document-and-session.md §5 rule 6) also what a hand leaves behind: the
 * notice of the settings an edit by hand switched off, with the step of that edit, "Turn on" as one step of the
 * history, and the notice of a curve that "Clear automation" removed. These are posted by the edits the controls and
 * the menus send.
 *
 * The mix of [AutomationProjects.mix]: the distortion with its Drive, Tone and Mix is on the track "Drums", the delay
 * on "Bass". The hand's cases open [curves], in which the drums' volume and pan, the master's volume and those three
 * knobs each follow a curve.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutomationNoticeTest {

    private val dispatcher = StandardTestDispatcher()
    private val drive = AutomationProjects.drive
    private val tone = AutomationProjects.tone
    private val mix = AutomationTarget.EffectKnob(drive.rack, drive.effect, SettingKey("mix"))
    private val bassVolume = AutomationProjects.bassVolume
    private val drums = AutomationProjects.drums
    private val volume = AutomationProjects.drumsVolume
    private val pan = AutomationProjects.drumsPan

    private inner class Bed(val t: DrumsTestSession, val scope: TestScope) {
        val session get() = t.session
        fun project(): Project = checkNotNull(session.state.value.project)
        fun notice(): AutomationNotice? = session.state.value.automationNotice
        fun step(): Int = session.state.value.historyStep

        /** Whether the curve of [target] is on; null for a setting without one. */
        fun on(target: AutomationTarget): Boolean? = project().automation(target)?.on
        fun gain(): GainDb? = project().findTrack(drums)?.gainDb
        fun distortion(): DistortionSettings = project().effect(drive.rack, drive.effect)?.settings as DistortionSettings

        /** The automation calls the engine got from call number [from] on. */
        fun automationCalls(from: Int): List<String> = t.engine.calls.drop(from).filter { it.startsWith("setAutomation") }

        /** Arms [targets] for the next pass, as "Record moves" does. */
        fun arm(vararg targets: AutomationTarget) {
            t.armed.state(project())
            t.armed.update { state -> targets.fold(state) { next, target -> next.arming(target, armed = true) } }
        }

        /** The scripted engine is rendering [beats]. */
        fun at(beats: Double) {
            val frames = round(beats * SECONDS_PER_MINUTE / project().tempo.bpm * RATE).toLong()
            t.engine.nextTransport.sampleRate = RATE
            t.engine.nextTransport.positionFrames = frames
            t.engine.nextTransport.positionBeats = beats
            t.engine.nextTransport.audiblePositionSeconds = frames.toDouble() / RATE
        }

        /** One pass from beat 1 to beat 2 that turns the distortion's knobs [knobs] and, with [fader], moves the bass's fader. */
        fun record(vararg knobs: AutomationTarget.EffectKnob, fader: Boolean = false) {
            t.armed.state(project())
            t.armed.update { state -> knobs.fold(if (fader) state.arming(bassVolume, armed = true) else state) { next, knob -> next.arming(knob, armed = true) } }
            at(1.0)
            session.play()
            scope.runCurrent()
            if (knobs.isNotEmpty()) {
                // Only the knobs that are turned differ from what is stored: the edit changes nothing else.
                val stored = project().effect(drive.rack, drive.effect)?.settings as DistortionSettings
                val turned = stored.copy(
                    drive = if (drive in knobs) 0.9f else stored.drive,
                    toneHz = if (tone in knobs) 2000f else stored.toneHz,
                    mix = if (mix in knobs) 0.5f else stored.mix,
                )
                assertNull(session.edit(AdjustEffect(drive.rack, drive.effect, turned, moved = knobs.map { it.key }.toPersistentSet())))
            }
            if (fader) assertNull(session.edit(SetGain(AutomationProjects.bass, GainDb(-12f))))
            at(2.0)
            session.pause()
            scope.runCurrent()
        }

        fun words(): String = AutomationCopy.notice(checkNotNull(notice()), project())
    }

    private fun test(project: Project = AutomationProjects.mix(), block: suspend TestScope.(Bed) -> Unit) = runTest(dispatcher) {
        val t = DrumsTestSession(dispatcher, project)
        try {
            t.open(this, project)
            block(Bed(t, this))
        } finally {
            t.close()
        }
    }

    @Test
    fun aNoticeStaysUntilTheScreenInFrontHasShownIt() = test { bed ->
        assertNull(bed.notice())
        bed.record(tone)

        val posted = assertIs<AutomationNotice.Recorded>(bed.notice())
        // State, not an event: whatever else the session publishes meanwhile, the notice is still there to be shown.
        assertNull(bed.session.edit(SetGain(AutomationProjects.keys, GainDb(-3f))))
        bed.session.setMetronome(true)
        runCurrent()
        assertSame(posted, bed.notice())

        assertTrue(bed.session.automationNoticeShown(posted))
        assertNull(bed.notice())
        assertFalse(bed.session.automationNoticeShown(posted), "a second screen that saw it in the same frame shows nothing")
        assertNull(bed.notice())
    }

    @Test
    fun aNewerNoticeTakesThePlaceOfOneNotYetShown() = test { bed ->
        bed.record(tone)
        val first = assertIs<AutomationNotice.Recorded>(bed.notice())

        bed.record(drive)

        val second = assertIs<AutomationNotice.Recorded>(bed.notice())
        assertEquals(listOf<AutomationTarget>(drive), second.targets.toList())
        assertEquals(first.step + 1, second.step, "the step tells two notices apart")
        assertTrue(bed.session.automationNoticeShown(second))
        assertNull(bed.notice(), "one acknowledgement: the first notice does not come back")
    }

    /** Two screens are handed the same notice (the Timeline and the mixer's window): the first to say so shows it. */
    @Test
    fun aScreenThatNamesItsNoticeTakesItDownOnlyWhileThatOneStillWaits() = test { bed ->
        bed.record(tone)
        val first = assertIs<AutomationNotice.Recorded>(bed.notice())

        assertTrue(bed.session.automationNoticeShown(first), "the first screen takes it")
        assertNull(bed.notice())
        assertFalse(bed.session.automationNoticeShown(first), "the second screen is told that it is gone")

        bed.record(drive)
        val second = assertIs<AutomationNotice.Recorded>(bed.notice())
        assertFalse(bed.session.automationNoticeShown(first), "a notice that waits no longer takes nothing down")
        assertSame(second, bed.notice())
        assertTrue(bed.session.automationNoticeShown(second))
        assertNull(bed.notice())
        assertFalse(bed.session.automationNoticeShown(second), "and with none waiting there is nothing to show")
    }

    @Test
    fun aRecordedPassIsNamedByItsSettingByTwoOfOneOwnerAndCountedBeyond() = test { bed ->
        bed.record(tone)
        assertEquals("Recorded: Tone, Drums", bed.words())
        assertEquals(AutomationCopy.show, AutomationCopy.action(checkNotNull(bed.notice())))

        bed.record(tone, mix)
        assertEquals("Recorded: Tone and Mix, Drums", bed.words())

        bed.record(drive, tone, mix)
        assertEquals("Recorded: 3 settings", bed.words())

        // Two settings of two owners cannot share an owner's name: they are counted.
        bed.record(tone, fader = true)
        assertEquals("Recorded: 2 settings", bed.words())
    }

    // --- A hand on a control (T094; spec FR-041; contracts/document-and-session.md §5 rule 6, §7) ------------------------

    @Test
    fun aHandThatSwitchedACurveOffIsNamedWithTheStepOfItsEdit() = test(curves()) { bed ->
        assertNull(bed.session.edit(SetGain(drums, GainDb(-12f))))

        val posted = assertIs<AutomationNotice.HandedOver>(bed.notice())
        assertEquals(listOf<AutomationTarget>(volume), posted.targets.toList())
        assertEquals(bed.step(), posted.step, "the history's step at the time: the one the edit left")
        assertEquals("Automation off: Volume, Drums", bed.words())
        assertEquals(AutomationCopy.turnOnAction, AutomationCopy.action(posted))
        assertEquals(false, bed.on(volume), "the curve is kept, switched off")
        assertEquals(GainDb(-12f), bed.gain(), "and the fader stays where the hand put it")
    }

    /** Every control that sets a value by hand is one: a pan and the master's volume are named as a fader is. */
    @Test
    fun aPanAndTheMastersVolumeTakenByHandAreNamedTheSameWay() = test(curves()) { bed ->
        assertNull(bed.session.edit(SetPan(drums, Pan(-30))))
        assertEquals(AutomationNotice.HandedOver(persistentListOf(pan), bed.step()), bed.notice())
        assertEquals("Automation off: Pan, Drums", bed.words())

        assertNull(bed.session.edit(SetMasterVolume(Percent(60))))
        assertEquals(AutomationNotice.HandedOver(persistentListOf(AutomationProjects.master), bed.step()), bed.notice())
        assertEquals("Automation off: Master volume, Master", bed.words())
    }

    /** One edit may set several settings (a plot's handle, a preset): two of one row are both named, in the order they are listed. */
    @Test
    fun twoSettingsSwitchedOffByOneEditAreBothNamedInTheOrderTheyAreListed() = test(curves()) { bed ->
        val turned = bed.distortion().copy(drive = 0.9f, toneHz = 2000f)
        // The caller names the tone before the drive: the notice lists them as the effect does.
        assertNull(bed.session.edit(AdjustEffect(drive.rack, drive.effect, turned, moved = persistentSetOf(tone.key, drive.key))))

        val posted = assertIs<AutomationNotice.HandedOver>(bed.notice())
        assertEquals(listOf<AutomationTarget>(drive, tone), posted.targets.toList())
        assertEquals(bed.step(), posted.step)
        assertEquals("Automation off: Drive and Tone, Drums", bed.words())
        assertEquals(true, bed.on(mix), "a setting the hand did not change keeps following its curve")
    }

    @Test
    fun moreThanTwoSettingsSwitchedOffByOneEditAreCounted() = test(curves()) { bed ->
        val preset = bed.distortion().copy(drive = 0.6f, toneHz = 3000f, mix = 0.4f)
        assertNull(bed.session.edit(SetEffectSettings(drive.rack, drive.effect, preset, moved = persistentSetOf(mix.key, tone.key, drive.key))))

        val posted = assertIs<AutomationNotice.HandedOver>(bed.notice())
        assertEquals(listOf<AutomationTarget>(drive, tone, mix), posted.targets.toList())
        assertEquals(bed.step(), posted.step)
        assertEquals("Automation off: 3 settings", bed.words())
    }

    @Test
    fun anEditByHandThatSwitchedNothingOffSaysNothing() = test(curves()) { bed ->
        // A fader without a curve, one whose curve is off already, a knob without a curve, and settings that name no knob.
        assertNull(bed.session.edit(SetGain(AutomationProjects.keys, GainDb(-3f))))
        assertNull(bed.session.edit(SetGain(AutomationProjects.bass, GainDb(-3f))))
        assertNull(bed.session.edit(AdjustEffect(drive.rack, drive.effect, bed.distortion().copy(outputDb = -6f), moved = persistentSetOf(SettingKey("output")))))
        assertNull(bed.session.edit(SetEffectSettings(drive.rack, drive.effect, bed.distortion().copy(outputDb = -3f))))

        assertNull(bed.notice())
        assertEquals(false, bed.on(bassVolume))
        for (target in listOf(volume, pan, AutomationProjects.master, drive, tone, mix)) assertEquals(true, bed.on(target), "$target was switched off")
    }

    /** A drag is many edits, of which only the first switches the curve off: it is said once. */
    @Test
    fun aDragIsSaidOnceByTheEditThatSwitchedTheCurveOff() = test(curves()) { bed ->
        assertNull(bed.session.edit(SetGain(drums, GainDb(-3f))))
        val posted = assertIs<AutomationNotice.HandedOver>(bed.notice())
        assertTrue(bed.session.automationNoticeShown(posted), "the screen in front shows it while the finger is still down")

        assertNull(bed.session.edit(SetGain(drums, GainDb(-6f))))
        assertNull(bed.session.edit(SetGain(drums, GainDb(-12f))))
        bed.session.closeEditGroup()
        assertNull(bed.notice(), "the later moves of the drag found the curve off")

        // The next drag of the same fader switches nothing off either.
        assertNull(bed.session.edit(SetGain(drums, GainDb(-9f))))
        assertNull(bed.notice())
    }

    @Test
    fun theSwitchAnUndoAndARedoSayNothing() = test(curves()) { bed ->
        // The switch of a lane's header or of a control's menu is not a hand on a control.
        assertNull(bed.session.edit(SetAutomationOn(volume, on = false, at = Beats.Zero)))
        assertEquals(false, bed.on(volume))
        assertNull(bed.notice())

        // A hand's move undone and redone: the redo switches the curve off again, and no hand did that.
        assertNull(bed.session.edit(SetPan(drums, Pan(-30))))
        assertTrue(bed.session.automationNoticeShown(checkNotNull(bed.notice())))
        bed.session.undo()
        assertEquals(true, bed.on(pan))
        assertNull(bed.notice())
        bed.session.redo()
        assertEquals(false, bed.on(pan))
        assertNull(bed.notice())
    }

    /** Contracts/document-and-session.md §6 rule 2: a move that is being written never reaches the editor, so no hand-over is said for it. */
    @Test
    fun aMoveThatIsWrittenIntoItsCurveSaysNothing() = test(curves()) { bed ->
        bed.arm(drive)
        bed.at(1.0)
        bed.session.play()
        runCurrent()

        assertNull(bed.session.edit(AdjustEffect(drive.rack, drive.effect, bed.distortion().copy(drive = 0.9f), moved = persistentSetOf(drive.key))))
        assertNull(bed.notice(), "the pass writes the move: no hand took the setting from its curve")
        assertEquals(true, bed.on(drive))

        // One edit moves the drive, which is being written, and the tone, which is not armed: the tone alone is named.
        bed.at(1.5)
        val both = bed.distortion().copy(drive = 0.8f, toneHz = 2000f)
        assertNull(bed.session.edit(AdjustEffect(drive.rack, drive.effect, both, moved = persistentSetOf(drive.key, tone.key))))
        val posted = assertIs<AutomationNotice.HandedOver>(bed.notice())
        assertEquals(listOf<AutomationTarget>(tone), posted.targets.toList())
        assertEquals(true, bed.on(drive))
        assertEquals(false, bed.on(tone))

        bed.at(2.0)
        bed.session.pause()
        runCurrent()
        assertIs<AutomationNotice.Recorded>(bed.notice(), "the pass's own notice takes the place of the one that waited")
    }

    // --- "Turn on" (T094; spec FR-041 as clarified on 2026-12-22; contracts/document-and-session.md §7) -------------------

    @Test
    fun turnOnSwitchesTheNoticesSettingsOnAgainAsOneStepAndGivesTheEngineEachCurve() = test(curves()) { bed ->
        val turned = bed.distortion().copy(drive = 0.9f, toneHz = 2000f)
        assertNull(bed.session.edit(AdjustEffect(drive.rack, drive.effect, turned, moved = persistentSetOf(drive.key, tone.key))))
        bed.session.closeEditGroup()
        val posted = assertIs<AutomationNotice.HandedOver>(bed.notice())
        assertTrue(bed.session.automationNoticeShown(posted))
        runCurrent()
        val from = bed.t.mark()

        bed.session.turnAutomationOn(posted)
        runCurrent()

        assertEquals(true, bed.on(drive))
        assertEquals(true, bed.on(tone))
        assertEquals(turned, bed.distortion(), "the stored values are the hand's still: the curves play over them")
        assertEquals(listOf("setAutomation(0,effect,1,1,n=2)", "setAutomation(0,effect,1,2,n=2)"), bed.automationCalls(from), "the engine is given each curve")
        assertNull(bed.notice(), "switching on again says nothing")

        // One step of the history: one undo takes both back, and the step before it is the hand's move.
        bed.session.undo()
        assertEquals(false, bed.on(drive))
        assertEquals(false, bed.on(tone))
        assertEquals(turned, bed.distortion())
        bed.session.undo()
        assertEquals(true, bed.on(drive))
        assertEquals(true, bed.on(tone))
        assertEquals(DistortionSettings(), bed.distortion())
        assertFalse(bed.session.state.value.canUndo)
    }

    /** Spec FR-041 as clarified: the offer stands for as long as its message is shown, whatever was edited meanwhile. */
    @Test
    fun turnOnStillSwitchesOnAfterOtherEdits() = test(curves()) { bed ->
        assertNull(bed.session.edit(SetGain(drums, GainDb(-12f))))
        bed.session.closeEditGroup()
        val posted = assertIs<AutomationNotice.HandedOver>(bed.notice())
        assertTrue(bed.session.automationNoticeShown(posted))

        // Another fader, a point on another curve, and the same fader once more.
        assertNull(bed.session.edit(SetGain(AutomationProjects.keys, GainDb(-3f))))
        bed.session.closeEditGroup()
        assertNull(bed.session.edit(AddAutomationPoint(pan, Beats(2.0))))
        assertNull(bed.session.edit(SetGain(drums, GainDb(-9f))))
        bed.session.closeEditGroup()
        assertTrue(bed.step() > posted.step, "the history has moved on")

        bed.session.turnAutomationOn(posted)

        assertEquals(true, bed.on(volume))
        assertEquals(GainDb(-9f), bed.gain())
        bed.session.undo()
        assertEquals(false, bed.on(volume), "a step of its own: what was edited meanwhile stands")
        assertEquals(GainDb(-9f), bed.gain())
        assertEquals(3, bed.project().automation(pan)?.points?.size)
    }

    @Test
    fun turnOnLeavesASettingWhoseCurveIsGoneOrOnAgain() = test(curves()) { bed ->
        val preset = bed.distortion().copy(drive = 0.6f, toneHz = 3000f, mix = 0.4f)
        assertNull(bed.session.edit(SetEffectSettings(drive.rack, drive.effect, preset, moved = persistentSetOf(drive.key, tone.key, mix.key))))
        val posted = assertIs<AutomationNotice.HandedOver>(bed.notice())
        assertEquals(3, posted.targets.size)
        // Meanwhile the drive's curve is cleared and the tone's is switched on in its lane.
        assertNull(bed.session.edit(ClearAutomation(drive, Beats.Zero)))
        assertNull(bed.session.edit(SetAutomationOn(tone, on = true, at = Beats.Zero)))
        runCurrent()
        val step = bed.step()
        val from = bed.t.mark()

        bed.session.turnAutomationOn(posted)
        runCurrent()

        assertNull(bed.on(drive), "a curve that is gone is not made again")
        assertEquals(true, bed.on(tone))
        assertEquals(true, bed.on(mix))
        assertEquals(step + 1, bed.step(), "one edit: the mix's")
        val calls = bed.automationCalls(from)
        assertEquals(1, calls.size, "one curve for the engine: $calls")
        assertTrue(calls.single().startsWith("setAutomation(0,effect,1,") && calls.single().endsWith(",n=2)"), calls.single())

        // One undo takes back what "Turn on" did and nothing else.
        bed.session.undo()
        assertEquals(false, bed.on(mix))
        assertEquals(true, bed.on(tone), "the tone was switched on by a step of its own")
        assertNull(bed.on(drive))
    }

    @Test
    fun turnOnWithNothingLeftToSwitchOnIsNoStep() = test(curves()) { bed ->
        assertNull(bed.session.edit(SetGain(drums, GainDb(-12f))))
        bed.session.closeEditGroup()
        val posted = assertIs<AutomationNotice.HandedOver>(bed.notice())
        bed.session.turnAutomationOn(posted)
        assertEquals(true, bed.on(volume))
        val project = bed.project()
        val step = bed.step()

        bed.session.turnAutomationOn(posted)

        assertSame(project, bed.project(), "the curve is on again already")
        assertEquals(step, bed.step())
    }

    /**
     * A hand-over that waited, behind a message the screen in front was showing, while every one of its settings got
     * its automation back (an undo, the lane's switch) has nothing left to say or to offer: the screen that asks is
     * told not to show it, and it waits no longer. One with a setting that is still off is shown as it was posted.
     */
    @Test
    fun aHandOverWhoseSettingsAllFollowTheirCurvesAgainIsTakenDownUnshown() = test(curves()) { bed ->
        val turned = bed.distortion().copy(drive = 0.9f, toneHz = 2000f)
        assertNull(bed.session.edit(AdjustEffect(drive.rack, drive.effect, turned, moved = persistentSetOf(tone.key, drive.key))))
        bed.session.closeEditGroup()
        val both = assertIs<AutomationNotice.HandedOver>(bed.notice())
        // The tone's automation is switched on in its lane; the drive's is still off.
        assertNull(bed.session.edit(SetAutomationOn(tone, on = true, at = Beats.Zero)))
        assertSame(both, bed.notice(), "the case's own ground: the switch took the notice down")
        assertTrue(bed.session.automationNoticeShown(both), "a hand-over with a setting still off was not shown")
        assertNull(bed.notice())

        assertNull(bed.session.edit(SetGain(drums, GainDb(-12f))))
        bed.session.closeEditGroup()
        val posted = assertIs<AutomationNotice.HandedOver>(bed.notice())
        bed.session.undo()
        assertEquals(true, bed.on(volume))
        assertSame(posted, bed.notice(), "the case's own ground: the undo took the notice down")
        assertFalse(bed.session.automationNoticeShown(posted), "\"Automation off\" would be said of a setting whose automation is on")
        assertNull(bed.notice(), "a notice with nothing to say went on waiting")
    }

    // --- Undo (T094; spec FR-041: the change and the switching off are one undo step) -------------------------------------

    @Test
    fun oneUndoOfTheHandsMoveRestoresTheValueAndTheSwitchTogether() = test(curves()) { bed ->
        val stored = bed.gain()
        // A drag: three moves of the fader, the first of which switched the curve off.
        for (db in listOf(-3f, -6f, -12f)) assertNull(bed.session.edit(SetGain(drums, GainDb(db))))
        bed.session.closeEditGroup()
        assertEquals(GainDb(-12f), bed.gain())
        assertEquals(false, bed.on(volume))
        val posted = bed.notice()

        bed.session.undo()

        assertEquals(stored, bed.gain(), "the value")
        assertEquals(true, bed.on(volume), "and the switch, in the same step")
        assertFalse(bed.session.state.value.canUndo, "the drag and the switching off were one step")
        assertSame(posted, bed.notice(), "an undo says nothing of its own")

        bed.session.redo()
        assertEquals(GainDb(-12f), bed.gain())
        assertEquals(false, bed.on(volume), "redone, they come back together")
        assertSame(posted, bed.notice())
    }

    // --- "Clear automation" (T094; spec FR-044; contracts/document-and-session.md §7) --------------------------------------

    @Test
    fun aClearedCurveIsSaidWithTheStepOfItsRemovalAndOffersUndo() = test(curves()) { bed ->
        assertNull(bed.session.edit(ClearAutomation(volume, Beats.Zero)))

        val posted = assertIs<AutomationNotice.Cleared>(bed.notice())
        assertEquals(AutomationNotice.Cleared(volume, bed.step()), posted)
        assertEquals("Automation cleared", bed.words())
        assertEquals(AutomationCopy.undo, AutomationCopy.action(posted))
        assertNull(bed.on(volume))
    }

    @Test
    fun aCurveThatNobodyClearedIsNotSaidToBeCleared() = test(curves()) { bed ->
        // A setting without a curve has none to clear: the editor refuses.
        assertEquals(EditRejection.NoAutomation, bed.session.edit(ClearAutomation(AutomationTarget.TrackVolume(AutomationProjects.keys), Beats.Zero)))
        assertNull(bed.notice())

        // A curve whose last points are removed is gone as well, but "Clear automation" was not chosen.
        assertNull(bed.session.edit(RemoveAutomationPoints(pan, first = 0, count = 2, at = Beats.Zero)))
        assertNull(bed.on(pan))
        assertNull(bed.notice())
    }

    @Test
    fun aNoticeOfAnotherKindTakesThePlaceOfOneNotYetShown() = test(curves()) { bed ->
        assertNull(bed.session.edit(SetGain(drums, GainDb(-12f))))
        val handed = assertIs<AutomationNotice.HandedOver>(bed.notice())

        assertNull(bed.session.edit(ClearAutomation(pan, Beats.Zero)))
        val cleared = assertIs<AutomationNotice.Cleared>(bed.notice())
        assertFalse(bed.session.automationNoticeShown(handed), "the hand-over's notice waits no longer")
        assertTrue(bed.session.automationNoticeShown(cleared))
        assertNull(bed.notice())
    }

    /** [AutomationProjects.automated] with a curve on the distortion's Tone and Mix as well, both on. */
    private fun curves(): Project = AutomationProjects.automated().with(tone, 0.0 to 0.25f, 4.0 to 0.75f).with(mix, 0.0 to 1f, 4.0 to 0.5f)

    private companion object {
        const val RATE = 48_000
        const val SECONDS_PER_MINUTE = 60.0
    }
}
