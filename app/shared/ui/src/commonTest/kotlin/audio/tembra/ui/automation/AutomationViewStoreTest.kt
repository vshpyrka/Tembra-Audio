package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.ui.session.AutomationProjects
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What the screens remember of the open project's automation beside the document (feature 015, T046; data-model.md
 * §4.1; spec FR-062): the open lanes in the order they were opened, the setting each row showed last, a selection as a
 * run of points of one lane, the keys' point, what is armed and a request to show a curve; what the project no longer
 * has is dropped when the state is read, and another project starts empty.
 */
class AutomationViewStoreTest {

    private val project = AutomationProjects.automated()
    private val drums = AutomationProjects.drumsRack
    private val bass = AutomationProjects.bassRack
    private val keys = RackTarget.Track(AutomationProjects.keys)
    private val store = AutomationViewStore()

    @Test
    fun aProjectThatIsOpenedStartsEmpty() {
        assertEquals(AutomationViewState(), store.state(project))
        assertEquals(project.id, store.projectId)

        store.update { it.opened(drums).copy(selection = PointSelection(AutomationProjects.drumsVolume, 0), armed = persistentSetOf(AutomationProjects.drumsPan)) }
        assertEquals(persistentListOf<RackTarget>(drums), store.state(project).lanes)

        val other = AutomationProjects.automated("another")
        assertEquals(AutomationViewState(), store.state(other), "another project has opened: nothing of the first is carried over")
        assertEquals(other.id, store.projectId)
        assertEquals(AutomationViewState(), store.state(project), "and nothing was kept for the first one either")
    }

    @Test
    fun lanesStandInTheOrderTheyWereOpened() {
        store.state(project)
        store.update { it.opened(bass) }
        store.update { it.opened(RackTarget.Master) }
        store.update { it.opened(drums) }
        store.update { it.opened(bass) } // already open: it stays where it is
        assertEquals(persistentListOf(bass, RackTarget.Master, drums), store.state(project).lanes)
        assertEquals(store.state(project), store.states.value, "the flow carries the state that was read")
    }

    @Test
    fun aLaneOpensOnTheVolumeAndThenOnTheSettingItShowedLast() {
        store.state(project)
        assertEquals(AutomationProjects.drumsVolume, store.state(project).settingOf(drums))
        assertEquals(AutomationProjects.master, store.state(project).settingOf(RackTarget.Master))

        store.update { it.opened(drums).showing(drums, AutomationProjects.drive) }
        assertEquals(AutomationProjects.drive, store.state(project).settingOf(drums))

        store.update { it.closed(drums) }
        assertTrue(store.state(project).lanes.isEmpty())
        store.update { it.opened(drums) }
        assertEquals(AutomationProjects.drive, store.state(project).settingOf(drums), "remembered for as long as the project is open")
    }

    @Test
    fun aRowShowsOnlyItsOwnSettings() {
        store.state(project)
        store.update { it.opened(drums).showing(drums, AutomationProjects.bassVolume) }
        assertEquals(AutomationProjects.drumsVolume, store.state(project).settingOf(drums))
    }

    @Test
    fun theSelectionIsARunOfPointsOfOneLane() {
        store.state(project)
        store.update { it.opened(drums).copy(selection = PointSelection(AutomationProjects.drumsVolume, first = 0, count = 2)) }
        val selection = assertNotNull(store.state(project).selection)
        assertEquals(PointSelection(AutomationProjects.drumsVolume, 0, 2), selection)
        assertEquals(1, selection.last)
        assertTrue(selection.contains(1))
        assertFalse(selection.contains(2))

        // A run that reaches past the curve's last point is no selection.
        store.update { it.copy(selection = PointSelection(AutomationProjects.drumsVolume, first = 1, count = 2)) }
        assertNull(store.state(project).selection)
    }

    @Test
    fun closingALaneDropsItsSelectionAndItsCursorAndLeavesTheOthers() {
        store.state(project)
        store.update {
            it.opened(drums).opened(bass).copy(
                selection = PointSelection(AutomationProjects.drumsVolume, 1),
                cursor = PointCursor(AutomationProjects.bassVolume, 0),
            )
        }
        store.update { it.closed(bass) }
        assertEquals(PointSelection(AutomationProjects.drumsVolume, 1), store.state(project).selection)
        assertNull(store.state(project).cursor)

        store.update { it.copy(cursor = PointCursor(AutomationProjects.drumsVolume, 0)).closed(drums) }
        assertNull(store.state(project).selection)
        assertNull(store.state(project).cursor)
    }

    @Test
    fun showingAnotherSettingDropsTheSelectionOfTheOneBefore() {
        store.state(project)
        store.update { it.opened(drums).copy(selection = PointSelection(AutomationProjects.drumsVolume, 0), cursor = PointCursor(AutomationProjects.drumsVolume, 1)) }
        store.update { it.showing(drums, AutomationProjects.drumsPan) }
        val state = store.state(project)
        assertNull(state.selection)
        assertNull(state.cursor)
        assertEquals(AutomationProjects.drumsPan, state.settingOf(drums))
    }

