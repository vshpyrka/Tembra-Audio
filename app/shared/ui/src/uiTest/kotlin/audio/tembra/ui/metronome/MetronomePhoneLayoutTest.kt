package audio.tembra.ui.metronome

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The phone form's full-bleed dial card (MetronomeLayout.Phone): in a 390 dp wide host the dial card runs from the left
 * to the right edge while the settings and the tap and play row keep the page margin; the Stacked form keeps its margin
 * around the card.
 */
@OptIn(ExperimentalTestApi::class)
class MetronomePhoneLayoutTest {

    private val host = DpSize(390.dp, 800.dp)
    private var margin = 0.dp

    private fun ComposeUiTest.setScreen(layout: MetronomeLayout) {
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                margin = TembraTheme.spacing.pageMargin
                Box(modifier = Modifier.requiredSize(host).testTag(HOST_TAG)) {
                    MetronomeScreenContent(
                        state = MetronomeUiState(loaded = true),
                        callbacks = MetronomeCallbacks.None,
                        telemetry = ScriptedBeatTelemetry(),
                        layout = layout,
                        snackbarHostState = SnackbarHostState(),
                    )
                }
            }
        }
        repeat(3) { mainClock.advanceTimeByFrame() }
    }

    /** The bounds within the host: a window narrower than the host centres it, its left edge outside the window. */
    private fun ComposeUiTest.bounds(tag: String): DpRect {
        val origin = onNodeWithTag(HOST_TAG).getUnclippedBoundsInRoot()
        val bounds = onNodeWithTag(tag).getUnclippedBoundsInRoot()
        return DpRect(bounds.left - origin.left, bounds.top - origin.top, bounds.right - origin.left, bounds.bottom - origin.top)
    }

    private fun assertNear(expected: Dp, actual: Dp, what: String) =
        assertTrue(abs((expected - actual).value) < 0.5f, "$what: expected $expected, was $actual")

    @Test
    fun thePhoneDialCardSpansTheWholeWidth() = runComposeUiTest {
        setScreen(MetronomeLayout.Phone)
        val card = bounds("metronome.dialCard")
        assertNear(0.dp, card.left, "the dial card's left edge")
        assertNear(host.width, card.right, "the dial card's right edge")
    }

    @Test
    fun thePhoneSettingsAndTheTransportKeepThePageMargin() = runComposeUiTest {
        setScreen(MetronomeLayout.Phone)
        val settings = bounds("metronome.settings")
        assertNear(margin, settings.left, "the settings' left inset")
        assertNear(host.width - margin, settings.right, "the settings' right edge")
        val tap = bounds("metronome.tap")
        val play = bounds("metronome.play")
        assertNear(margin, tap.left, "the tap button's left inset")
        assertNear(host.width - margin, play.right, "the play button's right edge")
    }

    @Test
    fun theStackedDialCardKeepsThePageMargin() = runComposeUiTest {
        setScreen(MetronomeLayout.Stacked)
        val card = bounds("metronome.dialCard")
        assertNear(margin, card.left, "the dial card's left inset")
        assertNear(host.width - margin, card.right, "the dial card's right edge")
    }

    private companion object {
        const val HOST_TAG = "test.host"
    }
}
