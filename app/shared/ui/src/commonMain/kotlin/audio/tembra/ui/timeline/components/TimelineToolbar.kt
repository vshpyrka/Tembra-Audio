package audio.tembra.ui.timeline.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import audio.tembra.core.recording.MonitorState
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.designsystem.MenuItemSpec
import audio.tembra.ui.designsystem.TembraMenu
import audio.tembra.ui.mixer.MixerCopy
import audio.tembra.ui.mixer.MixerTestTags
import audio.tembra.ui.pads.LocalDrumSequencerShown
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.FullScreenItem
import audio.tembra.ui.timeline.TimelineCopy
import audio.tembra.ui.timeline.TimelineLayout
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.timeline.TimelineUiState
import audio.tembra.ui.transport.TransportButton

/**
 * The 48 dp toolbar above the ruler (contracts/timeline-screen.md "Layouts"; spec FR-036, FR-055, D1). Every width
 * shows "+ Track" (since feature 014 a menu of "Audio track" and "Drum track", [AddTrackMenu]), the scissors, undo, redo, the tempo pill ([onTempo] opens the tempo dialog) and the overflow
 * button (tagged `timeline.toolbar.overflow.button`). Compact and landscape windows keep "Add audio…", "Add audio as
 * new track", "Snap: <value>" ([onSnapSheet] opens the snap sheet) and "Overview strip" behind the overflow; there the targets sit edge to edge and the tempo pill takes the room the buttons leave, right-aligned,
 * so it stays whole and the overflow button keeps its 44 dp at twice the font size on a 360 dp phone (FR-055). Medium
 * and expanded windows show the full row: "Add audio…" and "Add audio as new track" after "+ Track" and, at the right
 * end, the tempo pill, with "Snap: <value>" (the same row as on compact), "Overview strip" and "Full screen" in the
 * overflow, in that order (the device preference lives nowhere else). The metronome has one entry point at every width:
 * the transport bar's button, which opens the metronome settings sheet (spec FR-036). Since feature 010 the input monitoring toggle follows the scissors in the
 * full row and is a checked "Monitor input" row in the compact overflow (spec FR-016). The compact overflow's checked "Mixer" row appears only when the compact tail left the Mixer button out of the row
 * for lack of room, so the mixer stays reachable (spec FR-017). "Overview strip" is checked while the strip shows and a tap flips it
 * through [onOverviewStripShown] (FR-015; T151). "Follow tempo" follows "Snap" at every width while a clip is selected,
 * and "Edit pattern" and "Duplicate" in its place while a pattern clip is (feature 014, spec FR-019). The scissors are enabled only while a split is possible (spec
 * FR-032), undo and redo while the history allows (FR-035).
 *
 * Since feature 015 (spec FR-006, FR-009) both overflows hold "Master automation" before "Overview strip", at every
 * width and in a project without tracks: it reads "Master automation · N" while N of the master's settings have a
 * curve and "Hide master automation" while the Master row is open, and a tap opens or closes that row through
 * [onMasterAutomation].
 */
