package audio.tembra.ui.effects

import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.EffectSetting
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.core.effects.plot.PlotHandle
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.curve.CurveGlide
import audio.tembra.ui.curve.HandlePlaces
import audio.tembra.ui.session.LiveSettings
import audio.tembra.ui.theme.TembraMotion
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentSetOf
import kotlin.math.abs
import kotlin.math.max

/**
 * What one plot keeps between its frames, and what its handles and pointers do to the effect (feature 013,
 * contracts/effects-ui.md "Gestures", "Keyboard"; spec FR-020, FR-027, FR-043 to FR-046, FR-048; research R4): the canvas
 * it draws with, the glide whose frame it draws, its inputs as of the last composition, and the edits it asks the rack
 * for.
 *
 * **Showing.** [update] runs after each composition, before the plot is laid out and drawn. New settings are shown at
 * once while a control of the card or one of the plot's own handles is held, after a single key or wheel step of the
 * plot's own or of one of the card's knobs, and under reduce motion; otherwise they glide from the frame on screen
 * ([glideIfWaiting], which the plot runs in an effect). A plot's first settings are drawn in from the effect's plain
 * shape (FR-045).
 *
 * **What is shown and what is edited** (feature 015, spec FR-040; contracts/automation-ui.md §10). The picture is of
 * the settings on show, `EffectUi.shown`: the stored ones, with the value its curve has at the playhead for a knob that
 * follows one. An edit is built from the stored settings alone, and what the plot asked for is known again by them:
 * what a curve says at the playhead is not what a hand set. While the plot has a source of the settings as they sound,
 * the frame on screen is filled from it at each frame ([PlotGlide]) and nothing composed glides; when the source goes,
 * the picture returns to the composed one from the frame it drew last.
 *
 * **Editing.** A handle's drag, step, page and return home, a pinch and the wheel each make new settings from the latest
 * ones through the plot mathematics and hand them to the rack: a continuous change through `onAdjust`, closed by
 * `onSettled` (a gesture) or `onStepSettled` (a key or a notch), a jump through `onChoose`. The plot remembers what it
 * asked for until the rack answers, so that the answer is shown the way the edit calls for and the next edit builds on
 * it.
 *
 * Plain fields, not snapshot state, but for [hover]: the plot writes them from its effects and its pointer input and
 * reads them while it is laid out and drawn, all on the main thread; what redraws the plot is the glide.
 */
internal class PlotState(motion: TembraMotion) {
    val canvas = PlotCanvas()
    val glide = PlotGlide(motion)

    /** Where a pointer hovers over the plot, in the plot's own pixels; unspecified while none does. Read by the hover readout alone. */
    var hover by mutableStateOf(Offset.Unspecified)
        private set

    private var effect: EffectUi? = null
    private var callbacks = RackCallbacks.None
    private var tempo = Tempo.Default
    private var signature = TimeSignature.Default
    private var cardHeld: () -> Boolean = { false }
    private var cardStepped: (EffectSettings) -> Boolean = { false }

    /** The frame of the settings last shown: scratch, filled in place, and the settings and project it was filled for. */
    private val target = PlotFrame()
    private var shown: EffectSettings? = null

    /** The stored settings as of the picture last shown: what the rack's answer to the plot's own edit is known by. */
    private var shownStored: EffectSettings? = null
    private var shownTempo = Tempo.Default
    private var shownSignature = TimeSignature.Default
    private var glideWaits = false

    /** What the plot last asked the rack for and has not seen come back, and whether that change is a jump. */
    private var asked: EffectSettings? = null
    private var askedJumps = false
    private var dragging = false

    /** True while a gesture of the plot's own holds a handle: a drag, a press, a pinch. A key's step is over when it is made. */
    private val busy: Boolean get() = dragging || holds > 0

    /** The handles a finger is on, by their place among the plot's handles, and how many holds there are with a pinch. */
    private val pressed = BooleanArray(PlotFrame.MAX_POINTS)
    private var holds = 0

