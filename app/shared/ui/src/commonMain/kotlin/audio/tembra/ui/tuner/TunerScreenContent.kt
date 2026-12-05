package audio.tembra.ui.tuner

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import audio.tembra.core.tuner.TunerMode
import audio.tembra.engine.AudioState
import audio.tembra.ui.designsystem.FocusMemory
import audio.tembra.ui.designsystem.FoldSplit
import audio.tembra.ui.designsystem.FoldSplitRow
import audio.tembra.ui.designsystem.focusRestoringRoot
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.posture.TabletopFold
import audio.tembra.ui.posture.VerticalFold
import audio.tembra.ui.theme.TembraTheme

/**
 * The stateless tuner screen the UI tests drive (contracts/tuner-screen.md). [TunerLayout.Stacked], [TunerLayout.Phone],
 * [TunerLayout.Wide] and [TunerLayout.Pocket] put the selector bar above the Auto Listen or By Ear card; the audio-state
 * pill is in the Auto Listen card's top strip in the first three, and the mode card fades in over the one it replaces
 * in those three too (the pocket form swaps them at once); [TunerLayout.Landscape] puts the settings column beside
 * it (spec FR-023); [TunerLayout.Tabletop] splits the screen at the tabletop [fold]: the Auto Listen or By Ear card above
 * it, [TunerTabletopSettings] below it (feature 005, FR-003, FR-004; a null [fold] splits in half, as the UI tests do),
 * the regions tagged `tuner.tabletop.upper` and `.lower`; [TunerLayout.Wide] with a book-posture [verticalFold] puts
 * the same controls card before the hinge and the gauge or the string cards after it (design iteration D3). Root tag `screen.tuner` keeps the shell's convention. Each
 * child receives only the fields it renders, so the 10 Hz reading recomposes the meter and nothing beside it. The noise
 * gate control (feature 006, FR-016) is built once here, while [TunerUiState.showNoiseGate], and handed to the place
 * the layout gives it: the foot of the Auto Listen card under the gauge in the stacked and wide layouts, and after the
 * mode selector in the settings column (landscape) and in the controls card (tabletop, and beside a hinge). It is
 * built from the fields it shows, so the 10 Hz reading does not rebuild it.
 */
