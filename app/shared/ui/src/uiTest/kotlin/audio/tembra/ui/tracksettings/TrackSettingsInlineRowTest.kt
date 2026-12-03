package audio.tembra.ui.tracksettings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.plot.CompressorPlot
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.TrackId
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.effects.RackMessage
import audio.tembra.ui.navigation.TestViewModelFactory
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.TimelineLayout
import audio.tembra.ui.timeline.TimelineScreenContent
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.timeline.TimelineUiState
import audio.tembra.ui.timeline.TrackUi
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/** The expanded layout's inline settings (spec FR-041; T112, US6): the chevron expands under the header, the form sits inside, one row at a time. */
@OptIn(ExperimentalTestApi::class)
class TrackSettingsInlineRowTest {

    private class Owner : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore = ViewModelStore()
    }

    private val drums = TrackId("t1")
    private val bass = TrackId("t2")
    private val calls = mutableListOf<String>()

    private fun track(id: TrackId, name: String, colorIndex: Int) = TrackUi(
        id = id, name = name, label = InstrumentLabel.Drums, colorIndex = colorIndex, gainDb = GainDb.Unity,
        muted = false, soloed = false, audible = true, clips = persistentListOf(),
    )

    private fun state(expanded: TrackId?) = TimelineUiState(
        loaded = true, projectName = "Demo", tempo = Tempo(124), timeSignature = TimeSignature.FourFour,
        tracks = persistentListOf(track(drums, "Drums", 0), track(bass, "Bass", 1)), lengthBeats = Beats(64.0), lengthSeconds = 30.9677,
        viewport = TimelineViewport.fitted(800.0, 1.0, Beats(64.0), 4), isFirstContentReady = true, expandedTrack = expanded,
    )

    @Test
    fun theChevronOpensTheInlineRowUnderTheHeaderAndAnotherTrackReplacesIt() = runComposeUiTest {
        setContent {
            val owner = remember { Owner() }
            val factory = remember { TestViewModelFactory() }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    var expanded by remember { mutableStateOf<TrackId?>(null) }
                    TimelineScreenContent(
                        state = state(expanded),
                        callbacks = TimelineCallbacks.None.copy(onExpandTrack = { calls += "expand(${it?.value})"; expanded = it }),
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        layout = TimelineLayout.Expanded,
                        snackbarHostState = SnackbarHostState(),
                    )
                }
            }
        }
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.chevron(0)).performClick()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        onNodeWithTag(TrackSettingsTestTags.FORM).assertExists()
        // On a phone-sized window the open form pushes the second header below the fold; a tap must land on screen.
        onNodeWithTag(TimelineTestTags.TRACK_LIST).performScrollToNode(hasTestTag(TimelineTestTags.chevron(1)))
        onNodeWithTag(TimelineTestTags.chevron(1)).performClick()
        assertEquals(listOf("expand(t1)", "expand(t2)"), calls)
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        onNodeWithTag(TrackSettingsTestTags.CLOSE).performClick()
        assertEquals(listOf("expand(t1)", "expand(t2)", "expand(null)"), calls)
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertDoesNotExist()
    }

    /** The Timeline in a window [height] tall, the given state on show; a test changes [shown] under it. */
    private var shown by mutableStateOf(state(null))

    private fun ComposeUiTest.setTimeline(height: Dp) {
        setContent {
            val owner = remember { Owner() }
            val factory = remember { TestViewModelFactory() }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    Box(Modifier.requiredHeight(height)) {
                        TimelineScreenContent(
                            state = shown,
                            callbacks = TimelineCallbacks.None,
                            telemetry = ScriptedTransportTelemetry.stopped(0.0),
                            layout = TimelineLayout.Expanded,
                            snackbarHostState = SnackbarHostState(),
                        )
                    }
                }
            }
        }
    }

    /** The Timeline [width] wide at [fontScale] with the open track's settings inline. */
    private fun ComposeUiTest.setTimelineAt(width: Dp, fontScale: Float = 1f) {
        setContent {
            val owner = remember { Owner() }
            val factory = remember { TestViewModelFactory() }
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides owner,
                LocalMetroViewModelFactory provides factory,
                LocalDensity provides Density(base.density, fontScale),
            ) {
                TembraTheme {
                    // Pinned top-left: wider or taller than a phone's window, the host overflows to the right and below and the header column stays on screen.
                    Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(width, 900.dp)) {
                        TimelineScreenContent(
                            state = shown,
                            callbacks = TimelineCallbacks.None,
                            telemetry = ScriptedTransportTelemetry.stopped(0.0),
                            layout = TimelineLayout.Expanded,
                            snackbarHostState = SnackbarHostState(),
                        )
                    }
                }
            }
        }
    }

    /**
     * Spec FR-042 as amended: the inline form starts at the lanes' left edge, so the header column stays uncovered, its
     * controls in view and hittable beside the form, and the form ends at the right edge of the lanes.
     */
    @Test
    fun theInlineFormStartsAtTheLanesLeftEdgeAndLeavesTheHeaderColumnUncovered() = runComposeUiTest {
        shown = state(drums)
        setTimelineAt(width = 1200.dp)
        waitForIdle()
        val lane = onNodeWithTag(TimelineTestTags.lane(0)).getUnclippedBoundsInRoot()
        val header = onNodeWithTag(TimelineTestTags.header(0)).getUnclippedBoundsInRoot()
        val form = onNodeWithTag(TrackSettingsTestTags.INLINE).getUnclippedBoundsInRoot()
        assertEquals(lane.left.value, form.left.value, 0.5f, "the form does not start at the lanes' left edge")
        assertTrue(form.left >= header.right - 0.5.dp, "the form covers the header column")
        assertEquals(lane.right.value, form.right.value, 0.5f, "the form does not end at the lanes' right edge")
        // The open track's header and the next track's header stay in view and take taps.
        onNodeWithTag(TimelineTestTags.header(0)).assertIsDisplayed()
        onNodeWithTag(TimelineTestTags.chevron(0)).assertIsDisplayed().assertHasClickAction()
        onNodeWithTag(TimelineTestTags.mute(0)).assertIsDisplayed().assertHasClickAction()
        onNodeWithTag(TimelineTestTags.solo(0)).assertIsDisplayed().assertHasClickAction()
    }

    /** Spec 013 FR-063: the narrowest lanes area of a 840 dp window, at the largest font scale, clips nothing of the form. */
    @Test
    fun theInlineFormFitsTheNarrowestLanesAreaAtTheLargestFontScale() = runComposeUiTest {
        shown = state(drums).copy(expandedSection = 1)
        setTimelineAt(width = 760.dp, fontScale = 2f)
        waitForIdle()
        val form = onNodeWithTag(TrackSettingsTestTags.INLINE).getUnclippedBoundsInRoot()
        assertTrue(form.left >= 200.dp - 0.5.dp && form.right <= 760.dp + 0.5.dp, "the form leaves the lanes' area: $form")
        for (tag in listOf(EffectsTestTags.SECTION, EffectsTestTags.ADD, TrackSettingsTestTags.NAME)) {
            val bounds = onNodeWithTag(tag).getUnclippedBoundsInRoot()
            assertTrue(bounds.left >= form.left - 0.5.dp && bounds.right <= form.right + 0.5.dp, "$tag is clipped by the form's edges: $bounds in $form")
        }
    }

    /** True when the section's header lies inside the track list's own bounds. */
    private fun ComposeUiTest.sectionInTheList(): Boolean {
        val list = onNodeWithTag(TimelineTestTags.TRACK_LIST).getUnclippedBoundsInRoot()
        val header = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot()
        return header.top >= list.top - 1.dp && header.bottom <= list.bottom + 1.dp
    }

    /**
     * Feature 013 (spec FR-002, FR-003; T081): the inline form's "Effects" section is the track's rack, without the
     * history buttons, which are the Timeline toolbar's here.
     */
    @Test
    fun theInlineRowHoldsTheRackWithoutHistoryButtons() = runComposeUiTest {
        shown = state(drums)
        setTimeline(height = 900.dp)
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        onNodeWithTag(EffectsTestTags.SECTION).assertExists()
        onNodeWithTag(EffectsTestTags.ADD).assertExists()
        onNodeWithTag(EffectsTestTags.UNDO).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.REDO).assertDoesNotExist()
    }

    /** Spec FR-058 (T081): opened through "Effects", the inline form is scrolled so that its section is in the track list's view. */
    @Test
    fun openedThroughEffectsTheSectionIsBroughtIntoTheTrackListsView() = runComposeUiTest {
        // A window so short that the open form's section lies under the list's fold.
        shown = state(drums)
        setTimeline(height = 420.dp)
        waitForIdle()
        assertFalse(sectionInTheList(), "the section of a form opened at its top is already in view: the window is too tall for this test")
        shown = state(drums).copy(expandedSection = 1)
        waitForIdle()
        assertTrue(sectionInTheList(), "the section was not brought into the track list's view")
    }

    // --- The two forms over the real ViewModels (T120): one session, one racks' store, a ViewModel store per form ------

    private enum class Form { Screen, Inline }

    private val factory = TestViewModelFactory()
    private var form by mutableStateOf(Form.Screen)
    private var width by mutableStateOf(360.dp)
    private var track by mutableStateOf<TrackId?>(null)
    private val forwarded = mutableListOf<RackMessage>()

    /** The tracks whose inline row asked to be collapsed. */
    private val collapsed = mutableListOf<TrackId>()

    /**
     * One track's settings in the form [form] names, [width] wide: the settings screen as the nested entry shows it, or
     * the inline row as the track list does, each with the ViewModel store of its own entry, over the demo project
     * with [effect] on its first track. Without motion, so a card is open or closed at once.
     */
    private fun ComposeUiTest.setForms(effect: EffectType): TrackId {
        setContent {
            LaunchedEffect(factory) { factory.openDemo() }
            val screen = remember { Owner() }
            val inline = remember { Owner() }
            CompositionLocalProvider(LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                        val id = track
                        if (id != null) {
                            Box(Modifier.requiredSize(width, 700.dp)) {
                                when (form) {
                                    Form.Screen -> CompositionLocalProvider(LocalViewModelStoreOwner provides screen) {
                                        TrackSettingsScreen(trackId = id, onBack = {})
                                    }
                                    Form.Inline -> CompositionLocalProvider(LocalViewModelStoreOwner provides inline) {
                                        Column(Modifier.verticalScroll(rememberScrollState())) {
                                            // As in the track list: each track's row is a composition of its own, and all
                                            // of them are served by the one ViewModel of the Timeline's entry.
                                            key(id) {
                                                TrackSettingsInlineRow(trackId = id, onCollapse = { collapsed += id }, onMessage = { forwarded += it })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { factory.project != null }
        val first = factory.project!!.tracks.first().id
        runOnUiThread { factory.edit(AddEffect(RackTarget.Track(first), effect)) }
        track = first
        waitForIdle()
        return first
    }

    /** What the inline form's name field reads now; null while there is no form. */
    private fun ComposeUiTest.nameShown(): String? = onAllNodesWithTag(TrackSettingsTestTags.NAME).fetchSemanticsNodes().firstOrNull()
        ?.config?.getOrNull(SemanticsProperties.EditableText)?.text

    /**
     * The review's 3-2: every inline row is served by the Timeline's one ViewModel, which still holds the track of the
     * row before it until the new row's effect has pointed it at its own; the state follows a frame later. In no frame
     * does the new row show the other track: not its name, not its rack with its cards.
     */
    @Test
    fun aRowOpenedAfterAnotherTracksNeverShowsThatTracksNameOrRack() = runComposeUiTest {
        form = Form.Inline
        setForms(EffectType.Compressor)
        val (first, second) = factory.project!!.tracks
        assertEquals(first.name, nameShown())
        onNodeWithTag(EffectsTestTags.card(0)).assertExists()

        mainClock.autoAdvance = false
        track = second.id
        // Frame by frame until the row shows its own track: what each frame had on show.
        val frames = mutableListOf<Pair<String?, Boolean>>()
        do {
            mainClock.advanceTimeByFrame()
            frames += nameShown() to onAllNodesWithTag(EffectsTestTags.card(0)).fetchSemanticsNodes().isNotEmpty()
        } while (frames.last().first != second.name && frames.size < 20)
        assertEquals(second.name, frames.last().first, "the row never came to show its own track: $frames")
        assertTrue(frames.none { (name, _) -> name == first.name }, "a frame of ${second.name}'s row read ${first.name}'s name: $frames")
        assertTrue(frames.none { (_, rack) -> rack }, "a frame of ${second.name}'s row held ${first.name}'s rack: $frames")
        assertEquals(emptyList(), collapsed)
    }

    /**
     * The same frame, after the track of the row before was deleted: the ViewModel still says "closed" of that track, and
     * the new row must not take it for its own and ask to be collapsed.
     */
    @Test
    fun aRowOpenedAfterADeletedTracksIsNotCollapsed() = runComposeUiTest {
        form = Form.Inline
        setForms(EffectType.Reverb)
        val (first, second) = factory.project!!.tracks
        runOnUiThread { factory.edit(DeleteTrack(first.id)) }
        waitForIdle()
        assertEquals(listOf(first.id), collapsed, "the row of a deleted track asks to be collapsed")
        track = second.id
        waitForIdle()
        assertEquals(second.name, nameShown())
        assertEquals(listOf(first.id), collapsed, "the row opened next was collapsed for the track deleted before it")
    }

    /** The settings of the first effect of the first track's rack, as the project holds them now. */
    private fun firstEffect(): EffectSettings? = factory.project?.tracks?.first()?.effects?.chain?.firstOrNull()?.settings

    private fun drive(): Float = (firstEffect() as DistortionSettings).drive

    /**
     * Spec FR-006 (T120): a window resized across 840 dp moves the rack between the settings screen and the inline form
     * without losing the open card or the selected band, in both directions.
     */
    @Test
    fun aResizeAcross840KeepsTheOpenCardAndTheSelectedBand() = runComposeUiTest {
        setForms(EffectType.ParametricEq)
        onNodeWithTag(EffectsTestTags.band(0, 2)).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.cardHeader(0)).performScrollTo().performClick()
        onNodeWithTag(EffectsTestTags.band(0, 2)).performScrollTo().performClick()
        onNodeWithTag(EffectsTestTags.band(0, 2)).assertIsSelected()
        width = 900.dp
        form = Form.Inline
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        onNodeWithTag(EffectsTestTags.band(0, 2)).assertIsSelected()
        onNodeWithTag(EffectsTestTags.band(0, 0)).assertIsNotSelected()
        width = 360.dp
        form = Form.Screen
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.ROOT).assertExists()
        onNodeWithTag(EffectsTestTags.band(0, 2)).assertIsSelected()
    }

    /**
     * Spec FR-006 (T120): a control held while the rack moves between the two forms is replaced, so its drag ends as if
     * the finger had been lifted: the value it had reached is kept, as one undo step. A knob here; a curve handle in
     * [aHandleHeldThroughTheResizeEndsAsAReleaseWithItsValueKeptAsOneUndoStep].
     */
    @Test
    fun aControlHeldThroughTheResizeEndsAsAReleaseWithItsValueKeptAsOneUndoStep() = runComposeUiTest {
        setForms(EffectType.Distortion)
        onNodeWithTag(EffectsTestTags.cardHeader(0)).performScrollTo().performClick()
        val knob = EffectsTestTags.knob(0, "drive")
        onNodeWithTag(knob).performScrollTo()
        val start = drive()
        onNodeWithTag(knob).performTouchInput {
            down(center)
            moveBy(Offset(0f, -40.dp.toPx()))
            moveBy(Offset(0f, -40.dp.toPx()))
        }
        waitForIdle()
        val reached = drive()
        assertTrue(reached > start, "the drag did not turn Drive up: $reached from $start")
        width = 900.dp
        form = Form.Inline
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.INLINE).performTouchInput { up() }
        waitForIdle()
        assertEquals(reached, drive(), "the value the drag had reached is kept")
        runOnUiThread { factory.undo() }
        assertEquals(start, drive(), "the whole drag is one undo step")
        runOnUiThread { factory.undo() }
        assertNull(firstEffect(), "the step before the drag is the effect's own")
    }

    /**
     * Spec FR-006 (T120): a change of width that keeps the form leaves the dragged control in place, so the drag goes on
     * and is still one undo step when the finger lifts.
     */
    @Test
    fun aChangeOfWidthThatKeepsTheFormLeavesTheDragHeld() = runComposeUiTest {
        setForms(EffectType.Distortion)
        onNodeWithTag(EffectsTestTags.cardHeader(0)).performScrollTo().performClick()
        val knob = EffectsTestTags.knob(0, "drive")
        onNodeWithTag(knob).performScrollTo()
        val start = drive()
        onNodeWithTag(knob).performTouchInput {
            down(center)
            moveBy(Offset(0f, -30.dp.toPx()))
        }
        waitForIdle()
        val before = drive()
        assertTrue(before > start, "the drag did not turn Drive up: $before from $start")
        width = 400.dp
        waitForIdle()
        onNodeWithTag(knob).performTouchInput { moveBy(Offset(0f, -30.dp.toPx())) }
        waitForIdle()
        val after = drive()
        assertTrue(after > before, "the drag stopped at the change of width: $after after $before")
        onNodeWithTag(knob).performTouchInput { up() }
        waitForIdle()
        runOnUiThread { factory.undo() }
        assertEquals(start, drive(), "the drag across the change of width is one undo step")
    }

    private fun threshold(): Float = (firstEffect() as CompressorSettings).thresholdDb

    /** The compressor's Threshold handle, which moves sideways, with its card open and in view; a finger then drags it to the left. */
    private fun ComposeUiTest.holdTheThresholdHandle(): String {
        onNodeWithTag(EffectsTestTags.cardHeader(0)).performScrollTo().performClick()
        val handle = EffectsTestTags.handle(0, CompressorPlot.THRESHOLD)
        onNodeWithTag(handle).performScrollTo()
        onNodeWithTag(handle).performTouchInput {
            down(center)
            moveBy(Offset(-20.dp.toPx(), 0f))
            moveBy(Offset(-20.dp.toPx(), 0f))
        }
        waitForIdle()
        return handle
    }

    /**
     * Spec FR-006 (T120): a curve handle held while the rack moves between the two forms is replaced with its plot, so
     * its drag ends as if the finger had been lifted: the value it had reached is kept, in the project and so in the
     * sound, as one undo step.
     */
    @Test
    fun aHandleHeldThroughTheResizeEndsAsAReleaseWithItsValueKeptAsOneUndoStep() = runComposeUiTest {
        setForms(EffectType.Compressor)
        val start = threshold()
        holdTheThresholdHandle()
        val reached = threshold()
        assertTrue(reached < start, "the drag did not lower Threshold: $reached from $start")
        width = 900.dp
        form = Form.Inline
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        // The finger lifts over the new form: nothing there was holding it.
        onNodeWithTag(TrackSettingsTestTags.INLINE).performTouchInput { up() }
        waitForIdle()
        assertEquals(reached, threshold(), "the value the drag had reached is kept")
        // The card is still open in the new form, its handle at the value reached.
        onNodeWithTag(EffectsTestTags.handle(0, CompressorPlot.THRESHOLD)).assertExists()
        runOnUiThread { factory.undo() }
        assertEquals(start, threshold(), "the whole drag is one undo step")
        runOnUiThread { factory.undo() }
        assertNull(firstEffect(), "the step before the drag is the effect's own")
    }

    /**
     * Spec FR-006 (T120): a change of width that keeps the form leaves the dragged handle in place, so the drag goes on
     * under the same finger and is still one undo step when it lifts.
     */
    @Test
    fun aChangeOfWidthThatKeepsTheFormLeavesAHandlesDragHeld() = runComposeUiTest {
        setForms(EffectType.Compressor)
        val start = threshold()
        val handle = holdTheThresholdHandle()
        val before = threshold()
        assertTrue(before < start, "the drag did not lower Threshold: $before from $start")
        width = 400.dp
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.ROOT).assertExists()
        onNodeWithTag(handle).performTouchInput { moveBy(Offset(-30.dp.toPx(), 0f)) }
        waitForIdle()
        val after = threshold()
        assertTrue(after < before, "the drag stopped at the change of width: $after after $before")
        onNodeWithTag(handle).performTouchInput { up() }
        waitForIdle()
        assertEquals(after, threshold(), "lifting the finger changed the value")
        runOnUiThread { factory.undo() }
        assertEquals(start, threshold(), "the drag across the change of width is one undo step")
    }

    /**
     * Research R22 with spec FR-056 (T117, T150): the inline row hands its rack's messages to the Timeline's host, a
     * removal with its Undo, but not the overload notice, which the Timeline shows itself, once.
     */
    @Test
    fun theRowForwardsARemovalAndLeavesTheOverloadNoticeToTheTimeline() = runComposeUiTest {
        form = Form.Inline
        setForms(EffectType.Reverb)
        // Three under-runs between two readings raise the notice once the row's transport is open; until then a reading
        // only says where the count stands.
        var underRuns = 0
        waitUntil(timeoutMillis = 5_000) {
            runOnUiThread { factory.audioHealth(underRuns) }
            underRuns += 3
            factory.overloaded
        }
        waitForIdle()
        assertEquals(emptyList(), forwarded, "the overload notice is the Timeline's to show")
        assertTrue(factory.overloaded, "the notice waits for the Timeline, which the row did not answer for")
        onNodeWithTag(EffectsTestTags.cardMenu(0)).performScrollTo().performClick()
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_REMOVE)).performClick()
        waitForIdle()
        assertEquals(listOf("Reverb"), forwarded.map { (it as RackMessage.Removed).name })
        assertNull(firstEffect(), "the effect was removed")
        runOnUiThread { (forwarded.single() as RackMessage.Removed).undo() }
        assertEquals(EffectType.Reverb, factory.project?.tracks?.first()?.effects?.chain?.single()?.type, "the message's Undo brings it back")
    }

    /** Spec FR-058 with FR-057 (T121): the door of a track whose row lies out of the list's view brings that row, then its section, into view. */
    @Test
    fun theDoorOfATrackOutOfViewBringsItsSectionIntoView() = runComposeUiTest {
        val many = (1..8).map { track(TrackId("t$it"), "Track $it", it % 4) }
        shown = state(null).copy(tracks = many.toPersistentList())
        setTimeline(height = 420.dp)
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertDoesNotExist()
        shown = shown.copy(expandedTrack = TrackId("t8"), expandedSection = 1)
        waitForIdle()
        onNodeWithTag(TrackSettingsTestTags.INLINE).assertExists()
        assertTrue(sectionInTheList(), "the section of the last track was not brought into the track list's view")
    }
}
