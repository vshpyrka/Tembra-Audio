package audio.tembra.ui.timeline

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Project
import audio.tembra.core.project.RemoveEffect
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.ui.automation.AutomationMark
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.automation.PointSelection
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.platform.FakeAudioFilePicker
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.platform.FakeWindowControls
import audio.tembra.ui.session.AutomationProjects
import audio.tembra.ui.session.DrumsTestSession
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/**
 * The Timeline's state holder over a project with curves (feature 015, T047; data-model.md §4.2; spec FR-004, FR-007,
 * FR-012, FR-030, FR-039, FR-053): a row's lane while the application's store holds one, the lane's value, name and
 * scale for every kind of setting, the strips' marks, a lane that goes with its row, and an undone step that is named
 * where no lane shows it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TimelineViewModelAutomationTest {

    private val dispatcher = StandardTestDispatcher()
    private val drums = AutomationProjects.drums
    private val bass = AutomationProjects.bass
    private val keys = AutomationProjects.keys
    private val drumsRow = AutomationProjects.drumsRack
    private val bassRow = AutomationProjects.bassRack
    private val keysRow = RackTarget.Track(keys)
    private val store = AutomationViewStore()
    private lateinit var viewModel: TimelineViewModel

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    /** The session with [project] open and Timeline on show over it; both are left before the test returns, also when it fails. */
    private fun test(project: Project = AutomationProjects.automated(), block: suspend TestScope.(DrumsTestSession) -> Unit) = runTest(dispatcher) {
        val bed = DrumsTestSession(dispatcher, project, collectMessages = false, armed = store)
        bed.open(this, project)
        viewModel = TimelineViewModel(
            bed.session, FakeAudioFilePicker(), FakeMetronomePreferences(), FakeTimelinePreferences(), FakeWindowControls(), FakeWindowCapabilities(), RackViewStore(), PadsViewStore(),
            store,
        )
        viewModel.screenVisible(true)
        viewModel.viewportMeasured(widthPx = 1000.0, densityScale = 2.0)
        runCurrent()
        try {
            block(bed)
        } finally {
            viewModel.screenVisible(false)
            bed.close()
        }
    }

    private fun TestScope.ui(): TimelineUiState {
        runCurrent()
        return viewModel.uiState.value
    }

    private fun TestScope.track(index: Int): TrackUi = ui().tracks[index]

    private fun TestScope.collectMessages(): List<TimelineMessage> {
        val received = mutableListOf<TimelineMessage>()
        backgroundScope.launch { viewModel.messages.collect { received += it } }
        return received
    }

    // --- A row's lane ------------------------------------------------------------------------------------------------

    @Test
    fun aRowHasALaneOnlyWhileTheStoreHoldsOne() = test { bed ->
        assertTrue(ui().tracks.all { it.lane == null }, "no lane is open in a project that has just been opened")

        viewModel.automation.onOpenLane(drumsRow)

        val project = checkNotNull(bed.session.state.value.project)
        val lane = assertNotNull(track(0).lane)
        assertEquals(drumsRow, lane.owner)
        assertEquals(AutomationProjects.drumsVolume, lane.target)
        assertEquals("Volume", lane.title)
        assertEquals("Drums", lane.ownerName)
        assertEquals(project.automation(AutomationProjects.drumsVolume), lane.curve)
        assertEquals(project.scale(AutomationProjects.drumsVolume), lane.scale)
        assertEquals(project.plain(AutomationProjects.drumsVolume), lane.plain)
        assertTrue(lane.on)
        assertFalse(lane.armed)
        assertFalse(lane.unused)
        assertNull(lane.selection)
        assertNull(lane.cursor)
        assertFalse(lane.locked)
        assertEquals(project.tracks[0].colorIndex, lane.colorIndex)
        assertEquals(2, lane.pointCount)
        assertNull(track(1).lane, "the other rows stay closed")
        assertNull(track(2).lane)

        viewModel.automation.onCloseLane(drumsRow)

        assertNull(track(0).lane)
    }

    @Test
    fun aRowCountsItsCurvesWhetherItsLaneIsOpenOrNot() = test {
        // The drums: volume, pan, the distortion's drive and the equaliser's band. The bass: its volume, switched off.
        assertEquals(listOf(4, 1, 0), ui().tracks.map { it.automationCount })

        viewModel.automation.onOpenLane(drumsRow)

        assertEquals(listOf(4, 1, 0), ui().tracks.map { it.automationCount })
    }

    @Test
    fun aLaneShowsTheValueOfItsCurveAtTheSessionsPosition() = test { bed ->
        val project = checkNotNull(bed.session.state.value.project)
        val volume = AutomationProjects.drumsVolume
        val scale = checkNotNull(project.scale(volume))
        val curve = checkNotNull(project.automation(volume))
        viewModel.automation.onOpenLane(drumsRow)

        assertEquals(curve.valueAt(Beats.Zero, scale), assertNotNull(track(0).lane).value)

        viewModel.seek(Beats(4.0))

        val there = assertNotNull(track(0).lane).value
        assertEquals(curve.valueAt(Beats(4.0), scale), there)
        assertNotEquals(curve.valueAt(Beats.Zero, scale), there, "the curve rises between its two points")
        assertNotEquals(project.plain(volume), there, "the stored value is not what a followed curve shows")
    }

    @Test
    fun aLaneWithoutACurveAndOneSwitchedOffShowTheStoredValue() = test { bed ->
        val project = checkNotNull(bed.session.state.value.project)
        viewModel.automation.onOpenLane(keysRow)
        viewModel.automation.onOpenLane(bassRow)
        viewModel.seek(Beats(2.0))

        val keysLane = assertNotNull(track(2).lane)
        assertNull(keysLane.curve)
        assertFalse(keysLane.on)
        assertEquals(project.plain(AutomationTarget.TrackVolume(keys)), keysLane.value)

        val bassLane = assertNotNull(track(1).lane)
        assertNotNull(bassLane.curve, "a curve that is off is still the lane's")
        assertFalse(bassLane.on)
        assertEquals(project.plain(AutomationProjects.bassVolume), bassLane.value)
    }

    @Test
    fun aRowsFaderAndPanShowTheCurvesValueAtThePosition() = test { bed ->
        val project = checkNotNull(bed.session.state.value.project)
        val volume = checkNotNull(project.automation(AutomationProjects.drumsVolume))
        val scale = checkNotNull(project.scale(AutomationProjects.drumsVolume))
        viewModel.seek(Beats(4.0))

        val row = track(0)
        assertEquals(volume.valueAt(Beats(4.0), scale), row.gainDb.value, 0.001f)
        assertEquals(100, row.pan.percent, "the pan's curve ends at beat 4 on its highest value")
        // The bass's curve is off: its fader rests on the stored gain.
        assertEquals(project.tracks[1].gainDb, track(1).gainDb)
    }

    // --- A lane on any kind of setting ---------------------------------------------------------------------------------

    @Test
    fun aLaneHasItsNameAndItsScaleForEveryKindOfSetting() = test { bed ->
        val project = checkNotNull(bed.session.state.value.project)
        viewModel.automation.onOpenLane(drumsRow)

        fun TestScope.laneOn(target: AutomationTarget) = run {
            store.update { it.showing(drumsRow, target) }
            assertNotNull(track(0).lane)
        }

        val pan = laneOn(AutomationProjects.drumsPan)
        assertEquals("Pan", pan.title)
        assertEquals(project.scale(AutomationProjects.drumsPan), pan.scale)
        assertTrue(pan.scale.centred, "the pan's tint closes to the centre")

        val knob = laneOn(AutomationProjects.tone)
        assertEquals("Distortion · Tone", knob.title)
        assertEquals("Drums", knob.ownerName)
        assertEquals(project.scale(AutomationProjects.tone), knob.scale)
        assertNull(knob.curve, "the tone has no curve in this project")
        assertEquals(project.plain(AutomationProjects.tone), knob.value)

        val band = laneOn(AutomationProjects.bandGain)
        assertEquals("Parametric EQ · Band 2 · Gain", band.title)
        assertEquals(project.scale(AutomationProjects.bandGain), band.scale)
        assertEquals(2, band.pointCount)
    }

    @Test
    fun aLaneWhoseSettingIsGoneShowsTheRowsVolumeAgain() = test { bed ->
        viewModel.automation.onOpenLane(drumsRow)
        store.update { it.showing(drumsRow, AutomationProjects.tone) }
        assertEquals(AutomationProjects.tone, assertNotNull(track(0).lane).target)

        // The distortion leaves the rack: its settings resolve no longer.
        bed.session.edit(RemoveEffect(drumsRow, AutomationProjects.distortion))

        assertEquals(AutomationProjects.drumsVolume, assertNotNull(track(0).lane).target)
    }

    // --- Points --------------------------------------------------------------------------------------------------------

    @Test
    fun aPointBeyondTheLastClipIsKeptAndShownAndTheProjectIsNoLonger() = test {
        viewModel.automation.onOpenLane(keysRow)
        val before = ui().lengthBeats

        viewModel.automation.onAddPoint(AutomationTarget.TrackVolume(keys), Beats(64.0))

        val lane = assertNotNull(track(2).lane)
        assertEquals(listOf(Beats(64.0)), lane.curve?.points?.map { it.beats })
        assertEquals(PointSelection(AutomationTarget.TrackVolume(keys), 0, 1), lane.selection, "the new point is selected")
        assertEquals(before, ui().lengthBeats)
        assertEquals(1, track(2).automationCount)
    }

    @Test
    fun aFullCurveSaysSoInTheTimelinesMessages() = test(
        AutomationProjects.mix().let { project ->
            val target = AutomationTarget.TrackVolume(AutomationProjects.keys)
            val scale = checkNotNull(project.scale(target))
            val points = Array(AutomationCurve.MAX_POINTS) { it * 0.25 to 0.5f }
            with(AutomationProjects) { project.with(target, *points) }.also { checkNotNull(it.automation(target)).also { curve -> check(curve.holds(scale)) } }
        },
    ) {
        val received = collectMessages()
        viewModel.automation.onOpenLane(keysRow)

        viewModel.automation.onAddPoint(AutomationTarget.TrackVolume(keys), Beats(2000.0))
        runCurrent()

        assertEquals(listOf("A curve holds at most 4,000 points"), received.map { it.text })
        assertEquals(AutomationCurve.MAX_POINTS, assertNotNull(track(2).lane).pointCount)
    }

    // --- The strips ----------------------------------------------------------------------------------------------------

    @Test
    fun aStripMarksItsFaderAndItsPanByTheirCurves() = test {
        val strips = ui().mixer.strips

        assertEquals(AutomationMark.On, strips[0].volume.mark)
        assertEquals(AutomationProjects.drumsVolume, strips[0].volume.target)
        assertTrue(strips[0].volume.hasCurve)
        assertEquals(AutomationMark.On, strips[0].panAutomation.mark)
        // A curve that is off is marked as one that is there and does not play.
        assertEquals(AutomationMark.Off, strips[1].volume.mark)
        assertTrue(strips[1].volume.hasCurve)
        assertFalse(strips[1].volume.on)
        assertEquals(AutomationMark.None, strips[1].panAutomation.mark)
        assertEquals(AutomationMark.None, strips[2].volume.mark)
        assertFalse(strips[2].volume.hasCurve)
    }

    // --- A lane goes with its row --------------------------------------------------------------------------------------

    @Test
    fun aLaneClosesWithItsTrackAndStaysClosedWhenTheTrackComesBack() = test {
        viewModel.automation.onOpenLane(bassRow)
        assertNotNull(track(1).lane)

        viewModel.requestDeleteTrack(bass)
        viewModel.confirmDeleteTrack()

        assertEquals(listOf(drums, keys), ui().tracks.map { it.id })
        assertTrue(ui().tracks.all { it.lane == null })

        viewModel.undo()

        val back = track(1)
        assertEquals(bass, back.id)
        assertEquals(1, back.automationCount, "the track is back with its curve")
        assertNull(back.lane, "and its lane stays closed")
    }

    @Test
    fun aLaneClosesWhenItsTracksCreationIsUndone() = test {
        viewModel.addAudioTrack()
        val added = ui().tracks.last().id
        viewModel.automation.onOpenLane(RackTarget.Track(added))
        assertNotNull(ui().tracks.last().lane)

        viewModel.undo()
        assertEquals(3, ui().tracks.size)

        viewModel.redo()

        assertEquals(added, ui().tracks.last().id)
        assertNull(ui().tracks.last().lane)
    }

    // --- Undo ----------------------------------------------------------------------------------------------------------

    @Test
    fun anUndoneStepIsNamedWhereNoLaneShowsItAndSilentWhereOneDoes() = test {
        val received = collectMessages()
        val volume = AutomationTarget.TrackVolume(keys)
        viewModel.automation.onOpenLane(keysRow)
        viewModel.automation.onAddPoint(volume, Beats(4.0))
        assertEquals(1, assertNotNull(track(2).lane).pointCount)

        // The lane shows the curve: the step is seen and nothing is said.
        viewModel.undo()
        runCurrent()
        assertEquals(0, assertNotNull(track(2).lane).pointCount)
        assertEquals(emptyList(), received.map { it.text })

        viewModel.redo()
        runCurrent()
        assertEquals(emptyList(), received.map { it.text })

        // With the lane closed the step is named.
        viewModel.automation.onCloseLane(keysRow)
        viewModel.undo()
        runCurrent()
        assertEquals(listOf("Undone: Volume automation, Keys"), received.map { it.text })

        // And so it is while the lane shows another setting of the row.
        viewModel.automation.onOpenLane(keysRow)
        store.update { it.showing(keysRow, AutomationTarget.TrackPan(keys)) }
        viewModel.redo()
        runCurrent()
        assertEquals(listOf("Undone: Volume automation, Keys", "Redone: Volume automation, Keys"), received.map { it.text })
    }
}
