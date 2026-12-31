package audio.tembra.ui.timeline

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import audio.tembra.core.project.ClipId
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.TrackId
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.TrackLane
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.math.roundToInt
import kotlin.test.assertTrue

/** The lane's viewport gestures (spec FR-017, FR-018; clarification 3; T099, US3): pinch, plain drag, wheel, modifier + wheel. */
@OptIn(ExperimentalTestApi::class)
class TrackLaneGestureTest {

    private val track = TrackUi(
        id = TrackId("t1"), name = "Drums", label = InstrumentLabel.Drums, colorIndex = 0, gainDb = GainDb.Unity,
        muted = false, soloed = false, audible = true, clips = persistentListOf(FakeOverviews.clip("c1", "drums", 0.0, 4.0)),
    )
    private val viewport = TimelineViewport(pixelsPerBeat = 20.0, scrollBeats = Beats.Zero, widthPx = 320.0, densityScale = 1.0, projectLengthBeats = Beats(16.0))
    private val zooms = mutableListOf<Pair<Double, Double>>()
    private val scrolls = mutableListOf<Double>()
    private val taps = mutableListOf<String>()

    private val moves = mutableListOf<String>()
    private var densityScale = 1f

    /** The open clip menu as the row that owns it holds it (feature 011). */
    private var menuClip by mutableStateOf<ClipId?>(null)

    private fun ComposeUiTest.setLane(track: TrackUi = this@TrackLaneGestureTest.track, canSetFollowsTempo: Boolean = true) {
        setContent {
            TembraTheme {
                densityScale = LocalDensity.current.density
                TrackLane(
                    track = track, index = 0, firstClipIndex = 0, viewport = viewport, selection = Selection.None,
                    signature = TimeSignature.FourFour, height = 88.dp,
                    onSelectClip = { taps += "select" }, onClearSelection = { taps += "clear" },
                    onZoomAround = { x, factor -> zooms += x to factor }, onScrollBy = { scrolls += it },
                    rowPitch = 144.dp, canSplit = true,
                    onClipDragStart = { moves += "start" }, onClipDrag = { _, beats, tracks -> moves += "drag(${(beats * 10).roundToInt() / 10.0},$tracks)" },
                    onClipDragEnd = { moves += "end" }, onClipDragCancel = { moves += "cancel" },
                    onSplit = { moves += "split" }, onDeleteClip = { moves += "delete" },
                    canSetFollowsTempo = canSetFollowsTempo, onSetFollowsTempo = { id, follows -> moves += "follow(${id.value},$follows)" },
                    menuClip = menuClip, onMenuClip = { menuClip = it },
                )
            }
        }
    }

    // --- Clips (T104, US4) -----------------------------------------------------------------------------------------

    @Test
    fun aTapOnAClipSelectsIt() = runComposeUiTest {
        setLane()
        onNodeWithTag(TimelineTestTags.clip(0)).performClick()
        assertEquals(listOf("select"), taps)
        assertTrue(moves.isEmpty())
    }

    @Test
    fun aPlainDragOnAClipScrollsAndTheClipStays() = runComposeUiTest {
        setLane()
        onNodeWithTag(TimelineTestTags.clip(0)).performTouchInput { swipeLeft(startX = 70f, endX = 10f) }
        assertTrue(scrolls.isNotEmpty(), "the swipe scrolled the lane")
        assertTrue(moves.isEmpty(), "no lift without a long press: $moves")
    }

