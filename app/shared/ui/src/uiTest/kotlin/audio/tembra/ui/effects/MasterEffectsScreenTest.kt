package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddEffect
import audio.tembra.ui.navigation.TestViewModelFactory
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.TransportCallbacks
import audio.tembra.ui.transport.TransportUiState
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The master effects screen (feature 013, contracts/effects-ui.md "MasterEffectsScreen"; T106, T117; spec FR-003 to
 * FR-005, FR-007, FR-012): the track settings screen's frame around the master's rack. The content composable over
 * controlled state: the back button and the title "Master", the section whose header reads "Effects" with Undo and
 * Redo, the transport bar in reach, the layout and the scroll told to the host, the rack's messages in the screen's
 * snackbar. And the wiring over the real ViewModel: opened again, the screen is where it was last scrolled to.
 */
@OptIn(ExperimentalTestApi::class)
class MasterEffectsScreenTest {

    private class Owner : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore = ViewModelStore()
    }

    private val calls = mutableListOf<String>()
    private val recorder = RackRecorder()
    private val snackbar = SnackbarHostState()
    private val empty = MasterEffectsUiState(transport = TransportUiState(lengthSeconds = 30.9677, hasProject = true))

    /** A rack's message for the screen's host to show, as the wiring's collector hands it over. */
    private var message by mutableStateOf<RackMessage?>(null)

    /** The master's rack holding one effect of each of [types], the card at [open] open: titled "Master", as its owner maps it. */
    private fun master(vararg types: EffectType, open: Int? = 0): MasterEffectsUiState = empty.copy(
        rack = RackFixtures.rack(types.mapIndexed { place, type -> RackFixtures.effect(place, type, open = place == open) }, target = RackTarget.Master)
            .copy(title = EffectsCopy.master),
    )

    private fun ComposeUiTest.setScreen(state: MasterEffectsUiState = empty, size: Pair<Dp, Dp>? = null) {
        setContent {
            TembraTheme {
                val text = message
                LaunchedEffect(text) {
                    if (text != null) snackbar.showRackMessage(text, EffectsCopy.message(text, null)) { calls += "overloadShown" }
                }
                Box(if (size == null) Modifier else Modifier.requiredSize(size.first, size.second)) {
                    MasterEffectsScreenContent(
                        state = state,
                        callbacks = recorder.callbacks,
                        transportCallbacks = TransportCallbacks.None.copy(onPlayPause = { calls += "play" }),
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        effectTelemetry = RackFixtures.NoTelemetry,
                        onBack = { calls += "back" },
                        onRackLayout = { calls += "layout(${it.columns},${it.singleOpen},${it.plotBeside})" },
                        onRackScroll = { calls += "scroll($it)" },
                        snackbarHostState = snackbar,
                    )
                }
            }
        }
    }

    /** What the user asked for: [calls] without what the screen tells its host by itself. */
    private fun intents(): List<String> = calls.filterNot { it.startsWith("layout(") || it.startsWith("scroll(") }

    /** Spec FR-004, FR-005 (T106): a back button and the title "Master", the master's section and nothing else, the transport bar in reach. */
    @Test
    fun theFrameIsABackButtonTheTitleTheSectionAndTheTransportBar() = runComposeUiTest {
        setScreen()
        onNodeWithTag("screen.masterEffects").assertExists()
        onNodeWithTag(EffectsTestTags.MASTER_TITLE).assertTextEquals("Master")
        onNodeWithTag(EffectsTestTags.SECTION).assertExists()
        onNodeWithText("No effects yet. Add one to shape the whole mix.").assertExists()
        onNodeWithTag(EffectsTestTags.ADD).assertHasClickAction()
        onNodeWithTag("transport.bar").assertExists()
        onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).performClick()
        onNodeWithTag("masterEffects.close").assertContentDescriptionEquals("Back").performClick()
        assertEquals(listOf("play", "back"), intents())
        val title = onNodeWithTag(EffectsTestTags.MASTER_TITLE).getUnclippedBoundsInRoot()
        val header = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot()
        val bar = onNodeWithTag("transport.bar").getUnclippedBoundsInRoot()
        assertTrue(header.top >= title.bottom && header.bottom <= bar.top, "the section $header is not between the title $title and the transport bar $bar")
    }

    /** Spec FR-003: the section's header reads "Effects" on the master's screen too, and carries the rack's switch, Undo and Redo. */
    @Test
    fun theSectionsHeaderReadsEffectsAndCarriesTheHistory() = runComposeUiTest {
        setScreen(master(EffectType.Compressor).let { it.copy(rack = it.rack.copy(canUndo = true)) })
        onNode(hasText("Effects") and isHeading()).assertExists()
        onNode(hasText("Master") and isHeading()).assertDoesNotExist()
        onNodeWithTag(EffectsTestTags.card(0)).assertExists()
        onNodeWithTag(EffectsTestTags.RACK_ON).performClick()
        onNodeWithTag(EffectsTestTags.UNDO).performClick()
        onNodeWithTag(EffectsTestTags.REDO).assertExists()
        assertEquals(listOf("rackOn(false)", "undo"), recorder.calls)
    }

    /** Contracts/effects-ui.md "Layout rules": the screen derives the rack's layout from its own size and tells it. */
    @Test
    fun theScreenTellsTheRackTheLayoutOfItsOwnSize() = runComposeUiTest {
        setScreen(size = 900.dp to 600.dp)
        waitForIdle()
        assertEquals(listOf("layout(2,false,false)"), calls.filter { it.startsWith("layout(") }, "two columns from 840 dp")
    }

    /** Spec FR-007: where the screen comes to rest is told for the rack, once it rests. */
    @Test
    fun theScrollIsToldOnceItComesToRest() = runComposeUiTest {
        setScreen(master(EffectType.Distortion, EffectType.ParametricEq, EffectType.Compressor, EffectType.Reverb, EffectType.Delay), size = 360.dp to 420.dp)
        waitForIdle()
        calls.clear()
        onNodeWithTag(EffectsTestTags.ADD).performScrollTo()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        val told = calls.filter { it.startsWith("scroll(") }
        assertEquals(1, told.size, "one offset for one scroll: $calls")
        assertTrue(told.single().removePrefix("scroll(").removeSuffix(")").toInt() > 0, "the offset told: $told")
    }

    /** Spec FR-012 (T117): a removal is answered by the screen's snackbar, which names the effect and offers Undo. */
    @Test
    fun aRemovalIsASnackbarWithUndo() = runComposeUiTest {
        var undone = 0
        setScreen(master(EffectType.Compressor))
        message = RackMessage.Removed("Reverb") { undone++ }
        waitForIdle()
        onNodeWithText("Reverb removed").assertExists()
        onNodeWithText("Undo").performClick()
        waitForIdle()
        assertEquals(1, undone)
        onNodeWithText("Reverb removed").assertDoesNotExist()
    }

    /**
     * Spec FR-007 (T106): opened again, the screen is where it was last scrolled to. The wiring over the real ViewModels:
     * each opening is a new entry with a ViewModel of its own, and the racks' store outlives them.
     */
    @Test
    fun openedAgainTheScreenIsWhereItWasLastScrolledTo() = runComposeUiTest {
        val factory = TestViewModelFactory()
        var ready by mutableStateOf(false)
        var entry by mutableStateOf(1)
        setContent {
            LaunchedEffect(factory) { factory.openDemo() }
            CompositionLocalProvider(LocalMetroViewModelFactory provides factory) {
                TembraTheme {
                    if (ready && entry != 0) {
                        key(entry) {
                            val owner = remember { Owner() }
                            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                                Box(Modifier.requiredSize(360.dp, 420.dp)) { MasterEffectsScreen(onBack = {}) }
                            }
                        }
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) { factory.project != null }
        runOnUiThread {
            for (type in listOf(EffectType.ParametricEq, EffectType.Compressor, EffectType.Reverb, EffectType.Delay)) factory.edit(AddEffect(RackTarget.Master, type))
        }
        ready = true
        waitForIdle()
        val atTop = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot().top
        onNodeWithTag(EffectsTestTags.ADD).performScrollTo()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        val scrolled = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot().top
        assertTrue(scrolled < atTop - 50.dp, "the screen did not scroll: $scrolled from $atTop")
        // Back to the Timeline, then "FX" again.
        entry = 0
        waitForIdle()
        onNodeWithTag(EffectsTestTags.MASTER_SCREEN).assertDoesNotExist()
        entry = 2
        waitForIdle()
        val again = onNodeWithTag(EffectsTestTags.SECTION).getUnclippedBoundsInRoot().top
        assertTrue(abs((again - scrolled).value) <= 1f, "the screen opened again at $again, not at $scrolled where it was left")
    }
}
