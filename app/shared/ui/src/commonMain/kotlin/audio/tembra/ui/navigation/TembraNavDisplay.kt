package audio.tembra.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.get
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import audio.tembra.core.project.TrackId
import audio.tembra.ui.effects.MasterEffectsKey
import audio.tembra.ui.effects.MasterEffectsScreen
import audio.tembra.ui.tracksettings.SettingsSection
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.tracksettings.TrackSettingsKey

/**
 * All Navigation 3 wiring in one place (research R2): the derived back stack, the entry decorators (saveable state and
 * an entry-scoped ViewModel store for later destinations), the scene strategies (the supporting pane when the layout
 * allows it, then the single-pane fallback) and the fade of spec FR-008, which replaces the platform defaults so both
 * platforms behave the same and snaps under reduce motion. A scene change that keeps the same top entry (a layout
 * switch) is instant: the frame changes form in one step and the content is not re-animated (spec edge cases).
 * Feature 009 adds the second key, [TrackSettingsKey], the track settings entry above the Timeline; feature 013 the
 * third, [MasterEffectsKey], the master effects screen in that same place (research R1).
 *
 * The track settings follow the window across 840 dp from both forms (spec FR-042; feature 013, FR-006): the settings
 * entry asks through [onTrackSettingsInline] to move to the Timeline's inline form when the window grows under it
 * ([TrackSettingsEntry]); the Timeline is then handed [inlineTrackSettings], the track to expand, and answers
 * [onInlineTrackSettingsTaken]. The master's screen stays a screen at every width.
 */
@Composable
internal fun TembraNavDisplay(
    backStack: List<NavKey>,
    layoutMode: LayoutMode,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTrackSettings: (TrackId, SettingsSection) -> Unit = { _, _ -> },
    inlineTrackSettings: TrackId? = null,
    onTrackSettingsInline: () -> Unit = {},
    onInlineTrackSettingsTaken: () -> Unit = {},
    onOpenMasterEffects: () -> Unit = {},
    onSelectDestination: (Destination) -> Unit = {},
    onShowShortcuts: () -> Unit = {},
) {
    val motion = TembraTheme.motion
    val instant = ContentTransform(EnterTransition.None, ExitTransition.None)
    val fade = if (motion.reduceMotion) {
        instant
    } else {
        fadeIn(tween(motion.effectiveDuration, easing = motion.standardEasing)) togetherWith
            fadeOut(tween(motion.effectiveDuration, easing = motion.standardEasing))
    }
    // A screen that prepares itself over a few frames fades itself in once it is ready (FadesItselfInKey), with no
    // offscreen layer; the navigation fades out only the screen it leaves.
    val fadeOutOnly = if (motion.reduceMotion) {
        instant
    } else {
        EnterTransition.None togetherWith fadeOut(tween(motion.effectiveDuration, easing = motion.standardEasing))
    }
    val transition: AnimatedContentTransitionScope<Scene<NavKey>>.() -> ContentTransform = {
        val target = targetState.entries.lastOrNull()
        when {
            initialState.entries.lastOrNull()?.contentKey == target?.contentKey -> instant
            target?.metadata?.get(FadesItselfInKey) == true -> fadeOutOnly
            else -> fade
        }
    }
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = onBack,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        sceneStrategies = listOf(
            SupportingPaneSceneStrategy(enabled = layoutMode == LayoutMode.RailWithPanel),
            SinglePaneSceneStrategy(),
        ),
        transitionSpec = transition,
        popTransitionSpec = transition,
        predictivePopTransitionSpec = { transition() },
        entryProvider = entryProvider {
            entry<DestinationKey>(
                metadata = { key ->
                    val pane = if (key.destination.hasSupportingPane) supportingPane(SupportingPane.Library) else emptyMap()
                    pane + if (key.destination in PreparesItself) fadesItselfIn() else emptyMap()
                },
            ) { key ->
                DestinationContent(key.destination, onOpenTrackSettings, inlineTrackSettings, onInlineTrackSettingsTaken, onOpenMasterEffects, onSelectDestination, onShowShortcuts)
            }
            entry<TrackSettingsKey> { key ->
                TrackSettingsEntry(key = key, onBack = onBack, onInline = onTrackSettingsInline, onOpenPads = { onSelectDestination(Destination.Pads) })
            }
            entry<MasterEffectsKey> {
                MasterEffectsScreen(onBack = onBack)
            }
        },
    )
}

/** The destinations whose screens prepare themselves before they show (PreparedLayout) and fade themselves in. */
private val PreparesItself = setOf(Destination.Tuner, Destination.Metronome)
