package audio.tembra.ui.automation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.TrackId
import audio.tembra.ui.session.AutomationNotice
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The session's notices about automation in the snackbar of a screen above the Timeline and of the mixer's window
 * (feature 015, contracts/document-and-session.md §7; spec FR-036 d; the Phase 4 review's 4.1 and 5.1): a notice is
 * shown only when the screen's claim says it still waited; its action is offered and reported; a notice without one
 * shows its words alone; and a notice takes the place of what the snackbar shows, so that one the screen has claimed
 * is never left waiting unseen behind another message. The two a hand leaves (spec FR-041, FR-044) are shown the same
 * way, and the "Undo" of a cleared curve is taken down when its offer has passed.
 */
@OptIn(ExperimentalTestApi::class)
class ShowAutomationNoticesTest {

    private val snackbar = SnackbarHostState()
    private val notices = MutableSharedFlow<AutomationMessage>(extraBufferCapacity = 8)

    /** The notices that wait in the session: a screen's claim takes one out, once. */
    private val waiting = mutableSetOf<AutomationNotice>()
    private val claimed = mutableListOf<AutomationNotice>()
    private val acted = mutableListOf<AutomationNotice>()

    /** A message of another producer of the same snackbar, a rack's: on show for as long as nothing takes its place. */
    private var other by mutableStateOf<String?>(null)

    private val volume = AutomationTarget.TrackVolume(TrackId("t1"))
    private val recorded = AutomationNotice.Recorded(persistentListOf(volume), Beats(1.0), Beats(3.0), step = 1)
    private val full = AutomationNotice.CurveFull(volume, serial = 1)
    private val handed = AutomationNotice.HandedOver(persistentListOf(volume), step = 2)
    private val cleared = AutomationNotice.Cleared(volume, step = 3)

    private fun ComposeUiTest.setHost() {
        setContent {
            TembraTheme {
                LaunchedEffect(snackbar) {
                    snackbar.showAutomationNotices(
                        notices = notices,
                        onShown = { notice -> waiting.remove(notice).also { taken -> if (taken) claimed += notice } },
                        onAction = { acted += it },
                    )
                }
                val standing = other
                LaunchedEffect(standing) {
                    if (standing != null) snackbar.showSnackbar(standing, duration = SnackbarDuration.Indefinite)
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { SnackbarHost(snackbar) }
            }
        }
        waitForIdle()
    }

    private fun post(notice: AutomationNotice, words: String, action: String?, passed: (suspend () -> Unit)? = null) {
        waiting += notice
        assertTrue(notices.tryEmit(AutomationMessage(notice, words, action, passed)), "the screen's collector did not take the notice")
    }

    @Test
    fun aNoticeThatStillWaitsIsShownWithItsActionAndTheActionIsReported() = runComposeUiTest {
        setHost()
        post(recorded, RECORDED, AutomationCopy.show)
        waitForIdle()
        onNodeWithText(RECORDED).assertExists()
        assertEquals(listOf<AutomationNotice>(recorded), claimed, "the screen did not say that it shows the notice")

        onNodeWithText(AutomationCopy.show).performClick()
        waitForIdle()
        assertEquals(listOf<AutomationNotice>(recorded), acted)
        onNodeWithText(RECORDED).assertDoesNotExist()
    }

    @Test
    fun aNoticeAnotherScreenHasShownIsNotShownAgain() = runComposeUiTest {
        setHost()
        // The Timeline, handed the same notice, was first: nothing waits when this screen asks.
        assertTrue(notices.tryEmit(AutomationMessage(recorded, RECORDED, AutomationCopy.show)))
        waitForIdle()
        onNodeWithText(RECORDED).assertDoesNotExist()
        assertTrue(claimed.isEmpty())
    }

    @Test
    fun aNoticeWithoutAnActionShowsItsWordsAlone() = runComposeUiTest {
        setHost()
        post(full, FULL, action = null)
        waitForIdle()
        onNodeWithText(FULL).assertExists()
        onNodeWithText(AutomationCopy.show).assertDoesNotExist()
        assertTrue(acted.isEmpty())
    }

    /** The screen has taken the notice from the session, so it must not wait its turn behind a rack's message. */
    @Test
    fun aNoticeTakesThePlaceOfAMessageTheSnackbarShows() = runComposeUiTest {
        setHost()
        other = REMOVED
        waitForIdle()
        onNodeWithText(REMOVED).assertExists()

        post(recorded, RECORDED, AutomationCopy.show)
        waitForIdle()
        onNodeWithText(RECORDED).assertExists()
        onNodeWithText(REMOVED).assertDoesNotExist()
    }

    @Test
    fun aNewerNoticeTakesThePlaceOfTheOneOnShow() = runComposeUiTest {
        setHost()
        post(recorded, RECORDED, AutomationCopy.show)
        waitForIdle()
        onNodeWithText(RECORDED).assertExists()

        post(full, FULL, action = null)
        waitForIdle()
        onNodeWithText(FULL).assertExists()
        onNodeWithText(RECORDED).assertDoesNotExist()
        assertEquals(listOf(recorded, full), claimed)
        assertTrue(acted.isEmpty(), "a notice that gave way reported its action")
    }

    @Test
    fun aHandOversNoticeOffersTurnOnAndReportsIt() = runComposeUiTest {
        setHost()
        post(handed, HANDED, AutomationCopy.turnOnAction)
        waitForIdle()
        onNodeWithText(HANDED).assertExists()

        onNodeWithText(AutomationCopy.turnOnAction).performClick()
        waitForIdle()
        assertEquals(listOf<AutomationNotice>(handed), acted)
        onNodeWithText(HANDED).assertDoesNotExist()
    }

    @Test
    fun aClearedCurvesNoticeOffersUndoWhileItsOfferStands() = runComposeUiTest {
        val gate = CompletableDeferred<Unit>()
        setHost()
        post(cleared, AutomationCopy.cleared, AutomationCopy.undo, passed = { gate.await() })
        waitForIdle()
        onNodeWithText(AutomationCopy.cleared).assertExists()
        assertEquals(listOf<AutomationNotice>(cleared), claimed)

        onNodeWithText(AutomationCopy.undo).performClick()
        waitForIdle()
        assertEquals(listOf<AutomationNotice>(cleared), acted)
        onNodeWithText(AutomationCopy.cleared).assertDoesNotExist()
    }

    /** Spec FR-044: once another step is the latest, "Undo" would take that step back, so the message goes with its offer. */
    @Test
    fun aClearedCurvesNoticeIsTakenDownWhenItsOfferHasPassed() = runComposeUiTest {
        val gate = CompletableDeferred<Unit>()
        setHost()
        post(cleared, AutomationCopy.cleared, AutomationCopy.undo, passed = { gate.await() })
        waitForIdle()
        onNodeWithText(AutomationCopy.cleared).assertExists()

        gate.complete(Unit)
        waitForIdle()
        onNodeWithText(AutomationCopy.cleared).assertDoesNotExist()
        onNodeWithText(AutomationCopy.undo).assertDoesNotExist()
        assertTrue(acted.isEmpty(), "an offer that passed reported its action")

        // The snackbar is free for the next notice.
        post(recorded, RECORDED, AutomationCopy.show)
        waitForIdle()
        onNodeWithText(RECORDED).assertExists()
    }

    private companion object {
        const val RECORDED = "Recorded: Volume, Drums"
        const val FULL = "A curve holds 4,000 points"
        const val REMOVED = "Distortion removed"
        const val HANDED = "Automation off: Volume, Drums"
    }
}
