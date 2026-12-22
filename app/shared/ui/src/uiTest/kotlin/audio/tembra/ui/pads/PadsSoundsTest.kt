package audio.tembra.ui.pads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.toImmutableList

/**
 * The sounds' controls (feature 014, T098; contracts/pads-ui.md §7; spec FR-032, FR-033, FR-046, FR-048): in a grid
 * row M, S, the level as the compact fader where the column has the room and the menu; in the focus form the same for
 * the selected sound beside its name; "Level…" in the menu, with its sheet, where the row has no room for the level;
 * the pads, which sound at the press, several together; and a muted pad, which is drawn muted.
 *
 * The sequencer is rendered whole in a [PadsHost] from sounds the test holds; the callbacks record what was asked
 * and, for a level, answer as the session would, so a drag is seen through.
 */
@OptIn(ExperimentalTestApi::class)
class PadsSoundsTest {

    private var size by mutableStateOf(DpSize(1184.dp, 800.dp))
    private var windowWidth by mutableStateOf(WindowWidth.Expanded)
    private var selected by mutableStateOf(DrumSound.Kick)
    private var muted by mutableStateOf(emptySet<DrumSound>())
    private var soloed by mutableStateOf(emptySet<DrumSound>())
    private var gains by mutableStateOf(emptyMap<DrumSound, Float>())
    private var editable by mutableStateOf(true)
    private var hostDensity = 1f
    private var padRest = Color.Unspecified
    private val mutes = mutableListOf<DrumSound>()
    private val solos = mutableListOf<DrumSound>()
    private val levels = mutableListOf<Pair<DrumSound, Float>>()
    private var levelEnds = 0
    private val presses = mutableListOf<DrumSound>()

    private fun sounds() = DrumSound.entries.map { sound ->
        val audible = sound !in muted && (soloed.isEmpty() || sound in soloed)
        SoundUi(sound, gainDb = gains[sound] ?: 0f, muted = sound in muted, soloed = sound in soloed, audible = audible)
    }.toImmutableList()

    private fun ComposeUiTest.setSequencer(at: DpSize, width: WindowWidth) {
        size = at
        windowWidth = width
        setContent {
            TembraTheme {
                padRest = TembraTheme.daw.winePad
                PadsHost(size, onDensity = { hostDensity = it }) {
                    val state = PadsFixtures.sequencer(PadsFixtures.pattern(0, 4), selected = selected, editable = editable).copy(sounds = sounds())
                    val callbacks = remember {
                        PadsCallbacks(
                            onSoundPress = { presses += it; selected = it },
                            onSoundMute = { mutes += it },
                            onSoundSolo = { solos += it },
                            onSoundGain = { sound, gainDb -> levels += sound to gainDb; gains = gains + (sound to gainDb) },
                            onSoundGainEnd = { levelEnds++ },
                        )
                    }
                    PadsSequencer(
                        state = state,
                        callbacks = callbacks,
                        telemetry = ScriptedTransportTelemetry.stopped(0.0),
                        windowWidth = windowWidth,
                        shortWindow = false,
                        controls = rememberPatternControls(state, callbacks),
                    )
                }
            }
        }
    }

    private fun mute(sound: DrumSound) = PadsTestTags.soundMute(sound)
    private fun solo(sound: DrumSound) = PadsTestTags.soundSolo(sound)
    private fun level(sound: DrumSound) = PadsTestTags.soundLevel(sound)
    private fun menu(sound: DrumSound) = PadsTestTags.soundMenu(sound)

