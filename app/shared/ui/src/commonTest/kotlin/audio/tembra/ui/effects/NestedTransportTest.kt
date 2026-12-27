package audio.tembra.ui.effects

import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.automation
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.Beats
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.PlaybackState
import audio.tembra.ui.automation.AutomationMark
import audio.tembra.ui.automation.ControlAutomationUi
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.transport.TransportUiState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.math.round
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The bar of a screen nested above the Timeline and the master volume's automation (feature 015, spec FR-008, FR-039,
 * FR-041; contracts/automation-ui.md §10; contracts/document-and-session.md §5 rule 6). Given the application's
 * automation store, the bar's state carries what its slider needs for its mark and its menu, the volume on show is the
 * curve's at the playhead, and where the listener is while the project plays, and a report of the volume on show is no
 * edit, while any other is one, the stored volume too. While the volume is armed and the project plays every report is
 * the pass's. Without the store the bar is what it was before: the stored volume, nothing of automation, and every
 * report an edit.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NestedTransportTest {

    private val dispatcher = StandardTestDispatcher()
    private val bed = RackTestSession(dispatcher)
    private val session = bed.session
    private val master = AutomationTarget.MasterVolume

    /** The bar of a screen that offers the master volume's automation, and one that offers none, over the same session. */
    private val transport = NestedTransport(session, bed.scope, automation = bed.automation)
    private val plain = NestedTransport(session, bed.scope)

    @AfterTest
    fun tearDown() = bed.close()

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        bed.open(this)
        try {
            block()
        } finally {
            bed.close()
        }
    }

    private fun project() = checkNotNull(session.state.value.project)

    /** Whether the master volume has its curve and follows it. */
    private fun follows(): Boolean = checkNotNull(project().automation(master)) { "the master volume has no curve" }.on

    /** The master volume on a curve that falls from where it rests at the start, 80 %, to 40 % at beat 4. */
    private fun TestScope.masterOnAFallingCurve() {
        session.edit(AddAutomationPoint(master, Beats(0.0)))
        session.edit(AddAutomationPoint(master, Beats(4.0)))
        session.edit(MoveAutomationPoints(master, 1, persistentListOf(AutomationPoint(Beats(4.0), 40f))))
        session.closeEditGroup()
        runCurrent()
    }

    /** Every notice about automation the session posts from here on, in order, as the screen in front is handed them. */
    private fun TestScope.notices(): List<AutomationNotice> {
        val received = mutableListOf<AutomationNotice>()
        backgroundScope.launch { session.state.map { it.automationNotice }.distinctUntilChanged().filterNotNull().collect { received += it } }
        runCurrent()
        return received
    }

    /** The scripted engine is rendering [beats]. */
    private fun at(beats: Double) {
        val bpm = project().tempo.bpm
        val frames = round(beats * 60.0 / bpm * SAMPLE_RATE).toLong()
        bed.engine.nextTransport.sampleRate = SAMPLE_RATE
        bed.engine.nextTransport.positionFrames = frames
        bed.engine.nextTransport.positionBeats = beats
        bed.engine.nextTransport.audiblePositionSeconds = frames.toDouble() / SAMPLE_RATE
    }

    @Test
    fun givenTheStoreTheBarCarriesTheMasterVolumesAutomationAndWithoutItNone() = test {
        assertEquals(ControlAutomationUi(master), transport.current.master)
        assertNull(plain.current.master, "a bar that was given no store offers the master volume's automation")

        masterOnAFallingCurve()
        assertEquals(ControlAutomationUi(master, mark = AutomationMark.On, hasCurve = true, on = true), transport.current.master)
        bed.automation.state(project())
        bed.automation.update { it.arming(master, true) }
        assertEquals(ControlAutomationUi(master, mark = AutomationMark.On, armed = true, hasCurve = true, on = true), transport.current.master)
        assertNull(plain.current.master)
    }

    @Test
    fun withoutAProjectTheBarCarriesNoAutomation() {
        assertNull(transport.current.master)
        assertEquals(TransportUiState().masterVolume, transport.current.masterVolume)
    }

    /** A setting armed on another screen changes nothing of the session: the store's own state maps the bar again. */
    @Test
    fun aMasterVolumeArmedOnAnotherScreenMapsTheBarAgain() = test {
        val seen = mutableListOf<TransportUiState>()
        backgroundScope.launch { transport.state.collect { seen += it } }
        runCurrent()
        assertEquals(false, seen.last().master?.armed)

        bed.automation.state(project())
        bed.automation.update { it.arming(master, true) }
        runCurrent()
        assertEquals(true, seen.last().master?.armed, "the bar did not follow the store")
    }

    @Test
    fun theVolumeOnShowIsTheCurvesAtThePlayheadAndTheStoredOneOnABarWithoutTheStore() = test {
        masterOnAFallingCurve()
        session.seek(Beats(2.0))
        runCurrent()
        assertEquals(60, transport.current.masterVolume, "halfway down the curve the bar does not show 60 %")
        assertEquals(80, plain.current.masterVolume, "a bar without the store does not show the stored volume, as it did")
        assertEquals(80, project().masterVolume.value, "the stored volume moved with the curve")
    }

    /**
     * Rule 6 on the bar's slider: the percent it shows already is no edit, also where it is the curve's at the playhead
     * and not the stored one. One percent from there, the slider's smallest step, is a move: it is stored and the
     * session hands the master volume over.
     */
    @Test
    fun aVolumeTheBarShowsAlreadyIsNoEditAndOnePercentFromItIsOne() = test {
        masterOnAFallingCurve()
        session.seek(Beats(2.0))
        runCurrent()
        val step = session.state.value.historyStep

        transport.setMasterVolume(60)
        session.closeEditGroup()
        runCurrent()
        assertEquals(step, session.state.value.historyStep, "a touch that changed nothing was an edit")
        assertTrue(follows(), "a touch that changed nothing switched the automation off")
        assertNull(session.state.value.automationNotice, "a touch that changed nothing was said to have switched the automation off")

        transport.setMasterVolume(59)
        session.closeEditGroup()
        runCurrent()
        assertEquals(59, project().masterVolume.value, "one percent, the slider's smallest step, was not stored")
        assertFalse(follows(), "the slider's move left the master volume with its curve")
        assertEquals(59, transport.current.masterVolume)
        assertEquals(AutomationMark.Off, transport.current.master?.mark)
    }

    /**
     * Rule 6's deciding case on the bar's slider: a report is held against the percent on show, never against the
     * stored one. The stored volume, reported while the slider shows the curve's other value at the playhead, is a move
     * of the hand although it changes nothing of what is stored: the session hands the master volume over, the stored
     * volume is the one reported, and the session says so once.
     */
    @Test
    fun theStoredVolumeReportedWhileTheBarShowsTheCurvesHandsItOver() = test {
        masterOnAFallingCurve()
        session.seek(Beats(2.0))
        runCurrent()
        assertEquals(60, transport.current.masterVolume, "the case's own ground: halfway down the curve the bar does not show 60 %")
        assertEquals(80, project().masterVolume.value, "the case's own ground: the stored volume is the one on show")
        val received = notices()

        transport.setMasterVolume(80)
        session.closeEditGroup()
        runCurrent()
        assertFalse(follows(), "the stored volume, reported while the curve's was on show, left the master volume with its curve")
        assertEquals(80, project().masterVolume.value, "the stored volume is not the one the hand reported")
        assertEquals(80, transport.current.masterVolume, "the bar does not show the volume the hand reported")
        assertEquals(AutomationMark.Off, transport.current.master?.mark)
        val notice = assertIs<AutomationNotice.HandedOver>(received.single())
        assertEquals(listOf<AutomationTarget>(master), notice.targets.toList())
    }

    /**
     * While the project plays, the volume on show is the curve's where the listener is, neither the stored one nor the
     * curve's where the playhead stood when Play was pressed (feature 015, research R24), and a report is held against
     * that volume: the percent the slider shows at the audible place is no edit.
     */
    @Test
    fun whileTheProjectPlaysTheVolumeOnShowIsTheCurvesWhereTheListenerIs() = test {
        masterOnAFallingCurve()
        session.seek(Beats(2.0))
        runCurrent()
        assertEquals(60, transport.current.masterVolume, "the case's own ground: stopped halfway down the curve the bar does not show 60 %")
        at(3.0)
        session.play()
        runCurrent()
        try {
            assertEquals(PlaybackState.Playing, session.state.value.playback, "the case's own ground: the project does not play")
            assertEquals(50, transport.current.masterVolume, "three beats down the curve the bar does not show 50 %")
            assertEquals(80, plain.current.masterVolume, "a bar without the store does not show the stored volume, as it did")
            val step = session.state.value.historyStep

            transport.setMasterVolume(50)
            session.closeEditGroup()
            runCurrent()
            assertEquals(step, session.state.value.historyStep, "the volume on show where the listener is, reported, was an edit")
            assertTrue(follows(), "a touch that changed nothing switched the automation off while the project plays")

            at(3.5)
            assertEquals(45, transport.current.masterVolume, "the volume on show did not follow the listener down the curve")
            assertEquals(80, project().masterVolume.value, "the stored volume moved with the curve")
        } finally {
            // Also when a line above fails: the session is not left playing.
            session.pause()
            runCurrent()
        }
    }

    /**
     * Rule 6 is for a volume that is not being written (spec FR-041). While the master volume is armed and the project
     * plays, every report of the slider is a sample of the pass (spec FR-032), also the volume the slider showed before
     * the hand came, which the bar composes all through the stretch: a hand that takes the slider away and back to
     * where it stood has written both moves, and the stored volume is what it was.
     */
    @Test
    fun whileTheMasterVolumeIsArmedAndTheProjectPlaysEveryReportIsThePasses() = test {
        bed.automation.state(project())
        bed.automation.update { it.arming(master, true) }
        at(1.0)
        session.play()
        runCurrent()
        try {
            assertEquals(PlaybackState.Playing, session.state.value.playback, "the case's own ground: the project does not play")
            session.grip(master)
            at(1.5)
            transport.setMasterVolume(40)
            at(2.0)
            assertEquals(80, project().masterVolume.value, "the case's own ground: a move of the pass changed the stored volume")
            assertEquals(80, transport.current.masterVolume, "the case's own ground: the bar does not show the volume the hand found")
            transport.setMasterVolume(80)
            at(3.0)
            session.release(master)
        } finally {
            // Also when a line above fails: the pass ends with playback, and its watch with it.
            session.pause()
            runCurrent()
        }

        val written = checkNotNull(project().automation(master)) { "the pass wrote no curve" }.points
        assertTrue(written.any { it.value in 39.99f..40.01f }, "the move away was not written: $written")
        assertEquals(80f, written.last().value, 0.01f, "the return to where the slider stood was not written: $written")
        assertEquals(80, project().masterVolume.value, "the pass changed the stored volume")
    }

    private companion object {
        const val SAMPLE_RATE = 48_000
    }
}
