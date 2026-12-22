package audio.tembra.ui.pads

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.shortcuts.NestedTimelineAvailability
import audio.tembra.ui.shortcuts.NestedTimelineShortcuts
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.theme.WindowWidth
import audio.tembra.ui.transport.TransportBar
import audio.tembra.ui.transport.TransportCallbacks
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * Pads as plain content (feature 014, contracts/pads-ui.md §2; spec FR-003, FR-006, FR-029): what [state] says and
 * nothing else, so a test or a preview renders it from a state and two holders of callbacks. Without a pattern it
 * shows one of three sentences with its one action; with one, the sequencer ([PadsSequencer]) in the room above the
 * transport bar. Timeline's transport bar lies at the bottom in every case, without Record (the state's transport says
 * so), and the screen's messages show in [snackbarHostState] above it.
 *
 * [windowWidth] and [shortWindow] are the window's own, read by the wiring from the window's size class: the controls
 * follow the first, the form the second.
 *
 * The root takes the keyboard focus when the screen comes and answers the keys that reach it ([padsKeyHandling]):
 * L, M and O on the selected sound, Space, Home, undo and redo as on the Timeline (spec FR-066).
 */
@Composable
internal fun PadsScreenContent(
    state: PadsUiState,
    callbacks: PadsCallbacks,
    transportCallbacks: TransportCallbacks,
    telemetry: TransportTelemetry,
    windowWidth: WindowWidth,
    shortWindow: Boolean,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val spacing = TembraTheme.spacing
    // L, M and O, and Space, Home, undo and redo as on the Timeline, over the state and the intents now (FR-066).
    val shown by rememberUpdatedState(state)
    val intents by rememberUpdatedState(callbacks)
    val transport by rememberUpdatedState(transportCallbacks)
    val keys = remember { PadsRootKeys({ shown }, { intents }) }
    val timelineKeys = remember {
        NestedTimelineShortcuts(
            state = {
                val now = shown as? PadsUiState.Sequencer
                NestedTimelineAvailability(canUndo = now?.canUndo == true, canRedo = now?.canRedo == true, seekEnabled = shown.transport.seekEnabled)
            },
            onPlayPause = { transport.onPlayPause() },
            onSkipToStart = { transport.onSkipToStart() },
            onUndo = { intents.onUndo() },
            onRedo = { intents.onRedo() },
        )
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TembraTheme.daw.canvasLevel0)
            .testTag(PadsTestTags.ROOT)
            .padsKeyHandling(keys, timelineKeys),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (state) {
                    is PadsUiState.NoProject ->
                        PadsEmptyState(PadsCopy.noProject, PadsCopy.openProjects, PadsTestTags.OPEN_PROJECTS, callbacks.onOpenProjects, Modifier.fillMaxSize())
                    is PadsUiState.NoDrumTrack ->
                        PadsEmptyState(PadsCopy.noDrumTrack, PadsCopy.addDrumTrack, PadsTestTags.ADD_DRUM_TRACK, callbacks.onAddDrumTrack, Modifier.fillMaxSize(), enabled = state.editable)
                    is PadsUiState.NoPattern ->
                        PadsEmptyState(PadsCopy.noPattern(state.trackName), PadsCopy.addPattern, PadsTestTags.ADD_PATTERN, callbacks.onAddPattern, Modifier.fillMaxSize(), enabled = state.editable)
                    is PadsUiState.Sequencer ->
                        PadsSequencer(state, callbacks, telemetry, windowWidth, shortWindow, controls = rememberPatternControls(state, callbacks))
                }
            }
            TransportBar(state = state.transport, callbacks = transportCallbacks, telemetry = telemetry)
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = spacing.transportHeightCompact).testTag(PadsTestTags.SNACKBAR),
        )
    }
}

/**
 * The sequencer of the pattern on show (feature 014, contracts/pads-ui.md §4, §5; spec FR-029 to FR-036): the toolbar,
 * the controls row and, in the room they leave, the pattern in one of the two forms.
 *
 * [controls] are the pattern's controls in FR-029's order. [windowWidth] says how many of them stand in the row
 * ([controlsInRow]); the toolbar's overflow holds the others. The form follows the size of the sequencer's own area,
 * the room under the controls, and [shortWindow] ([PadsLayout.from]), not the window's class: a sequencer beside a
 * rail or in a narrow pane takes the form its own room allows.
 *
 * A change of form fades the new one in over the old one, at once under reduce motion (FR-068). Both show the same
 * [state], so the pattern, the selected sound, the bar on show, the mode and a running playback go through the change
 * untouched; a change of the sizes within one form moves that form's parts and animates nothing.
 *
 * Under the form, above the transport bar, the bar chips of a pattern longer than one bar ([BarChips]); another bar on
 * show turns the step field's page ([BarPage]). While Follow is on and the project plays, [FollowBar] asks for the
 * sounding bar once a bar, never while a pointer is down on the steps. The step field of either form answers the
 * keyboard through one [StepFieldKeys].
 */
