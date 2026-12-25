package audio.tembra.ui.timeline

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.TrackId
import audio.tembra.ui.session.LiveTakeUi
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.transport.RecordButtonState
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.data.projects.OverviewStatus
import audio.tembra.ui.mixer.MixerAnchors
import audio.tembra.ui.mixer.MixerTestTags
import audio.tembra.ui.designsystem.enterKeyboardMode
import audio.tembra.ui.mixer.StripUi
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.theme.DawColors
import audio.tembra.ui.theme.LocalDawColors
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.DELETE_CONFIRM_TAG
import audio.tembra.ui.timeline.components.DELETE_DIALOG_TAG
import audio.tembra.ui.timeline.components.METRONOME_SHEET_TAG
import audio.tembra.ui.timeline.components.TEMPO_DIALOG_TAG
import audio.tembra.ui.pads.LocalDrumSequencerShown
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Timeline content at Compact and Expanded under a frozen clock, semantics before pixels
 * (contracts/timeline-screen.md; T079, User Story 1): the demo's tracks and clips, the chrome, the first-content
 * state, and the delete confirmation; since D1 (T141) the toolbar's tempo pill, the metronome sheet's signature, the
 * snap sheet and a ruler whose first bar nothing covers; since the owner's verdict (T151) the overview strip shown by
 * default and the overflow entry that hides it. The state is held so the callbacks that open sheets, change the grid
 * or show and hide the strip show their result, as the ViewModel's state does.
 */
@OptIn(ExperimentalTestApi::class)
class TimelineScreenTest {

    private val drumsId = TrackId("t1")
    private val padId = TrackId("t2")
    private val calls = mutableListOf<String>()
    private val screen = mutableStateOf(TimelineUiState())
    private val snackbarHostState = SnackbarHostState()
    /** A message the content shows through the host, as the stateful screen does; the result of the last one shown. */
    private val shown = mutableStateOf<TimelineMessage?>(null)
    private val results = mutableListOf<SnackbarResult>()

    private var manager: InputModeManager? = null
    private val callbacks = TimelineCallbacks.None.copy(
        onPlayPause = { calls += "play" },
        onConfirmDeleteTrack = { calls += "deleteConfirmed" },
        onDismissDeleteTrack = { calls += "deleteDismissed" },
        onOpenSheet = {
            calls += "sheet($it)"
            screen.value = screen.value.copy(sheet = it)
        },
        onMetronomeToggle = {
            calls += "metronomeToggle"
        },
        onMetronomeSettings = {
            calls += "metronomeSettings"
            screen.value = screen.value.copy(sheet = TimelineSheet.MetronomeSettings)
        },
        onTimeSignature = { calls += "signature(${it.label})" },
        onGrid = {
            calls += "grid(${it.label})"
            screen.value = screen.value.copy(grid = it)
        },
        onOverviewStripShown = {
            calls += "overviewStrip($it)"
            screen.value = screen.value.copy(overviewStripShown = it)
        },
        onScrollTo = { calls += "scrollTo" },
        onArm = { id ->
            calls += "arm(${id.value})"
            screen.value = screen.value.copy(tracks = screen.value.tracks.map { it.copy(armed = it.id == id && !it.armed, recordHere = it.id == id && !it.armed && !screen.value.recordInBar) }.toPersistentList())
        },
        onRecord = { calls += "record" },
        onSeek = { calls += "seek" },
        // Feature 014: the two kinds of track and the ways into the sequencer.
        onAddTrack = { calls += "addAudioTrack" },
        onAddDrumTrack = { calls += "addDrumTrack" },
        onOpenPads = { calls += "pads(${it.value})" },
        onOpenPattern = { calls += "openPattern(${it.value})" },
        onDuplicateClip = { calls += "duplicate(${it.value})" },
        onAddPattern = { calls += "addPattern(${it.value})" },
        // Feature 012: the mixer's open state, strips and anchors as the ViewModel would hold them.
        onMixerToggle = {
            calls += "mixerToggle"
            val strips = screen.value.tracks.mapIndexed { index, track ->
                StripUi(track.id, index, index + 1, track.name, track.colorIndex, track.gainDb, track.pan, track.muted, track.soloed, track.audible)
            }.toPersistentList()
            screen.value = screen.value.copy(mixer = screen.value.mixer.copy(open = !screen.value.mixer.open, strips = strips))
        },
        onLanesMeasured = { layout, height ->
            screen.value = screen.value.copy(mixer = screen.value.mixer.copy(anchors = MixerAnchors.of(layout, height)))
        },
    )

    private fun demoState(ready: Boolean = true): TimelineUiState {
        val status = if (ready) OverviewStatus.Ready else OverviewStatus.Building(0.2f)
        val drums = TrackUi(
            id = drumsId, name = "Drums", label = InstrumentLabel.Drums, colorIndex = 0, gainDb = GainDb.Unity, muted = false, soloed = false, audible = true,
            clips = persistentListOf(FakeOverviews.clip("c1", "drums", 0.0, 64.0, status = status, withOverview = ready)),
        )
        val pad = TrackUi(
            id = padId, name = "Pad", label = InstrumentLabel.Synth, colorIndex = 3, gainDb = GainDb(-2.4f), muted = true, soloed = false, audible = false,
            clips = persistentListOf(FakeOverviews.clip("c2", "pad", 0.0, 32.0), FakeOverviews.clip("c3", "pad", 32.0, 32.0)),
        )
        return TimelineUiState(
            loaded = true,
            projectName = "Demo project",
            tempo = Tempo(124),
            timeSignature = TimeSignature.FourFour,
            tracks = persistentListOf(drums, pad),
            lengthBeats = Beats(64.0),
            lengthSeconds = 64.0 * 60.0 / 124.0,
            viewport = TimelineViewport.fitted(widthPx = 800.0, densityScale = 1.0, projectLengthBeats = Beats(64.0), beatsPerBar = 4),
            isFirstContentReady = ready,
        )
    }

