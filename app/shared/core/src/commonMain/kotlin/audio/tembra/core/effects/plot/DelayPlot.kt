package audio.tembra.core.effects.plot

import audio.tembra.core.curve.HandleLimit
import audio.tembra.core.curve.ThroughPoints
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.SettingUnit
import audio.tembra.core.metronome.BeatUnit
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * What the delay's plot draws and how its handles map back to the time, Mix and Feedback (feature 013, spec FR-035,
 * FR-037; contracts/effect-dsp.md "Delay": Curve, Handles; research R12).
 *
 * Level against time. In time with the project the axis is in the project's beats, `x = sqrt(beats / 8)`, with a
 * line on each beat; free, it is in seconds, `x = sqrt(t / 12 s)`. The plain sound is a bar at the left edge of
 * height `1 − mix`. Echo `n`, from 1 to [MAX_ECHOES], is a bar at `n` times the delay's time of height
 * `mix·feedback^(n − 1)`; the first that falls below [ECHO_FLOOR] and every one after it are left out. One falling
 * curve runs through the tops. With ping-pong a middle line divides the plot: odd echoes stand above it (left), even
 * echoes hang below it (right), each side at half the scale, and the curve is mirrored below the line.
 */
object DelayPlot {

    /** The most echoes the plot draws. */
    const val MAX_ECHOES: Int = 6

    /** The floor as the decimal figure the heights are compared with. */
    private const val FLOOR = 0.001

    /** An echo lower than this is not drawn. */
    const val ECHO_FLOOR: Float = FLOOR.toFloat()

    /** The id of the handle on the first echo's top. */
    const val TIME: String = "time"

    /** The id of the handle on the second echo's top. */
    const val FEEDBACK: String = "feedback"

    /** With ping-pong the middle line lies here, and a level of 1 reaches from it to the plot's edge. */
    private const val MIDDLE = 0.5f

    private const val MILLISECONDS = 1000.0

    /** The three ways the plot is laid out sideways. */
    private const val IN_TIME_QUARTERS = 0
    private const val IN_TIME_EIGHTHS = 1
    private const val FREE = 2
    private const val LAYOUTS = 3

    /** In time with the project a line stands on each of the eight beats; free, at these seconds. */
    private const val BEAT_LINES = 8
    private val SecondLines = floatArrayOf(0.5f, 1f, 2f, 4f, 8f)

    private val BeatLabels: List<String> = List(BEAT_LINES) { (it + 1).toString() }
    private val SecondLabels: List<String> = SecondLines.map { SettingUnit.Seconds.format(it) }

    /** Where a free delay's shortest and longest first echo stand: 1 ms and 2 s. */
    private val FreeStart = PlotAxis.time(0.001f)
    private val FreeEnd = PlotAxis.time(2f)

    /** The ten note values from the shortest to the longest: the order a sideways step walks them in. */
    private val NotesByLength: List<NoteValue> = NoteValue.entries.sortedBy { it.quarterNotes }

    /** Where the first echo of each note value stands, in the order of [NoteValue.entries], per beat unit. */
    private val QuarterBeatXs = noteXs(TimeSignature.FourFour)
    private val EighthBeatXs = noteXs(TimeSignature.SixEight)

    /**
     * The two handles for each way the plot is laid out: in time with a signature that counts quarters, in time with
     * one that counts eighths, free; each without and with ping-pong. A layout's lists are at twice [layoutOf], the
     * one with ping-pong after the one without.
     */
    private val HandleLists: List<List<PlotHandle>> = List(LAYOUTS * 2) { index ->
        val pingPong = index % 2 == 1
        val floor = if (pingPong) MIDDLE else 0f
        val time = when (index / 2) {
            IN_TIME_QUARTERS -> HandleLimit.snap(QuarterBeatXs, horizontal = true).then(HandleLimit.box(0f, floor, 1f, 1f))
            IN_TIME_EIGHTHS -> HandleLimit.snap(EighthBeatXs, horizontal = true).then(HandleLimit.box(0f, floor, 1f, 1f))
            else -> HandleLimit.box(FreeStart, floor, FreeEnd, 1f)
        }
        listOf(
            PlotHandle(id = TIME, horizontal = DelaySettings.Time, vertical = DelaySettings.Mix, limit = time),
            PlotHandle(id = FEEDBACK, horizontal = null, vertical = DelaySettings.Feedback, limit = HandleLimit.box(0f, 0f, 1f, if (pingPong) MIDDLE else 1f)),
        )
    }

