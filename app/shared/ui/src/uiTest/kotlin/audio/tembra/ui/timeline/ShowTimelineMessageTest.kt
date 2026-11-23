package audio.tembra.ui.timeline

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import audio.tembra.ui.effects.RackMessage
import audio.tembra.ui.theme.TembraTheme
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the Timeline's snackbar does with one message (feature 013, research R22; spec FR-012; the review's 6-1): a
 * removal forwarded from the inline settings carries "Undo" for as long as the removal is the project's latest step,
 * and is taken down when it no longer is; every other message is shown as before.
 */
@OptIn(ExperimentalTestApi::class)
class ShowTimelineMessageTest {

    private val snackbar = SnackbarHostState()

    /** The messages to show, one after the other as the Timeline's collector does, and what each one's snackbar returned. */
    private var queue by mutableStateOf(listOf<TimelineMessage>())
    private val results = mutableListOf<SnackbarResult>()

    /** The removal's offer: it passes when this is completed. */
    private val gate = CompletableDeferred<Unit>()
    private var undone = 0
    private val removal = TimelineMessage.Rack(RackMessage.Removed("Distortion", passed = { gate.await() }) { undone++ }, "Distortion removed")

    private fun ComposeUiTest.setHost() {
        setContent {
            TembraTheme {
                val messages = queue
                LaunchedEffect(messages) {
                    for (message in messages) results += snackbar.showTimelineMessage(message)
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { SnackbarHost(snackbar) }
            }
        }
    }

    @Test
    fun aRemovalsMessageCarriesUndoWhileItsOfferStands() = runComposeUiTest {
        setHost()
        queue = listOf(removal)
        waitForIdle()
        onNodeWithText("Distortion removed").assertExists()
        onNodeWithText("Undo").performClick()
        waitForIdle()
        assertEquals(listOf(SnackbarResult.ActionPerformed), results)
        onNodeWithText("Distortion removed").assertDoesNotExist()
    }

    @Test
    fun aRemovalsMessageIsTakenDownWhenItsOfferPasses() = runComposeUiTest {
        setHost()
        queue = listOf(removal)
        waitForIdle()
        onNodeWithText("Distortion removed").assertExists()
        gate.complete(Unit)
        waitForIdle()
        onNodeWithText("Distortion removed").assertDoesNotExist()
        onNodeWithText("Undo").assertDoesNotExist()
        assertEquals(listOf(SnackbarResult.Dismissed), results, "a message whose offer passed reported its action")
    }

    /** The offer passed while the message waited behind another one: it is never shown, and the one on show stays. */
    @Test
    fun aRemovalWhoseOfferPassedWhileItWaitedIsNeverShown() = runComposeUiTest {
        setHost()
        mainClock.autoAdvance = false
        queue = listOf(TimelineMessage.MicrophoneDenied(openSettings = true), removal)
        repeat(5) { mainClock.advanceTimeByFrame() }
        onNodeWithText(TimelineCopy.microphoneNeeded).assertExists()
        gate.complete(Unit)
        repeat(5) { mainClock.advanceTimeByFrame() }
        onNodeWithText(TimelineCopy.microphoneNeeded).assertExists()
        // The message in front is answered: the removal's turn comes and goes without a snackbar.
        onNodeWithText(TimelineCopy.openSettings).performClick()
        repeat(30) { mainClock.advanceTimeByFrame() }
        onNodeWithText("Distortion removed").assertDoesNotExist()
        assertEquals(listOf(SnackbarResult.ActionPerformed, SnackbarResult.Dismissed), results)
        assertEquals(0, undone)
    }

    /** A message without an offer that can pass keeps its action as before. */
    @Test
    fun anotherMessagesActionIsReported() = runComposeUiTest {
        setHost()
        queue = listOf(TimelineMessage.MicrophoneDenied(openSettings = false))
        waitForIdle()
        onNodeWithText(TimelineCopy.allowMicrophone).performClick()
        waitForIdle()
        assertEquals(listOf(SnackbarResult.ActionPerformed), results)
    }
}