@Composable
fun TunerScreenContent(
    state: TunerUiState,
    callbacks: TunerCallbacks,
    telemetry: PitchTelemetry,
    layout: TunerLayout,
    modifier: Modifier = Modifier,
    fold: TabletopFold? = null,
    verticalFold: VerticalFold? = null,
) {
    val spacing = TembraTheme.spacing
    // Keyboard focus starts on the content root once the screen is in (feature 011, spec FR-024), so the first Tab
    // reaches the first control without a click; never requested again after.
    val rootFocus = remember { FocusRequester() }
    LaunchedEffect(state.loaded) {
        if (state.loaded) rootFocus.requestFocus()
    }
    // Above the layout branches: focus returns to the same control in the new form (feature 011, FR-007).
    val focusMemory = remember { FocusMemory() }
    val platform = LocalShortcutPlatform.current
    val root = modifier
        .fillMaxSize()
        // A very wide window keeps the expanded width, centred (feature 011, spec FR-008).
        .wrapContentWidth()
        .widthIn(max = spacing.screenMaxWidth)
        .fillMaxWidth()
        .padding(horizontal = spacing.pageMargin, vertical = spacing.sm)
        .testTag("screen.tuner")
        .focusRestoringRoot(focusMemory)
        .focusRequester(rootFocus)
        .focusable()
        // A, E, the string numbers, Space and L (feature 011, spec FR-018a), after the focused control.
        .tunerKeyHandling({ state }, callbacks, platform)
    val noiseGate = noiseGateFooter(state, callbacks, telemetry)
    when (layout) {
        TunerLayout.Landscape -> Row(modifier = root, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            TunerSettingsColumn(
                instrument = state.instrument,
                guitarStrings = state.guitarStrings,
                mode = state.mode,
                pill = state.pill,
                preset = state.preset,
                presets = state.presets,
                loopTone = state.loopTone,
                callbacks = callbacks,
                modifier = Modifier.fillMaxHeight(),
                autoListenControls = noiseGate,
            )
            ModePane(state = state, callbacks = callbacks, telemetry = telemetry, layout = layout, modifier = Modifier.weight(1f).fillMaxHeight())
        }
        TunerLayout.Tabletop -> FoldSplit(
            fold = fold,
            modifier = root,
            upper = {
                Box(modifier = Modifier.fillMaxSize().testTag("tuner.tabletop.upper")) {
                    ModePane(state = state, callbacks = callbacks, telemetry = telemetry, layout = layout, modifier = Modifier.fillMaxSize())
                }
            },
            lower = {
                Box(modifier = Modifier.fillMaxSize().testTag("tuner.tabletop.lower")) {
                    TunerTabletopSettings(
                        instrument = state.instrument,
                        guitarStrings = state.guitarStrings,
                        mode = state.mode,
                        pill = state.pill,
                        preset = state.preset,
                        presets = state.presets,
                        loopTone = state.loopTone,
                        callbacks = callbacks,
                        modifier = Modifier.fillMaxSize(),
                        autoListenControls = noiseGate,
                    )
                }
            },
        )
        // A book-posture foldable splits the wide tuner at its hinge (design iteration D3): the controls card before it,
        // the gauge or the string cards after it, each a gutter clear of the fold.
        TunerLayout.Wide if verticalFold != null -> FoldSplitRow(
            fold = verticalFold,
            modifier = root,
            start = {
                TunerTabletopSettings(
                    instrument = state.instrument,
                    guitarStrings = state.guitarStrings,
                    mode = state.mode,
                    pill = state.pill,
                    preset = state.preset,
                    presets = state.presets,
                    loopTone = state.loopTone,
                    callbacks = callbacks,
                    modifier = Modifier.fillMaxSize(),
                    autoListenControls = noiseGate,
                )
            },
            end = {
                when (state.mode) {
                    TunerMode.AutoListen -> ModePane(state = state, callbacks = callbacks, telemetry = telemetry, layout = layout, modifier = Modifier.fillMaxSize(), pillStrip = false)
                    TunerMode.ByEar -> ByEarCardsPane(
                        preset = state.preset,
                        playingIndex = state.audition?.stringIndex,
                        callbacks = callbacks,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            },
        )
        TunerLayout.Stacked, TunerLayout.Phone, TunerLayout.Wide, TunerLayout.Pocket -> Column(modifier = root, verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            TunerSelectors(
                instrument = state.instrument,
                mode = state.mode,
                pill = state.pill,
                callbacks = callbacks,
                layout = layout,
            )
            if (layout == TunerLayout.Pocket) {
                ModePane(
                    state = state,
                    callbacks = callbacks,
                    telemetry = telemetry,
                    layout = layout,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    autoListenFooter = noiseGate,
                )
            } else {
                SwitchingModePane(state = state, callbacks = callbacks, telemetry = telemetry, layout = layout, modifier = Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

/**
 * The Auto Listen card or the By Ear card for the state's mode, switched with the phone's transition in the phone,
 * stacked and wide forms: the incoming card fades in over the outgoing one.
 */
@Composable
private fun SwitchingModePane(
    state: TunerUiState,
    callbacks: TunerCallbacks,
    telemetry: PitchTelemetry,
    layout: TunerLayout,
    modifier: Modifier,
) {
    val motion = TembraTheme.motion
    // Each switch draws its incoming card above the outgoing one, whichever way it goes: a counter that only grows.
    val drawOrder = remember { floatArrayOf(0f) }
    // The transition starts only on a mode change (a new reading is not a new target). The card of the current mode
    // shows the live state; the outgoing card shows the last state applied while its mode was current, the moment just
    // before the switch, so nothing on it moves (the noise gate, the pill, the meter's place) under the incoming one.
    // The holder is a plain map written in a SideEffect, not state: it is read only by a card that is leaving, and a write
    // in composition (or a state write) would recompose the card it is meant to freeze.
    val lastSeen = remember { HashMap<TunerMode, TunerUiState>() }
    SideEffect { lastSeen[state.mode] = state }
    AnimatedContent(
        targetState = state.mode,
        modifier = modifier,
        transitionSpec = {
            // The outgoing card stays fully opaque under the incoming one until that is opaque, then goes: a plain
            // crossfade would show both half see-through, and the card is a solid surface. The fade is linear: an
            // opacity change with the standard easing is most of the way in five frames and reads as a cut.
            (fadeIn(tween(motion.effectiveDuration, easing = LinearEasing)) togetherWith ExitTransition.KeepUntilTransitionsFinished)
                .apply { targetContentZIndex = ++drawOrder[0] }
                .using(SizeTransform(clip = false))
        },
        label = "modePane",
    ) { mode ->
        val paneState = if (mode == state.mode) state else lastSeen[mode] ?: state
        ModePane(
            state = paneState,
            callbacks = callbacks,
            telemetry = telemetry,
            layout = layout,
            modifier = Modifier.fillMaxSize(),
            autoListenFooter = noiseGateFooter(paneState, callbacks, telemetry),
        )
    }
}

/** The Auto Listen card or the By Ear card for the state's mode; [autoListenFooter] goes to the foot of the Auto Listen card. */
@Composable
private fun ModePane(
    state: TunerUiState,
    callbacks: TunerCallbacks,
    telemetry: PitchTelemetry,
    layout: TunerLayout,
    modifier: Modifier,
    autoListenFooter: (@Composable () -> Unit)? = null,
    pillStrip: Boolean = layout.pillInCard,
) {
    when (state.mode) {
        TunerMode.AutoListen -> AutoListenPane(
            reading = state.reading,
            listening = state.audio == AudioState.Listening,
            microphoneNotice = state.microphoneNotice,
            telemetry = telemetry,
            layout = layout,
            onRequestMicrophone = callbacks.onRequestMicrophone,
            modifier = modifier,
            footer = autoListenFooter,
            pill = state.pill,
            pillStrip = pillStrip,
        )
        TunerMode.ByEar -> ByEarPane(
            guitarStrings = state.guitarStrings.takeIf { state.instrument.hasStringCount },
            preset = state.preset,
            presets = state.presets,
            loopTone = state.loopTone,
            playingIndex = state.audition?.stringIndex,
            callbacks = callbacks,
            layout = layout,
            modifier = modifier,
        )
    }
}

/** The noise gate slider for the foot of the Auto Listen card, or null while [TunerUiState.showNoiseGate] is false; built from the fields it shows only. */
private fun noiseGateFooter(state: TunerUiState, callbacks: TunerCallbacks, telemetry: PitchTelemetry): (@Composable () -> Unit)? {
    if (!state.showNoiseGate) return null
    val gate = state.noiseGate
    val listening = state.audio == AudioState.Listening
    val soundAboveGate = state.soundAboveGate
    return {
        NoiseGateSlider(
            gate = gate,
            onGate = callbacks.onNoiseGate,
            onGateSettled = callbacks.onNoiseGateSettled,
            telemetry = telemetry,
            listening = listening,
            soundAboveGate = soundAboveGate,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
