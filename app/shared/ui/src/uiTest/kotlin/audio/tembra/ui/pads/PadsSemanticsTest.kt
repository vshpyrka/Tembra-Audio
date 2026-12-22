package audio.tembra.ui.pads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.project.GainDb
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.transport.TransportCallbacks
import kotlinx.collections.immutable.toImmutableList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pads for a screen reader (feature 014, US8; contracts/pads-ui.md §9; spec FR-067): a step is a switch named by its
 * sound, its number among the bar's steps and, in a pattern of more than one bar, its bar, with its state as the state
 * and four actions that set each level and remove the hit in both modes; activating it does what a tap does; a pad is a
 * button that says its sound, its state and that it plays the sound; a sound's level is an adjustable value read as its
 * gain; the bar chips, the mode, Loop and Follow carry their state and the kit and the swing their value; the overview
 * is one image; and the playhead changes nothing in the tree.
 */
@OptIn(ExperimentalTestApi::class)
class PadsSemanticsTest {

    private val calls = mutableListOf<String>()
    private var state by mutableStateOf(PadsFixtures.sequencer())
    private var telemetry: TransportTelemetry = ScriptedTransportTelemetry.stopped(0.0)

    private val callbacks = PadsCallbacks(
        onStepTap = { sound, step -> calls += "tap(${sound.name},$step)" },
        onStepLevel = { sound, step, level -> calls += "level(${sound.name},$step,${level?.name})" },
        onSoundPress = { calls += "press(${it.name})" },
    )

