package audio.tembra.ui.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.EffectType
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.TrackId
import audio.tembra.ui.automation.LaneUi
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.automation.AutomationTestTags
import audio.tembra.ui.automation.PointSelection
import audio.tembra.core.project.Beats
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.ui.effects.RackFixtures
import audio.tembra.ui.metronome.MetronomeCallbacks
import audio.tembra.ui.metronome.MetronomeLayout
import audio.tembra.ui.metronome.MetronomeScreenContent
import audio.tembra.ui.metronome.MetronomeUiState
import audio.tembra.ui.metronome.ScriptedBeatTelemetry
import audio.tembra.ui.mixer.MixerWindowContent
import audio.tembra.ui.mixer.MixerWindowUiState
import audio.tembra.ui.mixer.ScriptedMixTelemetry
import audio.tembra.ui.mixer.StripUi
import audio.tembra.ui.projects.ProjectsCallbacks
import audio.tembra.ui.projects.ProjectsLayout
import audio.tembra.ui.projects.ProjectsScreenContent
import audio.tembra.ui.projects.ProjectsUiState
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.ScriptedTransportTelemetry
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.timeline.TimelineLayout
import audio.tembra.ui.timeline.TimelineScreenContent
import audio.tembra.ui.timeline.TimelineUiState
import audio.tembra.ui.timeline.TrackUi
import audio.tembra.ui.tracksettings.TrackSettingsCallbacks
import audio.tembra.ui.tracksettings.TrackSettingsScreenContent
import audio.tembra.ui.tracksettings.TrackSettingsUiState
import audio.tembra.ui.transport.TransportCallbacks
import audio.tembra.ui.tuner.ScriptedTelemetry
import audio.tembra.ui.tuner.TunerCallbacks
import audio.tembra.ui.tuner.TunerLayout
import audio.tembra.ui.tuner.TunerScreenContent
import audio.tembra.ui.tuner.TunerUiState
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/**
 * Tooltips on every control that does not spell out its name (feature 011, spec FR-011; contracts/pointer-input.md
 * "Coverage"): a semantics walk finds each control with a click or a value action and a description that no visible
 * text inside it names: icon-only controls, and controls that show only a letter ("M", "S") or a value ("0.0dB") on the
 * Timeline, Tuner, Metronome and Projects destinations, the mixer window and a track's settings (disabled ones
 * included); it hovers each with the mouse and expects its name to appear as one more text on screen, the tooltip. The
 * failure lists every control that has none; a destination may have none at all (the tuner's controls all show text).
 * (The navigation items' tooltips are `TembraNavigationRailTest`'s.)
 *
 * Android only: on the iOS simulator lane the test's synthetic mouse hover reaches a disabled button's `hoverable` but
 * not an enabled `clickable` (2026-11-03), so the iPad's hover tooltips are checked by hand (quickstart §5); the tooltip
 * itself is `TembraTooltipTest`'s on both lanes, driven by interactions.
 */
@OptIn(ExperimentalTestApi::class)
class TooltipCoverageTest {

    /**
     * A control with a name that no visible text inside it spells out (the unmerged tree keeps the text nodes apart): no
     * text at all, or only a letter or a value. A text names the control when it holds the whole name, or when the name
     * holds it as whole words (a track header's "Drums" in "Drums, track 1").
     */
    private val unnamedOnScreen = SemanticsMatcher("a control that does not show its name") { node ->
        val description = node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        (SemanticsActions.OnClick in node.config || SemanticsActions.SetProgress in node.config) &&
            !description.isNullOrEmpty() &&
            node.visibleTexts().none { it.names(description) }
    }

    /**
     * Controls that show their name as text on screen but replace their semantics with a fuller description, so the
     * walk sees no text node in them: the snap and tempo pills, the sort menu, the tap-tempo button and the metronome's
     * beat cells (each draws its level, "ACCENT", and its state names it).
     */
    private val textShownOnScreen = listOf("Snap ", "Tempo ", "Sort by ", "Tap tempo", "Beat ")

