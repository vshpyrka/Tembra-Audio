package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.automated
import audio.tembra.core.automation.automation
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.RepeatSpan
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.MetronomeSettings
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.AddPatternClip
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.Beats
import audio.tembra.core.project.ClearAutomation
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.ClipTemplate
import audio.tembra.core.project.CountIn
import audio.tembra.core.project.DeleteClip
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.DrumEdit
import audio.tembra.core.project.DuplicatePatternClip
import audio.tembra.core.project.EditHistory
import audio.tembra.core.project.EditRejection
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.findPatternClip
import audio.tembra.core.project.hasDrums
import audio.tembra.core.project.IdGenerator
import audio.tembra.core.project.ImportAsNewTracks
import audio.tembra.core.project.ImportClips
import audio.tembra.core.project.ImportToTrack
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.MoveClip
import audio.tembra.core.project.MoveEffect
import audio.tembra.core.project.MoveTrack
import audio.tembra.core.project.NewTrackWithClip
import audio.tembra.core.project.PaintHit
import audio.tembra.core.project.Pan
import audio.tembra.core.project.PlaybackEvent
import audio.tembra.core.project.PlaybackPolicy
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.PlaybackTransition
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.lengthBeats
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
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.anyEffectSounding
import audio.tembra.core.project.stepGrid
import audio.tembra.core.project.tempoMap
import audio.tembra.core.recording.RecordingState
import audio.tembra.data.metronome.MetronomePreferences
import audio.tembra.data.projects.AdoptedTake
import audio.tembra.data.projects.AutosaveScheduler
import audio.tembra.data.projects.DrumKitSource
import audio.tembra.data.projects.ImportRefusal
import audio.tembra.data.projects.ImportResult
import audio.tembra.data.projects.OpenResult
import audio.tembra.data.projects.OpenedProject
import audio.tembra.data.projects.OverviewStatus
import audio.tembra.data.projects.PickedFile
import audio.tembra.data.projects.ProjectRepository
import audio.tembra.data.projects.ProjectViewState
import audio.tembra.data.projects.WaveformOverview
import audio.tembra.engine.ArrangementSnapshot
import audio.tembra.engine.AudioEvent
import audio.tembra.engine.AutomationAudio
import audio.tembra.engine.DrumsAudio
import audio.tembra.engine.EffectLevels
import audio.tembra.engine.EffectsAudio
import audio.tembra.engine.EngineDispatchers
import audio.tembra.engine.MetronomeAudio
import audio.tembra.engine.MixSnapshot
import audio.tembra.engine.PlayResult
import audio.tembra.engine.TimelineAudio
import audio.tembra.engine.TransportOpenResult
import audio.tembra.engine.TransportSnapshot
import audio.tembra.engine.perf.AudioHealth
import audio.tembra.engine.perf.PerfBuild
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.automation.WritingSource
import audio.tembra.ui.drop.DropCopy
import audio.tembra.ui.drop.SkippedItem
import audio.tembra.ui.platform.BackgroundPlaybackHost
import audio.tembra.ui.platform.PlaybackNotification
import audio.tembra.ui.tracksettings.TrackSettingsDraft
import audio.tembra.ui.transport.TransportCopy
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.Named
import dev.zacsweers.metro.SingleIn
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

/**
 * The open project's lifecycle (contracts/project-session.md; spec FR-005 to FR-008a, FR-035, FR-046): open, edit,
 * undo and redo, save, play, pause, seek, metronome and import, bound to the engine through the [TimelineAudio] seam
 * and to the document through the [ProjectRepository]. Lives with the app ([scope] is the graph's `session` scope and
 * is never cancelled); [start] is the one place its observers launch, called by [AppStartup].
 *
 * `kotlin-concurrency-and-flow`: [state] is the renderable truth with a synchronous value; [messages] is a buffered
 * channel to the one screen that shows them (a message must not be lost while the Timeline is not composed and must
 * show once); [dialog] is a `StateFlow` because the question stays visible until answered. Launch sites, each named:
 * `observeEngineEvents`, `observeMetronomePreferences`, `observeHostStopRequests`, `observeSeekRequests`, `autosave`
 * (the scheduler's own), `overviewPolling` (the tracker's), `startPlayback`, `importJob`, `saveViewState`, `flushSave`,
 * `tempoAtRest`, `observeRecording` (the controller's state into [state]), `loadKits` (feature 014: the kits' one load, started
 * by [loadKitsOnce] and by nothing else). Recording (feature 010, contracts/recording-session.md)
 * lives in the [RecordingController] beside this class: the session forwards the intents, feeds it the signals only
 * the session sees (a deleted track, the project closing, the host hidden, the transport closed, an interruption,
 * the routes) and applies the take it hands back as one undo step ([RecordingHost]).
 *
 * The racks (feature 013, contracts/effects-session.md) add no launch site: [EffectsEngineSync] is called on the
 * caller's thread for every edit, arrangement and history step, each a bounded store or create on the engine, and only
 * the bind of a new transport, with its many creates, runs on the engine's blocking dispatcher, inside the transport's
 * own bind. The overload watch has no loop either: the app's one-second health ticker hands each reading in
 * ([audioHealthRead]). The equaliser's live spectrum (FR-073, FR-076) adds one launch site, `spectrumPolling`, in the
 * [SpectrumPoller] beside this class: it runs only while a watched slot's effect is an equaliser and the transport is
 * open, and reads the engine on the I/O dispatcher, never on this thread.
 *
 * The drums (feature 014, contracts/document-and-session.md §4) add the one launch site named above, and in
 * measurement builds the [DrumsAckWatcher]'s, `watchDrumsAck`, a bounded poll while one of its intervals is open.
 * [DrumsEngineSync] is called on the caller's thread for every edit, arrangement and history step, as the racks' sync
 * is: the table of the drum tracks goes to the engine before the arrangement whenever the tracks' order may have
 * changed, and alone otherwise. The kits are loaded once, on the engine's blocking dispatcher, at the first of three
 * moments: a project with a drum track opens, Pads comes on show with a project open, or the first drum track is added.
 *
 * Automation (feature 015, contracts/document-and-session.md §5) adds no launch site, no scope, no flow and no channel.
 * [AutomationEngineSync] is a field called on the caller's thread, this one, for every edit and history step, each a
 * bounded store on the engine (`setAutomation`, `setAutomationTable`): never on the engine's blocking dispatcher. The
 * curves of the effects' knobs need the racks' handles, so the whole table follows the racks' bind, sent from this
 * thread once the bind has returned; while the bind runs the sync is given no handle and sends no knob's curve.
 */
