package audio.tembra.ui.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.project.TrackId
import audio.tembra.ui.designsystem.assertDisplayedWithin
import audio.tembra.ui.designsystem.largeFonts
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.theme.LocalTembraMotion
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.tracksettings.TrackSettingsCallbacks
import audio.tembra.ui.tracksettings.TrackSettingsScreenContent
import audio.tembra.ui.tracksettings.TrackSettingsTestTags
import audio.tembra.ui.tracksettings.TrackSettingsUiState
import audio.tembra.ui.transport.TransportCallbacks
import audio.tembra.ui.transport.TransportUiState
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A rack at 360 dp of width, at the default and at the largest font size (feature 013, contracts/effects-ui.md "Layout
 * rules"; T139; spec FR-063, FR-064, User Story 9 scenario 1, SC-010): on the settings screen the section's header, one
 * open card of each of the five effects with its whole plot and all its controls, the collapsed row, the picker's list,
 * a card's menu and the transport bar are whole. Whole means, for every text of the rack: no line dropped or cut short
 * with an ellipsis, inside its card (or its list), over no other text and over no control that is not its own; and for
 * the controls: none over another, each one reachable by scrolling, between the screen's header and the transport bar.
 *
 * The largest size is the 200 % the other screens' tests take for it. A plot's own labels and a node's number are part
 * of the picture and keep their size at every font scale (`PlotStyle`, `CurveHandle`); their place is the plot tests'.
 */
@OptIn(ExperimentalTestApi::class)
class EffectsLargeFontTest {

    private val shown = mutableStateOf(RackFixtures.rackOf())

    /** The settings screen of a 360 dp phone at [fontScale] times the font size, its rack as [shown] has it; without motion. */
    private fun ComposeUiTest.setScreen(rack: RackUi, fontScale: Float) {
        shown.value = rack
        setContent {
            TembraTheme {
                CompositionLocalProvider(LocalTembraMotion provides TembraMotion(reduceMotion = true), LocalDensity provides largeFonts(fontScale)) {
                    Box(Modifier.requiredSize(360.dp, 800.dp)) {
                        TrackSettingsScreenContent(
                            state = TrackSettingsUiState(
                                trackId = TrackId("t1"), name = RackFixtures.OWNER, rack = shown.value, canUndo = true, canRedo = true,
                                transport = TransportUiState(lengthSeconds = 30.0, hasProject = true),
                            ),
                            callbacks = TrackSettingsCallbacks.None,
                            transportCallbacks = TransportCallbacks.None,
                            telemetry = ScriptedTransportTelemetry.stopped(0.0),
                            onBack = {},
                        )
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun rack(vararg effects: EffectUi): RackUi = RackFixtures.rack(effects.toList(), canUndo = true, canRedo = true)

    private fun SemanticsNode.tag(): String? = config.getOrNull(SemanticsProperties.TestTag)

    /** Where the node lies in the root, whether or not a scrolling parent shows it. */
    private fun SemanticsNode.place(): Rect = Rect(positionInRoot, Size(size.width.toFloat(), size.height.toFloat()))

    private fun SemanticsNode.isUnder(other: SemanticsNode): Boolean = generateSequence(parent) { it.parent }.any { it.id == other.id }

    private fun SemanticsNode.layout(): TextLayoutResult? {
        val results = mutableListOf<TextLayoutResult>()
        val action = config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return null
        return if (action(results)) results.firstOrNull() else null
    }

    private fun SemanticsNode.words(): String = config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()

    /** Whether two places share more than [slack] pixels both ways: an edge shared after rounding is no overlap. */
    private fun Rect.covers(other: Rect, slack: Float): Boolean =
        minOf(right, other.right) - maxOf(left, other.left) > slack && minOf(bottom, other.bottom) - maxOf(top, other.top) > slack

    private fun Rect.holds(other: Rect, slack: Float): Boolean =
        other.left >= left - slack && other.top >= top - slack && other.right <= right + slack && other.bottom <= bottom + slack

    /** The texts under the node tagged [container], as the unmerged tree has them. */
    private fun ComposeUiTest.textsUnder(container: String): List<SemanticsNode> =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) and hasAnyAncestor(hasTestTag(container)), useUnmergedTree = true).fetchSemanticsNodes()

    private fun ComposeUiTest.node(tag: String): SemanticsNode = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()

    /**
     * Every text under [container] is whole and inside it, over no other text and over none of [controls] but its own
     * (a chip's label lies on its chip); and none of [controls] lies over another.
     */
    private fun ComposeUiTest.assertWhole(container: String, controls: List<String>, what: String) {
        val slack = with(density) { 0.75.dp.toPx() }
        val box = node(container).place()
        val texts = textsUnder(container)
        assertTrue(texts.isNotEmpty(), "$what: no text under $container")
        for (text in texts) {
            val layout = text.layout()
            if (layout != null) {
                val cut = layout.multiParagraph.didExceedMaxLines || (0 until layout.lineCount).any { layout.isLineEllipsized(it) }
                assertTrue(!cut, "$what: \"${text.words()}\" is cut short (${layout.lineCount} lines in ${layout.size})")
            }
            assertTrue(box.holds(text.place(), slack), "$what: \"${text.words()}\" at ${text.place()} leaves $container at $box")
        }
        for (first in texts.indices) for (second in first + 1 until texts.size) {
            val a = texts[first]
            val b = texts[second]
            assertTrue(!a.place().covers(b.place(), slack), "$what: \"${a.words()}\" at ${a.place()} lies over \"${b.words()}\" at ${b.place()}")
        }
        val placed = controls.map { node(it) }
        for (control in placed) {
            for (text in texts) {
                if (text.isUnder(control)) continue
                assertTrue(!control.place().covers(text.place(), slack), "$what: \"${text.words()}\" at ${text.place()} lies over ${control.tag()} at ${control.place()}")
            }
        }
        for (first in placed.indices) for (second in first + 1 until placed.size) {
            val a = placed[first]
            val b = placed[second]
            assertTrue(!a.place().covers(b.place(), slack), "$what: ${a.tag()} at ${a.place()} lies over ${b.tag()} at ${b.place()}")
        }
    }

    /** The settings of each effect that show the most: an equaliser with a cut, whose slope has chips, and a selected band, whose readout stands on the plot. */
    private fun effect(type: EffectType, open: Boolean = true): EffectUi = when (type) {
        EffectType.ParametricEq -> RackFixtures.effect(0, type, open = open, settings = EqSettings.Default.withBand(0) { it.copy(type = EqBandType.LowCut) }, selectedBand = 0)
        EffectType.Distortion, EffectType.Compressor, EffectType.Reverb, EffectType.Delay -> RackFixtures.effect(0, type, open = open)
    }

    /** The controls of an open card of [type] that take room of their own: none may lie over another, and no text over one that is not its own. */
    private fun controlsOf(type: EffectType): List<String> {
        val knobs = when (type) {
            EffectType.Distortion -> listOf("drive", "tone", "mix", "output")
            EffectType.ParametricEq -> listOf("frequency", "gain", "width")
            EffectType.Compressor -> listOf("threshold", "ratio", "attack", "release", "knee", "makeup")
            EffectType.Reverb -> listOf("decay", "preDelay", "damping", "mix")
            EffectType.Delay -> listOf("time", "feedback", "damping", "mix")
        }
        val chips = when (type) {
            EffectType.Distortion -> listOf("tube", "tape", "clip")
            EffectType.ParametricEq -> listOf("lowCut", "lowShelf", "bell", "notch", "highShelf", "highCut", "db12", "db24")
            EffectType.Delay -> listOf("sync", "pingPong")
            EffectType.Compressor, EffectType.Reverb -> emptyList()
        }
        // A band's switch stands in its row: the row's words are checked against the switch.
        val switches = if (type == EffectType.ParametricEq) (0 until EqSettings.BANDS).map { EffectsTestTags.bandOn(0, it) } else emptyList()
        return listOf(EffectsTestTags.cardOn(0), EffectsTestTags.cardMenu(0), EffectsTestTags.plot(0)) +
            switches + chips.map { EffectsTestTags.chip(0, it) } + knobs.map { EffectsTestTags.knob(0, it) }
    }

    /** One open card of each effect, the section's header and the transport bar, whole on the settings screen at [fontScale]. */
    private fun ComposeUiTest.assertEveryOpenCardIsWhole(fontScale: Float) {
        setScreen(rack(effect(EffectType.Distortion)), fontScale)
        val size = "at ${(fontScale * 100).toInt()} % of the font size"
        for (type in EffectType.entries) {
            shown.value = rack(effect(type))
            waitForIdle()
            val what = "${type.wire} $size"
            assertWhole(EffectsTestTags.card(0), controlsOf(type), what)
            assertWhole(EffectsTestTags.SECTION, listOf(EffectsTestTags.RACK_ON, EffectsTestTags.UNDO, EffectsTestTags.REDO), "the section's header, $what")
            // A plot keeps its height and the card's width at every font size (spec FR-063).
            val card = onNodeWithTag(EffectsTestTags.card(0)).getUnclippedBoundsInRoot()
            val plot = onNodeWithTag(EffectsTestTags.plot(0)).getUnclippedBoundsInRoot()
            assertTrue(plot.bottom - plot.top >= 160.dp - 0.5.dp && plot.right - plot.left >= card.right - card.left - 2.5.dp, "$what: the plot is $plot in the card $card")
            // Usable: every control comes into view between the screen's header and the transport bar.
            val viewport = onNodeWithTag(TrackSettingsTestTags.FORM).getUnclippedBoundsInRoot()
            val bar = onNodeWithTag(TRANSPORT_BAR).getUnclippedBoundsInRoot()
            assertTrue(viewport.bottom <= bar.top + 0.5.dp, "$what: the form $viewport reaches under the transport bar $bar")
            for (tag in controlsOf(type) + EffectsTestTags.ADD) {
                onNodeWithTag(tag).performScrollTo()
                waitForIdle()
                onNodeWithTag(tag).assertDisplayedWithin(viewport, "$what: $tag scrolled into view")
            }
            onNodeWithTag(PerfAnchors.TRANSPORT_PLAY).assertIsDisplayed()
            assertWhole(EffectsTestTags.ADD, emptyList(), "\"Add effect\", $what")
        }
    }

    /** User Story 9 scenario 1 at the default font size. */
    @Test
    fun at360DpEveryOpenCardItsHeaderAndTheTransportBarAreWhole() = runComposeUiTest {
        assertEveryOpenCardIsWhole(fontScale = 1f)
    }

    /** User Story 9 scenario 1 at the largest font size (spec FR-063: "the largest font size included"). */
    @Test
    fun atTheLargestFontEveryOpenCardItsHeaderAndTheTransportBarAreWhole() = runComposeUiTest {
        assertEveryOpenCardIsWhole(fontScale = LARGEST)
    }

    /** The name in the header of the card at 0, as the unmerged tree has it. */
    private fun ComposeUiTest.nameOf(type: EffectType): SemanticsNode =
        textsUnder(EffectsTestTags.cardHeader(0)).single { it.words() == RackFixtures.nameOf(type) }

    /** The size the name is written in, in pixels. */
    private fun TextLayoutResult.fontPx(): Float = with(layoutInput.density) { layoutInput.style.fontSize.toPx() }

    /** No line of [layout] but the last ends inside a word of [name]: where the name goes on, a space was left behind. */
    private fun assertNoWordIsBroken(layout: TextLayoutResult, name: String, what: String) {
        for (line in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(line)
            assertTrue(
                name[end - 1].isWhitespace(),
                "$what: \"$name\" is broken inside a word: \"${name.substring(layout.getLineStart(line), end)}\" and \"${name.substring(end)}\"",
            )
        }
    }

    /** Whether the collapsed card at 0 shows the small picture of its curve. */
    private fun ComposeUiTest.showsPicture(): Boolean =
        onAllNodes(hasTestTag(EffectsTestTags.cardPicture(0)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /**
     * The owner's session of 2026-11-24 (T183; spec FR-017, FR-064): at the largest font a collapsed card's name is
     * fitted before it is wrapped and never broken inside a word. Until then a name of ten letters went onto two lines
     * inside the word beside the 72 dp picture ("Compre", "ssor"; "Distorti", "on"; "Parame", "tric EQ"). Now the name
     * is made smaller first, down to the size of the medium label, which is still read; a name that then needs two
     * lines goes on at a space; and where a single word cannot fit beside the picture even so, the picture gives up
     * its place at that font size and the name has the row.
     */
    @Test
    fun atTheLargestFontACollapsedCardsNameIsFittedAndNeverBrokenInsideAWord() = runComposeUiTest {
        setScreen(rack(effect(EffectType.Distortion, open = false)), LARGEST)
        val full = with(density) { 14.dp.toPx() } * LARGEST
        val floor = with(density) { 12.dp.toPx() } * LARGEST
        for (type in EffectType.entries) {
            shown.value = rack(RackFixtures.effect(0, type, open = false))
            waitForIdle()
            val name = RackFixtures.nameOf(type)
            val what = "the collapsed ${type.wire} card at the largest font"
            val layout = nameOf(type).layout() ?: error("$what: the name has no layout")
            assertNoWordIsBroken(layout, name, what)
            if (' ' !in name) assertTrue(layout.lineCount == 1, "$what: \"$name\" is on ${layout.lineCount} lines")
            assertTrue(!layout.didOverflowWidth && !layout.didOverflowHeight, "$what: \"$name\" does not fit the ${layout.size} it is given")
            assertTrue(layout.fontPx() >= floor - 0.5f && layout.fontPx() <= full + 0.5f, "$what: \"$name\" is written at ${layout.fontPx()} px, outside $floor to $full")
            // Nothing is cut or covered, the picture where it is shown included.
            val picture = if (showsPicture()) listOf(EffectsTestTags.cardPicture(0)) else emptyList()
            assertWhole(EffectsTestTags.card(0), listOf(EffectsTestTags.cardOn(0), EffectsTestTags.cardMenu(0)) + picture, what)
            // The picture keeps its size wherever it is shown: it gives up its place whole, never a part of it.
            if (picture.isNotEmpty()) {
                val bounds = onNodeWithTag(EffectsTestTags.cardPicture(0), useUnmergedTree = true).getUnclippedBoundsInRoot()
                assertTrue(bounds.right - bounds.left >= 72.dp - 0.5.dp && bounds.bottom - bounds.top >= 24.dp - 0.5.dp, "$what: the picture is $bounds")
            }
        }
        // A short name fits beside its picture at every font size: the picture stays.
        for (type in listOf(EffectType.Reverb, EffectType.Delay)) {
            shown.value = rack(RackFixtures.effect(0, type, open = false))
            waitForIdle()
            assertTrue(showsPicture(), "the collapsed ${type.wire} card lost its picture at the largest font")
        }
    }

    /** T183: nothing changes at the default font size: every name on one line at the large label's size, beside its picture. */
    @Test
    fun atTheDefaultFontACollapsedCardsNameAndPictureAreAsTheyWere() = runComposeUiTest {
        setScreen(rack(effect(EffectType.Distortion, open = false)), fontScale = 1f)
        val full = with(density) { 14.dp.toPx() }
        for (type in EffectType.entries) {
            shown.value = rack(RackFixtures.effect(0, type, open = false))
            waitForIdle()
            val name = RackFixtures.nameOf(type)
            val what = "the collapsed ${type.wire} card at the default font"
            val layout = nameOf(type).layout() ?: error("$what: the name has no layout")
            assertTrue(layout.lineCount == 1, "$what: \"$name\" is on ${layout.lineCount} lines")
            assertTrue(abs(layout.fontPx() - full) < 0.01f, "$what: \"$name\" is written at ${layout.fontPx()} px, not $full")
            assertTrue(showsPicture(), "$what: no picture")
            val bounds = onNodeWithTag(EffectsTestTags.cardPicture(0), useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue(abs((bounds.right - bounds.left - 72.dp).value) < 0.5f && abs((bounds.bottom - bounds.top - 24.dp).value) < 0.5f, "$what: the picture is $bounds")
            assertWhole(EffectsTestTags.card(0), listOf(EffectsTestTags.cardOn(0), EffectsTestTags.cardMenu(0), EffectsTestTags.cardPicture(0)), what)
            val header = onNodeWithTag(EffectsTestTags.cardHeader(0)).getUnclippedBoundsInRoot()
            assertTrue(abs((header.bottom - header.top - 56.dp).value) < 0.5f, "$what: the row is ${header.bottom - header.top} tall")
        }
    }

    /** T183: an open card's name is fitted the same way, so a card's row does not change its name's size as it opens. */
    @Test
    fun atTheLargestFontAnOpenCardsNameIsNeverBrokenInsideAWordEither() = runComposeUiTest {
        setScreen(rack(effect(EffectType.Distortion)), LARGEST)
        for (type in EffectType.entries) {
            shown.value = rack(effect(type))
            waitForIdle()
            val name = RackFixtures.nameOf(type)
            val layout = nameOf(type).layout() ?: error("the open ${type.wire} card's name has no layout")
            assertNoWordIsBroken(layout, name, "the open ${type.wire} card at the largest font")
            assertTrue(!showsPicture(), "the open ${type.wire} card shows the small picture")
        }
    }

    /**
     * Spec FR-017 at the largest font: a collapsed card's name and caption, its small picture, its switch and its menu
     * keep clear of one another, with the longest caption a preset gives the effect.
     */
    @Test
    fun atTheLargestFontACollapsedCardsRowIsWhole() = runComposeUiTest {
        setScreen(rack(effect(EffectType.Distortion, open = false)), LARGEST)
        for (type in EffectType.entries) {
            // The longest caption a preset gives the effect.
            val longest = EffectPresets.of(type).maxBy { it.name.length }
            shown.value = rack(RackFixtures.effect(0, type, open = false, settings = longest.settings))
            waitForIdle()
            assertWhole(EffectsTestTags.card(0), listOf(EffectsTestTags.cardOn(0), EffectsTestTags.cardMenu(0)), "the collapsed ${type.wire} card \"${longest.name}\"")
            val header = onNodeWithTag(EffectsTestTags.cardHeader(0)).getUnclippedBoundsInRoot()
            assertTrue(header.bottom - header.top >= 56.dp - 0.5.dp, "the collapsed row is ${header.bottom - header.top} tall")
        }
        // "A rack holds eight effects" is the button's text at eight.
        shown.value = RackFixtures.rack(List(RackFixtures.MAX) { RackFixtures.effect(it, EffectType.Reverb, open = false) })
        waitForIdle()
        assertWhole(EffectsTestTags.ADD, emptyList(), "\"A rack holds eight effects\"")
    }

    /** Spec FR-011 at the largest font: the picker's five rows, each a name over its line, are whole and keep clear of one another. */
    @Test
    fun atTheLargestFontThePickersRowsAreWhole() = runComposeUiTest {
        setScreen(rack(), LARGEST)
        onNodeWithTag(EffectsTestTags.ADD).performScrollTo().performClick()
        waitForIdle()
        val rows = EffectType.entries.map { EffectsTestTags.picker(it.wire) }
        for (row in rows) assertWhole(row, emptyList(), "the picker's row $row")
        val slack = with(density) { 0.75.dp.toPx() }
        val places = rows.map { node(it).place() }
        for (first in places.indices) for (second in first + 1 until places.size) {
            assertTrue(!places[first].covers(places[second], slack), "the picker's rows ${rows[first]} and ${rows[second]} overlap: ${places[first]} and ${places[second]}")
        }
    }

    /** Spec FR-012, FR-061 at the largest font: no row of a card's menu or of its presets is cut short. */
    @Test
    fun atTheLargestFontACardsMenuAndItsPresetsAreWhole() = runComposeUiTest {
        setScreen(rack(effect(EffectType.ParametricEq)), LARGEST)
        onNodeWithTag(EffectsTestTags.cardMenu(0)).performScrollTo().performClick()
        waitForIdle()
        for (entry in listOf(EffectsTestTags.ENTRY_PRESETS, EffectsTestTags.ENTRY_MOVE_UP, EffectsTestTags.ENTRY_MOVE_DOWN, EffectsTestTags.ENTRY_RESET, EffectsTestTags.ENTRY_REMOVE)) {
            assertWhole(EffectsTestTags.menuEntry(0, entry), emptyList(), "the menu's row $entry")
        }
        onNodeWithTag(EffectsTestTags.menuEntry(0, EffectsTestTags.ENTRY_PRESETS)).performClick()
        waitForIdle()
        for (place in EffectPresets.of(EffectType.ParametricEq).indices) assertWhole(EffectsTestTags.cardPreset(0, place), emptyList(), "the preset's row $place")
    }

    /**
     * Spec SC-010, FR-026, FR-046 on the settings screen at 360 dp and [fontScale] times the font size: with a default
     * equaliser, whose four nodes stand level, and each band selected in turn, the selected band's readout stays inside
     * the plot and lies over no other band's node. (On the screenshots of 2026-11-23 it stood beside node 1 over node 2,
     * and at the largest font over nodes 2 and 3.)
     */
    private fun ComposeUiTest.assertTheSelectedBandsReadoutCoversNoOtherNode(fontScale: Float) {
        setScreen(rack(RackFixtures.effect(0, EffectType.ParametricEq)), fontScale)
        val slack = with(density) { 0.75.dp.toPx() }
        val nodes = (0 until EqSettings.BANDS).map { EffectsTestTags.handle(0, EqPlot.nodeId(it)) }
        for (band in nodes.indices) {
            shown.value = rack(RackFixtures.effect(0, EffectType.ParametricEq, selectedBand = band))
            waitForIdle()
            val plot = node(EffectsTestTags.plot(0)).place()
            val readout = node(nodes[band] + ".readout").place()
            assertTrue(plot.holds(readout, slack), "the readout of band ${band + 1} at $readout leaves the plot at $plot")
            for (other in nodes - nodes[band]) {
                assertTrue(!node(other).place().covers(readout, slack), "with band ${band + 1} selected its readout at $readout lies over $other at ${node(other).place()}")
            }
        }
        // A cut's readout is the longest: it stays inside the plot too.
        shown.value = rack(effect(EffectType.ParametricEq))
        waitForIdle()
        val cut = node(nodes[0] + ".readout").place()
        assertTrue(node(EffectsTestTags.plot(0)).place().holds(cut, slack), "the cut's readout at $cut leaves the plot")
        for (other in nodes.drop(1)) assertTrue(!node(other).place().covers(cut, slack), "the cut's readout at $cut lies over $other at ${node(other).place()}")
    }

    @Test
    fun at360DpTheSelectedBandsReadoutCoversNoOtherNode() = runComposeUiTest {
        assertTheSelectedBandsReadoutCoversNoOtherNode(fontScale = 1f)
    }

    @Test
    fun atTheLargestFontTheSelectedBandsReadoutCoversNoOtherNode() = runComposeUiTest {
        assertTheSelectedBandsReadoutCoversNoOtherNode(fontScale = LARGEST)
    }

    private companion object {
        /** The largest font size, as the other screens' tests take it. */
        const val LARGEST = 2f
        const val TRANSPORT_BAR = "transport.bar"
    }
}
