package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.PanScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Project
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.effect
import audio.tembra.core.project.findTrack
import audio.tembra.engine.EngineCurveKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Recording a pass (feature 015, T064; contracts/document-and-session.md §6 and §8; spec FR-032 to FR-037, SC-004):
 * the session over the fake engine, a scripted transport and the test's dispatcher. What a hand does comes in as the
 * controls send it (`grip`, the setting's own edit, `release`); what the recorder made of it is read from the engine's
 * calls, the document, the history and the session's notice.
 *
 * The mix of [AutomationProjects]: the drums are track 0. In [AutomationProjects.automated] their volume runs from a
 * quarter of the fader's travel at beat 0 to three quarters at beat 8, and the distortion's drive from 0.2 of its
 * travel at beat 0 to 0.8 at beat 4. The tempo is 120, the scripted engine runs at 48 kHz: a beat is 24 000 frames.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutomationRecorderTest {

    private val dispatcher = StandardTestDispatcher()
    private val drums = AutomationProjects.drums
    private val volume = AutomationProjects.drumsVolume
    private val pan = AutomationProjects.drumsPan
    private val drive = AutomationProjects.drive
    private val tone = AutomationProjects.tone
    private var frame = 0L

    private inner class Bed(val t: DrumsTestSession, val scope: TestScope) {
        val session get() = t.session
        val engine get() = t.engine
        fun project(): Project = checkNotNull(session.state.value.project)
        fun curve(target: AutomationTarget): AutomationCurve? = project().automation(target)
        fun places(target: AutomationTarget): List<Double> = curve(target)?.points.orEmpty().map { it.beats.value }
        fun mark(): Int = engine.calls.size
        fun calls(from: Int): List<String> = engine.calls.drop(from)

        fun arm(vararg targets: AutomationTarget) {
            t.armed.state(project())
            t.armed.update { state -> targets.fold(state) { next, target -> next.arming(target, armed = true) } }
        }

        /** The scripted engine is rendering [beats]; [ahead] frames more have gone by since that block began, and the output is [latencyMs] late. */
        fun at(beats: Double, ahead: Long = 0, latencyMs: Int = 0) {
            val block = round(beats * SECONDS_PER_MINUTE / project().tempo.bpm * RATE).toLong()
            engine.nextTransport.sampleRate = RATE
            engine.nextTransport.positionFrames = block
            engine.nextTransport.positionBeats = beats
            engine.nextTransport.latencyNanos = latencyMs * NANOS_PER_MILLI
            engine.nextTransport.audiblePositionSeconds = (block + ahead).toDouble() / RATE - latencyMs / MILLIS_PER_SECOND
        }

        fun play(from: Double = 0.0) {
            at(from)
            session.play()
            scope.runCurrent()
            assertTrue(session.state.value.isPlaying, "the project plays")
        }

        fun pause() {
            session.pause()
            scope.runCurrent()
        }

        /** A fader's move to [db] while the engine renders [beats]. */
        fun gain(beats: Double, db: Float) {
            at(beats)
            assertNull(session.edit(SetGain(drums, GainDb(db))))
        }

        /** What the setting shows at [beats] while the project plays: the telemetry's reading, in the setting's unit. */
        fun shown(target: AutomationTarget, beats: Double): Float {
            at(beats)
            return checkNotNull(session.automationValues.valueOf(target)) { "$target follows nothing" }.read(++frame)
        }

        fun notice(): AutomationNotice? = session.state.value.automationNotice
    }

    private fun test(project: Project = AutomationProjects.automated(), block: suspend TestScope.(Bed) -> Unit) = runTest(dispatcher) {
        val t = DrumsTestSession(dispatcher, project)
        try {
            t.open(this, project)
            block(Bed(t, this))
        } finally {
            t.close()
        }
    }

    /** The engine's call for track [index] at [db], as the fake writes it. */
    private fun track(index: Int, db: Float): String = "setTrack($index,${round(GainDb.clamped(db).toLinear() * 1000) / 1000},true)"

    private fun AutomationCurve.at(beats: Double): Float = valueAt(Beats(beats), VolumeScale)

    private fun assertNear(expected: Float, actual: Float, what: String, within: Float = 0.01f) =
        assertTrue(abs(expected - actual) <= within, "$what: expected $expected, was $actual")

    private fun assertPlace(expected: Double, actual: Double, what: String) = assertTrue(abs(expected - actual) <= PLACE, "$what: expected $expected, was $actual")

    // --- Grip ----------------------------------------------------------------------------------------------------------

    @Test
    fun aGripBeginsAStretchWithTheValueOnShowAndTakesTheCurveFromTheEngine() = test { bed ->
        val before = bed.project()
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume)
        bed.play(from = 4.0)
        val from = bed.mark()

        bed.session.grip(volume)

        // The value the control shows first, by the setting's own setter; then the curve leaves: the hand drives the sound.
        assertEquals(listOf(track(0, old.at(4.0)), "setAutomation(0,volume,0,0,n=0)"), bed.calls(from))
        assertEquals(before, bed.project(), "nothing of a pass is in the document until it ends")
        assertFalse(bed.session.state.value.canUndo)
        assertNear(old.at(4.0), bed.shown(volume, 6.0), "a held setting shows the hand's value, wherever the playhead is")
    }

    @Test
    fun aGripOfASettingThatIsNotArmedOrWhileNothingPlaysBeginsNothing() = test { bed ->
        bed.play(from = 4.0)
        var from = bed.mark()
        bed.session.grip(volume)
        assertEquals(emptyList(), bed.calls(from), "not armed")
        bed.session.release(volume)
        bed.pause()

        bed.arm(volume)
        from = bed.mark()
        bed.session.grip(volume)
        bed.session.release(volume)
        assertEquals(emptyList(), bed.calls(from), "armed, and the project does not play")
        assertNull(bed.notice())
    }

    // --- A move ---------------------------------------------------------------------------------------------------------

    @Test
    fun aMoveOfAHeldSettingIsSentAtOnceAndNeverReachesTheEditor() = test { bed ->
        val before = bed.project()
        bed.arm(volume)
        bed.play(from = 4.0)
        bed.session.grip(volume)
        val from = bed.mark()

        bed.gain(4.5, -12f)
        bed.gain(4.6, -11f)

        assertEquals(listOf(track(0, -12f), track(0, -11f)), bed.calls(from), "the setter the edit would have called, at once")
        assertEquals(before, bed.project(), "the document is as it was")
        assertFalse(bed.session.state.value.canUndo, "and the history has no step")
        assertNear(-11f, bed.shown(volume, 5.0), "the control shows what the hand holds")
    }

    @Test
    fun whatElseAnEditChangesGoesOnToTheEditor() = test { bed ->
        bed.arm(drive)
        bed.play(from = 1.0)
        bed.session.grip(drive)
        val stored = (bed.project().effect(drive.rack, drive.effect)?.settings as DistortionSettings).drive

        // One edit moves the drive, which is being written, and the tone, which is not.
        bed.at(1.5)
        val edit = AdjustEffect(drive.rack, drive.effect, DistortionSettings(drive = 0.9f, toneHz = 2000f), moved = persistentSetOf(SettingKey("drive"), SettingKey("tone")))
        assertNull(bed.session.edit(edit))

        val now = bed.project().effect(drive.rack, drive.effect)?.settings as DistortionSettings
        assertEquals(2000f, now.toneHz, "the tone went to the document")
        assertEquals(stored, now.drive, "the drive did not")
        assertTrue(checkNotNull(bed.curve(drive)).on, "and its curve was not switched off by a hand: the hand is writing it")
        assertTrue(bed.session.state.value.canUndo, "the tone's change is a step")
    }

    @Test
    fun aMoveWhileTheProjectDoesNotPlayIsAnOrdinaryEditThatHandsTheSettingOver() = test { bed ->
        bed.arm(volume)

        assertNull(bed.session.edit(SetGain(drums, GainDb(-12f))))

        assertEquals(GainDb(-12f), bed.project().findTrack(drums)?.gainDb)
        assertFalse(checkNotNull(bed.curve(volume)).on, "a hand switched the curve off (FR-041)")
        assertTrue(bed.session.state.value.canUndo)
        assertTrue(bed.t.armed.isArmed(volume), "and the setting stays armed for the next pass")
    }

    // --- Steps with no grip ---------------------------------------------------------------------------------------------

    @Test
    fun aStepFromTheKeysBeginsAStretchAndEndsItHalfASecondAfterTheLast() = test { bed ->
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume)
        bed.play(from = 2.0)
        val from = bed.mark()

        bed.gain(2.0, -6f)
        assertEquals(listOf(track(0, old.at(2.0)), "setAutomation(0,volume,0,0,n=0)", track(0, -6f)), bed.calls(from), "the first step begins the stretch as a grip does")

        advanceTimeBy(400)
        bed.gain(2.8, -5.5f)
        advanceTimeBy(480)
        bed.at(3.76)
        runCurrent()
        assertTrue(bed.calls(from).none { it.startsWith("setAutomation(0,volume,0,0,n=") && !it.endsWith("n=0)") }, "480 ms after the last step the stretch is still open")

        advanceTimeBy(40)
        runCurrent()
        val sent = bed.calls(from).last { it.startsWith("setAutomation") }
        assertTrue(sent != "setAutomation(0,volume,0,0,n=0)", "half a second after the last step the stretch ended and its curve was sent: $sent")
        assertFalse(bed.session.state.value.canUndo, "the pass itself goes on until playback ends")
        // Half a decibel is less of the travel than thinning may take away, so the two steps are a line to where the
        // keys left the setting: what is written holds it to within SC-004's one percent, and the end itself exactly.
        assertNear(VolumeScale.travelOf(-5.5f), VolumeScale.travelOf(bed.shown(volume, 3.5)), "the working curve holds what was stepped to, as a part of the travel")
        assertNear(-5.5f, bed.shown(volume, 3.76), "where the run of steps ended")
    }

    // --- The playhead jumps ----------------------------------------------------------------------------------------------

    @Test
    fun aSeekEndsTheStretchWherePlaybackLeftWithoutAReturnAndBeginsANewOne() = test { bed ->
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume)
        bed.play(from = 2.0)
        bed.session.grip(volume)
        bed.gain(2.5, -12f)

        bed.at(3.0)
        bed.session.seek(Beats(5.0))
        runCurrent()
        bed.gain(5.5, -3f)
        bed.at(6.0)
        bed.session.release(volume)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        assertNear(-12f, curve.at(2.75), "the first stretch")
        assertTrue(bed.places(volume).any { abs(it - 3.0) <= PLACE }, "it ends where playback left: ${bed.places(volume)}")
        assertNear(old.at(4.0), curve.at(4.0), "with no return: what lies after plays as it did")
        assertTrue(bed.places(volume).any { abs(it - 5.0) <= PLACE }, "the second begins where playback went: ${bed.places(volume)}")
        assertNear(-12f, curve.at(5.2), "with the value the hand still held")
        assertNear(-3f, curve.at(5.9), "and goes on with its moves")
        assertTrue(bed.session.state.value.canUndo)
    }

    @Test
    fun aWrapOfTheRepeatIsSeenByTheWatchAndSplitsTheStretch() = test(AutomationProjects.mix()) { bed ->
        bed.arm(volume)
        bed.play(from = 7.0)
        bed.session.grip(volume)
        bed.gain(7.5, -12f)
        bed.at(7.9)
        advanceTimeBy(WATCH_MS)
        runCurrent()

        // The engine went back round: the place is earlier than the one the watch saw last.
        bed.at(4.0)
        advanceTimeBy(WATCH_MS)
        runCurrent()
        bed.gain(4.5, -3f)
        bed.at(5.0)
        bed.session.release(volume)
        bed.pause()

        val places = bed.places(volume)
        assertTrue(places.any { abs(it - 7.9) <= PLACE }, "the first stretch ends where playback was last seen: $places")
        assertTrue(places.any { abs(it - 4.0) <= PLACE }, "the second begins where it is now: $places")
        assertNear(-3f, checkNotNull(bed.curve(volume)).at(4.9), "and holds what was played after the wrap")
    }

    // --- Release ---------------------------------------------------------------------------------------------------------

    @Test
    fun aReleaseAddsTheReturnToTheCurveThatWasThereAndSendsTheWorkingCurve() = test { bed ->
        val before = bed.project()
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume)
        bed.play(from = 2.0)
        bed.session.grip(volume)
        bed.gain(2.5, -12f)
        bed.at(3.0)
        val from = bed.mark()

        bed.session.release(volume)

        val sent = bed.calls(from)
        assertEquals(1, sent.size, "one call, the working curve: $sent")
        assertTrue(sent.single().startsWith("setAutomation(0,volume,0,0,n=") && sent.single() != "setAutomation(0,volume,0,0,n=0)", sent.single())
        assertNotNull(bed.engine.automationOf(0, EngineCurveKind.Volume), "the engine follows it")
        assertEquals(before, bed.project(), "the working curve is never the document's")
        assertNear(-12f, bed.shown(volume, 2.9), "the control follows the working curve: what was played")
        assertNear(old.at(3.25), bed.shown(volume, 3.25), "back on the old curve a sixteenth note after the release (FR-033)")
        assertNear(old.at(6.0), bed.shown(volume, 6.0), "and on it from there")
        assertNear(old.at(1.0), bed.shown(volume, 1.0), "as before the stretch")
    }

    @Test
    fun withNothingAfterTheReleaseTheReleasedValueHolds() = test(AutomationProjects.mix()) { bed ->
        bed.arm(volume)
        bed.play(from = 2.0)
        bed.session.grip(volume)
        bed.gain(2.5, -12f)
        bed.at(3.0)
        bed.session.release(volume)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        assertTrue(curve.on)
        assertPlace(3.0, curve.points.last().beats.value, "the curve ends at the release")
        assertNear(-12f, curve.at(40.0), "and its last value holds")
        assertNear(0f, curve.at(1.0), "before the stretch the setting is where it stood")
    }

    // --- The end of the pass --------------------------------------------------------------------------------------------

    @Test
    fun theEndOfThePassIsOneStepThatDisarmsWhatItWroteAndSaysSo() = test { bed ->
        val old = checkNotNull(bed.curve(volume))
        val oldPan = checkNotNull(bed.curve(pan))
        bed.arm(volume, pan)
        bed.play(from = 2.0)
        bed.session.grip(volume)
        bed.gain(2.5, -12f)
        bed.at(3.0)
        bed.session.release(volume)
        val step = bed.session.state.value.historyStep

        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        assertNear(-12f, curve.at(2.9), "the pass is in the document")
        assertNear(old.at(6.0), curve.at(6.0), "around it the curve is the old one")
        assertEquals(step + 1, bed.session.state.value.historyStep, "as one step")
        assertFalse(bed.t.armed.isArmed(volume), "the written setting is armed no longer")
        assertTrue(bed.t.armed.isArmed(pan), "one that was armed and not touched stays armed")
        assertEquals(oldPan, bed.curve(pan), "and nothing was written to it")
        val notice = assertIs<AutomationNotice.Recorded>(bed.notice())
        assertEquals(listOf<AutomationTarget>(volume), notice.targets.toList())
        assertPlace(2.0, notice.from.value, "the notice's stretch begins at the grip")
        assertPlace(3.25, notice.to.value, "and ends with the return")
        assertEquals(step + 1, notice.step)

        assertNotNull(bed.session.undo())
        assertEquals(old, bed.curve(volume), "one undo removes the whole pass, the switch included")
        assertFalse(bed.session.state.value.canUndo)
    }

    @Test
    fun aPassThatEndsWithAHandStillOnTheControlIsWrittenAsAReleaseWritesIt() = test { bed ->
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume)
        bed.play(from = 2.0)
        bed.session.grip(volume)
        bed.gain(2.5, -12f)
        bed.at(3.0)

        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        assertNear(-12f, curve.at(2.9), "what was played")
        assertNear(old.at(3.25), curve.at(3.25), "and the return")
        assertIs<AutomationNotice.Recorded>(bed.notice())
        // The hand is still down and playback has ended: what it does now is an ordinary edit.
        assertNull(bed.session.edit(SetGain(drums, GainDb(-20f))))
        assertEquals(GainDb(-20f), bed.project().findTrack(drums)?.gainDb)
    }

    @Test
    fun aPassGoesOnWhileTheAppIsNotInFront() = test { bed ->
        val before = bed.project()
        bed.arm(volume)
        bed.play(from = 2.0)
        bed.session.grip(volume)

        // What the session hears when the app leaves the foreground: the save of `ON_STOP`. Playback goes on.
        bed.session.flushSave()
        runCurrent()
        bed.gain(2.5, -12f)

        assertTrue(bed.session.state.value.isPlaying)
        assertEquals(before, bed.project(), "the move was a recorded one: the stretch is still open (FR-036)")
        assertNull(bed.notice())
        assertFalse(bed.session.state.value.canUndo)
    }

    @Test
    fun aGripWithNoMoveWritesTheValueThatStood() = test(AutomationProjects.mix()) { bed ->
        bed.arm(volume)
        bed.play(from = 2.0)
        bed.session.grip(volume)
        bed.at(3.0)
        bed.session.release(volume)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        assertNear(0f, curve.at(2.5), "the value the fader stood at")
        assertIs<AutomationNotice.Recorded>(bed.notice())
    }

    // --- A count-in ------------------------------------------------------------------------------------------------------

    @Test
    fun aCountInDisarmsEverySetting() = test { bed ->
        bed.arm(volume, pan, drive)

        bed.session.arm(AutomationProjects.keys)
        runCurrent()
        bed.session.record()
        runCurrent()
        advanceTimeBy(TAKE_STARTS_MS)
        runCurrent()

        assertTrue(bed.session.state.value.recording.takeRunning, "a count-in runs")
        assertFalse(bed.t.armed.isArmed(volume))
        assertFalse(bed.t.armed.isArmed(pan))
        assertFalse(bed.t.armed.isArmed(drive))
    }

    // --- Disarmed, removed, closed ---------------------------------------------------------------------------------------

    @Test
    fun aDisarmedSettingDropsItsOpenStretchUnwrittenAndKeepsItsFinishedOnes() = test { bed ->
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume)
        bed.play(from = 1.0)
        // A finished stretch.
        bed.session.grip(volume)
        bed.gain(1.2, -12f)
        bed.at(1.5)
        bed.session.release(volume)
        // And an open one.
        bed.at(4.0)
        bed.session.grip(volume)
        bed.gain(4.5, -30f)
        val from = bed.mark()

        bed.t.armed.update { it.arming(volume, armed = false) }
        bed.at(4.6)
        advanceTimeBy(WATCH_MS)
        runCurrent()

        assertTrue(bed.calls(from).any { it.startsWith("setAutomation(0,volume,0,0,n=") && !it.endsWith("n=0)") }, "the setting follows its curve again: ${bed.calls(from)}")
        bed.gain(4.8, -40f) // no longer a recorded move: an ordinary edit, which hands the setting over
        assertEquals(GainDb(-40f), bed.project().findTrack(drums)?.gainDb)

        bed.pause()
        val curve = checkNotNull(bed.curve(volume))
        assertNear(-12f, curve.at(1.4), "the finished stretch was committed")
        assertTrue(bed.places(volume).none { it > 4.0 - PLACE && it < 5.0 }, "the open one was not: ${bed.places(volume)}")
        assertNear(old.at(4.5), curve.at(4.5), "there the curve is the old one")
    }

    @Test
    fun aRemovedEffectOrTrackDropsAnOpenStretchUnwritten() = test { bed ->
        bed.arm(drive, volume)
        bed.play(from = 1.0)
        bed.session.grip(drive)
        bed.at(1.5)
        assertNull(bed.session.edit(AdjustEffect(drive.rack, drive.effect, DistortionSettings(drive = 0.9f), moved = persistentSetOf(SettingKey("drive")))))
        bed.session.grip(volume)
        bed.gain(1.6, -12f)
        val step = bed.session.state.value.historyStep

        assertNull(bed.session.edit(RemoveEffect(drive.rack, drive.effect)))
        assertNull(bed.session.edit(DeleteTrack(drums)))
        bed.at(2.0)
        bed.pause()

        assertEquals(step + 2, bed.session.state.value.historyStep, "the two removals are the only steps")
        assertNull(bed.notice(), "nothing was written, nothing is said")
        assertNull(bed.project().findTrack(drums))
    }

    @Test
    fun closingTheLaneDisarmsNothingAndEndsNoStretch() = test { bed ->
        val before = bed.project()
        bed.t.armed.state(before)
        bed.t.armed.update { it.opened(AutomationProjects.drumsRack).arming(volume, armed = true) }
        bed.play(from = 2.0)
        bed.session.grip(volume)

        bed.t.armed.update { it.closed(AutomationProjects.drumsRack) }
        bed.at(2.2)
        advanceTimeBy(WATCH_MS)
        runCurrent()
        bed.gain(2.5, -12f)

        assertTrue(bed.t.armed.isArmed(volume), "FR-031")
        assertEquals(before, bed.project(), "the move was still a recorded one")
    }

    // --- Several settings (FR-037) ----------------------------------------------------------------------------------------

    @Test
    fun twoArmedSettingsMovedByOneEditAreBothWritten() = test(AutomationProjects.mix()) { bed ->
        bed.arm(drive, tone)
        bed.play(from = 1.0)

        bed.at(1.0)
        assertNull(bed.session.edit(AdjustEffect(drive.rack, drive.effect, DistortionSettings(drive = 0.9f, toneHz = 2000f), moved = persistentSetOf(SettingKey("drive"), SettingKey("tone")))))
        assertFalse(bed.session.state.value.canUndo, "both moves were recorded ones: nothing reached the editor")
        bed.at(2.0)
        bed.pause()

        assertNear(0.9f, checkNotNull(bed.curve(drive)).valueAt(Beats(1.5), checkNotNull(bed.project().scale(drive))), "the drive's curve")
        assertNear(2000f, checkNotNull(bed.curve(tone)).valueAt(Beats(1.5), checkNotNull(bed.project().scale(tone))), "the tone's curve", within = 1f)
        val notice = assertIs<AutomationNotice.Recorded>(bed.notice())
        assertEquals(listOf<AutomationTarget>(drive, tone), notice.targets.toList())
    }

    @Test
    fun twoControlsHeldAtOnceEachHaveTheirOwnStretch() = test(AutomationProjects.mix()) { bed ->
        bed.arm(volume, pan)
        bed.play(from = 2.0)
        bed.session.grip(volume)
        bed.at(2.5)
        bed.session.grip(pan)
        bed.gain(2.6, -12f)
        bed.at(2.7)
        assertNull(bed.session.edit(SetPan(drums, Pan(40))))
        bed.at(3.0)
        bed.session.release(volume)
        bed.at(4.0)
        bed.session.release(pan)
        bed.pause()

        val volumes = bed.places(volume)
        val pans = bed.places(pan)
        assertPlace(2.0, volumes.first(), "the volume's stretch begins at its grip")
        assertPlace(3.0, volumes.last(), "and ends at its release")
        assertPlace(2.5, pans.first(), "the pan's begins at its own")
        assertPlace(4.0, pans.last(), "and ends at its own")
        assertNear(40f, checkNotNull(bed.curve(pan)).valueAt(Beats(3.5), PanScale), "the pan that was played")
        assertEquals(2, assertIs<AutomationNotice.Recorded>(bed.notice()).targets.size)
    }

    // --- A full curve (rule 6) ---------------------------------------------------------------------------------------------

    private fun crowded(points: Int): Project {
        val far = (0 until points).map { AutomationPoint(Beats(FAR + it * 0.01), 0f) }.toPersistentList()
        return AutomationProjects.mix().withAutomation(volume, AutomationCurve(on = true, points = far))
    }

    @Test
    fun aCurveWhosePointsElsewhereAlreadyFillItIsLeftUnwrittenWithItsNotice() = test(crowded(AutomationCurve.MAX_POINTS)) { bed ->
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume)
        bed.play(from = 2.0)
        bed.session.grip(volume)
        bed.gain(2.5, -12f)
        bed.at(3.0)
        bed.session.release(volume)

        val first = assertIs<AutomationNotice.CurveFull>(bed.notice())
        assertEquals(volume, first.target)

        // A second stretch that finds no room is another notice, for a screen that is still showing the first.
        bed.session.grip(volume)
        bed.gain(3.5, -9f)
        bed.at(4.0)
        bed.session.release(volume)
        val second = assertIs<AutomationNotice.CurveFull>(bed.notice())
        assertEquals(volume, second.target)
        assertNotEquals(first, second, "two full curves' notices in a row read as one")

        bed.pause()
        assertEquals(old, bed.curve(volume), "nothing of the stretch was written")
        assertFalse(bed.session.state.value.canUndo)
    }

    @Test
    fun aPassThatWroteOneSettingAndFoundAnothersCurveFullSaysTheFullOne() = test(crowded(AutomationCurve.MAX_POINTS)) { bed ->
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume, pan)
        bed.play(from = 2.0)
        bed.session.grip(volume)
        bed.session.grip(pan)
        bed.gain(2.5, -12f)
        bed.at(2.5)
        assertNull(bed.session.edit(SetPan(drums, Pan(40))))
        bed.at(3.0)

        // Both stretches are open when playback pauses: the pan's is written, the volume's finds no room.
        bed.pause()

        assertEquals(old, bed.curve(volume), "nothing of the volume's stretch was written")
        assertNotNull(bed.curve(pan), "the pan's stretch was not written")
        assertTrue(bed.session.state.value.canUndo, "the pass is a step")
        // One notice waits at a time: what was left unwritten is the one that must be said.
        val notice = assertIs<AutomationNotice.CurveFull>(bed.notice(), "the pass's own notice took the place of the full curve's")
        assertEquals(volume, notice.target)
        assertFalse(bed.t.armed.isArmed(pan), "the written setting was not disarmed")
    }

    // --- A hand that was down before the project played (FR-032) -------------------------------------------------------

    @Test
    fun aHandThatWentDownBeforePlaybackHoldsTheStretchItsFirstMoveBegins() = test { bed ->
        val old = checkNotNull(bed.curve(volume))
        assertTrue(abs(old.at(5.9) - HELD_DB) > 3f, "the test's own ground: at 5.9 the old curve is far from the value the hand holds")
        bed.arm(volume)
        // The finger rests on the armed fader, then Play is pressed.
        bed.session.grip(volume)
        bed.play(from = 4.0)
        val from = bed.mark()
        bed.gain(4.5, HELD_DB)

        // The hand rests longer than a run of steps lasts: the stretch is its own and stays open under it.
        bed.at(5.5)
        advanceTimeBy(HALF_SECOND_AND_MORE)
        runCurrent()
        assertTrue(bed.calls(from).none { it.isACurveOf(VOLUME_OF_DRUMS) }, "the stretch ended under a hand that still holds it: ${bed.calls(from)}")
        assertNear(HELD_DB, bed.shown(volume, 5.9), "the setting went back to its curve under a hand that still holds it")
        bed.gain(6.0, -6f)
        bed.at(6.5)
        bed.session.release(volume)
        bed.pause()

        // One stretch from the first move to the release: the value stood between the two moves, with no return between them.
        val curve = checkNotNull(bed.curve(volume))
        assertNear(HELD_DB, curve.at(5.9), "the value the hand held between its two moves")
        assertNear(-6f, curve.at(6.4), "the value of the second move")
    }

    @Test
    fun aHandThatStaysDownOverAPauseStillHoldsWhatItMovesInTheNextPass() = test { bed ->
        val old = checkNotNull(bed.curve(volume))
        assertTrue(abs(old.at(5.9) - HELD_DB) > 3f, "the test's own ground: at 5.9 the old curve is far from the value the hand holds")
        bed.arm(volume, pan)
        bed.session.grip(volume)
        bed.play(from = 1.0)
        // Another setting is written and the pass ends with the finger still on the fader, which it has not moved.
        bed.at(1.5)
        assertNull(bed.session.edit(SetPan(drums, Pan(40))))
        bed.pause()

        bed.play(from = 4.0)
        val from = bed.mark()
        bed.gain(4.5, HELD_DB)
        bed.at(5.5)
        advanceTimeBy(HALF_SECOND_AND_MORE)
        runCurrent()
        assertTrue(bed.calls(from).none { it.isACurveOf(VOLUME_OF_DRUMS) }, "the stretch ended under a hand that still holds it: ${bed.calls(from)}")
        assertNear(HELD_DB, bed.shown(volume, 5.9), "the setting went back to its curve under a hand that still holds it")
        bed.session.release(volume)
        bed.pause()
    }

    /** True for the engine's call that gives the setting [of] a curve with points: what the end of a stretch sends. */
    private fun String.isACurveOf(of: String): Boolean = startsWith("setAutomation($of,n=") && !endsWith("n=0)")

    // --- A seek that the engine has not made yet (FR-037) ---------------------------------------------------------------

    @Test
    fun aReleaseWhileASeekBackIsOnItsWayEndsTheStretchWhereTheSeekGoes() = test { bed ->
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume)
        bed.play(from = 6.0)
        bed.session.grip(volume)
        bed.gain(6.5, -12f)
        bed.at(7.0)

        // Back to beat 2; the hand lets go before the engine has been handed the seek, the transport still at 7.
        bed.session.seek(Beats(2.0))
        bed.session.release(volume)
        runCurrent()
        bed.at(2.5)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        // Between the two places nothing was played with the hand on: the curve there is the one that was.
        for (beats in listOf(3.0, 4.0, 5.0, 5.9)) assertNear(old.at(beats), curve.at(beats), "the curve at $beats, which the pass never played")
        assertNear(-12f, curve.at(6.9), "what was written before the seek")
    }

    @Test
    fun aMoveBeforeTheEngineHasTakenASeekBackIsWrittenWhereTheSeekGoes() = test { bed ->
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume)
        bed.play(from = 6.0)
        bed.session.grip(volume)
        bed.gain(6.5, -12f)
        bed.at(7.0)

        // The engine has been handed the seek and its callback has not taken it: the transport reads on from 7.
        bed.session.seek(Beats(2.0))
        runCurrent()
        bed.gain(7.01, -9f)
        // Now it has: the transport reads the new place, and the next move is written there.
        bed.gain(2.5, -6f)
        bed.at(3.0)
        bed.session.release(volume)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        assertNear(-6f, curve.at(2.9), "the move made at the new place")
        for (beats in listOf(4.0, 5.0, 5.9)) assertNear(old.at(beats), curve.at(beats), "the curve at $beats, which the pass never played")
        assertNear(-12f, curve.at(6.9), "what was written before the seek")
    }

    @Test
    fun aGripWhileASeekIsOnItsWayBeginsWhereTheSeekGoes() = test { bed ->
        val old = checkNotNull(bed.curve(volume))
        bed.arm(volume)
        bed.play(from = 2.0)
        bed.at(2.5)

        // Ahead to beat 6 with nothing held; the hand comes down before the transport reads the new place.
        bed.session.seek(Beats(6.0))
        runCurrent()
        bed.session.grip(volume)
        bed.gain(2.51, -12f)
        bed.gain(6.5, -9f)
        bed.at(7.0)
        bed.session.release(volume)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        for (beats in listOf(3.0, 4.0, 5.0, 5.9)) assertNear(old.at(beats), curve.at(beats), "the curve at $beats, which the pass never played")
        assertNear(-9f, curve.at(6.9), "the move made at the new place")
    }

    @Test
    fun aCurveThatWouldPassItsLimitIsThinnedFurtherUntilItFits() = test(crowded(AutomationCurve.MAX_POINTS - 10)) { bed ->
        bed.arm(volume)
        bed.play(from = 2.0)
        bed.session.grip(volume)
        // A zigzag of forty moves in one bar: more points than the ten that are left, at any ordinary tolerance.
        for (step in 1..40) bed.gain(2.0 + step * 0.05, if (step % 2 == 0) -3f else -9f)
        bed.at(4.1)
        bed.session.release(volume)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        assertTrue(curve.points.size <= AutomationCurve.MAX_POINTS, "${curve.points.size} points")
        assertTrue(bed.places(volume).any { it < FAR - 1.0 }, "and the stretch is in it")
        assertIs<AutomationNotice.Recorded>(bed.notice())
    }

    // --- SC-004 and the place (§8) -------------------------------------------------------------------------------------

    /**
     * A calm bar beside a busy one (spec SC-004; the Phase 4 review's fifth doubt). The second bar's moves take more
     * than sixteen points, so that bar is thinned again by itself and keeps its own first and last moves; the lines
     * that reach those two from the bars either side are then others than the first thinning measured. The calm bars
     * must still lie within 1 % of the travel of what was played, and the busy one holds its sixteen points.
     */
    @Test
    fun aCalmBarBesideABusyOneIsStillWrittenWithinOnePercent() = test(AutomationProjects.mix()) { bed ->
        bed.arm(volume)
        bed.play(from = 0.0)
        bed.session.grip(volume)
        for (move in 1..THREE_BARS_OF_MOVES) {
            val beats = move * MOVE_EVERY
            bed.gain(beats, VolumeScale.valueAt(handBesideABusyBar(beats)))
        }
        bed.at(THREE_BARS_OF_MOVES * MOVE_EVERY)
        bed.session.release(volume)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        val busy = bed.places(volume).count { it >= BUSY_FROM && it < BUSY_TO }
        assertTrue(busy in 3..AutomationRecorder.MOST_IN_A_BAR, "the busy bar keeps sixteen points at most, and more than its two ends: kept $busy")
        for (move in 1..THREE_BARS_OF_MOVES) {
            val beats = move * MOVE_EVERY
            if (beats >= BUSY_FROM && beats < BUSY_TO) continue
            val travel = VolumeScale.travelOf(curve.at(beats))
            val hand = handBesideABusyBar(beats)
            assertTrue(abs(travel - hand) <= 0.01f, "at beat $beats, in a calm bar, the curve is at $travel of the travel and the hand was at $hand")
        }
    }

    /**
     * Where the hand holds the fader at [beats], as a part of its travel: a slow swing through the first and the third
     * bar, and through the second a ripple four times a beat over the way from the one to the other. The figures are a
     * case in which, before the neighbouring lines were thinned again, the first bar left the hand by 1.4 % of the travel.
     */
    private fun handBesideABusyBar(beats: Double): Float {
        fun swing(at: Double): Double = 0.5 + SWING * sin(2 * PI * at / SWING_BEATS + SWING_PHASE)
        if (beats < BUSY_FROM || beats >= BUSY_TO) return swing(beats).toFloat()
        val into = beats - BUSY_FROM
        val part = into / (BUSY_TO - BUSY_FROM)
        val turns = into / RIPPLE_BEATS
        val ripple = abs(2 * (turns - floor(turns + 0.5))) // from 0 to 1 and back, once every RIPPLE_BEATS
        return (swing(BUSY_FROM) + (swing(BUSY_TO) - swing(BUSY_FROM)) * part + RIPPLE * ripple * sin(PI * part).pow(0.25)).toFloat()
    }

    @Test
    fun aSteadySweepOverTwoBarsIsWrittenWithinOnePercentInAFewPoints() = test(AutomationProjects.mix()) { bed ->
        val top = VolumeScale.travelOf(0f)
        fun travelAt(beats: Double): Float = top - SWEEP * (beats / SWEEP_BEATS).toFloat()
        bed.arm(volume)
        bed.play(from = 0.0)
        bed.session.grip(volume)
        var beats = MOVE_EVERY
        while (beats <= SWEEP_BEATS) {
            bed.gain(beats, VolumeScale.valueAt(travelAt(beats)))
            beats += MOVE_EVERY
        }
        bed.at(SWEEP_BEATS)
        bed.session.release(volume)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        assertTrue(curve.points.size in 2..8, "a steady two-bar sweep keeps two to eight points, kept ${curve.points.size}")
        var probe = 0.0
        while (probe <= SWEEP_BEATS) {
            val travel = VolumeScale.travelOf(curve.at(probe))
            assertTrue(abs(travel - travelAt(probe)) <= 0.01f, "at beat $probe the curve is at $travel of the travel, the hand was at ${travelAt(probe)}")
            probe += 0.03125
        }
    }

    @Test
    fun aSlowRideWhoseMovesComeFurtherApartThanAValueStandsIsALineNotStairs() = test(AutomationProjects.mix()) { bed ->
        // A fade by hand over four bars: a move every eighth of a beat (62 ms, longer than the recorder takes a value
        // to have stood), each 0.4 % of the travel. Found on the Pixel 6 Pro, where five seconds of a slow ride kept
        // 25 points: every move was written as the value that stood and the one it changed to, two points at one
        // place, and thinning kept them all.
        val top = VolumeScale.travelOf(0f)
        fun travelAt(beats: Double): Float = top - SWEEP * (beats / SLOW_BEATS).toFloat()
        bed.arm(volume)
        bed.play(from = 0.0)
        bed.session.grip(volume)
        var beats = SLOW_MOVE_EVERY
        while (beats <= SLOW_BEATS) {
            bed.gain(beats, VolumeScale.valueAt(travelAt(beats)))
            beats += SLOW_MOVE_EVERY
        }
        bed.at(SLOW_BEATS)
        bed.session.release(volume)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        assertTrue(curve.points.size in 2..8, "a steady four-bar fade keeps two to eight points, kept ${curve.points.size}")
        var probe = SLOW_MOVE_EVERY
        while (probe <= SLOW_BEATS) {
            val travel = VolumeScale.travelOf(curve.at(probe))
            assertTrue(abs(travel - travelAt(probe)) <= 0.01f, "at beat $probe the curve is at $travel of the travel, the hand was put at ${travelAt(probe)}")
            probe += SLOW_MOVE_EVERY
        }
    }

    @Test
    fun aValueThatStoodAndThenJumpedIsWrittenAsItStoodAndJumped() = test(AutomationProjects.mix()) { bed ->
        bed.arm(volume)
        bed.play(from = 0.0)
        bed.session.grip(volume)
        // Two beats with the hand at rest, then one move far down, then at rest again.
        bed.gain(2.0, HELD_DB)
        bed.at(4.0)
        bed.session.release(volume)
        bed.pause()

        val curve = checkNotNull(bed.curve(volume))
        assertNear(0f, curve.at(1.99), "what stood until the move")
        assertNear(HELD_DB, curve.at(2.01), "what the move jumped to")
        assertEquals(2, curve.points.count { abs(it.beats.value - 2.0) <= PLACE }, "the jump keeps its two points at one place: ${curve.points}")
    }

    @Test
    fun aMoveIsWrittenAtTheFrameTheEngineIsRenderingHeldToOneBlockAhead() = test(AutomationProjects.mix()) { bed ->
        bed.arm(volume)
        bed.play(from = 2.0)
        // The output is 100 ms late: what is heard now was rendered 0.2 beats ago, and a move belongs where the engine is.
        bed.at(2.0, latencyMs = 100)
        bed.session.grip(volume)
        // A block began at beat 3 and 1 200 frames have gone by since: the move is written a twentieth of a beat on.
        bed.at(3.0, ahead = 1_200, latencyMs = 100)
        assertNull(bed.session.edit(SetGain(drums, GainDb(-12f))))
        // A reading that claims more than a block since the block began is held to one block (4 096 frames).
        bed.at(4.0, ahead = 20_000, latencyMs = 100)
        bed.session.release(volume)
        bed.pause()

        val places = bed.places(volume)
        assertPlace(2.0, places.first(), "the grip, at the engine's place and not the audible one")
        assertTrue(places.any { abs(it - 3.05) <= PLACE }, "the move, 1 200 frames into its block: $places")
        assertPlace(4.0 + 4096.0 / FRAMES_PER_BEAT, places.last(), "the release, one block ahead at most")
    }

    // --- The watch (rule 5) ---------------------------------------------------------------------------------------------

    // --- What the lane draws of an open stretch (spec FR-035) ---------------------------------------------------------------

    @Test
    fun theLaneIsGivenTheOpenStretchUpToThePlaceBeingPlayed() = test { bed ->
        bed.arm(volume)
        val source = bed.session.writing(volume)
        assertEquals(0, source.count(++frame), "nothing before a hand is on the control")
        bed.play(from = 2.0)
        assertEquals(0, source.count(++frame), "nor while the project plays untouched")

        bed.session.grip(volume)
        bed.gain(2.5, -12f)
        val taken = source.count(++frame)
        assertTrue(taken >= 2, "the touch and the move: $taken")
        assertPlace(2.0, source.beatsAt(0), "the stretch begins at the touch")
        assertPlace(2.5, source.beatsAt(taken - 1), "and ends at the last move while the project is still there")
        assertNear(VolumeScale.travelOf(-12f), source.travelAt(taken - 1), "the moved value, as travel")

        // The hand is still and the project plays on: the stretch reaches the place being played, at the value held.
        bed.at(3.0)
        assertEquals(taken + 1, source.count(++frame))
        assertPlace(3.0, source.beatsAt(taken), "the place being played")
        assertEquals(source.travelAt(taken - 1), source.travelAt(taken), "at the value the hand holds")
        assertPlace(2.5, source.beatsAt(taken - 1), "what was taken is as it was")

        // One reading of the transport for each frame: a second lane that asks in the same frame is given the same place.
        bed.at(3.5)
        assertEquals(taken + 1, source.count(frame))
        assertPlace(3.0, source.beatsAt(taken), "the same frame")
        assertEquals(taken + 1, source.count(++frame))
        assertPlace(3.5, source.beatsAt(taken), "the next frame")

        bed.session.release(volume)
        assertEquals(0, source.count(++frame), "a released stretch is the working curve's, no longer the source's")
        bed.pause()
    }

    @Test
    fun whileASeekSettlesTheOpenStretchEndsAtItsLastSample() = test { bed ->
        bed.arm(volume)
        val source = bed.session.writing(volume)
        bed.play(from = 5.0)
        bed.session.grip(volume)
        bed.gain(5.5, -12f)

        // Back to beat 2 while the transport still reads the place playback left: nothing is drawn from 2 on to 6.
        bed.at(6.0)
        bed.session.seek(Beats(2.0))
        val taken = source.count(++frame)
        assertTrue(taken >= 1, "the held control began a new stretch: $taken")
        assertPlace(2.0, source.beatsAt(0), "where playback went")
        assertPlace(2.0, source.beatsAt(taken - 1), "and no further until the seek has landed")

        runCurrent()
        bed.session.release(volume)
        bed.pause()
    }

    @Test
    fun theTransportIsWatchedOnlyWhileAStretchIsOpen() = test { bed ->
        bed.arm(volume)
        bed.play(from = 2.0)
        var reads = bed.engine.readTransportCount
        advanceTimeBy(10 * WATCH_MS)
        runCurrent()
        assertEquals(reads, bed.engine.readTransportCount, "armed and playing, with no hand on the control: nothing watches")

        bed.session.grip(volume)
        reads = bed.engine.readTransportCount
        advanceTimeBy(10 * WATCH_MS)
        runCurrent()
        assertTrue(bed.engine.readTransportCount >= reads + 9, "an open stretch is watched once a frame: ${bed.engine.readTransportCount - reads} reads in ten")

        bed.at(3.0)
        bed.session.release(volume)
        reads = bed.engine.readTransportCount
        advanceTimeBy(10 * WATCH_MS)
        runCurrent()
        assertEquals(reads, bed.engine.readTransportCount, "after the last release nothing watches")
    }

    private companion object {
        const val RATE = 48_000
        const val FRAMES_PER_BEAT = 24_000.0
        const val SECONDS_PER_MINUTE = 60.0
        const val NANOS_PER_MILLI = 1_000_000L
        const val MILLIS_PER_SECOND = 1000.0

        /** What a place may be off by: a rounding of a beat to a frame and back. */
        const val PLACE = 1e-3
        const val WATCH_MS = AutomationRecorder.WATCH_INTERVAL_MS

        /** Longer than a run of steps is waited for: a stretch that is nobody's hand's has ended by then. */
        const val HALF_SECOND_AND_MORE = 600L

        /** A value a hand holds the drums' fader at, far under the curve of [AutomationProjects.automated] wherever these cases read it. */
        const val HELD_DB = -40f

        /** The drums' volume as the fake engine names it in a `setAutomation` call: the track, the parameter, the rack and the slot. */
        const val VOLUME_OF_DRUMS = "0,volume,0,0"

        /** One tick of the recording mirror, after which the session's state carries the count-in. */
        const val TAKE_STARTS_MS = 101L

        /** Where the crowded curve's points lie, far from every stretch of these tests. */
        const val FAR = 100.0
        const val SWEEP = 0.5f
        const val SWEEP_BEATS = 8.0

        /** A slow fade: four bars, a move every eighth of a beat, further apart than the recorder's 40 ms at this tempo. */
        const val SLOW_BEATS = 16.0
        const val SLOW_MOVE_EVERY = 0.125

        /** A move every 64th of a beat: 128 a second at this tempo, more than any pointer sends. */
        const val MOVE_EVERY = 0.015625

        /** Three bars of four beats of such moves, the second bar the busy one. */
        const val THREE_BARS_OF_MOVES = 768
        const val BUSY_FROM = 4.0
        const val BUSY_TO = 8.0

        /** The hand's slow swing and the busy bar's ripple ([handBesideABusyBar]), as parts of the travel and in beats. */
        const val SWING = 0.09067451933704918
        const val SWING_BEATS = 6.466162245114019
        const val SWING_PHASE = 3.6733301758082724
        const val RIPPLE = 0.04046674518604952
        const val RIPPLE_BEATS = 0.25
    }
}