@Inject
@SingleIn(AppScope::class)
class ProjectSession(
    private val repository: ProjectRepository,
    private val audio: TimelineAudio,
    metronome: MetronomeAudio,
    private val effects: EffectsAudio,
    drums: DrumsAudio,
    automation: AutomationAudio,
    kits: DrumKitSource,
    private val preferences: MetronomePreferences,
    private val host: BackgroundPlaybackHost,
    private val recording: RecordingController,
    /** Which settings are armed for recording moves (feature 015): the view store's, read and ended by the recorder. */
    private val armed: ArmedSettings,
    @Named("session") private val scope: CoroutineScope,
    /** Optional bindings: the graph provides none of them, tests pass a scripted reader and the test dispatchers. */
    overviewReader: OverviewReader = SystemOverviewReader,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Where a new transport's racks are created (feature 013): many bounded calls, so never the caller's thread. */
    private val engineDispatcher: CoroutineDispatcher = EngineDispatchers.blocking,
    /** What the ten seconds of the overload watch are measured on (feature 013); tests pass the scheduler's virtual time. */
    clock: TimeSource = TimeSource.Monotonic,
    /**
     * How often the end-of-project watcher reads the engine position while playing. Tests that never let virtual time
     * run dry pass [Long.MAX_VALUE], which `delay` never schedules: the watcher then never fires and never keeps a
     * scheduler busy.
     */
    private val endWatchIntervalMs: Long = END_WATCH_INTERVAL_MS,
    /** Where the session's few log lines go (feature 014: how long the kits took to load); the platform's log by default. */
    private val log: (String) -> Unit = ::println,
) : PlaybackGuard, RecordingHost, SessionActivity {

    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    /** Imports in flight (feature 011, FR-015a): counted, so overlapping imports keep the pointer busy until the last ends. */
    private val importsInFlight = MutableStateFlow(0)
    private val _busy = MutableStateFlow(false)
    override val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _messages = Channel<SessionMessage>(Channel.BUFFERED)
    val messages: Flow<SessionMessage> = _messages.receiveAsFlow()

    private val _dialog = MutableStateFlow<DialogRequest?>(null)
    override val dialog: StateFlow<DialogRequest?> = _dialog.asStateFlow()
    override val isPlaying: Boolean get() = _state.value.isPlaying
    override val capturing: Boolean get() = recording.state.value.takeRunning

    /** The unsaved track-settings form handed between the nested screen and the inline row (spec FR-042). */
    val settingsDraft: MutableStateFlow<TrackSettingsDraft?> = MutableStateFlow(null)

    /** Draw-phase handle: at most one engine read per frame, memoised on the frame time (research R7). */
    val transportTelemetry: TransportTelemetry = TransportTelemetry(::readFrame)

    /** Draw-phase handle for the meter and the growing take (feature 010, research R8). */
    val inputTelemetry: InputTelemetry get() = recording.inputTelemetry

    /** Draw-phase handle for the mixer's meters (feature 012, research R6): one engine read per frame, shared by every strip. */
    val mixTelemetry: MixTelemetry = MixTelemetry(::readMixFrame)

    /**
     * Draw-phase handle for the effects' live readings (feature 013, research R15): one engine read per frame time,
     * shared by every card; entry `n` is the effect watched in slot `n` ([watchEffect]).
     */
    val effectTelemetry: EffectTelemetry = EffectTelemetry(::readEffectsFrame)

    /**
     * Draw-phase handle for the settings that follow a curve (feature 015, research R19): the curve's value at the
     * audible place, for a control (`valueOf`) and for an effect's plot (`settingsOf`). Nothing is read back from the
     * engine but the place, once a frame for every reader. While a pass is recorded the readers are given the project
     * with the pass laid over it: a held setting's control shows the hand's value, a written one its working curve.
     */
    val automationValues: AutomationTelemetry = AutomationTelemetry(
        project = { history?.present?.let(recorder::shown) },
        place = { frameNanos -> audiblePlace(frameNanos) },
        written = { target -> armed.isArmed(target) || recorder.touches(target) },
        writing = { target -> recorder.writing(target) },
    )

    /**
     * Draw-phase handle for the live spectrum of what enters a watched equaliser (feature 013, spec FR-073, FR-076):
     * `read(slot, into)` copies the latest [SpectrumTelemetry.BANDS] levels the session holds for the slot
     * [watchEffect] returned and never calls the engine; false, at the floor, for a slot whose effect is no equaliser.
     */
    val spectrumTelemetry: SpectrumTelemetry get() = spectrum

    private val sources = ClipSourceRegistry(audio)
    private val bridge = MetronomeBridge(metronome, audio)
    private val overviews = OverviewTracker(repository, overviewReader, ioDispatcher, scope, ::onOverview)
    private val autosave = AutosaveScheduler(scope, save = ::persist)
    private val seekRequests = Channel<Beats>(Channel.CONFLATED)

    // The end-of-project stop: where the current run began (the position it returns to) and the watcher that stops it.
    private var runStartBeats = Beats.Zero
    private var endWatchJob: Job? = null
    private val importMutex = Mutex()

    private var started = false
    private var history: EditHistory? = null
    private var opened: OpenedProject? = null
    private var transportOpen = false
    /** The shell shows a destination that hosts the transport (the Timeline is the start destination). */
    private var hostVisible = true
    /** The device was handed over to another destination; [attachTransport] takes it back. */
    private var detached = false
    private var attachJob: Job? = null
    /** Opens and closes of the transport, one at a time: a second open while one is in flight would be refused by the engine and drop the audio focus with it. */
    private val transportMutex = Mutex()
    private var startJob: Job? = null
    /** A tempo change made while playing, until the dial rests ([pushTempoAtRest]). */
    private var tempoJob: Job? = null
    private var settings = MetronomeSettings()
    private var lastEdit: ProjectEdit? = null
    private var referencedAssets: Set<AudioAssetId> = emptySet()
    private val pendingRetired = LinkedHashSet<AudioAssetId>()

    private val frameSnapshot = TransportSnapshot()
    private var lastFrameNanos = Long.MIN_VALUE
    private val positionSnapshot = TransportSnapshot()

    // The mixer (feature 012, contracts/mixer-session.md). The engine keeps the pans it was given across arrangements
    // and forgets them when its transport opens, so the session remembers what it pushed per index and sends only
    // what differs; the surfaces that show meters (the sheet, a window) are counted, and metering is on while any is open.
    private val mixFrameSnapshot = MixSnapshot()
    private var lastMixFrameNanos = Long.MIN_VALUE
    private val pushedPans = FloatArray(ArrangementSnapshot.MAX_TRACKS)
    private var meterHolders = 0

    // The racks (feature 013, contracts/effects-session.md). The engine holds an effect per handle for the open
    // transport only; the sync remembers what it gave it and sends what differs. Main thread, except a bind's creates.
    // The watch slots belong to the cards on show and are pointed at the handles again whenever those change.
    private val effectsFrameLevels = EffectLevels()
    private var lastEffectsFrameNanos = Long.MIN_VALUE
    private val watches = EffectWatchSlots(effects)
    private val effectsSync = EffectsEngineSync(effects, beforeDestroy = watches::clear)
    /** True while a bind's creates run on [engineDispatcher]: this thread leaves the sync alone until they return. */
    private var effectsBinding = false

    // The live spectrum (feature 013, FR-073, FR-076): which held watch slots are an equaliser's, noted when a card
    // takes the slot, and the poller that reads those the open transport holds, on the I/O dispatcher (not the
    // engine's serial one, where a read would queue behind a long command) and at most thirty times a second.
    private val equaliserSlot = BooleanArray(EffectLevels.SLOTS)
    private val spectrum = SpectrumPoller(effects, ioDispatcher, scope, clock)

    // The overload watch (feature 013, spec FR-056): the stream's under-run count at the last health reading, and the
    // times of the latest under-runs that happened while an effect sounded. One notice per opened project.
    private val sessionStarted = clock.markNow()
    private var lastUnderRuns = UNDER_RUNS_UNKNOWN
    private val underRunsAtMillis = ArrayDeque<Long>(OVERLOAD_UNDER_RUNS)
    private var overloadNoticed = false

    /** The overload notices screens have shown since the app started: the `audio.overloadNotices` counter. */
    var overloadNotices: Long = 0L
        private set

    // The drums (feature 014, contracts/document-and-session.md §4). The sync remembers whether the open transport
    // holds a table and numbers each one it sends. The kits are the engine's for its life: their one load is this job,
    // started once ([loadKitsOnce]) and never again, whatever project opens later. Measurement builds add the watcher
    // of the intervals that end at the engine's word (US9); its polls run on the I/O dispatcher, never on this thread.
    private val drumsSync = DrumsEngineSync(
        drums = drums,
        kits = kits,
        clock = clock,
        acks = if (PerfBuild.PERF_ENABLED) DrumsAckWatcher(drums, scope, ioDispatcher, playing = { isPlaying }) else null,
    )
    private var kitsJob: Job? = null

    // The automation (feature 015, contracts/document-and-session.md §5). The sync remembers the curve the open
    // transport holds for each setting and sends what differs. An effect's curve needs the effect's handle: while a
    // bind's creates run on the engine's dispatcher this thread does not read them, and the bind ends with the table.
    private val automationSync = AutomationEngineSync(
        audio = automation,
        handles = { if (effectsBinding) emptyMap() else effectsSync.handles },
        sendPlain = ::pushPlain,
        held = { recorder.held },
    )
    private val automationFrame = TransportSnapshot()

    // Recording moves (feature 015, contracts/document-and-session.md §6). The recorder is given the moves of armed
    // settings before the editor ([edit]), the jumps of the playhead ([dispatch]) and the end of playback
    // ([stopEngine]); while its pass is open the engine and the controls are given the document with the pass laid over
    // it ([AutomationRecorder.shown]). Its one job, the watch, runs in this session's scope while a stretch is open.
    private val recorder = AutomationRecorder(scope, armed, RecorderHost(), clock)

    /** The place of the seek that was asked for last and has not been made: the recorder writes there until it is. */
    private var seekingTo: Beats? = null

    // The repeat (feature 014, contracts/document-and-session.md §4.3): which pattern clip Pads holds on repeat, and
    // the rule the open transport was given for it.
    private val repeatSync = RepeatEngineSync(audio)

    /** Pads is on show, by the shell's navigation ([padsVisible]): only then is a pattern clip held for the repeat. */
    private var padsOnShow = false

    // --- Lifecycle ---------------------------------------------------------------------------------------------------

    /** Starts the observers once; later calls do nothing. */
    fun start() {
        if (started) return
        started = true
        scope.launch(CoroutineName("observeEngineEvents")) { observeEngineEvents() }
        scope.launch(CoroutineName("observeMetronomePreferences")) { observeMetronomePreferences() }
        scope.launch(CoroutineName("observeHostStopRequests")) { observeHostStopRequests() }
        scope.launch(CoroutineName("observeSeekRequests")) { observeSeekRequests() }
        scope.launch(CoroutineName("observeRecording")) { observeRecording() }
        recording.start(this)
        autosave.start()
    }

    /**
     * Opens [id]: pauses playback, saves and closes the current project, then binds the new one to the engine in the
     * contract's order (transport, clip sources, tempo, master, arrangement, click grid) before publishing it and
     * recording it as the open project. A document that cannot be opened leaves no project and reports the reason.
     */
    suspend fun open(id: ProjectId) {
        PerfTrace.section(PerfSection.TIMELINE_PROJECT_OPEN) {
            if (isPlaying) dispatch(PlaybackEvent.Pause)
            autosave.flush()
            closeCurrent()
            when (val result = repository.open(id)) {
                is OpenResult.Missing -> publishUnavailable(NOT_FOUND)
                is OpenResult.Unavailable -> publishUnavailable(result.reason)
                is OpenResult.Opened -> install(id, result.opened)
            }
        }
    }

    /** Saves the pending edits now; [AppLifecycleObserver] calls it on `ON_STOP` (spec FR-046). */
    fun flushSave() {
        scope.launch(CoroutineName("flushSave")) { autosave.flush() }
    }

    suspend fun flush() = autosave.flush()

    // --- Edits -------------------------------------------------------------------------------------------------------

    /**
     * Applies [edit] to the open project: the history grows (a gain, volume or tempo change following one of the same
     * kind replaces the last snapshot instead, so a drag is one undo step), the engine receives the smallest matching
     * update, and a save is scheduled. Returns the editor's reason when it refused; null when applied or no project,
     * and for an edit of the drum sequencer while a count-in or a take runs, which is not made.
     */
    fun edit(edit: ProjectEdit): EditRejection? {
        val current = history ?: return null
        // Feature 014, spec FR-013: no edit of the drum sequencer is made while a count-in or a take runs. As for the
        // edits feature 010 makes unavailable, the screens offer none then; this holds the rule for every caller.
        if (edit is DrumEdit && capturing) return null
        // Feature 015, contracts/document-and-session.md §6: a move of a setting that is being recorded is the
        // recorder's. It has gone to the engine by the setting's own setter and never reaches the editor or the
        // history; what else the edit changes goes on.
        val rest = recorder.take(edit) ?: return null
        return applied(current, rest)
    }

    /**
     * [edit] through the editor, into the history of [current], to the engine and to the save that follows, and then
     * what the session has to say about it ([automationNoticeOf]). With [joins] the edit becomes part of the step
     * before it whatever the two are: how the settings of one "Turn on" are one step ([turnAutomationOn]).
     */
    private fun applied(current: EditHistory, edit: ProjectEdit, joins: Boolean = false): EditRejection? {
        if (edit is DeleteTrack) recording.trackDeleted(edit.id)
        return when (val result = ProjectEditor.apply(current.present, edit)) {
            is EditResult.Rejected -> result.reason
            // The editor hands the project back as it was given when the edit changes nothing (a hit set to the level
            // it has, a paint across a step already painted): no step of the history, no save, nothing for the
            // engine, and a run of coalescing edits goes on (contracts/document-and-session.md §3).
            is EditResult.Applied if result.project === current.present -> null
            is EditResult.Applied -> {
                val next = if (joins || coalesces(edit, lastEdit)) current.copy(present = result.project) else current.push(result.project)
                lastEdit = edit
                history = next
                // The engine is given what is heard: the same two documents unless a pass is being recorded.
                recorder.documentChanged()
                applyToEngine(recorder.shown(current.present), recorder.shown(result.project), edit)
                topUpSources(result.project)
                settle(next)
                // The documents themselves, not what is heard: a setting a pass holds was not switched off by a hand.
                automationNoticeOf(current.present, result.project, edit, step = _state.value.historyStep)?.let { notice ->
                    _state.update { it.copy(automationNotice = notice) }
                }
                if (kitsJob == null && result.project.hasDrums) loadKitsOnce() // the first drum track was added
                null
            }
        }
    }

    /**
     * What the session says about automation after [edit] turned [before] into [after]
     * (contracts/document-and-session.md §5 rule 6, §7), with [step] the step the edit left. A setting set by hand
     * whose curve the editor switched off in the same result is named (spec FR-041): once for a drag, by its first
     * edit, since the later ones find the curve off. A curve that "Clear automation" removed is said to be cleared
     * (spec FR-044). Null for an edit that switched nothing off. A move the recorder took never comes here, and
     * neither does an undo or a redo.
     */
    private fun automationNoticeOf(before: Project, after: Project, edit: ProjectEdit, step: Int): AutomationNotice? = when (edit) {
        is SetGain -> handedOver(before, after, RackTarget.Track(edit.id), step)
        is SetPan -> handedOver(before, after, RackTarget.Track(edit.id), step)
        is SetMasterVolume -> handedOver(before, after, RackTarget.Master, step)
        is AdjustEffect -> handedOver(before, after, edit.target, step)
        is SetEffectSettings -> handedOver(before, after, edit.target, step)
        is ClearAutomation -> AutomationNotice.Cleared(edit.target, step)
        // The switch is not a hand on a control, a pass says what it recorded itself, and a curve's points are its lane's.
        is SetAutomationOn, is RecordAutomation, is AddAutomationPoint, is MoveAutomationPoints, is RemoveAutomationPoints, is SetAutomationBend -> null
        // No other edit sets the value of a setting that can follow a curve.
        is AddTrack, is RenameTrack, is SetLabel, is SetMuted, is SetSoloed, is MoveTrack, is DeleteTrack, is ImportClips, is SplitClip,
        is MoveClip, is DeleteClip, is SetFollowsTempo, is SetTempo, is SetTimeSignature, is RenameProject, is SetDescription, is SetKey,
        is RecordTake, is SetCountIn, is AddEffect, is RemoveEffect, is MoveEffect, is SetEffectOn, is SetRackOn, is DrumEdit -> null
    }

    /**
     * The notice of the settings of [owner] whose curve was on in [before] and is off in [after], in the order they
     * are listed (a track's volume, its pan, then its effects' knobs in the rack's order); null when there is none.
     */
    private fun handedOver(before: Project, after: Project, owner: RackTarget, step: Int): AutomationNotice.HandedOver? {
        val targets = before.automated(owner).filter { before.automation(it)?.on == true && after.automation(it)?.on == false }
        return if (targets.isEmpty()) null else AutomationNotice.HandedOver(targets.toImmutableList(), step)
    }

    /**
     * Ends a coalesced run (a fader's, a knob's or a curve handle's drag, a run of key or wheel steps): the next change
     * starts a new undo step. Called on every gesture's release and, for key and wheel steps, 500 ms after the last.
     */
    fun closeEditGroup() {
        lastEdit = null
    }

    /**
     * Takes back the run of moves of [target]'s points, or of bends of one of its stretches, that is still open: a
     * drag that is given up (feature 015, spec FR-056: Escape during a drag puts the point back). The project is as it
     * was before the run's first move, the engine hears it so, and the run leaves nothing in the history: no step to
     * undo and none to redo, where [undo] would keep the drag to be done again. True when a run was taken back; false,
     * and nothing changes, when the last edit was no such run of [target]: after [closeEditGroup], after an undo or a
     * redo, after another edit, and when the drag has changed nothing yet.
     */
    fun cancelAutomationRun(target: AutomationTarget): Boolean {
        val current = history ?: return false
        val last = lastEdit
        val open = last is MoveAutomationPoints && last.target == target || last is SetAutomationBend && last.target == target
        if (!open || !current.canUndo) return false
        // The run's first move was the step it has grown in since, and that step cleared what could be redone: one
        // step back, with nothing put forward.
        restore(current.undo().copy(future = current.future), current.present)
        return true
    }

    /**
     * One step back; returns what the step changed, so the screen in front can name it when it is not on show (feature
     * 013, spec FR-015), or null when there was nothing to undo.
     */
    fun undo(): ProjectChange? {
        val current = history ?: return null
        if (!current.canUndo) return null
        return restore(current.undo(), current.present)
    }

    /** One step forward again; returns what the step changed, or null when there was nothing to redo. */
    fun redo(): ProjectChange? {
        val current = history ?: return null
        if (!current.canRedo) return null
        return restore(current.redo(), current.present)
    }

    /** The metronome toggle is stored with the project but is not an undo step (spec FR-036). */
    fun setMetronome(on: Boolean) {
        val current = history ?: return
        if (current.present.metronomeOn == on) return
        val project = current.present.copy(metronomeOn = on)
        history = current.copy(present = project)
        bridge.setEnabled(on)
        autosave.onEdit()
        _state.update { it.copy(project = project, metronomeOn = on) }
    }

    /** The count-in is stored with the project beside the metronome toggle and is not an undo step (feature 010, FR-015). */
    fun setCountIn(countIn: CountIn) {
        val current = history ?: return
        if (current.present.countIn == countIn) return
        val project = current.present.copy(countIn = countIn)
        history = current.copy(present = project)
        autosave.onEdit()
        _state.update { it.copy(project = project) }
    }

    // --- Recording (feature 010): the intents go to the controller, which hands the take back through RecordingHost -----

    fun arm(trackId: TrackId) = recording.arm(trackId)

    fun disarm() = recording.disarm()

    /** Record on the armed track with the project's count-in (ignored while playing); [armFirst] is armed first when nothing is (FR-008). */
    fun record(armFirst: TrackId? = null) {
        val project = history?.present ?: return
        pushWaitingTempo() // the take is counted at the project's tempo
        setRepeat(null) // nothing repeats under a count-in or a take (feature 014): the rule goes before either can start
        recording.record(project.countIn.bars * project.timeSignature.beats, armFirst)
    }

    fun stopRecording() = recording.stop()

    fun cancelRecording() = recording.cancel()

    fun toggleMonitor() = recording.toggleMonitor()

    fun resetClip() = recording.resetClip()

    fun requestMicrophone() = recording.requestMicrophone()

    /** `ON_RESUME`: a grant made in the settings is noticed before the next arm (FR-020). */
    fun refreshPermission() = recording.refreshPermission()

    override val project: Project? get() = history?.present

    override fun positionBeats(): Beats = currentPosition()

    override fun framesToBeats(frames: Long, sampleRate: Int): Beats = history?.present?.tempoMap?.framesToBeats(frames, sampleRate) ?: Beats.Zero

    override suspend fun applyTake(edit: RecordTake, audioPath: String, overviewPath: String) {
        val projectId = history?.present?.id ?: return
        val playable = sources.open(edit.assetId, audioPath)
        closeEditGroup()
        val rejection = edit(edit)
        if (rejection != null) {
            sources.close(edit.assetId)
            pendingRetired += edit.assetId
            autosave.onEdit()
            _messages.trySend(SessionMessage.EditRejected(rejection))
            return
        }
        if (!playable) {
            _state.update { it.copy(missingAssets = it.missingAssets.adding(edit.assetId)) }
            _messages.trySend(SessionMessage.AssetsMissing(1))
        }
        overviews.track(projectId, edit.assetId, overviewPath)
        ensureSourcesAndPush()
    }

    override fun playbackStartedByTake() = dispatch(PlaybackEvent.RecordStarted)

    override fun playbackStoppedByCancel() {
        if (isPlaying) dispatch(PlaybackEvent.Pause)
    }

    override fun notify(message: SessionMessage) {
        _messages.trySend(message)
    }

    /** Remembers the zoom and grid of the open project (`view.json`, never the document). */
    fun saveViewState(viewState: ProjectViewState) {
        val id = history?.present?.id ?: return
        _state.update { it.copy(viewState = viewState) }
        scope.launch(CoroutineName("saveViewState")) { repository.saveViewState(id, viewState) }
    }

    /**
     * Copies [files] into the project and places them per [target]; refusals arrive as one message (spec FR-043, FR-044),
     * after the items a drop left out ([skipped], feature 011 spec FR-026), so one message names everything not added.
     */
    fun importAudio(files: List<PickedFile>, target: ImportTarget, skipped: List<SkippedItem> = emptyList()) {
        val projectId = history?.present?.id ?: return
        scope.launch(CoroutineName("importJob")) {
            // Counted inside the job: a job cancelled before it starts never counts, so the busy count never sticks.
            importStarted()
            try {
                importNow(projectId, files, target, skipped)
            } finally {
                importEnded()
            }
        }
    }

    private fun importStarted() {
        _busy.value = importsInFlight.updateAndGet { it + 1 } > 0
    }

    private fun importEnded() {
        _busy.value = importsInFlight.updateAndGet { it - 1 } > 0
    }

    // --- Playback ----------------------------------------------------------------------------------------------------

    /** Play; during a count-in (the session is stopped while it runs) it cancels the count-in instead (FR-009). */
    fun play() {
        if (recording.state.value.phase is RecordingState.PreRoll) {
            recording.cancel()
            return
        }
        val stopped = _state.value.playback as? PlaybackState.Stopped
        val project = history?.present
        val length = project?.lengthBeats
        val repeated = repeatSync.clip(project)
        if (stopped != null && repeated != null && (stopped.positionBeats < repeated.startBeats || stopped.positionBeats >= repeated.endBeats)) {
            // Feature 014, spec FR-055: with a pattern on repeat, Play from outside its clip starts at the clip's start.
            dispatch(PlaybackEvent.Seek(repeated.startBeats))
        } else if (stopped != null && length != null && length > Beats.Zero && stopped.positionBeats >= length) {
            // At or past the end of the last clip a run would stop at once: start from the beginning instead.
            dispatch(PlaybackEvent.Seek(Beats.Zero))
        }
        dispatch(PlaybackEvent.Play)
    }

    /** Pause; a running take ends first and is kept, a count-in is cancelled and nothing else happens (FR-009). */
    fun pause() {
        when (recording.state.value.phase) {
            is RecordingState.PreRoll -> {
                recording.cancel()
                return
            }
            is RecordingState.Recording -> recording.stop()
            RecordingState.Disarmed, is RecordingState.Arming, is RecordingState.Armed, is RecordingState.Finalising -> Unit
        }
        dispatch(PlaybackEvent.Pause)
    }

    fun seek(beats: Beats) = dispatch(PlaybackEvent.Seek(beats))

    fun skipToStart() = dispatch(PlaybackEvent.SkipToStart)

    fun stepBar(delta: Int) {
        val project = history?.present ?: return
        dispatch(PlaybackEvent.StepBar(delta, currentPosition(), project.timeSignature.beats))
    }

    /**
     * The place an automation edit is made at (feature 015, contracts/document-and-session.md §5 rule 8 and §8): where
     * the listener is while the project plays, the stopped playhead otherwise. What `SetAutomationOn`,
     * `ClearAutomation` and `RemoveAutomationPoints` take as `at`, and where "Add point at playhead" puts its point.
     */
    fun audiblePosition(): Beats {
        val project = history?.present ?: return Beats.Zero
        return when (val playback = _state.value.playback) {
            is PlaybackState.Stopped -> playback.positionBeats
            is PlaybackState.Starting -> playback.positionBeats
            PlaybackState.Playing, PlaybackState.Pausing -> {
                audio.readTransport(positionSnapshot)
                Beats((positionSnapshot.audiblePositionSeconds * project.tempo.bpm / SECONDS_PER_MINUTE).coerceAtLeast(0.0))
            }
        }
    }

    /** The transport position now: the stopped position, or the engine's while it runs. */
    fun currentPosition(): Beats = when (val playback = _state.value.playback) {
        is PlaybackState.Stopped -> playback.positionBeats
        is PlaybackState.Starting -> playback.positionBeats
        PlaybackState.Playing, PlaybackState.Pausing -> readEnginePosition()
    }

    /** The engine's transport state for the 10 Hz mirror (semantics and tests); the per-frame readers use [transportTelemetry]. */
    fun readTransport(into: TransportSnapshot) = audio.readTransport(into)

    // --- Recording moves (feature 015, contracts/document-and-session.md §6 and §7) -------------------------------------

    /**
     * A finger or a pointer went down on the control of the setting at [target]. While the setting is armed, the
     * project plays and no count-in or take runs, its moves are written into its curve from here to [release];
     * otherwise nothing begins and the control's moves are ordinary edits.
     */
    fun grip(target: AutomationTarget) = recorder.grip(target)

    /** The last finger or pointer left the control of the setting at [target]: what was being written to it ends here. */
    fun release(target: AutomationTarget) = recorder.release(target)

    /** What the lane of [target] draws of the stretch being written to it, read in its draw block (spec FR-035). */
    fun writing(target: AutomationTarget): WritingSource = recorder.writing(target)

    /**
     * The screen in front is showing [notice]: it is taken down, but only while it is still the one that waits
     * ([SessionState.automationNotice]), so that of two screens that were handed the same notice (the Timeline and the
     * mixer's window) one shows it, and a newer notice is not taken down for an older one. True when this call took
     * the notice down and it is to be shown.
     *
     * A hand-over may have waited behind a message the screen was showing. When, by then, none of its settings has a
     * curve that is off any more (an undo, the lane's switch, a cleared curve), "Automation off" would be untrue and
     * "Turn on" would do nothing: the notice is taken down and the answer is false.
     */
    fun automationNoticeShown(notice: AutomationNotice): Boolean {
        if (_state.value.automationNotice != notice) return false
        _state.update { it.copy(automationNotice = null) }
        if (notice !is AutomationNotice.HandedOver) return true
        val document = history?.present ?: return false
        return notice.targets.any { document.automation(it)?.on == false }
    }

    /**
     * "Turn on" of [notice] (spec FR-041): switches on again, as one step of the history, those of the notice's settings
     * that still have a curve that is off, whatever was edited since; a setting whose curve is gone or on again is left.
     * Each setting is an edit of its own, so the engine is given each curve as the switch gives one; the second and
     * later ones join the step the first made. Works while a count-in or a take runs, as the switch does (spec
     * FR-038), and says nothing.
     */
    fun turnAutomationOn(notice: AutomationNotice.HandedOver) {
        val at = audiblePosition()
        var joins = false
        for (target in notice.targets) {
            val current = history ?: return
            if (current.present.automation(target)?.on != false) continue
            applied(current, SetAutomationOn(target, on = true, at = at), joins)
            if (history !== current) joins = true
        }
    }

    /** How many times the recorder has said that a curve is full: what tells two such notices of one setting apart. */
    private var fullCurveNotices = 0

    /** What the recorder asks of its session ([AutomationRecorder.Host]); every member runs on the session's thread. */
    private inner class RecorderHost : AutomationRecorder.Host {
        override val document: Project? get() = history?.present

        override val writable: Boolean get() = _state.value.playback == PlaybackState.Playing && !capturing

        override fun readTransport(into: TransportSnapshot) = audio.readTransport(into)

        override fun repeatSpan(beats: Double): RepeatSpan? {
            val project = history?.present ?: return null
            return repeatSync.clip(project)?.let { RepeatSpan.at(beats, it, project.stepGrid) }
        }

        override fun sendValue(shown: Project, target: AutomationTarget) = pushPlain(shown, target)

        override fun sendCurve(shown: Project, target: AutomationTarget) = automationSync.follow(shown, target)

        override fun commit(pass: RecordAutomation): EditRejection? {
            closeEditGroup() // the pass is a step of its own, whatever was dragged before it
            return edit(pass).also { closeEditGroup() }
        }

        override fun recorded(targets: ImmutableList<AutomationTarget>, from: Beats, to: Beats) {
            _state.update { it.copy(automationNotice = AutomationNotice.Recorded(targets, from, to, step = it.historyStep)) }
        }

        override fun curveFull(target: AutomationTarget) {
            val serial = ++fullCurveNotices
            _state.update { it.copy(automationNotice = AutomationNotice.CurveFull(target, serial)) }
        }

        override fun passChanged() {
            val curves = history?.present?.let(recorder::workingCurves) ?: persistentMapOf()
            if (curves != _state.value.passCurves) _state.update { it.copy(passCurves = curves) }
        }
    }

    // --- The mixer (feature 012, contracts/mixer-session.md) -----------------------------------------------------------

    /**
     * A surface that shows the meters opened ([on]) or closed: metering runs while any is open (the sheet and a
     * window each hold one). Synchronous: the engine's switch is an atomic store. A transport that rebinds while a
     * holder is open is told again ([pushEngine]).
     */
    fun setMetering(on: Boolean) {
        val before = meterHolders
        meterHolders = if (on) before + 1 else (before - 1).coerceAtLeast(0)
        if (before == 0 && meterHolders == 1) audio.setMetering(true)
        if (before == 1 && meterHolders == 0) audio.setMetering(false)
    }

    /** Clears the clip latch of [id]'s strip at the engine's next block (spec FR-012). */
    fun resetTrackClip(id: TrackId) {
        val index = history?.present?.tracks?.indexOfFirst { it.id == id } ?: return
        if (index >= 0) audio.resetMixClip(index)
    }

    /** Clears the master's clip latch at the engine's next block (spec FR-012). */
    fun resetMasterClip() = audio.resetMixClip(MixSnapshot.MASTER_INDEX)

    // --- The effects' live readings (feature 013, contracts/effects-session.md "Readings") -----------------------------

    /**
     * A card that shows [id]'s live readings takes a slot: entry `slot` of what [effectTelemetry] reads is that effect's
     * from the engine's next block on. Returns the slot, 0…7, shared with every other holder of the same effect, or −1
     * when the eight are taken by other effects (the card then shows no live marker). Every call is paired with one
     * [unwatchEffect] of the slot it returned, −1 included. Synchronous: the engine's part is an atomic store, made
     * again by the session whenever a new transport or an undo gives the effect another handle.
     *
     * When the effect is an equaliser the slot also carries its live spectrum ([spectrumTelemetry], FR-073): the
     * session reads it from the engine while the slot is held and the transport is open, and stops with the last
     * holder.
     */
    fun watchEffect(id: EffectId): Int {
        val slot = watches.take(id)
        if (slot == EffectWatchSlots.NONE) return slot
        equaliserSlot[slot] = history?.present?.isEqualiser(id) == true
        if (!effectsBinding) pointWatches()  // a bind in flight ends by pointing them
        return slot
    }

    /** One holder of [slot] left; the last one empties the engine's slot. −1 (a card that got no slot) does nothing. */
    fun unwatchEffect(slot: Int) {
        if (watches.release(slot)) equaliserSlot[slot] = false
        syncSpectrum()
    }

    /** The engine's watch slots at the handles of now, and the spectrum's loop at the equalisers among them. */
    private fun pointWatches() {
        watches.point(effectsSync.handles)
        syncSpectrum()
    }

    /**
     * Tells the spectrum's poller which slots to read: those an equaliser's card holds while the engine's slot names
     * that equaliser, which is while the open transport holds it. None while the transport is closed or its racks are
     * still being created (no slot is pointed then: the bind ends by pointing them). A loop over eight flags; the
     * poller does nothing when the answer is the one it has.
     */
    private fun syncSpectrum() {
        var mask = 0
        if (transportOpen && !effectsBinding) {
            for (slot in equaliserSlot.indices) {
                if (equaliserSlot[slot] && watches.isPointed(slot)) mask = mask or (1 shl slot)
            }
        }
        spectrum.watch(mask)
    }

    private fun Project.isEqualiser(id: EffectId): Boolean =
        masterEffects.chain.any { it.id == id && it.type == EffectType.ParametricEq } ||
            tracks.any { track -> track.effects.chain.any { it.id == id && it.type == EffectType.ParametricEq } }

    // --- Overload (feature 013, spec FR-056; contracts/effects-session.md "Overload") ----------------------------------

    /**
     * One reading of the engine's health, handed in once a second by the app's health ticker (`AudioHealthTicker`), the
     * one-second reader that exists: the session launches nothing for it. The under-runs the open transport's stream
     * counted since the reading before, while any effect of the project sounds or the project has a drum track (feature
     * 014: drums alone can be the load), enter a ten-second window; three or more in it set
     * [SessionState.effectsOverloaded], until a screen has shown the notice ([overloadNoticeShown]).
     * A stream's first reading only says where its count stands: no stream ([health] is null), another screen's stream
     * (the transport is closed) or a count that fell (a new stream) start it afresh. Nothing is switched off.
     */
    fun audioHealthRead(health: AudioHealth?) {
        val project = history?.present
        if (health == null || project == null || !transportOpen) {
            lastUnderRuns = UNDER_RUNS_UNKNOWN
            return
        }
        val since = lastUnderRuns
        lastUnderRuns = health.xruns
        if (since == UNDER_RUNS_UNKNOWN || health.xruns <= since) return
        if (overloadNoticed || _state.value.effectsOverloaded || !(project.anyEffectSounding || project.hasDrums)) return
        val now = sessionStarted.elapsedNow().inWholeMilliseconds
        repeat(minOf(health.xruns - since, OVERLOAD_UNDER_RUNS)) { underRunsAtMillis.addLast(now) }
        while (underRunsAtMillis.size > OVERLOAD_UNDER_RUNS) underRunsAtMillis.removeFirst()
        if (underRunsAtMillis.size == OVERLOAD_UNDER_RUNS && now - underRunsAtMillis.first() < OVERLOAD_WINDOW_MS) {
            _state.update { it.copy(effectsOverloaded = true) }
        }
    }

    /**
     * The screen in front showed the overload notice: the flag goes down so that no other screen shows it again, the
     * notice is counted (`audio.overloadNotices`), and none follows until another project opens. A call while the flag
     * is down (a second screen that saw it in the same frame) does nothing.
     */
    fun overloadNoticeShown() {
        if (!_state.value.effectsOverloaded) return
        overloadNoticed = true
        overloadNotices++
        underRunsAtMillis.clear()
        _state.update { it.copy(effectsOverloaded = false) }
    }

    // --- The drums (feature 014, contracts/document-and-session.md §4) -------------------------------------------------

    /**
     * Pads came on show ([visible]) or left. Entering disarms an armed track (spec FR-004), since Pads has no Record,
     * and starts the kits' load when a project is open and it has not run. Leaving ends the repeat (FR-057): playback
     * runs straight on. Called by the shell's navigation alone, never by the app's lifecycle: a locked screen is not a
     * leave, and the engine keeps repeating behind it.
     */
    override fun padsVisible(visible: Boolean) {
        padsOnShow = visible
        if (!visible) {
            setRepeat(null)
            return
        }
        recording.disarm()
        if (history != null) loadKitsOnce()
    }

    /**
     * The pattern clip whose repetitions repeat, or none (spec FR-054; contracts/document-and-session.md §4.3): Pads
     * names the pattern it shows while it is on show with Loop on, and null otherwise. From then on the engine's rule
     * follows the project: an edit, an undo, a redo or a signature change that alters the clip's start, its length,
     * its offset or the pattern's length sends it again, and a clip that ceases to exist clears it. Another clip named
     * while the project plays takes over when the repetition that sounds ends (FR-055). Pause and Stop keep the rule;
     * [play] starts at the clip's start when the playhead stands outside the clip. A clip the project does not hold is
     * no clip, and none is held while a count-in or a take runs, nor while Pads is not on show by the shell's word
     * ([padsVisible]): its screen is still composed while the next destination fades in, and Timeline has no rule.
     */
    fun setRepeat(clipId: ClipId?) =
        repeatSync.hold(clipId.takeIf { padsOnShow }, history?.present, playing = isPlaying, capturing = capturing)

    /**
     * A tap on a pad: [sound] of the drum track [track] sounds at the engine's next block, playing or stopped (spec
     * FR-046). Nothing is sent before the kits are ready, so a pad touched earlier is silent and asks nothing of the
     * engine (FR-049), and nothing while a count-in or a take runs.
     */
    fun triggerSound(track: TrackId, sound: DrumSound, level: HitLevel) {
        val project = history?.present ?: return
        if (!_state.value.kitsReady || capturing) return
        drumsSync.trigger(project, track, sound, level)
    }

    /**
     * The audition of a hit just added or given another level (spec FR-041): it sounds as a tap does, but only while
     * the transport is stopped; while it plays, the pattern itself is what one hears.
     */
    fun auditionHit(track: TrackId, sound: DrumSound, level: HitLevel) {
        if (_state.value.playback is PlaybackState.Stopped) triggerSound(track, sound, level)
    }

    /**
     * Starts the kits' one load: the first of a project with a drum track opening, Pads coming on show with a project
     * open, and the first drum track being added (contracts/document-and-session.md §4.1). The 32 sounds are read and
     * decoded on the engine's blocking dispatcher; [SessionState.kitsReady] turns true when the last call has returned,
     * its duration is logged, and sounds that could not be loaded are reported once and stay silent. The job lives in
     * the session's scope, so it ends with it; nothing else starts it again.
     */
    private fun loadKitsOnce() {
        if (kitsJob != null) return
        kitsJob = scope.launch(CoroutineName("loadKits")) {
            val load = withContext(engineDispatcher) { drumsSync.loadKits() }
            _state.update { it.copy(kitsReady = true) }
            log("Drum kits: ${load.loaded} of ${load.total} sounds loaded in ${load.elapsedMillis} ms")
            if (load.failed > 0) _messages.trySend(SessionMessage.DrumSoundsFailed(load.failed))
        }
    }

    override suspend fun confirmLeave(): Boolean {
        val phase = recording.state.value.phase
        if (!isPlaying) {
            // A count-in cancels without a question (FR-022); the hand-over disarms as the host goes.
            if (phase is RecordingState.PreRoll) {
                recording.hostHidden()
                recording.awaitTakeEnded()
            }
            return true
        }
        val takeRuns = phase is RecordingState.Recording || phase is RecordingState.Finalising
        val answer = CompletableDeferred<Boolean>()
        _dialog.value = DialogRequest.StopAndLeave(recording = takeRuns) { result ->
            _dialog.value = null
            answer.complete(result)
        }
        if (!answer.await()) return false
        if (takeRuns) {
            recording.hostHidden()  // StopTake(Leaving): the take is kept
            recording.awaitTakeEnded()
        }
        dispatch(PlaybackEvent.LeaveConfirmed)
        _state.first { it.playback is PlaybackState.Stopped }
        return true
    }

    override fun transportHostVisible(visible: Boolean) {
        hostVisible = visible
        if (visible) {
            launchAttach()
        } else {
            // The recording session goes first (a count-in cancels, a take ends kept, the input closes), then the device.
            recording.hostHidden()
            // A running attach is left alone: its loop ends on [hostVisible], and an open in flight closes itself.
            detachTransport()
        }
    }

    private fun launchAttach() {
        if (opened == null || !detached || attachJob?.isActive == true) return
        attachJob = scope.launch(CoroutineName("attachTransport")) { attachTransport() }
    }

    /**
     * Hands the audio device over (the tuner or the standalone metronome opens its stream next); the project stays
     * open. Also what an open that finishes after the host has gone does to itself.
     */
    private fun detachTransport() {
        if (transportOpen) {
            transportOpen = false
            unbindEffects()
            drumsSync.unbind()
            automationSync.unbind()
            repeatSync.unbind()
            // The close runs on the engine's serial dispatcher (T102), under the mutex so a re-attach waits for it; the
            // next screen's start queues behind it on the same dispatcher, which keeps the hand-over ordered.
            scope.launch(CoroutineName("closeTransport")) { transportMutex.withLock { audio.closeTransport() } }
            recording.transportClosed()
        }
        if (opened != null) detached = true
    }

    /**
     * Takes the device back while the host is on screen. The screen that held it lets go as it leaves (after the
     * navigation fade, longer under a system animator scale), so a busy engine is retried for a while; a host that
     * goes away again ends the attempts.
     */
    private suspend fun attachTransport() {
        var attempts = 0
        while (hostVisible && opened != null && !transportOpen) {
            if (bindTransport()) return
            if (++attempts >= ATTACH_ATTEMPTS) return
            delay(ATTACH_RETRY_MS)
        }
    }

    /**
     * Opens the engine's transport for the open project and gives it everything a fresh transport forgets (tempo,
     * master, arrangement, click, racks) and the stopped position; true when the transport is open and bound. One open
     * at a time, and never cancelled once begun: a leave that lands while it runs closes it again as soon as it returns.
     * False when the host is hidden (also when it left while the racks were created), the device is busy or it failed.
     */
    private suspend fun bindTransport(): Boolean = transportMutex.withLock {
        withContext(NonCancellable) {
            if (transportOpen) return@withContext true // bound when it was opened
            if (!openTransportLocked()) return@withContext false
            detached = false
            val project = history?.present ?: return@withContext true
            pushEngine(project, _state.value.metronomeOn)
            if (!transportOpen) return@withContext false // the host left while the racks were created: the device is closing
            // Play may already have moved the state on from Stopped; either way the engine resumes where the user left.
            when (val playback = _state.value.playback) {
                is PlaybackState.Stopped -> audio.seek(playback.positionBeats)
                is PlaybackState.Starting -> audio.seek(playback.positionBeats)
                PlaybackState.Playing, PlaybackState.Pausing -> Unit // never with a transport opened a moment ago
            }
            true
        }
    }

    /**
     * The transport open while the host shows, under [transportMutex]: true when it is open afterwards. A host that
     * went away while the engine opened gets the device closed again at once; [transportOpen] only ever turns true here.
     */
    private suspend fun openTransportLocked(): Boolean {
        if (transportOpen) return true
        if (!hostVisible) return false
        if (audio.openTransport() != TransportOpenResult.Opened) return false
        if (!hostVisible) {
            audio.closeTransport()
            return false
        }
        transportOpen = true
        pushedPans.fill(0f)  // a fresh transport holds every track at the centre
        return true
    }

    /**
     * Everything the engine's transport must hold for [project], in the contract's order: the drum table goes just
     * before the arrangement it is paired with (feature 014). The racks come last (feature 013): theirs is the one part
     * that leaves the caller's thread, and whatever the project became meanwhile is sent when it returns.
     */
    private suspend fun pushEngine(project: Project, metronomeOn: Boolean) {
        audio.setTempo(project.tempo, project.timeSignature)
        audio.setMaster(project.masterVolume.toLinear())
        drumsSync.bind() // a new transport holds no drum table: it comes with the arrangement
        automationSync.bind() // nor a curve: the strips' come with the arrangement, the effects' once the racks are bound
        pushArrangement(project) {
            drumsSync.restore(project)
            automationSync.table(project, paired = true)
        }
        bridge.apply(settings, project.tempo, project.timeSignature)
        bridge.setEnabled(metronomeOn)
        if (meterHolders > 0) audio.setMetering(true)  // a mixer open across the rebind keeps its meters (feature 012)
        repeatSync.bind(project) // a new transport holds no rule: the pattern Pads has on repeat repeats in it too
        bindEffects(project)
    }

    /**
     * The racks of [project] into the transport that just opened (contracts/effects-session.md "The engine in step"): a
     * new transport holds no effect, and creating them all is many bounded calls, so they run on [engineDispatcher].
     * While they do, this thread leaves the racks alone ([inStep]); the bind ends with what the project became
     * meanwhile, or with nothing bound when the host left and the transport is closing.
     */
    private suspend fun bindEffects(project: Project) {
        if (project.holdsNoEffect()) {
            effectsSync.bind(project) // nothing to create: no reason to leave the thread
            return
        }
        bindEffectsElsewhere(project)
        // The effects have their handles now: the curves of their knobs join the strips' (feature 015). A project that
        // is being opened is not the history's yet; one that was edited while the racks were created is.
        if (transportOpen) automationSync.table(history?.present ?: project, paired = false)
    }

    /** The creates of [bindEffects], off this thread, and what the project became while they ran. */
    private suspend fun bindEffectsElsewhere(project: Project) {
        effectsBinding = true
        try {
            withContext(engineDispatcher) { effectsSync.bind(project) }
        } finally {
            effectsBinding = false
        }
        if (!transportOpen) {
            unbindEffects()
            return
        }
        val present = history?.present
        if (present != null && present !== project) effectsSync.restore(project, present)
        pointWatches() // the cards on show kept their slots: the new handles go into them, and an equaliser's spectrum is read again
    }

    /** The transport closed or is closing and took the engine's effects and slots with it; a bind in flight sees that when it returns. */
    private fun unbindEffects() {
        if (effectsBinding) return
        effectsSync.unbind()
        watches.transportClosed()
        syncSpectrum() // no transport, nothing to read: the spectrum's loop ends here
    }

    /**
     * One step of keeping the engine's racks in step, on the caller's thread, and the watch slots after it (an effect
     * that came back has another handle); left out while a bind runs, which ends with the difference.
     */
    private inline fun inStep(step: EffectsEngineSync.() -> Unit) {
        if (effectsBinding) return
        effectsSync.step()
        pointWatches()
    }

    // --- Open and close ----------------------------------------------------------------------------------------------

    private suspend fun install(id: ProjectId, opened: OpenedProject) {
        val project = opened.project
        // A tap on Tuner or Metronome during the start-up open leaves the device to that screen; the attach takes it back.
        transportMutex.withLock { withContext(NonCancellable) { openTransportLocked() } }
        val missing = LinkedHashSet(opened.missingAssets)
        pendingRetired.clear()
        for (assetId in project.assets.keys) {
            if (assetId in missing) continue
            val path = opened.audioPath(assetId)
            if (path == null || !sources.open(assetId, path)) missing += assetId
        }
        // A take the last run never adopted (a crash, a force quit: FR-023) joins the document as a settled edit.
        val recovered = ArrayList<Pair<AudioAssetId, String>>()
        var document = project
        for (manifest in repository.pendingTakes(id)) {
            when (val adopted = repository.adoptPendingTake(id, manifest)) {
                is AdoptedTake.Adopted -> {
                    val edit = RecordTake(manifest.trackId, adopted.assetId, adopted.asset, IdGenerator.clipId(), adopted.clip, manifest.startBeats)
                    when (val result = ProjectEditor.apply(document, edit)) {
                        is EditResult.Applied -> {
                            document = result.project
                            if (!sources.open(adopted.assetId, adopted.audioPath)) missing += adopted.assetId
                            recovered += adopted.assetId to adopted.overviewPath
                        }
                        is EditResult.Rejected -> pendingRetired += adopted.assetId
                    }
                }
                AdoptedTake.Discarded, is AdoptedTake.Failed -> Unit
            }
        }
        ensureSources(document)
        if (transportOpen) pushEngine(document, document.metronomeOn)
        val started = EditHistory.start(document)
        history = started
        this.opened = opened
        detached = !transportOpen
        lastEdit = null
        referencedAssets = document.assets.keys
        val viewState = repository.viewState(id)
        _state.value = SessionState(
            project = document,
            viewState = viewState,
            missingAssets = missing.toPersistentSet(),
            metronomeOn = document.metronomeOn,
            recording = recording.state.value,
            kitsReady = _state.value.kitsReady, // the kits are the engine's, not the project's
        )
        if (document.hasDrums) loadKitsOnce()
        for (assetId in project.assets.keys) {
            if (assetId in missing) continue
            opened.overviewPath(assetId)?.let { overviews.track(id, assetId, it) }
        }
        for ((assetId, overviewPath) in recovered) overviews.track(id, assetId, overviewPath)
        repository.setOpen(id)
        if (missing.isNotEmpty()) _messages.trySend(SessionMessage.AssetsMissing(missing.size))
        if (recovered.isNotEmpty() || pendingRetired.isNotEmpty()) {
            autosave.onEdit()
            autosave.flush()
        }
        // The host may have gone and come back while the sources opened: take the device back now.
        if (hostVisible) launchAttach()
    }

    private suspend fun closeCurrent() {
        // A running take ends kept and is adopted into the closing document before it is saved (FR-001, FR-022).
        if (recording.state.value.takeRunning) {
            recording.projectClosing()
            recording.awaitTakeEnded()
            autosave.flush()
        } else {
            recording.projectClosing()
        }
        overviews.clear()
        attachJob?.cancel()
        attachJob = null
        tempoJob?.cancel()
        tempoJob = null
        detached = false
        transportMutex.withLock { // after an open in flight, so the device never stays with a closed project
            if (transportOpen) {
                audio.closeTransport() // before the sources: the engine refuses to close a source its arrangement still references
                transportOpen = false
            }
        }
        unbindEffects()
        drumsSync.unbind()
        automationSync.unbind()
        automationSync.forget()
        recorder.forget() // nothing of a pass outlives its project, and nothing stays armed for the next one
        armed.disarmAll()
        repeatSync.unbind()
        repeatSync.forget()
        lastUnderRuns = UNDER_RUNS_UNKNOWN
        underRunsAtMillis.clear()
        overloadNoticed = false // the next project may have its own notice
        sources.closeAll()
        history = null
        opened = null
        lastEdit = null
        referencedAssets = emptySet()
        settingsDraft.value = null
    }

    private fun publishUnavailable(reason: String) {
        _state.value = SessionState(unavailable = reason, kitsReady = _state.value.kitsReady)
        _messages.trySend(SessionMessage.DocumentUnavailable(reason))
    }

    // --- Engine binding ----------------------------------------------------------------------------------------------

    /**
     * Opens the further sources [project]'s clips need: one per clip of an asset that sounds at the same time as another
     * of it ([ArrangementMapper.sourcesNeeded]; a source has one read position). The number opened.
     */
    private suspend fun ensureSources(project: Project): Int {
        var opened = 0
        for ((assetId, needed) in ArrangementMapper.sourcesNeeded(project)) opened += sources.ensure(assetId, needed)
        return opened
    }

    private suspend fun ensureSourcesAndPush() {
        val project = history?.present ?: return
        if (ensureSources(project) > 0 && transportOpen) pushArrangement(project)
    }

    /**
     * A synchronous edit (a move, a split, an undo) can make clips of one asset overlap. The arrangement just pushed
     * shares the sources open now, so every clip plays; the missing sources open on the session's scope and the
     * arrangement is pushed again with them.
     */
    private fun topUpSources(project: Project) {
        if (!sources.lacks(ArrangementMapper.sourcesNeeded(project))) return
        scope.launch(CoroutineName("ensureSources")) { ensureSourcesAndPush() }
    }

    /**
     * The smallest engine update for a settled [edit] that turned [before] into [project] (contracts/project-session.md
     * "Engine binding rules"; for the seven rack edits contracts/effects-session.md "The engine in step").
     */
    private fun applyToEngine(before: Project, project: Project, edit: ProjectEdit) {
        when (edit) {
            is SetGain -> pushTrack(project, edit.id)
            is SetPan -> pushPan(project, edit.id)
            is SetMuted -> pushTrack(project, edit.id)
            is SetSoloed -> project.tracks.indices.forEach { pushTrack(project, it) }
            is SetTempo -> pushTempoAtRest(project)
            is SetTimeSignature -> {
                tempoJob?.cancel()
                tempoJob = null
                pushTempo(project)
                inStep { apply(before, project, edit) } // a delay in time is held in beats of the signature's unit
                drumsSync.apply(before, project, edit) // the grid: a bar's steps and a step's length are the signature's
            }
            is SetMasterVolume -> audio.setMaster(project.masterVolume.toLinear())
            is RenameProject, is SetDescription, is SetKey, is RenameTrack, is SetLabel, is SetCountIn -> Unit
            // Which track is at which index changes: the drum table goes first, paired with the arrangement (feature 014).
            // The automation table goes with them, so no curve meets another track at its old index (feature 015).
            is AddTrack, is AddDrumTrack, is MoveTrack, is DeleteTrack, is ImportAsNewTracks -> pushArrangement(project) {
                drumsSync.apply(before, project, edit)
                automationSync.table(project, paired = true)
            }
            is ImportToTrack, is RecordTake, is SetFollowsTempo -> pushArrangement(project)
            is SplitClip -> pushClipEdit(before, project, edit, edit.clipId)
            is MoveClip -> pushClipEdit(before, project, edit, edit.clipId)
            is DeleteClip -> pushClipEdit(before, project, edit, edit.clipId)
            is AddEffect, is RemoveEffect, is MoveEffect, is SetEffectOn, is SetRackOn, is SetEffectSettings, is AdjustEffect -> inStep { apply(before, project, edit) }
            // A pattern, a pattern clip, a kit, the swing, a sound's setting: the drum table alone (feature 014).
            is AddPatternClip, is DuplicatePatternClip, is SetPatternClipLength, is SetHit, is PaintHit, is SetPattern, is SetPatternLength,
            is SetKit, is SetSwing, is SetSoundGain, is SetSoundMuted, is SetSoundSoloed -> drumsSync.apply(before, project, edit)
            // A curve's points, its switch or its end (feature 015): the automation alone, below.
            is AddAutomationPoint, is MoveAutomationPoints, is RemoveAutomationPoints, is SetAutomationBend, is SetAutomationOn,
            is ClearAutomation, is RecordAutomation -> Unit
        }
        // After the edit's own calls (feature 015, contracts/document-and-session.md §5): a curve that changed, one a
        // hand switched off, whose value has just been sent, and the table when a rack lost an effect.
        automationSync.apply(before, project, edit)
    }

    /** The stored value of the setting at [target] by its own setter: what goes before a curve leaves the engine (rule 2). */
    private fun pushPlain(project: Project, target: AutomationTarget) {
        when (target) {
            is AutomationTarget.TrackVolume -> pushTrack(project, target.track)
            is AutomationTarget.TrackPan -> pushPan(project, target.track)
            AutomationTarget.MasterVolume -> audio.setMaster(project.masterVolume.toLinear())
            is AutomationTarget.EffectKnob -> inStep { settings(project, target.rack, target.effect) }
        }
    }

    /** An edit of one clip is the drum table's when the clip was a pattern clip and the arrangement's when it was an audio clip. */
    private fun pushClipEdit(before: Project, project: Project, edit: ProjectEdit, clipId: ClipId) {
        if (before.findPatternClip(clipId) != null) drumsSync.apply(before, project, edit) else pushArrangement(project)
    }

    private fun pushTrack(project: Project, id: TrackId) {
        val index = project.tracks.indexOfFirst { it.id == id }
        if (index >= 0) pushTrack(project, index)
    }

    private fun pushTrack(project: Project, index: Int) {
        val render = ArrangementMapper.track(project, index)
        audio.setTrack(index, render.gainLinear, render.audible)
    }

    private fun pushPan(project: Project, id: TrackId) {
        val index = project.tracks.indexOfFirst { it.id == id }
        if (index >= 0) pushPan(index, project.tracks[index].pan)
    }

    /** The lock-free pan path (feature 012, research R4): an atomic store the callback ramps toward at its next block. */
    private fun pushPan(index: Int, pan: Pan) {
        if (index >= pushedPans.size) return
        val linear = pan.toLinear()
        pushedPans[index] = linear
        audio.setPan(index, linear)
    }

    /** Pan is not in the arrangement struct: after one, every index whose pan the engine does not hold yet is pushed. */
    private fun pushPans(project: Project) {
        for ((index, track) in project.tracks.withIndex()) {
            if (index >= pushedPans.size) break
            if (pushedPans[index] != track.pan.toLinear()) pushPan(index, track.pan)
        }
    }

    /**
     * Every tempo the engine gets while it plays re-positions all clips, a short gap in the sound, and a drag of the dial
     * makes one per frame. The engine keeps the last tempo until the dial rests; its position is in beats, so the ruler
     * and the playhead stay right meanwhile (contracts/clip-tempo.md).
     */
    private fun pushTempoAtRest(project: Project) {
        tempoJob?.cancel()
        tempoJob = null
        if (!isPlaying) return pushTempo(project)
        tempoJob = scope.launch(CoroutineName("tempoAtRest")) {
            delay(TEMPO_REST_MS)
            pushWaitingTempo()
        }
    }

    /** Sends the tempo that waits for the dial to rest, if one does; not while another screen holds the device (the bind sends it). */
    private fun pushWaitingTempo() {
        val waiting = tempoJob ?: return
        tempoJob = null
        waiting.cancel()
        if (transportOpen) history?.present?.let(::pushTempo)
    }

    private fun pushTempo(project: Project) {
        audio.setTempo(project.tempo, project.timeSignature)
        pushArrangement(project)
        bridge.apply(settings, project.tempo, project.timeSignature)
    }

    /**
     * The arrangement of [project]. [paired] runs just before it is set, and only when it is: what must take effect in
     * the same block as this arrangement, the drum table of a new order of tracks (feature 014), is sent there.
     */
    private inline fun pushArrangement(project: Project, paired: () -> Unit = {}) {
        when (val result = ArrangementMapper.map(project, sources.handles)) {
            is ArrangementResult.Mapped -> {
                paired()
                audio.setArrangement(result.snapshot)
                pushPans(project)
                inStep { afterArrangement(project) } // a rack is the engine's by track index, as a pan is
            }
            ArrangementResult.TooLarge -> _messages.trySend(SessionMessage.ProjectTooLarge)
        }
    }

    /** Play from a stop clears every latch while a mixer shows them (spec FR-012 "until playback next starts from a stop"). */
    private fun resetLatches() {
        val tracks = history?.present?.tracks ?: return
        for (index in tracks.indices) audio.resetMixClip(index)
        audio.resetMixClip(MixSnapshot.MASTER_INDEX)
    }

    /**
     * Undo and redo re-push what differs from [before] (the metronome toggle and the count-in stay as they are: not
     * history) and return the step's change.
     */
    private fun restore(next: EditHistory, before: Project): ProjectChange? {
        val project = next.present.copy(metronomeOn = before.metronomeOn, countIn = before.countIn)
        val restored = next.copy(present = project)
        lastEdit = null
        history = restored
        recorder.documentChanged()
        // What is heard: the documents themselves unless a pass is being recorded (feature 015).
        val heard = recorder.shown(project)
        val heardBefore = recorder.shown(before)
        tempoJob?.cancel() // the step sends the tempo it restores
        val tempoWaited = tempoJob != null
        tempoJob = null
        if (tempoWaited || project.tempo != before.tempo || project.timeSignature != before.timeSignature) {
            audio.setTempo(project.tempo, project.timeSignature)
            bridge.apply(settings, project.tempo, project.timeSignature)
        }
        if (heard.masterVolume != heardBefore.masterVolume) audio.setMaster(heard.masterVolume.toLinear())
        // A step may have changed the drums, the tracks' order or both. Only a new order needs the automation table in
        // the arrangement's own block; otherwise it goes last, after every stored value the step restored (rule 2).
        val reordered = !sameTrackOrder(before, project)
        pushArrangement(heard) {
            drumsSync.restore(project)
            if (reordered) automationSync.table(heard, paired = true)
        }
        inStep { restore(heardBefore, heard) }
        automationSync.table(heard, paired = false) // also the curves of an effect that came back with another handle
        topUpSources(project)
        settle(restored)
        return ProjectChange.between(before, project)
    }

    /** True when [after] holds the tracks of [before] at the same indices: no setting of a strip or a rack changed its address. */
    private fun sameTrackOrder(before: Project, after: Project): Boolean =
        before.tracks.size == after.tracks.size && after.tracks.indices.all { before.tracks[it].id == after.tracks[it].id }

    /** After the history changed, by an edit, an undo or a redo: retire what no snapshot references, schedule the save, publish one step more. */
    private fun settle(next: EditHistory) {
        retireUnreferenced(next)
        autosave.onEdit()
        val project = next.present
        repeatSync.sync(project) // after the step's arrangement and drum table: the rule they may have altered
        _state.update {
            it.copy(project = project, canUndo = next.canUndo, canRedo = next.canRedo, metronomeOn = project.metronomeOn, historyStep = it.historyStep + 1)
        }
    }

    private fun retireUnreferenced(next: EditHistory) {
        val referenced = HashSet<AudioAssetId>()
        for (snapshot in next.snapshots) referenced += snapshot.assets.keys
        for (assetId in referencedAssets) {
            if (assetId in referenced) continue
            retire(assetId)
        }
        referencedAssets = referenced
    }

    private fun retire(assetId: AudioAssetId) {
        sources.close(assetId)
        overviews.stop(assetId)
        pendingRetired += assetId
        _state.update { it.copy(assetsReady = it.assetsReady.removing(assetId), overviews = it.overviews.removing(assetId), missingAssets = it.missingAssets.removing(assetId)) }
    }

    /**
     * A run of one control's steps is one undo step: a gain or pan drag on one track, a master drag, a tempo scrub (spec
     * FR-035; feature 012 FR-005), and a run of adjustments of one effect, whichever of its knobs or handles made them
     * (feature 013, spec FR-014). The six other rack edits are each a step of their own. Since feature 014
     * (contracts/document-and-session.md §3) a paint is one step: a `PaintHit` joins the `PaintHit` before it on the
     * same clip, whatever its sound, until the step field closes the group; a swing drag on one track and a level drag
     * on one sound of one track are one step each. Every other drum edit is a step of its own. Since feature 015 a run
     * of moves of the same points of one curve, and a run of bends of one stretch, are one step each.
     */
    private fun coalesces(edit: ProjectEdit, last: ProjectEdit?): Boolean = when (edit) {
        is SetGain -> last is SetGain && last.id == edit.id
        is SetPan -> last is SetPan && last.id == edit.id
        is SetMasterVolume -> last is SetMasterVolume
        is SetTempo -> last is SetTempo
        is AdjustEffect -> last is AdjustEffect && last.target == edit.target && last.id == edit.id
        is AddTrack, is RenameTrack, is SetLabel, is SetMuted, is SetSoloed, is MoveTrack, is DeleteTrack, is ImportClips, is SplitClip,
        is MoveClip, is DeleteClip, is SetFollowsTempo, is SetTimeSignature, is RenameProject, is SetDescription, is SetKey, is RecordTake, is SetCountIn -> false
        is AddEffect, is RemoveEffect, is MoveEffect, is SetEffectOn, is SetRackOn, is SetEffectSettings -> false
        is PaintHit -> last is PaintHit && last.clipId == edit.clipId
        is SetSwing -> last is SetSwing && last.track == edit.track
        is SetSoundGain -> last is SetSoundGain && last.track == edit.track && last.sound == edit.sound
        is AddDrumTrack, is AddPatternClip, is DuplicatePatternClip, is SetPatternClipLength, is SetHit, is SetPattern, is SetPatternLength,
        is SetKit, is SetSoundMuted, is SetSoundSoloed -> false
        // Feature 015 (spec FR-029): a drag, a run of stepper taps or of keys moves the same points again and again, and
        // a bend handle's drag bends the same stretch; every other edit of a curve is a step of its own.
        is MoveAutomationPoints -> last is MoveAutomationPoints && last.target == edit.target && last.first == edit.first && last.points.size == edit.points.size
        is SetAutomationBend -> last is SetAutomationBend && last.target == edit.target && last.index == edit.index
        is AddAutomationPoint, is RemoveAutomationPoints, is SetAutomationOn, is ClearAutomation, is RecordAutomation -> false
    }

    // --- Playback policy ---------------------------------------------------------------------------------------------

    private fun dispatch(event: PlaybackEvent) {
        val before = _state.value.playback
        val outcome = PlaybackPolicy.onEvent(before, event)
        _state.update { it.copy(playback = outcome.state) }
        trackRunStart(before, event, outcome.transition)
        when (val transition = outcome.transition) {
            PlaybackTransition.Start -> {
                if (before is PlaybackState.Stopped && meterHolders > 0) resetLatches()
                if (startJob?.isActive != true) startJob = scope.launch(CoroutineName("startPlayback")) { startPlayback() }
            }
            PlaybackTransition.BecomePlaying -> startEndWatch()
            PlaybackTransition.StopWithMessage -> {
                host.release()
                _messages.trySend(SessionMessage.StartFailed)
            }
            PlaybackTransition.Pause -> stopEngine(before)
            is PlaybackTransition.Seek -> {
                // Feature 015, spec FR-037: a jump while a move is written ends its stretch where playback left.
                if (before == PlaybackState.Playing) recorder.jump(transition.beats)
                seekingTo = transition.beats
                seekRequests.trySend(transition.beats)
            }
            PlaybackTransition.None -> Unit
        }
    }

    /**
     * The return point of the end-of-project stop: the position this run began from. A Play (or a take that starts
     * playback) begins a run at the stopped position; a seek, skip or bar step starts a new run from its target.
     */
    private fun trackRunStart(before: PlaybackState, event: PlaybackEvent, transition: PlaybackTransition) {
        if (transition is PlaybackTransition.Seek) {
            runStartBeats = transition.beats
        } else if (event == PlaybackEvent.Play || event == PlaybackEvent.RecordStarted) {
            if (before is PlaybackState.Stopped) runStartBeats = before.positionBeats
        }
    }

    /** Watches the engine position while playing and stops at the end of the last clip (live length, never during a take). */
    private fun startEndWatch() {
        if (endWatchJob?.isActive == true) return
        endWatchJob = scope.launch(CoroutineName("watchProjectEnd")) {
            while (_state.value.playback == PlaybackState.Playing) {
                delay(endWatchIntervalMs)
                if (_state.value.playback != PlaybackState.Playing) break
                if (reachedEnd()) {
                    stopAtEnd()
                    break
                }
            }
        }
    }

    private fun reachedEnd(): Boolean {
        when (recording.state.value.phase) {
            is RecordingState.PreRoll, is RecordingState.Recording, is RecordingState.Finalising -> return false
            RecordingState.Disarmed, is RecordingState.Arming, is RecordingState.Armed -> Unit
        }
        val length = history?.present?.lengthBeats ?: return false
        return length > Beats.Zero && readEnginePosition() >= length
    }

    /** The same stop as Pause, then the playhead goes back to where the run began. */
    private fun stopAtEnd() {
        dispatch(PlaybackEvent.Pause)
        dispatch(PlaybackEvent.Seek(runStartBeats))
    }

    /** Runs once per Start; a pause that lands while it waits for the transport ends it before the engine plays. */
    private suspend fun startPlayback() {
        attachJob?.join() // play right after returning to the Timeline waits for the transport to be back
        // A project with a drum track waits for the kits while they load (feature 014, spec FR-049): its first bar
        // would otherwise pass in silence. A project without one never waits, loaded or not.
        if (history?.present?.hasDrums == true) kitsJob?.join()
        if (_state.value.playback !is PlaybackState.Starting) return
        val project = history?.present
        val result = PerfTrace.section(PerfSection.TRANSPORT_PLAY) {
            if (project == null || !bindTransport()) {
                PlayResult.Failed(NO_TRANSPORT)
            } else if (_state.value.playback !is PlaybackState.Starting) {
                return@section null
            } else {
                host.keepAlive(PlaybackNotification(TransportCopy.playing, project.name))
                audio.play()
            }
        }
        when (result) {
            null -> Unit // paused while the transport was being bound: nothing started
            PlayResult.Started -> if (_state.value.playback is PlaybackState.Starting) {
                dispatch(PlaybackEvent.Started)
            } else {
                audio.pause()
                host.release()
            }
            is PlayResult.Failed -> dispatch(PlaybackEvent.Failed)
        }
    }

    /**
     * Pause is synchronous in the seam: the engine stops at its next block and the position is final at once. From
     * [PlaybackState.Starting] the engine has not taken the stored position yet, so that position stays.
     */
    private fun stopEngine(before: PlaybackState) {
        // Feature 015, spec FR-036: the pass ends with playback, while the transport still reads where it is.
        recorder.passEnded()
        audio.pause()
        host.release()
        val position = if (before is PlaybackState.Starting) before.positionBeats else readEnginePosition()
        dispatch(PlaybackEvent.Paused(position))
        pushWaitingTempo()
    }

    private fun readEnginePosition(): Beats {
        audio.readTransport(positionSnapshot)
        return Beats(positionSnapshot.positionBeats)
    }

    /**
     * The audible place in beats as of [frameNanos], for the controls that follow a curve (feature 015, contracts/
     * document-and-session.md §8): where the listener is while the project plays, the stopped playhead otherwise.
     */
    private fun audiblePlace(frameNanos: Long): Double {
        val project = history?.present ?: return 0.0
        return when (val playback = _state.value.playback) {
            is PlaybackState.Stopped -> playback.positionBeats.value
            is PlaybackState.Starting -> playback.positionBeats.value
            PlaybackState.Playing, PlaybackState.Pausing -> {
                readFrame(frameNanos, automationFrame)
                (automationFrame.audiblePositionSeconds * project.tempo.bpm / SECONDS_PER_MINUTE).coerceAtLeast(0.0)
            }
        }
    }

    private fun readFrame(frameNanos: Long, into: TransportSnapshot) {
        if (frameNanos != lastFrameNanos) {
            lastFrameNanos = frameNanos
            audio.readTransport(frameSnapshot)
        }
        into.copyFrom(frameSnapshot)
    }

    private fun readMixFrame(frameNanos: Long, into: MixSnapshot) {
        if (frameNanos != lastMixFrameNanos) {
            lastMixFrameNanos = frameNanos
            audio.readMix(mixFrameSnapshot)
        }
        into.copyFrom(mixFrameSnapshot)
    }

    private fun readEffectsFrame(frameNanos: Long, into: EffectLevels) {
        if (frameNanos != lastEffectsFrameNanos) {
            lastEffectsFrameNanos = frameNanos
            effects.readEffects(effectsFrameLevels)
        }
        into.copyFrom(effectsFrameLevels)
    }

    // --- Observers ---------------------------------------------------------------------------------------------------

    private suspend fun observeEngineEvents() {
        audio.events.collect { event ->
            when (event) {
                AudioEvent.Interrupted -> {
                    recording.interrupted()  // the take ends kept before the playback policy pauses (FR-021)
                    dispatch(PlaybackEvent.Interrupted)
                }
                AudioEvent.InterruptionEnded -> dispatch(PlaybackEvent.InterruptionEnded)
                AudioEvent.DeviceLost, AudioEvent.OutputRouteLost -> dispatch(PlaybackEvent.RouteLost)
                AudioEvent.InputRouteChanged -> recording.inputRouteChanged()
                is AudioEvent.OutputRouteChanged -> recording.outputRouteChanged(event.isSpeaker)
            }
        }
    }

    private suspend fun observeMetronomePreferences() {
        preferences.snapshot.collect { snapshot ->
            if (snapshot.settings == settings) return@collect
            settings = snapshot.settings
            // Not while detached: the shared click renderer then belongs to the standalone metronome; the attach re-applies.
            if (transportOpen) history?.present?.let { bridge.apply(settings, it.tempo, it.timeSignature) }
        }
    }

    private suspend fun observeHostStopRequests() {
        host.stopRequests.collect { dispatch(PlaybackEvent.HostStop) }
    }

    /** Seeks are conflated: a scrub lands on the latest position and never queues the engine's re-prime. */
    private suspend fun observeSeekRequests() {
        for (beats in seekRequests) {
            // While another screen holds the device the stored position moves alone; the bind pushes it on return.
            // Under the transport mutex, so a scrub never overtakes the bind's own seek.
            transportMutex.withLock { if (transportOpen) PerfTrace.section(PerfSection.TRANSPORT_SEEK) { audio.seek(beats) } }
            // The transport reads the new place from here on; a later seek that waits keeps the recorder at its own.
            if (beats == seekingTo) {
                seekingTo = null
                recorder.landed()
            }
        }
    }

    /**
     * The recording session's state, mirrored into this one's. The start of a count-in or a take ends a pass that is
     * being recorded and disarms every setting (feature 015, spec FR-038), before any screen sees the take.
     */
    private suspend fun observeRecording() {
        var running = false
        recording.state.collect { ui ->
            if (ui.takeRunning && !running) recorder.countInStarted()
            running = ui.takeRunning
            _state.update { it.copy(recording = ui) }
        }
    }

    private fun onOverview(assetId: AudioAssetId, status: OverviewStatus, overview: WaveformOverview?) {
        _state.update { current ->
            if (current.project?.assets?.containsKey(assetId) != true) return@update current
            current.copy(
                assetsReady = current.assetsReady.putting(assetId, status),
                overviews = if (overview == null) current.overviews else current.overviews.putting(assetId, overview),
            )
        }
    }

    // --- Save and import ---------------------------------------------------------------------------------------------

    private suspend fun persist() {
        val project = history?.present ?: return
        val retired = pendingRetired.toSet()
        pendingRetired.clear()
        _state.update { it.copy(saving = true) }
        try {
            PerfTrace.section(PerfSection.TIMELINE_PROJECT_SAVE) { repository.save(project, retired) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            pendingRetired += retired
            _messages.trySend(SessionMessage.SaveFailed)
        } finally {
            _state.update { it.copy(saving = false) }
        }
    }

    private suspend fun importNow(projectId: ProjectId, files: List<PickedFile>, target: ImportTarget, skipped: List<SkippedItem>) = importMutex.withLock {
        val accepted = ArrayList<ImportResult.Accepted>()
        val refused = skipped.mapTo(ArrayList()) { it.name to DropCopy.skipText(it.reason) }
        for (file in files) {
            when (val result = repository.importAudio(projectId, file)) {
                is ImportResult.Accepted -> accepted += result
                is ImportResult.Refused -> refused += result.fileName to refusalText(result.reason)
            }
        }
        if (refused.isNotEmpty()) _messages.trySend(SessionMessage.ImportRefused(refused))
        if (accepted.isEmpty() || history?.present?.id != projectId) return@withLock
        val playable = accepted.filter { sources.open(it.assetId, it.audioPath) }
        val assets = accepted.associate { it.assetId to it.asset }
        // the clips are made at the project's tempo now (contracts/clip-tempo.md)
        val tempo = history?.present?.tempo ?: return@withLock
        val edit = when (target) {
            is ImportTarget.Track -> ImportToTrack(target.trackId, accepted.map { it.clip.toClip(IdGenerator.clipId(), target.atBeats, tempo) }, assets)
            is ImportTarget.NewTracks -> ImportAsNewTracks(
                accepted.map { NewTrackWithClip(IdGenerator.trackId(), ClipTemplate.nameOf(it.asset.fileName), it.clip.toClip(IdGenerator.clipId(), target.atBeats, tempo)) },
                assets,
            )
        }
        closeEditGroup()
        val rejection = edit(edit)
        if (rejection != null) {
            for (result in accepted) {
                sources.close(result.assetId)
                pendingRetired += result.assetId
            }
            autosave.onEdit()
            _messages.trySend(SessionMessage.EditRejected(rejection))
            return@withLock
        }
        val unplayable = accepted.map { it.assetId }.toSet() - playable.map { it.assetId }.toSet()
        if (unplayable.isNotEmpty()) {
            _state.update { it.copy(missingAssets = it.missingAssets.addingAll(unplayable)) }
            _messages.trySend(SessionMessage.AssetsMissing(unplayable.size))
        }
        for (result in playable) overviews.track(projectId, result.assetId, result.overviewPath)
        ensureSourcesAndPush()
    }

    private fun refusalText(reason: ImportRefusal): String = when (reason) {
        ImportRefusal.UnsupportedFormat -> "not a WAV, FLAC or MP3 file"
        ImportRefusal.TooManyChannels -> "more than two channels"
        ImportRefusal.TooLong -> "longer than 30 minutes"
        ImportRefusal.TooLarge -> "larger than 500 MB"
        ImportRefusal.Unreadable -> "could not be read"
    }

    private companion object {
        const val NOT_FOUND = "The project could not be found"
        /** `PlayResult.Failed` code when the transport could not be opened (the engine was busy or its device failed). */
        const val NO_TRANSPORT = -1

        /** The dial rests when no further tempo came for this long. */
        const val TEMPO_REST_MS = 150L
        const val SECONDS_PER_MINUTE = 60.0

        /** Before a stream's first health reading its under-run count is not known. */
        const val UNDER_RUNS_UNKNOWN = -1

        /** Spec FR-056 of feature 013: the sound broke up at least this often … */
        const val OVERLOAD_UNDER_RUNS = 3

        /** … within this long, while an effect sounded. */
        const val OVERLOAD_WINDOW_MS = 10_000L
    }
}

/** Taking the device back: the previous screen's stream closes as it leaves (after the navigation fade, longer under an
 * animator scale), so the open is retried for up to five seconds. */
/** The end-of-project watcher's reading interval in production: a stop that lands within one reading of the end. */
const val END_WATCH_INTERVAL_MS = 30L

private const val ATTACH_ATTEMPTS = 50
private const val ATTACH_RETRY_MS = 100L

/** True when no rack of the project holds an effect: a transport's bind then has nothing to create. */
private fun Project.holdsNoEffect(): Boolean = masterEffects.chain.isEmpty() && tracks.all { it.effects.chain.isEmpty() }
