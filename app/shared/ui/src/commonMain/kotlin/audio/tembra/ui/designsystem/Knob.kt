package audio.tembra.ui.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.curve.rememberValueGlide
import audio.tembra.ui.platform.wheelDelta
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.session.liveFrame
import audio.tembra.ui.shortcuts.EffectShortcuts
import audio.tembra.ui.shortcuts.KeyInput
import audio.tembra.ui.shortcuts.LocalShortcutPlatform
import audio.tembra.ui.shortcuts.ShortcutCatalogue
import audio.tembra.ui.shortcuts.ShortcutDispatcher
import audio.tembra.ui.shortcuts.ShortcutScope
import audio.tembra.ui.shortcuts.ShortcutTargets
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The rotary control of every continuous setting (feature 013, spec FR-018, FR-043, FR-048, FR-064 to FR-066; research
 * R20; contracts/effects-ui.md "Knob"), grown from feature 012's pan knob on the model of [Fader]: the 40 dp dial whose
 * arc runs three quarters of a turn, lit from the [origin] to the pointer, over a 0…1 [travel].
 *
 * A vertical drag after the touch slop turns it (upward for more), from the origin to the end of the travel in
 * [KnobDefaults.DragDistance] ([KnobOrigin.reach]), keeps following off the dial and is consumed, so nothing scrolls
 * under it; the gesture ends with one [onSettled], also when the knob leaves the screen under the finger (FR-006). A
 * double tap returns to [home] and settles. The wheel moves one [step] per notch; Up and Right one step up, Down and
 * Left one step back, Page Up and Page Down one [page], Home to [home]: the knob consumes exactly these keys, and each
 * step ends with [onStepped]; a single one, an arrow or a notch, is told through [onSingleStep] first.
 *
 * While the knob is held the pointer stands where the finger is in that frame (FR-043). Any other change of [travel]
 * turns it there: at once when it is no more than a step away (a key, a notch, the value coming back from a drag) and
 * while [followsAtOnce] says that another control holds the same value (a plot's handle dragged beside it), through an
 * `Animatable` over the motion token's standard time otherwise (a double tap, a page, a preset, an undo), continuing
 * from the frame on screen when a new change interrupts it, and at once under reduce motion (FR-048). The pointer's
 * place is read in the draw phase only.
 *
 * When the setting's automation goes on ([followsCurve]; feature 015, spec FR-042, FR-057) the pointer goes to the
 * curve's value over that same time. With the project stopped the curve's value is a new [travel] and the turn above
 * is that glide; nothing is added to it. While the project plays the pointer is drawn from [live], which no turn
 * eases: what is left of the way from where the pointer stood is then laid over the source's place and taken out over
 * the standard time, so the pointer joins the moving curve without a jump, and a hand that turns the knob ends it.
 *
 * Hover shows the tooltip ([description]) and the hover layer and tints the dial, keyboard focus draws the `primary`
 * ring, both through [interactionSource]. Touches reach it within the platform's minimum touch target, which is wider
 * than 44 dp whatever size the caller draws it at. Semantics: [description] names it, [readout] is its state,
 * `progressBarRangeInfo` and `setProgress` work over the travel; a knob that is not [enabled] says so, takes no input
 * and still names itself under a pointer.
 */
@Composable
internal fun Knob(
    travel: Float,
    onTravel: (Float) -> Unit,
    onSettled: () -> Unit,
    description: String,
    readout: String,
    modifier: Modifier = Modifier,
    origin: KnobOrigin = KnobOrigin.Start,
    step: Float = KnobDefaults.Step,
    page: Float = KnobDefaults.Page,
    home: Float = origin.travel,
    /** What ends a key or wheel step: [onSettled], unless the caller closes a run of steps itself (spec FR-014). */
    onStepped: () -> Unit = onSettled,
    /**
     * Told when the step just reported through [onTravel] was a single one, an arrow key or a wheel notch, before
     * [onStepped]: whatever draws the value elsewhere shows such a step at once and lets a page or a return home glide
     * (spec FR-044). A step at the end of the travel reports nothing and tells nothing.
     */
    onSingleStep: () -> Unit = {},
    /**
     * Whether a change of [travel] from outside is shown at once, asked as it arrives: true while another control of
     * the same value is held (a handle of a plot that sets the same setting), so the pointer follows it frame by frame
     * instead of turning after it (spec FR-043).
     */
    followsAtOnce: () -> Boolean = { false },
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
    /** The animation section spanning a drag: a setting's `timeline.knobDrag`, the pan knob's `timeline.panTurn`. */
    section: PerfSection = PerfSection.TIMELINE_KNOB_DRAG,
    /**
     * The setting's place on the travel, 0…1, while the project plays and the setting follows a curve or is being
     * written (feature 015, spec FR-040; contracts/automation-ui.md §10); null at every other time. The caller
     * remembers it. The pointer then stands where the source says at each frame, read in the draw phase, so nothing
     * composes for it and it is not eased behind the sound; a finger that holds the knob still owns the pointer, and a
     * drag, a key and the wheel start from the value on show. Without a source the knob is what it was before.
     */
    live: LiveValue? = null,
    /**
     * Whether the setting follows its curve now (feature 015, spec FR-042; contracts/automation-ui.md §10): false while
     * its curve is switched off, null for a setting without a curve. When it turns from false to true while the knob
     * is on show, the automation has gone on and the pointer glides to the curve's value.
     */
    followsCurve: Boolean? = null,
) {
    val colors = TembraTheme.colors
    val spacing = TembraTheme.spacing
    val motion = TembraTheme.motion
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val target = travel.coerceIn(0f, 1f)
    val current by rememberUpdatedState(target)
    val currentOnTravel by rememberUpdatedState(onTravel)
    val currentOnSettled by rememberUpdatedState(onSettled)
    val currentOnStepped by rememberUpdatedState(onStepped)
    val currentOnSingleStep by rememberUpdatedState(onSingleStep)
    val currentFollowsAtOnce by rememberUpdatedState(followsAtOnce)
    val currentStep by rememberUpdatedState(step)
    val currentPage by rememberUpdatedState(page)
    val currentHome by rememberUpdatedState(home)
    // Where the pointer stands, read in the draw phase only: the finger writes it while it holds the knob, `turn` otherwise.
    val shown = remember { mutableFloatStateOf(target) }
    val turn = remember { Animatable(target) }
    val held = remember { mutableStateOf(false) }
    val currentLive by rememberUpdatedState(live)
    // No tick without a source: a knob that follows no curve asks for no frame and reads no frame in its draw phase.
    val frame = if (live != null) rememberFrameTick(active = true) else null
    // The travel last drawn from the source; not a number while none is. Plain: the draw phase writes it, the gestures read it.
    val drawn = remember { floatArrayOf(Float.NaN) }
    // The glide to the curve when the setting's automation goes on while a source draws the pointer; stopped, the turn
    // below takes the pointer to its new value, and a second glide over it would be one too many.
    val glide = if (followsCurve != null) {
        rememberValueGlide(
            follows = followsCurve,
            composed = target,
            glides = live != null,
            // Where the pointer stands: where the finger has it while it holds the knob, else where its source drew
            // it last, else where the turn has brought it.
            drawn = { drawn[0].let { if (held.value || it.isNaN()) shown.floatValue else it } },
        )
    } else {
        null
    }
    val currentGlide by rememberUpdatedState(glide)
    val dial = if (hovered && enabled) colors.surfaceContainerHighest else colors.surfaceContainerHigh
    val track = if (enabled) colors.outlineVariant else colors.outlineVariant.copy(alpha = DISABLED_ALPHA)
    val lit = if (enabled) colors.primary else colors.primary.copy(alpha = DISABLED_ALPHA)
    val pointer = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = DISABLED_ALPHA)
    val ringColor = colors.primary
    val ringWidth = spacing.focusRingWidth

    /** Reports [next] held inside the travel unless it is the value already shown; whether it was reported. */
    fun offer(next: Float): Boolean {
        val within = next.coerceIn(0f, 1f)
        if (within == current) return false
        // A hand has the pointer: a glide to the curve, which runs under a source alone, is over.
        currentGlide?.take(sourced = true)
        currentOnTravel(within)
        return true
    }

    /** Where the pointer is drawn: the source's travel at the last drawn frame while there is one, else the composed one. */
    fun onShow(): Float {
        val last = drawn[0]
        return if (currentLive != null && !last.isNaN()) last else current
    }

    /** A step by [delta] of the travel: [single] for an arrow key or a wheel notch, not for a page. */
    fun stepBy(delta: Float, single: Boolean) {
        val moved = offer(onShow() + delta)
        if (single && moved) currentOnSingleStep()
        currentOnStepped()
    }

    /** The finger's travel: on screen in this frame (FR-043), then reported. */
    fun follow(next: Float) {
        val within = next.coerceIn(0f, 1f)
        shown.floatValue = within
        offer(within)
    }

    /** Ends the gesture that holds the knob, once: the finger lifted, or the knob left under it (FR-006). */
    fun release() {
        if (!held.value) return
        held.value = false
        currentOnSettled()
    }

    DisposableEffect(held) {
        onDispose { release() }
    }

    // What the knob's keys do, as the target of the catalogue's `Effects` scope: one setting, which Up and Right raise
    // and Down and Left lower. Built once; it reads the latest step, page and home when a key arrives.
    val platform = LocalShortcutPlatform.current
    val keys = remember {
        object : EffectShortcuts {
            override fun step(dx: Int, dy: Int): Boolean = true.also { stepBy((dx + dy) * currentStep, single = true) }

            override fun page(direction: Int): Boolean = true.also { stepBy(direction * currentPage, single = false) }

            override fun home(): Boolean = true.also {
                offer(currentHome)
                currentOnStepped()
            }
        }
    }

    // The finger owns the pointer while the knob is held: the turn waits, and is cancelled if one was running.
    val turnTo = if (held.value) null else target
    val following = live != null
    LaunchedEffect(turnTo, following) {
        val to = turnTo ?: return@LaunchedEffect
        // A source that has just gone left the pointer where it was last drawn: the turn to the composed value starts there.
        val left = drawn[0]
        if (!following && !left.isNaN()) {
            drawn[0] = Float.NaN
            shown.floatValue = left
        }
        val from = shown.floatValue
        if (motion.reduceMotion || currentFollowsAtOnce() || abs(to - from) <= abs(step) * FOLLOWED_STEPS) {
            turn.snapTo(to)
        } else {
            // From the frame on screen: where the finger left the pointer, or where an interrupted turn had brought it.
            if (turn.value != from) turn.snapTo(from)
            turn.animateTo(to, tween(motion.standardDuration, easing = motion.standardEasing)) {
                if (!held.value) shown.floatValue = value
            }
        }
        if (!held.value) shown.floatValue = to
    }

    TembraTooltip(text = description, interactionSource = source) {
        Box(
            modifier = modifier
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                .focusIdentity(testTag)
                .hoverArea(hovered && enabled, KnobDefaults.Size / 2)
                .size(KnobDefaults.Size)
                // A disabled knob still reports hover, so it still names itself.
                .hoverable(source)
                .focusable(enabled = enabled, interactionSource = source)
                .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
                .drawWithCache {
                    val stroke = KnobDefaults.ArcStroke.toPx()
                    val radius = size.minDimension / 2 - stroke
                    val centre = Offset(size.width / 2, size.height / 2)
                    val arcTopLeft = Offset(centre.x - radius, centre.y - radius)
                    val arcSize = Size(radius * 2, radius * 2)
                    val arc = Stroke(stroke, cap = StrokeCap.Round)
                    val pointerStroke = KnobDefaults.PointerStroke.toPx()
                    val ring = ringWidth.toPx()
                    val ringStroke = Stroke(ring)
                    val originAngle = START_ANGLE + SWEEP * origin.travel
                    onDrawBehind {
                        // A knob that follows is measured as a lane's frame is: the source's read and the pointer's drawing (spec FR-040).
                        liveFrame(following = live != null && frame != null) {
                            drawCircle(dial, radius = radius - stroke, center = centre)
                            drawArc(track, START_ANGLE, SWEEP, useCenter = false, topLeft = arcTopLeft, size = arcSize, style = arc)
                            // With a source the pointer stands where it says at this frame: the frame's tick is read here, in the
                            // draw phase, so a frame redraws the knob and composes nothing. A finger on the knob owns the pointer.
                            val travelOnShow = if (live != null && frame != null && !held.value) {
                                val read = live.read(frame.longValue)
                                if (read.isNaN()) {
                                    shown.floatValue
                                } else {
                                    // What is left of a glide to the curve is laid over the source's place; at rest that is the place itself.
                                    val within = read.coerceIn(0f, 1f)
                                    val place = if (glide != null) glide.over(within) else within
                                    drawn[0] = place
                                    place
                                }
                            } else {
                                shown.floatValue
                            }
                            val pointerAngle = START_ANGLE + SWEEP * travelOnShow
                            if (pointerAngle != originAngle) {
                                drawArc(lit, minOf(originAngle, pointerAngle), abs(pointerAngle - originAngle), useCenter = false, topLeft = arcTopLeft, size = arcSize, style = arc)
                            }
                            val radians = pointerAngle * PI / 180.0
                            val x = cos(radians).toFloat()
                            val y = sin(radians).toFloat()
                            val inner = radius * POINTER_FROM
                            drawLine(
                                color = pointer,
                                start = Offset(centre.x + inner * x, centre.y + inner * y),
                                end = Offset(centre.x + radius * x, centre.y + radius * y),
                                strokeWidth = pointerStroke,
                                cap = StrokeCap.Round,
                            )
                            if (focused) drawCircle(ringColor, radius = size.minDimension / 2 - ring / 2, center = centre, style = ringStroke)
                        }
                    }
                }
                .then(
                    if (!enabled) {
                        Modifier
                    } else {
                        Modifier
                            .pointerInput(origin, section) {
                                val travelPerPx = origin.reach / KnobDefaults.DragDistance.toPx()
                                awaitEachGesture {
                                    // The tap detector below consumes the down; the drag still starts from it (the `Fader` pattern).
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    // A secondary press is its host's (a strip's or a card's menu at the pointer), never a turn of the knob.
                                    if (currentEvent.buttons.isSecondaryPressed) return@awaitEachGesture
                                    var startTravel = 0f
                                    var startY = 0f
                                    val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                                        change.consume()
                                        startTravel = onShow()
                                        startY = change.position.y - overSlop
                                        held.value = true
                                        follow(startTravel - overSlop * travelPerPx)
                                    } ?: return@awaitEachGesture
                                    try {
                                        PerfTrace.animation(section) {
                                            drag(start.id) { change ->
                                                change.consume()
                                                follow(startTravel - (change.position.y - startY) * travelPerPx)
                                            }
                                        }
                                    } finally {
                                        // Also when the gesture is cut short: the handler restarted, the knob disabled under the finger.
                                        release()
                                    }
                                }
                            }
                            // The three handlers below read the latest values through `rememberUpdatedState`: nothing restarts them.
                            .pointerInput(Unit) {
                                detectTapGestures(onDoubleTap = {
                                    offer(currentHome)
                                    currentOnSettled()
                                })
                            }
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val delta = event.wheelDelta()?.y ?: continue
                                        if (delta == 0f) continue
                                        stepBy(if (delta < 0) currentStep else -currentStep, single = true)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                            // The knob's keys are the catalogue's `Effects` scope, and the knob is their target (FR-065).
                            .onKeyEvent { event ->
                                val action = ShortcutCatalogue.match(KeyInput.of(event), ShortcutScope.Effects, platform) ?: return@onKeyEvent false
                                ShortcutDispatcher.dispatch(action, ShortcutTargets(effects = keys))
                            }
                    },
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = description
                    stateDescription = readout
                    progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f, 0)
                    if (enabled) {
                        setProgress { next ->
                            offer(next)
                            currentOnSettled()
                            true
                        }
                    } else {
                        disabled()
                    }
                },
        )
    }
}

/** The arc from the start of the travel (lower left) over the top to its end (lower right), in Compose's degrees. */
private const val START_ANGLE = 135f
private const val SWEEP = 270f
private const val POINTER_FROM = 0.45f

/** A change of the travel within this many steps of the pointer is followed at once; half a step absorbs rounding. */
private const val FOLLOWED_STEPS = 1.5f

/** The opacity of a disabled knob's arc and pointer: Material's disabled content. */
private const val DISABLED_ALPHA = 0.38f