    /**
     * Fills [into] with the delay's picture for a project at [tempo] in [signature]: the plain sound's bar and the
     * echoes' (those left out keep their place behind the count with no height), the curve through the tops and with
     * ping-pong its mirror as the second curve, the two handles on the first and the second echo's tops, the beat or
     * second lines, and the middle line as the baseline with ping-pong. A note value is as long in beats as
     * [signature] makes it; on the beat axis the picture does not move with [tempo]. Allocates nothing.
     */
    fun fill(settings: DelaySettings, tempo: Tempo, signature: TimeSignature, into: PlotFrame) {
        into.reset()
        val mix = held(settings.mix, 0f, 1f, 0.3f)
        val feedback = held(settings.feedback, 0f, 0.95f, 0.35f)
        val pingPong = settings.pingPong
        val middle = if (pingPong) MIDDLE else 0f
        val scale = if (pingPong) 0.5 else 1.0
        // The time between echoes and the axis's end, both in beats or both in seconds.
        val time = if (settings.sync) settings.note.beatsOf(signature) else held(settings.timeMs, 1f, 2000f, 350f) / MILLISECONDS
        val span = if (settings.sync) PlotAxis.BEATS_SPAN else PlotAxis.TIME_SPAN_SECONDS

        val plain = ((1.0 - mix) * scale).toFloat()
        into.bar(0, 0f, if (pingPong) MIDDLE - plain else 0f, middle + plain)

        val xs = into.rowX(MAX_ECHOES)
        val ys = into.rowY(MAX_ECHOES)
        var height = mix
        var drawn = 0
        var leftOut = false
        for (echo in 1..MAX_ECHOES) {
            val x = sqrt(echo * time / span).toFloat()
            val reach = (height * scale).toFloat()
            val tip = if (pingPong && echo % 2 == 0) middle - reach else middle + reach
            if (height < FLOOR) leftOut = true
            if (leftOut) {
                into.bar(echo, x, middle, middle)
            } else {
                into.bar(echo, x, middle, tip)
                xs[drawn] = x
                ys[drawn] = middle + reach
                drawn++
            }
            if (echo <= 2) into.point(echo - 1, x, tip)
            height *= feedback
        }
        into.barCount = 1 + drawn
        into.pointCount = 2
        into.handleCount = 2

        ThroughPoints.monotone(xs, ys, drawn, into.curves[0])
        into.curveCount = 1
        if (pingPong) {
            for (index in 0 until drawn) ys[index] = 2f * MIDDLE - ys[index]
            ThroughPoints.monotone(xs, ys, drawn, into.curves[1])
            into.curveCount = 2
        }

        if (settings.sync) {
            for (beat in 1..BEAT_LINES) into.gridX[beat - 1] = sqrt(beat.toDouble() / span).toFloat()
            into.gridXCount = BEAT_LINES
        } else {
            for (index in SecondLines.indices) into.gridX[index] = PlotAxis.time(SecondLines[index])
            into.gridXCount = SecondLines.size
        }
        into.baseline = middle
    }

    /**
     * The labels of the frame's upright grid lines, in their order: the beats "1" to "8" in time with the project,
     * seconds when free (spec FR-035).
     */
    fun gridLabels(settings: DelaySettings): List<String> = if (settings.sync) BeatLabels else SecondLabels

    /**
     * The plot's handles for [settings] in a project in [signature]: `time`, the first echo's top, which sets the
     * delay's time sideways and Mix up and down, and `feedback`, the second echo's top, which sets Feedback up and
     * down. In time with the project the first snaps to the ten note values where [signature] puts them; free, it
     * moves from 1 ms to 2 s. With ping-pong the first stays above the middle line and the second below it. One of
     * six lists, always the same instances.
     */
    fun handles(settings: DelaySettings, signature: TimeSignature): List<PlotHandle> =
        HandleLists[layoutOf(settings, signature) * 2 + if (settings.pingPong) 1 else 0]

