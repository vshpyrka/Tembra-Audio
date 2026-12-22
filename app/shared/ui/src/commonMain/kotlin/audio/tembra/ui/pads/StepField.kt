package audio.tembra.ui.pads

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.StepGrid
import audio.tembra.engine.TransportSnapshot
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.onSecondaryClick
import audio.tembra.ui.designsystem.rememberFrameTick
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.shortcuts.KeyInput
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.PadsShortcuts
import audio.tembra.ui.shortcuts.ShortcutCatalogue
import audio.tembra.ui.shortcuts.ShortcutDispatcher
import audio.tembra.ui.shortcuts.ShortcutScope
import audio.tembra.ui.shortcuts.ShortcutTargets
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The steps of the bar on show (feature 014, contracts/pads-ui.md §6; spec FR-032, FR-033, FR-037 to FR-043): for each
 * sound of [rows] the bar's steps, [columns] to a line. The focus form gives it one sound in lines of four or eight,
 * 8 dp apart; the grid form eight sounds with a whole bar to a line and [beatsApart], which sets the steps of a beat
 * 2 dp apart, the beats 8 dp and the rows 4 dp, the measures [PadsLayout] counts the grid's width with.
 *
 * **Drawing.** One `drawBehind` draws every step from [steps]: its ground, shaded in every second beat, the beat's
 * number on its first step ([numbered]), and a hit as a fill of a third (Soft), two thirds (Normal) or the whole step
 * with a mark at its top (Accent), so a level is never told by colour alone. While the project plays the same lambda
 * reads [telemetry] once a frame and outlines the sounding step of [timing] when its bar is [bar], with the hits on it
 * pulsing for 120 ms, except under reduce motion (FR-068); nothing recomposes and nothing goes through a `StateFlow`
 * for it.
 *
 * **Input.** One `pointerInput` follows each pointer by itself ([StepFieldGestures]); a step is found from the
 * position by the layout's geometry, and what a touch changes is drawn in its own frame through [StepFieldState]'s
 * overlay. What a tap does follows [mode]. A press held on a hit for the platform's long-press time, or a secondary
 * click on one, opens that hit's [LevelMenu] at the pointer; the field holds the menu itself, since the place is a
 * place of its own geometry and each form has its own field. While [editable] is false the field takes no edit. The
 * pointers down on the field are counted in [presses], so that Follow turns no bar under a finger ([FollowBar]).
 *
 * **Keyboard.** Given [keys], the field is one focus stop (spec FR-066; contracts/pads-ui.md §8): while it has focus
 * the cursor's step of the [selected] sound's row carries the focus ring, the [cursor] held inside the bar and on its
 * first step while there is none, and the catalogue's Pads keys go to [keys]; a key they decline (L, M, O) or that is
 * not theirs goes on to the screen. The field is the focus memory's `pads.steps`, so the field of another bar or of the
 * other form takes the focus back when this one leaves with it. Without [keys] it takes no focus.
 *
 * **Semantics.** Every step is a child without pointer input of its own: a switch named by its sound and its number,
 * with its state and the four level actions, tagged `pads.step.<sound>.<n>`.
 */
