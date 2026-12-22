package audio.tembra.ui.pads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import audio.tembra.core.drums.BeatPresets
import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Drums
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.PadsRequest
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.PatternClipSpan
import audio.tembra.core.drums.PatternFill
import audio.tembra.core.drums.PatternOnShow
import audio.tembra.core.drums.StepAddress
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.drums.Swing
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.AddPatternClip
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.DrumEdit
import audio.tembra.core.project.DuplicatePatternClip
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.PaintHit
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.SetKit
import audio.tembra.core.project.SetPattern
import audio.tembra.core.project.SetPatternClipLength
import audio.tembra.core.project.SetPatternLength
import audio.tembra.core.project.SetSoundGain
import audio.tembra.core.project.SetSoundMuted
import audio.tembra.core.project.SetSoundSoloed
import audio.tembra.core.project.SetSwing
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.drumTracks
import audio.tembra.core.project.findPatternClip
import audio.tembra.core.project.findTrack
import audio.tembra.core.project.hasDrums
import audio.tembra.core.project.spans
import audio.tembra.core.project.stepGrid
import audio.tembra.core.project.trackOf
import audio.tembra.data.metronome.MetronomePreferences
import audio.tembra.data.projects.PadsViewState
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.effects.NestedTransport
import audio.tembra.ui.metronome.TapCaption
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionMessage
import audio.tembra.ui.session.SessionState
import audio.tembra.ui.session.TransportTelemetry
import audio.tembra.ui.timeline.Selection
import audio.tembra.ui.timeline.TempoEditor
import audio.tembra.ui.timeline.TimelineCopy
import audio.tembra.ui.timeline.TimelineMessage
import audio.tembra.ui.transport.MetronomeSheetController
import audio.tembra.ui.transport.MetronomeSheetUi
import audio.tembra.ui.transport.RecordButtonState
import audio.tembra.ui.transport.TransportUiState
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.floor

/**
 * The drum sequencer's state holder (feature 014, data-model §4.2; contracts/pads-ui.md §2, §3, §6;
 * contracts/document-and-session.md §3, §4): one renderable [uiState] from the session's state and [PadsViewStore],
 * the intents as functions, and the mode and the keyboard's cursor as its own state. Pads has no content of its own:
 * every edit is the session's, so Timeline, the history, the save and the engine follow by the session's own rules.
 *
 * Which pattern is on show is `PatternOnShow.resolve` of the project, what Timeline asked for, the pattern last on
 * show and the playhead. The rule is a pure function, and [uiState] maps it from what it is given; what makes a
 * pattern stay on show while the playhead moves on is that each result is remembered in the store before the mapping
 * runs ([settle]). A track asked for is kept for as long as its own empty state lasts and never afterwards.
 *
 * The repeat (spec FR-053 to FR-055) is the session's and the engine's; this ViewModel only says which pattern clip
 * repeats ([holdRepeat]): the one on show while Pads is on show and Loop is on, and none otherwise. It says so
 * whenever one of the three may have changed, and the session sends the engine nothing for a clip it already holds.
 *
 * `kotlin-concurrency-and-flow`: [uiState] is the one renderable state, shared while the screen collects it and five
 * seconds beyond, so a rotation does not map everything again; the intents never read it, they act on the sources of
 * truth. The launches are named and owned by this ViewModel's scope, and none is made by the
 * constructor: `pollPosition` and `observeMetronomePreferences` in the two parts while the screen is shown,
 * `observeMessages` (the session's one-shot messages, which go to the one screen in front), `observeOverload` and
 * `saveViewState` (the store's state written to the project's `view.json` half a second after its last change, and at
 * once when the screen is left). The snackbar's message is state, not an event: it is rendered, it outlives a change
 * of what is on show, and the screen says when it left.
 */
@Inject
@ContributesIntoMap(AppScope::class)
@ViewModelKey
class PadsViewModel(private val session: ProjectSession, private val store: PadsViewStore, preferences: MetronomePreferences) : ViewModel() {

    /** Timeline's transport bar without Record (spec FR-003). */
    private val transport = NestedTransport(session, viewModelScope, record = RecordButtonState.Hidden)

    /** The metronome settings sheet the transport bar's metronome button opens, the Timeline's own (shared controller). */
    val metronome = MetronomeSheetController(session, preferences, viewModelScope)
    val metronomeUi: StateFlow<MetronomeSheetUi?> = metronome.ui.stateIn(viewModelScope, SharingStarted.Eagerly, metronome.current)

    /** What is this ViewModel's alone: never saved, never in the history (spec FR-039, FR-061). */
    private data class Local(
        val mode: PadsMode = PadsMode.Steps,
        val cursor: StepCursor? = null,
        val message: PadsMessage? = null,
        /** What Timeline asked Pads to show, kept while the empty state of the track it names lasts. */
        val asked: PadsRequest? = null,
    )

