package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationSplice
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.AutomationWrite
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.followed
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.automation.withAutomation
import audio.tembra.core.automation.withPlain
import audio.tembra.core.curve.ThinPoints
import audio.tembra.core.drums.RepeatSpan
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.AddPatternClip
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClearAutomation
import audio.tembra.core.project.DeleteClip
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.DuplicatePatternClip
import audio.tembra.core.project.EditRejection
import audio.tembra.core.project.ImportClips
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.MoveClip
import audio.tembra.core.project.MoveEffect
import audio.tembra.core.project.MoveTrack
import audio.tembra.core.project.PaintHit
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.RecordAutomation
import audio.tembra.core.project.RecordTake
import audio.tembra.core.project.RemoveAutomationPoints
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.RenameProject
import audio.tembra.core.project.RenameTrack
import audio.tembra.core.project.SetAutomationBend
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.project.SetCountIn
import audio.tembra.core.project.SetDescription
import audio.tembra.core.project.SetEffectOn
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.SetFollowsTempo
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.SetKey
import audio.tembra.core.project.SetKit
import audio.tembra.core.project.SetLabel
import audio.tembra.core.project.SetMasterVolume
import audio.tembra.core.project.SetMuted
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.SetPattern
import audio.tembra.core.project.SetPatternClipLength
import audio.tembra.core.project.SetPatternLength
import audio.tembra.core.project.SetRackOn
import audio.tembra.core.project.SetSoloed
import audio.tembra.core.project.SetSoundGain
import audio.tembra.core.project.SetSoundMuted
import audio.tembra.core.project.SetSoundSoloed
import audio.tembra.core.project.SetSwing
import audio.tembra.core.project.SetTempo
import audio.tembra.core.project.SetTimeSignature
import audio.tembra.core.project.SplitClip
import audio.tembra.core.project.effect
import audio.tembra.core.project.stepGrid
import audio.tembra.engine.TransportSnapshot
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.automation.WritingSource
import kotlin.math.floor
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Writes the moves of armed controls into their curves while the project plays (feature 015, spec FR-032 to FR-037;
 * contracts/document-and-session.md §6; research R16). The session's, on its thread.
 *
 * - **A stretch** is one setting from a touch to its release: [grip] begins it with the value the setting has there,
 *   the moves the session hands over ([take]) are its samples, and [release] ends it. A step from the keys or the
 *   wheel has no touch: its stretch begins with the first step and ends half a second after the last.
 * - **While a setting is held** it follows no curve in the engine: its control drives it by the setting's own setter,
 *   exactly as without automation, and no move of it reaches the editor or the history.
 * - **At the release** the samples are thinned, the return to the curve that was there is added (spec FR-033) and the
 *   stretch is fitted into the setting's *working curve*, which the engine, the lane and the controls follow until
 *   the pass ends.
 * - **At the end of the pass** ([passEnded]) every stretch goes to the document as one edit, one undo step.
 *
 * [shown] is the document with the pass laid over it: what the engine is given and what the controls read while a
 * pass is open. Outside a pass it is the document itself.
 *
 * `kotlin-concurrency-and-flow`: one job, in the session's [scope] and on its dispatcher, that exists only while a
 * stretch is open: it reads the transport every [watchIntervalMs] to see the repeat pass, a run of steps end and a
 * setting disarmed, and is cancelled with the last stretch. Everything else is a synchronous call on the session's
 * thread. Not thread-safe.
 */