    /** What the drag of each handle set out from: the settings when it was taken and the height it stood at; null between drags. */
    private val taken = arrayOfNulls<EffectSettings>(PlotFrame.MAX_POINTS)
    private val takenY = FloatArray(PlotFrame.MAX_POINTS)

    /** A return home is an undo step by itself: the settle that follows it closes nothing. */
    private var wentHome = false
    private var pinchBand = NO_BAND
    private var pinchWidth = 0f
    private var pinchFlipped = false
    private var pinchAdjusted = false

    /** The settings an edit that names no setting of its own starts from: what the plot last asked for, or the stored ones. */
    private val latest: EffectSettings? get() = asked ?: effect?.settings

    /**
     * The settings an edit of [first] and [second] starts from (feature 015, spec FR-041; contracts/automation-ui.md
     * §10, "a drag starts from the value on show"): what the plot last asked for and has not seen answered; else the
     * stored settings with those two as they stand on show, in the playing frame while a source is followed and in the
     * composed picture at every other time. A hand so takes a handle from where it is seen, as a knob's step does, and
     * no other setting's curve value is carried into the document.
     */
    private fun onShow(first: EffectSetting?, second: EffectSetting? = null): EffectSettings? {
        asked?.let { return it }
        val effect = effect ?: return null
        val stored = effect.settings
        val seen = glide.sounding() ?: effect.shown
        if (seen === stored) return stored
        var from = stored
        if (first != null) from = first.withValue(from, first.valueIn(seen))
        if (second != null) from = second.withValue(from, second.valueIn(seen))
        return from
    }

    /** As [onShow], for the one or two settings [handle] moves. */
    private fun from(handle: PlotHandle): EffectSettings? = onShow(handle.horizontal, handle.vertical)

    /**
     * Takes this composition's inputs and makes the effect's settings on show the picture. [held] answers whether a
     * control of the card is held, [stepped] whether the stored settings it is asked about are what a single key or
     * wheel step of one of the card's knobs asked for. [live] is the source of the settings as they sound and [tick]
     * the frame's time it is read at, both null while the picture comes through composition alone.
     */
    fun update(
        effect: EffectUi,
        callbacks: RackCallbacks,
        tempo: Tempo,
        signature: TimeSignature,
        held: () -> Boolean,
        stepped: (EffectSettings) -> Boolean,
        motion: TembraMotion,
        live: LiveSettings?,
        tick: LongState?,
    ) {
        this.effect = effect
        this.callbacks = callbacks
        this.tempo = tempo
        this.signature = signature
        cardHeld = held
        cardStepped = stepped
        glide.motion = motion
        val left = glide.follow(live, tick, effect.settings, tempo, signature)
        show(effect.shown, effect.settings, left)
    }

    /** Runs the glide [update] left waiting, inside the `timeline.curveGlide` animation section; returns when it has arrived. */
    suspend fun glideIfWaiting() {
        if (!glideWaits) return
        glideWaits = false
        PerfTrace.animation(PerfSection.TIMELINE_CURVE_GLIDE) { glide.glideTo(target) }
    }

    /** Where the handle or mark at [index] of the frame on screen stands, in the plot's unit square. Read while the plot is placed and drawn. */
    fun pointAt(index: Int): Offset {
        val frame = glide.frame()
        return Offset(frame.pointX(index), frame.pointY(index))
    }

    /** The same place in the plot's own pixels. */
    fun pixelAt(index: Int): Offset {
        val frame = glide.frame()
        return Offset(canvas.transform.pixelX(frame.pointX(index)), canvas.transform.pixelY(frame.pointY(index)))
    }

    /**
     * Where the plot's handles stand on the frame on screen, all but the one at [own]: what a readout by that handle
     * keeps clear of (spec SC-010). An [own] that is no handle's place leaves none out, for a readout by a pointer. Read
     * while the readout is placed; it answers from the glide's frame and allocates nothing.
     */
    fun handlesBut(own: Int): HandlePlaces = object : HandlePlaces {
        override val count: Int
            get() {
                val all = glide.frame().handleCount
                return if (own in 0 until all) all - 1 else all
            }

        override fun x(index: Int): Float = glide.frame().pointX(placeOf(index))

        override fun y(index: Int): Float = glide.frame().pointY(placeOf(index))

        /** The place among all the handles of the one at [index] among the others. */
        private fun placeOf(index: Int): Int = if (own in 0..index) index + 1 else index
    }