    /**
     * [settings] after [handle] was dragged to ([x], [y]) of the plot of a project in [signature].
     *
     * `time`: in time with the project the note value is the one whose first echo stands nearest to [x] (of two
     * equally near, the first in the contract's order), and the free time is kept; free, the time is the time at [x],
     * from 1 ms to 2 s, and the note value is kept. Mix is the level at [y], read from the middle line at half the
     * scale with ping-pong.
     *
     * `feedback`: Feedback is what brings the second echo's top to [y], the level there divided by Mix, at most
     * 95 %. With ping-pong the echo hangs below the middle line, so a lower pointer is more feedback. At Mix 0 there
     * is no echo to scale and nothing changes.
     *
     * Only the settings named change; another plot's handle changes nothing.
     */
    fun drag(settings: DelaySettings, handle: PlotHandle, x: Float, y: Float, signature: TimeSignature): DelaySettings = when (handle.id) {
        TIME -> when {
            x.isNaN() || y.isNaN() -> settings
            settings.sync -> settings.copy(note = noteAt(x, signature), mix = mixAt(settings, y))
            else -> settings.copy(timeMs = freeTimeAt(x), mix = mixAt(settings, y))
        }
        FEEDBACK -> {
            val first = DelaySettings.Mix.clamp(settings.mix)
            if (y.isNaN() || first <= 0f) {
                settings
            } else {
                val second = (if (settings.pingPong) (MIDDLE - y) * 2f else y).coerceIn(0f, 1f)
                settings.copy(feedback = DelaySettings.Feedback.clamp(second / first))
            }
        }
        else -> settings
    }

    /**
     * [settings] after [handle] moved by [dx] steps of an arrow key or a wheel notch to the right and [dy] up (spec
     * FR-019). `time` sideways: in time with the project the next note value by length, held at the shortest and the
     * longest; free, a hundredth of the time's travel. `time` up and down: one per cent of Mix. `feedback` up and
     * down: one per cent of Feedback, and with ping-pong, where the second echo hangs below the middle line, a step
     * up shortens it.
     */
    fun step(settings: DelaySettings, handle: PlotHandle, dx: Int, dy: Int): DelaySettings = moved(settings, handle, dx, dy, page = false)

    /**
     * As [step], by pages (Page Up, Page Down): a tenth of the free time's travel, ten per cent of Mix or of
     * Feedback. In time with the project a page is one note value, as a step is: the ten values are the travel's
     * tenths.
     */
    fun page(settings: DelaySettings, handle: PlotHandle, dx: Int, dy: Int): DelaySettings = moved(settings, handle, dx, dy, page = true)

    /**
     * The plot in words, for a screen reader: what it draws. "Delay: time 1/4, feedback 35 %, mix 30 %", with a free
     * time in milliseconds and ", ping-pong" where it is on.
     */
    fun describe(settings: DelaySettings): String = buildString {
        append("Delay: time ").append(timeOf(settings))
        append(", feedback ").append(DelaySettings.Feedback.format(settings.feedback))
        append(", mix ").append(DelaySettings.Mix.format(settings.mix))
        if (settings.pingPong) append(", ping-pong")
    }

    /**
     * What [handle] reads beside it while it is held: the time and Mix for `time` ("1/4 · 30 %" in time with the
     * project, "350 ms · 30 %" free), Feedback for `feedback` ("35 %"). Empty for another plot's handle.
     */
    fun readout(settings: DelaySettings, handle: PlotHandle): String = when (handle.id) {
        TIME -> timeOf(settings) + PlotWords.SEPARATOR + DelaySettings.Mix.format(settings.mix)
        FEEDBACK -> DelaySettings.Feedback.format(settings.feedback)
        else -> ""
    }

    /**
     * What [handle] says as its state to a screen reader (spec FR-066): the time, then Mix, for `time` ("1/4, 30 %",
     * "350 ms, 30 %"), Feedback for `feedback` ("35 %"). Empty for another plot's handle.
     */
    fun words(settings: DelaySettings, handle: PlotHandle): String = when (handle.id) {
        TIME -> timeOf(settings) + PlotWords.PAUSE + DelaySettings.Mix.words(settings.mix)
        FEEDBACK -> DelaySettings.Feedback.words(settings.feedback)
        else -> ""
    }