    private fun ComposeUiTest.setPads(sequencer: PadsUiState.Sequencer, at: DpSize = Wide) {
        state = sequencer
        setContent {
            TembraTheme {
                PadsHost(at) {
                    PadsScreenContent(
                        state = state,
                        callbacks = callbacks,
                        transportCallbacks = TransportCallbacks.None,
                        telemetry = telemetry,
                        windowWidth = WindowWidth.Expanded,
                        shortWindow = false,
                    )
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.actionsOf(tag: String): List<String> =
        onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }

    private fun ComposeUiTest.perform(tag: String, label: String) {
        val action = onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == label }
        runOnIdle { assertTrue(action.action(), "$label was not taken") }
    }

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private fun hasState(state: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state)

    // --- A step ------------------------------------------------------------------------------------------------------

    @Test
    fun aStepIsASwitchNamedByItsSoundAndNumberWithItsStateAsItsState() = runComposeUiTest {
        setPads(PadsFixtures.sequencer(PadsFixtures.pattern(4, level = HitLevel.Accent)))
        onNodeWithTag(PadsTestTags.step(DrumSound.Kick, 4)).assert(hasRole(Role.Switch))
            .assertContentDescriptionEquals("Kick, step 5 of 16").assert(hasState("on, Accent")).assertIsOn()
        onNodeWithTag(PadsTestTags.step(DrumSound.Kick, 5)).assert(hasRole(Role.Switch))
            .assertContentDescriptionEquals("Kick, step 6 of 16").assert(hasState("off")).assertIsOff()
        onNodeWithTag(PadsTestTags.step(DrumSound.Snare, 0)).assertContentDescriptionEquals("Snare, step 1 of 16")
    }

    @Test
    fun inAPatternOfMoreThanOneBarAStepNamesItsBar() = runComposeUiTest {
        setPads(PadsFixtures.sequencer(PadsFixtures.pattern(4, bars = 2), bar = 1))
        onNodeWithTag(PadsTestTags.step(DrumSound.Kick, 4)).assertContentDescriptionEquals("Kick, bar 2, step 5 of 16").assert(hasState("off"))
    }

    @Test
    fun theFourActionsSetEachLevelAndRemoveInBothModesAndActivatingTapsTheStep() = runComposeUiTest {
        setPads(PadsFixtures.sequencer(PadsFixtures.pattern(4)))
        val step = PadsTestTags.step(DrumSound.Kick, 4)
        for (mode in PadsMode.entries) {
            state = state.copy(mode = mode)
            waitForIdle()
            assertEquals(listOf("Soft", "Normal", "Accent", "Remove"), actionsOf(step), "$mode")
            for (label in listOf("Soft", "Normal", "Accent", "Remove")) perform(step, label)
            onNodeWithTag(step).performSemanticsAction(SemanticsActions.OnClick)
        }
        val once = listOf("level(Kick,4,Soft)", "level(Kick,4,Normal)", "level(Kick,4,Accent)", "level(Kick,4,null)", "tap(Kick,4)")
        assertEquals(once + once, calls, "the actions and the activation are the same in both modes; the view model's tap reads the mode")
    }

    // --- The sounds --------------------------------------------------------------------------------------------------

    @Test
    fun aPadIsAButtonThatSaysItsSoundItsStateAndThatItPlaysTheSound() = runComposeUiTest {
        val sounds = DrumSound.entries.map { sound ->
            SoundUi(sound, gainDb = 0f, muted = sound == DrumSound.Snare, soloed = sound == DrumSound.Clap, audible = sound != DrumSound.Snare)
        }.toImmutableList()
        setPads(PadsFixtures.sequencer().copy(sounds = sounds))
        val kick = onNodeWithTag(PadsTestTags.sound(DrumSound.Kick)).assert(hasRole(Role.Button)).assertContentDescriptionEquals("Kick").assertIsSelected()
        assertEquals("plays the sound", kick.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        onNodeWithTag(PadsTestTags.sound(DrumSound.Snare)).assertContentDescriptionEquals("Snare, muted").assertIsNotSelected()
        onNodeWithTag(PadsTestTags.sound(DrumSound.Clap)).assertContentDescriptionEquals("Clap, soloed")
        kick.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("press(Kick)"), calls)
    }

    @Test
    fun aSoundsLevelIsAnAdjustableValueReadAsItsGain() = runComposeUiTest {
        val sounds = PadsFixtures.sounds().map { if (it.sound == DrumSound.Kick) it.copy(gainDb = -2.4f) else it }.toImmutableList()
        setPads(PadsFixtures.sequencer().copy(sounds = sounds))
        val level = onNodeWithTag(PadsTestTags.soundLevel(DrumSound.Kick)).assertContentDescriptionEquals("Kick level")
            .assert(hasState(GainDb.clamped(-2.4f).readout))
        val config = level.fetchSemanticsNode().config
        assertTrue(SemanticsProperties.ProgressBarRangeInfo in config, "the level has no range")
        assertTrue(SemanticsActions.SetProgress in config, "the level cannot be set")
    }

    // --- The controls ------------------------------------------------------------------------------------------------

    @Test
    fun theChipsTheModeLoopAndFollowCarryTheirStateAndTheKitAndTheSwingTheirValue() = runComposeUiTest {
        setPads(
            PadsFixtures.sequencer(PadsFixtures.pattern(0, bars = 2), bar = 1)
                .copy(mode = PadsMode.Level, loop = true, follow = false, swing = 20, kit = KitUi(PadsCopy.kitName(DrumKit.Electro), known = true, kit = DrumKit.Electro)),
        )
        onNodeWithTag(PadsTestTags.bar(0)).assertIsNotSelected()
        onNodeWithTag(PadsTestTags.bar(1)).assertIsSelected()
        onNodeWithTag(PadsTestTags.MODE_LEVEL).assertIsSelected()
        onNodeWithTag(PadsTestTags.MODE_STEPS).assertIsNotSelected()
        onNodeWithTag(PadsTestTags.LOOP).assertIsOn()
        onNodeWithTag(PadsTestTags.FOLLOW).assertIsOff()
        onNodeWithTag(PadsTestTags.KIT).assertContentDescriptionEquals(PadsCopy.kitPill(PadsCopy.kitName(DrumKit.Electro)))
        onNodeWithTag(PadsTestTags.SWING).assert(hasState("20 %"))
    }

    @Test
    fun theOverviewIsOneImageWithoutChildren() = runComposeUiTest {
        // The focus form with its overview: under the grid form's width, with the room the overview needs.
        setPads(PadsFixtures.sequencer(PadsFixtures.pattern(0, 4)), at = DpSize(1011.dp, 700.dp))
        val overview = onNodeWithTag(PadsTestTags.OVERVIEW).assert(hasRole(Role.Image)).assertContentDescriptionEquals("Overview of bar 1")
        assertTrue(overview.fetchSemanticsNode().children.isEmpty(), "the overview has children for assistive technology")
        assertTrue(onNodeWithTag(PadsTestTags.OVERVIEW, useUnmergedTree = true).fetchSemanticsNode().children.isEmpty())
    }

    // --- The playhead ------------------------------------------------------------------------------------------------

    @Test
    fun nothingInTheTreeChangesAsThePlayheadMoves() = runComposeUiTest {
        var seconds = 0.0
        telemetry = PadsFixtures.playingAt { seconds }
        setPads(PadsFixtures.sequencer(PadsFixtures.pattern(0, 4, 8, 12), playing = true))
        mainClock.advanceTimeBy(100)
        val before = onRoot(useUnmergedTree = true).printToString(maxDepth = Int.MAX_VALUE)
        // Across the bar: the steps sound one after another, the pads pulse, the overview's mark moves.
        for (step in 1..15) {
            seconds = step * PadsFixtures.STEP_SECONDS
            mainClock.advanceTimeBy(130)
        }
        val after = onRoot(useUnmergedTree = true).printToString(maxDepth = Int.MAX_VALUE)
        assertEquals(before, after, "the semantics tree changed while the playhead moved")
    }

    private companion object {
        val Wide = DpSize(1184.dp, 800.dp)
    }
}
