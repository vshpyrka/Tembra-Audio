package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.project.TrackId
import audio.tembra.ui.designsystem.MenuLimitsProbe
import audio.tembra.ui.designsystem.assertMenuAtPointer
import audio.tembra.ui.designsystem.onScreen
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.tracksettings.TrackSettingsCallbacks
import audio.tembra.ui.tracksettings.TrackSettingsScreenContent
import audio.tembra.ui.tracksettings.TrackSettingsUiState
import audio.tembra.ui.transport.TransportCallbacks
import audio.tembra.ui.transport.TransportUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A rack on a narrow phone (feature 013; spec FR-012, FR-013, FR-064, FR-066, Constitution IV), on every target: the
 * settings screen inside a window of 360 dp by 640 dp, the narrowest phone's, whatever the target's own window is. The
 * simulator's test window and a tablet's are far wider, so what only a phone's width brings about stays unseen there:
 * a control's touch falling on its neighbour, a menu that has no room beside the pointer.
 *
 * The forced window is laid out inside the target's own, and a pop-up is placed in the target's own, so the case that
 * needs the window's edge holds the forced one against that edge ([place]).
 */
@OptIn(ExperimentalTestApi::class)
class EffectsNarrowWindowTest {

    private val recorder = RackRecorder()
    private var shown by mutableStateOf(RackFixtures.rackOf())

    /** Which corner of the target's own window the phone's window is held against. */
    private var place by mutableStateOf(Alignment.TopStart)

    /** Where a menu's list may lie in the target's own window: its probe stands at that window's top left corner. */
    private val probe = MenuLimitsProbe()