@Composable
internal fun PadsSequencer(
    state: PadsUiState.Sequencer,
    callbacks: PadsCallbacks,
    telemetry: TransportTelemetry,
    windowWidth: WindowWidth,
    shortWindow: Boolean,
    modifier: Modifier = Modifier,
    controls: ImmutableList<PadsControlSlot> = persistentListOf(),
) {
    val motion = TembraTheme.motion
    val tints = TembraTheme.daw.trackTints
    val tint = tints[state.trackTint % tints.size]
    // The pointers down on the step fields, which Follow waits for: one holder for every field the forms and the
    // bars' pages make, so a field that leaves while another comes takes only its own.
    val presses = remember { StepFieldPresses() }
    // The step field's keys over the state and the intents now: one target for every field, so a key reaches the
    // same intents whichever bar or form has the focus (FR-066).
    val shown by rememberUpdatedState(state)
    val intents by rememberUpdatedState(callbacks)
    val fieldKeys = remember { StepFieldKeys({ shown }, { intents }) }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val inRow = controlsInRow(controls, windowWidth, maxWidth - PadsLayout.Margin * 2, LocalDensity.current.fontScale)
        val row = remember(controls, inRow) { controls.subList(0, inRow) }
        val overflow = remember(controls, inRow) { controls.subList(inRow, controls.size) }
        Column(modifier = Modifier.fillMaxSize()) {
            PatternToolbar(
                pattern = PadsCopy.patternLabel(state.patternName, state.trackName),
                tempo = state.tempo,
                canUndo = state.canUndo,
                canRedo = state.canRedo,
                editable = state.editable,
                windowWidth = windowWidth,
                callbacks = callbacks,
                overflow = overflow,
                patterns = state.patterns,
            )
            PatternControls(row)
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth().traceFormChange(state.grid, shortWindow)) {
                AnimatedContent(
                    targetState = PadsLayout.from(maxWidth, maxHeight, state.grid, shortWindow),
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        val change = if (motion.reduceMotion) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            fadeIn(tween(motion.standardDuration, easing = LinearEasing)) togetherWith fadeOut(tween(motion.standardDuration, easing = LinearEasing))
                        }
                        // Both forms fill the area: there is no size to animate.
                        change using null
                    },
                    // The form's kind, not its numbers: a resize within a form lays it out again and fades nothing.
                    contentKey = { it is PadsForm.Grid },
                    label = "padsForm",
                ) { form ->
                    // Each branch is laid out by the form it was given; the state is the screen's, the same for the
                    // form that leaves and the one that comes, so what plays goes on in both while they cross.
                    when (form) {
                        is PadsForm.Focus -> FocusForm(state, form, callbacks, telemetry, Modifier.fillMaxSize(), presses, fieldKeys) { sound ->
                            SoundControlsOf(sound, tint, form.levelInRow, state.editable, callbacks)
                        }
                        is PadsForm.Grid -> GridForm(state, form, callbacks, telemetry, Modifier.fillMaxSize(), presses, fieldKeys) { sound ->
                            SoundControlsOf(sound, tint, form.levelInRow, state.editable, callbacks)
                        }
                    }
                }
            }
            BarChips(
                bars = state.bars,
                barOnShow = state.barOnShow,
                onBar = callbacks.onBar,
                timing = state.timing,
                playing = state.playing,
                telemetry = telemetry,
                modifier = Modifier.padding(bottom = PadsLayout.Foot),
            )
        }
    }
    FollowBar(
        follow = state.follow,
        playing = state.playing,
        barOnShow = state.barOnShow,
        timing = state.timing,
        telemetry = telemetry,
        presses = presses,
        onBar = callbacks.onBar,
    )
}

/** [sound]'s controls with the sequencer's intents: the same in a grid row and beside the focus form's name. */
@Composable
private fun SoundControlsOf(sound: SoundUi, tint: Color, levelInRow: Boolean, editable: Boolean, callbacks: PadsCallbacks) {
    SoundControls(
        sound = sound,
        tint = tint,
        levelInRow = levelInRow,
        onMute = { callbacks.onSoundMute(sound.sound) },
        onSolo = { callbacks.onSoundSolo(sound.sound) },
        onGain = { gainDb -> callbacks.onSoundGain(sound.sound, gainDb) },
        onGainEnd = callbacks.onSoundGainEnd,
        onFill = { every -> callbacks.onFill(sound.sound, every) },
        onClear = { callbacks.onClearSound(sound.sound) },
        enabled = editable,
    )
}