    private val local = MutableStateFlow(Local(asked = store.takeRequest()))

    private var messagesJob: Job? = null
    private var overloadJob: Job? = null
    private var saveJob: Job? = null

    /** Pads is on show: between [screenVisible] with true and with false. Only then does a pattern repeat. */
    private var onShow = false

    /** The session's state, each one remembered before it is mapped: the store holds the project's view and the pattern on show. */
    private val settled: Flow<SessionState> = session.state.onEach(::settle)

    /** Everything but the bar's 10 Hz position: mapped again only when the document, the view or this ViewModel's own state changes. */
    private val screen: Flow<PadsUiState> = combine(settled, store.state, local) { state, saved, own -> map(state, saved, own, transport.current) }

    val uiState: StateFlow<PadsUiState> = combine(screen, transport.state) { state, bar -> state.with(bar) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), opening { present() })

    /** Draw-phase handle on the transport: the sounding step, the pulses and the bar's readout read it once per frame. */
    val telemetry: TransportTelemetry get() = transport.telemetry

    private val _tapCaption = MutableStateFlow<TapCaption>(TapCaption.Rest)

    /** The caption of the tempo dialog's tap button, read by the dialog alone while it is open. */
    val tapCaption: StateFlow<TapCaption> = _tapCaption.asStateFlow()

    private val tempoEditor = TempoEditor(
        scope = viewModelScope,
        editable = { !session.state.value.recording.takeRunning },
        edit = { edit(it) },
        closeEditGroup = session::closeEditGroup,
        onCaption = { _tapCaption.value = it },
    )

    /**
     * Pads is shown ([visible]) or left. Shown, it takes what Timeline asked for meanwhile, mirrors the position, takes
     * the session's messages and saves its view; left, it ends an open undo step and saves at once. Leaving never stops
     * playback.
     */
    fun screenVisible(visible: Boolean) {
        transport.shown(visible)
        metronome.shown(visible)
        onShow = visible
        if (visible) {
            store.takeRequest()?.let { request ->
                local.update { it.copy(asked = request) }
            }
            // What is on show now is settled before it is said to repeat: what Timeline asked for, or the rule's answer.
            settle(session.state.value)
            if (messagesJob == null) messagesJob = viewModelScope.launch(CoroutineName("observeMessages")) { observeMessages() }
            if (overloadJob == null) overloadJob = viewModelScope.launch(CoroutineName("observeOverload")) { observeOverload() }
            if (saveJob == null) saveJob = viewModelScope.launch(CoroutineName("saveViewState")) { saveWhenChanged() }
        } else {
            messagesJob?.cancel()
            messagesJob = null
            overloadJob?.cancel()
            overloadJob = null
            saveJob?.cancel()
            saveJob = null
            session.closeEditGroup()
            saveViewState()
            holdRepeat(null) // playback runs straight on behind another screen (spec FR-057)
            local.update { it.copy(mode = PadsMode.Steps) } // Steps whenever the sequencer opens (spec FR-039)
        }
    }

    override fun onCleared() = saveViewState()

    // --- The tempo pill (spec FR-029; feature 009 FR-036): Timeline's tempo dialog over the same project ---------------

    /** The dialog's live drag: the project follows at once. */
    fun tempoDragging(tempo: Tempo) = tempoEditor.dragging(tempo)

    /** "Done": the drag ends as one undo step. */
    fun tempoCommit(tempo: Tempo) = tempoEditor.commit(tempo)

    /** A tap on the dialog's tap button. */
    fun tapTempo(atNanos: Long) = tempoEditor.tap(atNanos)

    // --- Without a pattern (contracts/pads-ui.md §3) -----------------------------------------------------------------

    /** "Add drum track": a drum track with one pattern from the playhead's bar, shown here and left selected for Timeline (spec FR-008). */
    fun addDrumTrack() = opening {
        val add = AddDrumTrack(atBeats = session.positionBeats())
        if (!edit(add)) return@opening
        store.leaveForTimeline(Selection.TrackSelected(add.trackId))
        show(add.clipId)
    }

    /**
     * "Add pattern": a pattern clip from the playhead's bar on the track whose empty state is on show, or on the track
     * of the pattern on show; shown here and left selected for Timeline (spec FR-024).
     */
    fun addPattern() = opening {
        val project = session.state.value.project ?: return@opening
        val track = when (val onShow = resolve(project, local.value.asked)) {
            is PatternOnShow.NoPattern -> onShow.track
            is PatternOnShow.Shown -> onShow.track
            PatternOnShow.NoDrumTrack -> return@opening
        }
        val add = AddPatternClip(track, atBeats = session.positionBeats())
        if (!edit(add)) return@opening
        store.leaveForTimeline(Selection.ClipSelected(track, add.clipId))
        show(add.clipId)
    }

    /** The picker's choice, and the snackbar's "Show": the pattern of [clip] is on show. */
    fun selectPattern(clip: ClipId) = show(clip)

    /**
     * "Duplicate": directly after the clip on show a copy with a pattern of its own, shown here and left selected for
     * Timeline; one undo step. Without a bar of room it is refused and the snackbar says why (spec FR-023).
     */
    fun duplicatePattern() {
        val shown = shownNow() ?: return
        val duplicate = DuplicatePatternClip(shown.clip.id)
        if (!edit(duplicate)) return
        store.leaveForTimeline(Selection.ClipSelected(shown.track.id, duplicate.newId))
        show(duplicate.newId)
    }

    // --- The pattern's bars (contracts/pads-ui.md §4; spec FR-027, FR-030, FR-034) -----------------------------------

    /**
     * "Pattern length": [bars] of 1, 2 or 4, one undo step; the clip's length on Timeline stays (spec FR-027). Where the
     * pattern gets shorter than the bar on show, its last bar is on show, and stays so when it grows again.
     */
    fun setPatternLength(bars: Int) {
        val shown = shownNow() ?: return
        if (!edit(SetPatternLength(shown.clip.id, bars))) return
        store.update { it.copy(bar = it.bar.coerceAtMost(bars - 1)) }
    }

    /** A bar chip, Page Up and Page Down, or Follow: [bar] of the pattern on show, from 0, is on show; a bar it does not have changes nothing. */
    fun showBar(bar: Int) {
        val shown = shownNow() ?: return
        if (bar !in 0 until shown.pattern.bars) return
        store.update { it.copy(bar = bar) }
    }

    /** The Follow switch (spec FR-034): on, the bar on show turns to the sounding bar. Remembered with the rest of the view. */
    fun follow(on: Boolean) = store.update { it.copy(follow = on) }

    /** The placement's "−": the clip's end to its previous bar line, one undo step; nothing where it is one bar long (spec FR-030). */
    fun shorter() {
        val shown = shownNow() ?: return
        val grid = session.state.value.project?.stepGrid ?: return
        val end = PatternClipSpan.previousEnd(shown.clip, grid) ?: return
        edit(SetPatternClipLength(shown.clip.id, Beats(end.value - shown.clip.startBeats.value)))
    }

    /** The placement's "+": the clip's end to its next bar line, one undo step; nothing where the next clip begins (spec FR-030). */
    fun longer() {
        val shown = shownNow() ?: return
        val project = session.state.value.project ?: return
        val end = PatternClipSpan.nextEnd(shown.clip, project.nextStart(shown.track, shown.clip), project.stepGrid) ?: return
        edit(SetPatternClipLength(shown.clip.id, Beats(end.value - shown.clip.startBeats.value)))
    }

    // --- The step field (contracts/pads-ui.md §6.2, §6.3) ------------------------------------------------------------

    /**
     * A tap or a click on [step] of [sound] in the bar on show: in the Steps mode a hit at Normal, or none where one
     * was; in the Level mode the hit's next level, and nothing for an empty step (spec FR-037, FR-039). A hit that was
     * added or changed is heard while the transport is stopped (FR-041).
     */
    fun stepTap(sound: DrumSound, step: Int) {
        val shown = shownNow() ?: return
        val hit = shown.pattern[StepAddress(sound, shown.bar, step)]
        val level = when (local.value.mode) {
            PadsMode.Steps -> if (hit == null) HitLevel.Normal else null
            PadsMode.Level -> hit?.next() ?: return
        }
        setHit(shown, sound, step, level)
    }

    /** The level menu's choice for a step, or a key: [level], or none for "Remove" (spec FR-040). */
    fun stepLevel(sound: DrumSound, step: Int, level: HitLevel?) {
        setHit(shownNow() ?: return, sound, step, level)
    }

    /** The first step of a paint while no other is under way: what came before is a step of its own (spec FR-038). */
    fun paintStart() = session.closeEditGroup()

    /**
     * One step a paint reached, or a tap made while a paint is under way: [level], or no hit. Every such step since
     * [paintStart] is one undo step with the others. With [audition] the hit is heard while the transport is stopped:
     * the field asks for it once a paint, for the first step it adds.
     */
    fun paint(sound: DrumSound, step: Int, level: HitLevel?, audition: Boolean) {
        val shown = shownNow() ?: return
        PerfTrace.section(PerfSection.PADS_STEP_PAINT) { edit(PaintHit(shown.clip.id, sound, shown.bar, step, level)) }
        if (audition && level != null) session.auditionHit(shown.track.id, sound, level)
    }

    /** The last painting pointer lifted or was taken away: the undo step is complete. */
    fun paintEnd() = session.closeEditGroup()

    // --- Sounds (contracts/pads-ui.md §7) ----------------------------------------------------------------------------

    /** A sound's pad pressed: the sound is selected and heard at once, muted or not, playing or stopped (spec FR-046). */
    fun soundPress(sound: DrumSound) {
        store.update { it.copy(sound = sound) }
        val shown = shownNow() ?: return
        session.triggerSound(shown.track.id, sound, HitLevel.Normal)
    }

    /** A sound's M: the sound is silent in the patterns, or heard again; one undo step (spec FR-048). */
    fun toggleMute(sound: DrumSound) {
        val shown = shownNow() ?: return
        val setting = shown.track.drums?.sounds?.get(sound) ?: return
        edit(SetSoundMuted(shown.track.id, sound, muted = !setting.muted))
    }

    /** A sound's S: while any sound of the track is soloed only its soloed sounds play; one undo step (spec FR-048). */
    fun toggleSolo(sound: DrumSound) {
        val shown = shownNow() ?: return
        val setting = shown.track.drums?.sounds?.get(sound) ?: return
        edit(SetSoundSoloed(shown.track.id, sound, soloed = !setting.soloed))
    }

    /**
     * A sound's level while its control moves: [gainDb] in a track gain's range, silence to +6 dB, held to it; what is
     * no level changes nothing. Every value until [soundGainEnd] is one undo step with the others (spec FR-048).
     */
    fun setSoundGain(sound: DrumSound, gainDb: Float) {
        if (gainDb.isNaN()) return
        val shown = shownNow() ?: return
        edit(SetSoundGain(shown.track.id, sound, gainDb.coerceAtMost(GainDb.MAX)))
    }

    /** The level's move ended: the undo step is complete. */
    fun soundGainEnd() = session.closeEditGroup()

    // --- The kit and the swing (contracts/pads-ui.md §4) -------------------------------------------------------------

    /** The kit picker's choice: the track's kit, heard from the next hits on; one undo step, none for the kit it has (spec FR-045). */
    fun chooseKit(kit: DrumKit) {
        val shown = shownNow() ?: return
        edit(SetKit(shown.track.id, KitRef.of(kit)))
    }

    /**
     * The swing while its stepper moves: [percent], held to 0 to 100. Every value until [swingEnd] is one undo step
     * with the others (spec FR-050).
     */
    fun setSwing(percent: Int) {
        val shown = shownNow() ?: return
        edit(SetSwing(shown.track.id, Swing.clamped(percent)))
    }

    /** The stepper's move ended: the undo step is complete. */
    fun swingEnd() = session.closeEditGroup()

    // --- Beats and the quick tools (spec FR-058 to FR-060) -----------------------------------------------------------

    /**
     * "Beats" (spec FR-058): the beat named [name] for the project's signature replaces the hits and the length of the
     * pattern on show, heard from the engine's next table; the kit, the swing, the sounds and the clip stay. One undo
     * step; a bar on show the beat does not have falls back to its last. A name the signature has no beat for does
     * nothing.
     */
    fun chooseBeat(name: String) {
        val shown = shownNow() ?: return
        val signature = session.state.value.project?.timeSignature ?: return
        val beat = BeatPresets.forSignature(signature).firstOrNull { it.name == name } ?: return
        if (!edit(SetPattern(shown.clip.id, beat.asPattern()))) return
        store.update { it.copy(bar = it.bar.coerceAtMost(beat.bars - 1)) }
    }

    /**
     * A sound's "Fill" (spec FR-059): Normal hits of [sound] on every [every]-th step of every bar, counted from each
     * bar's first, in place of that sound's hits; one undo step. Only the menu's three counts, 1, 2 and 4, are taken.
     */
    fun fill(sound: DrumSound, every: Int) {
        if (every !in FILL_COUNTS) return
        val shown = shownNow() ?: return
        val grid = session.state.value.project?.stepGrid ?: return
        edit(SetPattern(shown.clip.id, PatternFill.every(shown.pattern, sound, every, grid)))
    }

    /** A sound's "Clear" (spec FR-059): every hit of [sound] in the pattern on show removed; one undo step, none for a sound without hits. */
    fun clearSound(sound: DrumSound) {
        val shown = shownNow() ?: return
        if (shown.pattern.hits.keys.none { it.sound == sound }) return
        edit(SetPattern(shown.clip.id, PatternFill.clear(shown.pattern, sound)))
    }

    /**
     * "Clear pattern" (spec FR-060): every hit of the pattern on show removed at once, without a question, and the
     * message "Pattern cleared" whose "Undo" takes the step back. A pattern without hits makes no step and no message.
     */
    fun clearPattern() {
        val shown = shownNow() ?: return
        if (shown.pattern.hits.isEmpty()) return
        if (edit(SetPattern(shown.clip.id, shown.pattern.cleared()))) local.update { it.copy(message = PadsMessage.PatternCleared) }
    }

    // --- The mode, Loop and the keyboard's place ---------------------------------------------------------------------

    fun mode(mode: PadsMode) = local.update { it.copy(mode = mode) }

    /**
     * The Loop switch (spec FR-053): on, playback repeats the repetition of the pattern on show that the playhead is
     * in; off, it runs straight on. Remembered for the project on the device, with the rest of the view.
     */
    fun loop(on: Boolean) {
        store.update { it.copy(loop = on) }
        holdRepeat(shownNow()?.clip?.id)
    }

    // --- The keyboard's cursor (contracts/pads-ui.md §8; spec FR-066) -----------------------------------------------

    /**
     * The cursor one step left ([direction] −1) or right (1) in the bar on show, from where it is shown (the bar's first
     * step while there is none, its last when a shorter bar cut it); it stops at the bar's ends. Read from this
     * ViewModel's own state, not the published one, so keys pressed faster than a frame each count.
     */
    fun moveCursor(direction: Int) {
        val last = lastStep() ?: return
        local.update { own ->
            val from = own.cursor?.step?.coerceAtMost(last) ?: 0
            own.copy(cursor = StepCursor((from + direction).coerceIn(0, last)))
        }
    }

    /** The cursor to the bar's first step, or its [last]. */
    fun cursorToEnd(last: Boolean) {
        val end = lastStep() ?: return
        local.update { it.copy(cursor = StepCursor(if (last) end else 0)) }
    }

    /**
     * The sound above ([direction] −1) or below (1) the selected one, selected without being heard; none past the first
     * or the last sound.
     */
    fun neighbourSound(direction: Int) {
        val sounds = DrumSound.entries
        store.update { it.copy(sound = sounds[(sounds.indexOf(it.sound) + direction).coerceIn(0, sounds.lastIndex)]) }
    }

    /** The last step of a bar in the project's signature; null without a project. */
    private fun lastStep(): Int? = session.state.value.project?.stepGrid?.let { it.stepsPerBar - 1 }

    // --- Undo and redo (contracts/document-and-session.md §3) --------------------------------------------------------

    fun undo() = step(undone = true)

    fun redo() = step(undone = false)

    // --- The snackbar ------------------------------------------------------------------------------------------------

    /** The snackbar's action: "Show" puts the pattern the message names on show; "Undo" takes a cleared pattern's step back. */
    fun messageAction() {
        when (val message = local.value.message) {
            is PadsMessage.Step -> message.show?.let(::show)
            PadsMessage.PatternCleared -> {
                messageDismissed()
                undo()
                return
            }
            is PadsMessage.Refused, is PadsMessage.Overloaded, is PadsMessage.Notice, is PadsMessage.SoundsFailed, null -> Unit
        }
        messageDismissed()
    }

    /** The snackbar showed the message: for the overload notice, no other screen shows it again for this project (spec FR-051). */
    fun messageShown() {
        if (local.value.message is PadsMessage.Overloaded) session.overloadNoticeShown()
    }

    /** The message left the screen. */
    fun messageDismissed() = local.update { it.copy(message = null) }

    // --- Transport (the screen's bar; no Record) ---------------------------------------------------------------------

    fun playPause() = transport.playPause()
    fun skipToStart() = transport.skipToStart()
    fun stepBar(delta: Int) = transport.stepBar(delta)
    fun setMasterVolume(percent: Int) = transport.setMasterVolume(percent)
    fun toggleMetronome() = transport.toggleMetronome()

    // --- The pattern on show -----------------------------------------------------------------------------------------

    /** The pattern on show with what an intent needs of it. */
    private class Shown(val track: Track, val clip: PatternClip, val bar: Int) {
        val pattern: Pattern get() = clip.pattern
    }

    /**
     * The rule of spec FR-005 for [project] now. Beside its arguments it reads the pattern last on show, or else the
     * one the project's saved view names, and the playhead; both only decide while nothing is remembered yet or the
     * remembered clip is gone.
     */
    private fun resolve(project: Project, asked: PadsRequest?): PatternOnShow {
        val last = store.lastShown ?: store.state.value.pattern?.let { project.shown(it) }
        return PatternOnShow.resolve(project, asked, last, session.positionBeats())
    }

    /**
     * Remembers what [state] puts on show, before it is mapped: the store follows the open project, a pattern on show
     * becomes the one last on show, and what Timeline asked for is forgotten unless it is the track whose empty state
     * is on show. Then the pattern on show is the one that repeats ([holdRepeat]). Settling twice changes nothing.
     */
    private fun settle(state: SessionState) {
        val project = state.project ?: return
        // Another project opened: its sequencer opens in the Steps mode (spec FR-039).
        if (store.projectId != project.id) local.update { it.copy(mode = PadsMode.Steps) }
        store.open(project.id, state.viewState.pads)
        val asked = local.value.asked
        val resolved = resolve(project, asked)
        val keep = when (resolved) {
            is PatternOnShow.Shown -> {
                store.shown(resolved)
                false
            }
            is PatternOnShow.NoPattern -> asked == PadsRequest.Track(resolved.track)
            PatternOnShow.NoDrumTrack -> false
        }
        if (!keep && asked != null) local.update { it.copy(asked = null) }
        holdRepeat((resolved as? PatternOnShow.Shown)?.clip)
    }

    /**
     * Says to the session which pattern clip repeats: [clip], the one on show, while Pads is on show and Loop is on,
     * and none otherwise (contracts/document-and-session.md §4.3). Saying the same again costs nothing.
     */
    private fun holdRepeat(clip: ClipId?) = session.setRepeat(clip.takeIf { onShow && store.state.value.loop })

    /** Puts the pattern of [clip] on show; nothing when the open project has no such pattern clip. */
    private fun show(clip: ClipId) {
        val shown = session.state.value.project?.shown(clip) ?: return
        store.shown(shown)
        local.update { it.copy(asked = null) }
        holdRepeat(shown.clip)
    }

    private fun Project.shown(clip: ClipId): PatternOnShow.Shown? {
        val track = trackOf(clip) ?: return null
        val found = track.drums?.patternClips?.firstOrNull { it.id == clip } ?: return null
        return PatternOnShow.Shown(found.id, track.id, found.startBeats)
    }

    /** The pattern on show now, from the sources of truth: [uiState] is derived asynchronously. */
    private fun shownNow(): Shown? {
        val project = session.state.value.project ?: return null
        val onShow = resolve(project, local.value.asked) as? PatternOnShow.Shown ?: return null
        val track = project.findTrack(onShow.track) ?: return null
        val clip = track.drums?.patternClips?.firstOrNull { it.id == onShow.clip } ?: return null
        return Shown(track, clip, barOnShow(clip.pattern, store.state.value))
    }

    private fun barOnShow(pattern: Pattern, saved: PadsViewState): Int = saved.bar.coerceIn(0, (pattern.bars - 1).coerceAtLeast(0))

    // --- Edits -------------------------------------------------------------------------------------------------------

    /** Makes [edit]; a refusal that has a sentence is shown. True when the project took it. */
    /**
     * Makes [edit] and says whether it was made. A drum edit is not made while a count-in or a take runs (spec FR-013)
     * and the session refuses it without a reason, so it is answered here: no caller goes on to show, select or
     * announce what was not made. A refusal with a reason is shown in Timeline's sentence for it.
     */
    private fun edit(edit: ProjectEdit): Boolean {
        if (edit is DrumEdit && session.capturing) return false
        val rejection = session.edit(edit) ?: return true
        val text = TimelineCopy.rejected(rejection)
        if (text.isNotEmpty()) local.update { it.copy(message = PadsMessage.Refused(text)) }
        return false
    }

    private fun setHit(shown: Shown, sound: DrumSound, step: Int, level: HitLevel?) {
        val made = PerfTrace.section(PerfSection.PADS_STEP_TOGGLE) { edit(SetHit(shown.clip.id, sound, shown.bar, step, level)) }
        if (made && level != null) session.auditionHit(shown.track.id, sound, level)
    }

    /**
     * One step back or forward again. A change to something that is not on show is named (the pattern of another
     * clip with "Show", a kit or a swing, a change on Timeline); a change to the pattern on show in a bar that is not
     * turns the bar on show to the first changed bar and says nothing.
     */
    private fun step(undone: Boolean) {
        val before = session.state.value.project ?: return
        val shown = shownNow()
        val change = (if (undone) session.undo() else session.redo()) ?: return
        val after = session.state.value.project ?: return
        val message = when (change) {
            is ProjectChange.PatternChanged if change.clipId == shown?.clip?.id -> {
                turnToChangedBar(shown, after)
                null
            }
            is ProjectChange.PatternChanged ->
                PadsMessage.Step(if (undone) EffectsCopy.undone(change, after) else EffectsCopy.redone(change, after), show = change.clipId.takeIf { after.findPatternClip(it) != null })
            ProjectChange.ClipsChanged, ProjectChange.TracksChanged -> PadsMessage.Step(if (undone) PadsCopy.undidOnTimeline else PadsCopy.redidOnTimeline)
            is ProjectChange.DrumSettingChanged, is ProjectChange.AutomationChanged, is ProjectChange.EffectAdded, is ProjectChange.EffectRemoved, is ProjectChange.EffectMoved,
            is ProjectChange.EffectSwitched, is ProjectChange.RackSwitched, is ProjectChange.EffectSettingChanged, is ProjectChange.TrackChanged,
            is ProjectChange.ProjectFieldChanged -> PadsMessage.Step(if (undone) EffectsCopy.undone(change, before) else EffectsCopy.redone(change, after))
        }
        local.update { it.copy(message = message) }
    }

    /** Shows the first bar of the pattern on show in which [after] differs from what [shown] held, unless the bar on show is one. */
    private fun turnToChangedBar(shown: Shown, after: Project) {
        val now = after.findPatternClip(shown.clip.id)?.pattern ?: return
        val was = shown.pattern
        val changed = (0 until maxOf(was.bars, now.bars)).filter { bar -> was.hits.filterKeys { it.bar == bar } != now.hits.filterKeys { it.bar == bar } }
        if (changed.isEmpty() || shown.bar in changed) return
        store.update { it.copy(bar = changed.first()) }
    }

    // --- The collectors the screen's visibility owns -----------------------------------------------------------------

    /** The session's one-shot messages go to the one screen in front; while that is Pads, each is shown in its sentence. */
    private suspend fun observeMessages() = session.messages.collect { message ->
        val shown = when (message) {
            is SessionMessage.DrumSoundsFailed -> PadsMessage.SoundsFailed(message.count)
            is SessionMessage.ImportRefused, SessionMessage.StartFailed, is SessionMessage.DocumentUnavailable, is SessionMessage.AssetsMissing,
            SessionMessage.SaveFailed, SessionMessage.ProjectTooLarge, is SessionMessage.EditRejected, is SessionMessage.MicrophoneDenied,
            SessionMessage.MonitorNeedsHeadphones, SessionMessage.RecordRefused, SessionMessage.NoMicrophone, is SessionMessage.TakeEnded ->
                TimelineMessage.of(message).text.takeIf { it.isNotEmpty() }?.let(PadsMessage::Notice)
        }
        if (shown != null) local.update { it.copy(message = shown) }
    }

    /**
     * The overload notice follows the session's flag, as on Timeline (feature 013, spec FR-056; here FR-051): shown
     * when the flag goes up, or at once when Pads comes in front while it is up; [messageShown] takes the flag down.
     */
    private suspend fun observeOverload() = session.state.map { it.effectsOverloaded }.distinctUntilChanged().filter { it }.collect {
        val text = EffectsCopy.overload(session.state.value.project?.hasDrums == true)
        local.update { it.copy(message = PadsMessage.Overloaded(text)) }
    }

    /** Half a second after the view's last change it is written to the project's `view.json`, as the Timeline's zoom is. */
    private suspend fun saveWhenChanged() {
        store.state.collectLatest {
            delay(VIEW_STATE_SAVE_DELAY_MILLIS)
            saveViewState()
        }
    }

    /** Writes the store's state into the open project's view state when it differs; the rest of that state is kept. */
    private fun saveViewState() {
        val state = session.state.value
        val project = state.project ?: return
        if (store.projectId != project.id) return
        val pads = store.state.value
        if (state.viewState.pads != pads) session.saveViewState(state.viewState.copy(pads = pads))
    }

    // --- Mapping -----------------------------------------------------------------------------------------------------

    /** The first state: the request resolved and remembered, then mapped. */
    private fun present(): PadsUiState {
        val state = session.state.value
        settle(state)
        return map(state, store.state.value, local.value, transport.current)
    }

    /** `pads.open` (contracts/perf-instrumentation.md): the opening's own work, from what is asked for to the first sequencer state. */
    private inline fun <T> opening(block: () -> T): T = PerfTrace.section(PerfSection.PADS_OPEN, block)

    private fun map(state: SessionState, saved: PadsViewState, own: Local, bar: TransportUiState): PadsUiState {
        val project = state.project ?: return PadsUiState.NoProject(bar, own.message)
        val editable = !state.recording.takeRunning
        return when (val onShow = resolve(project, own.asked)) {
            PatternOnShow.NoDrumTrack -> PadsUiState.NoDrumTrack(bar, own.message, editable)
            is PatternOnShow.NoPattern -> PadsUiState.NoPattern(onShow.track, project.findTrack(onShow.track)?.name.orEmpty(), bar, own.message, editable)
            is PatternOnShow.Shown -> sequencer(state, project, onShow, saved, own, bar, editable)
        }
    }

    private fun sequencer(state: SessionState, project: Project, onShow: PatternOnShow.Shown, saved: PadsViewState, own: Local, bar: TransportUiState, editable: Boolean): PadsUiState {
        // `resolve` only names what the project holds; the fallbacks keep the mapping total.
        val track = project.findTrack(onShow.track) ?: return PadsUiState.NoDrumTrack(bar, own.message, editable)
        val drums = track.drums ?: return PadsUiState.NoDrumTrack(bar, own.message, editable)
        val clip = drums.patternClips.firstOrNull { it.id == onShow.clip } ?: return PadsUiState.NoPattern(track.id, track.name, bar, own.message, editable)
        val grid = project.stepGrid
        val barOnShow = barOnShow(clip.pattern, saved)
        return PadsUiState.Sequencer(
            clip = clip.id,
            track = track.id,
            patternName = clip.name,
            trackName = track.name.takeIf { project.drumTracks.size > 1 },
            trackTint = track.colorIndex,
            placement = placement(project, track, clip, grid),
            kit = KitUi(PadsCopy.kitName(drums.kit), known = drums.kit.kit != null, kit = drums.kit.kit),
            swing = drums.swing.percent,
            bars = clip.pattern.bars,
            barOnShow = barOnShow,
            grid = grid,
            tempo = project.tempo,
            timing = PatternTiming.of(clip, grid, drums.swing, project.tempo),
            sounds = sounds(drums),
            selectedSound = saved.sound,
            steps = BarSteps.of(clip.pattern, barOnShow, grid),
            mode = own.mode,
            loop = saved.loop,
            follow = saved.follow,
            // A signature that shortened the bar holds the cursor on its last step.
            cursor = own.cursor?.let { StepCursor(it.step.coerceAtMost(grid.stepsPerBar - 1)) },
            editable = editable,
            canUndo = state.canUndo,
            canRedo = state.canRedo,
            playing = state.isPlaying,
            patterns = groups(project, clip.id, grid),
            kitsReady = state.kitsReady,
            beats = beats(project.timeSignature),
            transport = bar,
            message = own.message,
        )
    }

    /** "Beats" for [signature] (spec FR-058): each beat named by its style, the name its id. */
    private fun beats(signature: TimeSignature): ImmutableList<BeatUi> = BEATS.getValue(signature)

    private fun sounds(drums: Drums): ImmutableList<SoundUi> = DrumSound.entries.map { sound ->
        val setting = drums.sounds[sound]
        SoundUi(sound, gainDb = setting.gainDb, muted = setting.muted, soloed = setting.soloed, audible = drums.sounds.audible(sound))
    }.toImmutableList()

    private fun groups(project: Project, shown: ClipId, grid: StepGrid): ImmutableList<PatternGroupUi> = project.drumTracks.map { track ->
        val entries = track.drums?.patternClips.orEmpty().sortedBy { it.startBeats.value }.map { clip ->
            PatternEntryUi(clip.id, PadsCopy.pickerEntry(clip.name, firstBar(clip, grid), lastBar(clip, grid)), shown = clip.id == shown)
        }
        PatternGroupUi(track.id, track.name, entries.toImmutableList())
    }.toImmutableList()

    private fun placement(project: Project, track: Track, clip: PatternClip, grid: StepGrid): PlacementUi {
        return PlacementUi(
            firstBar = firstBar(clip, grid),
            lastBar = lastBar(clip, grid),
            canShorten = PatternClipSpan.previousEnd(clip, grid) != null,
            canLengthen = PatternClipSpan.nextEnd(clip, project.nextStart(track, clip), grid) != null,
        )
    }

    /** Where the next clip on [track] after [clip] begins; null where none does. */
    private fun Project.nextStart(track: Track, clip: PatternClip): Beats? = spans(track).firstOrNull { it.startBeats.value > clip.startBeats.value }?.startBeats

    /** The project bar [clip] starts in, from 1. */
    private fun firstBar(clip: PatternClip, grid: StepGrid): Int = floor(clip.startBeats.value / grid.barBeats + BAR_EPSILON).toInt() + 1

    /** The project bar the last step of [clip] lies in, from 1: read at that step's middle, so no rounding moves it over a bar line. */
    private fun lastBar(clip: PatternClip, grid: StepGrid): Int =
        maxOf(firstBar(clip, grid), floor((clip.endBeats.value - grid.beatsPerStep / 2) / grid.barBeats).toInt() + 1)

    private fun PadsUiState.with(bar: TransportUiState): PadsUiState = when (this) {
        is PadsUiState.NoProject -> copy(transport = bar)
        is PadsUiState.NoDrumTrack -> copy(transport = bar)
        is PadsUiState.NoPattern -> copy(transport = bar)
        is PadsUiState.Sequencer -> copy(transport = bar)
    }

    private companion object {
        const val VIEW_STATE_SAVE_DELAY_MILLIS = 500L

        /** How long [uiState] stays shared after its last collector left: a configuration change is over long before. */
        const val STOP_TIMEOUT_MILLIS = 5_000L

        /** Absorbs the last-bit error of beat arithmetic, as the editor's margin does. */
        const val BAR_EPSILON = 1e-9

        /** The step counts a sound's "Fill" offers: every step, every second, every fourth (spec FR-059). */
        val FILL_COUNTS = setOf(1, 2, 4)

        /** Each signature's "Beats", made once: the state is made again on every change. */
        val BEATS: Map<TimeSignature, ImmutableList<BeatUi>> = TimeSignature.entries.associateWith { signature ->
            BeatPresets.forSignature(signature).map { BeatUi(it.name, it.name) }.toImmutableList()
        }
    }
}
