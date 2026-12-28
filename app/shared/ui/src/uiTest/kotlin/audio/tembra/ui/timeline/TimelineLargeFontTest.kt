package audio.tembra.ui.timeline

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.TrackId
import audio.tembra.core.timeline.LaneLayout
import audio.tembra.core.timeline.RowGeometry
import audio.tembra.core.timeline.RowKind
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.automation.AutomationTestTags
import audio.tembra.ui.automation.LaneUi
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.TempoPill
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Font scale 2.0 on a 360 dp phone (spec FR-055, FR-059; T123; D1 T141, T151): the readout stays intact, the chips still
 * read, three lanes and the ruler stay visible with the overview strip shown or hidden, and the toolbar's tempo pill
 * keeps its whole width beside a 44 dp overflow button.
 *
 * With a track's automation lane open (feature 015, spec FR-053, FR-054; contracts/automation-ui.md §2) the lane's
 * strip keeps every control whole at that font size, a long setting's name is shortened with its beginning and its
 * end kept, nothing in the strip overlaps, and the lane and its row are as tall as at the usual size.
 */
@OptIn(ExperimentalTestApi::class)
class TimelineLargeFontTest {

    private fun track(index: Int) = TrackUi(
        id = TrackId("t$index"), name = "Track ${index + 1}", label = InstrumentLabel.entries[index], colorIndex = index, gainDb = GainDb.Unity,
        muted = false, soloed = false, audible = true, clips = persistentListOf(FakeOverviews.clip("c$index", "loop", 0.0, 16.0)),
    )

    private val state = TimelineUiState(
        loaded = true, projectName = "Demo project", tempo = Tempo(124), timeSignature = TimeSignature.FourFour,
        tracks = persistentListOf(track(0), track(1), track(2), track(3)), lengthBeats = Beats(64.0), lengthSeconds = 30.9677,
        viewport = TimelineViewport.fitted(360.0, 1.0, Beats(64.0), 4), isFirstContentReady = true,
    )

