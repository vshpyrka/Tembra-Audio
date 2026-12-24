package audio.tembra.ui.timeline

import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.Project
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.effect
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.ui.automation.AutomationMark
import audio.tembra.ui.automation.AutomationTestTags
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.automation.PointSelection
import audio.tembra.ui.automation.ShowRequest
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.mixer.MixerHeight
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.platform.FakeAudioFilePicker
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.platform.FakeWindowControls
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.session.AutomationProjects
import audio.tembra.ui.session.AutomationProjects.with
import audio.tembra.ui.session.DrumsTestSession
import kotlin.math.round
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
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
 * where no lane shows it. And of a recorded pass (T066; contracts/automation-ui.md §9 to §11, spec FR-010, FR-035,
 * FR-036 d): the request to show a setting, which the Timeline acts on, the pass's notice among the screen's messages
 * and the lane of a setting while a pass holds its curve. And of the list of a lane's settings (T089, T091;
 * contracts/automation-ui.md §6, spec FR-012, FR-050, FR-062): the list a lane carries, the setting chosen from it,
 * and the line of a setting its effect is not using.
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

    // --- The list of a lane's settings (T089, T091; contracts/automation-ui.md §6) -------------------------------------------

    @Test
    fun aLaneCarriesTheListOfItsRowsSettingsAndShowsTheOneThatIsChosen() = test { bed ->
        viewModel.automation.onOpenLane(drumsRow)

        val list = assertNotNull(track(0).lane).settings
        assertEquals(listOf("Volume" to AutomationMark.On, "Pan" to AutomationMark.On), list.fixed.map { it.label to it.mark })
        assertEquals(listOf("Distortion · Drive", "Parametric EQ · Band 2 · Gain"), list.automated.map { it.label })
        assertEquals(listOf("Distortion", "Parametric EQ"), list.effects.map { it.label })
        assertEquals(listOf(4, 12), list.effects.map { it.entries.size })

        viewModel.automation.onChooseSetting(drumsRow, AutomationProjects.drive)

        val lane = assertNotNull(track(0).lane)
        assertEquals(AutomationProjects.drive, lane.target)
        assertEquals("Distortion · Drive", lane.title)
        assertEquals(project(bed).automation(AutomationProjects.drive), lane.curve, "the chosen setting's curve takes the place of the volume's")
        assertEquals(list, lane.settings, "the list is the row's, whichever setting is on show")

        // A setting without a curve: the lane draws its stored value.
        viewModel.automation.onChooseSetting(drumsRow, AutomationProjects.tone)
        val tone = assertNotNull(track(0).lane)
        assertNull(tone.curve)
        assertEquals(project(bed).plain(AutomationProjects.tone), tone.plain)

        // Spec FR-062: the setting a row showed last is the one its lane opens on next.
        viewModel.automation.onCloseLane(drumsRow)
        assertNull(track(0).lane)
        viewModel.automation.onOpenLane(drumsRow)
        assertEquals(AutomationProjects.tone, assertNotNull(track(0).lane).target)

        // A row without effects has none to list, and a row's list holds its own rack alone.
        viewModel.automation.onOpenLane(keysRow)
        assertTrue(assertNotNull(track(2).lane).settings.effects.isEmpty())
        viewModel.automation.onOpenLane(bassRow)
        assertEquals(listOf("Delay"), assertNotNull(track(1).lane).settings.effects.map { it.label })
        assertEquals(listOf("Volume" to AutomationMark.Off, "Pan" to AutomationMark.None), assertNotNull(track(1).lane).settings.fixed.map { it.label to it.mark })
    }

    @Test
    fun undoBringsARemovedEffectBackToTheListWithItsCurvesAndTheLaneStaysOnTheVolume() = test { bed ->
        viewModel.automation.onOpenLane(drumsRow)
        viewModel.automation.onChooseSetting(drumsRow, AutomationProjects.drive)
        assertEquals(AutomationProjects.drive, assertNotNull(track(0).lane).target)

        bed.session.edit(RemoveEffect(drumsRow, AutomationProjects.distortion))

        val without = assertNotNull(track(0).lane)
        assertEquals(AutomationProjects.drumsVolume, without.target)
        assertEquals(listOf("Parametric EQ"), without.settings.effects.map { it.label })
        assertEquals(listOf("Parametric EQ · Band 2 · Gain"), without.settings.automated.map { it.label }, "the drive's curve left with its effect")
        assertEquals(3, track(0).automationCount)

        viewModel.undo()

        val back = assertNotNull(track(0).lane)
        assertEquals(AutomationProjects.drumsVolume, back.target, "the lane stays on the volume: the setting was forgotten when it named nothing")
        assertEquals(listOf("Distortion", "Parametric EQ"), back.settings.effects.map { it.label })
        assertEquals(listOf("Distortion · Drive", "Parametric EQ · Band 2 · Gain"), back.settings.automated.map { it.label })
        assertEquals(4, track(0).automationCount)

        // Chosen again, the drive is shown again with the curve it had.
        viewModel.automation.onChooseSetting(drumsRow, AutomationProjects.drive)
        assertEquals(2, assertNotNull(track(0).lane).pointCount)
    }

    @Test
    fun aLaneSaysWhyItsSettingIsNotInUse() = test { bed ->
        viewModel.automation.onOpenLane(drumsRow)
        viewModel.automation.onChooseSetting(drumsRow, AutomationProjects.bandGain)
        val used = assertNotNull(track(0).lane)
        assertFalse(used.unused)
        assertNull(used.unusedReason)
        assertTrue(used.playing)

        // The band becomes a cut, which has no gain to move.
        val equaliser = assertIs<EqSettings>(assertNotNull(project(bed).effect(drumsRow, AutomationProjects.equaliser)).settings)
        assertNull(bed.session.edit(SetEffectSettings(drumsRow, AutomationProjects.equaliser, equaliser.withBand(1) { it.copy(type = EqBandType.LowCut) })))

        val lane = assertNotNull(track(0).lane)
        assertEquals(AutomationProjects.bandGain, lane.target, "the lane stays on the setting")
        assertTrue(lane.unused)
        assertEquals("Not in use: this band is a cut", lane.unusedReason)
        assertEquals(2, lane.pointCount, "its curve is kept")
        assertFalse(lane.playing)

        // A bell again: the curve plays as it did.
        viewModel.undo()
        val again = assertNotNull(track(0).lane)
        assertNull(again.unusedReason)
        assertTrue(again.playing)
    }

    // --- Points --------------------------------------------------------------------------------------------------------

    @Test
    fun withSnapOffAMovedPointStaysFourDpShortOfAPlaceTwoShareAtThePresentZoom() = test(
        AutomationProjects.automated().with(AutomationProjects.drumsVolume, 0.0 to 0.25f, 4.0 to 0.5f, 8.0 to 0.75f, 8.0 to 0.25f, 12.0 to 0.25f),
    ) { bed ->
        val volume = AutomationProjects.drumsVolume
        viewModel.setGrid(GridSize.Off)
        viewModel.automation.onOpenLane(drumsRow)
        // The viewport's zoom is in dp for a beat, so 4 dp are this many beats whatever the display's density is.
        val zoom = ui().viewport.pixelsPerBeat
        val touched = assertNotNull(project(bed).automation(volume)).points[1]

        viewModel.automation.onSelect(volume, 1, 1)
        viewModel.automation.onMovePoints(volume, 1, listOf(touched.copy(beats = Beats(9.0))))
        viewModel.automation.onSettle()

        assertEquals(8.0 - 4.0 / zoom, assertNotNull(project(bed).automation(volume)).points[1].beats.value, 1e-9, "beat 8 already holds two points")
    }

    @Test
    fun aPointBeyondTheLastClipIsKeptAndShownAndTheProjectIsNoLonger() = test {
        viewModel.automation.onOpenLane(keysRow)
        val before = ui().lengthBeats

        viewModel.automation.onAddPoint(AutomationTarget.TrackVolume(keys), Beats(64.0))

        val lane = assertNotNull(track(2).lane)
        assertEquals(listOf(Beats(64.0)), lane.curve?.points?.map { it.beats })
        assertEquals(PointSelection(AutomationTarget.TrackVolume(keys), 0, 1, of = 1), lane.selection, "the new point is selected, on the curve it made")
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

    // --- Show (spec FR-010, FR-036 d) --------------------------------------------------------------------------------------

    private fun project(bed: DrumsTestSession): Project = checkNotNull(bed.session.state.value.project)

    /** The request a control's "Show automation" leaves for [target], acted on as the Timeline's screen does when it is in front. */
    private fun TestScope.show(target: AutomationTarget) {
        viewModel.automation.onShow(target)
        viewModel.showAutomation(assertNotNull(ui().showRequest))
    }

    /** The scripted engine is rendering [beats]. */
    private fun at(bed: DrumsTestSession, beats: Double) {
        val frames = round(beats * SECONDS_PER_MINUTE / project(bed).tempo.bpm * SAMPLE_RATE).toLong()
        bed.engine.nextTransport.sampleRate = SAMPLE_RATE
        bed.engine.nextTransport.positionFrames = frames
        bed.engine.nextTransport.positionBeats = beats
        bed.engine.nextTransport.audiblePositionSeconds = frames.toDouble() / SAMPLE_RATE
    }

    @Test
    fun aRequestToShowASettingOpensItsRowsLaneOnItAndAsksForTheRowInView() = test { bed ->
        val pan = AutomationProjects.drumsPan
        viewModel.automation.onOpenLane(drumsRow)
        assertEquals(AutomationProjects.drumsVolume, assertNotNull(track(0).lane).target)
        viewModel.automation.onCloseLane(drumsRow)

        viewModel.automation.onShow(pan)
        val request = assertNotNull(ui().showRequest)
        assertEquals(ShowRequest(pan), request)
        assertNull(track(0).lane, "the request alone opens nothing: the Timeline acts on it once it is in front")

        viewModel.showAutomation(request)

        val shown = ui()
        assertNull(shown.showRequest, "taken")
        assertNull(store.state(project(bed)).request)
        assertEquals(pan, assertNotNull(shown.tracks[0].lane).target, "the lane is on the setting that was asked for")
        assertNull(shown.tracks[1].lane)
        assertEquals(drumsRow, shown.revealRow)
        assertTrue(shown.following, "the playhead's place is in view and followed")
        viewModel.rowRevealed()
        assertNull(ui().revealRow)

        // A request that is no longer the store's, acted on twice or left over from another screen, does nothing.
        viewModel.automation.onCloseLane(drumsRow)
        viewModel.showAutomation(request)
        assertNull(track(0).lane)
        assertNull(ui().revealRow)

        // A row whose lane is open on another setting shows the one asked for.
        viewModel.automation.onOpenLane(bassRow)
        show(AutomationTarget.TrackPan(bass))
        assertEquals(AutomationTarget.TrackPan(bass), assertNotNull(track(1).lane).target)
        assertEquals(bassRow, ui().revealRow)
    }

    @Test
    fun aRequestWithAStretchBringsTheStretchIntoView() = test { bed ->
        val volume = AutomationProjects.drumsVolume
        fun TestScope.showStretch(from: Double, to: Double): TimelineUiState {
            store.update { it.copy(request = ShowRequest(volume, ShowRequest.Stretch(Beats(from), Beats(to)))) }
            viewModel.showAutomation(assertNotNull(ui().showRequest))
            return ui()
        }
        fun TimelineUiState.holds(from: Double, to: Double) = viewport.xOf(Beats(from)) >= 0.0 && viewport.xOf(Beats(to)) <= viewport.widthPx
        viewModel.zoomTo(Beats(0.0), Beats(16.0))
        val before = ui().viewport
        assertFalse(ui().holds(40.0, 44.0))

        // A stretch that fits the width is scrolled to, at the zoom there is.
        var shown = showStretch(40.0, 44.0)
        assertTrue(shown.holds(40.0, 44.0), "from ${shown.viewport.scrollBeats} to ${shown.viewport.endBeats}")
        assertEquals(before.pixelsPerBeat, shown.viewport.pixelsPerBeat)
        assertFalse(shown.following, "the view stays on the stretch")
        assertEquals(volume, assertNotNull(shown.tracks[0].lane).target)

        // One that lies in view already leaves the view as it is.
        val resting = shown.viewport
        shown = showStretch(41.0, 43.0)
        assertEquals(resting, shown.viewport)

        // One longer than the view is zoomed out to, whole.
        shown = showStretch(4.0, 52.0)
        assertTrue(shown.holds(4.0, 52.0), "from ${shown.viewport.scrollBeats} to ${shown.viewport.endBeats}")
        assertTrue(shown.viewport.pixelsPerBeat < resting.pixelsPerBeat)
    }

    @Test
    fun showClosesTheRowsOwnInlineFormAndLowersTheMixerSheetAndLeavesPlaybackAlone() = test { bed ->
        val calls = bed.engine.calls.size
        viewModel.expandTrack(drums)
        assertEquals(drums, ui().expandedTrack)
        show(AutomationProjects.bassVolume)
        assertEquals(drums, ui().expandedTrack, "another row's form stays open")
        show(AutomationProjects.drumsPan)
        assertNull(ui().expandedTrack, "the row's own form gives its place to the lane")

        // A sheet at its full height drops to half, so that the lanes are seen above it.
        viewModel.lanesMeasured(TimelineLayout.Compact, 600.dp)
        viewModel.toggleMixer()
        viewModel.setMixerHeight(MixerHeight.Full)
        assertEquals(MixerHeight.Full, ui().mixer.height)
        show(AutomationProjects.drumsVolume)
        assertTrue(ui().mixer.open)
        assertEquals(MixerHeight.Half, ui().mixer.height)
        show(AutomationProjects.drumsPan)
        assertTrue(ui().mixer.open, "a sheet at half height stays")

        // Where the sheet has the one height (a phone held sideways) it closes.
        viewModel.lanesMeasured(TimelineLayout.Landscape, 300.dp)
        assertEquals(MixerHeight.Full, ui().mixer.height)
        show(AutomationProjects.drumsVolume)
        assertFalse(ui().mixer.open)

        assertFalse(bed.session.state.value.isPlaying)
        assertEquals(emptyList(), bed.engine.calls.drop(calls).filter { it == "play" || it == "pause" || it.startsWith("seek") }, "playback is not touched")
    }

    // --- A recorded pass (spec FR-035, FR-036) -------------------------------------------------------------------------------

    @Test
    fun aRecordedPassIsTheScreensMessageWithShowAndIsShownOnce() = test { bed ->
        val volume = AutomationProjects.drumsVolume
        val received = collectMessages()
        viewModel.automation.onArm(volume, true)
        at(bed, 1.0)
        bed.session.play()
        runCurrent()
        assertNull(bed.session.edit(SetGain(drums, GainDb(-12f))))
        at(bed, 2.0)
        bed.session.pause()
        runCurrent()

        val message = assertIs<TimelineMessage.Automation>(received.single())
        val notice = assertIs<AutomationNotice.Recorded>(message.notice)
        assertEquals("Recorded: Volume, Drums", message.text)
        assertEquals("Show", message.action)
        assertEquals(AutomationTestTags.NOTICE_SHOW, message.actionTag)

        assertTrue(viewModel.messageShown(message), "this screen shows it")
        assertNull(bed.session.state.value.automationNotice)
        assertFalse(viewModel.messageShown(message), "and no screen shows it again")
        assertTrue(viewModel.messageShown(TimelineMessage.SaveFailed), "any other message is the screen's own")

        viewModel.messageAction(message)
        assertEquals(ShowRequest(volume, ShowRequest.Stretch(notice.from, notice.to)), ui().showRequest)
        runCurrent()
        assertEquals(1, received.size)
    }

    @Test
    fun aLaneSaysThatItsSettingIsArmedAndShowsThePassesWorkingCurveWhileThePassHoldsIt() = test { bed ->
        val volume = AutomationProjects.drumsVolume
        viewModel.automation.onOpenLane(drumsRow)
        viewModel.automation.onSelect(volume, 1, 1)
        assertNotNull(assertNotNull(track(0).lane).selection)
        viewModel.automation.onArm(volume, true)
        assertTrue(assertNotNull(track(0).lane).armed)
        assertFalse(assertNotNull(track(0).lane).written)
        val stored = project(bed).automation(volume)

        at(bed, 1.0)
        bed.session.play()
        runCurrent()
        bed.session.grip(volume)
        assertNull(bed.session.edit(SetGain(drums, GainDb(-12f))))
        at(bed, 2.0)
        bed.session.release(volume)

        val lane = assertNotNull(track(0).lane)
        val working = assertNotNull(bed.session.state.value.passCurves[volume])
        assertTrue(lane.written)
        assertEquals(working, lane.curve, "the line is the pass's working curve")
        assertNotEquals(stored, lane.curve)
        assertEquals(stored, project(bed).automation(volume), "the document has not changed yet")
        assertNull(lane.selection, "no point of a line the pass holds is marked")
        assertTrue(lane.armed, "still armed: the hand may come back")
        assertTrue(assertNotNull(ui().mixer.strips.getOrNull(0)).volume.armed)

        bed.session.pause()
        val after = assertNotNull(track(0).lane)
        assertFalse(after.written)
        assertFalse(after.armed, "the pass disarmed what it wrote")
        assertEquals(project(bed).automation(volume), after.curve)
        assertNotEquals(stored, after.curve)
        assertNull(after.selection, "what was selected before the pass does not come back: its place may name another point now")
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

    private companion object {
        const val SAMPLE_RATE = 48_000
        const val SECONDS_PER_MINUTE = 60.0
    }
}
