package audio.tembra.ui.effects

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.zIndex
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.plot.PlotHandle
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.curve.CurveHandle
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.LiveSettings
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.ui.shortcuts.KeyInput
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.ShortcutCatalogue
import audio.tembra.ui.shortcuts.ShortcutScope
import audio.tembra.ui.theme.TembraTheme

/**
 * The plot of one effect's card (feature 013, contracts/effects-ui.md "Components", "Gestures", "Keyboard", "Semantics
 * and anchors", "Design conformance"; spec FR-020, FR-022, FR-025 to FR-027, FR-029, FR-030, FR-032, FR-035, FR-043 to
 * FR-046, FR-048, FR-066, FR-067; research R4, R15): what the effect does to the sound as a curve on the plot's ground,
 * with a handle on every point that sets it.
 *
 * **Picture.** The frame the effect's plot mathematics fills from the settings, drawn in the draw phase through one
 * reused `Path` for each curve; the labels are measured once for the lines they stand under. The box draws the plot's
 * ground (its background, grid and labels) and a child over it the picture (the curves, the area, the bars, the
 * markers and what is written on them), both as part of the drawing of what holds the plot, its card. A change of the settings
 * is shown at once while a control of the card ([held]) or one of the plot's handles is held, after a single key or
 * wheel step, and under reduce motion; any other change glides from the frame on screen over the standard time, and an
 * opening card draws its curve in from the effect's plain shape ([PlotState]).
 *
 * **Handles.** One `CurveHandle` for each handle of the effect's plot, in the DSP contract's order, each called
 * "<owner>, <effect>, <setting or band>" with its readout in words as its state ("3.2 kHz, +4.2 dB"). A drag reports through `onAdjust` and ends with
 * `onSettled`, a key or wheel step with `onStepSettled`; a double tap and Home return the handle's settings to their
 * defaults through `onChoose`; while a finger is on a handle the card is told through `onHeld`. An equaliser's node
 * carries its band's number, is hollow while its band is off, selects its band when it is pressed and, while selected,
 * shows its readout beside it; a pinch on the plot or the wheel over a node sets its band's width or flips its slope. A
 * drag that starts on the empty part of the plot is the host's. A focused handle answers the arrows of its own
 * directions, the pages and Home; the arrows of a direction it lacks end at the plot, so no key of a handle's ever moves
 * what lies behind the card (spec FR-065). Every other key goes on to the host: its undo, its redo and its play work
 * while a handle has the focus (spec FR-015).
 *
 * **Pointer.** Under a hovering pointer the plot shows the values at the pointer.
 *
 * **Live.** A compressor's plot keeps a column at its right for the gain-reduction meter, inside the same box, and
 * shows the level of the sound coming in: a marker on its curve and, along its input axis, a bar with a mark that
 * holds the recent peak ([CompressorInputLevel], spec FR-030, FR-074); a distortion's lights the part of its curve the
 * wave reaches ([DistortionReach], spec FR-075). Each reads [telemetry] for the card's watch slot in its own draw
 * lambda, each frame, on a layer of its own over the plot and under the handles, and rests while the effect does not
 * sound or the card has no slot (spec FR-076). An equaliser's plot shows the spectrum of the playing sound behind its
 * curve ([EqSpectrum], spec FR-073): the bands [spectrum] holds for the slot, read in the same way on a layer of its own
 * that lies between the plot's ground and its picture, so the curve, its area and the nodes stay on top and a frame of
 * sound draws that layer alone.
 *
 * The plot is as wide as it is given and [PlotDefaults.Height] tall where its card sets no height; a card that sets one
 * gives at least [PlotDefaults.MinHeight]. Its unit square lies inside the box as [PlotDefaults] says. An effect of a
 * type this version does not know has no picture and takes the caller's place with nothing in it.
 *
 * [tempo] and [signature] are the project's: the delay's plot draws its beat lines from them. They are required: a
 * composable's default argument of the type `Tempo`, a value class with a rule about its number, fails on iOS. [owner]
 * is whose rack the effect is in, in words (the track's name or "Master"): every handle's description starts with it.
 * [held] answers whether a knob of the same card is held right now; the card knows its knobs and the plot adds its own
 * handles. While either holds, a change of the settings is shown at once (FR-043); otherwise it glides (FR-044), unless
 * [stepped] says of the new settings that a single key or wheel step of one of the card's knobs asked for them: a step
 * is shown at once whichever control made it, a page or a return home glides. Both are read in effects and in the draw
 * phase, never in the composable body.
 *
 * **Following a curve** (feature 015, spec FR-040; contracts/automation-ui.md §10; research R19). The picture, the
 * handles' readouts and what the plot says of itself are of the settings on show (`EffectUi.shown`): for a knob that
 * follows a curve, the curve's value at the playhead as the session last gave it, so a stopped plot follows the
 * playhead when it is moved, as the knobs under it do. With [live], while the project plays, the frame on screen is
 * filled from the source at each frame instead ([PlotGlide]): the handles are placed and the curve is drawn from the
 * stored settings with the playing values laid over them, at the display's rate and never eased, and the frame's tick
 * is read where the plot is placed and drawn, so nothing composes for it. An edit is built from the stored settings
 * whichever is on show.
 */
