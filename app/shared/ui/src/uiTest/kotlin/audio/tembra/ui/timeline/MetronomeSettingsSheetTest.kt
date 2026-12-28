package audio.tembra.ui.timeline

import audio.tembra.core.project.CountIn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import kotlin.math.abs
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import audio.tembra.core.metronome.MetronomeSettings
import audio.tembra.core.metronome.MetronomeStyle
import audio.tembra.core.metronome.Subdivision
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.metronome.MetronomeCopy
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.METRONOME_SHEET_CELLS_TAG
import audio.tembra.ui.timeline.components.METRONOME_SHEET_SOUND_TAG
import audio.tembra.ui.timeline.components.METRONOME_SHEET_STYLE_TAG
import audio.tembra.ui.timeline.components.METRONOME_SHEET_SUBDIVISION_TAG
import audio.tembra.ui.timeline.components.METRONOME_SHEET_TAG
import audio.tembra.ui.timeline.components.METRONOME_SHEET_TEMPO_TAG
import audio.tembra.ui.timeline.components.MetronomeSettingsSheet
import audio.tembra.ui.timeline.components.metronomeSheetLabelTag
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.dp
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The transport's metronome sheet (spec FR-037, FR-038, FR-039; T108, US5; D1 T141): the project tempo read-only, the
 * signature chosen there, the four controls as intents.
 */
@OptIn(ExperimentalTestApi::class)
class MetronomeSettingsSheetTest {

    @Test
    fun theSheetShowsTheProjectTempoReadOnlyAndRoutesTheControls() = runComposeUiTest {
        val calls = mutableListOf<String>()
        setContent {
            TembraTheme {
                MetronomeSettingsSheet(
                    settings = MetronomeSettings(), tempo = Tempo(124), signature = TimeSignature.ThreeFour,
                    onTimeSignature = { calls += "signature(${it.label})" },
                    onClickSound = { calls += "sound" }, onImportCustomSound = { calls += "import" },
                    onSubdivision = { calls += "subdivision(${it.name})" }, onCycleBeat = { calls += "cycle($it)" },
                    onStyle = { calls += "style" }, onDismiss = { calls += "dismiss" },
                )
            }
        }
        waitForIdle()
        onNodeWithTag(METRONOME_SHEET_TAG).assertExists()
        onNodeWithTag(METRONOME_SHEET_TEMPO_TAG).assertContentDescriptionEquals("124 BPM, from the project").assertHasNoClickAction()
        onNodeWithTag(METRONOME_SHEET_SOUND_TAG).assertExists()
        onNodeWithTag(METRONOME_SHEET_STYLE_TAG).assertExists()
        onNodeWithTag("$METRONOME_SHEET_SUBDIVISION_TAG.${Subdivision.Two.id}").performClick()
        onNodeWithTag("${METRONOME_SHEET_CELLS_TAG.removeSuffix("s")}.3").performClick()
        assertEquals(listOf("subdivision(Two)", "cycle(2)"), calls)
    }

    /** The count-in sits under the signature (feature 010, spec FR-015): the project's value, a choice reported, read-only during a take (FR-018). */
    @Test
    fun theCountInRowSitsUnderTheSignatureAndReportsAChoice() = runComposeUiTest {
        val calls = mutableListOf<String>()
        val enabled = mutableStateOf(true)
        setContent {
            TembraTheme {
                MetronomeSettingsSheet(
                    settings = MetronomeSettings(), tempo = Tempo(124), signature = TimeSignature.FourFour,
                    onTimeSignature = {}, onClickSound = {}, onImportCustomSound = {}, onSubdivision = {}, onCycleBeat = {}, onStyle = {}, onDismiss = {},
                    countIn = CountIn.ONE_BAR, countInEnabled = enabled.value, onCountIn = { calls += "countIn(${it.name})" },
                )
            }
        }
        waitForIdle()
        val signature = onNodeWithTag(TimelineTestTags.METRONOME_SHEET_SIGNATURE).getUnclippedBoundsInRoot()
        val countIn = onNodeWithTag(TimelineTestTags.COUNT_IN).assertContentDescriptionEquals("Count-in, 1 bar").assertIsEnabled().getUnclippedBoundsInRoot()
        assertTrue(countIn.top >= signature.bottom, "the count-in $countIn is not under the signature $signature")
        onNodeWithTag(TimelineTestTags.COUNT_IN).performClick()
        onNodeWithTag("${TimelineTestTags.COUNT_IN}.${CountIn.OFF.name}").performClick()
        assertEquals(listOf("countIn(OFF)"), calls)
        enabled.value = false
        waitForIdle()
        onNodeWithTag(TimelineTestTags.COUNT_IN).assertIsNotEnabled()
    }

