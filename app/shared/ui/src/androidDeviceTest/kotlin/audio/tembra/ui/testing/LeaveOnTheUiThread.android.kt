package audio.tembra.ui.testing

import android.view.ViewGroup
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi

/**
 * The content is taken out of the host Activity on the UI thread, which disposes its composition there as closing a
 * screen does and leaves the environment no Compose root; then the test clock runs on the UI thread what the leaving
 * resumed and the frame it still owed, and a frame more for as long as Compose asks for one.
 */
@OptIn(ExperimentalTestApi::class)
internal actual fun ComposeUiTest.leaveOnTheUiThread() {
    val host = (this as? AndroidComposeUiTest<*>)?.activity ?: return
    runOnUiThread { host.findViewById<ViewGroup>(android.R.id.content).removeAllViews() }
    var frames = 0
    do mainClock.advanceTimeByFrame() while (hasPendingWork() && ++frames < SETTLE_FRAMES)
}

/** The most frames a left content is given: one runs what was owed, the rest is room for what that frame asks for. */
private const val SETTLE_FRAMES = 8