    /**
     * What a pointer over the plot at ([x], [y]) reads: the time and the level at that place. The time is in beats in
     * time with the project and in milliseconds or seconds free; with ping-pong the level is read from the middle
     * line and named by its side. "1.5 beats · 30 %", "350 ms · 30 %", "2 beats · L 60 %".
     */
    fun hover(settings: DelaySettings, x: Float, y: Float): String {
        val across = x.coerceIn(0f, 1f)
        val up = y.coerceIn(0f, 1f)
        val time = if (settings.sync) {
            val beats = PlotWords.figure(PlotAxis.beatsAt(across))
            if (beats == "1") "1 beat" else "$beats beats"
        } else {
            PlotWords.time(PlotAxis.timeAt(across))
        }
        val level = when {
            !settings.pingPong -> SettingUnit.Percent.format(up)
            up >= MIDDLE -> "L " + SettingUnit.Percent.format((up - MIDDLE) * 2f)
            else -> "R " + SettingUnit.Percent.format((MIDDLE - up) * 2f)
        }
        return time + PlotWords.SEPARATOR + level
    }

    private fun moved(settings: DelaySettings, handle: PlotHandle, dx: Int, dy: Int, page: Boolean): DelaySettings {
        val own = HandleLists.first()
        return when (handle.id) {
            TIME -> when {
                dx == 0 && dy == 0 -> settings
                settings.sync -> settings.copy(note = noteMoved(settings.note, dx), mix = own[0].upward(settings.mix, dy, page))
                else -> settings.copy(timeMs = own[0].sideways(settings.timeMs, dx, page), mix = own[0].upward(settings.mix, dy, page))
            }
            FEEDBACK -> if (dy == 0) settings else settings.copy(feedback = own[1].upward(settings.feedback, if (settings.pingPong) -dy else dy, page))
            else -> settings
        }
    }

    /** Which of the three layouts [settings] in [signature] have: the index of their handles' lists. */
    private fun layoutOf(settings: DelaySettings, signature: TimeSignature): Int = when {
        !settings.sync -> FREE
        else -> when (signature.unit) {
            BeatUnit.Quarter -> IN_TIME_QUARTERS
            BeatUnit.Eighth -> IN_TIME_EIGHTHS
        }
    }

    private fun noteXs(signature: TimeSignature): FloatArray =
        FloatArray(NoteValue.entries.size) { PlotAxis.beats(NoteValue.entries[it].beatsOf(signature).toFloat()) }

    /** The note value whose first echo stands nearest to [x]; of two equally near, the first in the contract's order. */
    private fun noteAt(x: Float, signature: TimeSignature): NoteValue {
        val xs = when (signature.unit) {
            BeatUnit.Quarter -> QuarterBeatXs
            BeatUnit.Eighth -> EighthBeatXs
        }
        var nearest = 0
        for (index in 1 until xs.size) {
            if (abs(xs[index] - x) < abs(xs[nearest] - x)) nearest = index
        }
        return NoteValue.entries[nearest]
    }

    /** [note] moved by [count] places among the ten from the shortest to the longest, held at both ends. */
    private fun noteMoved(note: NoteValue, count: Int): NoteValue =
        NotesByLength[(NotesByLength.indexOf(note) + count).coerceIn(0, NotesByLength.lastIndex)]

    /** The free time whose first echo stands at [x]. The ends of the handle's way are the range's own ends, not the figures the axis reads back there. */
    private fun freeTimeAt(x: Float): Float = when {
        x <= FreeStart -> DelaySettings.Time.range.start
        x >= FreeEnd -> DelaySettings.Time.range.endInclusive
        else -> DelaySettings.Time.clamp(PlotAxis.timeAt(x) * MILLISECONDS.toFloat())
    }

    /** Mix for a first echo whose top is at [y]. */
    private fun mixAt(settings: DelaySettings, y: Float): Float = DelaySettings.Mix.clamp(if (settings.pingPong) (y - MIDDLE) * 2f else y)

    /** The delay's time as its control reads it: the note value in time with the project, milliseconds free. */
    private fun timeOf(settings: DelaySettings): String = if (settings.sync) settings.note.label else DelaySettings.Time.format(settings.timeMs)

    /** [value] inside [low]…[high], and [fallback] for a value that is not a number: a document may hold anything. */
    private fun held(value: Float, low: Float, high: Float, fallback: Float): Double = (if (value.isNaN()) fallback else value.coerceIn(low, high)).toDouble()
}
