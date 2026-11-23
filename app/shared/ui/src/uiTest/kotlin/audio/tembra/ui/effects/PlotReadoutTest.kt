package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import audio.tembra.ui.curve.CurveHandle
import audio.tembra.ui.curve.PlotTransform
import audio.tembra.ui.theme.TembraTheme
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A readout on a plot and the pointer (feature 013, spec FR-020, FR-046, SC-010): a readout is a picture of a value and
 * takes no touch. The placing rule keeps it off the plot's other handles wherever it can (`ReadoutPlaceTest`, the plot
 * tests); where a crowded plot leaves a handle under one all the same, the finger still meets the handle.
 */
@OptIn(ExperimentalTestApi::class)
class PlotReadoutTest {

    @Test
    fun aReadoutLyingOverAHandleDoesNotTakeItsTouch() = runComposeUiTest {
        val transform = PlotTransform()
        val point = mutableStateOf(Offset(0.5f, 0.5f))
        val drags = mutableListOf<Offset>()
        var slopPx = 0f
        setContent {
            TembraTheme {
                slopPx = LocalViewConfiguration.current.touchSlop
                val under = with(LocalDensity.current) { (REACH + READOUT_HALF).toPx() }
                Box(
                    modifier = Modifier.size(PLOT_WIDTH, PLOT_HEIGHT).testTag(PLOT).onSizeChanged { transform.set(it.width.toFloat(), it.height.toFloat()) },
                    contentAlignment = AbsoluteAlignment.TopLeft,
                ) {
                    CurveHandle(
                        position = { point.value },
                        transform = transform,
                        onDrag = { x, y ->
                            drags += Offset(x, y)
                            point.value = Offset(x, y)
                        },
                        onSettled = {},
                        onStep = { _, _ -> },
                        onPage = {},
                        onHome = {},
                        description = "A handle",
                        readout = "",
                        testTag = HANDLE,
                    )
                    // A readout that knows of no handle, by a place under this one: it stands above that place, on the handle.
                    PlotReadout(
                        text = "100 Hz · +0.0dB",
                        anchor = { Offset(transform.pixelX(0.5f), transform.pixelY(0.5f) + under) },
                        transform = transform,
                        reach = REACH,
                        testTag = READOUT,
                    )
                }
            }
        }
        waitForIdle()
        val handle = onNodeWithTag(HANDLE).getUnclippedBoundsInRoot()
        val readout = onNodeWithTag(READOUT).getUnclippedBoundsInRoot()
        val centreX = (handle.left + handle.right) / 2
        val centreY = (handle.top + handle.bottom) / 2
        assertTrue(
            readout.left < centreX && readout.right > centreX && readout.top < centreY && readout.bottom > centreY,
            "the readout at $readout does not lie over the handle's middle ($centreX, $centreY): the test tests nothing",
        )
        onNodeWithTag(HANDLE).performTouchInput {
            down(center)
            moveBy(Offset(slopPx, 0f))
            moveBy(Offset(40.dp.toPx(), 0f))
            up()
        }
        waitForIdle()
        assertTrue(drags.isNotEmpty(), "the handle under the readout did not take the drag")
        assertTrue(point.value.x > 0.5f + 0.1f, "the handle under the readout went to ${point.value.x} across, not a sixth of the plot on")
    }

    private companion object {
        const val PLOT = "plot"
        const val HANDLE = "handle"
        const val READOUT = "readout"
        val PLOT_WIDTH = 240.dp
        val PLOT_HEIGHT = 200.dp

        /** A readout's distance from its place, and half of what one line of it is tall: its middle then lies on the handle's. */
        val REACH = 26.dp
        val READOUT_HALF = 11.dp
    }
}
