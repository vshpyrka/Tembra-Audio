package audio.tembra.ui.pads

import audio.tembra.core.drums.HitLevel
import audio.tembra.engine.perf.PerfSection
import kotlin.math.abs
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * What a pointer does on the step field (feature 014, contracts/pads-ui.md §6.2, §6.3; spec FR-037 to FR-039, FR-041,
 * FR-042), told as a press, moves and a lift of each pointer by itself. In the Steps [mode]:
 *
 * - a press and a lift on one step is a tap: an empty step gains a Normal hit, a hit is removed;
 * - a press that moves along the row paints it: empty steps gain Normal hits when the first step was empty, hits are
 *   removed when it held one. The group of one undo step opens with the first painting pointer and closes when the
 *   last one lifts or is taken away, and a tap made meanwhile is reported as a painted step, so it joins the group;
 * - a touch that moves across the rows first is left to whatever scrolls them, unless the field paints in any
 *   direction ([paintAnyDirection]: the focus form, where every line is the same sound).
 *
 * In the Level mode a tap on a hit gives it its next level and a tap on an empty step is nothing; nothing is painted,
 * so a pointer that leaves the slop, a mouse's too, is left to whatever scrolls. In either mode a press held on a hit
 * ([held]) and a secondary click on one ([secondary]) ask for that hit's level menu and change nothing themselves.
 *
 * Every change is shown at once through the field's overlay and, for a touch, felt as one tick. Plain and free of
 * Compose's pointer types, so the field's `pointerInput` only translates events.
 */
internal class StepFieldGestures(private val state: StepFieldState, private val haptics: StepHaptics) {
    // What the last composition holds, written in a side effect: a pointer event always meets the screen's own state.
    var steps: BarSteps = BarSteps.empty(0)
    var rows: ImmutableList<SoundUi> = persistentListOf()
    var callbacks: PadsCallbacks = PadsCallbacks()
    var editable: Boolean = true
    var paintAnyDirection: Boolean = true
    var mode: PadsMode = PadsMode.Steps

    fun press(pointer: Long, x: Float, y: Float, touch: Boolean) {
        if (!editable) return
        val place = state.geometry?.at(x, y) ?: return
        if (place == StepFieldGeometry.NONE) return
        val row = StepFieldGeometry.rowOf(place)
        val step = StepFieldGeometry.stepOf(place)
        val sound = rows.getOrNull(row)?.sound ?: return
        state.strokes += StepStroke(pointer, row, step, adding = state.code(steps, sound, step) == 0, startX = x, startY = y, touch = touch)
    }

    /** True when the move belongs to a paint, which no one else may read as a scroll. */
    fun move(pointer: Long, x: Float, y: Float, slop: Float): Boolean {
        val stroke = state.stroke(pointer) ?: return false
        if (stroke.abandoned) return false
        val geometry = state.geometry ?: return false
        if (!stroke.painting) {
            val dx = abs(x - stroke.startX)
            val dy = abs(y - stroke.startY)
            val paints = when (mode) {
                // Nothing is painted here: beyond the slop the press is a drag, which is whatever scrolls' own.
                PadsMode.Level -> {
                    if (dx > slop || dy > slop) stroke.abandoned = true
                    false
                }
                PadsMode.Steps -> when {
                    // A mouse paints at once; a finger must first leave the slop.
                    stroke.touch && dx <= slop && dy <= slop -> false
                    !stroke.touch && dx == 0f && dy == 0f -> false
                    stroke.touch && dy > dx && !paintAnyDirection -> {
                        stroke.abandoned = true
                        false
                    }
                    else -> true
                }
            }
            if (!paints) return false
            begin(stroke)
        }
        val reached = geometry.stepInRow(stroke.row, x, y)
        if (reached != stroke.lastStep) {
            // A fast move along one line passes over the steps between; a move to another line reaches only its step.
            if (geometry.line(reached) == geometry.line(stroke.lastStep)) {
                val direction = if (reached > stroke.lastStep) 1 else -1
                var step = stroke.lastStep + direction
                while (step != reached + direction) {
                    paint(stroke, step)
                    step += direction
                }
            } else {
                paint(stroke, reached)
            }
            stroke.lastStep = reached
        }
        return true
    }