@Composable
internal fun EffectPlot(
    effect: EffectUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    spectrum: SpectrumTelemetry,
    tempo: Tempo,
    signature: TimeSignature,
    modifier: Modifier = Modifier,
    owner: String = "",
    held: () -> Boolean = { false },
    stepped: (EffectSettings) -> Boolean = { false },
    /** The effect's settings with the followed knobs' playing values laid over them; null when none follows a curve. */
    live: LiveSettings? = null,
) {
    // What the plot shows: the curve's value at the playhead for a setting that follows one. An edit is built from the stored settings ([PlotState]).
    val settings = effect.shown
    val type = settings.type
    if (type == null) {
        Box(modifier)
        return
    }
    val style = rememberPlotStyle()
    val motion = TembraTheme.motion
    val state = remember(effect.id) { PlotState(motion) }
    // No tick without a source: a plot that follows no curve asks for no frame of its own.
    val frame = if (live != null) rememberFrameTick(active = true) else null
    // After the composition and before the layout and the drawing: what is held now decides how this composition's settings are shown.
    SideEffect { state.update(effect, callbacks, tempo, signature, held, stepped, motion, live, frame) }
    // A jump of the settings: the glide the update left waiting runs here, and a newer jump takes it over. A source that
    // has gone leaves one waiting too, from the frame it drew last.
    LaunchedEffect(state, settings, tempo, signature, live) { state.glideIfWaiting() }

    val measurer = rememberTextMeasurer()
    val gridTexts = settings.plotGridLabels()
    val gridLabels = remember(gridTexts, style, measurer) { gridTexts.map { measurer.measure(it, style.labelStyle) } }
    val markerText = settings.plotMarkerLabel()
    val markerLabel = remember(markerText, style, measurer) { markerText?.let { measurer.measure(it, style.labelStyle) } }
    val sides = settings.plotHasSides()
    val above = remember(sides, style, measurer) { if (sides) measurer.measure(EffectsCopy.left, style.labelStyle) else null }
    val below = remember(sides, style, measurer) { if (sides) measurer.measure(EffectsCopy.right, style.labelStyle) else null }

    val density = LocalDensity.current
    val touchReach = with(density) { TembraTheme.spacing.touchTargetMin.toPx() / 2 }
    val metered = hasMeter(type)
    // A compressor's meter stands inside the box at its right: the unit square ends before the meter's column.
    val paddingRight = style.paddingRight + if (metered) with(density) { PlotDefaults.MeterWidth.toPx() } else 0f
    val plotTag = EffectsTestTags.plot(effect.index)
    val shortcutPlatform = LocalShortcutPlatform.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(PlotDefaults.Height)
            .testTag(plotTag)
            .semantics { contentDescription = settings.describePlot() }
            // The transform is set when the plot is measured, before its handles are placed, and again when it is drawn.
            .onSizeChanged {
                state.canvas.transform.set(it.width.toFloat(), it.height.toFloat(), style.paddingLeft, style.paddingTop, paddingRight, style.paddingBottom)
            }
            .plotWidthInput(state, touchReach)
            .plotHover(state)
            // A handle leaves the arrows of a direction it lacks to what lies behind it, which is the plot: it keeps every
            // key of the handles' own, so that none of them acts on the plot's host (in the inline row, the Timeline's playhead).
            .onKeyEvent { event -> ShortcutCatalogue.match(KeyInput.of(event), ShortcutScope.Effects, shortcutPlatform) != null }
            // The ground alone: the picture is a child's drawing, so that an equaliser's spectrum can lie between the two.
            .drawBehind {
                val canvas = state.canvas
                canvas.transform.set(size.width, size.height, style.paddingLeft, style.paddingTop, paddingRight, style.paddingBottom)
                drawPlotGround(state.glide.frame(), canvas, style, gridLabels)
            },
        // The handles and the readouts are laid out from the plot's top left corner, whichever way the text runs.
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        // The playing sound (spec FR-030, FR-073 to FR-076): none while the effect does not sound or the card has no slot.
        // Each picture reads its telemetry for the slot in its own draw lambda, through a tick that runs only while there
        // is a slot, on a layer of its own: the spectrum under the plot's picture, the others over it and under the handles.
        val slot = if (effect.sounds) effect.watchSlot else EffectUi.NO_WATCH
        if (hasSpectrum(type)) EqSpectrum(state, slot, spectrum, rememberFrameTick(active = slot >= 0), style, Modifier.matchParentSize())
        PlotPicture(state, type, style, markerLabel, above, below, Modifier.matchParentSize())
        when (type) {
            EffectType.Compressor -> {
                val tick = rememberFrameTick(active = slot >= 0)
                CompressorInputLevel(state, slot, telemetry, tick, style, Modifier.matchParentSize())
                ReductionMeter(
                    slot = slot,
                    telemetry = telemetry,
                    tick = tick,
                    modifier = Modifier.align(AbsoluteAlignment.TopRight).fillMaxHeight(),
                    testTag = remember(effect.index) { EffectsTestTags.reduction(effect.index) },
                )
            }
            EffectType.Distortion -> DistortionReach(state, slot, telemetry, rememberFrameTick(active = slot >= 0), style, Modifier.matchParentSize())
            // The equaliser's live picture is the spectrum under its curve, above; the reverb's and the delay's pictures are of time.
            EffectType.ParametricEq, EffectType.Reverb, EffectType.Delay -> Unit
        }
        val bands = (settings as? EqSettings)?.bands
        val handles = settings.plotHandles(signature)
        for (index in handles.indices) {
            val handle = handles[index]
            key(handle.id) {
                val band = bands?.getOrNull(index)
                PlotHandleItem(
                    state = state,
                    handle = handle,
                    index = index,
                    description = remember(owner, effect.name, settings.type, handle, index) { EffectsCopy.control(owner, effect.name, settings.handleName(handle, index)) },
                    readout = settings.handleReadout(handle),
                    words = settings.handleWords(handle),
                    number = if (band != null) index + 1 else null,
                    on = band?.on ?: true,
                    selectsBand = band != null,
                    selected = band != null && effect.selectedBand == index,
                    // Under a marked handle, which the toolkit lifts by one.
                    elevation = settings.handleRank(index, handles.size, effect.selectedBand) / (handles.size + 2f),
                    testTag = remember(effect.index, handle.id) { EffectsTestTags.handle(effect.index, handle.id) },
                )
            }
        }
        PlotHoverReadout(state, settings, touchReach, testTag = remember(plotTag) { "$plotTag.hover" })
    }
}