    @Test
    fun aSelectionAndACursorWhoseTargetStopsResolvingAreDropped() {
        store.state(project)
        store.update {
            it.opened(drums).showing(drums, AutomationProjects.drive).copy(
                selection = PointSelection(AutomationProjects.drive, 1),
                cursor = PointCursor(AutomationProjects.drive, 0),
                armed = persistentSetOf(AutomationProjects.drive, AutomationProjects.drumsPan),
                request = ShowRequest(AutomationProjects.drive, ShowRequest.Stretch(Beats(0.0), Beats(4.0))),
            )
        }
        assertEquals(PointSelection(AutomationProjects.drive, 1), store.state(project).selection)

        // The distortion is removed: its knob names nothing any more.
        val drumsTrack = project.tracks.first()
        val without = project.copy(
            tracks = project.tracks.replacingAt(0, drumsTrack.copy(effects = drumsTrack.effects.copy(chain = drumsTrack.effects.chain.filter { it.id != AutomationProjects.distortion }.toPersistentList()))),
        )
        val state = store.state(without)
        assertNull(state.selection)
        assertNull(state.cursor)
        assertNull(state.request)
        assertEquals(persistentSetOf(AutomationProjects.drumsPan), state.armed)
        assertEquals(AutomationProjects.drumsVolume, state.settingOf(drums), "the lane shows the row's volume again")
        assertEquals(persistentListOf<RackTarget>(drums), state.lanes, "the row is still there, so its lane stays open")
    }

    @Test
    fun aSelectionWhoseCurveIsClearedIsDropped() {
        store.state(project)
        store.update { it.opened(drums).copy(selection = PointSelection(AutomationProjects.drumsVolume, 1), cursor = PointCursor(AutomationProjects.drumsVolume, 1)) }
        val cleared = project.withAutomation(AutomationProjects.drumsVolume, null)
        assertNull(store.state(cleared).selection)
        assertNull(store.state(cleared).cursor)
    }

    @Test
    fun theLaneOfARowThatIsGoneClosesAndStaysClosedWhenTheRowComesBack() {
        store.state(project)
        store.update { it.opened(drums).opened(keys).showing(keys, AutomationTarget.TrackPan(AutomationProjects.keys)) }
        val without = project.copy(tracks = project.tracks.filter { it.id != AutomationProjects.keys }.toPersistentList())
        val state = store.state(without)
        assertEquals(persistentListOf<RackTarget>(drums), state.lanes)
        assertTrue(keys !in state.shown, "and nothing is remembered for a row that is gone")
        // The deletion is undone: the track is back with its curves, its lane closed.
        assertEquals(persistentListOf<RackTarget>(drums), store.state(project).lanes)
    }

    // --- What is armed (FR-031; T066) ------------------------------------------------------------------------------------

    @Test
    fun aSettingIsArmedAndDisarmedByItself() {
        store.state(project)
        assertFalse(store.isArmed(AutomationProjects.drive))

        store.update { it.arming(AutomationProjects.drive, armed = true).arming(AutomationProjects.drumsPan, armed = true) }
        assertTrue(store.isArmed(AutomationProjects.drive))
        assertTrue(store.isArmed(AutomationProjects.drumsPan))
        assertFalse(store.isArmed(AutomationProjects.drumsVolume))
        val armed = store.states.value
        store.update { it.arming(AutomationProjects.drive, armed = true) }
        assertSame(armed, store.states.value, "arming what is armed changes nothing")

        store.update { it.arming(AutomationProjects.drive, armed = false) }
        assertEquals(persistentSetOf<AutomationTarget>(AutomationProjects.drumsPan), store.state(project).armed)
    }

    /** Spec FR-031: arming belongs to the setting, not to the lane that shows it. */
    @Test
    fun closingALaneLeavesItsSettingArmed() {
        store.state(project)
        store.update { it.opened(drums).showing(drums, AutomationProjects.drive).arming(AutomationProjects.drive, armed = true) }
        store.update { it.closed(drums) }
        assertTrue(store.isArmed(AutomationProjects.drive), "the lane closed and its setting is still armed")
        store.update { it.opened(drums).showing(drums, AutomationProjects.drumsPan) }
        assertTrue(store.isArmed(AutomationProjects.drive), "and so it is while the lane shows another setting")
    }

    /** What the session's recorder asks of the store (contracts/document-and-session.md §6): a pass disarms what it wrote, a count-in everything. */
    @Test
    fun aPassDisarmsWhatItWroteAndACountInOrAClosedProjectEverything() {
        store.state(project)
        store.update {
            it.arming(AutomationProjects.drive, armed = true).arming(AutomationProjects.drumsPan, armed = true).arming(AutomationProjects.master, armed = true)
        }

        store.disarm(listOf(AutomationProjects.drive, AutomationProjects.drumsVolume))
        assertEquals(persistentSetOf(AutomationProjects.drumsPan, AutomationProjects.master), store.state(project).armed, "the written setting alone; one that was not armed is no change")
        val left = store.states.value
        store.disarm(emptyList())
        assertSame(left, store.states.value)

        store.disarmAll()
        assertTrue(store.state(project).armed.isEmpty())
        val none = store.states.value
        store.disarmAll()
        assertSame(none, store.states.value, "nothing armed, nothing changed")
    }

    @Test
    fun aRequestIsClearedOnceItWasActedOn() {
        store.state(project)
        val request = ShowRequest(AutomationProjects.drumsPan, ShowRequest.Stretch(Beats(4.0), Beats(8.0)))
        store.update { it.copy(request = request) }
        assertEquals(request, store.state(project).request)
        store.update { it.copy(request = null) }
        assertNull(store.state(project).request)
    }

    @Test
    fun aReadThatDropsNothingAndAWriteThatChangesNothingKeepTheSameState() {
        store.state(project)
        store.update { it.opened(drums) }
        val first = store.state(project)
        assertSame(first, store.state(project))
        store.update { it.opened(drums) }
        assertSame(first, store.states.value)
    }
}