    /**
     * [handle], the one at [index] of the plot's handles, was dragged to ([x], [y]) of the unit square. The first report
     * of a drag also notes what the drag set out from, until [settle]: the settings then and the height the handle
     * stood at on screen, which a handle that reads the finger's travel counts from (the distortion's).
     */
    fun drag(handle: PlotHandle, index: Int, x: Float, y: Float) {
        val from = from(handle) ?: return
        dragging = true
        val pressed = taken[index] ?: from.also {
            taken[index] = it
            takenY[index] = glide.frame().pointY(index)
        }
        val next = from.dragged(handle, x, y, signature, pressed, takenY[index])
        if (next != from) adjust(from, next, jumps = false)
    }

    /** A gesture on the handle at [index] ended: a drag was released, a double tap done, a value set by a screen reader. */
    fun settle(index: Int) {
        dragging = false
        taken[index] = null
        if (wentHome) {
            wentHome = false
            return
        }
        callbacks.onSettled()
    }

    /** One step of an arrow key or a wheel notch on [handle]: shown at once (spec FR-044). */
    fun step(handle: PlotHandle, dx: Int, dy: Int) {
        val from = from(handle) ?: return
        val next = from.stepped(handle, dx, dy)
        if (next != from) adjust(from, next, jumps = false)
    }

    /** One page on [handle], up for a positive [direction]: along its height where it has one, otherwise along its width. A jump: it glides. */
    fun page(handle: PlotHandle, direction: Int) {
        val from = from(handle) ?: return
        val next = if (handle.vertical != null) from.paged(handle, 0, direction) else from.paged(handle, direction, 0)
        if (next != from) adjust(from, next, jumps = true)
    }

    /** A key or wheel step on a handle ended. */
    fun stepped() {
        if (wentHome) {
            wentHome = false
            return
        }
        callbacks.onStepSettled()
    }

    /**
     * [handle]'s settings return to their defaults, an equaliser's node to 0 dB: one undo step, which glides. The step
     * names the handle's settings that it moved from where they were seen, so that one its curve held is handed over
     * also where the stored value was the default already (feature 015, spec FR-041; contracts/document-and-session.md
     * §5 rule 7).
     */
    fun home(handle: PlotHandle) {
        wentHome = true
        val id = effect?.id ?: return
        val from = from(handle) ?: return
        val next = from.homed(handle)
        if (next == from) return
        asked = next
        askedJumps = true
        callbacks.onHome(id, next, movedBetween(from, next))
    }

    /** A finger came down on the handle at [index]. */
    fun press(index: Int) {
        if (index !in pressed.indices || pressed[index]) return
        pressed[index] = true
        hold()
    }

    /** The handle at [index] was let go, or left under the finger; nothing happens for one that was not pressed. */
    fun letGo(index: Int) {
        if (index !in pressed.indices || !pressed[index]) return
        pressed[index] = false
        release()
    }

    /** The equaliser's band [band] is the one its node was pressed for. */
    fun select(band: Int) {
        val effect = effect ?: return
        if (effect.selectedBand != band) callbacks.onSelectBand(effect.id, band)
    }

    /** The handle whose touch box, [reach] pixels to each side of its point, holds [position]; the nearest of several, -1 for none. */
    fun handleAt(position: Offset, reach: Float): Int {
        val frame = glide.frame()
        val plot = canvas.transform
        var nearest = NO_BAND
        var least = Float.MAX_VALUE
        for (index in 0 until frame.handleCount) {
            val dx = abs(plot.pixelX(frame.pointX(index)) - position.x)
            val dy = abs(plot.pixelY(frame.pointY(index)) - position.y)
            if (dx > reach || dy > reach) continue
            val distance = dx * dx + dy * dy
            if (distance < least) {
                least = distance
                nearest = index
            }
        }
        return nearest
    }