@Composable
internal fun TimelineToolbar(
    state: TimelineUiState,
    layout: TimelineLayout,
    onAddTrack: () -> Unit,
    onAddAudio: () -> Unit,
    onAddAudioAsNewTrack: () -> Unit,
    onSplit: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onTempo: () -> Unit,
    onSnapSheet: () -> Unit,
    onOverviewStripShown: (shown: Boolean) -> Unit,
    onFullScreen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** Input monitoring (feature 010, spec FR-016): the toggle after the scissors from 600 dp, a checked overflow row below. */
    onMonitorToggle: () -> Unit = {},
    /** The mixer (feature 012, spec FR-017): a toggle after redo at every width, mirrored by a checked row in the compact overflow. */
    onMixerToggle: () -> Unit = {},
    /** The mixer sheet hands the keyboard focus back to the Mixer button when it closes (feature 012, T092). */
    mixerFocusRequester: FocusRequester? = null,
    /** The selected clip's "Follow tempo" switch (feature 009, FR-027a): a clip's own menu needs a right-click, so touch reaches it here. */
    onToggleFollowsTempo: () -> Unit = {},
    /** "+ Track"'s second choice (feature 014, spec FR-008); [onAddTrack] is its first, "Audio track". */
    onAddDrumTrack: () -> Unit = {},
    /** The selected pattern clip's "Edit pattern" (feature 014, spec FR-019): in the overflow for the reason "Follow tempo" is. */
    onEditPattern: () -> Unit = {},
    /** The selected pattern clip's "Duplicate" (feature 014, spec FR-019, FR-023), after "Edit pattern". */
    onDuplicatePattern: () -> Unit = {},
    /** "Master automation" and "Hide master automation" (feature 015, spec FR-009): opens the Master row, or closes it when it is open. */
    onMasterAutomation: () -> Unit = {},
) {
    val spacing = TembraTheme.spacing
    val full = layout == TimelineLayout.Expanded || layout == TimelineLayout.Medium
    var overflowOpen by remember { mutableStateOf(false) }
    var addTrackOpen by remember { mutableStateOf(false) }
    // With the drum sequencer hidden (release builds, 2026-12-25) "+ Track" adds an audio track at once, as before
    // feature 014, and no overflow entry opens a pattern.
    val drumSequencer = LocalDrumSequencerShown.current
    // Written by the compact tail's layout, read when the overflow menu composes on open (after a click, so the layout has settled); not snapshot state.
    val mixerPlacement = remember { MixerPlacement() }
    val snap = MenuItemSpec(SNAP, TimelineCopy.snapEntry(state.grid.label), TembraIcon.GridOn, enabled = state.loaded)
    val overviewStrip = MenuItemSpec(OVERVIEW_STRIP, TimelineCopy.overviewStrip, TembraIcon.SwapHoriz, selected = state.overviewStripShown)
    // The master's lane (feature 015, spec FR-009): worded by what the entry will do and by the master's curves, as a track's menu words "Automation".
    val masterAutomation = MenuItemSpec(
        MASTER_AUTOMATION,
        AutomationCopy.overflowEntry(open = state.masterLane != null, curves = state.masterAutomationCount),
        TembraIcon.Automation,
        enabled = state.loaded,
    )
    val followTempo = state.selectedClip?.let { clip ->
        MenuItemSpec(FOLLOW_TEMPO, TimelineCopy.followTempo, TembraIcon.Metronome, enabled = !state.takeRunning, selected = clip.followsTempo)
    }
    // A pattern clip has no "Follow tempo": while one is selected its place is "Edit pattern"'s, then "Duplicate"'s, so
    // touch reaches what the clip's own menu offers a secondary click (feature 014, spec FR-019).
    val editPattern = if (state.selectedPatternClip != null && drumSequencer) {
        MenuItemSpec(EDIT_PATTERN, TimelineCopy.editPattern, TembraIcon.GridView, enabled = state.canOpenPads)
    } else {
        null
    }
    val duplicatePattern = if (state.selectedPatternClip != null) {
        MenuItemSpec(DUPLICATE_PATTERN, TimelineCopy.duplicate, TembraIcon.ContentCopy, enabled = !state.takeRunning)
    } else {
        null
    }
    // Feature 011 (spec FR-010a): last in the menu, only where the platform offers app-requested full screen.
    val fullScreen = when (state.fullScreenItem) {
        FullScreenItem.Hidden -> null
        FullScreenItem.Enter -> MenuItemSpec(FULL_SCREEN, TimelineCopy.fullScreen, TembraIcon.Fullscreen)
        FullScreenItem.Exit -> MenuItemSpec(FULL_SCREEN, TimelineCopy.exitFullScreen, TembraIcon.FullscreenExit)
    }
    // Built where the menu composes (on open), so it reads the placement the layout has written by then.
    fun overflowItems(): List<MenuItemSpec> = if (full) {
        listOfNotNull(snap, followTempo, editPattern, duplicatePattern, masterAutomation, overviewStrip, fullScreen)
    } else {
        listOfNotNull(
            MenuItemSpec(ADD_AUDIO, TimelineCopy.addAudio, TembraIcon.AudioFile, enabled = state.canImport),
            MenuItemSpec(ADD_AUDIO_NEW, TimelineCopy.addAudioAsNewTrack, TembraIcon.PlaylistAdd, enabled = state.canImport),
            snap,
            followTempo,
            editPattern,
            duplicatePattern,
            MenuItemSpec(MONITOR, TimelineCopy.monitorInput, TembraIcon.Headphones, enabled = state.loaded, selected = state.monitor != MonitorState.Off),
            if (mixerPlacement.inRow) null else MenuItemSpec(MIXER, MixerCopy.mixer, TembraIcon.InstantMix, enabled = state.loaded, selected = state.mixer.open),
            masterAutomation,
            overviewStrip,
            fullScreen,
        )
    }
    Row(
        modifier = modifier.fillMaxWidth().height(spacing.toolbarHeight).padding(horizontal = spacing.xs).testTag(TimelineTestTags.TOOLBAR),
        // The compact row sets its 44 dp targets edge to edge (their glyphs stay 20 dp apart): the room is the tempo
        // pill's, which needs 125 dp at twice the font size on a 360 dp phone.
        horizontalArrangement = Arrangement.spacedBy(if (full) spacing.xs else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AddTrackMenu(
            expanded = addTrackOpen,
            onDismiss = { addTrackOpen = false },
            onAudioTrack = onAddTrack,
            onDrumTrack = onAddDrumTrack,
            canAddDrumTrack = state.canOpenPads,
        ) {
            TransportButton(icon = TembraIcon.Add, description = TimelineCopy.addTrack, onClick = { if (drumSequencer) addTrackOpen = true else onAddTrack() }, enabled = state.canAddTrack, testTag = TimelineTestTags.ADD_TRACK)
        }
        if (full) {
            TransportButton(icon = TembraIcon.AudioFile, description = TimelineCopy.addAudio, onClick = onAddAudio, enabled = state.canImport, testTag = TimelineTestTags.ADD_AUDIO)
            TransportButton(icon = TembraIcon.PlaylistAdd, description = TimelineCopy.addAudioAsNewTrack, onClick = onAddAudioAsNewTrack, enabled = state.canImport, testTag = TimelineTestTags.ADD_AUDIO_NEW_TRACK)
        }
        TransportButton(icon = TembraIcon.ContentCut, description = TimelineCopy.split, onClick = onSplit, enabled = state.canSplit, testTag = TimelineTestTags.SPLIT)
        if (full) MonitorToggle(state = state.monitor, onToggle = onMonitorToggle, enabled = state.loaded)
        TransportButton(icon = TembraIcon.Undo, description = TimelineCopy.undo, onClick = onUndo, enabled = state.canUndo, testTag = TimelineTestTags.UNDO)
        TransportButton(icon = TembraIcon.Redo, description = TimelineCopy.redo, onClick = onRedo, enabled = state.canRedo, testTag = TimelineTestTags.REDO)
        // The mixer's toggle (feature 012, spec FR-017): after redo at every width; the compact tail lets it yield to the pill.
        val mixerButton: @Composable () -> Unit = {
            TransportButton(
                icon = TembraIcon.InstantMix,
                description = MixerCopy.mixer,
                onClick = onMixerToggle,
                modifier = if (mixerFocusRequester != null) Modifier.focusRequester(mixerFocusRequester) else Modifier,
                enabled = state.loaded,
                selected = state.mixer.open,
                testTag = MixerTestTags.TOOLBAR_BUTTON,
            )
        }
        val overflowMenu: @Composable () -> Unit = {
            TembraMenu(
                expanded = overflowOpen,
                onDismiss = { overflowOpen = false },
                items = overflowItems(),
                onSelect = { id ->
                    when (id) {
                        ADD_AUDIO -> onAddAudio()
                        ADD_AUDIO_NEW -> onAddAudioAsNewTrack()
                        SNAP -> onSnapSheet()
                        FOLLOW_TEMPO -> onToggleFollowsTempo()
                        EDIT_PATTERN -> onEditPattern()
                        DUPLICATE_PATTERN -> onDuplicatePattern()
                        MONITOR -> onMonitorToggle()
                        MIXER -> onMixerToggle()
                        MASTER_AUTOMATION -> onMasterAutomation()
                        OVERVIEW_STRIP -> onOverviewStripShown(!state.overviewStripShown)
                        FULL_SCREEN -> onFullScreen(state.fullScreenItem == FullScreenItem.Enter)
                    }
                },
                testTag = TimelineTestTags.OVERFLOW,
            ) {
                TransportButton(icon = TembraIcon.MoreVert, description = MORE, onClick = { overflowOpen = true }, testTag = TimelineTestTags.OVERFLOW_BUTTON)
            }
        }
        if (full) {
            mixerButton()
            Spacer(Modifier.weight(1f))
            TempoPill(tempo = state.tempo, onClick = onTempo, enabled = state.canEditTempo)
            overflowMenu()
        } else {
            CompactTail(
                mixer = mixerButton,
                pill = { TempoPill(tempo = state.tempo, onClick = onTempo, enabled = state.canEditTempo) },
                overflow = overflowMenu,
                placement = mixerPlacement,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * The compact row's tail: the Mixer button, the tempo pill and the overflow button (feature 012, spec FR-017, FR-026).
 * The pill takes its own width (125 dp at twice the font size on a 360 dp phone, feature 011's rule) and the Mixer
 * button yields to it: when the three do not fit the room, the button stays out of the row and the overflow's Mixer row
 * serves ([placement] records the outcome for it). Decided in the layout phase from the pill's intrinsic width, so no width or font-size threshold is hard-coded.
 */
@Composable
private fun CompactTail(
    mixer: @Composable () -> Unit,
    pill: @Composable () -> Unit,
    overflow: @Composable () -> Unit,
    placement: MixerPlacement,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(mixer, pill, overflow), modifier = modifier) { (mixerMeasurables, pillMeasurables, overflowMeasurables), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val overflowPlaceable = overflowMeasurables.first().measure(loose)
        val pillWidth = pillMeasurables.first().maxIntrinsicWidth(constraints.maxHeight)
        val mixerWidth = mixerMeasurables.first().maxIntrinsicWidth(constraints.maxHeight)
        val room = constraints.maxWidth - overflowPlaceable.width
        val mixerPlaceable = if (room - pillWidth >= mixerWidth) mixerMeasurables.first().measure(loose) else null
        placement.inRow = mixerPlaceable != null
        val pillPlaceable = pillMeasurables.first().measure(loose.copy(maxWidth = (room - (mixerPlaceable?.width ?: 0)).coerceAtLeast(0)))
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else maxOf(overflowPlaceable.height, pillPlaceable.height, mixerPlaceable?.height ?: 0)
        layout(constraints.maxWidth, height) {
            mixerPlaceable?.placeRelative(0, (height - mixerPlaceable.height) / 2)
            pillPlaceable.placeRelative(constraints.maxWidth - overflowPlaceable.width - pillPlaceable.width, (height - pillPlaceable.height) / 2)
            overflowPlaceable.placeRelative(constraints.maxWidth - overflowPlaceable.width, (height - overflowPlaceable.height) / 2)
        }
    }
}

/** Whether the compact tail kept the Mixer button in the row; a plain holder, so the layout's write recomposes nothing. */
private class MixerPlacement { var inRow: Boolean = true }

private const val MORE = "More"
private const val ADD_AUDIO = "addAudio"
private const val ADD_AUDIO_NEW = "addAudioNewTrack"
private const val SNAP = "snap"
/** The row id: tagged [TimelineTestTags.OVERFLOW_FOLLOW_TEMPO]. */
private const val FOLLOW_TEMPO = "followTempo"
/** The row id: tagged [TimelineTestTags.OVERFLOW_EDIT_PATTERN]. */
private const val EDIT_PATTERN = "editPattern"
/** The row id: tagged [TimelineTestTags.OVERFLOW_DUPLICATE]. */
private const val DUPLICATE_PATTERN = "duplicate"
/** The row id: tagged [TimelineTestTags.OVERFLOW_MONITOR]. */
private const val MONITOR = "monitor"
/** The row id: tagged [MixerTestTags.OVERFLOW_BUTTON] (feature 012). */
private const val MIXER = "mixer"
/** The row id: tagged `AutomationTestTags.OVERFLOW_MASTER` (feature 015), the journeys' `timeline.toolbar.overflow.masterAutomation`. */
private const val MASTER_AUTOMATION = "masterAutomation"
/** The row id: tagged [TimelineTestTags.OVERFLOW_OVERVIEW_STRIP]. */
private const val OVERVIEW_STRIP = "overviewStrip"
/** The row id: tagged [TimelineTestTags.OVERFLOW_FULL_SCREEN]. */
private const val FULL_SCREEN = "fullScreen"
