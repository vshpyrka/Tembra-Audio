package audio.tembra.ui.testing

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi

/**
 * Ends a test's content the way a closed screen ends: on the UI thread, with everything the test's clock still owes it
 * (a frame, the coroutines the leaving resumes) run there too, so that the test environment's teardown finds nothing of
 * the content left to compose, lay out or resume on the thread that runs the test. Called by [runComposeUiTest] when
 * the body is over.
 */
@OptIn(ExperimentalTestApi::class)
internal expect fun ComposeUiTest.leaveOnTheUiThread()