    /**
     * The press of [pointer] has lasted a long press's time. On a hit that it neither painted from nor left, this asks
     * for the hit's level menu, at the place of the press: the press is then no tap and paints nothing, and the menu
     * is asked for once. Null where there is no menu to open: an empty step, which stays a tap, a paint under way, a
     * press given up, a pointer that is gone, a field that takes no edit.
     */
    fun held(pointer: Long): StepMenuTarget? {
        val stroke = state.stroke(pointer) ?: return null
        if (stroke.painting || stroke.abandoned || !editable) return null
        val sound = rows.getOrNull(stroke.row)?.sound ?: return null
        if (state.code(steps, sound, stroke.firstStep) == 0) return null
        stroke.abandoned = true
        return StepMenuTarget(sound, stroke.firstStep, stroke.startX, stroke.startY, stroke.touch)
    }

    /** A secondary click at ([x], [y]): the hit under it, for its level menu at the pointer; null where there is none or the field takes no edit. */
    fun secondary(x: Float, y: Float): StepMenuTarget? {
        if (!editable) return null
        val place = state.geometry?.at(x, y) ?: return null
        if (place == StepFieldGeometry.NONE) return null
        val step = StepFieldGeometry.stepOf(place)
        val sound = rows.getOrNull(StepFieldGeometry.rowOf(place))?.sound ?: return null
        if (state.code(steps, sound, step) == 0) return null
        return StepMenuTarget(sound, step, x, y, touch = false)
    }

    /**
     * The pointer lifted, or the system took it away ([cancelled]). A paint ends either way and keeps what it changed;
     * a press that never moved is a tap unless it was taken away. True when a tap changed a step.
     */
    fun release(pointer: Long, x: Float, y: Float, cancelled: Boolean): Boolean {
        val stroke = state.stroke(pointer) ?: return false
        state.strokes -= stroke
        if (stroke.painting) {
            end()
            return false
        }
        if (cancelled || stroke.abandoned || !editable) return false
        val place = state.geometry?.at(x, y) ?: return false
        if (place != StepFieldGeometry.place(stroke.row, stroke.firstStep)) return false
        val sound = rows.getOrNull(stroke.row)?.sound ?: return false
        // From what the step shows, which a tap just before this one may have changed ahead of the session's answer.
        val now = HitLevel.fromCode(state.code(steps, sound, stroke.firstStep))
        val next = when (mode) {
            PadsMode.Steps -> if (now == null) HitLevel.Normal else null
            PadsMode.Level -> now?.next() ?: return false // an empty step stays empty (FR-039)
        }
        state.show(sound, stroke.firstStep, next?.code ?: 0, PerfSection.PADS_STEP_TOGGLE)
        if (stroke.touch) haptics.tick()
        if (state.painters > 0) {
            // While another finger paints, the tap is a step of that paint: one undo step for all of it (FR-038).
            callbacks.onPaint(sound, stroke.firstStep, next, now == null)
        } else {
            callbacks.onStepTap(sound, stroke.firstStep)
        }
        return true
    }

    /** The field leaves the screen: a paint under way ends, so its group does not stay open. */
    fun dispose() {
        val painting = state.painters > 0
        state.strokes.clear()
        state.painters = 0
        if (painting) callbacks.onPaintEnd()
    }

    private fun begin(stroke: StepStroke) {
        stroke.painting = true
        if (state.painters == 0) callbacks.onPaintStart()
        state.painters++
        paint(stroke, stroke.firstStep)
    }

    private fun end() {
        state.painters--
        if (state.painters == 0) callbacks.onPaintEnd()
    }

    private fun paint(stroke: StepStroke, step: Int) {
        val sound = rows.getOrNull(stroke.row)?.sound ?: return
        val empty = state.code(steps, sound, step) == 0
        if (stroke.adding != empty) return
        state.show(sound, step, if (stroke.adding) HitLevel.Normal.code else 0, PerfSection.PADS_STEP_PAINT)
        if (stroke.touch) haptics.tick()
        // A paint is heard once, for the first step it adds; a removal never (FR-041).
        val audition = stroke.adding && !stroke.auditioned
        if (audition) stroke.auditioned = true
        callbacks.onPaint(sound, step, if (stroke.adding) HitLevel.Normal else null, audition)
    }
}
