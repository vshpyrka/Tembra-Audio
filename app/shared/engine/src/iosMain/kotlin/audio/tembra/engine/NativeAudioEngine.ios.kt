package audio.tembra.engine

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.metronome.BeatUnit
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.AudioFormat
import audio.tembra.core.project.Beats
import audio.tembra.core.recording.TakeStopReason
import audio.tembra.engine.cinterop.tembra_arrangement
import audio.tembra.engine.cinterop.tembra_automation_curve
import audio.tembra.engine.cinterop.tembra_automation_point
import audio.tembra.engine.cinterop.tembra_automation_read
import audio.tembra.engine.cinterop.tembra_automation_replace
import audio.tembra.engine.cinterop.tembra_automation_set
import audio.tembra.engine.cinterop.tembra_automation_state
import audio.tembra.engine.cinterop.tembra_capture_config
import audio.tembra.engine.cinterop.tembra_capture_read
import audio.tembra.engine.cinterop.tembra_capture_read_peaks
import audio.tembra.engine.cinterop.tembra_capture_reset_clip
import audio.tembra.engine.cinterop.tembra_capture_set_input_latency_ns
import audio.tembra.engine.cinterop.tembra_capture_snapshot
import audio.tembra.engine.cinterop.tembra_drum_sound_load
import audio.tembra.engine.cinterop.tembra_drum_state
import audio.tembra.engine.cinterop.tembra_drum_table
import audio.tembra.engine.cinterop.tembra_drum_trigger
import audio.tembra.engine.cinterop.tembra_drums_read
import audio.tembra.engine.cinterop.tembra_peak_bucket
import audio.tembra.engine.cinterop.tembra_record_config
import audio.tembra.engine.cinterop.tembra_repeat_rule
import audio.tembra.engine.cinterop.tembra_storage_free_bytes
import audio.tembra.engine.cinterop.tembra_take_info
import audio.tembra.engine.cinterop.tembra_transport_arm
import audio.tembra.engine.cinterop.tembra_transport_disarm
import audio.tembra.engine.cinterop.tembra_transport_record_cancel
import audio.tembra.engine.cinterop.tembra_transport_record_start
import audio.tembra.engine.cinterop.tembra_transport_record_stop
import audio.tembra.engine.cinterop.tembra_transport_set_drums
import audio.tembra.engine.cinterop.tembra_transport_set_monitor
import audio.tembra.engine.cinterop.tembra_audio_health
import audio.tembra.engine.cinterop.tembra_audio_info
import audio.tembra.engine.cinterop.tembra_audio_inspect
import audio.tembra.engine.cinterop.tembra_audio_overview_build
import audio.tembra.engine.cinterop.tembra_audio_state
import audio.tembra.engine.cinterop.tembra_clip_info
import audio.tembra.engine.cinterop.tembra_clip_source_close
import audio.tembra.engine.cinterop.tembra_clip_source_open
import audio.tembra.engine.cinterop.tembra_transport_close
import audio.tembra.engine.cinterop.tembra_transport_config
import audio.tembra.engine.cinterop.tembra_transport_open
import audio.tembra.engine.cinterop.tembra_transport_pause
import audio.tembra.engine.cinterop.tembra_transport_play
import audio.tembra.engine.cinterop.tembra_transport_read
import audio.tembra.engine.cinterop.tembra_transport_seek_beats
import audio.tembra.engine.cinterop.tembra_transport_set_arrangement
import audio.tembra.engine.cinterop.tembra_transport_set_master
import audio.tembra.engine.cinterop.tembra_transport_set_metronome
import audio.tembra.engine.cinterop.tembra_transport_set_repeat
import audio.tembra.engine.cinterop.tembra_transport_set_tempo
import audio.tembra.engine.cinterop.tembra_transport_set_track
import audio.tembra.engine.cinterop.tembra_transport_snapshot
import audio.tembra.engine.perf.AudioHealth
import audio.tembra.engine.cinterop.tembra_engine_audio_health
import audio.tembra.engine.cinterop.tembra_custom_sound_info
import audio.tembra.engine.cinterop.tembra_effect_create
import audio.tembra.engine.cinterop.tembra_effect_destroy
import audio.tembra.engine.cinterop.tembra_effect_levels
import audio.tembra.engine.cinterop.tembra_effect_set_enabled
import audio.tembra.engine.cinterop.tembra_effect_set_param
import audio.tembra.engine.cinterop.tembra_effect_set_params
import audio.tembra.engine.cinterop.tembra_effects_read
import audio.tembra.engine.cinterop.tembra_effects_read_spectrum
import audio.tembra.engine.cinterop.tembra_effects_watch
import audio.tembra.engine.cinterop.tembra_engine_abi_version
import audio.tembra.engine.cinterop.tembra_engine_describe
import audio.tembra.engine.cinterop.tembra_metronome_grid
import audio.tembra.engine.cinterop.tembra_metronome_load_custom_sound
import audio.tembra.engine.cinterop.tembra_mix_snapshot
import audio.tembra.engine.cinterop.tembra_mixer_read
import audio.tembra.engine.cinterop.tembra_mixer_reset_clip
import audio.tembra.engine.cinterop.tembra_mixer_set_metering
import audio.tembra.engine.cinterop.tembra_mixer_set_pan
import audio.tembra.engine.cinterop.tembra_metronome_preview
import audio.tembra.engine.cinterop.tembra_metronome_read
import audio.tembra.engine.cinterop.tembra_metronome_select_sound
import audio.tembra.engine.cinterop.tembra_metronome_set_grid
import audio.tembra.engine.cinterop.tembra_metronome_set_output_latency_ns
import audio.tembra.engine.cinterop.tembra_metronome_start
import audio.tembra.engine.cinterop.tembra_metronome_stop
import audio.tembra.engine.cinterop.tembra_metronome_tick
import audio.tembra.engine.cinterop.tembra_metronome_unload_custom_sound
import audio.tembra.engine.cinterop.tembra_pitch_reading
import audio.tembra.engine.cinterop.tembra_rack_set
import audio.tembra.engine.cinterop.tembra_rack_set_enabled
import audio.tembra.engine.cinterop.tembra_sample_load_wav
import audio.tembra.engine.cinterop.tembra_sample_play
import audio.tembra.engine.cinterop.tembra_sample_unload
import audio.tembra.engine.cinterop.tembra_test_signal
import audio.tembra.engine.cinterop.tembra_tone_start
import audio.tembra.engine.cinterop.tembra_tone_stop
import audio.tembra.engine.cinterop.tembra_tuner_config
import audio.tembra.engine.cinterop.tembra_tuner_read
import audio.tembra.engine.cinterop.tembra_tuner_set_gate
import audio.tembra.engine.cinterop.tembra_tuner_start
import audio.tembra.engine.cinterop.tembra_tuner_start_test_signal
import audio.tembra.engine.cinterop.tembra_tuner_stop
import kotlinx.cinterop.UShortVar
import kotlinx.coroutines.delay
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.free
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import platform.Foundation.NSLock
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

