package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Project
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.effect
import audio.tembra.ui.automation.AutomationCopy
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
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
 * The mix of [AutomationProjects.mix]: the distortion with its Drive, Tone and Mix is on the track "Drums", the delay
 * on "Bass".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutomationNoticeTest {

    private val dispatcher = StandardTestDispatcher()
    private val drive = AutomationProjects.drive
    private val tone = AutomationProjects.tone
    private val mix = AutomationTarget.EffectKnob(drive.rack, drive.effect, SettingKey("mix"))
    private val bassVolume = AutomationProjects.bassVolume

    private inner class Bed(val t: DrumsTestSession, val scope: TestScope) {
        val session get() = t.session
        fun project(): Project = checkNotNull(session.state.value.project)
        fun notice(): AutomationNotice? = session.state.value.automationNotice

        private fun at(beats: Double) {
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

    private fun test(block: suspend TestScope.(Bed) -> Unit) = runTest(dispatcher) {
        val project = AutomationProjects.mix()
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

    private companion object {
        const val RATE = 48_000
        const val SECONDS_PER_MINUTE = 60.0
    }
}