/**
 * One handle of the plot: the toolkit's handle at its point of the frame on screen, wired to the plot's state. While a
 * finger is on it the card is held, and a press on an equaliser's node ([selectsBand]) makes its band the selected one;
 * a [selected] node that is not held or focused, which would show the handle's own readout, shows the same readout by
 * it (spec FR-026). Either readout keeps clear of the plot's other handles (spec SC-010).
 */
@Composable
private fun PlotHandleItem(
    state: PlotState,
    handle: PlotHandle,
    index: Int,
    description: String,
    readout: String,
    words: String,
    number: Int?,
    on: Boolean,
    selectsBand: Boolean,
    selected: Boolean,
    elevation: Float,
    testTag: String,
) {
    val source = remember { MutableInteractionSource() }
    // Every press is heard as it happens, also one that is over before the next frame.
    LaunchedEffect(state, source, index, selectsBand) {
        source.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    state.press(index)
                    if (selectsBand) state.select(index)
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> state.letGo(index)
            }
        }
    }
    // A handle that leaves under the finger is let go (spec FR-006).
    DisposableEffect(state, index) {
        onDispose { state.letGo(index) }
    }
    val second = handle.vertical?.takeIf { handle.horizontal != null }
    // The plot's other handles, which this one's readout keeps clear of (spec SC-010).
    val others = remember(state, index) { state.handlesBut(index) }
    CurveHandle(
        position = { state.pointAt(index) },
        transform = state.canvas.transform,
        onDrag = { x, y -> state.drag(handle, index, x, y) },
        onSettled = { state.settle(index) },
        onStep = { dx, dy -> state.step(handle, dx, dy) },
        onPage = { direction -> state.page(handle, direction) },
        onHome = { state.home(handle) },
        description = description,
        readout = readout,
        modifier = Modifier.zIndex(elevation),
        horizontal = handle.horizontal != null,
        vertical = handle.vertical != null,
        limit = handle.limit,
        onStepped = { state.stepped() },
        words = words,
        others = others,
        raiseLabel = remember(second) { second?.let { EffectsCopy.raise(it.name) } },
        lowerLabel = remember(second) { second?.let { EffectsCopy.lower(it.name) } },
        number = number,
        on = on,
        interactionSource = source,
        testTag = testTag,
    )
    if (selectsBand) {
        // Followed from the handle's first frame on, so that a press is known by the time it selects the band.
        val pressed by source.collectIsPressedAsState()
        val dragged by source.collectIsDraggedAsState()
        val focused by source.collectIsFocusedAsState()
        if (selected && !pressed && !dragged && !focused) {
            val spacing = TembraTheme.spacing
            PlotReadout(
                text = readout,
                anchor = { state.pixelAt(index) },
                transform = state.canvas.transform,
                reach = spacing.touchTargetMin / 2 + spacing.xs,
                others = others,
                testTag = remember(testTag) { "$testTag.readout" },
            )
        }
    }
}