class AutomationRecorder(
    private val scope: CoroutineScope,
    private val armed: ArmedSettings,
    private val host: Host,
    private val clock: TimeSource,
    private val watchIntervalMs: Long = WATCH_INTERVAL_MS,
) {
    /** What the recorder asks of the session it belongs to. */
    interface Host {
        /** The open project as the document holds it; null when none is open. */
        val document: Project?

        /** True while moves are written: the project plays and no count-in or take runs. */
        val writable: Boolean

        fun readTransport(into: TransportSnapshot)

        /** The repetition the repeat on Pads plays round at [beats]; null while nothing repeats there. */
        fun repeatSpan(beats: Double): RepeatSpan?

        /** Sends the value [shown] holds for the setting at [target] by the setting's own setter. */
        fun sendValue(shown: Project, target: AutomationTarget)

        /** Gives the engine the curve the setting at [target] follows in [shown], or takes its curve away when it follows none there. */
        fun sendCurve(shown: Project, target: AutomationTarget)

        /** Applies the pass to the document as one step; the editor's reason when it refused. */
        fun commit(pass: RecordAutomation): EditRejection?

        /** A pass wrote [targets] between [from] and [to] (spec FR-036 d). */
        fun recorded(targets: ImmutableList<AutomationTarget>, from: Beats, to: Beats)

        /** The curve of [target] is full and took nothing of what was played (spec FR-020). */
        fun curveFull(target: AutomationTarget)

        /** The working curves are others than they were: what the screens draw for a written setting. */
        fun passChanged()
    }

    private val stretches = LinkedHashMap<AutomationTarget, Stretch>()

    /** The finished stretches of this pass, in the order they ended. */
    private val writes = ArrayList<AutomationWrite>()

    /** The settings [writes] names, in the order each was first written. */
    private val written = LinkedHashSet<AutomationTarget>()

    /** Every setting a hand has had in this pass: each is given back to the document's own value when the pass ends. */
    private val touched = LinkedHashSet<AutomationTarget>()

    /**
     * The armed controls a finger or a pointer is down on now, whether or not the project plays: a stretch that begins
     * under one, with its first move once playback runs, is that hand's and ends with its release (spec FR-032). Not a
     * part of the pass: a hand that stays down over a pause is still down for the next one.
     */
    private val hands = HashSet<AutomationTarget>()

    /**
     * The working curves made for [workingFrom] with [workingWrites] finished stretches. A move changes neither, so
     * the frames of a hand that moves fit nothing in again; a release, a jump or a changed document does.
     */
    private val working = HashMap<AutomationTarget, AutomationCurve?>()
    private var workingFrom: Project? = null
    private var workingWrites = -1

    private var watch: Job? = null
    private val snapshot = TransportSnapshot()
    private val thinner = ThinPoints()
    private var xs = FloatArray(0)
    private var keep = BooleanArray(0)
    private val looked = ArrayList<Stretch>()

    /** Counts every change of the pass, so that [shown] is made once for each. */
    private var version = 0
    private var shownFrom: Project? = null
    private var shownVersion = -1
    private var shownAs: Project? = null

    /**
     * A seek has been asked for and the transport does not read it yet: first the session has not handed it to the
     * engine, then the engine's callback has not taken it, which it does at its next block. Until it has, the
     * transport reads the place playback left, and the place of everything written is [landing] ([here]).
     */
    private var settling = false

    /** Where that seek goes, in beats. */
    private var landing = 0.0

    /** Where the block the transport read last began when the seek was asked for, in beats: the place playback was leaving. */
    private var leaving = 0.0

    /** When the engine was handed the seek ([landed]); null until then. */
    private var handed: TimeMark? = null

    /** The place the watch saw last; not a number before its first look. */
    private var watched = Double.NaN

    /** The settings a hand holds now, which follow no curve meanwhile. */
    val held: Set<AutomationTarget> get() = stretches.keys

    /** True while the watch runs: from the first open stretch to the end of the last. */
    val watching: Boolean get() = watch?.isActive == true

    /** True while a pass has something open or unsaved. */
    val writing: Boolean get() = stretches.isNotEmpty() || writes.isNotEmpty()

    /** True when a hand has had the setting at [target] in the open pass: its control shows the pass, not the document. */
    fun touches(target: AutomationTarget): Boolean = target in touched

    // --- The controls --------------------------------------------------------------------------------------------------

    /** A finger or a pointer went down on the control of [target]. Begins a stretch when the setting is armed and the project plays. */
    fun grip(target: AutomationTarget) {
        hands += target
        val open = stretches[target]
        if (open != null) {
            open.gripped = true // a run of steps that a hand now holds ends with the hand, not with the half second
            return
        }
        val document = host.document ?: return
        if (!host.writable || !armed.isArmed(target)) return
        begin(document, target, gripped = true)
    }

    /** The last finger or pointer left the control of [target]: its stretch ends here. */
    fun release(target: AutomationTarget) {
        hands -= target
        val stretch = stretches[target] ?: return
        val document = host.document ?: return forget()
        finish(document, stretch, end = here(document), returns = true)
    }

    // --- The session ---------------------------------------------------------------------------------------------------

    /**
     * What is left of [edit] for the editor once the moves of the settings being written are taken out of it: the
     * edit itself when it moves none, null when it does nothing else. A taken move is a sample of its stretch and has
     * gone to the engine by the setter the edit would have used (contracts/document-and-session.md §6, "A move").
     */
    fun take(edit: ProjectEdit): ProjectEdit? {
        if (stretches.isEmpty() && !host.writable) return edit
        return when (edit) {
            is SetGain -> edit.takeIf { !moved(AutomationTarget.TrackVolume(edit.id), edit.gainDb.value) }
            is SetPan -> edit.takeIf { !moved(AutomationTarget.TrackPan(edit.id), edit.pan.percent.toFloat()) }
            is SetMasterVolume -> edit.takeIf { !moved(AutomationTarget.MasterVolume, edit.volume.value.toFloat()) }
            is AdjustEffect -> knobs(edit)
            // Settings given as a whole (a preset, a band's type, a switch inside the settings) are no move of a control.
            is SetEffectSettings -> edit
            is AddAutomationPoint, is MoveAutomationPoints, is RemoveAutomationPoints, is SetAutomationBend, is SetAutomationOn,
            is ClearAutomation, is RecordAutomation -> edit
            is AddEffect, is RemoveEffect, is MoveEffect, is SetEffectOn, is SetRackOn, is SetMuted, is SetSoloed -> edit
            is AddTrack, is AddDrumTrack, is MoveTrack, is DeleteTrack, is ImportClips -> edit
            is SetTempo, is SetTimeSignature, is SplitClip, is MoveClip, is DeleteClip, is RecordTake, is SetFollowsTempo -> edit
            is AddPatternClip, is DuplicatePatternClip, is SetPatternClipLength, is SetHit, is PaintHit, is SetPattern, is SetPatternLength,
            is SetKit, is SetSwing, is SetSoundGain, is SetSoundMuted, is SetSoundSoloed -> edit
            is RenameTrack, is SetLabel, is RenameProject, is SetDescription, is SetKey, is SetCountIn -> edit
        }
    }

    /**
     * [document] with the pass laid over it: each written setting has its working curve, and each held one the value
     * its hand holds it at and no curve to follow. The document itself while no pass is open. The same object until
     * the document or the pass changes.
     */
    fun shown(document: Project): Project {
        if (stretches.isEmpty() && writes.isEmpty()) return document
        val last = shownAs
        if (last != null && document === shownFrom && version == shownVersion) return last
        var next = document
        for (target in written) next = next.withAutomation(target, working(document, target))
        for (stretch in stretches.values) {
            next = next.withPlain(stretch.target, stretch.value)
            val curve = next.automation(stretch.target)
            if (curve != null && curve.on) next = next.withAutomation(stretch.target, curve.copy(on = false))
        }
        shownFrom = document
        shownVersion = version
        shownAs = next
        return next
    }

    /** The working curve of each setting this pass has written, for the screens; empty outside a pass. */
    fun workingCurves(document: Project): PersistentMap<AutomationTarget, AutomationCurve> {
        var curves = persistentMapOf<AutomationTarget, AutomationCurve>()
        for (target in written) curves = curves.putting(target, working(document, target) ?: continue)
        return curves
    }

    /** The working curve of [target] ([WorkingCurve.of]), made once for a document and the stretches the pass has finished. */
    private fun working(document: Project, target: AutomationTarget): AutomationCurve? {
        if (document !== workingFrom || writes.size != workingWrites) {
            working.clear()
            workingFrom = document
            workingWrites = writes.size
        }
        if (working.containsKey(target)) return working[target]
        return WorkingCurve.of(document, target, writes).also { working[target] = it }
    }

    /** The samples of the stretch that is being written to [target]: what the setting's lane draws growing (spec FR-035). */
    fun writing(target: AutomationTarget): WritingSource = Source(target)

    /**
     * The session is about to move the playhead to [to] while the project plays: each open stretch ends at the place
     * playback is leaving, without a return, and its control, still held, begins another at [to] (spec FR-037). Until
     * the transport reads the new place, moves are written at [to], and a stretch that begins or ends stands there.
     */
    fun jump(to: Beats) {
        val document = host.document ?: return forget()
        // The place playback is leaving: where an earlier seek was going while that one is still on its way.
        val left = here(document)
        if (stretches.isNotEmpty()) jumped(document, left = left, to = to.value)
        settling = true
        landing = to.value
        leaving = block(document)
        handed = null
    }

    /**
     * The engine has been handed the seek [jump] announced. Its callback takes it at the next block: from here on the
     * recorder watches the transport for the new place ([here]).
     */
    fun landed() {
        if (!settling) return
        handed = clock.markNow()
        watched = Double.NaN
    }

    /**
     * The document changed under an open pass (an edit, an undo, a redo): what was being written to a setting that is
     * not there any more is dropped (a removed track or effect), and the working curves are fitted into the document
     * as it is now.
     */
    fun documentChanged() {
        if (stretches.isEmpty() && writes.isEmpty()) return
        val document = host.document ?: return forget()
        val open = stretches.values.iterator()
        while (open.hasNext()) if (document.scale(open.next().target) == null) open.remove()
        writes.removeAll { document.scale(it.target) == null }
        written.retainAll { document.scale(it) != null }
        touched.retainAll { document.scale(it) != null }
        version++
        if (stretches.isEmpty()) stopWatch()
        host.passChanged()
    }

    /**
     * Playback pauses, stops or has reached the end (spec FR-036): open stretches end as a release ends them, and
     * everything the pass wrote goes to the document as one step. The written settings are disarmed and named in a
     * notice; a setting that was armed and not touched stays armed. Called before the engine is paused, while the
     * transport still reads where playback is.
     */
    fun passEnded() {
        if (stretches.isEmpty() && writes.isEmpty() && touched.isEmpty()) {
            // Playback stops here: a seek that was on its way matters to no stretch any more.
            settling = false
            handed = null
            return
        }
        val document = host.document ?: return forget()
        PerfTrace.section(PerfSection.AUTOMATION_PASS_END) {
            val end = here(document)
            looked.clear()
            looked.addAll(stretches.values)
            stretches.clear()
            // A setting whose curve took nothing of its last stretch: said after the pass's own notice, which would
            // otherwise take its place unseen (one notice waits at a time).
            var full: AutomationTarget? = null
            for (index in looked.indices) {
                val stretch = looked[index]
                if (end(document, stretch, maxOf(end, stretch.last), returns = true) == Ended.Full && full == null) full = stretch.target
            }
            looked.clear()
            val pass = writes.toPersistentList()
            val inHand = touched.toList()
            endPass()
            host.passChanged()
            val rejection = if (pass.isEmpty()) null else host.commit(RecordAutomation(pass))
            val now = host.document ?: return
            val recorded = if (rejection == null) targetsOf(pass) else emptyList()
            // The editor fits the pass in as the recorder did, so it refuses only what changed under the pass since: points
            // that an undo or a redo brought back to a curve that then has no room. Nothing of the pass is written then.
            if (rejection == EditRejection.AutomationPointLimit && full == null) full = pass.first().target
            for (index in inHand.indices) {
                val target = inHand[index]
                // The edit has given the engine the curves it wrote; a setting it did not write gets its own back.
                if (target !in recorded) host.sendCurve(now, target)
                // And each its stored value, which the hand's last one stood in for.
                host.sendValue(now, target)
            }
            if (recorded.isNotEmpty()) {
                armed.disarm(recorded)
                host.recorded(recorded.toImmutableList(), from = pass.minOf { it.from }, to = pass.maxOf { it.to })
            }
            full?.let(host::curveFull)
        }
    }

    /** A count-in starts (spec FR-038): an open pass ends first, then nothing stays armed. */
    fun countInStarted() {
        passEnded()
        armed.disarmAll()
    }

    /** The project closed, or there is none: nothing of a pass is kept, no hand is remembered and nothing is sent. */
    fun forget() {
        hands.clear()
        endPass()
    }

    /** Nothing of the pass is kept. The hands that are down stay down. */
    private fun endPass() {
        stretches.clear()
        writes.clear()
        written.clear()
        touched.clear()
        version++
        shownFrom = null
        shownAs = null
        working.clear()
        workingFrom = null
        settling = false
        handed = null
        stopWatch()
    }

    // --- A stretch -----------------------------------------------------------------------------------------------------

    /** Begins a stretch of [target] where the engine is now, with the value the setting has there; null when it names no setting. */
    private fun begin(document: Project, target: AutomationTarget, gripped: Boolean): Stretch? {
        val over = shown(document)
        val scale = over.scale(target) ?: return null
        val at = here(document)
        val value = over.followed(target)?.valueAt(Beats(at), scale) ?: over.plain(target) ?: return null
        val stretch = Stretch(target, scale, gripped, clock.markNow())
        stretch.start(at, value)
        stretches[target] = stretch
        touched += target
        version++
        // The value first, then the curve leaves: the control now drives the sound (§6, "Grip").
        val inHand = shown(document)
        host.sendValue(inHand, target)
        host.sendCurve(inHand, target)
        if (watch == null) watch = scope.launch(CoroutineName("automationWatch")) { watchStretches() }
        return stretch
    }

    /** A move of the setting at [target] to [value]; false when the setting is not being written and is not armed to be. */
    private fun moved(target: AutomationTarget, value: Float): Boolean {
        val document = host.document ?: return false
        val stretch = stretches[target] ?: run {
            if (!host.writable || !armed.isArmed(target)) return false
            // A hand that went down before the project played holds the stretch its first move begins (spec FR-032).
            begin(document, target, gripped = target in hands) ?: return false
        }
        PerfTrace.section(PerfSection.AUTOMATION_WRITE_FRAME) {
            stretch.add(here(document), value, holdGap(document))
            stretch.moved = clock.markNow()
        }
        version++
        host.sendValue(shown(document), target)
        return true
    }

    /** The knobs of [edit] that are being written, taken out of it ([take]). */
    private fun knobs(edit: AdjustEffect): ProjectEdit? {
        val document = host.document ?: return edit
        val effect = document.effect(edit.target, edit.id) ?: return edit
        val type = effect.type ?: return edit
        var rest = edit.settings
        var left = edit.moved
        for (key in edit.moved) {
            val setting = key.settingOf(type) ?: continue
            if (!moved(AutomationTarget.EffectKnob(edit.target, edit.id, key), setting.valueIn(edit.settings))) continue
            rest = setting.withValue(rest, setting.valueIn(effect.settings))
            left = left.removing(key)
        }
        return when {
            left.size == edit.moved.size -> edit
            left.isEmpty() && rest == effect.settings -> null
            else -> edit.copy(settings = rest, moved = left)
        }
    }

    /** Ends [stretch] at [end]: its write joins the pass and the setting follows its working curve from here. */
    private fun finish(document: Project, stretch: Stretch, end: Double, returns: Boolean) {
        val target = stretch.target
        stretches.remove(target)
        val ended = end(document, stretch, maxOf(end, stretch.last), returns)
        val now = shown(document)
        // The curve first: once the engine has it, the stored value under it changes nothing that sounds.
        host.sendCurve(now, target)
        if (ended != Ended.Written) host.sendValue(now, target)
        if (ended == Ended.Full) host.curveFull(target)
        if (stretches.isEmpty()) stopWatch()
        host.passChanged()
    }

    /**
     * How a stretch ended: its write joined the pass; its setting's curve had no room for it; or there was nothing to
     * write, because playback never ran through it or its setting is not there any more.
     */
    private enum class Ended { Written, Full, Nothing }

    /**
     * Thins [stretch], which ended at [end], and adds its write to the pass. The caller says that a curve was full
     * ([Host.curveFull]) when it has no other notice to post after it.
     */
    private fun end(document: Project, stretch: Stretch, end: Double, returns: Boolean): Ended {
        version++
        // `documentChanged` drops the stretch of a setting that is removed, so this is a document read in between.
        if (document.plain(stretch.target) == null) return Ended.Nothing
        // A hand that lets go where a jump has just set its stretch down held the setting through no time of the project.
        if (stretch.count <= 1 && end <= stretch.from) return Ended.Nothing
        stretch.hold(end)
        val write = written(document, stretch, returns) ?: return Ended.Full
        writes += write
        written += stretch.target
        return Ended.Written
    }

    /** An open stretch that is not to be written (its setting was disarmed): the setting is the document's again. */
    private fun drop(document: Project, stretch: Stretch) {
        val target = stretch.target
        stretches.remove(target)
        version++
        val now = shown(document)
        host.sendCurve(now, target)
        host.sendValue(now, target)
        if (stretches.isEmpty()) stopWatch()
    }

    /** The playhead went from [left] to [to] under the open stretches: each ends at [left] and begins again at [to]. */
    private fun jumped(document: Project, left: Double, to: Double) {
        looked.clear()
        looked.addAll(stretches.values)
        for (index in looked.indices) {
            val old = looked[index]
            if (end(document, old, maxOf(left, old.last), returns = false) == Ended.Full) host.curveFull(old.target)
            val next = Stretch(old.target, old.scale, old.gripped, old.moved)
            next.start(to, old.value)
            stretches[old.target] = next
        }
        looked.clear()
        version++
        host.passChanged()
    }

    // --- What a stretch wrote ------------------------------------------------------------------------------------------

    /**
     * The write of [stretch]: its samples thinned to [TOLERANCE] of the travel and to [MOST_IN_A_BAR] points a bar
     * (spec SC-004), then the return (spec FR-033). Thinned further, with the tolerance doubled, while the setting's
     * curve would pass its 4 000 points with it; null when the points outside the stretch leave no room at all.
     */
    private fun written(document: Project, stretch: Stretch, returns: Boolean): AutomationWrite? {
        val target = stretch.target
        val plain = document.plain(target) ?: return null
        val base = working(document, target)
        val count = stretch.count
        if (xs.size < count) {
            xs = FloatArray(stretch.beats.size)
            keep = BooleanArray(stretch.beats.size)
        }
        val from = stretch.from
        for (index in 0 until count) xs[index] = (stretch.beats[index] - from).toFloat()
        val barBeats = document.stepGrid.barBeats
        var tolerance = TOLERANCE
        repeat(MOST_DOUBLINGS) {
            thin(stretch, tolerance, barBeats)
            val points = points(stretch, base, returns)
            val write = AutomationWrite(target, Beats(from), points.last().beats, points)
            if (AutomationSplice.apply(base, plain, write, stretch.scale).points.size <= AutomationCurve.MAX_POINTS) return write
            tolerance *= 2
        }
        return null
    }

    /**
     * Marks in [keep] the samples of [stretch] that stay. A bar that keeps more than [MOST_IN_A_BAR] is thinned again
     * by itself, from its own first sample to its last, which both stay then. They did not before, so the two lines
     * that reach them from the nearest samples kept in the bars either side are others than the first thinning
     * measured, and a calm bar could leave its samples by twice the tolerance along them. Each of the two is thinned
     * again at [tolerance]; where that keeps a sample more in the bars before, those are counted again from the first
     * of them. A calm bar beside a busy one stays within the tolerance, and no bar keeps more than the most (spec SC-004).
     */
    private fun thin(stretch: Stretch, tolerance: Float, barBeats: Double) {
        val count = stretch.count
        val ys = stretch.travels
        thinner.within(xs = xs, ys = ys, count = count, tolerance = tolerance, keep = keep)
        var first = 0
        while (first < count) {
            val bar = floor(stretch.beats[first] / barBeats)
            var last = first
            var kept = if (keep[first]) 1 else 0
            while (last + 1 < count && floor(stretch.beats[last + 1] / barBeats) == bar) {
                last++
                if (keep[last]) kept++
            }
            var next = last + 1
            if (kept > MOST_IN_A_BAR) {
                thinner.atMost(xs = xs, ys = ys, first = first, last = last, tolerance = tolerance * 2, most = MOST_IN_A_BAR, keep = keep)
                var after = last + 1
                while (after < count && !keep[after]) after++
                if (after < count && after > last + 1) thinner.within(xs = xs, ys = ys, first = last, last = after, tolerance = tolerance, keep = keep)
                var before = first - 1
                while (before >= 0 && !keep[before]) before--
                // Two kept are the line's own ends: only a sample kept between them sends the count back, so it comes back here once.
                if (before in 0 until first - 1 && thinner.within(xs = xs, ys = ys, first = before, last = first, tolerance = tolerance, keep = keep) > 2) {
                    val earlier = floor(stretch.beats[before] / barBeats)
                    next = before
                    while (next > 0 && floor(stretch.beats[next - 1] / barBeats) == earlier) next--
                }
            }
            first = next
        }
    }

    /**
     * The kept samples of [stretch] as points, and after them the way back to [base], the curve that was there, when
     * that has points after the stretch's end: a straight stretch that reaches it a sixteenth note later (spec
     * FR-033), or, where playback left the place ([returns] false), its value at the end itself, so that what lies
     * after plays as it did (spec FR-034). Without later points the last value holds.
     */
    private fun points(stretch: Stretch, base: AutomationCurve?, returns: Boolean): PersistentList<AutomationPoint> {
        val points = ArrayList<AutomationPoint>()
        for (index in 0 until stretch.count) if (keep[index]) points.place(stretch.beats[index], stretch.values[index])
        val end = stretch.last
        if (base != null && base.points.isNotEmpty() && base.points.last().beats.value > end) {
            val back = if (returns) end + SIXTEENTH else end
            points.place(back, base.valueAt(Beats(back), stretch.scale))
        }
        return points.toPersistentList()
    }

    /** Adds a point; a place holds two at most, the value it was reached with and the one it was left with. */
    private fun ArrayList<AutomationPoint>.place(beats: Double, value: Float) {
        val count = size
        if (count > 0 && this[count - 1].beats.value == beats) {
            if (this[count - 1].value == value) return
            if (count > 1 && this[count - 2].beats.value == beats) {
                this[count - 1] = AutomationPoint(Beats(beats), value)
                return
            }
        }
        add(AutomationPoint(Beats(beats), value))
    }

    private fun targetsOf(pass: List<AutomationWrite>): List<AutomationTarget> {
        val targets = LinkedHashSet<AutomationTarget>()
        for (write in pass) targets += write.target
        return targets.toList()
    }

    // --- The place and the watch ---------------------------------------------------------------------------------------

    /**
     * The place the engine is rendering now, in beats (contracts/document-and-session.md §8): the last block's first
     * frame and the frames since that block's time, held to one block ahead. The time since the block is the engine's
     * own reading of its clock: what it gives as the audible place is that frame and that time less the output's
     * latency, so the latency added back is the place being rendered, with no second clock to agree with.
     */
    private fun place(document: Project): Double {
        host.readTransport(snapshot)
        val rate = snapshot.sampleRate
        if (rate <= 0) return 0.0
        val block = snapshot.positionFrames.toDouble()
        var frames = block
        if (snapshot.playing) {
            val rendering = (snapshot.audiblePositionSeconds + snapshot.latencyNanos / NANOS_PER_SECOND) * rate
            frames = rendering.coerceIn(block, block + MAX_BLOCK_FRAMES)
        }
        return frames / rate * document.tempo.bpm / SECONDS_PER_MINUTE
    }

    /** Where the block the transport read last began, in beats: [place] before the time since that block is added. */
    private fun block(document: Project): Double {
        val rate = snapshot.sampleRate
        return if (rate <= 0) 0.0 else snapshot.positionFrames.toDouble() / rate * document.tempo.bpm / SECONDS_PER_MINUTE
    }

    /**
     * The place of what is written now: where the engine is rendering ([place]), and while a seek is on its way
     * ([settling]) the place it goes to. The engine takes a seek in its callback, a block after it was handed it, and
     * the transport reads the old place until then; whether it has is read off the block the transport names. A seek
     * back has been taken once that block lies before the one playback was leaving, a seek ahead once it lies at the
     * place asked for. After [SEEK_PATIENCE] the transport is believed whatever it reads, so nothing waits for a seek
     * the engine never made.
     */
    private fun here(document: Project): Double {
        val at = place(document)
        if (!settling) return at
        val since = handed ?: return landing
        val block = block(document)
        val taken = when {
            landing < leaving -> block < leaving - SEEK_SLACK_BEATS
            landing > leaving -> block >= landing - SEEK_SLACK_BEATS
            else -> true
        }
        if (!taken && since.elapsedNow() < SEEK_PATIENCE) return landing
        settling = false
        handed = null
        watched = Double.NaN
        return at
    }

    /** Two samples further apart than this, in beats, are a value that stood and then changed, not a glide. */
    private fun holdGap(document: Project): Double = HOLD_GAP_SECONDS * document.tempo.bpm / SECONDS_PER_MINUTE

    private suspend fun watchStretches() {
        while (true) {
            delay(watchIntervalMs)
            look()
        }
    }

    /** One look of the watch: the repeat passing, a run of steps that has ended, a setting that was disarmed. */
    private fun look() {
        val document = host.document ?: return
        if (!host.writable) return // the session ends the pass itself
        val at = here(document)
        if (!settling) {
            val before = watched
            if (!before.isNaN() && at < before - WRAP_SLACK_BEATS) {
                val span = host.repeatSpan(before)
                jumped(document, left = span?.endBeats ?: before, to = span?.startBeats ?: at)
            }
            watched = at
        }
        looked.clear()
        looked.addAll(stretches.values)
        for (index in looked.indices) {
            val stretch = looked[index]
            if (!armed.isArmed(stretch.target)) {
                drop(document, stretch)
            } else if (!stretch.gripped && stretch.moved.elapsedNow() >= STEP_HOLD) {
                finish(document, stretch, end = at, returns = true)
            }
        }
        looked.clear()
    }

    private fun stopWatch() {
        watch?.cancel()
        watch = null
        watched = Double.NaN
    }

    /** One setting from a touch to its release: the samples in three growing arrays. */
    private class Stretch(val target: AutomationTarget, val scale: SettingScale, var gripped: Boolean, var moved: TimeMark) {
        /** The ends of the scale's range as plain numbers, read once: a range hands its ends out boxed, and a sample is taken at every move. */
        private val lowest = scale.range.start
        private val highest = scale.range.endInclusive

        var beats = DoubleArray(INITIAL_SAMPLES)
            private set
        var values = FloatArray(INITIAL_SAMPLES)
            private set
        var travels = FloatArray(INITIAL_SAMPLES)
            private set
        var count = 0
            private set

        /** The value the hand holds the setting at now, in the setting's unit. */
        var value = 0f
            private set

        val from: Double get() = beats[0]
        val last: Double get() = beats[count - 1]

        fun start(place: Double, value: Float) {
            this.value = value.coerceIn(lowest, highest)
            put(place, this.value)
        }

        /** A move to [value] at [place]. After more than [holdGap] beats without one the old value is written to stand until here. */
        fun add(place: Double, value: Float, holdGap: Double) {
            val at = maxOf(place, last)
            val next = value.coerceIn(lowest, highest)
            if (next != this.value && at - last > holdGap) put(at, this.value)
            this.value = next
            put(at, next)
        }

        /** The value stood until [end]. */
        fun hold(end: Double) {
            if (end > last) put(end, value)
        }

        /** A place holds two samples at most: the value it was reached with and the one it was left with. */
        private fun put(at: Double, value: Float) {
            if (count > 0 && beats[count - 1] == at) {
                if (values[count - 1] == value) return
                if (count > 1 && beats[count - 2] == at) {
                    values[count - 1] = value
                    travels[count - 1] = scale.travelOf(value)
                    return
                }
            }
            if (count == beats.size) {
                beats = beats.copyOf(count * 2)
                values = values.copyOf(count * 2)
                travels = travels.copyOf(count * 2)
            }
            beats[count] = at
            values[count] = value
            travels[count] = scale.travelOf(value)
            count++
        }
    }

    /** What the lane of one setting reads of its open stretch; the stretch is looked up once a frame, in [count]. */
    private inner class Source(private val target: AutomationTarget) : WritingSource {
        private var stretch: Stretch? = null

        /** The samples the stretch holds, and the place being rendered when it lies past the last of them. */
        private var taken = 0
        private var now = 0.0
        private var asked = false
        private var askedAt = 0L

        /**
         * A value that stands is written when it next changes or the hand lets go, so between two moves the stretch
         * holds nothing new: the source gives one sample more, the held value at the place being rendered, and the
         * lane draws the stretch up to the playhead at every frame (spec FR-035). The transport is read once a frame.
         */
        override fun count(frameNanos: Long): Int {
            val open = stretches[target]
            stretch = open
            taken = open?.count ?: 0
            if (open == null || taken == 0) return 0
            if (!asked || frameNanos != askedAt) {
                // Until the transport reads a seek's new place the stretch stands where the seek goes ([here]), at its last sample.
                val document = host.document
                now = if (document != null) here(document) else open.last
                asked = true
                askedAt = frameNanos
            }
            return if (now > open.last) taken + 1 else taken
        }

        override fun beatsAt(index: Int): Double = if (index >= taken) now else stretch?.beats?.get(index) ?: 0.0

        override fun travelAt(index: Int): Float = if (taken == 0) 0f else stretch?.travels?.get(minOf(index, taken - 1)) ?: 0f
    }

    companion object {
        /** How often the watch looks while a stretch is open: once a frame at 60 Hz. */
        const val WATCH_INTERVAL_MS = 16L

        /** What thinning may take a stretch away from its samples, as a part of the control's travel (spec SC-004, research R17). */
        const val TOLERANCE = 0.009f

        /** The most points a bar keeps (spec SC-004). */
        const val MOST_IN_A_BAR = 16

        /** A sixteenth note in beats: how long the return to the old curve takes (spec FR-033). */
        const val SIXTEENTH = 0.25

        /** A run of steps from the keys or the wheel ends this long after its last (spec FR-032). */
        val STEP_HOLD = 500.milliseconds

        /**
         * The engine's largest block (`kMaxBlockFrames`): how far ahead of the last block's first frame a place may be
         * read. The snapshot does not say how long the block is, so "one block" is the longest there is.
         */
        const val MAX_BLOCK_FRAMES = 4096.0

        private const val HOLD_GAP_SECONDS = 0.04
        private const val WRAP_SLACK_BEATS = 0.25

        /** How far the block the transport names may stand from a seek's two places and still be told from them: frames' rounding. */
        private const val SEEK_SLACK_BEATS = 0.001

        /** How long a seek that was handed to the engine is waited for: twice what the engine promises for it. */
        private val SEEK_PATIENCE = 200.milliseconds
        private const val MOST_DOUBLINGS = 9
        private const val INITIAL_SAMPLES = 256
        private const val NANOS_PER_SECOND = 1e9
        private const val SECONDS_PER_MINUTE = 60.0
    }
}