    /**
     * The screen over [state] at [layout]; [width] fixes the window's width whatever the device's (a phone's 360 dp, or
     * an expanded window's 900 dp, which may hang past a phone's edges), [daw] swaps the DAW colours.
     */
    private fun ComposeUiTest.setScreen(state: TimelineUiState, layout: TimelineLayout, width: Dp? = null, daw: DawColors? = null, drumSequencer: Boolean = true) {
        screen.value = state
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                manager = LocalInputModeManager.current
                CompositionLocalProvider(LocalDawColors provides (daw ?: LocalDawColors.current), LocalDrumSequencerShown provides drumSequencer) {
                    Box(if (width != null) Modifier.requiredWidth(width).fillMaxHeight() else Modifier) {
                        LaunchedEffect(shown.value) {
                            val message = shown.value ?: return@LaunchedEffect
                            results += snackbarHostState.showSnackbar(message.text, actionLabel = message.action, duration = SnackbarDuration.Long)
                        }
                        TimelineScreenContent(
                            state = screen.value,
                            callbacks = callbacks,
                            telemetry = ScriptedTransportTelemetry.stopped(0.0),
                            layout = layout,
                            snackbarHostState = snackbarHostState,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun compactShowsTheDemoWithHeaderStripsAboveTheLanes() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Compact)
        onNodeWithTag(TimelineTestTags.ROOT).assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, READY))
        onNodeWithTag(TimelineTestTags.READY_MARKER).assertExists()
        onNodeWithTag(TimelineTestTags.TOOLBAR).assertExists()
        onNodeWithTag(PerfAnchors.TIMELINE_RULER).assertExists()
        // The tempo pill sits in the toolbar between redo and the overflow button (spec FR-036, FR-055, D1).
        val redo = onNodeWithTag(TimelineTestTags.REDO).getUnclippedBoundsInRoot()
        val tempo = onNodeWithTag(TimelineTestTags.TOOLBAR_TEMPO).assertContentDescriptionEquals("Tempo 124 beats per minute").getUnclippedBoundsInRoot()
        val overflow = onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).getUnclippedBoundsInRoot()
        val toolbar = onNodeWithTag(TimelineTestTags.TOOLBAR).getUnclippedBoundsInRoot()
        assertTrue(tempo.left >= redo.right && tempo.right <= overflow.left, "the tempo pill $tempo is not between redo $redo and the overflow $overflow")
        assertTrue(tempo.top >= toolbar.top && tempo.bottom <= toolbar.bottom, "the tempo pill $tempo is not in the toolbar $toolbar")
        // The overview strip shows by default, the one always-visible zoom control (spec FR-015; T151).
        onNodeWithTag(TimelineTestTags.OVERVIEW).assertExists()
        onNodeWithTag(TimelineTestTags.header(0)).assertContentDescriptionEquals("Drums, Drums, +0.0dB").assertHeightIsEqualTo(56.dp)
        onNodeWithTag(TimelineTestTags.header(1)).assertContentDescriptionEquals("Pad, Synth, −2.4dB, muted")
        onNodeWithTag(TimelineTestTags.gain(0), useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.lane(0)).assertHeightIsEqualTo(88.dp)
        onNodeWithTag(TimelineTestTags.clip(0)).assertContentDescriptionEquals("drums, track 1, bar 1 beat 1, 31 seconds")
        onNodeWithTag(TimelineTestTags.clip(2)).assertContentDescriptionEquals("pad, track 2, bar 9 beat 1, 15 seconds")
        onNodeWithTag(TimelineTestTags.PLAYHEAD).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1.1"))
        onNodeWithTag(PerfAnchors.TRANSPORT_READOUT).assertExists()
        onNodeWithTag(PerfAnchors.TRANSPORT_READOUT).assertContentDescriptionEquals("00:00.00 of 00:30.00")
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).assertIsEnabled().performClick()
        assertEquals(listOf("play"), calls)
    }

    @Test
    fun expandedPinsTheHeaderColumnWithTheGainReadout() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Expanded)
        onNodeWithTag(TimelineTestTags.header(0)).assertWidthIsEqualTo(200.dp).assertHeightIsEqualTo(96.dp)
        onNodeWithTag(TimelineTestTags.gain(0), useUnmergedTree = true).assertExists()
        onNodeWithTag(TimelineTestTags.lane(1)).assertHeightIsEqualTo(96.dp)
        onNodeWithTag(TimelineTestTags.clip(1)).assertExists()
    }

    @Test
    fun theWidestAndTheClosestZoomBothRenderTheClips() = runComposeUiTest {
        val widest = demoState()
        setScreen(widest.copy(viewport = widest.viewport.fit()), TimelineLayout.Compact)
        onNodeWithTag(TimelineTestTags.clip(0)).assertExists()
        onNodeWithTag(TimelineTestTags.clip(2)).assertExists()
    }

    @Test
    fun theClosestZoomShowsOnlyWhatIsInView() = runComposeUiTest {
        val base = demoState()
        val closest = base.viewport.withZoom(audio.tembra.core.project.ZoomLevel(base.viewport.closestPixelsPerBeat))
        setScreen(base.copy(viewport = closest), TimelineLayout.Compact)
        onNodeWithTag(TimelineTestTags.clip(0)).assertExists()
        onNodeWithTag(TimelineTestTags.clip(2)).assertDoesNotExist()
    }

    /**
     * The ruler carries bars and time only (spec FR-013, D1): on expanded windows the 200 dp over the header column stays
     * empty and the canvas starts and ends where the lanes do, with the full toolbar's tempo pill before the metronome
     * button (FR-017, FR-036).
     */
    @Test
    fun expandedKeepsTheHeaderColumnSlotEmptyAndTheCanvasAligned() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Expanded, width = 900.dp)
        onNodeWithTag("timeline.ruler.tempo").assertDoesNotExist()
        onNodeWithTag("timeline.ruler.signature").assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.header(1)).assertWidthIsEqualTo(200.dp)
        val ruler = onNodeWithTag(PerfAnchors.TIMELINE_RULER).getUnclippedBoundsInRoot()
        val lane = onNodeWithTag(TimelineTestTags.lane(0)).getUnclippedBoundsInRoot()
        val header = onNodeWithTag(TimelineTestTags.header(0)).getUnclippedBoundsInRoot()
        assertTrue(abs((ruler.left - lane.left).value) < 0.5f, "the ruler's canvas starts at ${ruler.left}, the lanes at ${lane.left}")
        assertTrue(abs((ruler.right - lane.right).value) < 0.5f, "the ruler's canvas ends at ${ruler.right}, the lanes at ${lane.right}")
        assertTrue(abs((ruler.left - header.right).value) < 0.5f, "the canvas does not start at the header column's edge ${header.right}")
        val slot = with(density) { Rect(header.left.toPx(), ruler.top.toPx(), ruler.left.toPx(), ruler.bottom.toPx()) }
        val inSlot = onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.overlaps(slot) }
        assertEquals(emptyList(), inSlot, "nothing sits in the ruler's header-column slot $slot")
        val tempo = onNodeWithTag(TimelineTestTags.TOOLBAR_TEMPO).getUnclippedBoundsInRoot()
        // No metronome button and no Snap pill in the row: the transport bar's button and the overflow's Snap row serve.
        onNodeWithTag("timeline.toolbar.metronomeSettings").assertDoesNotExist()
        onNodeWithTag("timeline.toolbar.grid").assertDoesNotExist()
        assertTrue(tempo.right <= onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).getUnclippedBoundsInRoot().left, "the tempo pill $tempo is not before the overflow")
    }

    /** The tempo pill opens the dialog (spec FR-036); the metronome sheet's menu changes the signature (FR-037, FR-039; D1). */
    @Test
    fun theToolbarTempoPillOpensTheDialogAndTheSheetsSignatureMenuChangesTheSignature() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Compact)
        mainClock.autoAdvance = true // the dialog, the menus and the sheet are popups that need frames to appear
        onNodeWithTag(TimelineTestTags.TOOLBAR_TEMPO).performClick()
        assertEquals(listOf("sheet(TempoDialog)"), calls)
        onNodeWithTag(TEMPO_DIALOG_TAG).assertExists()
        screen.value = screen.value.copy(sheet = null)
        waitForIdle()
        onNodeWithTag(PerfAnchors.TRANSPORT_METRONOME).performClick()
        onNodeWithTag(METRONOME_SHEET_TAG).assertExists()
        onNodeWithTag(TimelineTestTags.METRONOME_SHEET_SIGNATURE).performClick()
        onNodeWithTag("${TimelineTestTags.METRONOME_SHEET_SIGNATURE}.${TimeSignature.ThreeFour.id}").performClick()
        assertEquals(listOf("sheet(TempoDialog)", "metronomeSettings", "signature(3/4)"), calls)
    }

    /** On a wide window the overflow's "Snap: 1/16" opens the same snap sheet as on a phone (the pill left the row). */
    @Test
    fun theWideOverflowSnapRowOpensTheSnapSheet() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Expanded, width = 900.dp)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        onNodeWithTag(TimelineTestTags.OVERFLOW_SNAP).assertTextEquals("Snap: 1/16").performClick()
        onNodeWithTag(TimelineTestTags.SNAP_SHEET).assertExists()
        assertEquals(listOf("sheet(GridMenu)"), calls)
    }

    /** The sheet's switch carries the click's state and sends the toggle; other settings are not gated by it. */
    @Test
    fun theMetronomeSheetsSwitchTogglesTheClick() = runComposeUiTest {
        setScreen(demoState().copy(sheet = TimelineSheet.MetronomeSettings), TimelineLayout.Compact)
        mainClock.autoAdvance = true
        onNodeWithTag(PerfAnchors.TIMELINE_METRONOME_SWITCH)
            .assertContentDescriptionEquals("Metronome")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
            .assertIsOff()
            .performClick()
        assertEquals(listOf("metronomeToggle"), calls)
        screen.value = screen.value.copy(metronomeOn = true)
        waitForIdle()
        onNodeWithTag(PerfAnchors.TIMELINE_METRONOME_SWITCH)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On"))
            .assertIsOn()
        onNodeWithTag(TimelineTestTags.METRONOME_SHEET_SIGNATURE).assertIsEnabled()
    }

    @Test
    fun anOpenTempoDialogAndTheMetronomeSheetRender() = runComposeUiTest {
        setScreen(demoState().copy(sheet = TimelineSheet.TempoDialog), TimelineLayout.Compact)
        onNodeWithTag(TEMPO_DIALOG_TAG).assertExists()
        screen.value = screen.value.copy(sheet = TimelineSheet.MetronomeSettings)
        mainClock.autoAdvance = true
        onNodeWithTag(METRONOME_SHEET_TAG).assertExists()
        onNodeWithTag(TimelineTestTags.METRONOME_SHEET_SIGNATURE).assertContentDescriptionEquals("Time signature, 4/4")
        onNodeWithTag(TEMPO_DIALOG_TAG).assertDoesNotExist()
    }

    /**
     * On a phone the overflow's "Snap: 1/16" opens the snap sheet; choosing Bar there draws the snap lines a bar apart
     * at once (spec FR-018, FR-055, D1). The lane's tokens are swapped for opaque stand-ins so a snap column reads
     * unambiguously, and its only clip lies out of view.
     */
    @Test
    fun theOverflowSnapEntryOpensTheSheetAndTheChoiceDrawsTheLines() = runComposeUiTest {
        val dpPerBeat = 10.0
        val scale = density.density.toDouble()
        val track = TrackUi(
            id = drumsId, name = "Drums", label = InstrumentLabel.Drums, colorIndex = 0, gainDb = GainDb.Unity, muted = false, soloed = false, audible = true,
            clips = persistentListOf(FakeOverviews.clip("c1", "drums", 120.0, 8.0)),
        )
        val state = demoState().copy(
            tracks = persistentListOf(track), lengthBeats = Beats(128.0),
            viewport = TimelineViewport(pixelsPerBeat = dpPerBeat, scrollBeats = Beats.Zero, widthPx = 360.0 * scale, densityScale = scale, projectLengthBeats = Beats(128.0)),
        )
        setScreen(state, TimelineLayout.Compact, width = 360.dp, daw = gridColors)
        mainClock.autoAdvance = true
        val fine = snapLineColumns()
        assertTrue(fine.size > 30, "1/16 at 10 dp a beat draws the eighths, 5 dp apart: $fine")
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        onNodeWithTag(TimelineTestTags.OVERFLOW_SNAP).assertTextEquals("Snap: 1/16").performClick()
        onNodeWithTag(TimelineTestTags.SNAP_SHEET).assertExists()
        onNodeWithTag(TimelineTestTags.snapSheetCheck(GridSize.Sixteenth), useUnmergedTree = true).assertExists()
        onNodeWithTag(TimelineTestTags.snapSheetRow(GridSize.Bar)).performClick()
        waitForIdle()
        onNodeWithTag(TimelineTestTags.SNAP_SHEET).assertDoesNotExist()
        assertEquals(listOf("sheet(GridMenu)", "grid(Bar)", "sheet(null)"), calls)
        val bars = snapLineColumns()
        assertTrue(bars.size in 8..10, "Bar at 10 dp a beat draws a line every 40 dp across 360 dp: $bars")
        bars.zipWithNext { a, b -> b - a }.forEach { gap -> assertTrue(abs(gap - 40 * density.density) <= 1.5f, "bar lines $gap px apart in $bars") }
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        onNodeWithTag(TimelineTestTags.OVERFLOW_SNAP).assertTextEquals("Snap: Bar")
    }

    /**
     * The owner's verdict on D1 (spec FR-015, FR-055; T151): the strip shows by default between the lanes and the
     * transport bar, inset from the window's sides by at least the 16 dp page margin, and its intents reach the
     * callbacks; the overflow's "Overview strip" row is checked while it shows, a tap hides it (the callback gets
     * `false`), and then neither the strip nor the check is there until a second tap brings both back.
     */
    @Test
    fun theOverflowEntryShowsAndHidesTheStrip() = runComposeUiTest {
        val base = demoState()
        setScreen(base.copy(viewport = base.viewport.zoomAround(0.0, 4.0)), TimelineLayout.Compact)
        mainClock.autoAdvance = true
        val root = onNodeWithTag(TimelineTestTags.ROOT).getUnclippedBoundsInRoot()
        val strip = onNodeWithTag(TimelineTestTags.OVERVIEW).assertHeightIsEqualTo(24.dp).getUnclippedBoundsInRoot()
        val tracks = onNodeWithTag(TimelineTestTags.TRACK_LIST).getUnclippedBoundsInRoot()
        val bar = onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).getUnclippedBoundsInRoot()
        assertTrue(strip.top >= tracks.bottom - 0.5.dp, "the strip $strip overlaps the lanes $tracks")
        assertTrue(strip.bottom <= bar.top, "the strip $strip is not above the transport bar $bar")
        // One pixel of rounding room at the test devices' densities.
        val margin = 16.dp - with(density) { 1.toDp() }
        assertTrue(strip.left - root.left >= margin && root.right - strip.right >= margin, "the strip $strip is not inset 16 dp in the window $root")
        // A tap outside the window centres it there: a scroll through the strip's callback.
        onNodeWithTag(TimelineTestTags.OVERVIEW).performTouchInput { click(Offset(width * 0.9f, height / 2f)) }
        assertTrue("scrollTo" in calls, "the strip's tap reached no scroll: $calls")

        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        onNodeWithTag(TimelineTestTags.OVERFLOW_OVERVIEW_STRIP).assertTextEquals(TimelineCopy.overviewStrip).assertIsSelected()
        onNodeWithTag("${TimelineTestTags.OVERFLOW_OVERVIEW_STRIP}.check", useUnmergedTree = true).assertExists()
        onNodeWithTag(TimelineTestTags.OVERFLOW_OVERVIEW_STRIP).performClick()
        onNodeWithTag(TimelineTestTags.OVERVIEW).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.OVERVIEW_WINDOW).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).assertIsDisplayed()

        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        onNodeWithTag(TimelineTestTags.OVERFLOW_OVERVIEW_STRIP).assertIsNotSelected()
        onNodeWithTag("${TimelineTestTags.OVERFLOW_OVERVIEW_STRIP}.check", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.OVERFLOW_OVERVIEW_STRIP).performClick()
        onNodeWithTag(TimelineTestTags.OVERVIEW).assertExists()
        assertEquals(listOf("overviewStrip(false)", "overviewStrip(true)"), calls.filter { it.startsWith("overviewStrip") })
    }

    /** A device that hid the strip (spec FR-015; T151): no strip, no window, and the overflow row reads unchecked. */
    @Test
    fun aHiddenStripLeavesNoNodeAndNoCheck() = runComposeUiTest {
        setScreen(demoState().copy(overviewStripShown = false), TimelineLayout.Compact)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.OVERVIEW).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.OVERVIEW_WINDOW).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        onNodeWithTag(TimelineTestTags.OVERFLOW_OVERVIEW_STRIP).assertIsNotSelected()
        onNodeWithTag("${TimelineTestTags.OVERFLOW_OVERVIEW_STRIP}.check", useUnmergedTree = true).assertDoesNotExist()
        assertEquals(emptyList(), calls)
    }

    /**
     * The owner's D1 finding: on a 360 dp phone nothing covers the ruler's first bar. With a bar 100 dp wide the
     * canvas starts at the window's edge and no control lies over its first 100 dp (spec FR-013, FR-055).
     */
    @Test
    fun theRulerFirstBarIsNeverCoveredAt360dp() = runComposeUiTest {
        val scale = density.density.toDouble()
        val state = demoState().copy(
            viewport = TimelineViewport(pixelsPerBeat = 25.0, scrollBeats = Beats.Zero, widthPx = 360.0 * scale, densityScale = scale, projectLengthBeats = Beats(64.0)),
        )
        setScreen(state, TimelineLayout.Compact, width = 360.dp)
        val root = onNodeWithTag(TimelineTestTags.ROOT).getUnclippedBoundsInRoot()
        val ruler = onNodeWithTag(PerfAnchors.TIMELINE_RULER).getUnclippedBoundsInRoot()
        assertTrue(abs((ruler.left - root.left).value) < 0.5f, "the ruler's canvas starts at ${ruler.left}, not at the window's edge ${root.left}")
        val firstBar = with(density) { Rect(ruler.left.toPx(), ruler.top.toPx(), (ruler.left + 100.dp).toPx(), ruler.bottom.toPx()) }
        val covering = onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.overlaps(firstBar) }
        assertEquals(emptyList(), covering, "controls over the ruler's first bar $firstBar")
        onNodeWithTag(TimelineTestTags.TOOLBAR_TEMPO).assertIsDisplayed()
        onNodeWithTag(TimelineTestTags.OVERVIEW).assertIsDisplayed()
    }

    @Test
    fun firstContentWaitsForTheOverviews() = runComposeUiTest {
        setScreen(demoState(ready = false), TimelineLayout.Compact)
        onNodeWithTag(TimelineTestTags.ROOT).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, LOADING))
        onNodeWithTag(TimelineTestTags.READY_MARKER).assertDoesNotExist()
    }

    @Test
    fun anEmptyProjectShowsTheInvitationAndDisablesNothingOnTheTransport() = runComposeUiTest {
        setScreen(TimelineUiState(loaded = true, isFirstContentReady = true), TimelineLayout.Compact)
        onNodeWithTag(TimelineTestTags.EMPTY).assertExists()
        onNodeWithTag(TimelineTestTags.lane(0)).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).assertExists()
        onNodeWithTag(PerfAnchors.TRANSPORT_SKIP_START).assertIsEnabled()
    }

    @Test
    fun noProjectDisablesTheTransportAndTheToolbar() = runComposeUiTest {
        setScreen(TimelineUiState(), TimelineLayout.Compact)
        onNodeWithTag(TimelineTestTags.ROOT).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, LOADING))
        onNodeWithTag(PerfAnchors.TRANSPORT_SKIP_START).assertIsNotEnabled()
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK).assertIsNotEnabled()
        onNodeWithTag(TimelineTestTags.TOOLBAR_TEMPO).assertIsNotEnabled()
    }

    @Test
    fun aPendingDeleteShowsTheDialogNamingTheTrack() = runComposeUiTest {
        setScreen(demoState().copy(confirmDelete = padId), TimelineLayout.Compact)
        onNodeWithTag(DELETE_DIALOG_TAG).assertExists()
        onNodeWithText("\"Pad\" and its clips are removed. Undo restores it.").assertExists()
        onNodeWithTag(DELETE_CONFIRM_TAG).performClick()
        assertEquals(listOf("deleteConfirmed"), calls)
    }

    @Test
    fun playingStateShowsPauseAndTheAudiblePosition() = runComposeUiTest {
        setScreen(demoState().copy(playback = PlaybackState.Playing, positionBeats = Beats(8.0), positionSeconds = 8.0 * 60.0 / 124.0), TimelineLayout.Compact)
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).assertContentDescriptionEquals("Pause")
        onNodeWithTag(TimelineTestTags.PLAYHEAD).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "3.1"))
    }

    // --- Drum tracks (feature 014, User Story 2; T063) ------------------------------------------------------------------

    /** The demo with a drum track below it: "Drums 2" with one pattern clip of two bars from the start. */
    private fun drumState(): TimelineUiState {
        val base = demoState()
        val drums = PatternClipFixtures.drumTrack(PatternClipFixtures.clip(), name = "Drums 2", colorIndex = 4)
        return base.copy(tracks = (base.tracks + drums).toPersistentList())
    }

    @Test
    fun plusTrackOpensAMenuWithAudioTrackAndDrumTrack() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Compact)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.ADD_TRACK).performClick()
        assertTrue(calls.isEmpty(), "the button adds nothing by itself: $calls")
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK_AUDIO).assertTextEquals("Audio track")
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK_DRUM).assertTextEquals("Drum track").performClick()
        assertEquals(listOf("addDrumTrack"), calls)
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK_DRUM).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.ADD_TRACK).performClick()
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK_AUDIO).performClick()
        assertEquals(listOf("addDrumTrack", "addAudioTrack"), calls)
    }

    @Test
    fun theEmptyProjectsInvitationOffersTheSameTwoTracks() = runComposeUiTest {
        setScreen(TimelineUiState(loaded = true, isFirstContentReady = true), TimelineLayout.Compact)
        mainClock.autoAdvance = true
        onNodeWithTag("${TimelineTestTags.EMPTY}.addTrack").performClick()
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK_AUDIO).assertTextEquals("Audio track")
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK_DRUM).assertTextEquals("Drum track").performClick()
        assertEquals(listOf("addDrumTrack"), calls)
    }

    @Test
    fun aDrumTracksRowCarriesThePadsButtonItsPatternClipAndItsOwnMenu() = runComposeUiTest {
        setScreen(drumState(), TimelineLayout.Compact)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.arm(2)).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.patternClip(0)).assertContentDescriptionEquals("Pattern 1, pattern, Drums 2, bar 1, 2 bars")
        onNodeWithTag(TimelineTestTags.pads(2)).performClick()
        onNodeWithTag(TimelineTestTags.trackMenu(2)).performClick()
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.addAudio").assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_PADS).performClick()
        onNodeWithTag(TimelineTestTags.trackMenu(2)).performClick()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_ADD_PATTERN).performClick()
        assertEquals(listOf("pads(d1)", "pads(d1)", "addPattern(d1)"), calls)
    }

    @Test
    fun theOverflowOffersEditPatternWhileAPatternClipIsSelected() = runComposeUiTest {
        setScreen(drumState().copy(selection = Selection.ClipSelected(PatternClipFixtures.drumTrackId, ClipId("p1"))), TimelineLayout.Compact)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).assertExists()
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        onNodeWithTag(TimelineTestTags.OVERFLOW_FOLLOW_TEMPO).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_OVERFLOW_EDIT_PATTERN).assertTextEquals("Edit pattern").assertIsEnabled().performClick()
        assertEquals(listOf("openPattern(p1)"), calls)
    }

    @Test
    fun theOverflowOffersDuplicateAfterEditPatternWhileAPatternClipIsSelected() = runComposeUiTest {
        setScreen(drumState().copy(selection = Selection.ClipSelected(PatternClipFixtures.drumTrackId, ClipId("p1"))), TimelineLayout.Compact)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        val edit = onNodeWithTag(PerfAnchors.TIMELINE_OVERFLOW_EDIT_PATTERN).fetchSemanticsNode().boundsInRoot
        val duplicate = onNodeWithTag(PerfAnchors.TIMELINE_OVERFLOW_DUPLICATE).assertTextEquals("Duplicate").assertIsEnabled().fetchSemanticsNode().boundsInRoot
        assertTrue(duplicate.top >= edit.bottom - 0.5f, "Duplicate at $duplicate does not follow Edit pattern at $edit")
        onNodeWithTag(PerfAnchors.TIMELINE_OVERFLOW_DUPLICATE).performClick()
        assertEquals(listOf("duplicate(p1)"), calls)
    }

    @Test
    fun withoutASelectedPatternClipTheOverflowHasNoEditPattern() = runComposeUiTest {
        setScreen(drumState().copy(selection = Selection.TrackSelected(PatternClipFixtures.drumTrackId)), TimelineLayout.Expanded, width = 900.dp)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        onNodeWithTag(TimelineTestTags.OVERFLOW_SNAP).assertExists()
        onNodeWithTag(PerfAnchors.TIMELINE_OVERFLOW_EDIT_PATTERN).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_OVERFLOW_DUPLICATE).assertDoesNotExist()
    }

    @Test
    fun whileATakeRunsEditPatternIsUnavailable() = runComposeUiTest {
        val state = drumState().copy(selection = Selection.ClipSelected(PatternClipFixtures.drumTrackId, ClipId("p1")), takeRunning = true)
        setScreen(state, TimelineLayout.Compact)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.PATTERN_HANDLE).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.pads(2)).assertIsNotEnabled()
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        onNodeWithTag(PerfAnchors.TIMELINE_OVERFLOW_EDIT_PATTERN).assertIsNotEnabled()
        onNodeWithTag(PerfAnchors.TIMELINE_OVERFLOW_DUPLICATE).assertIsNotEnabled()
    }

    // --- The drum sequencer hidden (release builds, the owner's decision of 2026-12-25) ---------------------------------

    /** "+ Track" adds an audio track at once, as it did before feature 014: there is no second kind to choose. */
    @Test
    fun withTheSequencerHiddenPlusTrackAddsAnAudioTrackAtOnce() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Compact, drumSequencer = false)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.ADD_TRACK).performClick()
        assertEquals(listOf("addAudioTrack"), calls)
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK_AUDIO).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK_DRUM).assertDoesNotExist()
    }

    @Test
    fun withTheSequencerHiddenTheEmptyProjectsInvitationAddsAnAudioTrackAtOnce() = runComposeUiTest {
        setScreen(TimelineUiState(loaded = true, isFirstContentReady = true), TimelineLayout.Compact, drumSequencer = false)
        mainClock.autoAdvance = true
        onNodeWithTag("${TimelineTestTags.EMPTY}.addTrack").performClick()
        assertEquals(listOf("addAudioTrack"), calls)
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK_DRUM).assertDoesNotExist()
    }

    /** A drum track made before the sequencer was hidden still shows and plays its pattern clip, with no way into Pads. */
    @Test
    fun withTheSequencerHiddenADrumTracksRowOffersNoWayIntoIt() = runComposeUiTest {
        setScreen(drumState(), TimelineLayout.Compact, drumSequencer = false)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.patternClip(0)).assertContentDescriptionEquals("Pattern 1, pattern, Drums 2, bar 1, 2 bars")
        onNodeWithTag(TimelineTestTags.pads(2)).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.trackMenu(2)).performClick()
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.settings").assertExists()
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.delete").assertExists()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_PADS).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_TRACK_MENU_ADD_PATTERN).assertDoesNotExist()
        onNodeWithTag("${TimelineTestTags.TRACK_MENU}.addAudio").assertDoesNotExist()
    }

    @Test
    fun withTheSequencerHiddenAnExpandedDrumHeaderHasNoPadsButton() = runComposeUiTest {
        setScreen(drumState(), TimelineLayout.Expanded, width = 900.dp, drumSequencer = false)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.patternClip(0)).assertExists()
        onNodeWithTag(TimelineTestTags.pads(2)).assertDoesNotExist()
    }

    @Test
    fun withTheSequencerHiddenTheOverflowHasNoEditPatternAndKeepsDuplicate() = runComposeUiTest {
        setScreen(drumState().copy(selection = Selection.ClipSelected(PatternClipFixtures.drumTrackId, ClipId("p1"))), TimelineLayout.Compact, drumSequencer = false)
        mainClock.autoAdvance = true
        onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).performClick()
        onNodeWithTag(PerfAnchors.TIMELINE_OVERFLOW_EDIT_PATTERN).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TIMELINE_OVERFLOW_DUPLICATE).assertIsEnabled()
    }

    /** Enter on the selected pattern clip is not the Timeline's while the sequencer is hidden, so the key goes on. */
    @Test
    fun withTheSequencerHiddenEnterOnASelectedPatternClipIsNotTheTimelines() {
        val state = drumState().copy(selection = Selection.ClipSelected(PatternClipFixtures.drumTrackId, ClipId("p1")))
        assertFalse(TimelineKeyTargets({ state }, { callbacks }, drumSequencer = { false }).editPattern())
        assertTrue(calls.isEmpty(), "nothing was opened: $calls")
        assertTrue(TimelineKeyTargets({ state }, { callbacks }).editPattern())
        assertEquals(listOf("openPattern(p1)"), calls)
    }

    // --- Recording (feature 010, User Story 1; T048) ------------------------------------------------------------------

    /** The armed state with the bar too narrow for Record: the header holds it (spec FR-007, FR-026). */
    private fun armedState(barWidth: Dp = 360.dp): TimelineUiState {
        val base = demoState().copy(barWidth = barWidth)
        return base.copy(tracks = base.tracks.map { it.copy(armed = it.id == drumsId, recordHere = it.id == drumsId && !base.recordInBar) }.toPersistentList())
    }

    /** A take of 4.1 s running on the drums from bar 3 (spec FR-010). */
    private fun recordingState(barWidth: Dp = 360.dp): TimelineUiState = armedState(barWidth).copy(
        playback = PlaybackState.Playing,
        positionBeats = Beats(12.0),
        positionSeconds = 12.0 * 60.0 / 124.0,
        takeRunning = true,
        recordPhase = RecordButtonState.Recording,
        liveTake = LiveTakeUi(trackId = drumsId, clipName = "Take 1", startBeats = Beats(8.0), overview = null, framesCaptured = 196_800, sampleRate = 48_000),
    )

    @Test
    fun theArmToggleArmsTheTrackAndRecordAppearsInTheCompactHeaderAt360dp() = runComposeUiTest {
        setScreen(demoState().copy(barWidth = 360.dp), TimelineLayout.Compact, width = 360.dp)
        onNodeWithTag(PerfAnchors.TRANSPORT_RECORD).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.record(0)).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.arm(0)).assertIsOff().performClick()
        assertEquals(listOf("arm(t1)"), calls)
        mainClock.advanceTimeByFrame()  // the held state changed under a frozen clock: one frame recomposes the header
        onNodeWithTag(TimelineTestTags.arm(0)).assertIsOn()
        onNodeWithTag(TimelineTestTags.header(0)).assertContentDescriptionEquals("Drums, Drums, +0.0dB, armed")
        onNodeWithTag(TimelineTestTags.record(0)).assertContentDescriptionEquals("Record").performClick()
        assertEquals(listOf("arm(t1)", "record"), calls)
        onNodeWithTag(TimelineTestTags.record(1)).assertDoesNotExist()
    }

    @Test
    fun recordSitsInTheBarFrom432dpAndTheHeaderKeepsItsChip() = runComposeUiTest {
        setScreen(armedState(barWidth = 900.dp), TimelineLayout.Expanded, width = 900.dp)
        onNodeWithTag(TimelineTestTags.record(0)).assertDoesNotExist()
        onNodeWithTag(PerfAnchors.TRANSPORT_RECORD).assertContentDescriptionEquals("Record").performClick()
        assertEquals(listOf("record"), calls)
        onNodeWithTag(TimelineTestTags.arm(0)).assertIsOn()
    }

    @Test
    fun aRunningTakeDrawsTheGrowingClipAboveTheArmedTrack() = runComposeUiTest {
        setScreen(recordingState(), TimelineLayout.Compact, width = 360.dp)
        onNodeWithTag(TimelineTestTags.TAKE_CLIP).assertContentDescriptionEquals("Recording, Take 1, 00:04.10")
        onNodeWithTag(TimelineTestTags.record(0)).assertContentDescriptionEquals("Recording")
        onNodeWithTag(TimelineTestTags.clip(0)).assertExists()
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).assertContentDescriptionEquals("Pause")
    }

    @Test
    fun aFinishedTakeIsAClipNamedTake1() = runComposeUiTest {
        val base = armedState()
        val drums = base.tracks[0]
        val take = FakeOverviews.clip("take-1", "Take 1", 8.0, 8.4)
        setScreen(base.copy(tracks = persistentListOf(drums.copy(clips = (drums.clips + take).toPersistentList()), base.tracks[1])), TimelineLayout.Compact, width = 360.dp)
        onNodeWithTag(TimelineTestTags.TAKE_CLIP).assertDoesNotExist()
        onNodeWithTag(TimelineTestTags.clip(1)).assertContentDescriptionEquals("Take 1, track 1, bar 3 beat 1, 4 seconds")
    }

    @Test
    fun whileATakeRunsTheToolbarAndTheSeekingControlsAreDisabled() = runComposeUiTest {
        setScreen(recordingState(barWidth = 900.dp), TimelineLayout.Expanded, width = 900.dp)
        onNodeWithTag(PerfAnchors.TIMELINE_ADD_TRACK).assertIsNotEnabled()
        onNodeWithTag(TimelineTestTags.ADD_AUDIO).assertIsNotEnabled()
        onNodeWithTag(TimelineTestTags.ADD_AUDIO_NEW_TRACK).assertIsNotEnabled()
        onNodeWithTag(TimelineTestTags.TOOLBAR_TEMPO).assertIsNotEnabled()
        onNodeWithTag(TimelineTestTags.UNDO).assertIsNotEnabled()
        onNodeWithTag(TimelineTestTags.REDO).assertIsNotEnabled()
        onNodeWithTag(PerfAnchors.TRANSPORT_SKIP_START).assertIsNotEnabled()
        onNodeWithTag(PerfAnchors.TRANSPORT_RECORD).assertContentDescriptionEquals("Recording").assertIsEnabled()
        // Mute, solo and the arm toggle keep working; the arm toggle is only refused by the ViewModel (spec FR-018).
        onNodeWithTag(TimelineTestTags.mute(0)).assertIsEnabled()
    }

    /**
     * Feature 012 (spec FR-016 to FR-018; T047): the toolbar's Mixer button opens the sheet inside the lanes box, above the
     * overview strip and the transport bar, which stays usable; the half sheet leaves lanes visible; a snackbar shows above
     * the open sheet, not under it.
     */
    @Test
    fun theMixerButtonOpensTheSheetOverTheLanesAndTheTransportStaysUsable() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Compact, width = 360.dp)
        onNodeWithTag(MixerTestTags.SHEET).assertDoesNotExist()
        onNodeWithTag(MixerTestTags.TOOLBAR_BUTTON).assertIsDisplayed().performClick()
        assertEquals(listOf("mixerToggle"), calls)
        mainClock.autoAdvance = true
        waitForIdle()
        val sheet = onNodeWithTag(MixerTestTags.SHEET).assertIsDisplayed().getUnclippedBoundsInRoot()
        val lanes = onNodeWithTag(TimelineTestTags.TRACK_LIST).getUnclippedBoundsInRoot()
        val strip = onNodeWithTag(TimelineTestTags.OVERVIEW).getUnclippedBoundsInRoot()
        assertTrue(sheet.bottom <= lanes.bottom + 1.dp && sheet.bottom <= strip.top + 1.dp, "the sheet $sheet is not inside the lanes box $lanes above the strip $strip")
        assertTrue(sheet.top > lanes.top + 40.dp, "the half sheet $sheet leaves no lane visible above it in $lanes")
        assertTrue(sheet.height >= 240.dp - 1.dp, "the half sheet is ${sheet.height} tall")
        onNodeWithTag(MixerTestTags.strip(0)).assertIsDisplayed()
        onNodeWithTag(MixerTestTags.MASTER).assertIsDisplayed()
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).assertIsEnabled().performClick()
        assertEquals(listOf("mixerToggle", "play"), calls)
        shown.value = TimelineMessage.SaveFailed
        waitForIdle()
        val snackbar = onNodeWithText(TimelineMessage.SaveFailed.text).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(snackbar.bottom <= sheet.top + 1.dp, "the snackbar $snackbar is not above the open sheet $sheet")
        // The button closes it again.
        onNodeWithTag(MixerTestTags.TOOLBAR_BUTTON).performClick()
        waitForIdle()
        onNodeWithTag(MixerTestTags.SHEET).assertDoesNotExist()
    }

    /** Feature 012 (spec FR-017, FR-021): the Mixer button is in the toolbar of an expanded window as well. */
    /** T092's desktop finding: under a keyboard the sheet takes the focus when it opens and returns it to the Mixer button when it closes, so X and Tab carry on. */
    @Test
    fun theSheetTakesAndReturnsTheKeyboardFocus() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Expanded, width = 900.dp)
        if (!enterKeyboardMode(manager)) return@runComposeUiTest
        mainClock.autoAdvance = true
        screen.value = screen.value.copy(mixer = screen.value.mixer.copy(open = true))
        waitForIdle()
        onNodeWithTag(MixerTestTags.HANDLE).assertIsFocused()
        screen.value = screen.value.copy(mixer = screen.value.mixer.copy(open = false))
        waitForIdle()
        onNodeWithTag(MixerTestTags.TOOLBAR_BUTTON).assertIsFocused()
    }

    @Test
    fun theExpandedToolbarCarriesTheMixerButton() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Expanded, width = 900.dp)
        onNodeWithTag(MixerTestTags.TOOLBAR_BUTTON).assertIsDisplayed().performClick()
        assertEquals(listOf("mixerToggle"), calls)
        mainClock.autoAdvance = true
        waitForIdle()
        onNodeWithTag(MixerTestTags.SHEET).assertIsDisplayed()
        // The 900 dp root overflows a phone's screen: the master's existence is the check, not its visibility.
        onNodeWithTag(MixerTestTags.MASTER_FADER).assertExists()
    }

    /** The denied message (feature 010, FR-020; T071): the snackbar carries "Open settings" as a tagged action and reports the tap. */
    @Test
    fun theDeniedSnackbarOffersOpenSettingsAsATaggedAction() = runComposeUiTest {
        setScreen(demoState(), TimelineLayout.Compact)
        shown.value = TimelineMessage.MicrophoneDenied(openSettings = true)
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        onNodeWithText("Microphone access is needed to record").assertExists()
        onNodeWithTag(TimelineTestTags.DENIED_ACTION).assertTextEquals("Open settings").performClick()
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(SnackbarResult.ActionPerformed), results)
    }

    /** "+ Track" on a phone lands the new row below the visible lanes: the list scrolls it into view (feature 010, FR-008). */
    @Test
    fun aNewlyAddedTrackIsScrolledIntoViewOnAPhone() = runComposeUiTest {
        val base = demoState()
        val tall = TrackUi(id = TrackId("t3"), name = "Keys", label = null, colorIndex = 2, gainDb = GainDb.Unity, muted = false, soloed = false, audible = true, clips = persistentListOf())
        val taller = tall.copy(id = TrackId("t4"), name = "Pad 2")
        screen.value = base.copy(tracks = persistentListOf(base.tracks[0], base.tracks[1], tall, taller))
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                Box(Modifier.requiredWidth(360.dp).requiredHeight(640.dp)) {
                    TimelineScreenContent(state = screen.value, callbacks = callbacks, telemetry = ScriptedTransportTelemetry.stopped(0.0), layout = TimelineLayout.Compact, snackbarHostState = snackbarHostState)
                }
            }
        }
        mainClock.advanceTimeByFrame()
        val added = tall.copy(id = TrackId("t5"), name = "Track 1")
        screen.value = screen.value.copy(tracks = (screen.value.tracks + added).toPersistentList(), selection = Selection.TrackSelected(added.id))
        mainClock.advanceTimeBy(1_500)
        val list = onNodeWithTag(TimelineTestTags.TRACK_LIST).getUnclippedBoundsInRoot()
        val header = onNodeWithTag(TimelineTestTags.header(4)).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(header.bottom <= list.bottom + 1.dp && header.top >= list.top - 1.dp, "the new header $header is not inside the list $list")
        onNodeWithTag(TimelineTestTags.arm(4)).assertIsDisplayed()
    }

    /** Opaque stand-ins for the lane's tokens, so a drawn snap column reads unambiguously as [snapColor]. */
    private val snapColor = Color(0xFF00FF00)
    private val gridColors = DawColors.Default.copy(canvasLevel0 = Color.Black, gridOverlayFaint = Color(0xFF0000FF), gridOverlay = snapColor)

    /** The first x of every run of [snapColor] pixels across the first lane's middle row. */
    private fun ComposeUiTest.snapLineColumns(): List<Int> {
        val pixels = onNodeWithTag(TimelineTestTags.lane(0)).captureToImage().toPixelMap()
        val y = pixels.height / 2
        val starts = mutableListOf<Int>()
        var inRun = false
        for (x in 0 until pixels.width) {
            val pixel = pixels[x, y]
            val snap = abs(pixel.red - snapColor.red) < 0.1f && abs(pixel.green - snapColor.green) < 0.1f && abs(pixel.blue - snapColor.blue) < 0.1f
            if (snap && !inRun) starts += x
            inRun = snap
        }
        return starts
    }
}
