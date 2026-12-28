package audio.tembra.ui.session

import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.Beats
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.engine.FakeAudioEngine
import audio.tembra.engine.perf.PerfBuild
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The interval that ends at the engine's word (feature 015, spec FR-029; contracts/perf-instrumentation.md
 * "Emitters"): `automation.editToSound`, opened when a curve is published by `setAutomation` and closed when the table
 * the callback plays (`applied`) has reached the one that carries it, against [FakeAudioEngine]'s scripted
 * `automationSnapshot` on virtual time; the interval goes to a recording double in place of `PerfTrace.animation`. One
 * interval is open at a time, the state is polled at the display's rate and only while one is open, and outside a
 * measurement build the session makes no watcher at all, so nothing reads the automation's state.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutomationAckWatcherTest {

    private val engine = FakeAudioEngine()
    private val events = mutableListOf<String>()
    private var harness: DrumsTestSession? = null

    @AfterTest
    fun tearDown() {
        harness?.close()
    }

    /** A watcher whose poll runs on the test's scheduler and whose interval is recorded with its virtual times. */
    private fun TestScope.watcher(): AutomationAckWatcher = AutomationAckWatcher(
        automation = engine,
        scope = backgroundScope,
        dispatcher = StandardTestDispatcher(testScheduler),
        interval = { section, wait ->
            events += "begin ${section.name} at ${testScheduler.currentTime}"
            try {
                wait()
            } finally {
                events += "end ${section.name} at ${testScheduler.currentTime}"
            }
        },
    )

    /** What the engine says of its tables: [published] of them since the transport opened, the callback playing [applied]. */
    private fun tables(published: Int, applied: Int) {
        engine.automationSnapshot.published = published
        engine.automationSnapshot.applied = applied
    }

    private fun Project.after(edit: ProjectEdit): Project = when (val result = ProjectEditor.apply(this, edit)) {
        is EditResult.Applied -> result.project
        is EditResult.Rejected -> fail("$edit was refused: ${result.reason}")
    }

    @Test
    fun anEditIsOpenedWhenItsCurveIsPublishedAndClosedWhenTheCallbackPlaysIt() = runTest {
        val acks = watcher()
        tables(published = 3, applied = 3)
        advanceTimeBy(10)
        tables(published = 4, applied = 3) // `setAutomation` has just published the fourth table
        acks.curvePublished()
        assertEquals(listOf("begin AUTOMATION_EDIT_TO_SOUND at 10"), events, "opened at the call, before the poll's first wait")
        advanceTimeBy(2 * AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals(1, events.size, "still open while the callback plays the table before it")
        engine.automationSnapshot.applied = 4
        advanceTimeBy(AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals(
            listOf("begin AUTOMATION_EDIT_TO_SOUND at 10", "end AUTOMATION_EDIT_TO_SOUND at ${10 + 3 * AutomationAckWatcher.POLL_MS}"),
            events,
        )
    }

    @Test
    fun theStateIsReadOnceAtTheCallAndThenOnceAPollWhileTheIntervalIsOpen() = runTest {
        val acks = watcher()
        tables(published = 1, applied = 0)
        acks.curvePublished()
        assertEquals(1, engine.readAutomationCount, "the caller's one reading, of the table its curve went into")
        advanceTimeBy(3 * AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals(1 + 3, engine.readAutomationCount, "one reading for each period of the display")
        engine.automationSnapshot.applied = 1
        advanceTimeBy(AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals(1 + 4, engine.readAutomationCount)
        assertEquals("end AUTOMATION_EDIT_TO_SOUND at ${4 * AutomationAckWatcher.POLL_MS}", events.last())
        advanceTimeBy(20 * AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals(1 + 4, engine.readAutomationCount, "nothing is polled once the interval has closed")
    }

    @Test
    fun theTableThatCarriesTheEditClosesItAndSoDoesALaterOne() = runTest {
        val acks = watcher()
        tables(published = 6, applied = 4)
        acks.curvePublished()
        engine.automationSnapshot.applied = 5
        advanceTimeBy(3 * AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals(listOf("begin AUTOMATION_EDIT_TO_SOUND at 0"), events, "the table before the edit's does not close it")
        engine.automationSnapshot.applied = 6
        advanceTimeBy(AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals("end AUTOMATION_EDIT_TO_SOUND at ${4 * AutomationAckWatcher.POLL_MS}", events.last())

        // The callback takes the newest table only: one published after the edit's carries the edit too.
        events.clear()
        tables(published = 7, applied = 6)
        acks.curvePublished()
        tables(published = 9, applied = 9)
        advanceTimeBy(AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals(
            listOf("begin AUTOMATION_EDIT_TO_SOUND at ${4 * AutomationAckWatcher.POLL_MS}", "end AUTOMATION_EDIT_TO_SOUND at ${5 * AutomationAckWatcher.POLL_MS}"),
            events,
        )
    }

    @Test
    fun oneIntervalIsOpenAtATime() = runTest {
        val acks = watcher()
        tables(published = 1, applied = 0)
        acks.curvePublished()
        engine.automationSnapshot.published = 2
        acks.curvePublished()
        assertEquals(listOf("begin AUTOMATION_EDIT_TO_SOUND at 0"), events, "the second edit is not measured")
        assertEquals(1, engine.readAutomationCount, "nor does it read the state: the open interval's poll is its one reader")
        engine.automationSnapshot.applied = 1
        advanceTimeBy(AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals("end AUTOMATION_EDIT_TO_SOUND at ${AutomationAckWatcher.POLL_MS}", events.last(), "closed by its own table, whatever was published after it")
        acks.curvePublished()
        assertEquals("begin AUTOMATION_EDIT_TO_SOUND at ${AutomationAckWatcher.POLL_MS}", events.last(), "an edit after the answer opens the next one")
        acks.close()
    }

    @Test
    fun aCurveNoTableWaitsForOpensNothing() = runTest {
        val acks = watcher()
        // The engine refused the curve, or its callback took the table before the caller could look.
        tables(published = 3, applied = 3)
        acks.curvePublished()
        advanceTimeBy(10 * AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals(emptyList(), events)
        assertEquals(1, engine.readAutomationCount, "the caller's one reading, and no poll after it")
    }

    @Test
    fun anIntervalTheEngineNeverAnswersEndsAtItsBoundOrWhenTheTransportCloses() = runTest {
        val acks = watcher()
        tables(published = 1, applied = 0)
        acks.curvePublished()
        advanceTimeBy(AutomationAckWatcher.GIVE_UP_MS + 1)
        runCurrent()
        assertEquals("end AUTOMATION_EDIT_TO_SOUND at ${AutomationAckWatcher.GIVE_UP_MS}", events.last())
        val reads = engine.readAutomationCount
        advanceTimeBy(20 * AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals(reads, engine.readAutomationCount, "nothing is polled after the bound")

        acks.curvePublished()
        advanceTimeBy(20)
        acks.close()
        runCurrent()
        assertEquals(4, events.size)
        assertTrue(events.last().startsWith("end AUTOMATION_EDIT_TO_SOUND"), "a closing transport takes its table with it: ${events.last()}")
        val closed = engine.readAutomationCount
        advanceTimeBy(20 * AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals(closed, engine.readAutomationCount, "nothing is polled after the close")
    }

    @Test
    fun theSyncTellsTheWatcherOfEveryCurveItSendsAndOfNoTable() = runTest {
        val acks = watcher()
        val sync = AutomationEngineSync(audio = engine, handles = { emptyMap() }, sendPlain = { _, _ -> }, acks = acks)
        val automated = AutomationProjects.automated()
        tables(published = 1, applied = 0)
        sync.bind()
        sync.table(automated, paired = false)
        assertEquals(listOf("setAutomationTable(n=3)"), engine.calls)
        assertEquals(emptyList(), events, "a table is not a point's change")
        assertEquals(0, engine.readAutomationCount)

        // A point's change: the curve goes by `setAutomation`.
        val add = AddAutomationPoint(AutomationProjects.drumsVolume, Beats(2.0))
        val added = automated.after(add)
        sync.apply(automated, added, add)
        assertEquals("setAutomation(0,volume,0,0,n=3)", engine.calls.last())
        assertEquals(listOf("begin AUTOMATION_EDIT_TO_SOUND at 0"), events)
        engine.automationSnapshot.applied = 1
        advanceTimeBy(AutomationAckWatcher.POLL_MS)
        runCurrent()
        assertEquals("end AUTOMATION_EDIT_TO_SOUND at ${AutomationAckWatcher.POLL_MS}", events.last())

        // A curve that leaves the engine is a change the callback has to take as well.
        events.clear()
        engine.automationSnapshot.published = 2
        val off = SetAutomationOn(AutomationProjects.drumsPan, on = false, at = Beats.Zero)
        sync.apply(added, added.after(off), off)
        assertEquals("setAutomation(0,pan,0,0,n=0)", engine.calls.last())
        assertEquals(listOf("begin AUTOMATION_EDIT_TO_SOUND at ${AutomationAckWatcher.POLL_MS}"), events)

        // The transport closes and takes its tables with it: the interval ends there.
        sync.unbind()
        runCurrent()
        assertEquals("end AUTOMATION_EDIT_TO_SOUND at ${AutomationAckWatcher.POLL_MS}", events.last())
    }

    @Test
    fun outsideAMeasurementBuildTheSessionNeverReadsTheAutomationState() = runTest(StandardTestDispatcher()) {
        if (PerfBuild.PERF_ENABLED) return@runTest // a measurement build's session does watch
        val automated = AutomationProjects.automated()
        val t = DrumsTestSession(StandardTestDispatcher(testScheduler), automated).also { harness = it }
        t.open(this, automated)
        // A table the callback has not taken: a watcher, were there one, would read it and open its interval.
        t.engine.automationSnapshot.published = 9
        val from = t.mark()
        assertNull(t.session.edit(AddAutomationPoint(AutomationProjects.drumsVolume, Beats(2.0))))
        t.session.closeEditGroup()
        runCurrent()
        assertNull(t.session.edit(SetAutomationOn(AutomationProjects.drumsPan, on = false, at = Beats.Zero)))
        t.session.closeEditGroup()
        advanceTimeBy(50)
        runCurrent()
        assertEquals(2, t.engine.calls.drop(from).count { it.startsWith("setAutomation(") }, "both edits sent their curve")
        assertEquals(0, t.engine.readAutomationCount)
        t.close()
    }
}
