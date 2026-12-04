package audio.tembra.ui.testing

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.test.TestResult

/**
 * Runs a Compose UI test: Compose's own `runComposeUiTest` (v2), and when the body is over the content leaves on the UI
 * thread ([leaveOnTheUiThread]) before Compose takes its test environment down. Every UI test of this module starts
 * here (`UiTestEntryPointTest` holds them to it).
 *
 * Why (2026-11-25, the Pixel Tablet, `CurveHandleTest`): on Android the test's body runs on the instrumentation thread
 * and Compose's teardown runs, on that same thread, whatever its test clock still owes when the body returns: the frame
 * a last input asked for and the layout pass that follows it, with the Activity still on screen. A frame of the UI
 * thread during that pass ends the process with "performMeasureAndLayout called during measure layout". A test that
 * ends with a finger's last move, or with an animation running under a stopped clock, leaves such a frame; a user's
 * device never runs a layout pass on a second thread.
 *
 * A body's own failure is thrown as it is; a failure of the leaving is added to it.
 */
@OptIn(ExperimentalTestApi::class)
internal fun runComposeUiTest(
    effectContext: CoroutineContext = EmptyCoroutineContext,
    block: suspend ComposeUiTest.() -> Unit,
): TestResult = androidx.compose.ui.test.v2.runComposeUiTest(ComposeUiTestConfig(effectContext = effectContext)) {
    val failure = runCatching { block() }.exceptionOrNull()
    val leaving = runCatching { leaveOnTheUiThread() }.exceptionOrNull()
    if (failure != null && leaving != null) failure.addSuppressed(leaving)
    (failure ?: leaving)?.let { throw it }
}