@Composable
internal fun StepField(
    steps: BarSteps,
    rows: ImmutableList<SoundUi>,
    grid: StepGrid,
    columns: Int,
    bar: Int,
    bars: Int,
    timing: PatternTiming,
    playing: Boolean,
    telemetry: TransportTelemetry,
    callbacks: PadsCallbacks,
    modifier: Modifier = Modifier,
    editable: Boolean = true,
    numbered: Boolean = true,
    paintAnyDirection: Boolean = true,
    beatsApart: Boolean = false,
    mode: PadsMode = PadsMode.Steps,
    presses: StepFieldPresses? = null,
    cursor: StepCursor? = null,
    selected: DrumSound? = null,
    keys: PadsShortcuts? = null,
) {
    val state = remember { StepFieldState() }
    val haptics = rememberStepHaptics()
    val gestures = remember(state, haptics) { StepFieldGestures(state, haptics) }
    SideEffect {
        state.accept(steps)
        gestures.steps = steps
        gestures.rows = rows
        gestures.callbacks = callbacks
        gestures.editable = editable
        gestures.paintAnyDirection = paintAnyDirection
        gestures.mode = mode
    }
    // The hit whose level menu was asked for last, kept after the menu closed so that the list fades where it lay,
    // and whether it is open. Another bar on show and a field that takes no edit begin with it closed (a step is a
    // step of its bar), so a menu they closed does not come back with them. The pointer's handling begins again
    // with them too: a stroke loses nothing by that, its state being the gestures', and a press that was waiting
    // to become a long press waits no longer, which is right for a press on a step of the bar that left.
    var menuTarget by remember { mutableStateOf<StepMenuTarget?>(null) }
    var menuOpen by remember(bar, editable) { mutableStateOf(false) }
    val openMenu: (StepMenuTarget) -> Unit = remember(bar, editable) {
        { target ->
            menuTarget = target
            menuOpen = true
        }
    }
    val menuLevel = menuTarget?.let { HitLevel.fromCode(steps.code(it.sound, it.step)) }
    DisposableEffect(gestures) {
        onDispose { gestures.dispose() }
    }

    val daw = TembraTheme.daw
    val scheme = TembraTheme.colors
    val colors = remember(daw, scheme) { StepColors.of(daw, scheme) }
    val density = LocalDensity.current
    val metrics = remember(density) { StepMetrics(density) }
    val measurer = rememberTextMeasurer()
    val numberStyle = TembraTheme.typography.labelSmall.copy(color = colors.number)
    val numbers = remember(measurer, numberStyle, grid.beatsPerBar) {
        List(grid.beatsPerBar) { beat -> measurer.measure((beat + 1).toString(), numberStyle) }
    }
    // The grid form sets the beats apart by a wider gap; the focus form's lines are beats already.
    val gap = if (beatsApart) metrics.gridGap else metrics.focusGap
    val beatGap = if (beatsApart) metrics.gridBeatGap else metrics.focusGap
    val lineGap = if (beatsApart) metrics.gridLineGap else metrics.focusGap

    val tick = rememberFrameTick(active = playing)
    val snapshot = remember { TransportSnapshot() }
    // Under reduce motion the sounding step is still outlined, and its hits do not pulse (FR-068).
    val reduceMotion = TembraTheme.motion.reduceMotion

    // The keyboard's part: the focus, read only where the ring is drawn, and the step the ring and the keys are on.
    // The modifier is kept while its inputs stay: a paint recomposes the field once for each step it changes.
    val focused = remember { mutableStateOf(false) }
    val cursorStep = (cursor?.step ?: 0).coerceIn(0, grid.stepsPerBar - 1)
    val ringRow = if (selected == null) -1 else rows.indexOfFirst { it.sound == selected }
    val ringWidth = TembraTheme.spacing.focusRingWidth
    val platform = LocalShortcutPlatform.current
    val keyboard = remember(keys, platform) {
        if (keys == null) {
            Modifier
        } else {
            Modifier
                .focusIdentity(PadsTestTags.STEPS)
                .onFocusChanged { focused.value = it.isFocused }
                .focusable()
                .onKeyEvent { event ->
                    val action = ShortcutCatalogue.match(KeyInput.of(event), ShortcutScope.Pads, platform) ?: return@onKeyEvent false
                    ShortcutDispatcher.dispatch(action, ShortcutTargets(pads = keys))
                }
        }
    }

    LevelMenu(
        // A menu is its hit's: a hit that is gone, and a field that takes no edit, have none.
        expanded = menuOpen && editable && menuLevel != null,
        target = menuTarget,
        current = menuLevel,
        onLevel = { level -> menuTarget?.let { callbacks.onStepLevel(it.sound, it.step, level) } },
        onDismiss = { menuOpen = false },
        modifier = modifier,
    ) {
    Layout(
        content = {
            for (row in rows) {
                for (step in 0 until grid.stepsPerBar) {
                    StepNode(row.sound, row.name, step, steps.code(row.sound, step), bar, bars, grid.stepsPerBar, editable, callbacks)
                }
            }
        },
        modifier = Modifier
            .testTag(PadsTestTags.STEPS)
            .then(keyboard)
            .onSecondaryClick(gestures) { at -> gestures.secondary(at.x, at.y)?.let(openMenu) }
            .drawBehind {
                val geometry = state.geometry ?: return@drawBehind
                val cells = state.cells
                // The second slice of a tap or a paint: the draw that shows it (contracts/perf-instrumentation.md).
                val armed = state.takeArmed()
                if (armed != null) {
                    PerfTrace.section(armed) { drawSteps(geometry, cells, steps, rows, grid, colors, metrics, numbers, numbered) }
                } else {
                    drawSteps(geometry, cells, steps, rows, grid, colors, metrics, numbers, numbered)
                }
                if (playing) {
                    PerfTrace.section(PerfSection.PADS_STEP_FRAME) {
                        telemetry.read(tick.longValue, snapshot)
                        if (snapshot.playing) {
                            val beats = timing.audibleBeats(snapshot)
                            val sounding = timing.stepAt(beats)
                            if (!sounding.isNone && sounding.bar == bar && sounding.step < grid.stepsPerBar) {
                                val pulse = if (reduceMotion) 0f else PadsPulse.at(timing.secondsIntoStep(beats))
                                drawSounding(geometry, cells, steps, rows, sounding.step, pulse, colors, metrics)
                            }
                        }
                    }
                }
                if (focused.value && ringRow >= 0) drawCursorRing(geometry, ringRow, cursorStep, scheme.primary, ringWidth.toPx(), metrics)
            }
            .pointerInput(gestures, openMenu, presses) {
                val slop = viewConfiguration.touchSlop
                val longPress = viewConfiguration.longPressTimeoutMillis
                // The pointers this field counts in [presses]: given back when they lift and when the handling ends.
                var down = 0
                try {
                    coroutineScope {
                        var forget: Job? = null
                        // Each pressed pointer's wait for the long press that opens a hit's menu.
                        val holds = mutableMapOf<Long, Job>()
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.count { it.pressed }
                                presses?.changed(down, pressed)
                                down = pressed
                                var shown = false
                                for (change in event.changes) {
                                    val touch = change.type != PointerType.Mouse
                                    val pointer = change.id.value
                                    when {
                                        change.changedToDownIgnoreConsumed() ->
                                            if (touch || event.buttons.isPrimaryPressed) {
                                                gestures.press(pointer, change.position.x, change.position.y, touch)
                                                holds.remove(pointer)?.cancel()
                                                holds[pointer] = launch {
                                                    delay(longPress)
                                                    gestures.held(pointer)?.let(openMenu)
                                                }
                                            }
                                        // A pointer the system takes away arrives as a lift that is already consumed.
                                        change.changedToUpIgnoreConsumed() -> {
                                            holds.remove(pointer)?.cancel()
                                            if (gestures.release(pointer, change.position.x, change.position.y, cancelled = change.isConsumed)) {
                                                change.consume()
                                                shown = true
                                            }
                                        }
                                        change.pressed ->
                                            if (gestures.move(pointer, change.position.x, change.position.y, slop)) {
                                                change.consume()
                                                shown = true
                                            }
                                    }
                                }
                                if (shown) {
                                    // What the session does not answer in this time was refused and is shown no longer.
                                    forget?.cancel()
                                    forget = launch {
                                        delay(OVERLAY_GRACE_MILLIS)
                                        state.forget()
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    presses?.changed(down, 0)
                }
            },
    ) { measurables, constraints ->
        val lines = rows.size * ((grid.stepsPerBar + columns - 1) / columns)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else (columns * metrics.minStep + (columns - 1) * beatGap).roundToInt().coerceAtLeast(constraints.minWidth)
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else (lines * metrics.minStep + (lines - 1).coerceAtLeast(0) * lineGap).roundToInt().coerceAtLeast(constraints.minHeight)
        val geometry = StepFieldGeometry(rows.size, grid.stepsPerBar, grid.stepsPerBeat, columns, width.toFloat(), height.toFloat(), gap, beatGap, lineGap)
        state.geometry = geometry
        val step = Constraints.fixed(geometry.stepWidth.roundToInt(), geometry.stepHeight.roundToInt())
        val placeables = measurables.map { it.measure(step) }
        layout(width, height) {
            placeables.forEachIndexed { index, placeable ->
                val at = index % grid.stepsPerBar
                placeable.place(geometry.left(at).roundToInt(), geometry.top(index / grid.stepsPerBar, at).roundToInt())
            }
        }
    }
    }
}

/** A step for assistive technology and for tests (contracts/pads-ui.md §9): it draws nothing and takes no pointer. */
@Composable
private fun StepNode(
    sound: DrumSound,
    soundName: String,
    step: Int,
    code: Int,
    bar: Int,
    bars: Int,
    stepsPerBar: Int,
    editable: Boolean,
    callbacks: PadsCallbacks,
) {
    val level = HitLevel.fromCode(code)
    val name = if (bars > 1) PadsCopy.stepNameInBar(soundName, bar + 1, step + 1, stepsPerBar) else PadsCopy.stepName(soundName, step + 1, stepsPerBar)
    Box(
        modifier = Modifier
            .testTag(PadsTestTags.step(sound, step))
            .semantics {
                role = Role.Switch
                contentDescription = name
                stateDescription = if (level != null) PadsCopy.stepOn(PadsCopy.levelName(level)) else PadsCopy.off
                toggleableState = if (level != null) ToggleableState.On else ToggleableState.Off
                if (editable) {
                    onClick {
                        callbacks.onStepTap(sound, step)
                        true
                    }
                    customActions = listOf(
                        CustomAccessibilityAction(PadsCopy.soft) { callbacks.onStepLevel(sound, step, HitLevel.Soft); true },
                        CustomAccessibilityAction(PadsCopy.normal) { callbacks.onStepLevel(sound, step, HitLevel.Normal); true },
                        CustomAccessibilityAction(PadsCopy.accent) { callbacks.onStepLevel(sound, step, HitLevel.Accent); true },
                        CustomAccessibilityAction(PadsCopy.remove) { callbacks.onStepLevel(sound, step, null); true },
                    )
                } else {
                    disabled()
                }
            },
    )
}

/** Every step of the field as it stands: ground, outline, number, hit. */
private fun DrawScope.drawSteps(
    geometry: StepFieldGeometry,
    cells: ByteArray,
    steps: BarSteps,
    rows: ImmutableList<SoundUi>,
    grid: StepGrid,
    colors: StepColors,
    metrics: StepMetrics,
    numbers: List<TextLayoutResult>,
    numbered: Boolean,
) {
    val size = Size(geometry.stepWidth, geometry.stepHeight)
    val radius = metrics.radius(geometry)
    val outlineSize = Size(size.width - metrics.outline, size.height - metrics.outline)
    for (row in rows.indices) {
        val sound = rows[row].sound
        for (step in 0 until grid.stepsPerBar) {
            val left = geometry.left(step)
            val top = geometry.top(row, step)
            val beat = step / grid.stepsPerBeat
            drawRoundRect(if (beat % 2 == 0) colors.ground else colors.groundAlternate, Offset(left, top), size, CornerRadius(radius))
            drawRoundRect(
                color = colors.outline,
                topLeft = Offset(left + metrics.outline / 2, top + metrics.outline / 2),
                size = outlineSize,
                cornerRadius = CornerRadius(radius - metrics.outline / 2),
                style = metrics.outlineStroke,
            )
            val code = StepFieldState.code(cells, steps, sound, step)
            if (code != 0) drawHit(left, top, geometry, code, colors.hit, colors.accentMark, metrics, radius)
            if (numbered && step % grid.stepsPerBeat == 0 && beat < numbers.size) {
                drawText(numbers[beat], topLeft = Offset(left + metrics.numberInset, top + metrics.numberInset))
            }
        }
    }
}

/** The keyboard's cursor on [step] of [row] while the field has focus: the focus ring, drawn inside the step's edge. */
private fun DrawScope.drawCursorRing(geometry: StepFieldGeometry, row: Int, step: Int, color: Color, width: Float, metrics: StepMetrics) {
    val radius = metrics.radius(geometry)
    drawRoundRect(
        color = color,
        topLeft = Offset(geometry.left(step) + width / 2, geometry.top(row, step) + width / 2),
        size = Size(geometry.stepWidth - width, geometry.stepHeight - width),
        cornerRadius = CornerRadius((radius - width / 2).coerceAtLeast(0f)),
        style = Stroke(width),
    )
}

/** The sounding step of every row: its hits pulse towards the pulse colour, and the step is outlined. */
private fun DrawScope.drawSounding(
    geometry: StepFieldGeometry,
    cells: ByteArray,
    steps: BarSteps,
    rows: ImmutableList<SoundUi>,
    step: Int,
    pulse: Float,
    colors: StepColors,
    metrics: StepMetrics,
) {
    val radius = metrics.radius(geometry)
    val left = geometry.left(step)
    val outlineSize = Size(geometry.stepWidth - metrics.sounding, geometry.stepHeight - metrics.sounding)
    for (row in rows.indices) {
        val top = geometry.top(row, step)
        if (pulse > 0f && rows[row].audible) {
            val code = StepFieldState.code(cells, steps, rows[row].sound, step)
            if (code != 0) drawHit(left, top, geometry, code, lerp(colors.hit, colors.pulse, pulse), colors.accentMark, metrics, radius)
        }
        drawRoundRect(
            color = colors.sounding,
            topLeft = Offset(left + metrics.sounding / 2, top + metrics.sounding / 2),
            size = outlineSize,
            cornerRadius = CornerRadius(radius - metrics.sounding / 2),
            style = metrics.soundingStroke,
        )
    }
}

/** A hit by its level (spec FR-040): a third, two thirds or the whole of the step from its foot, an Accent with its mark. */
private fun DrawScope.drawHit(left: Float, top: Float, geometry: StepFieldGeometry, code: Int, fill: Color, mark: Color, metrics: StepMetrics, radius: Float) {
    val inset = metrics.hitInset
    val width = geometry.stepWidth - 2 * inset
    val full = geometry.stepHeight - 2 * inset
    if (width <= 0f || full <= 0f) return
    val height = full * code / HitLevel.Accent.code
    drawRoundRect(
        color = fill,
        topLeft = Offset(left + inset, top + inset + full - height),
        size = Size(width, height),
        cornerRadius = CornerRadius(min((radius - inset).coerceAtLeast(0f), height / 2)),
    )
    if (code == HitLevel.Accent.code) {
        val markWidth = width * ACCENT_MARK_SHARE
        drawRoundRect(
            color = mark,
            topLeft = Offset(left + inset + (width - markWidth) / 2, top + inset + metrics.markInset),
            size = Size(markWidth, metrics.markHeight),
            cornerRadius = CornerRadius(metrics.markHeight / 2),
        )
    }
}

/** The share of a step's width an Accent's mark takes. */
private const val ACCENT_MARK_SHARE = 0.4f

/** How long the field shows a touch's result that the session has not answered: longer than any accepted edit takes. */
private const val OVERLAY_GRACE_MILLIS = 600L

/** The smallest step the field asks for where its parent sets no bounds (spec FR-032). */
internal val StepMinSize: Dp = 44.dp