    /** The settings screen of a 360 dp by 640 dp phone, held against [place] of the target's own window; without motion. */
    private fun ComposeUiTest.setPhone(rack: RackUi) {
        shown = rack
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                    Box(Modifier.fillMaxSize().testTag(TARGET)) {
                        probe.Menu()
                        Box(Modifier.fillMaxSize().wrapContentSize(place, unbounded = true)) {
                            Box(Modifier.requiredSize(PHONE_WIDTH, PHONE_HEIGHT)) {
                                TrackSettingsScreenContent(
                                    state = TrackSettingsUiState(
                                        trackId = TrackId("t1"), name = RackFixtures.OWNER, rack = shown, canUndo = true, canRedo = true,
                                        transport = TransportUiState(lengthSeconds = 30.0, hasProject = true),
                                    ),
                                    callbacks = TrackSettingsCallbacks.None.copy(rack = recorder.callbacks),
                                    transportCallbacks = TransportCallbacks.None,
                                    telemetry = ScriptedTransportTelemetry.stopped(0.0),
                                    onBack = {},
                                )
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun rack(vararg effects: EffectUi): RackUi = RackFixtures.rack(effects.toList(), canUndo = true, canRedo = true)

    private val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    /** Where the node lies in the root, whether or not a scrolling parent shows all of it. */
    private fun SemanticsNode.inRoot(): Rect = Rect(positionInRoot, Size(size.width.toFloat(), size.height.toFloat()))

    private fun ComposeUiTest.placeOf(tag: String): Rect = onNodeWithTag(tag).fetchSemanticsNode().inRoot()

    /**
     * Spec FR-013, FR-066; the Redmi Note 5's lane, 2026-11-24: the rack's switch and a card's are switches named by
     * what they switch, each stands clear of the others and of the cards, and a finger on each switches that one. (On
     * that phone a tap meant for the rack's switch opened the first card: `aRackTallerThanItsHostKeepsItsHeaderClearOfItsCards`.)
     */
    @Test
    fun theRacksSwitchAndACardsAreTheirOwnUnderAFinger() = runComposeUiTest {
        setPhone(
            rack(
                RackFixtures.effect(0, EffectType.ParametricEq, settings = EqSettings.Default.withBand(1) { it.copy(on = false) }),
                RackFixtures.effect(1, EffectType.Reverb, open = false, on = false),
            ),
        )
        onNodeWithTag(EffectsTestTags.RACK_ON).performScrollTo().assert(isSwitch).assertContentDescriptionEquals("All effects").assertIsOn()
        onNodeWithTag(EffectsTestTags.cardOn(0)).assert(isSwitch).assertContentDescriptionEquals("Parametric EQ").assertIsOn()
        onNodeWithTag(EffectsTestTags.cardOn(1)).assert(isSwitch).assertContentDescriptionEquals("Reverb").assertIsOff()
        onNodeWithTag(EffectsTestTags.bandOn(0, 1)).assert(isSwitch).assertContentDescriptionEquals("band 2").assertIsOff()

        // The header's three controls side by side, none over another, and all of them above the first card.
        val header = listOf(EffectsTestTags.RACK_ON, EffectsTestTags.UNDO, EffectsTestTags.REDO)
        val first = placeOf(EffectsTestTags.card(0))
        for (tag in header) {
            onNodeWithTag(tag).assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
            val control = placeOf(tag)
            assertTrue(control.bottom <= first.top, "$tag ($control) reaches into the first card ($first)")
            for (other in header) if (other != tag) assertTrue(!control.overlaps(placeOf(other)), "$tag ($control) lies over $other (${placeOf(other)})")
        }
        // A card's switch and its menu button stand beside each other inside its header.
        for (card in 0..1) {
            assertTrue(!placeOf(EffectsTestTags.cardOn(card)).overlaps(placeOf(EffectsTestTags.cardMenu(card))), "card $card: the switch lies over the menu button")
        }

        onNodeWithTag(EffectsTestTags.RACK_ON).performClick()
        onNodeWithTag(EffectsTestTags.cardOn(1)).performScrollTo().performClick()
        assertEquals(listOf("rackOn(false)", "effectOn(e1,true)"), recorder.calls)
        recorder.calls.clear()
        onNodeWithTag(EffectsTestTags.cardOn(0)).performScrollTo().performClick()
        onNodeWithTag(EffectsTestTags.UNDO).performScrollTo().performClick()
        onNodeWithTag(EffectsTestTags.REDO).performClick()
        onNodeWithTag(EffectsTestTags.cardHeader(1)).performScrollTo().performClick()
        assertEquals(listOf("effectOn(e0,false)", "undo", "redo", "toggle(e1)"), recorder.calls)
    }

    /**
     * The same tap in the place where the Redmi Note 5 met it: a host that does not scroll and is shorter than its
     * rack, as that phone's 760 dp window was for the two open cards of the semantics test. The cards run out of the
     * host at its foot; they never rise over the section's header, whose switch stays the rack's own.
     */
    @Test
    fun aRackTallerThanItsHostKeepsItsHeaderClearOfItsCards() = runComposeUiTest {
        val tall = rack(RackFixtures.effect(0, EffectType.ParametricEq), RackFixtures.effect(1, EffectType.Compressor), RackFixtures.effect(2, EffectType.Reverb))
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true)) {
                    Box(Modifier.fillMaxSize().wrapContentSize(Alignment.TopStart, unbounded = true)) {
                        Column(Modifier.requiredSize(PHONE_WIDTH, PHONE_HEIGHT).padding(horizontal = MARGIN)) {
                            EffectRackSection(rack = tall, callbacks = recorder.callbacks, telemetry = RackFixtures.NoTelemetry, spectrum = RackFixtures.NoSpectrum, layout = SEVERAL_OPEN, showHistory = true)
                        }
                    }
                }
            }
        }
        waitForIdle()
        val header = placeOf(EffectsTestTags.SECTION)
        val first = placeOf(EffectsTestTags.card(0))
        val last = placeOf(EffectsTestTags.card(2))
        assertTrue(last.bottom > header.top + PHONE_HEIGHT.value * density.density, "the rack ends at ${last.bottom} px: it is not taller than its host, the case is not the one meant")
        assertTrue(first.top >= header.bottom, "the first card ($first) rose over the section's header ($header)")
        onNodeWithTag(EffectsTestTags.RACK_ON).performClick()
        assertEquals(listOf("rackOn(false)"), recorder.calls)
    }

    /** The list of the menu of the card at [card]: the node that shares the menu button's tag while the list is open. */
    private fun ComposeUiTest.menuList(card: Int): SemanticsNode? =
        onAllNodesWithTag(EffectsTestTags.cardMenu(card)).fetchSemanticsNodes().filter { it.size.height > it.size.width }.maxByOrNull { it.size.height }

