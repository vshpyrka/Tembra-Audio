package audio.tembra.ui.curve

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import audio.tembra.ui.session.ComposedLiveValue
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraMotion
import audio.tembra.ui.theme.TembraTheme

/**
 * The glide of one control's handle to its curve (feature 015, spec FR-042, FR-057; contracts/automation-ui.md §10):
 * when a setting's automation goes on, its fader, slider or knob travels from where it stands to the curve's value
 * over the motion token's standard time with its standard easing, and is there at once under reduce motion. The
 * toolkit's [CurveGlide] travels between two frames of a plot and prepares a morph for each of their curves; this is
 * the same journey for a single place, in whatever the control draws its handle by: a share of its throw or of its
 * travel, or its value.
 *
 * **What glides is the difference.** [over] is given the place of the control's value now and gives back that place
 * with what is left of the way laid over it. The value may so be a source that moves while the project plays: the
 * handle joins it without a jump and never arrives at a place the curve has left. At rest [over] gives the place
 * itself, so a control draws through it at all times.
 *
 * **Only automation going on glides.** The control says with each composition whether its setting follows its curve;
 * a glide sets out when that turns from false to true while the control is on show. A hand's move, an undo, a preset,
 * the playhead moved while stopped and automation going off are each shown as they were before.
 *
 * **A hand ends it** ([take]). Under a source the handle is the source's at once, which then says what the hand set.
 * Without one the handle holds its place until the hand's value has come through composition, so that it never shows
 * the curve's value in between, and no longer than the glide would have lasted.
 *
 * `compose-animations`: an `Animatable` in an effect, because the glide is interrupted by a hand and laid over a value
 * that moves. `compose-performance`: [over] reads the glide's progress, snapshot state, so it belongs in a draw or
 * layer block, which a glide then invalidates each frame without composing anything; it allocates nothing. One for
 * each control ([rememberValueGlide]), used from the main thread only; a control that leaves the composition during a
 * glide cancels the effect and leaves nothing running.
 */
internal class ValueGlide(follows: Boolean) {

    /** The share of the difference still on show: 1 as a glide sets out, 0 at rest. Written by the glide's frames, read by [over]. */
    private val toGo = mutableFloatStateOf(0f)

    /** True from the composition after which a glide sets out until it is over: all of a glide that a composition reads ([shows]). */
    private val onItsWay = mutableStateOf(false)

    /** What the composition applied last said of the setting, and how many glides have set out since the control came on show. */
    private var seen = follows
    private var begun = 0

    /** A glide is on its way; and a hand has reported a value under it that the control has yet to show. */
    private var running = false
    private var taken = false

    /** Where the glide sets out from, until [over] has taken its difference to the value of its first frame; then not a number. */
    private var from = Float.NaN
    private var difference = 0f

    /** The place [over] gave last, at rest as on the way: where the handle stands for a control that draws through it. And the place composed last. */
    private var given = Float.NaN
    private var composed = Float.NaN

    /**
     * Where the handle stands while a glide is on its way, as of the frame drawn last; not a number at rest. What a
     * hand takes the handle from under a glide (contracts/automation-ui.md §10, "a drag starts from the value on show").
     */
    val place: Float get() = if (running) given else Float.NaN

    /**
     * For a control that asks with its frame's time ([over] with a time): the time asked for last, and where the
     * handle had been left in the frame before it.
     */
    private var timed = false
    private var askedAt = 0L
    private var stoodBefore = Float.NaN

    /**
     * Where the handle stood in the frame drawn last; not a number when [over] was never asked or the handle is placed
     * by other means. Read in composition and handed to [update].
     *
     * A control that asks [over] where it draws was asked last for that frame. One that asks in a layer's block (a
     * slider's handle) is asked again before the next frame is composed, as soon as the frame's time is written, and
     * once more while the composition is applied: both with the value of the frame to come, which a source says from
     * the moment its setting follows the curve. Such a control asks with the frame's time, and the place kept for it
     * is the one of the frame before.
     */
    val stands: Float get() = if (timed) stoodBefore else given

