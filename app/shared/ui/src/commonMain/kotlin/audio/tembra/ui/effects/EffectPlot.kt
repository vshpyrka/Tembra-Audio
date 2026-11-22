package audio.tembra.ui.effects

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.zIndex
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.plot.PlotHandle
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.curve.CurveHandle
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.theme.TembraTheme

/**
 * The plot of one effect's card (feature 013, contracts/effects-ui.md "Components", "Gestures", "Keyboard", "Semantics
 * and anchors", "Design conformance"; spec FR-020, FR-022, FR-025 to FR-027, FR-029, FR-032, FR-035, FR-043 to FR-046,
 * FR-048, FR-066, FR-067; research R4): what the effect does to the sound as a curve on the plot's ground, with a handle
 * on every point that sets it.
 *
 * **Picture.** The frame the effect's plot mathematics fills from the settings, drawn in the draw phase through one
 * reused `Path` for each curve; the labels are measured once for the lines they stand under. A change of the settings
 * is shown at once while a control of the card ([held]) or one of the plot's handles is held, after a single key or
 * wheel step, and under reduce motion; any other change glides from the frame on screen over the standard time, and an
 * opening card draws its curve in from the effect's plain shape ([PlotState]).
 *
 * **Handles.** One `CurveHandle` for each handle of the effect's plot, in the DSP contract's order, each called
 * "<owner>, <effect>, <setting or band>" with its readout as its state. A drag reports through `onAdjust` and ends with
 * `onSettled`, a key or wheel step with `onStepSettled`; a double tap and Home return the handle's settings to their
 * defaults through `onChoose`; while a finger is on a handle the card is told through `onHeld`. An equaliser's node
 * carries its band's number, is hollow while its band is off, selects its band when it is pressed and, while selected,
 * shows its readout beside it; a pinch on the plot or the wheel over a node sets its band's width or flips its slope. A
 * drag that starts on the empty part of the plot is the host's.
 *
 * **Pointer.** Under a hovering pointer the plot shows the values at the pointer.
 *
 * The plot is as wide as it is given and [PlotDefaults.Height] tall where its card sets no height; a card that sets one
 * gives at least [PlotDefaults.MinHeight]. Its unit square lies inside the box as [PlotDefaults] says. An effect of a
 * type this version does not know has no picture and takes the caller's place with nothing in it.
 *
 * [tempo] and [signature] are the project's: the delay's plot draws its beat lines from them. They are required: a
 * composable's default argument of the type `Tempo`, a value class with a rule about its number, fails on iOS. [owner]
 * is whose rack the effect is in, in words (the track's name or "Master"): every handle's description starts with it.
 * [held] answers whether a knob of the same card is held right now; the card knows its knobs and the plot adds its own
 * handles. While either holds, a change of the settings is shown at once (FR-043); otherwise it glides (FR-044). It is
 * read in effects and in the draw phase, never in the composable body.
 */
@Composable
internal fun EffectPlot(
    effect: EffectUi,
    callbacks: RackCallbacks,
    telemetry: EffectTelemetry,
    tempo: Tempo,
    signature: TimeSignature,
    modifier: Modifier = Modifier,
    owner: String = "",
    held: () -> Boolean = { false },
) {
    val settings = effect.settings
    val type = settings.type
    if (type == null) {
        Box(modifier)
        return
    }
    val style = rememberPlotStyle()
    val motion = TembraTheme.motion
    val state = remember(effect.id) { PlotState(motion) }
    // After the composition and before the layout and the drawing: what is held now decides how this composition's settings are shown.
    SideEffect { state.update(effect, callbacks, tempo, signature, held, motion) }
    // A jump of the settings: the glide the update left waiting runs here, and a newer jump takes it over.
    LaunchedEffect(state, settings, tempo, signature) { state.glideIfWaiting() }

    val measurer = rememberTextMeasurer()
    val gridTexts = settings.plotGridLabels()
    val gridLabels = remember(gridTexts, style, measurer) { gridTexts.map { measurer.measure(it, style.labelStyle) } }
    val markerText = settings.plotMarkerLabel()
    val markerLabel = remember(markerText, style, measurer) { markerText?.let { measurer.measure(it, style.labelStyle) } }
    val sides = settings.plotHasSides()
    val above = remember(sides, style, measurer) { if (sides) measurer.measure(PlotCopy.left, style.labelStyle) else null }
    val below = remember(sides, style, measurer) { if (sides) measurer.measure(PlotCopy.right, style.labelStyle) else null }

    val touchReach = with(LocalDensity.current) { TembraTheme.spacing.touchTargetMin.toPx() / 2 }
    val plotTag = EffectsTestTags.plot(effect.index)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(PlotDefaults.Height)
            .testTag(plotTag)
            .semantics { contentDescription = settings.describePlot() }
            // The transform is set when the plot is measured, before its handles are placed, and again when it is drawn.
            .onSizeChanged {
                state.canvas.transform.set(it.width.toFloat(), it.height.toFloat(), style.paddingLeft, style.paddingTop, style.paddingRight, style.paddingBottom)
            }
            .plotWidthInput(state, touchReach)
            .plotHover(state)
            .drawBehind {
                val canvas = state.canvas
                canvas.transform.set(size.width, size.height, style.paddingLeft, style.paddingTop, style.paddingRight, style.paddingBottom)
                val frame = state.glide.frame()
                drawPlotGround(frame, canvas, style, gridLabels)
                drawPlotPicture(frame, type, canvas, style)
                drawPlotNotes(frame, canvas, style, markerLabel, above, below)
            },
        // The handles and the readouts are laid out from the plot's top left corner, whichever way the text runs.
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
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
                    description = remember(owner, effect.name, settings.type, handle, index) { PlotCopy.handle(owner, effect.name, settings.handleName(handle, index)) },
                    readout = settings.handleReadout(handle),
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
 * a [selected] node that is not held or focused, which would show the handle's own readout, shows the same readout
 * beside it (spec FR-026).
 */
@Composable
private fun PlotHandleItem(
    state: PlotState,
    handle: PlotHandle,
    index: Int,
    description: String,
    readout: String,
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
    CurveHandle(
        position = { state.pointAt(index) },
        transform = state.canvas.transform,
        onDrag = { x, y -> state.drag(handle, x, y) },
        onSettled = { state.settle() },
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
        raiseLabel = remember(second) { second?.let { PlotCopy.raise(it.name) } },
        lowerLabel = remember(second) { second?.let { PlotCopy.lower(it.name) } },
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
                testTag = remember(testTag) { "$testTag.readout" },
            )
        }
    }
}

/** What the pointer hovering over the plot reads, beside the pointer (spec FR-046); the one composable that follows the pointer. */
@Composable
private fun PlotHoverReadout(state: PlotState, settings: EffectSettings, handleReach: Float, testTag: String) {
    val text = state.hoverText(settings, handleReach) ?: return
    PlotReadout(text = text, anchor = { state.hover }, transform = state.canvas.transform, reach = TembraTheme.spacing.md, testTag = testTag)
}