/**
 * Cinterop facade over the static engine archive. The `AVAudioSession` is configured around every stream
 * (research R3, R7): `playAndRecord` in measurement mode for listening, `playback` for tones, deactivated with
 * `notifyOthersOnDeactivation` when idle. The metronome also plays in `playback` and reports the session's output
 * latency at the start and on every route change while it runs (feature 004 R7), as does the project transport
 * (feature 009), whose arrangement struct is allocated once and refilled. The native structs live as long as the engine
 * object.
 *
 * The session is activated only by the call that moves the engine out of Idle and deactivated only when it returns
 * there (contracts/metronome-audio-kotlin.md): a refused start never deactivates under a running stream, and a stop
 * leaves the session alone while another stream runs. A preview click ends on its own, so the actual closes the output
 * and deactivates the session itself once the engine is back to Idle.
 */
@OptIn(ExperimentalForeignApi::class)
actual class NativeAudioEngine internal constructor(
    /** Where [reportOutputLatencyNanos] delivers the latency: the engine; tests record it instead. */
    private val engineLatencySink: (Long) -> Unit,
    /**
     * Where [arm] and [disarm] run their session switch and unit restart (feature 010, T100): serial, so a close never
     * overlaps an open and both keep their launch order; never the caller's thread, which is the main-immediate session
     * scope. Tests inject a counting dispatcher.
     */
    private val blocking: CoroutineDispatcher = EngineDispatchers.blocking,
) : AudioEngine {

    constructor() : this({ nanos -> tembra_metronome_set_output_latency_ns(nanos) })

    private val reading = nativeHeap.alloc<tembra_pitch_reading>()
    private val config = nativeHeap.alloc<tembra_tuner_config>()
    private val signal = nativeHeap.alloc<tembra_test_signal>()
    private val tick = nativeHeap.alloc<tembra_metronome_tick>()
    private val customInfo = nativeHeap.alloc<tembra_custom_sound_info>()
    private val transportConfig = nativeHeap.alloc<tembra_transport_config>()
    private val arrangement = nativeHeap.alloc<tembra_arrangement>()
    private val transport = nativeHeap.alloc<tembra_transport_snapshot>()
    // Feature 010: the capture structs, allocated once (the snapshot is read every frame).
    private val captureConfig = nativeHeap.alloc<tembra_capture_config>()
    private val capture = nativeHeap.alloc<tembra_capture_snapshot>()
    private val peakBuckets = nativeHeap.allocArray<tembra_peak_bucket>(PeakBuckets.DEFAULT_CAPACITY)
    private val peakNext = nativeHeap.alloc<ULongVar>()
    // Feature 012: the mixer's meter snapshot, allocated once (read every frame while the sheet is open).
    private val mix = nativeHeap.alloc<tembra_mix_snapshot>()
    // Feature 013: the effects' readings, allocated once (read every frame while a compressor's card is open).
    private val effectLevels = nativeHeap.alloc<tembra_effect_levels>()

    // Feature 014: one table and one state for the engine's life, as the arrangement above (52 KB, allocated once).
    private val drumTable = nativeHeap.alloc<tembra_drum_table>()
    private val drumState = nativeHeap.alloc<tembra_drum_state>()

    // Feature 015: one state for the engine's life (it may be read every frame), and the curves and the points of a
    // call as the engine's structs, kept and replaced by larger ones when a call needs more room.
    private val automationState = nativeHeap.alloc<tembra_automation_state>()
    private var automationCurves = nativeHeap.allocArray<tembra_automation_curve>(AUTOMATION_CURVES)
    private var automationCurveRoom = AUTOMATION_CURVES
    private var automationPoints = nativeHeap.allocArray<tembra_automation_point>(AUTOMATION_POINTS)
    private var automationPointRoom = AUTOMATION_POINTS

    /** Reused by every [setRepeat]: the rule as the engine's struct. */
    private val repeatRule = nativeHeap.alloc<tembra_repeat_rule>()

    /** Guards [previewGeneration] against a start or stop racing the main-queue check. */
    private val previewLock = NSLock()

    /** Bumped by every start and releasing stop; a scheduled preview check only acts while its generation is current. */
    private var previewGeneration = 0

    /** True while a preview check is scheduled for [previewGeneration]. */
    private var previewPending = false

    /** The C ABI revision this library was built with; tests check it. */
    internal fun abiVersion(): Int = tembra_engine_abi_version().toInt()

    override fun describe(): EngineDescriptor {
        val raw = tembra_engine_describe()?.toKString() ?: error("tembra_engine_describe() returned null")
        return EngineDescriptorParser.parse(raw)
    }

    private fun fill(source: TunerAnalysisConfig) {
        config.window_frames = source.windowFrames.toUInt()
        config.hop_frames = source.hopFrames.toUInt()
        config.min_hz = source.minHz
        config.max_hz = source.maxHz
        config.clarity_threshold = source.clarityThreshold
        config.peak_ratio = source.peakRatio
        config.median_size = source.medianSize.toUInt()
        config.watchdog_seconds = source.watchdogSeconds
    }

    override fun startListening(config: TunerAnalysisConfig): AudioResult {
        if (audioState != AudioState.Idle) return STATE_REFUSED
        cancelPreviewRelease()
        fill(config)
        IosAudioSession.activateForListening()
        val result = AudioResult.fromNative(tembra_tuner_start(this.config.ptr))
        if (result != AudioResult.Ok) IosAudioSession.deactivate()
        return result
    }

    override fun startTestSignal(signal: TestSignal, config: TunerAnalysisConfig): AudioResult {
        fill(config)
        this.signal.frequency_hz = signal.frequencyHz
        this.signal.amplitude = signal.amplitude
        this.signal.harmonics = signal.harmonics.toUInt()
        this.signal.fundamental_gain = signal.fundamentalGain
        return AudioResult.fromNative(tembra_tuner_start_test_signal(this.config.ptr, this.signal.ptr))
    }

    override fun stopListening() {
        tembra_tuner_stop()
        releaseSessionUnlessOwnedBy(AudioState.Tone, AudioState.Metronome, AudioState.Transport)
    }

    /** The engine keeps the value; the audio session is not touched, so a change while listening interrupts nothing. */
    override fun setNoiseGate(openDb: Float?): AudioResult =
        AudioResult.fromNative(tembra_tuner_set_gate(if (openDb != null) 1u else 0u, openDb ?: 0f))

    /**
     * Deactivates the session unless the engine is (still) in one of [owners], whose own stop releases it. Also cancels
     * a pending preview check, so the session is never deactivated twice.
     */
    private fun releaseSessionUnlessOwnedBy(vararg owners: AudioState) {
        if (audioState in owners) return
        cancelPreviewRelease()
        IosAudioSession.deactivate()
    }

    override fun readPitch(into: PitchSnapshot) {
        tembra_tuner_read(reading.ptr)
        into.sequence = reading.sequence.toLong()
        into.state = AudioState.fromNative(reading.state.toInt())
        into.sampleRate = reading.sample_rate.toInt()
        into.frequencyHz = reading.frequency_hz
        into.clarity = reading.clarity
        into.inputPeak = reading.input_peak
        into.hasPitch = reading.has_pitch.toInt() != 0
        into.synthetic = reading.synthetic.toInt() != 0
        into.inputLevelDb = reading.input_level_db
        into.gateOpen = reading.gate_open.toInt() != 0
    }

    override fun startTone(frequencyHz: Double, durationMs: Int): AudioResult =
        sound { tembra_tone_start(frequencyHz, durationMs.toUInt()) }

    /**
     * Tones and samples: from Idle they activate `playback`; over a sounding tone the engine re-arms it in the session
     * already active; while listening or the metronome runs the engine refuses, and the session is not touched.
     */
    private inline fun sound(start: () -> Int): AudioResult {
        when (audioState) {
            AudioState.Listening, AudioState.Metronome, AudioState.Transport -> return STATE_REFUSED
            AudioState.Tone -> return AudioResult.fromNative(start())
            AudioState.Idle -> Unit
        }
        cancelPreviewRelease()
        IosAudioSession.activateForPlayback()
        val result = AudioResult.fromNative(start())
        if (result != AudioResult.Ok) IosAudioSession.deactivate()
        return result
    }

    override fun loadSample(wavBytes: ByteArray): SampleHandle? {
        if (wavBytes.isEmpty()) return null
        val handle = wavBytes.usePinned { pinned ->
            tembra_sample_load_wav(pinned.addressOf(0).reinterpret(), wavBytes.size.toUInt())
        }
        return if (handle < 0) null else SampleHandle(handle)
    }

    override fun playSample(handle: SampleHandle, loop: Boolean): AudioResult =
        sound { tembra_sample_play(handle.id, if (loop) 1u else 0u) }

    override fun unloadSample(handle: SampleHandle) {
        tembra_sample_unload(handle.id)
    }

    override fun stopTone() {
        tembra_tone_stop()
        releaseSessionUnlessOwnedBy(AudioState.Listening, AudioState.Metronome, AudioState.Transport)
    }

    override fun setGrid(grid: MetronomeGrid): AudioResult = memScoped {
        // The engine validates the size (at most 32 levels, whole beats); the struct holds at most 32 levels. Allocated per
        // call: the Metronome screen sends its grid from the engine dispatcher and the Timeline's bridge from the main
        // thread, so a shared struct could be filled by both at once.
        val native = alloc<tembra_metronome_grid>()
        native.bpm = grid.tempo.bpm.toDouble()
        native.ticks_per_beat = grid.ticksPerBeat.toUInt()
        native.ticks_per_bar = grid.levels.size.toUInt()
        for (index in 0 until GRID_LEVELS) {
            native.levels[index] = grid.levels.getOrNull(index)?.native?.toUByte() ?: 0u
        }
        AudioResult.fromNative(tembra_metronome_set_grid(native.ptr))
    }

    override fun selectSound(sound: ClickSoundId): AudioResult = AudioResult.fromNative(tembra_metronome_select_sound(sound.native.toUInt()))

    override fun loadCustomSound(path: String): CustomSoundResult {
        val code = tembra_metronome_load_custom_sound(path, customInfo.ptr)
        if (code != 0) return CustomSoundResult.fromNativeError(code)
        return CustomSoundResult.Loaded(
            CustomSoundInfo(
                sourceRate = customInfo.source_rate.toInt(),
                sourceChannels = customInfo.source_channels.toInt(),
                sourceBits = customInfo.source_bits.toInt(),
                keptFrames = customInfo.kept_frames.toInt(),
                trimmedMs = customInfo.trimmed_ms,
                keptMs = customInfo.kept_ms,
            ),
        )
    }

    override fun unloadCustomSound() {
        tembra_metronome_unload_custom_sound()
    }

    override fun startMetronome(): AudioResult {
        if (audioState != AudioState.Idle) return STATE_REFUSED
        cancelPreviewRelease()
        IosAudioSession.activateForPlayback()
        reportOutputLatencyNanos(IosAudioSession.outputLatencyNanos())
        val result = AudioResult.fromNative(tembra_metronome_start())
        if (result == AudioResult.Ok) {
            IosAudioSession.routeChangeListener = { reportOutputLatencyNanos(IosAudioSession.outputLatencyNanos()) }
        } else {
            IosAudioSession.deactivate()
        }
        return result
    }

    override fun stopMetronome() {
        tembra_metronome_stop()
        if (audioState == AudioState.Idle) IosAudioSession.routeChangeListener = null
        releaseSessionUnlessOwnedBy(AudioState.Listening, AudioState.Tone, AudioState.Transport)
    }

    override fun previewClick(level: ClickLevel): AudioResult {
        if (audioState != AudioState.Idle) return STATE_REFUSED
        cancelPreviewRelease()
        IosAudioSession.activateForPlayback()
        val result = AudioResult.fromNative(tembra_metronome_preview(level.native.toUInt()))
        if (result == AudioResult.Ok) schedulePreviewRelease() else IosAudioSession.deactivate()
        return result
    }

    /**
     * Checks the engine state on the main queue every [PREVIEW_CHECK_INTERVAL_NANOS] and, once the click has ended,
     * closes the output unit the preview opened (the engine's tone stop, the documented end of a preview; a running unit
     * would make the deactivation fail as busy) and deactivates the session (`notifyOthersOnDeactivation`). Gives up
     * (leaving the unit and session to the next stop) after [PREVIEW_CHECKS] checks.
     */
    private fun schedulePreviewRelease() {
        previewLock.lock()
        val generation = ++previewGeneration
        previewPending = true
        previewLock.unlock()
        checkPreviewLater(generation, PREVIEW_CHECKS)
    }

    private fun checkPreviewLater(generation: Int, remaining: Int) {
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, PREVIEW_CHECK_INTERVAL_NANOS), dispatch_get_main_queue()) {
            previewLock.lock()
            try {
                if (generation != previewGeneration || !previewPending) return@dispatch_after
                when (audioState) {
                    AudioState.Idle -> {
                        previewPending = false
                        tembra_tone_stop()  // closes the unit the preview left open; the session cannot deactivate under it
                        IosAudioSession.deactivate()
                    }
                    AudioState.Tone ->
                        if (remaining > 1) checkPreviewLater(generation, remaining - 1) else previewPending = false
                    // Another stream took over; every start cancels this check first, so this is only a safeguard.
                    AudioState.Listening, AudioState.Metronome, AudioState.Transport -> previewPending = false
                }
            } finally {
                previewLock.unlock()
            }
        }
    }

    private fun cancelPreviewRelease() {
        previewLock.lock()
        previewGeneration++
        previewPending = false
        previewLock.unlock()
    }

    /** 0 means "measure the current route again": the session's latency is forwarded, never a 0 that would wipe it. */
    override fun reportOutputLatencyNanos(nanos: Long) {
        engineLatencySink(if (nanos > 0) nanos else IosAudioSession.outputLatencyNanos())
    }

    override fun readTick(into: TickSnapshot) {
        tembra_metronome_read(tick.ptr)
        into.tickIndex = tick.tick_index.toLong()
        into.beatIndex = tick.beat_index.toInt()
        into.level = ClickLevel.fromNative(tick.level.toInt())
        into.audibleInNanos = tick.audible_in_ns
        into.beatPeriodNanos = tick.beat_period_ns
        into.running = tick.running != 0u
        into.sampleRate = tick.sample_rate.toInt()
    }

    override val audioState: AudioState
        get() = AudioState.fromNative(tembra_audio_state().toInt())

    override fun audioHealth(): AudioHealth? = memScoped {
        val health = alloc<tembra_audio_health>()
        if (tembra_engine_audio_health(health.ptr) != 0) return null
        AudioHealth(
            callbacks = health.callbacks.toLong(),
            lastMicros = health.last_us.toInt(),
            maxMicros = health.max_us.toInt(),
            overBudget = health.over_budget.toInt(),
            xruns = health.xruns.toInt(),
            realtime = health.realtime.toInt() != 0,
            avgMicros = health.avg_us.toInt(),
            starvation = health.starvation.toInt(),
            clipsActive = health.clips_active.toInt(),
            inputOverruns = health.input_overruns.toInt(),
            recordBacklog = health.record_backlog.toInt(),
            inputXruns = health.input_xruns.toInt(),
            masterClips = health.master_clips.toInt(),
            brokenOutput = health.broken_output.toLong(),
            lateHits = health.late_hits.toInt(),
            inexactPassages = health.inexact_passages.toInt(),
            drumVoicesMax = health.drum_voices_max.toInt(),
            automationLate = health.automation_late.toInt(),
            automationCurvesMax = health.automation_curves_max.toInt(),
        )
    }

    override val events: Flow<AudioEvent> = IosAudioSession.events

    // --- Transport (feature 009, contracts/timeline-audio-kotlin.md) -------------------------------------------------

    /**
     * From Idle only: `playback` session, the route's latency reported for both renderers, then the engine; a refusal
     * deactivates again. The session activation and the RemoteIO unit's create, initialise and start run on the
     * [blocking] dispatcher (T102), never the caller's thread.
     */
    override suspend fun openTransport(): TransportOpenResult = withContext(blocking) {
        val state = audioState
        if (state != AudioState.Idle) return@withContext TransportOpenResult.Busy(state)
        cancelPreviewRelease()
        IosAudioSession.activateForPlayback()
        reportOutputLatencyNanos(IosAudioSession.outputLatencyNanos())
        transportConfig.reserved = 0u
        val code = tembra_transport_open(transportConfig.ptr)
        if (code != 0) {
            IosAudioSession.deactivate()
            return@withContext if (code == STATE_REFUSED.code) TransportOpenResult.Busy(audioState) else TransportOpenResult.DeviceFailed
        }
        IosAudioSession.routeChangeListener = { reportLatencies() }
        TransportOpenResult.Opened
    }

    /** Both latencies of the current route (feature 010, research R9): the output for the clock, the input for the alignment. */
    private fun reportLatencies() {
        reportOutputLatencyNanos(IosAudioSession.outputLatencyNanos())
        if (armed) tembra_capture_set_input_latency_ns(IosAudioSession.inputLatencyNanos())
    }

    /** The unit stops and is disposed and the session is released, on the [blocking] dispatcher (T102). */
    override suspend fun closeTransport() = withContext(blocking) {
        tembra_transport_close()
        armed = false
        if (audioState == AudioState.Idle) IosAudioSession.routeChangeListener = null
        releaseSessionUnlessOwnedBy(AudioState.Listening, AudioState.Tone, AudioState.Metronome)
    }

    override suspend fun openClipSource(path: String): ClipSourceResult = withContext(Dispatchers.IO) {
        memScoped {
            val info = alloc<tembra_clip_info>()
            val handle = tembra_clip_source_open(path, info.ptr)
            val format = AudioFormat.fromNative(info.format.toInt())
            if (handle < 0 || format == null) {
                ClipSourceResult.Undecodable
            } else {
                ClipSourceResult.Opened(
                    ClipSourceHandle(handle),
                    AudioInfo(format, channels = info.channels.toInt(), sampleRate = info.sample_rate.toInt(), frames = info.frames),
                )
            }
        }
    }

    override fun closeClipSource(handle: ClipSourceHandle) {
        tembra_clip_source_close(handle.id)
    }

    override fun setTempo(tempo: Tempo, signature: TimeSignature) {
        tembra_transport_set_tempo(tempo.bpm.toUInt(), signature.beats.toUInt(), beatUnitOf(signature.unit))
    }

    override fun setArrangement(snapshot: ArrangementSnapshot) {
        arrangement.track_count = snapshot.tracks.size.toUInt()
        arrangement.clip_count = snapshot.clips.size.toUInt()
        snapshot.tracks.forEachIndexed { index, track ->
            arrangement.tracks[index].gain_linear = track.gainLinear
            arrangement.tracks[index].audible = if (track.audible) 1u else 0u
        }
        snapshot.clips.forEachIndexed { index, clip ->
            val state = arrangement.clips[index]
            state.track = clip.trackIndex.toUInt()
            state.source = clip.source.id
            state.start_beats = clip.startBeats
            state.offset_frames = clip.offsetFrames
            state.length_frames = clip.lengthFrames
            state.tempo_bpm = clip.tempoBpm.toUInt()
            state.reserved = 0u
        }
        tembra_transport_set_arrangement(arrangement.ptr)
    }

    override fun setTrack(index: Int, gainLinear: Float, audible: Boolean) {
        tembra_transport_set_track(index.toUInt(), gainLinear, if (audible) 1u else 0u)
    }

    override fun setMaster(gainLinear: Float) {
        tembra_transport_set_master(gainLinear)
    }

    override fun setMetronome(enabled: Boolean) {
        tembra_transport_set_metronome(if (enabled) 1u else 0u)
    }

    /** The prime reads two seconds of every nearby clip (under 50 ms, but file I/O): off the main thread. */
    override suspend fun play(): PlayResult {
        val code = withContext(Dispatchers.IO) { tembra_transport_play() }
        return if (code == 0) PlayResult.Started else PlayResult.Failed(code)
    }

    override fun pause() {
        tembra_transport_pause()
    }

    override suspend fun seek(beats: Beats) {
        withContext(Dispatchers.IO) { tembra_transport_seek_beats(beats.value) }
    }

    override fun setRepeat(rule: RepeatRule?, atSpanEnd: Boolean) {
        if (rule == null) {
            tembra_transport_set_repeat(null, 0u)
            return
        }
        repeatRule.clip_start_beats = rule.clipStartBeats
        repeatRule.clip_end_beats = rule.clipEndBeats
        repeatRule.period_beats = rule.periodBeats
        repeatRule.offset_beats = rule.offsetBeats
        tembra_transport_set_repeat(repeatRule.ptr, if (atSpanEnd) 1u else 0u)
    }

    override fun readTransport(into: TransportSnapshot) {
        tembra_transport_read(transport.ptr)
        into.playing = transport.playing != 0u
        into.positionFrames = transport.position_frames
        into.positionBeats = transport.position_beats
        into.audiblePositionSeconds = transport.audible_seconds
        into.blockTimeNanos = transport.block_time_ns
        into.latencyNanos = transport.latency_ns
        into.sampleRate = transport.sample_rate.toInt()
        into.countInBeatsLeft = transport.count_in_beats_left
        into.recording = transport.recording != 0u
    }

    // --- Capture, takes and monitoring (feature 010, contracts/engine-c-abi-v7.md "Kotlin seam") ---------------------

    /** True between a successful [arm] and [disarm] (or the transport closing). */
    @Volatile
    private var armed = false

    /**
     * The session switches to `playAndRecord` before the unit restarts with its input bus (research R3), both
     * latencies are reported, then the engine arms. On the [blocking] dispatcher, never the caller's thread: the
     * restart and the switch take hundreds of milliseconds (T100; the unit is reconfigured here, not primed).
     */
    override suspend fun arm(maxChannels: Int): ArmResult = withContext(blocking) {
        if (audioState != AudioState.Transport) return@withContext ArmResult.NotTransport
        IosAudioSession.activateForRecording()
        reportOutputLatencyNanos(IosAudioSession.outputLatencyNanos())
        tembra_capture_set_input_latency_ns(IosAudioSession.inputLatencyNanos())
        // The route bounds the client format (T098): the unit's own hardware query is a 2-channel default on the first arm.
        captureConfig.max_channels = inputChannelLimit(maxChannels, IosAudioSession.inputChannels()).toUInt()
        captureConfig.reserved = 0u
        val code = tembra_transport_arm(captureConfig.ptr)
        if (code != 0) {
            IosAudioSession.activateForPlayback()
            return@withContext if (code == STATE_REFUSED.code) ArmResult.NotTransport else ArmResult.InputUnavailable
        }
        // The render callback publishes the armed snapshot on its next block: wait for it rather than report a rate of 0.
        repeat(ARM_SETTLE_MILLIS / ARM_POLL_MILLIS) {
            tembra_capture_read(capture.ptr)
            if (capture.armed.toInt() != 0 && capture.sample_rate.toInt() > 0) {
                armed = true
                return@withContext ArmResult.Armed(channels = capture.input_channels.toInt().coerceAtLeast(1), sampleRate = capture.sample_rate.toInt())
            }
            delay(ARM_POLL_MILLIS.toLong())
        }
        tembra_transport_disarm()
        IosAudioSession.activateForPlayback()
        ArmResult.InputUnavailable
    }

    /** The unit restarts without its input bus and the session returns to `playback`, on the [blocking] dispatcher (T100). */
    override suspend fun disarm() = withContext(blocking) {
        tembra_transport_disarm()
        if (armed && audioState == AudioState.Transport) {
            IosAudioSession.activateForPlayback()
            reportOutputLatencyNanos(IosAudioSession.outputLatencyNanos())
        }
        armed = false
    }

    override fun setMonitor(enabled: Boolean, trackIndex: Int) {
        tembra_transport_set_monitor(if (enabled) 1u else 0u, trackIndex.toUInt())
    }

    /** The staging file is created and the position primed (file I/O): off the main thread. */
    override suspend fun recordStart(config: RecordConfig): RecordStartResult = withContext(Dispatchers.IO) {
        memScoped {
            val record = alloc<tembra_record_config>()
            record.wav_path = config.wavPath.cstr.ptr
            record.track_index = config.trackIndex.toUInt()
            record.count_in_beats = config.countInBeats.toUInt()
            record.max_frames = config.maxFrames
            record.min_free_bytes = config.minFreeBytes.toULong()
            when (val code = tembra_transport_record_start(record.ptr)) {
                0 -> RecordStartResult.Started
                IO_ERROR -> RecordStartResult.FileFailed
                else -> {
                    tembra_capture_read(capture.ptr)
                    if (code == STATE_REFUSED.code && capture.armed != 0u) RecordStartResult.TakeRunning else RecordStartResult.NotArmed
                }
            }
        }
    }

    override fun recordCancel() {
        tembra_transport_record_cancel()
    }

    /** The drain and the header finalisation block for up to a second: off the main thread. */
    override suspend fun recordStop(): TakeInfo = withContext(Dispatchers.IO) {
        memScoped {
            val info = alloc<tembra_take_info>()
            if (tembra_transport_record_stop(info.ptr) != 0) {
                TakeInfo(startFrames = 0, startBeats = 0.0, frames = 0, channels = 0, sampleRate = 0, alignmentFrames = 0, stopReason = TakeStopReason.User)
            } else {
                TakeInfo(
                    startFrames = info.start_frames, startBeats = info.start_beats, frames = info.frames, channels = info.channels.toInt(),
                    sampleRate = info.sample_rate.toInt(), alignmentFrames = info.alignment_frames, stopReason = TakeStopReasonCodes.fromNative(info.stop_reason.toInt()),
                )
            }
        }
    }

    override fun readCapture(into: CaptureSnapshot) {
        tembra_capture_read(capture.ptr)
        into.armed = capture.armed != 0u
        into.recording = capture.recording != 0u
        into.preRoll = capture.pre_roll != 0u
        into.monitoring = capture.monitoring != 0u
        into.inputChannels = capture.input_channels.toInt()
        into.sampleRate = capture.sample_rate.toInt()
        into.peak[0] = capture.peak[0]
        into.peak[1] = capture.peak[1]
        into.clipped = capture.clipped != 0u
        into.framesCaptured = capture.frames_captured
        into.takeStartFrames = capture.take_start_frames
        into.alignmentFrames = capture.alignment_frames
        into.inputLatencyNanos = capture.input_latency_ns
        into.outputLatencyNanos = capture.output_latency_ns
        into.stopReason = TakeStopReasonCodes.fromNative(capture.stop_reason.toInt())
        into.inputOverruns = capture.input_overruns.toInt()
        into.backlogFrames = capture.backlog_frames.toInt()
    }

    override fun readPeaks(fromIndex: Long, into: PeakBuckets): Long {
        val wanted = minOf(into.capacity, PeakBuckets.DEFAULT_CAPACITY)
        val count = tembra_capture_read_peaks(fromIndex.toULong(), peakBuckets, wanted.toUInt(), peakNext.ptr).toInt()
        for (i in 0 until count) {
            val bucket = peakBuckets[i]
            into.min[i * 2] = bucket.min[0]
            into.min[i * 2 + 1] = bucket.min[1]
            into.max[i * 2] = bucket.max[0]
            into.max[i * 2 + 1] = bucket.max[1]
        }
        into.count = count
        into.nextIndex = peakNext.value.toLong()
        into.firstIndex = into.nextIndex - count
        return into.nextIndex
    }

    override fun resetClip() {
        tembra_capture_reset_clip()
    }

    override fun freeBytes(path: String): Long = tembra_storage_free_bytes(path)

    // --- The mixer (feature 012, contracts/engine-c-abi-v8.md "Kotlin seam") -----------------------------------------
    // Atomic stores and a seqlock copy on the engine: synchronous, no dispatcher hop, one struct allocated for the reads.

    override fun setPan(index: Int, pan: Float) {
        tembra_mixer_set_pan(index.toUInt(), pan)
    }

    override fun setMetering(enabled: Boolean) {
        tembra_mixer_set_metering(if (enabled) 1u else 0u)
    }

    override fun readMix(into: MixSnapshot) {
        tembra_mixer_read(mix.ptr)
        into.trackCount = mix.track_count.toInt()
        into.metering = mix.metering != 0u
        into.masterClipped = mix.master_clipped != 0u
        // `float peak[64][2]` is 128 contiguous floats in the snapshot's own order (track × 2 + side): read it flat,
        // the nested C array has no indexer through cinterop.
        val peaks = mix.peak.reinterpret<FloatVar>()
        val rms = mix.rms.reinterpret<FloatVar>()
        for (i in 0 until MixSnapshot.TRACKS * 2) {
            into.peak[i] = peaks[i]
            into.rms[i] = rms[i]
        }
        into.masterPeak[0] = mix.master_peak[0]
        into.masterPeak[1] = mix.master_peak[1]
        into.masterRms[0] = mix.master_rms[0]
        into.masterRms[1] = mix.master_rms[1]
        into.block = mix.block.toLong()
        into.clipMask = mix.clip_mask.toLong()
    }

    override fun resetMixClip(index: Int) {
        tembra_mixer_reset_clip(index.toUInt())
    }

    // --- Effects (feature 013, contracts/engine-c-abi-v9.md "Kotlin seam") -------------------------------------------
    // Synchronous, no dispatcher hop: create, destroy and rack take the engine's effects mutex for under a millisecond,
    // the switches and settings are atomic stores, the read is a seqlock copy into the one struct allocated for it. The
    // frame-rate calls (a setting, the read) allocate nothing; the calls that carry an array (a create, a rack, a
    // preset's block: a few per edit, from any thread) copy it into a scope of their own, so a count of 0 still hands
    // the engine a valid pointer and two threads never share a scratch.

    override fun createEffect(kind: Int, values: FloatArray, count: Int): Int {
        if (count !in 0..minOf(values.size, EffectsAudio.MAX_PARAMS)) return 0
        return memScoped {
            val settings = allocArray<FloatVar>(EffectsAudio.MAX_PARAMS)
            for (i in 0 until count) settings[i] = values[i]
            val created = alloc<UIntVar>()
            created.value = 0u
            if (tembra_effect_create(kind.toUInt(), settings, count.toUInt(), created.ptr) != 0) return@memScoped 0
            val handle = created.value
            // Handles are positive on the seam, as through JNI where they share the result with the error: one that
            // would not be is given back at once.
            if (handle > Int.MAX_VALUE.toUInt()) {
                tembra_effect_destroy(handle)
                0
            } else {
                handle.toInt()
            }
        }
    }

    override fun destroyEffect(handle: Int) {
        destroyEffectResult(handle)
    }

    /** The engine's own answer to a destroy (0, or a negative `tembra_error`); internal so simulator tests can see a refusal. */
    internal fun destroyEffectResult(handle: Int): Int = tembra_effect_destroy(handle.toUInt())

    override fun setRack(target: Int, handles: IntArray, count: Int) {
        if (count !in 0..minOf(handles.size, EffectsAudio.RACK_MAX_EFFECTS)) return
        memScoped {
            val ordered = allocArray<UIntVar>(EffectsAudio.RACK_MAX_EFFECTS)
            for (i in 0 until count) ordered[i] = handles[i].toUInt()
            tembra_rack_set(target.toUInt(), ordered, count.toUInt())
        }
    }

    override fun setRackOn(target: Int, on: Boolean) {
        tembra_rack_set_enabled(target.toUInt(), if (on) 1u else 0u)
    }

    override fun setEffectOn(handle: Int, on: Boolean) {
        tembra_effect_set_enabled(handle.toUInt(), if (on) 1u else 0u)
    }

    override fun setEffectParam(handle: Int, index: Int, value: Float) {
        tembra_effect_set_param(handle.toUInt(), index.toUInt(), value)
    }

    override fun setEffectParams(handle: Int, values: FloatArray, count: Int) {
        if (count !in 0..minOf(values.size, EffectsAudio.MAX_PARAMS)) return
        memScoped {
            val settings = allocArray<FloatVar>(EffectsAudio.MAX_PARAMS)
            for (i in 0 until count) settings[i] = values[i]
            tembra_effect_set_params(handle.toUInt(), settings, count.toUInt())
        }
    }

    override fun watchEffect(slot: Int, handle: Int) {
        tembra_effects_watch(slot.toUInt(), handle.toUInt())
    }

    override fun readEffects(into: EffectLevels) {
        tembra_effects_read(effectLevels.ptr)
        into.block = effectLevels.block.toLong()
        val reduction = effectLevels.reduction_db
        val input = effectLevels.input_db
        for (slot in 0 until EffectLevels.SLOTS) {
            into.reductionDb[slot] = reduction[slot]
            into.inputDb[slot] = input[slot]
        }
        into.activeMask = effectLevels.active_mask.toInt()
    }

    /**
     * ABI revision 10. The engine writes the levels straight into [into], pinned for the call; an empty array has no
     * element to pin, so the sizes the engine would refuse are refused here, and a refusal leaves the floor.
     */
    override fun readSpectrum(slot: Int, into: FloatArray): Boolean {
        val answered = slot >= 0 && into.size in 1..EffectsAudio.SPECTRUM_MAX_BANDS &&
            into.usePinned { tembra_effects_read_spectrum(slot.toUInt(), it.addressOf(0), into.size.toUInt()) } == 0
        if (!answered) into.fill(EffectsAudio.SPECTRUM_FLOOR_DB)
        return answered
    }

    // --- Drums (feature 014, contracts/engine-c-abi-v12.md "Kotlin seam") --------------------------------------------
    // The load decodes and resamples, so it runs on the blocking dispatcher; the other three return without suspending.

    /** The bytes are pinned for the call alone: the engine copies what it keeps. An empty array has no element to pin. */
    override suspend fun loadDrumSound(kit: DrumKit, sound: DrumSound, wav: ByteArray): Boolean =
        wav.isNotEmpty() && withContext(blocking) {
            wav.usePinned { pinned ->
                tembra_drum_sound_load(kit.ordinal.toUInt(), sound.ordinal.toUInt(), pinned.addressOf(0).reinterpret(), wav.size.toUInt())
            } == 0
        }

    /**
     * Every track entry is written, since a track that was a drum track in the last table may be none in this one; the
     * clip count bounds the clips the engine reads.
     */
    override fun setDrums(table: DrumTable?, withNextArrangement: Boolean) {
        val paired = if (withNextArrangement) 1u else 0u
        if (table == null) {
            tembra_transport_set_drums(null, paired)
            return
        }
        drumTable.version = table.version.toUInt()
        drumTable.clip_count = table.clips.size.toUInt()
        drumTable.steps_per_bar = table.stepsPerBar.toUInt()
        drumTable._reserved = 0u
        drumTable.beats_per_step = table.beatsPerStep
        for (index in 0 until DrumsAudio.MAX_TRACKS) drumTable.tracks[index].is_drum = 0u
        for (track in table.tracks) {
            val state = drumTable.tracks[track.index]
            state.is_drum = 1u
            state.token = track.token.toUInt()
            state.kit = track.kit.toUInt()
            state.swing = track.swing.toUInt()
            state.audible_mask = track.audibleMask.toUInt()
            val gains = state.gains
            for (sound in 0 until DrumsAudio.SOUNDS) gains[sound] = track.gains[sound]
        }
        table.clips.forEachIndexed { index, clip ->
            val state = drumTable.clips[index]
            state.start_beats = clip.startBeats
            state.length_beats = clip.lengthBeats
            state.offset_beats = clip.offsetBeats
            state.track = clip.track.toUInt()
            state.bars = clip.bars.toUInt()
            // `steps[4][20]` is one run of 80 words, bar after bar: the same order as the render's array.
            val words = state.steps.reinterpret<UShortVar>()
            for (word in 0 until DrumsAudio.STEP_WORDS) words[word] = clip.steps[word].toUShort()
        }
        tembra_transport_set_drums(drumTable.ptr, paired)
    }

    override fun triggerDrum(track: Int, sound: DrumSound, level: HitLevel) {
        if (track < 0) return
        tembra_drum_trigger(track.toUInt(), sound.ordinal.toUInt(), level.code.toUInt())
    }

    override fun readDrums(into: DrumsSnapshot) {
        tembra_drums_read(drumState.ptr)
        into.tableVersion = drumState.table_version.toInt()
        into.triggersServed = drumState.triggers_served.toInt()
        into.repeatArmed = drumState.repeat_armed != 0u
        into.passes = drumState.passes.toInt()
        into.spanStartBeats = drumState.span_start_beats
        into.spanEndBeats = drumState.span_end_beats
    }

    // --- Automation (feature 015, contracts/engine-c-abi-v13.md "Kotlin seam") ---------------------------------------
    // Nothing suspends: the engine copies what it is given under a mutex the callback never takes. One thread at a
    // time, as the arrangement: a call fills the structs this engine keeps.

    override fun setAutomation(curve: EngineCurve) {
        setAutomationResult(curve)
    }

    /** The engine's own answer to a curve (0, or a negative `tembra_error`); internal so simulator tests can see a refusal. */
    internal fun setAutomationResult(curve: EngineCurve): Int {
        reserveAutomation(1, curve.points.count)
        putCurve(0, curve)
        putPoints(0, curve.points)
        return tembra_automation_set(automationCurves, automationPoints)
    }

    override fun setAutomationTable(curves: List<EngineCurve>, withNextArrangement: Boolean) {
        setAutomationTableResult(curves, withNextArrangement)
    }

    /** The engine's own answer to a table; internal so simulator tests can see a refusal. */
    internal fun setAutomationTableResult(curves: List<EngineCurve>, withNextArrangement: Boolean): Int {
        var total = 0
        for (curve in curves) total += curve.points.count
        reserveAutomation(curves.size, total)
        var written = 0
        curves.forEachIndexed { index, curve ->
            putCurve(index, curve)
            putPoints(written, curve.points)
            written += curve.points.count
        }
        return tembra_automation_replace(automationCurves, curves.size.toUInt(), automationPoints, if (withNextArrangement) 1u else 0u)
    }

    override fun readAutomation(into: AutomationSnapshot) {
        tembra_automation_read(automationState.ptr)
        into.published = automationState.published.toInt()
        into.applied = automationState.applied.toInt()
        into.curves = automationState.curves.toInt()
    }

    private fun putCurve(index: Int, curve: EngineCurve) {
        val record = automationCurves[index]
        record.target = curve.target.toUInt()
        record.kind = curve.kind.ordinal.toUInt()
        record.effect = curve.effect.toUInt()
        record.param = curve.param.toUInt()
        record.law = curve.law.ordinal.toUInt()
        record.low = curve.low
        record.high = curve.high
        record.point_count = curve.points.count.toUInt()
    }

    /** The points of one curve from record [first] on: a table's follow one another in the order of its curves. */
    private fun putPoints(first: Int, from: EnginePoints) {
        for (index in 0 until from.count) {
            val record = automationPoints[first + index]
            record.beats = from.beats[index]
            record.value = from.values[index]
            record.travel = from.travels[index]
            record.bend_x = from.bendX[index]
            record.bend_y = from.bendY[index]
        }
    }

    /** Room for [curves] curves and [points] points: an array that is too small is replaced by one at least twice its size. */
    private fun reserveAutomation(curves: Int, points: Int) {
        if (curves > automationCurveRoom) {
            nativeHeap.free(automationCurves)
            automationCurveRoom = maxOf(curves, automationCurveRoom * 2)
            automationCurves = nativeHeap.allocArray(automationCurveRoom)
        }
        if (points > automationPointRoom) {
            nativeHeap.free(automationPoints)
            automationPointRoom = maxOf(points, automationPointRoom * 2)
            automationPoints = nativeHeap.allocArray(automationPointRoom)
        }
    }

    override suspend fun inspect(path: String): AudioInfo? = withContext(Dispatchers.IO) {
        memScoped {
            val info = alloc<tembra_audio_info>()
            if (tembra_audio_inspect(path, info.ptr) != 0) return@memScoped null
            val format = AudioFormat.fromNative(info.format.toInt()) ?: return@memScoped null
            AudioInfo(format, channels = info.channels.toInt(), sampleRate = info.sample_rate.toInt(), frames = info.frames)
        }
    }

    override suspend fun buildOverview(audioPath: String, overviewPath: String): Boolean = withContext(Dispatchers.IO) {
        tembra_audio_overview_build(audioPath, overviewPath) == 0
    }

    private fun beatUnitOf(unit: BeatUnit): UInt = when (unit) {
        BeatUnit.Quarter -> 4u
        BeatUnit.Eighth -> 8u
    }

    private companion object {
        /** `TEMBRA_ERR_STATE`: what the engine answers when it is not in a state that allows the call. */
        val STATE_REFUSED = AudioResult.Error(-1)

        /** `TEMBRA_ERR_IO`: the staging file could not be created. */
        const val IO_ERROR = -6
        const val PREVIEW_CHECK_INTERVAL_NANOS = 100_000_000L

        /** 3 s: a custom sound is kept up to 2 s (research R4), so a 1 s bound would leave its session active. */
        const val PREVIEW_CHECKS = 30

        /** Room for automation that a project with a few curves never outgrows; a larger one grows the arrays once. */
        const val AUTOMATION_CURVES = 64
        const val AUTOMATION_POINTS = 1024
    }
}

private const val GRID_LEVELS = 32

/** How long [NativeAudioEngine.arm] waits for the render callback to publish the armed snapshot before giving the input back. */
private const val ARM_SETTLE_MILLIS = 2_000
private const val ARM_POLL_MILLIS = 10