    private fun ComposeUiTest.assertLevelReads(sound: DrumSound, name: String, readout: String, value: Float) {
        onNodeWithTag(level(sound))
            .assertContentDescriptionEquals("$name level")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, readout))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(value, -60f..6f, 0)))
    }

    // --- The grid form (spec FR-033) ---------------------------------------------------------------------------------------

    @Test
    fun everyGridRowHoldsItsSoundsMuteSoloLevelAndMenuAfterItsPadWhereTheColumnHasTheRoom() = runComposeUiTest {
        setSequencer(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.FORM_GRID).assertExists()
        for (sound in DrumSound.entries) {
            val place = boundsOf(PadsTestTags.soundControls(sound))
            val parts = listOf(mute(sound), solo(sound), level(sound), menu(sound)).map { boundsOf(it) }
            for (part in parts) {
                assertTrue(part.left >= place.left - 0.5f && part.right <= place.right + 0.5f && part.top >= place.top - 0.5f && part.bottom <= place.bottom + 0.5f, "$sound: $part lies outside its place $place")
            }
            for ((before, after) in parts.zipWithNext()) assertTrue(after.left >= before.right - 0.5f, "$sound: $after does not follow $before")
            assertTrue(boundsOf(PadsTestTags.sound(sound)).right <= parts.first().left + 0.5f, "$sound: the controls do not follow the pad")
            onNodeWithTag(mute(sound)).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertContentDescriptionEquals("Mute").assertIsOff()
            onNodeWithTag(solo(sound)).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertContentDescriptionEquals("Solo").assertIsOff()
            // The level stands in the row; the menu lists the sound's Fill and Clear (US7).
            onNodeWithTag(menu(sound)).assertContentDescriptionEquals("Sound options").assertIsEnabled()
        }
        assertLevelReads(DrumSound.Snare, "Snare", "+0.0dB", 0f)
    }

    @Test
    fun muteAndSoloAskForTheirSoundAndShowTheStateTheyAreGiven() = runComposeUiTest {
        setSequencer(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(mute(DrumSound.Snare)).performClick()
        onNodeWithTag(solo(DrumSound.Kick)).performClick()
        waitForIdle()
        assertEquals(listOf(DrumSound.Snare), mutes)
        assertEquals(listOf(DrumSound.Kick), solos)
        muted = setOf(DrumSound.Snare)
        soloed = setOf(DrumSound.Kick)
        waitForIdle()
        onNodeWithTag(mute(DrumSound.Snare)).assertIsOn()
        onNodeWithTag(solo(DrumSound.Kick)).assertIsOn()
        onNodeWithTag(mute(DrumSound.Kick)).assertIsOff()
        onNodeWithTag(solo(DrumSound.Snare)).assertIsOff()
        // A switch that is on asks again, for its sound: the view model turns it off.
        onNodeWithTag(mute(DrumSound.Snare)).performClick()
        waitForIdle()
        assertEquals(listOf(DrumSound.Snare, DrumSound.Snare), mutes)
        assertTrue(presses.isEmpty(), "a switch pressed its sound's pad")
    }

    @Test
    fun aRowsLevelIsDraggedAlongItForItsSoundAloneAndADoubleTapReturnsItToZeroDecibels() = runComposeUiTest {
        gains = mapOf(DrumSound.Snare to -6f)
        setSequencer(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        assertLevelReads(DrumSound.Snare, "Snare", "−6.0dB", -6f)
        onNodeWithTag(level(DrumSound.Snare)).performTouchInput {
            down(center)
            moveBy(Offset(viewConfiguration.touchSlop + 1f, 0f))
            repeat(4) { moveBy(Offset(4f * hostDensity, 0f)) }
            up()
        }
        waitForIdle()
        assertTrue(levels.size >= 2, "the drag reported ${levels.size} values: not as it went")
        assertTrue(levels.all { it.first == DrumSound.Snare }, "another sound's level moved")
        assertEquals(levels.map { it.second }.sorted(), levels.map { it.second }, "a drag towards the end does not raise the level")
        assertTrue(levels.last().second > -6f && levels.last().second <= 6f)
        assertEquals(1, levelEnds, "one drag is one completed change")
        // Far towards the start: silence, which is no number of decibels.
        onNodeWithTag(level(DrumSound.Snare)).performTouchInput {
            down(center)
            moveBy(Offset(-200f * hostDensity, 0f))
            up()
        }
        waitForIdle()
        assertEquals(Float.NEGATIVE_INFINITY, levels.last().second)
        assertLevelReads(DrumSound.Snare, "Snare", "−∞", -60f)
        onNodeWithTag(level(DrumSound.Snare)).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(0f, levels.last().second, "a double tap returns the level to 0 dB")
        assertEquals(3, levelEnds)
        assertLevelReads(DrumSound.Snare, "Snare", "+0.0dB", 0f)
        assertLevelReads(DrumSound.Kick, "Kick", "+0.0dB", 0f)
    }

    @Test
    fun whereTheGridsColumnHasNoRoomTheLevelIsTheMenusEntryAndItsSheet() = runComposeUiTest {
        // 1 040 dp hold the grid (1 012) and leave less than the level's 96 dp.
        setSequencer(DpSize(1040.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(PadsTestTags.FORM_GRID).assertExists()
        onNodeWithTag(level(DrumSound.Clap)).assertDoesNotExist()
        onNodeWithTag(menu(DrumSound.Clap)).assertIsEnabled().performClick()
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.Clap, "level")).assertTextEquals("Level…").performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.SOUND_SHEET).assertExists()
        onNodeWithTag(PadsTestTags.SOUND_SHEET_TITLE).assertTextEquals("Clap level")
        assertLevelReads(DrumSound.Clap, "Clap", "+0.0dB", 0f)
        onNodeWithTag(level(DrumSound.Clap)).performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(-12f)) }
        waitForIdle()
        assertEquals(listOf(DrumSound.Clap to -12f), levels)
        assertEquals(1, levelEnds)
        assertLevelReads(DrumSound.Clap, "Clap", "−12.0dB", -12f)
    }

    @Test
    fun aSoundsMenuAndItsSheetThatClosedBecauseNothingWasEditableDoNotComeBack() = runComposeUiTest {
        setSequencer(DpSize(1040.dp, 800.dp), WindowWidth.Expanded)
        val list = PadsTestTags.soundMenuList(DrumSound.Clap)
        onNodeWithTag(menu(DrumSound.Clap)).performClick()
        onNodeWithTag(list).assertExists()
        editable = false
        waitForIdle()
        onNodeWithTag(list).assertDoesNotExist()
        editable = true
        waitForIdle()
        onNodeWithTag(list).assertDoesNotExist()
        onNodeWithTag(menu(DrumSound.Clap)).performClick()
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.Clap, "level")).performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.SOUND_SHEET).assertExists()
        editable = false
        waitForIdle()
        onNodeWithTag(PadsTestTags.SOUND_SHEET).assertDoesNotExist()
        editable = true
        waitForIdle()
        onNodeWithTag(PadsTestTags.SOUND_SHEET).assertDoesNotExist()
        assertTrue(levels.isEmpty())
    }

    // --- The focus form (spec FR-032) ----------------------------------------------------------------------------------

    @Test
    fun theFocusFormShowsTheSelectedSoundsMuteSoloAndLevelBesideItsName() = runComposeUiTest {
        muted = setOf(DrumSound.Snare)
        setSequencer(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        onNodeWithTag(PadsTestTags.FORM_FOCUS).assertExists()
        val name = boundsOf(PadsTestTags.SOUND_NAME)
        val parts = listOf(mute(DrumSound.Kick), solo(DrumSound.Kick), level(DrumSound.Kick), menu(DrumSound.Kick)).map { boundsOf(it) }
        assertTrue(parts.first().left >= name.right - 0.5f, "the controls do not stand after the name")
        for ((before, after) in parts.zipWithNext()) assertTrue(after.left >= before.right - 0.5f, "$after does not follow $before")
        for (part in parts) assertTrue(part.top < name.bottom && part.bottom > name.top, "$part is not on the name's line $name")
        assertTrue(parts.last().right <= boundsOf(PadsTestTags.FORM_FOCUS).right, "the controls leave the form")
        assertTrue(name.width >= 80 * hostDensity, "the name keeps ${name.width} px")
        onNodeWithTag(mute(DrumSound.Kick)).assertIsOff()
        // Only the selected sound's: another sound's controls come with its selection.
        onNodeWithTag(mute(DrumSound.Snare)).assertDoesNotExist()
        selected = DrumSound.Snare
        waitForIdle()
        onNodeWithTag(mute(DrumSound.Kick)).assertDoesNotExist()
        onNodeWithTag(mute(DrumSound.Snare)).assertIsOn().performClick()
        onNodeWithTag(solo(DrumSound.Snare)).performClick()
        waitForIdle()
        assertEquals(listOf(DrumSound.Snare), mutes)
        assertEquals(listOf(DrumSound.Snare), solos)
        assertLevelReads(DrumSound.Snare, "Snare", "+0.0dB", 0f)
    }

    @Test
    fun onTheNarrowestPhoneTheLevelIsInTheSelectedSoundsMenu() = runComposeUiTest {
        selected = DrumSound.ClosedHat
        gains = mapOf(DrumSound.ClosedHat to 3f)
        setSequencer(DpSize(320.dp, 640.dp), WindowWidth.Compact)
        onNodeWithTag(level(DrumSound.ClosedHat)).assertDoesNotExist()
        onNodeWithTag(mute(DrumSound.ClosedHat)).assertExists()
        onNodeWithTag(menu(DrumSound.ClosedHat)).assertIsEnabled().performClick()
        onNodeWithTag(PadsTestTags.soundMenuEntry(DrumSound.ClosedHat, "level")).assertTextEquals("Level…").performClick()
        waitForIdle()
        onNodeWithTag(PadsTestTags.SOUND_SHEET_TITLE).assertTextEquals("Closed Hat level")
        assertLevelReads(DrumSound.ClosedHat, "Closed Hat", "+3.0dB", 3f)
        onNodeWithTag(level(DrumSound.ClosedHat)).performTouchInput { doubleClick() }
        waitForIdle()
        assertEquals(0f, levels.last().second)
        assertTrue(levels.all { it.first == DrumSound.ClosedHat })
    }

    @Test
    fun whileNothingIsEditableTheSoundsControlsTakeNothing() = runComposeUiTest {
        editable = false
        muted = setOf(DrumSound.Kick)
        setSequencer(DpSize(1184.dp, 800.dp), WindowWidth.Expanded)
        onNodeWithTag(mute(DrumSound.Kick)).assertIsOn().assertIsNotEnabled().performClick()
        onNodeWithTag(solo(DrumSound.Kick)).assertIsNotEnabled().performClick()
        onNodeWithTag(level(DrumSound.Kick)).assertIsNotEnabled().performTouchInput { doubleClick() }
        onNodeWithTag(level(DrumSound.Kick)).performTouchInput {
            down(center)
            moveBy(Offset(-60f * hostDensity, 0f))
            up()
        }
        waitForIdle()
        assertTrue(mutes.isEmpty() && solos.isEmpty() && levels.isEmpty() && levelEnds == 0, "a control that is not available asked for something")
    }

    // --- The pads (spec FR-046, FR-032) --------------------------------------------------------------------------------

    @Test
    fun severalPadsPressedTogetherEachSoundAtThePress() = runComposeUiTest {
        setSequencer(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        val root = onRoot().fetchSemanticsNode().boundsInRoot.topLeft
        val kick = boundsOf(PadsTestTags.sound(DrumSound.Kick)).center - root
        val clap = boundsOf(PadsTestTags.sound(DrumSound.Clap)).center - root
        val crash = boundsOf(PadsTestTags.sound(DrumSound.Crash)).center - root
        onRoot().performTouchInput {
            down(0, kick)
            down(1, clap)
            down(2, crash)
        }
        waitForIdle()
        assertEquals(listOf(DrumSound.Kick, DrumSound.Clap, DrumSound.Crash), presses, "a pad waits for its release, or for the others")
        onRoot().performTouchInput {
            up(0)
            up(1)
            up(2)
        }
        waitForIdle()
        assertEquals(3, presses.size, "a release sounded a pad again")
    }

    @Test
    fun aMutedSoundsPadIsDrawnMutedAndSaysSo() = runComposeUiTest {
        muted = setOf(DrumSound.Snare)
        setSequencer(DpSize(360.dp, 740.dp), WindowWidth.Compact)
        val image = onRoot().captureToImage()
        // A corner of the pad, clear of the glyph and the name: the pad's own colour at rest, and fainter when muted.
        val heard = colorIn(image, PadsTestTags.sound(DrumSound.Clap), fx = 0.12f, fy = 0.2f)
        val silent = colorIn(image, PadsTestTags.sound(DrumSound.Snare), fx = 0.12f, fy = 0.2f)
        assertTrue(heard.distanceTo(padRest) < 0.06f, "a pad at rest is $heard, not the pad colour $padRest")
        // A muted pad is drawn half through: over the window's ground where the capture has one, as alpha where the
        // host is drawn on nothing. Laid over black, both read as a colour far from the pad's own.
        val shown = Color(silent.red * silent.alpha, silent.green * silent.alpha, silent.blue * silent.alpha)
        assertTrue(shown.distanceTo(padRest) > 0.08f, "a muted pad is drawn as one that is heard: $silent beside $heard")
        onNodeWithTag(PadsTestTags.sound(DrumSound.Snare)).assertContentDescriptionContains("muted", substring = true)
    }
}
