package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.effect
import audio.tembra.ui.session.AutomationProjects
import audio.tembra.ui.session.AutomationProjects.with
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What the screens remember of the open project's automation beside the document (feature 015, T046; data-model.md
 * §4.1; spec FR-062): the open lanes in the order they were opened, the setting each row showed last, a selection as a
 * run of points of one lane, the keys' point, what is armed and a request to show a curve; what the project no longer
 * has is dropped when the state is read, and another project starts empty. And the one lane a small window takes at a
 * time (T078; spec FR-005), and the lane whose setting names nothing any more (T091; spec FR-012).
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

    private fun Project.edited(edit: ProjectEdit): Project = assertIs<EditResult.Applied>(ProjectEditor.apply(this, edit)).project

    /**
     * Spec FR-012, FR-062 (T091): a row whose remembered setting names nothing any more is on its volume again, with
     * its lane open or closed. The setting is forgotten when the store reads the project without it, so an undo that
     * brings the effect back with its curves does not turn the lane back by itself: the setting is chosen again.
     */
    @Test
    fun aLaneWhoseSettingStopsResolvingFallsBackToTheVolumeAndStaysThereWhenTheEffectComesBack() {
        store.state(project)
        // The drums' lane is open on the distortion's drive; the bass's is closed and was last on its delay's time.
        store.update { it.opened(drums).showing(drums, AutomationProjects.drive).showing(bass, AutomationProjects.delayTime) }
        assertEquals(AutomationProjects.drive, store.state(project).settingOf(drums))
        assertEquals(AutomationProjects.delayTime, store.state(project).settingOf(bass))

        val without = project.edited(RemoveEffect(drums, AutomationProjects.distortion)).edited(RemoveEffect(bass, AutomationProjects.delay))
        val fallen = store.state(without)
        assertEquals(AutomationProjects.drumsVolume, fallen.settingOf(drums))
        assertEquals(AutomationProjects.bassVolume, fallen.settingOf(bass))
        assertTrue(fallen.shown.isEmpty(), "nothing is remembered of a setting that is gone")
        assertEquals(persistentListOf<RackTarget>(drums), fallen.lanes, "the open lane stays open, on the volume")
        assertEquals(fallen, store.states.value, "the flow carries the state that was read")

        // Both removals are undone: the project is the one it was.
        val back = store.state(project)
        assertSame(fallen, back, "nothing turns back by itself")
        assertEquals(AutomationProjects.drumsVolume, back.settingOf(drums))

        store.update { it.showing(drums, AutomationProjects.drive) }
        assertEquals(AutomationProjects.drive, store.state(project).settingOf(drums), "chosen again, it is shown again")
    }

    /** Spec FR-050: a setting its effect is not using still names a setting, so the lane stays on it (and says why). */
    @Test
    fun aLaneStaysOnASettingItsEffectIsNotUsing() {
        store.state(project)
        store.update { it.opened(drums).showing(drums, AutomationProjects.bandGain).copy(selection = PointSelection(AutomationProjects.bandGain, 1)) }

        val equaliser = assertIs<EqSettings>(assertNotNull(project.effect(drums, AutomationProjects.equaliser)).settings)
        val cut = project.edited(SetEffectSettings(drums, AutomationProjects.equaliser, equaliser.withBand(1) { it.copy(type = EqBandType.LowCut) }))

        val state = store.state(cut)
        assertEquals(AutomationProjects.bandGain, state.settingOf(drums))
        assertEquals(PointSelection(AutomationProjects.bandGain, 1), state.selection, "its points are kept and stay selected")
    }

    @Test
    fun aSelectionGoesWhenItsCurveHasAnotherNumberOfPointsThanItWasMadeOn() {
        val volume = AutomationProjects.drumsVolume
        store.state(project)
        val counted = PointSelection(volume, first = 1, of = 2)
        store.update { it.opened(drums).copy(selection = counted) }
        assertEquals(counted, store.state(project).selection, "the curve has the two points it was made on")

        // Other values at other places are the same number of points: a move, and its undo, keep the selection.
        val moved = project.with(volume, 1.0 to 0.5f, 6.0 to 0.25f)
        assertEquals(counted, store.state(moved).selection)

        // A third point, wherever it lies: the second place may name another point now.
        val more = project.with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 8.0 to 0.75f)
        assertNull(store.state(more).selection)
        assertNull(store.state(project).selection, "and it does not come back with the two points")

        // One point fewer, with the selected place still on the curve.
        store.update { it.copy(selection = PointSelection(volume, first = 0, of = 2)) }
        assertNull(store.state(project.with(volume, 0.0 to 0.25f)).selection)
    }

    @Test
    fun aSelectionThatSaysNoNumberHoldsWhileItsPlacesAreOnTheCurve() {
        val volume = AutomationProjects.drumsVolume
        store.state(project)
        store.update { it.opened(drums).copy(selection = PointSelection(volume, first = 1)) }
        val more = project.with(volume, 0.0 to 0.25f, 4.0 to 0.5f, 8.0 to 0.75f)
        assertEquals(PointSelection(volume, first = 1), store.state(more).selection)
        assertNull(store.state(project.with(volume, 0.0 to 0.25f)).selection, "its place is gone")
    }

    @Test
    fun aSelectionAndTheKeysPointOfASettingThePassHasWrittenGo() {
        val volume = AutomationProjects.drumsVolume
        store.state(project)
        store.update { it.opened(drums).copy(selection = PointSelection(volume, first = 1, of = 2), cursor = PointCursor(volume, 0)) }

        val beside = store.state(project, written = setOf(AutomationProjects.drumsPan))
        assertNotNull(beside.selection, "a pass over another setting leaves them")
        assertNotNull(beside.cursor)

        val during = store.state(project, written = setOf(volume))
        assertNull(during.selection, "the pass replaces the points it runs over")
        assertNull(during.cursor)
        assertNull(store.state(project).selection, "and they do not come back when the pass has ended, whatever number of points it left")
        assertNull(store.state(project).cursor)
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

    // --- One lane at a time (FR-005; T078) ---------------------------------------------------------------------------------

    @Test
    fun whereTheWindowTakesOneLaneOpeningALaneClosesTheOthers() {
        store.takeOneLane(true)
        store.state(project)
        store.update {
            it.opened(drums).showing(drums, AutomationProjects.drumsPan).copy(
                selection = PointSelection(AutomationProjects.drumsPan, 1),
                cursor = PointCursor(AutomationProjects.drumsPan, 0),
            )
        }
        assertEquals(persistentListOf<RackTarget>(drums), store.state(project).lanes)
        assertEquals(PointSelection(AutomationProjects.drumsPan, 1), store.state(project).selection, "the one open lane keeps its selection")

        store.update { it.opened(bass) }
        val state = store.state(project)
        assertEquals(persistentListOf<RackTarget>(bass), state.lanes, "the lane opened last stays, the other closes")
        assertNull(state.selection, "the selection of a lane closed this way goes with it")
        assertNull(state.cursor, "and so does the keys' point")
        assertEquals(state, store.states.value, "the flow carries the state that was read")

        // The Master row counts as a lane (spec FR-006).
        store.update { it.opened(RackTarget.Master) }
        assertEquals(persistentListOf<RackTarget>(RackTarget.Master), store.state(project).lanes)

        // A lane closed this way is closed as any other: opened again it shows the setting it showed last.
        store.update { it.opened(drums) }
        assertEquals(persistentListOf<RackTarget>(drums), store.state(project).lanes)
        assertEquals(AutomationProjects.drumsPan, store.state(project).settingOf(drums))
    }

    @Test
    fun theSelectionOfTheLaneThatStaysIsKept() {
        store.takeOneLane(true)
        store.state(project)
        store.update { it.opened(bass) }
        // One write that opens the drums' lane and marks a point of it: the bass's lane closes, the mark is the drums'.
        store.update { it.opened(drums).copy(selection = PointSelection(AutomationProjects.drumsVolume, 1), cursor = PointCursor(AutomationProjects.drumsVolume, 0)) }
        val state = store.state(project)
        assertEquals(persistentListOf<RackTarget>(drums), state.lanes)
        assertEquals(PointSelection(AutomationProjects.drumsVolume, 1), state.selection)
        assertEquals(PointCursor(AutomationProjects.drumsVolume, 0), state.cursor)
    }

    @Test
    fun whenTheWindowBecomesTooSmallTheLaneOpenedLastStaysAndTheOthersClose() {
        store.state(project)
        store.update {
            it.opened(bass).opened(drums).opened(keys).copy(
                selection = PointSelection(AutomationProjects.drumsVolume, 1),
                cursor = PointCursor(AutomationProjects.bassVolume, 0),
                armed = persistentSetOf(AutomationProjects.drumsPan),
            )
        }
        assertEquals(persistentListOf<RackTarget>(bass, drums, keys), store.state(project).lanes, "a larger window holds any number")
        assertNotNull(store.state(project).selection)

        store.takeOneLane(true)

        assertEquals(persistentListOf<RackTarget>(keys), store.states.value.lanes, "told at once, before the state is read again")
        val state = store.state(project)
        assertEquals(persistentListOf<RackTarget>(keys), state.lanes)
        assertNull(state.selection)
        assertNull(state.cursor)
        assertTrue(store.isArmed(AutomationProjects.drumsPan), "arming belongs to the setting, not to the lane that closed")
    }

    @Test
    fun whenTheWindowBecomesTooSmallTheLaneThatStaysKeepsItsSelection() {
        store.state(project)
        store.update { it.opened(bass).opened(drums).copy(selection = PointSelection(AutomationProjects.drumsVolume, 0, 2), cursor = PointCursor(AutomationProjects.drumsVolume, 1)) }

        store.takeOneLane(true)

        val state = store.state(project)
        assertEquals(persistentListOf<RackTarget>(drums), state.lanes)
        assertEquals(PointSelection(AutomationProjects.drumsVolume, 0, 2), state.selection)
        assertEquals(PointCursor(AutomationProjects.drumsVolume, 1), state.cursor)
    }

    @Test
    fun inALargerWindowAnyNumberOfLanesStayOpen() {
        store.state(project)
        store.update { it.opened(drums) }
        store.update { it.opened(bass) }
        store.update { it.opened(RackTarget.Master) }
        assertEquals(persistentListOf(drums, bass, RackTarget.Master), store.state(project).lanes)

        // Told again that the window is large, nothing closes.
        val open = store.states.value
        store.takeOneLane(false)
        assertSame(open, store.states.value)

        // A window that was small and grew: the lanes it closed stay closed, and others open beside the one that stayed.
        store.takeOneLane(true)
        assertEquals(persistentListOf<RackTarget>(RackTarget.Master), store.state(project).lanes)
        store.takeOneLane(false)
        assertEquals(persistentListOf<RackTarget>(RackTarget.Master), store.state(project).lanes)
        store.update { it.opened(keys) }
        assertEquals(persistentListOf(RackTarget.Master, keys), store.state(project).lanes)
    }

    @Test
    fun theRuleHoldsForEveryWriteAndEveryRead() {
        store.takeOneLane(true)
        store.state(project)

        // A write that opens several at once leaves the last of them.
        store.update { it.opened(drums).opened(bass).opened(keys) }
        assertEquals(persistentListOf<RackTarget>(keys), store.states.value.lanes)
        assertEquals(persistentListOf<RackTarget>(keys), store.state(project).lanes)

        // One open lane is no change: the same state is kept, by a read and by a write alike.
        val one = store.states.value
        assertSame(one, store.state(project))
        store.update { it.opened(keys) }
        assertSame(one, store.states.value)

        store.update { it.opened(bass) }
        assertEquals(persistentListOf<RackTarget>(bass), store.state(project).lanes)
        store.update { it.closed(bass) }
        assertTrue(store.state(project).lanes.isEmpty(), "the one lane closes as ever")
    }

    @Test
    fun anotherProjectStartsEmptyAndTakesOneLaneToo() {
        store.takeOneLane(true)
        store.state(project)
        store.update { it.opened(drums) }

        val other = AutomationProjects.automated("another")
        assertEquals(AutomationViewState(), store.state(other))
        store.update { it.opened(drums) }
        store.update { it.opened(bass) }
        assertEquals(persistentListOf<RackTarget>(bass), store.state(other).lanes, "the window is as small as it was")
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