    /**
     * True in a frame that shows the handle on its way. It reads the glide's progress as [over] does, so it is asked
     * where the handle is drawn or placed: such a frame is measured as a frame of a control that follows its curve.
     */
    val gliding: Boolean get() = toGo.floatValue > 0f

    /**
     * In composition: the key of the effect that runs the glide ([run]). The number of the latest glide, the one that
     * sets out with this composition counted, while the setting follows its curve, and 0 while it does not: the key
     * changes when a glide sets out, and when the automation goes off, which stops a glide that is still running.
     */
    fun number(follows: Boolean, glides: Boolean, motion: TembraMotion): Int = when {
        !follows -> 0
        setsOut(follows, glides, motion) -> begun + 1
        else -> begun
    }

    /**
     * In composition: true while a glide is on its way or sets out with this composition. For a control whose handle
     * only a source moves ([rememberGlidingSource]); a control that draws its handle itself asks [over] alone.
     */
    fun shows(follows: Boolean, motion: TembraMotion): Boolean {
        // Read whatever the answer: the control composes once more when the glide is over.
        val now = onItsWay.value
        return now || setsOut(follows, glides = true, motion)
    }

    /** Automation goes on with this composition, and its control glides: [seen] is the composition's before it. */
    private fun setsOut(follows: Boolean, glides: Boolean, motion: TembraMotion): Boolean = follows && !seen && glides && !motion.reduceMotion

    /**
     * Takes this composition's account of the control, after it is applied and before the control is laid out and
     * drawn: whether its setting [follows] its curve, the place it has [composed], and where its handle stands if the
     * control knows that better than this ([drawn]; not a number otherwise). A glide that sets out starts where the
     * handle stands: at the place the control names, else at the one [over] gave last before this composition
     * ([stood], which is [stands] as the composition read it), else at the place composed before. The handle so never
     * shows the curve's value before it glides there.
     */
    fun update(follows: Boolean, glides: Boolean, motion: TembraMotion, composed: Float, drawn: Float, stood: Float) {
        val before = this.composed
        this.composed = composed
        val setsOut = setsOut(follows, glides, motion)
        seen = follows
        when {
            setsOut -> {
                begun++
                val start = when {
                    !drawn.isNaN() -> drawn
                    !stood.isNaN() -> stood
                    else -> before
                }
                if (start.isNaN()) {
                    rest()
                } else {
                    from = start
                    given = start
                    taken = false
                    running = true
                    toGo.floatValue = 1f
                    onItsWay.value = true
                }
            }
            // Automation went off, or is off: the control stays where its value is.
            !follows -> rest()
            // The value a hand reported under the glide has come through composition: the handle is the hand's.
            taken && composed != before -> rest()
        }
    }

    /**
     * Runs the glide of [number] over the standard time; returns when it has arrived or was ended. The control's
     * effect, started anew for each glide; nothing has set out when the control comes on show or its automation is off
     * (number 0).
     */
    suspend fun run(number: Int, motion: TembraMotion) {
        if (number == 0) return
        try {
            Animatable(0f).animateTo(1f, tween(motion.standardDuration, easing = motion.standardEasing)) {
                if (begun == number && running && !taken) toGo.floatValue = 1f - value
            }
        } finally {
            // Arrived, or cut short: nothing of this glide stays on show. A later glide is left alone.
            if (begun == number) rest()
        }
    }

    /**
     * The place to draw the handle at for a control whose value now lies at [target]: [target] itself at rest, and
     * during a glide what is left of the way laid over it. Not a number stays one (a source with nothing to say).
     * Read it where the handle is drawn or placed.
     */
    fun over(target: Float): Float {
        val share = toGo.floatValue
        if (share <= 0f || target.isNaN()) {
            given = target
            return target
        }
        if (!from.isNaN()) {
            difference = from - target
            from = Float.NaN
        }
        val place = target + difference * share
        given = place
        return place
    }

    /**
     * [over] for a control that asks where state is written and not where it draws (a layer's block), with the time of
     * the frame it asks for: the first answer of a new frame keeps where the handle was left in the frame before
     * ([stands]).
     */
    fun over(target: Float, frameNanos: Long): Float {
        if (!timed || frameNanos != askedAt) {
            stoodBefore = given
            askedAt = frameNanos
            timed = true
        }
        return over(target)
    }