    @Test
    fun aLongPressLiftsAndTheDragMovesUntilRelease() = runComposeUiTest {
        setLane()
        onNodeWithTag(TimelineTestTags.clip(0)).performTouchInput {
            down(Offset(40f, 44f))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(0f, 0f))
            // The stops stay clear of the 24 dp edge auto-scroll zones at any density; the last lands 80 px (four beats) right.
            moveTo(Offset(100f + 24f * densityScale, 44f))
            moveTo(Offset(120f, 44f + 144f * densityScale)) // one row pitch down, in device pixels
            up()
        }
        assertEquals("start", moves.first(), "the long press lifted the clip: $moves")
        assertEquals("end", moves.last())
        assertTrue(moves.any { it.startsWith("drag(") }, "the drag reported positions: $moves")
        assertEquals("drag(4.0,1)", moves[moves.lastIndex - 1], "80 px at 20 px per beat and one row down")
        assertTrue(scrolls.isEmpty(), "a lifted clip does not scroll the lane: scrolls $scrolls, moves $moves")
    }

    /** The scroll moves the clip under the pointer, which must not count as a move of the pointer: the lane would run away. */
    @Test
    fun aClipHeldStillAtTheEdgeScrollsOncePerMoveOfThePointer() = runComposeUiTest {
        setContent {
            var port by remember { mutableStateOf(viewport) }
            TembraTheme {
                TrackLane(
                    track = track, index = 0, firstClipIndex = 0, viewport = port, selection = Selection.None,
                    signature = TimeSignature.FourFour, height = 88.dp,
                    onSelectClip = {}, onClearSelection = {}, onZoomAround = { _, _ -> },
                    onScrollBy = {
                        scrolls += it
                        port = port.copy(scrollBeats = port.scrollBeats + Beats(it / port.devicePixelsPerBeat))
                    },
                    rowPitch = 144.dp,
                )
            }
        }
        onNodeWithTag(TimelineTestTags.clip(0)).performMouseInput {
            moveTo(Offset(40f, 44f))
            press()
            moveTo(Offset(140f, 44f))
            moveTo(Offset(318f, 44f))
        }
        waitForIdle()
        assertEquals(1, scrolls.size, "one move to the edge, then a pointer held still: $scrolls")
        onNodeWithTag(TimelineTestTags.clip(0)).performMouseInput { release() }
    }

    @Test
    fun aSecondaryClickOpensTheClipMenu() = runComposeUiTest {
        setLane()
        onNodeWithTag(TimelineTestTags.clip(0)).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        assertEquals(listOf("select"), taps, "the secondary press reached the clip")
        onNodeWithTag("${TimelineTestTags.clip(0)}.menu.delete").assertExists().performClick()
        assertEquals(listOf("delete"), moves)
    }

    @Test
    fun theFollowTempoRowIsCheckedAndTurnsTheSwitchOff() = runComposeUiTest {
        setLane()
        onNodeWithTag(TimelineTestTags.clip(0)).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        onNodeWithTag("${TimelineTestTags.clip(0)}.menu.followTempo.check", useUnmergedTree = true).assertExists()
        onNodeWithTag("${TimelineTestTags.clip(0)}.menu.followTempo").assertIsEnabled().performClick()
        assertEquals(listOf("follow(c1,false)"), moves)
    }

    @Test
    fun withTheSwitchOffTheFollowTempoRowIsUncheckedAndTurnsItOn() = runComposeUiTest {
        setLane(track.copy(clips = persistentListOf(track.clips[0].copy(followsTempo = false))))
        onNodeWithTag(TimelineTestTags.clip(0)).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        onNodeWithTag("${TimelineTestTags.clip(0)}.menu.followTempo.check", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag("${TimelineTestTags.clip(0)}.menu.followTempo").performClick()
        assertEquals(listOf("follow(c1,true)"), moves)
    }

    @Test
    fun theFollowTempoRowIsDisabledWhileATakeRuns() = runComposeUiTest {
        setLane(canSetFollowsTempo = false)
        onNodeWithTag(TimelineTestTags.clip(0)).performMouseInput { rightClick(Offset(40f, 44f)) }
        waitForIdle()
        onNodeWithTag("${TimelineTestTags.clip(0)}.menu.followTempo").assertIsNotEnabled()
    }

    @Test
    fun aPinchZoomsAroundItsCentroid() = runComposeUiTest {
        setLane()
        onNodeWithTag(TimelineTestTags.lane(0)).performTouchInput {
            pinch(start0 = Offset(140f, 44f), end0 = Offset(60f, 44f), start1 = Offset(180f, 44f), end1 = Offset(260f, 44f))
        }
        assertTrue(zooms.isNotEmpty(), "no zoom reported")
        val factor = zooms.fold(1.0) { acc, (_, f) -> acc * f }
        assertTrue(factor > 2.0, "the fingers spread four times apart, zoom was ×$factor")
        assertTrue(zooms.all { (x, _) -> x in 120.0..200.0 }, "the centroid stayed near the middle: ${zooms.map { it.first }}")
        assertTrue(taps.isEmpty())
    }

    /** The clip takes the first 80 px of the lane: a finger on each side of its edge, in either order (2026-12-31). */
    @Test
    fun aPinchAcrossAClipsEdgeZoomsWhicheverFingerLandsFirst() = runComposeUiTest {
        setLane()
        val onClip = Offset(60f, 44f) to Offset(5f, 44f)
        val onLane = Offset(120f, 44f) to Offset(300f, 44f)
        for ((name, fingers) in listOf("the clip first" to (onClip to onLane), "the empty lane first" to (onLane to onClip))) {
            zooms.clear()
            val (first, second) = fingers
            onNodeWithTag(TimelineTestTags.lane(0)).performTouchInput { pinch(first.first, first.second, second.first, second.second) }
            waitForIdle()
            assertTrue(zooms.fold(1.0) { acc, (_, f) -> acc * f } > 1.5, "$name: the fingers spread, zooms were $zooms")
            assertTrue(taps.isEmpty() && moves.isEmpty(), "$name: neither a tap nor a lift: $taps, $moves")
        }
    }

    @Test
    fun aPlainDragScrollsWithTheContent() = runComposeUiTest {
        setLane()
        onNodeWithTag(TimelineTestTags.lane(0)).performTouchInput { swipeLeft(startX = 250f, endX = 50f) }
        assertTrue(scrolls.isNotEmpty(), "no scroll reported")
        assertTrue(scrolls.sum() > 100.0, "a leftward swipe scrolls the view forward: ${scrolls.sum()}")
        assertTrue(zooms.isEmpty())
        assertTrue(taps.isEmpty())
    }

    @Test
    fun aTapIsNotAGesture() = runComposeUiTest {
        setLane()
        onNodeWithTag(TimelineTestTags.lane(0)).performClick()
        assertEquals(listOf("clear"), taps)
        assertTrue(scrolls.isEmpty() && zooms.isEmpty())
    }

    @Test
    fun theWheelLeavesTheTracksToTheListShiftScrollsTimeAndControlZooms() = runComposeUiTest {
        // Feature 011 (spec FR-014): a plain vertical notch scrolls the track list, not time; Shift or a horizontal
        // swipe scrolls time; Ctrl (Command on iPad) zooms around the pointer.
        setLane()
        val lane = onNodeWithTag(TimelineTestTags.lane(0))
        lane.performMouseInput {
            moveTo(Offset(160f, 44f))
            scroll(1f)
        }
        assertTrue(scrolls.isEmpty() && zooms.isEmpty(), "a vertical notch moved the timeline: scrolls $scrolls, zooms $zooms")
        lane.performKeyInput { keyDown(Key.ShiftLeft) }
        lane.performMouseInput { scroll(1f) }
        lane.performKeyInput { keyUp(Key.ShiftLeft) }
        assertEquals(1, scrolls.size, "Shift and a notch scroll time")
        assertTrue(scrolls.single() > 0.0, "a notch towards the user moves later in time: $scrolls")
        lane.performMouseInput { scroll(-1f, ScrollWheel.Horizontal) }
        assertEquals(2, scrolls.size, "a horizontal swipe scrolls time")
        lane.performKeyInput { keyDown(Key.CtrlLeft) }
        lane.performMouseInput { scroll(-1f) }
        lane.performKeyInput { keyUp(Key.CtrlLeft) }
        assertEquals(1, zooms.size, "a notch with Control zooms")
        assertTrue(zooms.single().second > 1.0, "scrolling away from the user zooms in")
        assertEquals(160f * 1, zooms.single().first.toFloat(), "the zoom is centred on the pointer")
        assertEquals(2, scrolls.size)
    }
}