/**
 * The plot's picture, over its ground and over an equaliser's spectrum: the curves, the area, the bars and the markers of
 * the frame on screen and what is written on them, drawn in the draw phase with the plot's own canvas. It has no layer:
 * its drawing is part of the card's, as the ground's is, and is done again only when the frame on screen changes.
 */
@Composable
private fun PlotPicture(
    state: PlotState,
    type: EffectType,
    style: PlotStyle,
    markerLabel: TextLayoutResult?,
    above: TextLayoutResult?,
    below: TextLayoutResult?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.drawBehind {
            val frame = state.glide.frame()
            drawPlotPicture(frame, type, state.canvas, style)
            drawPlotNotes(frame, state.canvas, style, markerLabel, above, below)
        },
    )
}

/** No handle's place among a plot's handles: what a pointer's readout leaves out of the handles it keeps clear of. */
private const val NO_HANDLE = -1

/** Only the equaliser shows the spectrum of the playing sound behind its curve (spec FR-073). */
private fun hasSpectrum(type: EffectType): Boolean = when (type) {
    EffectType.ParametricEq -> true
    EffectType.Distortion, EffectType.Compressor, EffectType.Reverb, EffectType.Delay -> false
}

/** Only the compressor has live readings to show: the gain-reduction meter stands in its plot (spec FR-030). */
private fun hasMeter(type: EffectType): Boolean = when (type) {
    EffectType.Compressor -> true
    EffectType.Distortion, EffectType.ParametricEq, EffectType.Reverb, EffectType.Delay -> false
}

/** What the pointer hovering over the plot reads, beside the pointer (spec FR-046); the one composable that follows the pointer. */
@Composable
private fun PlotHoverReadout(state: PlotState, settings: EffectSettings, handleReach: Float, testTag: String) {
    val text = state.hoverText(settings, handleReach) ?: return
    PlotReadout(
        text = text,
        anchor = { state.hover },
        transform = state.canvas.transform,
        reach = TembraTheme.spacing.md,
        // A pointer's readout keeps clear of every handle of the plot.
        others = remember(state) { state.handlesBut(NO_HANDLE) },
        testTag = testTag,
    )
}