    /** A pointer hovers at [position] of the plot, or no longer does. */
    fun hoverAt(position: Offset) {
        hover = position
    }

    /**
     * What a pointer hovering over the plot of [settings] reads (spec FR-046): the values at its place inside the unit
     * square. Null where none hovers there, and over a handle, which names itself.
     */
    fun hoverText(settings: EffectSettings, reach: Float): String? {
        val at = hover
        if (!at.isSpecified) return null
        val x = canvas.transform.unitX(at.x)
        val y = canvas.transform.unitY(at.y)
        if (x < 0f || x > 1f || y < 0f || y > 1f) return null
        // Where the handles stand is the glide's to say, frame by frame: asked here without being told of every frame.
        if (Snapshot.withoutReadObservation { handleAt(at, reach) } != NO_BAND) return null
        return settings.hoverReadout(x, y).takeIf { it.isNotEmpty() }
    }

    /**
     * One wheel notch over the equaliser's node at [position], away from the user for a positive [direction] (spec
     * FR-027): a twelfth of the travel of the band's width, or its slope's other value. The band becomes the selected
     * one. False where no node is there, or its band's type has neither: the notch is then the handle's own step.
     */
    fun wheel(position: Offset, direction: Int, reach: Float): Boolean {
        val band = handleAt(position, reach)
        if ((latest as? EqSettings)?.bands?.getOrNull(band) == null) return false
        // The width the notch moves is taken as it stands on show, where it follows a curve.
        val from = onShow(EqSettings.width(band)) as? EqSettings ?: return false
        val current = from.bands.getOrNull(band) ?: return false
        when {
            current.type.hasWidth -> {
                val width = EqSettings.width(band)
                val next = width.withValue(from, width.valueOf(width.travelOf(current.width) + direction * WHEEL_TRAVEL))
                if (next != from) adjust(from, next, jumps = false)
                callbacks.onStepSettled()
            }
            current.type.hasSlope -> choose(from.withBand(band) { it.copy(slope = it.slope.other()) })
            else -> return false
        }
        select(band)
        return true
    }

    /** Whether two fingers on the plot are a pinch (spec FR-027): the equaliser's selected band has a width or a slope. */
    fun canPinch(): Boolean {
        val type = (latest as? EqSettings)?.bands?.getOrNull(effect?.selectedBand ?: NO_BAND)?.type ?: return false
        return type.hasWidth || type.hasSlope
    }

    /** Two fingers are down on the plot: the selected band is held as it is. */
    fun pinchStart() {
        val band = effect?.selectedBand ?: return
        if ((latest as? EqSettings)?.bands?.getOrNull(band) == null) return
        // The width the fingers hold is the one on show, where it follows a curve.
        val current = (onShow(EqSettings.width(band)) as? EqSettings)?.bands?.getOrNull(band) ?: return
        pinchBand = band
        pinchWidth = current.width
        pinchFlipped = false
        pinchAdjusted = false
        hold()
    }

    /**
     * The two fingers are [zoom] times as far apart as when they came down: the band is that much wider, which is a
     * lower figure of its width, or, for a cut, its slope is the other one from a quarter more or less on, once.
     */
    fun pinch(zoom: Float) {
        val held = latest as? EqSettings ?: return
        val current = held.bands.getOrNull(pinchBand) ?: return
        if (!(zoom > 0f)) return
        when {
            current.type.hasWidth -> {
                // From the width as it stands on show, where it follows a curve: fingers that have not moved change nothing.
                val width = EqSettings.width(pinchBand)
                val from = onShow(width) ?: return
                val next = width.withValue(from, pinchWidth / zoom)
                if (next == from) return
                dragging = true
                pinchAdjusted = true
                adjust(from, next, jumps = false)
            }
            current.type.hasSlope && !pinchFlipped && (zoom >= PINCH_FLIP || zoom <= 1f / PINCH_FLIP) -> {
                pinchFlipped = true
                choose(held.withBand(pinchBand) { it.copy(slope = it.slope.other()) })
            }
        }
    }