    private fun SemanticsNode.visibleTexts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }.filter { it.isNotBlank() } + children.flatMap { it.visibleTexts() }

    private fun String.names(description: String): Boolean =
        contains(description, ignoreCase = true) ||
            Regex("(^|\\W)${Regex.escape(trim())}(\\W|$)", RegexOption.IGNORE_CASE).containsMatchIn(description)

    private fun ComposeUiTest.assertEveryUnnamedControlHasATooltip(screen: String, content: @Composable () -> Unit) {
        // Inside a default desktop window (1382 × 864 dp less its caption on Tembra_Desktop_API37), so the transport bar at
        // the foot can be hovered; clear of the window's top so a tooltip has room above a toolbar.
        var window = IntSize.Zero
        var density = 1f
        setContent {
            window = LocalWindowInfo.current.containerSize
            density = LocalDensity.current.density
            TembraTheme { Box(Modifier.requiredSize(DESKTOP_WIDTH_DP.dp, DESKTOP_HEIGHT_DP.dp).padding(top = 60.dp)) { content() } }
        }
        waitForIdle()
        // A phone's window cannot hold the desktop-sized surface: its controls fall outside and cannot be hovered.
        val widthDp = window.width / density
        val heightDp = window.height / density
        assumeTrue(
            "needs a window of $DESKTOP_WIDTH_DP × $DESKTOP_HEIGHT_DP dp (a desktop window or a landscape tablet), not $widthDp × $heightDp",
            widthDp >= DESKTOP_WIDTH_DP && heightDp >= DESKTOP_HEIGHT_DP,
        )
        val controls = onAllNodes(unnamedOnScreen, useUnmergedTree = true).fetchSemanticsNodes().map { it.config[SemanticsProperties.ContentDescription].first() }
        val missing = mutableListOf<String>()
        controls.forEachIndexed { index, description ->
            if (textShownOnScreen.any { description.startsWith(it) }) return@forEachIndexed
            // The same words may stand on screen already (the settings' "Gain" label beside its readout): the tooltip is one more.
            val before = onAllNodes(hasText(description)).fetchSemanticsNodes().size
            val node = onAllNodes(unnamedOnScreen, useUnmergedTree = true)[index]
            node.performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(1_500)
            if (onAllNodes(hasText(description)).fetchSemanticsNodes().size <= before) missing += description
            node.performMouseInput { moveTo(Offset(-50f, -50f)) }
            mainClock.advanceTimeBy(1_500)
        }
        assertTrue(missing.isEmpty(), "$screen: controls without a tooltip: $missing")
    }

    @Test
    fun timeline() = runComposeUiTest {
        assertEveryUnnamedControlHasATooltip("Timeline") {
            TimelineScreenContent(
                state = TimelineUiState(
                    loaded = true, timeSignature = TimeSignature.FourFour,
                    tracks = persistentListOf(TrackUi(TrackId("t1"), "Drums", null, 0, GainDb.Unity, false, false, true, persistentListOf())),
                ),
                callbacks = TimelineCallbacks.None,
                telemetry = ScriptedTransportTelemetry.stopped(0.0),
                layout = TimelineLayout.Expanded,
                snackbarHostState = remember { SnackbarHostState() },
            )
        }
    }

    /**
     * The Timeline with a track's automation lane open (feature 015, spec FR-042): the lane's switch and its Close show
     * no name, so each names itself on hover; the setting's button shows the setting's name as text.
     */
    @Test
    fun timelineWithAnOpenLane() = runComposeUiTest {
        val track = TrackId("t1")
        val volume = AutomationTarget.TrackVolume(track)
        val curve = AutomationCurve(on = true, points = persistentListOf(AutomationPoint(Beats.Zero, -6f), AutomationPoint(Beats(8.0), 0f)))
        val lane = LaneUi(
            owner = RackTarget.Track(track), target = volume, title = AutomationCopy.volume, ownerName = "Drums",
            curve = curve, scale = VolumeScale, plain = 0f, on = true, value = -6f,
        )
        assertEveryUnnamedControlHasATooltip("Timeline with an open lane") {
            TimelineScreenContent(
                state = TimelineUiState(
                    loaded = true, timeSignature = TimeSignature.FourFour,
                    tracks = persistentListOf(TrackUi(track, "Drums", null, 0, GainDb.Unity, false, false, true, persistentListOf(), automationCount = 1, lane = lane)),
                ),
                callbacks = TimelineCallbacks.None,
                telemetry = ScriptedTransportTelemetry.stopped(0.0),
                layout = TimelineLayout.Expanded,
                snackbarHostState = remember { SnackbarHostState() },
            )
        }
    }

    /**
     * The Timeline with a point of the open lane selected (feature 015, spec FR-011, FR-024): the point bar stands in
     * the lane's strip, and none of its buttons shows a name, so "Lower", "Raise", "Earlier", "Later" and "Delete
     * point" each name themselves on hover. In the layout whose lanes have a strip: beside pinned headers the lane's
     * header is the column, which has no bar.
     */
    @Test
    fun timelineWithASelectedPoint() = runComposeUiTest {
        val track = TrackId("t1")
        val volume = AutomationTarget.TrackVolume(track)
        val curve = AutomationCurve(on = true, points = persistentListOf(AutomationPoint(Beats.Zero, -6f), AutomationPoint(Beats(8.0), 0f)))
        val lane = LaneUi(
            owner = RackTarget.Track(track), target = volume, title = AutomationCopy.volume, ownerName = "Drums",
            curve = curve, scale = VolumeScale, plain = 0f, on = true, selection = PointSelection(volume, first = 0), value = -6f,
        )
        assertEveryUnnamedControlHasATooltip("Timeline with a selected point") {
            TimelineScreenContent(
                state = TimelineUiState(
                    loaded = true, timeSignature = TimeSignature.FourFour,
                    tracks = persistentListOf(TrackUi(track, "Drums", null, 0, GainDb.Unity, false, false, true, persistentListOf(), automationCount = 1, lane = lane)),
                ),
                callbacks = TimelineCallbacks.None,
                telemetry = ScriptedTransportTelemetry.stopped(0.0),
                layout = TimelineLayout.Medium,
                snackbarHostState = remember { SnackbarHostState() },
            )
        }
        // The walk's own ground: the bar was among what it met.
        val bar = listOf(AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_RAISE, AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE)
        for (tag in bar) onNodeWithTag(tag).assertExists()
    }

    @Test
    fun mixerWindow() = runComposeUiTest {
        assertEveryUnnamedControlHasATooltip("Mixer") {
            MixerWindowContent(
                state = MixerWindowUiState(
                    open = true,
                    strips = persistentListOf(
                        StripUi(
                            id = TrackId("t1"), index = 0, number = 1, name = "Drums", colorIndex = 0,
                            gainDb = GainDb.Unity, pan = Pan.Centre, muted = false, soloed = false, audible = true,
                        ),
                    ),
                ),
                callbacks = TimelineCallbacks.None,
                telemetry = ScriptedMixTelemetry.silent(1),
                inputTelemetry = InputTelemetry { _, _ -> },
            )
        }
    }

    @Test
    fun trackSettings() = runComposeUiTest {
        assertEveryUnnamedControlHasATooltip("Track settings") {
            TrackSettingsScreenContent(
                state = TrackSettingsUiState(trackId = TrackId("t1"), name = "Drums", rack = RackFixtures.rackOf(EffectType.Compressor)),
                callbacks = TrackSettingsCallbacks.None,
                transportCallbacks = TransportCallbacks.None,
                telemetry = ScriptedTransportTelemetry.stopped(0.0),
                onBack = {},
            )
        }
    }

    @Test
    fun tuner() = runComposeUiTest {
        assertEveryUnnamedControlHasATooltip("Tuner") {
            TunerScreenContent(state = TunerUiState(loaded = true), callbacks = TunerCallbacks.None, telemetry = ScriptedTelemetry(), layout = TunerLayout.Wide)
        }
    }

    @Test
    fun metronome() = runComposeUiTest {
        assertEveryUnnamedControlHasATooltip("Metronome") {
            MetronomeScreenContent(
                state = MetronomeUiState(loaded = true), callbacks = MetronomeCallbacks.None, telemetry = ScriptedBeatTelemetry(),
                layout = MetronomeLayout.Wide, snackbarHostState = remember { SnackbarHostState() },
            )
        }
    }

    @Test
    fun projects() = runComposeUiTest {
        assertEveryUnnamedControlHasATooltip("Projects") {
            ProjectsScreenContent(
                state = ProjectsUiState(loaded = true), callbacks = ProjectsCallbacks.None,
                layout = ProjectsLayout.ThreeColumns, snackbarHostState = remember { SnackbarHostState() },
            )
        }
    }
}

private const val DESKTOP_WIDTH_DP = 1200
private const val DESKTOP_HEIGHT_DP = 780