    /**
     * Spec FR-064 (011 FR-012): a secondary click anywhere on a card opens that card's menu with a corner at the
     * pointer: to the pointer's right and below it where there is room, to its left or above it where there is not,
     * and inside where a list may lie in the window either way. On a phone the card's switch and its right-hand knobs
     * are nearer the window's edge than the list is wide. The phone's window is held against the target's top left
     * corner, where the list opens downward, and against its bottom right, where it must open leftward and upward on
     * every target. There the card's lowest controls stand nearer the window's foot than a list may come (Material's
     * margin above the system's bar): their list rests against that limit, as near them as it may be
     * (`assertMenuAtPointer`).
     */
    @Test
    fun aSecondaryClickOpensTheCardsMenuWithACornerAtThePointerInsideTheWindow() = runComposeUiTest {
        val tolerance = TOLERANCE.value * density.density
        setPhone(rack(RackFixtures.effect(0, EffectType.Reverb, open = false), RackFixtures.effect(1, EffectType.ParametricEq, selectedBand = 0)))
        val limits = probe.measure(this, TARGET)
        // How many of the lists had to open to the pointer's left, and how many above it.
        var leftward = 0
        var upward = 0
        for (corner in listOf(Alignment.TopStart, Alignment.BottomEnd)) {
            place = corner
            waitForIdle()
            for (place in listOf(
                EffectsTestTags.cardHeader(1), EffectsTestTags.cardOn(1), EffectsTestTags.plot(1), EffectsTestTags.handle(1, EqPlot.nodeId(3)),
                EffectsTestTags.knob(1, "frequency"), EffectsTestTags.knob(1, "width"), EffectsTestTags.band(1, 3),
            )) {
                val where = "after a secondary click on $place, the phone at the target's ${if (corner == Alignment.TopStart) "top left" else "bottom right"}"
                assertEquals(null, menuList(1), "a menu is open before the click on $place")
                val node = onNodeWithTag(place).performScrollTo().fetchSemanticsNode()
                val pointer = node.positionOnScreen - node.positionInRoot + node.boundsInRoot.center
                onNodeWithTag(place).performMouseInput { rightClick() }
                waitForIdle()
                val list = (menuList(1) ?: error("$where: no menu opened")).onScreen()
                assertMenuAtPointer(list, pointer, limits, tolerance, where)
                if (list.right <= pointer.x + tolerance) leftward++
                if (list.bottom <= pointer.y + tolerance) upward++
                assertEquals(emptyList(), recorder.calls, "$where: something happened besides the menu")
                // "Move up" closes the menu.
                onNodeWithTag(EffectsTestTags.menuEntry(1, EffectsTestTags.ENTRY_MOVE_UP)).performClick()
                waitForIdle()
                assertEquals(listOf("move(e1,Up)"), recorder.calls)
                recorder.calls.clear()
            }
        }
        // Against the target's bottom right corner the lists have no room on the right of the card's right-hand controls
        // nor below the lower ones: the case would prove nothing if none of them had had to turn.
        assertTrue(leftward > 0 && upward > 0, "$leftward lists opened leftward and $upward upward: the phone's window was not at the target's edge")
    }

    /** Spec FR-064, Constitution IV: on the phone every target of a card and of the section's header measures 44 dp or more. */
    @Test
    fun everyTargetMeasuresFortyFourDpOnThePhone() = runComposeUiTest {
        setPhone(rack(RackFixtures.effect(0, EffectType.ParametricEq, selectedBand = 2), RackFixtures.effect(1, EffectType.Delay, open = false)))
        for (tag in listOf(
            EffectsTestTags.RACK_ON, EffectsTestTags.UNDO, EffectsTestTags.REDO, EffectsTestTags.cardHeader(0), EffectsTestTags.cardOn(0), EffectsTestTags.cardMenu(0),
            EffectsTestTags.handle(0, EqPlot.nodeId(0)), EffectsTestTags.band(0, 3), EffectsTestTags.bandOn(0, 3), EffectsTestTags.chip(0, "lowCut"),
            EffectsTestTags.cardHeader(1), EffectsTestTags.cardOn(1), EffectsTestTags.cardMenu(1), EffectsTestTags.ADD,
        )) {
            onNodeWithTag(tag).assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
        }
    }

    private companion object {
        /** The target's own window: the root the forced phone is laid out in. */
        const val TARGET = "test.target"

        /** The narrowest phone the app is tested on, and the height of a short one. */
        val PHONE_WIDTH = 360.dp
        val PHONE_HEIGHT = 640.dp

        /** The settings form's margins. */
        val MARGIN = 16.dp

        /** A layout that lets every card be open, as the semantics test's. */
        val SEVERAL_OPEN = RackLayout.from(600.dp, 800.dp)

        /** A corner at the pointer: the offset is rounded to whole pixels on its way. */
        val TOLERANCE = 2.dp
    }
}