    /** The pinch ended: what it changed of the width is one undo step. */
    fun pinchEnd() {
        if (pinchBand == NO_BAND) return
        pinchBand = NO_BAND
        dragging = false
        if (pinchAdjusted) callbacks.onSettled()
        release()
    }

    /** A handle of the plot is pressed, or a pinch began: the card is told with the first of them. */
    private fun hold() {
        if (holds++ == 0) callbacks.onHeld(true)
    }

    /** A handle was let go, or a pinch ended: the card is told with the last of them. */
    private fun release() {
        if (holds == 0) return
        if (--holds == 0) callbacks.onHeld(false)
    }

    /** One step of a handle's gesture: [next], and what it moved from [from], the settings the gesture was taken at. */
    private fun adjust(from: EffectSettings, next: EffectSettings, jumps: Boolean) {
        val id = effect?.id ?: return
        asked = next
        askedJumps = jumps
        callbacks.onHandle(id, next, movedBetween(from, next))
    }

    /**
     * The settings a hand's gesture moved (feature 015, spec FR-041; contracts/document-and-session.md §5 rule 7):
     * those whose value in [next] is another than in [from], the settings the gesture set out from, in which the
     * handle's own stand as they were seen ([onShow]). A node dragged to the side so names its frequency and leaves
     * the gain its curve shows unnamed, at rest and while the project plays alike; a node held still against a curve
     * that moves under it names the gain, because the hand has it.
     */
    private fun movedBetween(from: EffectSettings, next: EffectSettings): PersistentSet<SettingKey> {
        val type = next.type ?: return persistentSetOf()
        var moved = persistentSetOf<SettingKey>()
        for (setting in EffectSettings.settingsOf(type)) {
            if (setting.valueIn(next) != setting.valueIn(from)) moved = moved.adding(SettingKey.of(setting))
        }
        return moved
    }

    private fun choose(next: EffectSettings) {
        val id = effect?.id ?: return
        asked = next
        askedJumps = true
        callbacks.onChoose(id, next)
    }

    /**
     * Makes [picture] the picture, at once or by a glide left for [glideIfWaiting]; [stored] are the settings it shows
     * the playing values of, the same object where no setting follows a curve. Nothing happens while both are the ones
     * last shown, unless the plot's source has just gone ([left]): the glide then stands at the frame the source drew
     * last, and the picture returns from it as it would after a change from outside the plot.
     */
    private fun show(picture: EffectSettings, stored: EffectSettings, left: Boolean) {
        val same = picture == shown && tempo == shownTempo && signature == shownSignature
        val changed = !same || stored != shownStored
        if (!changed && !left) return
        val first = shown == null
        val own = stored == asked
        val glides = when {
            glide.motion.reduceMotion -> false
            // What moves with a curve is never eased, as what is dragged (research R19): the frame on screen is the source's.
            glide.follows -> false
            first -> true
            own -> askedJumps
            // From outside the plot: at once while a control of the card is held and for a knob's single step, a glide otherwise.
            else -> !(dragging || holds > 0 || cardHeld() || cardStepped(stored))
        }
        // The rack's answer is new stored settings. A picture that changes over the same ones answers nothing while a
        // handle is held: a pass that writes the hand's moves leaves the document as it is and shows its working curve,
        // and the drag goes on from what it asked for. With no handle held it ends the wait: a pass has shown the step
        // it took, and the next edit starts from what is then on show ([onShow]), which is that step.
        val answered = stored != shownStored || tempo != shownTempo || signature != shownSignature
        if (answered || (changed && !busy)) asked = null
        shownStored = stored
        // New stored settings under a picture that stays: a hand set what a curve still plays over.
        if (same && !left) return
        shown = picture
        shownTempo = tempo
        shownSignature = signature
        if (!same) picture.fillPlot(tempo, signature, target)
        if (first && glides) {
            // The card opens: its curve is drawn in from the effect's plain shape.
            val plain = PlotFrame()
            picture.plainShape().fillPlot(tempo, signature, plain)
            layFlat(plain, target)
            glide.snapTo(plain)
        }
        glideWaits = glides
        if (!glides) glide.snapTo(target)
    }

