package audio.tembra.ui.testing

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi

/**
 * Nothing to do: the simulator's test runs on the UI thread from its first line to its last, and Compose's environment
 * there closes its scene on that thread when the body is over.
 */
@OptIn(ExperimentalTestApi::class)
internal actual fun ComposeUiTest.leaveOnTheUiThread() = Unit