    /**
     * A hand has reported a value under the glide. [sourced] while the control draws from a source, which says the
     * hand's value from its next frame on: the glide is over. Without a source the handle holds its place until that
     * value is composed ([update]), or until the glide's time is over.
     */
    fun take(sourced: Boolean) {
        if (!running) return
        if (sourced) rest() else taken = true
    }

    /** The handle is no longer placed through [over] (a slider that Material places again): what [over] gave last says nothing of where it stands. */
    fun forget() {
        given = Float.NaN
        stoodBefore = Float.NaN
        timed = false
    }

    private fun rest() {
        if (!running) return
        running = false
        taken = false
        from = Float.NaN
        toGo.floatValue = 0f
        onItsWay.value = false
    }
}

/**
 * The [ValueGlide] of one control of a setting that has a curve (spec FR-042): [follows] says whether the setting
 * follows it now, and the control glides when that turns from false to true. [composed] is the place the control has
 * composed, in what it draws its handle by. [drawn] names where the handle stands, asked after the composition, for a
 * control that does not draw it through [ValueGlide.over] at all times; not a number otherwise. [glides] is false
 * where the control shows this change of its value by means of its own (a knob's turn to a composed value).
 *
 * `compose-state-and-effects`: the account is taken in a `SideEffect`, after the composition and before the frame is
 * drawn, as a plot takes its settings, and the glide runs in an effect keyed by its number, so that nothing restarts
 * it but the next glide and nothing but the automation going off stops it.
 */
@Composable
internal fun rememberValueGlide(
    follows: Boolean,
    composed: Float,
    glides: Boolean = true,
    drawn: () -> Float = NoPlace,
): ValueGlide {
    val motion = TembraTheme.motion
    val glide = remember { ValueGlide(follows) }
    val number = glide.number(follows, glides, motion)
    // Where the handle stood in the frame drawn last: read here, before this composition is applied and its layers asked.
    val stood = glide.stands
    SideEffect { glide.update(follows, glides, motion, composed, drawn(), stood) }
    LaunchedEffect(glide, number) { glide.run(number, motion) }
    return glide
}

/**
 * The source to give a control whose handle only a source moves (a slider, whose handle its layout places at the
 * composed value), called after [rememberValueGlide] for the same control: a source that says [live]'s value with
 * what is left of [glide] laid over it while there is a [live], the same source over the [composed] value for the time
 * of a glide without one, and none at every other time. The control so glides by the means it follows a curve with,
 * keeps one source from the glide's first frame to the last frame it plays, and asks for no frame once it stands.
 */
@Composable
internal fun rememberGlidingSource(glide: ValueGlide, follows: Boolean, live: LiveValue?, composed: Float): LiveValue? {
    val motion = TembraTheme.motion
    val source = remember(glide) { GlidingSource(glide) }
    val moves = glide.shows(follows, motion) || live != null
    // After the glide's own account of this composition, which so still finds where the source left the handle.
    SideEffect {
        source.live = live
        source.composed = composed
        source.wrote()
        if (!moves) glide.forget()
    }
    return if (moves) source else null
}

/**
 * The gliding value as a source: plain fields, written after each composition and read where the handle is placed.
 * [written] counts those writes in snapshot state, so that a handle's layer that was asked before the composition's
 * effects ran is asked again for the same frame, and is then told what the glide has made of it.
 */
private class GlidingSource(private val glide: ValueGlide) : ComposedLiveValue {
    var live: LiveValue? = null
    var composed = Float.NaN
    private val writes = mutableIntStateOf(0)
    override val written: Int get() = writes.intValue

    /** A composition has written [live] and [composed]. */
    fun wrote() {
        writes.intValue++
    }

    override fun read(frameNanos: Long): Float {
        val source = live
        val read = if (source != null) source.read(frameNanos) else Float.NaN
        // A source with nothing to say leaves the handle at the composed value: said as it is at rest, glided to on the way.
        return glide.over(if (read.isNaN() && glide.gliding) composed else read, frameNanos)
    }
}

private val NoPlace: () -> Float = { Float.NaN }