    /** The signature moved here from the ruler (spec FR-037, D1): the metronome's menu reads the project's and reports a change. */
    @Test
    fun theSignatureMenuReadsTheProjectSignatureAndReportsAChange() = runComposeUiTest {
        val calls = mutableListOf<String>()
        setContent {
            TembraTheme {
                MetronomeSettingsSheet(
                    settings = MetronomeSettings(), tempo = Tempo(124), signature = TimeSignature.ThreeFour,
                    onTimeSignature = { calls += "signature(${it.label})" },
                    onClickSound = {}, onImportCustomSound = {}, onSubdivision = {}, onCycleBeat = {}, onStyle = {}, onDismiss = {},
                )
            }
        }
        waitForIdle()
        onNodeWithTag(TimelineTestTags.METRONOME_SHEET_SIGNATURE).assertContentDescriptionEquals(MetronomeCopy.timeSignatureOf("3/4")).assertHasClickAction().performClick()
        onNodeWithTag("${TimelineTestTags.METRONOME_SHEET_SIGNATURE}.${TimeSignature.SixEight.id}").performClick()
        assertEquals(listOf("signature(6/8)"), calls)
        // The cells follow the project's signature: three at 3/4.
        onNodeWithTag("${METRONOME_SHEET_CELLS_TAG.removeSuffix("s")}.3").assertExists()
        onNodeWithTag("${METRONOME_SHEET_CELLS_TAG.removeSuffix("s")}.4").assertDoesNotExist()
    }

    /** The three dropdowns are drawn like the click sound pill: one height, the sound pill's fill and not the accent fill. */
    @Test
    fun everyDropdownInTheSheetHasTheClickSoundLook() = runComposeUiTest {
        var accent = Color.Unspecified
        setContent {
            TembraTheme {
                accent = TembraTheme.colors.secondaryContainer
                MetronomeSettingsSheet(
                    settings = MetronomeSettings(), tempo = Tempo(124), signature = TimeSignature.FourFour,
                    onTimeSignature = {}, onClickSound = {}, onImportCustomSound = {}, onSubdivision = {}, onCycleBeat = {}, onStyle = {}, onDismiss = {},
                )
            }
        }
        waitForIdle()
        val tags = listOf(TimelineTestTags.METRONOME_SHEET_SIGNATURE, TimelineTestTags.COUNT_IN, METRONOME_SHEET_STYLE_TAG)
        val reference = METRONOME_SHEET_SOUND_TAG
        val referenceHeight = onNodeWithTag(reference).getUnclippedBoundsInRoot().height.value
        val referenceColor = sampleNearLeftEdge(reference)
        for (tag in tags) {
            val height = onNodeWithTag(tag).getUnclippedBoundsInRoot().height.value
            assertTrue(abs(height - referenceHeight) <= 0.5f, "$tag is $height dp tall, the sound pill $referenceHeight dp")
            val color = sampleNearLeftEdge(tag)
            assertTrue(near(color, referenceColor, 0.02f), "$tag fill $color is not the sound pill's $referenceColor")
            assertTrue(!near(color, accent, 0.05f), "$tag still has the accent fill $color")
        }
    }

    private fun ComposeUiTest.sampleNearLeftEdge(tag: String): Color {
        val pixels = onNodeWithTag(tag).captureToImage().toPixelMap()
        val x = with(density) { 6.dp.toPx() }.toInt()
        return pixels[x, pixels.height / 2]
    }

    private fun near(a: Color, b: Color, tolerance: Float): Boolean =
        abs(a.red - b.red) <= tolerance && abs(a.green - b.green) <= tolerance && abs(a.blue - b.blue) <= tolerance

    /** The read-only tempo row has the 44 dp line of the dropdown rows, its label centred on it. */
    @Test
    fun theTempoRowIsAsTallAsTheOtherRows() = runComposeUiTest {
        showSheet()
        val tempo = onNodeWithTag(METRONOME_SHEET_TEMPO_TAG).getUnclippedBoundsInRoot()
        val countIn = onNodeWithTag(TimelineTestTags.COUNT_IN).getUnclippedBoundsInRoot()
        assertTrue(abs(tempo.height.value - countIn.height.value) <= 0.5f, "tempo ${tempo.height} vs count-in ${countIn.height}")
        val label = label("tempo")
        val labelCentre = (label.top.value + label.bottom.value) / 2
        val tempoCentre = (tempo.top.value + tempo.bottom.value) / 2
        assertTrue(abs(labelCentre - tempoCentre) <= 1f, "label centre $labelCentre vs tempo centre $tempoCentre")
    }

    private fun ComposeUiTest.showSheet(settings: MetronomeSettings = MetronomeSettings(), fontScale: Float? = null) {
        setContent {
            val base = LocalDensity.current
            val density = if (fontScale == null) base else Density(base.density, fontScale = fontScale)
            CompositionLocalProvider(LocalDensity provides density) {
                TembraTheme {
                    MetronomeSettingsSheet(
                        settings = settings, tempo = Tempo(124), signature = TimeSignature.FourFour,
                        onTimeSignature = {}, onClickSound = {}, onImportCustomSound = {}, onSubdivision = {}, onCycleBeat = {}, onStyle = {}, onDismiss = {},
                    )
                }
            }
        }
        waitForIdle()
    }

