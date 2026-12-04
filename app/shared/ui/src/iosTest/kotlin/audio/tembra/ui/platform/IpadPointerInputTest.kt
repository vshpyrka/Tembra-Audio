package audio.tembra.ui.platform

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTrackpadInput
import androidx.compose.ui.unit.dp
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.TrackId
import audio.tembra.core.timeline.TimelineViewport
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.Selection
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.timeline.TrackUi
import audio.tembra.ui.timeline.components.TrackLane
import audio.tembra.ui.transport.MasterVolumeSlider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.persistentListOf

/**
 * The iPad's wheel and trackpad (feature 011, spec FR-014). Since Compose 1.13 iOS sends a mouse wheel as a pan, which
 * [wheelDelta] reads as the wheel it is; the wheel tests in `uiTest` cannot see this, because their mouse scrolls with
 * `Scroll` events. A trackpad pinch arrives as `Scale` events, as on Android.
 */
@OptIn(ExperimentalTestApi::class)
class IpadPointerInputTest {

    @Test
    fun aWheelOverASliderStepsItAndLeavesThePaneBehindItStill() = runComposeUiTest {
        var percent by mutableStateOf(50)
        val scroll = ScrollState(initial = 100)
        setContent {
            TembraTheme {
                Column(Modifier.height(200.dp).width(300.dp).verticalScroll(scroll)) {
                    Spacer(Modifier.height(120.dp))
                    MasterVolumeSlider(percent = percent, onVolume = { percent = it })
                    Spacer(Modifier.height(600.dp))
                }
            }
        }
        waitForIdle()
        val before = scroll.value
        onNodeWithTag("transport.master").performTrackpadInput {
            moveTo(center)
            panStart()
            panMoveBy(Offset(0f, -20f))
            panEnd()
        }
        waitForIdle()
        assertEquals(51, percent, "one notch away from the user raises the volume by one step")
        assertEquals(before, scroll.value, "the pane scrolled under the slider")
    }

    @Test
    fun aTrackpadPinchZoomsTheTimelineAroundThePointer() = runComposeUiTest {
        val zooms = mutableListOf<Pair<Double, Double>>()
        setContent {
            TembraTheme {
                TrackLane(
                    track = TrackUi(TrackId("t1"), "Drums", null, 0, GainDb.Unity, false, false, true, persistentListOf()),
                    index = 0, firstClipIndex = 0,
                    viewport = TimelineViewport(pixelsPerBeat = 20.0, scrollBeats = Beats.Zero, widthPx = 320.0, densityScale = 1.0, projectLengthBeats = Beats(16.0)),
                    selection = Selection.None, signature = TimeSignature.FourFour, height = 88.dp,
                    onSelectClip = {}, onClearSelection = {},
                    onZoomAround = { x, factor -> zooms += x to factor }, onScrollBy = {},
                )
            }
        }
        onNodeWithTag(TimelineTestTags.lane(0)).performTrackpadInput {
            moveTo(Offset(120f, 40f))
            scaleStart()
            scaleChangeBy(1.5f)
            scaleChangeBy(1.5f)
            scaleEnd()
        }
        assertTrue(zooms.fold(1.0) { product, zoom -> product * zoom.second } > 2.0, "the zoom factors: $zooms")
        assertTrue(zooms.all { it.first == 120.0 }, "the zoom is not centred on the pointer: $zooms")
    }
}