    /**
     * A curve the plain shape lacks, a delay's without its echoes, is drawn in from the [set] curve laid flat on the line
     * the picture stands on, so that it rises with the bars it runs through instead of growing out of one point.
     */
    private fun layFlat(plain: PlotFrame, set: PlotFrame) {
        for (index in 0 until set.curveCount) {
            val curve = plain.curves[index]
            if (curve.segmentCount > 0 || set.curves[index].segmentCount == 0) continue
            curve.set(set.curves[index])
            for (point in 0 until curve.pointCount) curve.movePoint(point, curve.x(point), plain.baseline)
        }
        plain.curveCount = max(plain.curveCount, set.curveCount)
    }

    private fun EqSlope.other(): EqSlope = when (this) {
        EqSlope.Db12 -> EqSlope.Db24
        EqSlope.Db24 -> EqSlope.Db12
    }

    private companion object {
        const val NO_BAND = -1

        /** One wheel notch is a twelfth of the width's travel (spec FR-027). */
        const val WHEEL_TRAVEL = 1f / 12f

        /** The fingers a quarter further apart, or as much closer, flip a cut's slope. */
        const val PINCH_FLIP = 1.25f
    }
}

/**
 * The frame a plot draws (feature 015, spec FR-040; research R19): the glide's, while the effect's settings reach the
 * plot through composition, and the playing one while the plot has a source of the settings as they sound ([follow]).
 *
 * The playing frame is filled from the stored settings with the source's values laid over them: each knob whose value
 * the source gives another than the stored one is set to it, and the plot mathematics fill the frame from the result.
 * That is done where [frame] is asked, in the plot's placement and draw lambdas, once for each frame's time, inside the
 * section `automation.laneFrame`, and again only when a value has changed since the last frame; the handles a frame
 * places and the curve it draws are therefore of one fill. Nothing is eased: what moves with a curve stands where the
 * curve has it, as what is dragged stands under the finger. A frame at which a value changes makes one settings object
 * for each knob that moved; a frame at which none does allocates nothing.
 *
 * `compose-performance`: [frame] reads snapshot state, the frame's tick among it while a source is followed, so it
 * belongs in a placement or draw lambda, which a frame then invalidates without composing anything. No snapshot state
 * is written while a frame is filled. One per plot, used from the main thread only.
 */
internal class PlotGlide(motion: TembraMotion) {
    private val composed = CurveGlide(motion)

    /** The theme's motion, read when a glide starts; it may be replaced at any time. */
    var motion: TembraMotion
        get() = composed.motion
        set(value) {
            composed.motion = value
        }

    /** Counts the changes of what is followed, so a reader looks again when a source comes, goes or is given other stored settings. */
    private val followed = mutableIntStateOf(0)

    private var live: LiveSettings? = null
    private var tick: LongState? = null
    private var stored: EffectSettings? = null
    private var tempo = Tempo.Default
    private var signature = TimeSignature.Default

    /** The knobs of the stored settings' type and the place of each among the effect's values in the ABI's order; -1 for a knob the type has no value for. */
    private var type: EffectType? = null
    private var knobs: List<EffectSetting> = emptyList()
    private var places = IntArray(0)

    /** The stored settings' values, the source's at the frame asked last, and those the playing frame was filled from. */
    private var base = NoValues
    private var values = NoValues
    private var laid = NoValues

    private val playing = PlotFrame()
    private var filled = false
    private var filledAt = 0L

    /** The settings the playing frame was filled from: the stored ones with the source's values laid over them. */
    private var laidOver: EffectSettings? = null

