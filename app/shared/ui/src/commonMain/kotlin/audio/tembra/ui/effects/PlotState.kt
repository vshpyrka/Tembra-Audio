package audio.tembra.ui.effects

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import audio.tembra.core.effects.EffectSettings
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
import audio.tembra.ui.theme.TembraMotion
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
    val glide = CurveGlide(motion)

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
    private var shownTempo = Tempo.Default
    private var shownSignature = TimeSignature.Default
    private var glideWaits = false

    /** What the plot last asked the rack for and has not seen come back, and whether that change is a jump. */
    private var asked: EffectSettings? = null
    private var askedJumps = false
    private var dragging = false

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

    /** The settings an edit starts from: what the plot last asked for, or what it was last given. */
    private val latest: EffectSettings? get() = asked ?: effect?.settings

    /**
     * Takes this composition's inputs and makes the effect's settings the picture. [held] answers whether a control of
     * the card is held, [stepped] whether the settings it is asked about are what a single key or wheel step of one of
     * the card's knobs asked for.
     */
    fun update(
        effect: EffectUi,
        callbacks: RackCallbacks,
        tempo: Tempo,
        signature: TimeSignature,
        held: () -> Boolean,
        stepped: (EffectSettings) -> Boolean,
        motion: TembraMotion,
    ) {
        this.effect = effect
        this.callbacks = callbacks
        this.tempo = tempo
        this.signature = signature
        cardHeld = held
        cardStepped = stepped
        glide.motion = motion
        show(effect.settings)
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
        val from = latest ?: return
        dragging = true
        val pressed = taken[index] ?: from.also {
            taken[index] = it
            takenY[index] = glide.frame().pointY(index)
        }
        val next = from.dragged(handle, x, y, signature, pressed, takenY[index])
        if (next != from) adjust(next, jumps = false)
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
        val from = latest ?: return
        val next = from.stepped(handle, dx, dy)
        if (next != from) adjust(next, jumps = false)
    }

    /** One page on [handle], up for a positive [direction]: along its height where it has one, otherwise along its width. A jump: it glides. */
    fun page(handle: PlotHandle, direction: Int) {
        val from = latest ?: return
        val next = if (handle.vertical != null) from.paged(handle, 0, direction) else from.paged(handle, direction, 0)
        if (next != from) adjust(next, jumps = true)
    }

    /** A key or wheel step on a handle ended. */
    fun stepped() {
        if (wentHome) {
            wentHome = false
            return
        }
        callbacks.onStepSettled()
    }

    /** [handle]'s settings return to their defaults, an equaliser's node to 0 dB: one undo step, which glides. */
    fun home(handle: PlotHandle) {
        wentHome = true
        val from = latest ?: return
        val next = from.homed(handle)
        if (next != from) choose(next)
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
        val from = latest as? EqSettings ?: return false
        val band = handleAt(position, reach)
        val current = from.bands.getOrNull(band) ?: return false
        when {
            current.type.hasWidth -> {
                val width = EqSettings.width(band)
                val next = width.withValue(from, width.valueOf(width.travelOf(current.width) + direction * WHEEL_TRAVEL))
                if (next != from) adjust(next, jumps = false)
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
        val current = (latest as? EqSettings)?.bands?.getOrNull(band) ?: return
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
        val from = latest as? EqSettings ?: return
        val current = from.bands.getOrNull(pinchBand) ?: return
        if (!(zoom > 0f)) return
        when {
            current.type.hasWidth -> {
                val next = EqSettings.width(pinchBand).withValue(from, pinchWidth / zoom)
                if (next == from) return
                dragging = true
                pinchAdjusted = true
                adjust(next, jumps = false)
            }
            current.type.hasSlope && !pinchFlipped && (zoom >= PINCH_FLIP || zoom <= 1f / PINCH_FLIP) -> {
                pinchFlipped = true
                choose(from.withBand(pinchBand) { it.copy(slope = it.slope.other()) })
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

    private fun adjust(next: EffectSettings, jumps: Boolean) {
        val id = effect?.id ?: return
        asked = next
        askedJumps = jumps
        callbacks.onAdjust(id, next)
    }

    private fun choose(next: EffectSettings) {
        val id = effect?.id ?: return
        asked = next
        askedJumps = true
        callbacks.onChoose(id, next)
    }

    /** Makes [settings] the picture, at once or by a glide left for [glideIfWaiting]; nothing happens while they are the ones on show. */
    private fun show(settings: EffectSettings) {
        if (settings == shown && tempo == shownTempo && signature == shownSignature) return
        val first = shown == null
        val own = settings == asked
        val glides = when {
            glide.motion.reduceMotion -> false
            first -> true
            own -> askedJumps
            // From outside the plot: at once while a control of the card is held and for a knob's single step, a glide otherwise.
            else -> !(dragging || holds > 0 || cardHeld() || cardStepped(settings))
        }
        asked = null
        shown = settings
        shownTempo = tempo
        shownSignature = signature
        settings.fillPlot(tempo, signature, target)
        if (first && glides) {
            // The card opens: its curve is drawn in from the effect's plain shape.
            val plain = PlotFrame()
            settings.plainShape().fillPlot(tempo, signature, plain)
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