    private val controls = listOf(
        "signature" to TimelineTestTags.METRONOME_SHEET_SIGNATURE,
        "countIn" to TimelineTestTags.COUNT_IN,
        "sound" to METRONOME_SHEET_SOUND_TAG,
        "subdivision" to METRONOME_SHEET_SUBDIVISION_TAG,
        "style" to METRONOME_SHEET_STYLE_TAG,
    )

    private fun ComposeUiTest.label(key: String): DpRect = onNodeWithTag(metronomeSheetLabelTag(key), useUnmergedTree = true).getUnclippedBoundsInRoot()

    @Test
    fun everyControlHasItsLabelAtTheStartOfItsLine() = runComposeUiTest {
        showSheet()
        val labels = controls.map { (key, _) -> key to label(key) }
        val bounds = controls.map { (_, tag) -> onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot() }
        controls.forEachIndexed { i, (key, _) ->
            val l = labels[i].second
            val c = bounds[i]
            assertTrue(l.right <= c.left, "$key: the label $l is not left of the control $c")
            val mid = (l.top.value + l.bottom.value) / 2
            assertTrue(mid >= c.top.value && mid <= c.bottom.value, "$key: the label $l is not level with the control $c")
        }
        val rights = bounds.map { it.right.value }
        assertTrue(rights.max() - rights.min() <= 1f, "the controls do not end at one edge: $rights")
        val lefts = labels.map { it.second.left.value }
        assertTrue(lefts.max() - lefts.min() <= 1f, "the labels do not start at one edge: $lefts")
    }

    @Test
    fun theSheetOpensFullyExpanded() = runComposeUiTest {
        showSheet()
        onNodeWithTag(METRONOME_SHEET_STYLE_TAG).assertIsDisplayed()
        // The sheet is its own window, so there are two roots: the window is the taller one.
        val rootCount = onAllNodes(isRoot()).fetchSemanticsNodes().size
        val windowBottom = (0 until rootCount).maxOf { onAllNodes(isRoot())[it].getUnclippedBoundsInRoot().bottom.value }
        val style = onNodeWithTag(METRONOME_SHEET_STYLE_TAG).getUnclippedBoundsInRoot()
        assertTrue(style.bottom.value <= windowBottom, "the style pill $style is cut off by the window (bottom $windowBottom)")
    }

    /** The style row is the sheet's last, with no room under it: its list opens upward and still touches its pill. */
    @Test
    fun theStyleListOpensAtItsPill() = runComposeUiTest {
        showSheet()
        val pill = onNodeWithTag(METRONOME_SHEET_STYLE_TAG).fetchSemanticsNode()
        val pillTop = pill.positionOnScreen.y
        val pillBottom = pillTop + pill.size.height
        onNodeWithTag(METRONOME_SHEET_STYLE_TAG).performClick()
        waitForIdle()
        val first = onNodeWithTag("$METRONOME_SHEET_STYLE_TAG.${MetronomeStyle.entries.first().id}").fetchSemanticsNode()
        val last = onNodeWithTag("$METRONOME_SHEET_STYLE_TAG.${MetronomeStyle.entries.last().id}").fetchSemanticsNode()
        val listTop = first.positionOnScreen.y
        val listBottom = last.positionOnScreen.y + last.size.height
        val gap = if (listTop >= pillBottom) listTop - pillBottom else pillTop - listBottom
        // The list's own padding lies between its last entry and its edge.
        val most = with(density) { 12.dp.toPx() }
        assertTrue(gap in 0f..most, "the style list ($listTop to $listBottom) is $gap px from its pill ($pillTop to $pillBottom), at most $most")
    }

    @Test
    fun onlyTheSubdivisionLabelIsReadAloud() = runComposeUiTest {
        showSheet()
        listOf("Time signature", "Count-in", "Click sound", "Style").forEach {
            assertEquals(0, onAllNodesWithText(it).fetchSemanticsNodes().size, "\"$it\" is read twice")
        }
        onNodeWithText("Subdivision").assertExists()
    }

    @Test
    fun atTheLargestFontTheControlsWrapUnderTheirLabels() = runComposeUiTest {
        showSheet(fontScale = 2f)
        val sheet = onNodeWithTag(METRONOME_SHEET_TAG, useUnmergedTree = true).getUnclippedBoundsInRoot()
        controls.forEach { (key, tag) ->
            val c = onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue(c.right <= sheet.right + 1.dp, "$key: the control $c leaves the sheet $sheet")
            assertTrue(c.left >= sheet.left, "$key: the control $c starts left of the sheet $sheet")
        }
    }

    @Test
    fun withNoStyleThePillIsAnnouncedAsNone() = runComposeUiTest {
        showSheet(MetronomeSettings().copy(style = null))
        onNodeWithTag(METRONOME_SHEET_STYLE_TAG).assertContentDescriptionEquals("Style, none")
    }
}