    /**
     * The 360 × 780 dp screen at font scale 2 with the strip [stripShown] or hidden, and a reference tempo pill measured
     * with no width limit and placed left of the window, where it covers nothing: what the toolbar's pill must match to be
     * whole.
     */
    private fun ComposeUiTest.setScreen(stripShown: Boolean, shown: TimelineUiState = state) {
        setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2f)) {
                TembraTheme {
                    Box(Modifier.requiredWidth(360.dp).height(780.dp)) {
                        TimelineScreenContent(shown.copy(overviewStripShown = stripShown), TimelineCallbacks.None, ScriptedTransportTelemetry.stopped(0.0), TimelineLayout.Compact, SnackbarHostState())
                        Box(
                            Modifier.layout { measurable, _ ->
                                val placeable = measurable.measure(Constraints())
                                layout(0, 0) { placeable.place(-placeable.width, 0) }
                            },
                        ) {
                            TempoPill(tempo = state.tempo, onClick = {}, testTag = REFERENCE_PILL)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun atTwiceTheFontSizeTheTimelineKeepsItsShape() = runComposeUiTest {
        setScreen(stripShown = false)
        assertTheShape()
        onNodeWithTag(TimelineTestTags.OVERVIEW).assertDoesNotExist()
    }

    @Test
    fun atTwiceTheFontSizeTheStripLeavesThreeTracksAndTheRuler() = runComposeUiTest {
        setScreen(stripShown = true)
        assertTheShape()
        val strip = onNodeWithTag(TimelineTestTags.OVERVIEW).assertIsDisplayed().getUnclippedBoundsInRoot()
        val play = onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).getUnclippedBoundsInRoot()
        assertTrue(strip.bottom <= play.top, "the strip $strip runs into the transport bar $play")
    }

    /**
     * Spec FR-053, FR-054: the first track's lane open on a setting with a long name. The lane's strip of 48 dp holds
     * the setting button and the four controls, each no smaller than its 44 dp, side by side over the lane and
     * inside the window; the name gives way in its middle and the value beside it is whole; and the lane is 168 dp
     * and its row 272 dp, as at the usual font size.
     */
    @Test
    fun atTwiceTheFontSizeAnOpenLanesStripIsWholeAndTheLaneKeepsItsHeight() = runComposeUiTest {
        val owner = TrackId("t0")
        val lane = LaneUi(
            owner = RackTarget.Track(owner),
            target = AutomationTarget.TrackVolume(owner),
            title = LONG_SETTING,
            ownerName = "Track 1",
            curve = null,
            scale = VolumeScale,
            plain = LANE_VALUE,
            on = false,
        )
        setScreen(stripShown = false, shown = state.copy(tracks = persistentListOf(track(0).copy(lane = lane), track(1), track(2), track(3))))

        val window = onNodeWithTag(TimelineTestTags.ROOT).getUnclippedBoundsInRoot()
        val header = onNodeWithTag(TimelineTestTags.header(0)).assertIsDisplayed().getUnclippedBoundsInRoot()
        val plot = onNodeWithTag(AutomationTestTags.lane(0)).assertIsDisplayed().getUnclippedBoundsInRoot()
        val next = onNodeWithTag(TimelineTestTags.header(1)).assertIsDisplayed().getUnclippedBoundsInRoot()
        val lanesHeight = RowGeometry.laneHeight(LaneLayout.Strip).dp
        val rowsHeight = RowGeometry.height(RowKind.TrackWithLane, LaneLayout.Strip).dp
        assertTrue(abs((plot.bottom - plot.top - lanesHeight).value) <= 1f, "the lane is ${plot.bottom - plot.top} tall at twice the font size, not $lanesHeight")
        assertTrue(abs((next.top - header.top - rowsHeight).value) <= 1f, "the row with its lane is ${next.top - header.top} tall at twice the font size, not $rowsHeight")

        // The strip's parts, each whole, each beside the last, in the strip's 48 dp over the lane.
        val parts = listOf(AutomationTestTags.setting(0), AutomationTestTags.switch(0), AutomationTestTags.record(0), AutomationTestTags.menu(0), AutomationTestTags.close(0))
        val places = parts.map { onNodeWithTag(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
        val strip = plot.top - RowGeometry.LANE_STRIP.dp
        for ((part, at) in parts.zip(places)) {
            assertTrue(at.right - at.left >= 44.dp - 0.5.dp && at.bottom - at.top >= 44.dp - 0.5.dp, "$part is ${at.right - at.left} × ${at.bottom - at.top} at twice the font size")
            assertTrue(at.top >= strip - 1.dp && at.bottom <= plot.top + 1.dp, "$part ($at) leaves the lane's strip, between $strip and ${plot.top}")
            assertTrue(at.left >= window.left - 1.dp && at.right <= window.right + 1.dp, "$part ($at) leaves the window ($window)")
        }
        for (index in 1 until parts.size) {
            assertTrue(places[index - 1].right <= places[index].left + 1.dp, "${parts[index - 1]} (${places[index - 1]}) runs under ${parts[index]} (${places[index]})")
        }

        // The name is what gives way, in its middle; the value is written whole, and a screen reader hears both.
        val name = layoutIn(AutomationTestTags.setting(0), LONG_SETTING)
        assertEquals(TextOverflow.MiddleEllipsis, name.layoutInput.overflow)
        assertEquals(1, name.layoutInput.maxLines)
        assertFalse(name.layoutInput.constraints.maxWidth >= name.multiParagraph.maxIntrinsicWidth, "\"$LONG_SETTING\" is written whole beside four controls in 360 dp at twice the font size")
        val written = VolumeScale.format(LANE_VALUE)
        val value = layoutIn(AutomationTestTags.setting(0), written)
        assertTrue(
            value.lineCount == 1 && !value.multiParagraph.didExceedMaxLines && value.size.width >= value.multiParagraph.maxIntrinsicWidth,
            "the setting's value \"$written\" was shortened: ${value.size}",
        )
        onNodeWithTag(AutomationTestTags.setting(0)).assertContentDescriptionEquals(AutomationCopy.settingButton(LONG_SETTING, written))
    }

    /** The layout of the one text that reads [text] inside the node tagged [tag], which the text's node keeps whole however it is drawn. */
    private fun ComposeUiTest.layoutIn(tag: String, text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        onNode(hasText(text) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { val _ = it(layouts) }
        return layouts.single()
    }

    private fun ComposeUiTest.assertTheShape() {
        onNodeWithTag(PerfAnchors.TRANSPORT_READOUT).assertIsDisplayed().assertContentDescriptionEquals("00:00.00 of 00:30.00")
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).assertIsDisplayed()
        onNodeWithTag(PerfAnchors.TIMELINE_RULER).assertIsDisplayed()
        onNodeWithTag(TimelineTestTags.header(0)).assertIsDisplayed()
        onNodeWithTag(TimelineTestTags.lane(0)).assertIsDisplayed()
        onNodeWithTag(TimelineTestTags.lane(1)).assertIsDisplayed()
        onNodeWithTag(TimelineTestTags.lane(2)).assertIsDisplayed()
        onNodeWithTag(TimelineTestTags.clip(0)).assertContentDescriptionEquals("loop, track 1, bar 1 beat 1, 8 seconds")
        // The toolbar's tempo pill is as wide as the unconstrained reference (nothing of it is cut), and the overflow
        // button after it keeps its 44 dp inside the 360 dp window.
        val reference = onNodeWithTag(REFERENCE_PILL).getUnclippedBoundsInRoot()
        val pill = onNodeWithTag(TimelineTestTags.TOOLBAR_TEMPO).assertIsDisplayed().getUnclippedBoundsInRoot()
        val referenceWidth = reference.right - reference.left
        val pillWidth = pill.right - pill.left
        assertTrue(abs((pillWidth - referenceWidth).value) < 0.5f, "the tempo pill is $pillWidth wide, its text needs $referenceWidth")
        val overflow = onNodeWithTag(TimelineTestTags.OVERFLOW_BUTTON).assertIsDisplayed().assertWidthIsEqualTo(44.dp).getUnclippedBoundsInRoot()
        val window = onNodeWithTag(TimelineTestTags.ROOT).getUnclippedBoundsInRoot()
        assertTrue(pill.right <= overflow.left && overflow.right <= window.right, "the pill $pill, the overflow $overflow, the window $window")
    }

    private companion object {
        const val REFERENCE_PILL = "test.referenceTempoPill"

        /** A setting's name longer than the lane's strip has room for at any font size, and a value of the lane that no other part of the screen reads. */
        const val LONG_SETTING = "Parametric EQ 2 · Band 3 · Frequency"
        const val LANE_VALUE = -37.5f
    }
}
