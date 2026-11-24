package audio.tembra.ui.effects

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectType
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The wiring that takes and gives back the engine's reading slots for a rack's cards (feature 013, research R15; the
 * owner's session of 2026-11-24, T178; spec FR-030, FR-073 to FR-076): one watch for each open compressor, equaliser
 * or distortion that sounds, for as long as it does, and none for a card that is collapsed, switched off, in a rack
 * that is off, or a reverb's or a delay's.
 */
@OptIn(ExperimentalTestApi::class)
class WatchPlayingSoundTest {

    private val rack = mutableStateOf<RackUi?>(null)
    private val calls = mutableListOf<String>()

    private fun ComposeUiTest.setWiring(shown: RackUi?) {
        rack.value = shown
        setContent {
            WatchPlayingSound(rack.value, watch = { calls += "watch(${it.value})" }, unwatch = { calls += "unwatch(${it.value})" })
        }
        waitForIdle()
    }

    private fun ComposeUiTest.show(next: RackUi?) {
        rack.value = next
        waitForIdle()
    }

    private fun card(index: Int, type: EffectType, open: Boolean = true, on: Boolean = true, id: EffectId = RackFixtures.id(index)): EffectUi =
        RackFixtures.effect(index, type, open = open, on = on, id = id)

    @Test
    fun anOpenCompressorEqualiserOrDistortionThatSoundsIsWatched() = runComposeUiTest {
        setWiring(RackFixtures.rack(listOf(card(0, EffectType.Distortion), card(1, EffectType.ParametricEq), card(2, EffectType.Compressor))))
        assertEquals(listOf("watch(e0)", "watch(e1)", "watch(e2)"), calls)
    }

    @Test
    fun aReverbAndADelayAreNeverWatched() = runComposeUiTest {
        setWiring(RackFixtures.rack(listOf(card(0, EffectType.Reverb), card(1, EffectType.Delay))))
        assertEquals(emptyList(), calls)
    }

    @Test
    fun aCardThatCollapsesGivesItsSlotBackAndTakesOneWhenItOpensAgain() = runComposeUiTest {
        setWiring(RackFixtures.rack(listOf(card(0, EffectType.ParametricEq))))
        show(RackFixtures.rack(listOf(card(0, EffectType.ParametricEq, open = false))))
        assertEquals(listOf("watch(e0)", "unwatch(e0)"), calls)
        show(RackFixtures.rack(listOf(card(0, EffectType.ParametricEq))))
        assertEquals(listOf("watch(e0)", "unwatch(e0)", "watch(e0)"), calls)
    }

    /** Spec FR-076: a card that does not sound costs nothing, so it holds no slot. */
    @Test
    fun aCardThatNoLongerSoundsGivesItsSlotBack() = runComposeUiTest {
        setWiring(RackFixtures.rack(listOf(card(0, EffectType.Distortion), card(1, EffectType.Compressor))))
        calls.clear()
        // Its own switch.
        show(RackFixtures.rack(listOf(card(0, EffectType.Distortion, on = false), card(1, EffectType.Compressor))))
        assertEquals(listOf("unwatch(e0)"), calls)
        // The rack's switch.
        show(RackFixtures.rack(listOf(card(0, EffectType.Distortion, on = false), card(1, EffectType.Compressor)), on = false))
        assertEquals(listOf("unwatch(e0)", "unwatch(e1)"), calls)
        show(RackFixtures.rack(listOf(card(0, EffectType.Distortion), card(1, EffectType.Compressor))))
        assertEquals(listOf("unwatch(e0)", "unwatch(e1)", "watch(e0)", "watch(e1)"), calls)
    }

    @Test
    fun aCardThatMovesInTheRackKeepsItsSlotAndOneThatLeavesGivesItBack() = runComposeUiTest {
        val distortion = card(0, EffectType.Distortion)
        val compressor = card(1, EffectType.Compressor)
        setWiring(RackFixtures.rack(listOf(distortion, compressor)))
        calls.clear()
        show(RackFixtures.rack(listOf(compressor, distortion)))
        assertEquals(emptyList(), calls, "a move is no reason to give a slot back")
        show(RackFixtures.rack(listOf(compressor)))
        assertEquals(listOf("unwatch(e0)"), calls)
        show(null)
        assertEquals(listOf("unwatch(e0)", "unwatch(e1)"), calls, "a host without a rack watches nothing")
    }
}