    /** True while the frame on screen is a source's: a change of the composed picture is then not glided to. */
    val follows: Boolean get() = live != null

    /**
     * The settings on show in the playing frame, as of the frame drawn last; null while no source is followed or none
     * of its frames was drawn yet. What a hand takes a handle from while its setting follows a curve.
     */
    fun sounding(): EffectSettings? = if (live != null && filled) laidOver else null

    /** Shows [frame] at once and ends a glide that is running. */
    fun snapTo(frame: PlotFrame) = composed.snapTo(frame)

    /** Travels from the composed frame on screen to [frame] over the standard time; returns when it has arrived. */
    suspend fun glideTo(frame: PlotFrame) = composed.glideTo(frame)

    /**
     * Follows [live], read at the frame time [tick] holds, over [stored] in a project at [tempo] in [signature]; with
     * either null, or for settings of a type this version does not know, the frame is the glide's again. True when a
     * source has just gone: the glide then stands at the frame the source drew last, for the picture to return from.
     */
    fun follow(live: LiveSettings?, tick: LongState?, stored: EffectSettings, tempo: Tempo, signature: TimeSignature): Boolean {
        val kind = stored.type
        val source = if (tick != null && kind != null) live else null
        if (source == null) {
            if (this.live == null) return false
            // A source that went before it drew a frame leaves the glide where it stood.
            if (filled) composed.snapTo(playing)
            this.live = null
            this.tick = null
            this.stored = null
            laidOver = null
            filled = false
            followed.intValue++
            return true
        }
        if (source === this.live && tick === this.tick && stored == this.stored && tempo == this.tempo && signature == this.signature) return false
        this.live = source
        this.tick = tick
        this.stored = stored
        this.tempo = tempo
        this.signature = signature
        if (kind != type && kind != null) {
            type = kind
            knobs = EffectSettings.settingsOf(kind)
            // The place of a knob among the effect's values, as the session's source lays them: an equaliser's band by band.
            places = IntArray(knobs.size) { index ->
                val knob = knobs[index]
                val within = kind.parameters.indexOf(knob.id)
                if (within < 0) -1 else (knob.band ?: 0) * kind.parameters.size + within
            }
        }
        base = stored.values(signature)
        if (values.size != base.size) {
            values = FloatArray(base.size)
            laid = FloatArray(base.size)
        }
        filled = false
        followed.intValue++
        return false
    }

    /** The frame to draw now: the playing one while a source is followed, else the glide's. Read it where the plot is placed and drawn. */
    fun frame(): PlotFrame {
        followed.intValue
        val source = live
        val clock = tick
        val settings = stored
        if (source == null || clock == null || settings == null) return composed.frame()
        // The frame's tick is read here, by whichever placement or draw lambda asks: a frame places and draws the plot and composes nothing.
        val frameNanos = clock.longValue
        if (!filled || frameNanos != filledAt) fill(source, settings, frameNanos)
        return playing
    }

    /** Asks [source] for the values as of [frameNanos] and fills the playing frame from [settings] with them laid over, unless they are the ones it was filled from. */
    private fun fill(source: LiveSettings, settings: EffectSettings, frameNanos: Long) {
        PerfTrace.section(PerfSection.AUTOMATION_LANE_FRAME) {
            // A source that holds fewer values than the effect has leaves the stored ones in the rest.
            base.copyInto(values)
            source.read(frameNanos, values)
            if (!filled || !values.contentEquals(laid)) {
                var sounding = settings
                for (index in knobs.indices) {
                    val place = places[index]
                    if (place < 0 || place >= values.size) continue
                    val value = values[place]
                    // A value the source has no number for, and one that is the stored one, leave the stored setting as it is.
                    if (value.isNaN() || value == base[place]) continue
                    sounding = knobs[index].withValue(sounding, value)
                }
                sounding.fillPlot(tempo, signature, playing)
                laidOver = sounding
                values.copyInto(laid)
                filled = true
            }
            filledAt = frameNanos
        }
    }

    private companion object {
        val NoValues = FloatArray(0)
    }
}
