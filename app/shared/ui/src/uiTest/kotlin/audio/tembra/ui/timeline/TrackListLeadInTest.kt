package audio.tembra.ui.timeline

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.dp
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.TrackList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The track list's report of the lanes' width and lead-in (contracts/timeline-screen.md, `onViewportMeasured`): on a
 * phone the lead-in clears the system's back-gesture zone, and the list reports once both its width and that zone have
 * been measured. A report made with the zone still unmeasured carried the minimum lead-in, the viewport moved the clips
 * and the playhead left by the difference for one frame, and the real report moved them back (the folded emulator,
 * 2026-12-04: Profile to Timeline, five times out of five).
 */
@OptIn(ExperimentalTestApi::class)
class TrackListLeadInTest {

    @Test
    fun theFirstCompositionReportsOnceAndNeverALeadInSmallerThanTheSettledOne() = runComposeUiTest {
        val reports = mutableListOf<Triple<Double, Double, Double>>()
        setContent {
            TembraTheme {
                // Pinned top-left: a host wider than a window overflows to the right.
                Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(360.dp, 600.dp)) {
                    TrackList(
                        state = TimelineUiState(loaded = true),
                        layout = TimelineLayout.Compact,
                        callbacks = TimelineCallbacks.None.copy(onViewportMeasured = { widthPx, density, leadInPx -> reports += Triple(widthPx, density, leadInPx) }),
                    )
                }
            }
        }
        waitForIdle()
        assertTrue(reports.isNotEmpty(), "the list never reported its width")
        val settled = reports.last().third
        val leadIns = reports.map { it.third }
        assertTrue(leadIns.all { it >= settled }, "a report carried a smaller lead-in than the settled $settled: $leadIns")
        assertEquals(1, reports.size, "the first composition reported ${reports.size} times: $reports")
    }
}
