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
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
        assertNear(-5.5f, bed.shown(volume, 3.5), "the working curve holds what was stepped to")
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

        assertEquals(AutomationNotice.CurveFull(volume), bed.notice())
        bed.pause()
        assertEquals(old, bed.curve(volume), "nothing of the stretch was written")
        assertFalse(bed.session.state.value.canUndo)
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

        /** One tick of the recording mirror, after which the session's state carries the count-in. */
        const val TAKE_STARTS_MS = 101L

        /** Where the crowded curve's points lie, far from every stretch of these tests. */
        const val FAR = 100.0
        const val SWEEP = 0.5f
        const val SWEEP_BEATS = 8.0

        /** A move every 64th of a beat: 128 a second at this tempo, more than any pointer sends. */
        const val MOVE_EVERY = 0.015625
    }
}
