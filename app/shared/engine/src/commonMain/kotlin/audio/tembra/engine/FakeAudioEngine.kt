package audio.tembra.engine

import audio.tembra.core.automation.TravelLaw
import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.version.SemanticVersion
import audio.tembra.engine.perf.AudioHealth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.math.round

/**
 * Test double for [AudioEngine]: never touches native code, records every call in order, follows the engine's state
 * rules and lets tests script the reading, the tick, a start failure, the custom-sound outcome, the watchdog and platform
 * events (contracts/tuner-audio-kotlin.md, contracts/metronome-audio-kotlin.md). The transport half
 * (contracts/timeline-audio-kotlin.md) records its calls too and scripts the inspector, clip-source refusals, a play
 * failure, the transport snapshot and the overview writer. The capture half (feature 010, contracts/engine-c-abi-v7.md
 * "Kotlin seam") scripts the arm result, the capture snapshot, the peak buckets, the take info and a take writer that
 * puts a tiny valid WAV where the engine would, so the adoption path is testable on the JVM. The effects half (feature
 * 013, contracts/engine-c-abi-v9.md "Kotlin seam") keeps the effects, racks, switches and watch slots the calls leave
 * behind, applies a call only when the engine's argument rules would accept it and scripts the readings and, since
 * ABI revision 10, the spectrum of a watched equaliser's input ([scriptedSpectrum]). The drums half (feature 014,
 * contracts/engine-c-abi-v12.md "Kotlin seam") records its calls, keeps the last table and the sounds loaded, and
 * scripts the loads' answers and the drums' snapshot. The automation half (feature 015,
 * contracts/engine-c-abi-v13.md "Kotlin seam") records its calls, keeps the table those calls leave behind, applying
 * a call only when the engine would accept it, and scripts the table's snapshot.
 */
class FakeAudioEngine(
    private val descriptor: EngineDescriptor = EngineDescriptor(
        name = "Tembra Engine",
        version = SemanticVersion(0, 0, 0),
        compiledLibraries = emptyList(),
        rawDescription = "Tembra Engine 0.0.0 ()",
    ),
) : AudioEngine {
    var describeCalls: Int = 0
        private set

    private val _calls = mutableListOf<String>()

    /**
     * Every command in order, e.g. `startListening`, `startTone(82.41, 0)`, `playSample(1, true)`,
     * `setGrid(bpm=120, ticks=4, levels=ACCC)`, `selectSound(Rim808)`, `loadCustomSound(/x.wav)`, `startMetronome`,
     * `previewClick(Click)`, `reportOutputLatencyNanos(5000000)`, `setNoiseGate(-50.0)`, `setNoiseGate(off)`; the
     * effects' as `createEffect(3)=1`, `destroyEffect(1)`, `setRack(0,[1,2])`, `setRackOn(64,false)`,
     * `setEffectOn(1,false)`, `setEffectParam(1,0,-18.0)`, `setEffectParams(1,n=24)`, `watchEffect(0,1)`. The per-frame
     * reads are counted instead ([readEffectsCount] and its siblings), and so are the spectrum's ([readSpectrumCount]).
     */
    val calls: List<String> get() = _calls

    override var audioState: AudioState = AudioState.Idle

    /** What [readPitch] copies; tests script it. */
    var nextSnapshot: PitchSnapshot = PitchSnapshot()

    /** Heartbeats: how many times [readPitch] was called. */
    var readCount: Int = 0
        private set

    /** What [readTick] copies; tests script it. */
    var nextTick: TickSnapshot = TickSnapshot()

    /** What [loadCustomSound] returns for a path not in [customSoundResults]. */
    var customSoundResult: CustomSoundResult = CustomSoundResult.Loaded(
        CustomSoundInfo(sourceRate = 48000, sourceChannels = 1, sourceBits = 16, keptFrames = 4800, trimmedMs = 0f, keptMs = 100f),
    )

    /** Per-path answers of [loadCustomSound], so a test can refuse a staged file yet reload the previous copy. */
    val customSoundResults: MutableMap<String, CustomSoundResult> = mutableMapOf()

    /**
     * When set, the next start command (listening, test signal, tone, sample, metronome, preview) returns it, leaves
     * the state unchanged and clears itself.
     */
    var failNextStart: AudioResult.Error? = null

    var lastTestSignal: TestSignal? = null
        private set

    /** The last value given to [setNoiseGate]; null is no gate, which is also where the engine starts. */
    var noiseGateDb: Float? = null
        private set

    private var nextHandle = 1

    /** True from a successful [previewClick] until the preview ends ([endPreview], [stopMetronome], [stopTone]). */
    private var previewing = false

    private val _events = MutableSharedFlow<AudioEvent>(extraBufferCapacity = 16)
    override val events: Flow<AudioEvent> = _events

    override fun describe(): EngineDescriptor {
        describeCalls++
        return descriptor
    }

    private fun startOrFail(call: String, nextState: AudioState): AudioResult {
        _calls += call
        val failure = failNextStart
        if (failure != null) {
            failNextStart = null
            return failure
        }
        audioState = nextState
        return AudioResult.Ok
    }

    override fun startListening(config: TunerAnalysisConfig): AudioResult = startOrFail("startListening", AudioState.Listening)

    override fun startTestSignal(signal: TestSignal, config: TunerAnalysisConfig): AudioResult {
        lastTestSignal = signal
        val result = startOrFail("startTestSignal", AudioState.Listening)
        if (result == AudioResult.Ok) nextSnapshot.synthetic = true
        return result
    }

    override fun stopListening() {
        _calls += "stopListening"
        if (audioState == AudioState.Listening) audioState = AudioState.Idle
    }

    override fun setNoiseGate(openDb: Float?): AudioResult {
        _calls += if (openDb == null) "setNoiseGate(off)" else "setNoiseGate($openDb)"
        noiseGateDb = openDb
        return AudioResult.Ok
    }

    override fun readPitch(into: PitchSnapshot) {
        readCount++
        into.copyFrom(nextSnapshot)
    }

    override fun startTone(frequencyHz: Double, durationMs: Int): AudioResult =
        startOrFail("startTone(${round(frequencyHz * 100) / 100}, $durationMs)", AudioState.Tone)

    override fun loadSample(wavBytes: ByteArray): SampleHandle? {
        _calls += "loadSample"
        if (wavBytes.isEmpty()) return null
        return SampleHandle(nextHandle++)
    }

    override fun playSample(handle: SampleHandle, loop: Boolean): AudioResult = startOrFail("playSample(${handle.id}, $loop)", AudioState.Tone)

    override fun unloadSample(handle: SampleHandle) {
        _calls += "unloadSample"
    }

    override fun stopTone() {
        _calls += "stopTone"
        if (audioState == AudioState.Tone) audioState = AudioState.Idle
        previewing = false
    }

    override fun setGrid(grid: MetronomeGrid): AudioResult {
        val levels = grid.levels.joinToString(separator = "") { level ->
            when (level) {
                ClickLevel.Accent -> "A"
                ClickLevel.Click -> "C"
                ClickLevel.Sub -> "S"
            }
        }
        _calls += "setGrid(bpm=${grid.tempo.bpm}, ticks=${grid.ticksPerBeat}, levels=$levels)"
        return AudioResult.Ok
    }

    override fun selectSound(sound: ClickSoundId): AudioResult {
        _calls += "selectSound(${sound.name})"
        return AudioResult.Ok
    }

    override fun loadCustomSound(path: String): CustomSoundResult {
        _calls += "loadCustomSound($path)"
        return customSoundResults[path] ?: customSoundResult
    }

    override fun unloadCustomSound() {
        _calls += "unloadCustomSound"
    }

    override fun startMetronome(): AudioResult = startOrFail("startMetronome", AudioState.Metronome)

    /** Also clears the Tone a preview left, so a test need not script the click's end before stopping. */
    override fun stopMetronome() {
        _calls += "stopMetronome"
        if (audioState == AudioState.Metronome || (audioState == AudioState.Tone && previewing)) audioState = AudioState.Idle
        previewing = false
    }

    override fun previewClick(level: ClickLevel): AudioResult {
        val result = startOrFail("previewClick(${level.name})", AudioState.Tone)
        if (result == AudioResult.Ok) previewing = true
        return result
    }

    /** The preview click ended on its own: the engine returns to Idle (not recorded as a call). */
    fun endPreview() {
        if (previewing && audioState == AudioState.Tone) audioState = AudioState.Idle
        previewing = false
    }

    override fun reportOutputLatencyNanos(nanos: Long) {
        _calls += "reportOutputLatencyNanos($nanos)"
    }

    private var scriptedHealth: AudioHealth? = null

    /** Scripts what [audioHealth] returns (SC-010: the plumbing is proven without the real engine). */
    fun scriptAudioHealth(health: AudioHealth?) {
        scriptedHealth = health
    }

    override fun audioHealth(): AudioHealth? = scriptedHealth

    override fun readTick(into: TickSnapshot) {
        into.copyFrom(nextTick)
    }

    /** Pushes a platform event into [events]. */
    fun emit(event: AudioEvent) {
        _events.tryEmit(event)
    }

    /** The engine's privacy watchdog stopped capture by itself (research R7). */
    fun simulateWatchdog() {
        audioState = AudioState.Idle
    }

    // --- Transport (feature 009, contracts/timeline-audio-kotlin.md) -------------------------------------------------

    /** What [inspect] answers per path; a path not listed answers [defaultInspectResult]. */
    val inspectResults: MutableMap<String, AudioInfo?> = mutableMapOf()

    /** The answer for a path [inspectResults] does not name: a 48 kHz stereo WAV of one second by default. */
    var defaultInspectResult: AudioInfo? = AudioInfo(format = audio.tembra.core.project.AudioFormat.Wav, channels = 2, sampleRate = 48000, frames = 48000)

    /** Paths whose [openClipSource] answers [ClipSourceResult.Undecodable]. */
    val clipSourceFailures: MutableSet<String> = mutableSetOf()

    /** When set, the next [play] returns it, leaves the transport stopped and clears itself. */
    var failNextPlay: PlayResult.Failed? = null

    /** What [readTransport] copies; tests script it. */
    var nextTransport: TransportSnapshot = TransportSnapshot()

    /** How many times [readTransport] was called. */
    var readTransportCount: Int = 0
        private set

    /** Called by [buildOverview] with the overview path so a test can write a tiny valid `.peaks`; null writes nothing and succeeds. */
    var overviewWriter: ((overviewPath: String) -> Boolean)? = null

    /** The open clip sources by handle id: path and the info they were opened with. */
    val openClipSources: MutableMap<Int, Pair<String, AudioInfo>> = mutableMapOf()

    /** The last arrangement [setArrangement] received. */
    var lastArrangement: ArrangementSnapshot? = null
        private set

    /** True between [play] and [pause]; [nextTransport] is what the readers see. */
    var transportPlaying: Boolean = false
        private set

    private var nextClipHandle = 1

    /** When set, [openTransport] suspends on it before changing state: a test can leave while the device opens. */
    var openTransportGate: CompletableDeferred<Unit>? = null

    /** How many of the next [openTransport] calls answer `Busy(Listening)`, as a tuner still letting go of the device would. */
    var transportBusyFor: Int = 0

    override suspend fun openTransport(): TransportOpenResult {
        _calls += "openTransport"
        openTransportGate?.await()
        val failure = failNextStart
        if (failure != null) {
            failNextStart = null
            return TransportOpenResult.DeviceFailed
        }
        if (transportBusyFor > 0) {
            transportBusyFor--
            return TransportOpenResult.Busy(AudioState.Listening)
        }
        return when (audioState) {
            AudioState.Idle -> {
                audioState = AudioState.Transport
                TransportOpenResult.Opened
            }
            // Like the engine: a transport that is already open refuses a second open.
            AudioState.Transport, AudioState.Listening, AudioState.Tone, AudioState.Metronome -> TransportOpenResult.Busy(audioState)
        }
    }

    override suspend fun closeTransport() {
        _calls += "closeTransport"
        if (audioState == AudioState.Transport) audioState = AudioState.Idle
        transportPlaying = false
        armed = false
        takeRunning = false
        nextCapture.armed = false
        nextCapture.recording = false
        nextCapture.preRoll = false
        nextCapture.monitoring = false
        clearEffects()
        lastDrums = null
        lastRepeat = null
        playing.clear()
    }

    override suspend fun openClipSource(path: String): ClipSourceResult {
        _calls += "openClipSource($path)"
        if (path in clipSourceFailures) return ClipSourceResult.Undecodable
        val info = scriptedInfo(path) ?: return ClipSourceResult.Undecodable
        val handle = ClipSourceHandle(nextClipHandle++)
        openClipSources[handle.id] = path to info
        return ClipSourceResult.Opened(handle, info)
    }

    override fun closeClipSource(handle: ClipSourceHandle) {
        _calls += "closeClipSource(${handle.id})"
        openClipSources.remove(handle.id)
    }

    override fun setTempo(tempo: Tempo, signature: TimeSignature) {
        _calls += "setTempo(${tempo.bpm}, ${signature.label})"
    }

    override fun setArrangement(snapshot: ArrangementSnapshot) {
        _calls += "setArrangement(tracks=${snapshot.tracks.size},clips=${snapshot.clips.size})"
        lastArrangement = snapshot
    }

    override fun setTrack(index: Int, gainLinear: Float, audible: Boolean) {
        _calls += "setTrack($index,${round(gainLinear * 1000) / 1000},$audible)"
    }

    override fun setMaster(gainLinear: Float) {
        _calls += "setMaster(${round(gainLinear * 1000) / 1000})"
    }

    override fun setMetronome(enabled: Boolean) {
        _calls += "setMetronome($enabled)"
    }

    override suspend fun play(): PlayResult {
        _calls += "play"
        val failure = failNextPlay
        if (failure != null) {
            failNextPlay = null
            return failure
        }
        if (audioState != AudioState.Transport) return PlayResult.Failed(STATE_ERROR)
        transportPlaying = true
        nextTransport.playing = true
        return PlayResult.Started
    }

    override fun pause() {
        _calls += "pause"
        transportPlaying = false
        nextTransport.playing = false
    }

    override suspend fun seek(beats: Beats) {
        _calls += "seek(${beats.value})"
        nextTransport.positionBeats = beats.value
    }

    /** The rule of the last [setRepeat]: null after a clear, and once the transport closed. */
    var lastRepeat: RepeatRule? = null
        private set

    override fun setRepeat(rule: RepeatRule?, atSpanEnd: Boolean) {
        _calls += if (rule == null) {
            "setRepeat(null)"
        } else {
            "setRepeat(${rule.clipStartBeats}..${rule.clipEndBeats} period ${rule.periodBeats} offset ${rule.offsetBeats}${if (atSpanEnd) ", atSpanEnd" else ""})"
        }
        lastRepeat = rule
    }

    override fun readTransport(into: TransportSnapshot) {
        readTransportCount++
        into.copyFrom(nextTransport)
    }

    override suspend fun inspect(path: String): AudioInfo? {
        _calls += "inspect($path)"
        return scriptedInfo(path)
    }

    /** A listed path answers its entry, null included; an unlisted one the default. */
    private fun scriptedInfo(path: String): AudioInfo? = if (path in inspectResults) inspectResults[path] else defaultInspectResult

    override suspend fun buildOverview(audioPath: String, overviewPath: String): Boolean {
        _calls += "buildOverview($audioPath)"
        return overviewWriter?.invoke(overviewPath) ?: true
    }

    // --- Capture, takes and monitoring (feature 010, contracts/engine-c-abi-v7.md "Kotlin seam") ---------------------

    /** What [arm] answers while the transport is open. */
    var armResult: ArmResult = ArmResult.Armed(channels = 1, sampleRate = 48000)

    /** True between a successful [arm] and [disarm] (or the transport closing). */
    var armed: Boolean = false
        private set

    /** What [readCapture] copies; tests script it. [arm] sets its armed, channels and rate; [recordStart] its phase. */
    var nextCapture: CaptureSnapshot = CaptureSnapshot()

    /** How many times [readCapture] was called. */
    var readCaptureCount: Int = 0
        private set

    /** Serves [readPeaks]: fills the buffer from the index and returns the next; null serves nothing. */
    var scriptedPeaks: ((fromIndex: Long, into: PeakBuckets) -> Long)? = null

    /** What [recordStop] returns; null builds a 2 s take at the transport's position with [nextCapture]'s format. */
    var recordStopResult: TakeInfo? = null

    /** Called by [recordStart] with the staging path so a test can write a tiny valid WAV there; null writes nothing. */
    var takeWriter: ((path: String) -> Unit)? = null

    /** True between [recordStart] and [recordStop] / [recordCancel]. */
    var takeRunning: Boolean = false
        private set

    /** The last [recordStart] configuration. */
    var lastRecordConfig: RecordConfig? = null
        private set

    /** What [freeBytes] answers. */
    var freeBytesResult: Long = 1024L * 1024 * 1024

    override suspend fun arm(maxChannels: Int): ArmResult {
        _calls += "arm($maxChannels)"
        if (audioState != AudioState.Transport) return ArmResult.NotTransport
        val result = armResult
        if (result is ArmResult.Armed) {
            armed = true
            nextCapture.armed = true
            nextCapture.inputChannels = result.channels
            nextCapture.sampleRate = result.sampleRate
        }
        return result
    }

    override suspend fun disarm() {
        _calls += "disarm"
        armed = false
        takeRunning = false
        nextCapture.armed = false
        nextCapture.recording = false
        nextCapture.preRoll = false
        nextCapture.monitoring = false
        nextTransport.recording = false
        nextTransport.countInBeatsLeft = -1
    }

    override fun setMonitor(enabled: Boolean, trackIndex: Int) {
        _calls += "setMonitor($enabled,$trackIndex)"
        nextCapture.monitoring = enabled && armed
    }

    override suspend fun recordStart(config: RecordConfig): RecordStartResult {
        _calls += "recordStart(${config.wavPath},${config.trackIndex},${config.countInBeats})"
        if (!armed) return RecordStartResult.NotArmed
        if (takeRunning) return RecordStartResult.TakeRunning
        takeWriter?.invoke(config.wavPath)
        lastRecordConfig = config
        takeRunning = true
        transportPlaying = true
        nextTransport.playing = true
        nextCapture.preRoll = config.countInBeats > 0
        nextCapture.recording = config.countInBeats == 0
        nextCapture.takeStartFrames = nextTransport.positionFrames
        nextTransport.recording = nextCapture.recording
        nextTransport.countInBeatsLeft = if (config.countInBeats > 0) config.countInBeats else -1
        return RecordStartResult.Started
    }

    /** The pre-roll ended on its own: the take captures from the transport's position (not recorded as a call). */
    fun endPreRoll() {
        if (!takeRunning) return
        nextCapture.preRoll = false
        nextCapture.recording = true
        nextTransport.recording = true
        nextTransport.countInBeatsLeft = -1
    }

    /** The engine ended the take itself with [reason] (the cap, the disk, a lost input); the host collects it with [recordStop]. */
    fun endTake(reason: audio.tembra.core.recording.TakeStopReason) {
        if (!takeRunning) return
        nextCapture.recording = false
        nextCapture.preRoll = false
        nextCapture.stopReason = reason
        nextTransport.recording = false
        nextTransport.countInBeatsLeft = -1
    }

    override fun recordCancel() {
        _calls += "recordCancel"
        takeRunning = false
        transportPlaying = false
        nextTransport.playing = false
        nextTransport.recording = false
        nextTransport.countInBeatsLeft = -1
        nextCapture.recording = false
        nextCapture.preRoll = false
    }

    override suspend fun recordStop(): TakeInfo {
        _calls += "recordStop"
        takeRunning = false
        nextCapture.recording = false
        nextCapture.preRoll = false
        nextTransport.recording = false
        nextTransport.countInBeatsLeft = -1
        val reason = nextCapture.stopReason
        nextCapture.stopReason = audio.tembra.core.recording.TakeStopReason.User
        return recordStopResult ?: TakeInfo(
            startFrames = nextCapture.takeStartFrames,
            startBeats = nextTransport.positionBeats,
            frames = 2L * nextCapture.sampleRate,
            channels = nextCapture.inputChannels,
            sampleRate = nextCapture.sampleRate,
            alignmentFrames = nextCapture.alignmentFrames,
            stopReason = reason,
        )
    }

    override fun readCapture(into: CaptureSnapshot) {
        readCaptureCount++
        into.copyFrom(nextCapture)
    }

    override fun readPeaks(fromIndex: Long, into: PeakBuckets): Long {
        val script = scriptedPeaks
        if (script == null) {
            into.count = 0
            into.firstIndex = fromIndex
            into.nextIndex = fromIndex
            return fromIndex
        }
        return script(fromIndex, into)
    }

    override fun resetClip() {
        _calls += "resetClip"
        nextCapture.clipped = false
    }

    override fun freeBytes(path: String): Long = freeBytesResult

    // --- The mixer (feature 012, contracts/engine-c-abi-v8.md "Kotlin seam") -----------------------------------------

    /** The last pan given to [setPan] per track index, −1..1; 0 (the centre) until set. */
    val pans: FloatArray = FloatArray(MixSnapshot.TRACKS)

    /** The last [setMetering] value. */
    var metering: Boolean = false
        private set

    /**
     * Scripts what [readMix] fills, called with the block counter it advances per read; null leaves the snapshot cleared.
     * While [metering] is off the snapshot is cleared whatever the script says, as the engine publishes zeros.
     */
    var scriptedMix: ((block: Long, into: MixSnapshot) -> Unit)? = null

    /** How many times [readMix] was called. */
    var readMixCount: Int = 0
        private set

    private var mixBlock: Long = 0L

    override fun setPan(index: Int, pan: Float) {
        _calls += "setPan($index,${round(pan * 1000) / 1000})"
        if (index in pans.indices) pans[index] = pan
    }

    override fun setMetering(enabled: Boolean) {
        _calls += "setMetering($enabled)"
        metering = enabled
    }

    override fun readMix(into: MixSnapshot) {
        readMixCount++
        into.clear()
        val script = scriptedMix
        if (!metering || script == null) return
        script(++mixBlock, into)
        into.metering = true
        into.block = mixBlock
    }

    override fun resetMixClip(index: Int) {
        _calls += "resetMixClip($index)"
    }

    // --- Effects (feature 013, contracts/engine-c-abi-v9.md "Kotlin seam") -------------------------------------------
    // Every call is recorded. It changes what the fake holds only when the engine's argument rules would accept it; one
    // it would refuse is listed in [refusedEffectCalls] as well and changes nothing. The transport's state is not asked,
    // as for the mixer's setters, except that closing it destroys every effect, as the engine does.

    private val _effects = mutableMapOf<Int, FakeEffect>()

    /** The live effects by handle, in the order they were created. */
    val effects: Map<Int, FakeEffect> get() = _effects

    /** Each target's rack as its handles in order: 0…63 the tracks, [EffectsAudio.MASTER_TARGET] the master; empty until [setRack]. */
    val racks: Array<IntArray> = Array(RACK_TARGETS) { IntArray(0) }

    /** Each target's rack switch; on until [setRackOn] says otherwise. */
    val rackOn: BooleanArray = BooleanArray(RACK_TARGETS) { true }

    /** The handle watched in each slot; 0 for an empty one. */
    val watched: IntArray = IntArray(EffectLevels.SLOTS)

    /**
     * Scripts what [readEffects] fills, called with the block counter it advances per read; null leaves the levels
     * cleared, as the engine reads while nothing is watched.
     */
    var scriptedEffects: ((block: Long, into: EffectLevels) -> Unit)? = null

    /** How many times [readEffects] was called. */
    var readEffectsCount: Int = 0
        private set

    /**
     * Scripts what [readSpectrum] fills for a slot (ABI revision 10): called with the bands already at the floor;
     * null leaves them there, as the engine reads while nothing sounds. The fake does not ask what the slot watches:
     * the script is the engine's whole answer.
     */
    var scriptedSpectrum: ((slot: Int, into: FloatArray) -> Unit)? = null

    /** How many times [readSpectrum] was called, the refused calls included. */
    var readSpectrumCount: Int = 0
        private set

    /** When set, the next [createEffect] is refused (0), creates nothing and clears the flag. */
    var failNextEffectCreate: Boolean = false

    private val _refusedEffectCalls = mutableListOf<String>()

    /** The [calls] entries of the effect calls the engine would have refused; a session in step with the engine leaves it empty. */
    val refusedEffectCalls: List<String> get() = _refusedEffectCalls

    /** Handles are handed out 1, 2, 3 … and never twice, so a handle of a closed transport stays unknown. */
    private var nextEffectHandle = 1
    private var effectsBlock: Long = 0L

    /** Records an effect call and, when the engine would refuse it, lists it; returns whether it is accepted. */
    private fun effectCall(call: String, accepted: Boolean): Boolean {
        _calls += call
        if (!accepted) _refusedEffectCalls += call
        return accepted
    }

    private fun holdsNumbers(values: FloatArray, count: Int, limit: Int): Boolean =
        count in 0..minOf(values.size, limit) && (0 until count).none { values[it].isNaN() }

    override fun createEffect(kind: Int, values: FloatArray, count: Int): Int {
        val scriptedRefusal = failNextEffectCreate
        failNextEffectCreate = false
        val accepted = !scriptedRefusal && kind in EFFECT_KINDS && holdsNumbers(values, count, EffectsAudio.MAX_PARAMS) &&
            _effects.size < EffectsAudio.MAX_HANDLES
        val handle = if (accepted) nextEffectHandle++ else 0
        if (effectCall("createEffect($kind)=$handle", accepted)) {
            _effects[handle] = FakeEffect(kind, FloatArray(EffectsAudio.MAX_PARAMS).also { values.copyInto(it, endIndex = count) })
        }
        return handle
    }

    override fun destroyEffect(handle: Int) {
        if (effectCall("destroyEffect($handle)", handle in _effects && racks.none { handle in it })) _effects.remove(handle)
    }

    override fun setRack(target: Int, handles: IntArray, count: Int) {
        val ordered = handles.copyOf(count.coerceIn(0, handles.size))
        val accepted = target in racks.indices && count in 0..minOf(handles.size, EffectsAudio.RACK_MAX_EFFECTS) &&
            ordered.all { it in _effects } && ordered.distinct().size == ordered.size &&
            racks.withIndex().none { (other, rack) -> other != target && ordered.any { it in rack } }
        if (effectCall("setRack($target,[${ordered.joinToString(",")}])", accepted)) racks[target] = ordered
    }

    override fun setRackOn(target: Int, on: Boolean) {
        if (effectCall("setRackOn($target,$on)", target in rackOn.indices)) rackOn[target] = on
    }

    override fun setEffectOn(handle: Int, on: Boolean) {
        val effect = _effects[handle]
        if (effectCall("setEffectOn($handle,$on)", effect != null)) effect?.on = on
    }

    override fun setEffectParam(handle: Int, index: Int, value: Float) {
        val effect = _effects[handle]
        val accepted = effect != null && index in 0 until EffectsAudio.MAX_PARAMS && !value.isNaN()
        if (effectCall("setEffectParam($handle,$index,$value)", accepted)) effect?.values?.set(index, value)
    }

    override fun setEffectParams(handle: Int, values: FloatArray, count: Int) {
        val effect = _effects[handle]
        val accepted = effect != null && holdsNumbers(values, count, EffectsAudio.MAX_PARAMS)
        if (effectCall("setEffectParams($handle,n=$count)", accepted)) effect?.values?.let { values.copyInto(it, endIndex = count) }
    }

    override fun watchEffect(slot: Int, handle: Int) {
        if (effectCall("watchEffect($slot,$handle)", slot in watched.indices && (handle == 0 || handle in _effects))) watched[slot] = handle
    }

    override fun readEffects(into: EffectLevels) {
        readEffectsCount++
        into.clear()
        val script = scriptedEffects ?: return
        script(++effectsBlock, into)
        into.block = effectsBlock
    }

    override fun readSpectrum(slot: Int, into: FloatArray): Boolean {
        readSpectrumCount++
        into.fill(EffectsAudio.SPECTRUM_FLOOR_DB)
        if (slot !in watched.indices || into.size !in 1..EffectsAudio.SPECTRUM_MAX_BANDS) return false
        scriptedSpectrum?.invoke(slot, into)
        return true
    }

    // --- Drums (feature 014, contracts/engine-c-abi-v12.md "Kotlin seam") --------------------------------------------
    // Every call but the per-frame read is recorded: `loadDrumSound(studio,kick)`, `setDrums(tracks=1,clips=2,v=7)`,
    // `setDrums(tracks=1,clips=2,v=8,paired)`, `setDrums(null)`, `triggerDrum(0,kick,normal)`. The kits are the
    // engine's and outlive a transport; the table is the transport's and goes with it.

    /** The last table [setDrums] received; null before any, after a removal and once the transport is closed. */
    var lastDrums: DrumTable? = null
        private set

    /** What [readDrums] copies; tests script its fields. */
    val drumsSnapshot: DrumsSnapshot = DrumsSnapshot()

    /** How many times [readDrums] was called. */
    var readDrumsCount: Int = 0
        private set

    /** What [loadDrumSound] answers for a sound; false is the engine refusing the file. */
    var drumSoundLoads: (kit: DrumKit, sound: DrumSound) -> Boolean = { _, _ -> true }

    /** When set, every [loadDrumSound] suspends on it before it answers: a test can act while the kits still load. */
    var drumSoundGate: CompletableDeferred<Unit>? = null

    private val _loadedDrumSounds = mutableListOf<Pair<DrumKit, DrumSound>>()

    /** The sounds the engine holds, in the order they were loaded; kept when the transport closes. */
    val loadedDrumSounds: List<Pair<DrumKit, DrumSound>> get() = _loadedDrumSounds

    override suspend fun loadDrumSound(kit: DrumKit, sound: DrumSound, wav: ByteArray): Boolean {
        _calls += "loadDrumSound(${kit.wireName},${sound.wireName})"
        drumSoundGate?.await()
        val loaded = wav.isNotEmpty() && drumSoundLoads(kit, sound)
        if (loaded && (kit to sound) !in _loadedDrumSounds) _loadedDrumSounds += kit to sound
        return loaded
    }

    override fun setDrums(table: DrumTable?, withNextArrangement: Boolean) {
        val paired = if (withNextArrangement) ",paired" else ""
        _calls += if (table == null) "setDrums(null$paired)" else "setDrums(tracks=${table.tracks.size},clips=${table.clips.size},v=${table.version}$paired)"
        lastDrums = table
    }

    override fun triggerDrum(track: Int, sound: DrumSound, level: HitLevel) {
        _calls += "triggerDrum($track,${sound.wireName},${level.name.lowercase()})"
    }

    override fun readDrums(into: DrumsSnapshot) {
        readDrumsCount++
        into.copyFrom(drumsSnapshot)
    }

    // --- Automation (feature 015, contracts/engine-c-abi-v13.md "Kotlin seam") ---------------------------------------
    // Every call but the per-frame read is recorded: `setAutomation(0,volume,0,0,n=3)` (target, kind, effect, parameter
    // and the count of points; `n=0` removes), `setAutomationTable(n=2)`, `setAutomationTable(n=2,paired)`. The table is
    // the transport's and goes with it.

    /** One setting of the table: a volume's and a pan's effect and parameter are not read, as in the engine. */
    private data class Setting(val target: Int, val kind: EngineCurveKind, val effect: Int, val param: Int)

    private val playing = LinkedHashMap<Setting, EngineCurve>()

    /** The curves the engine plays, in the order their settings first came: what the accepted calls left standing. */
    val automation: List<EngineCurve> get() = playing.values.toList()

    /** The curve the engine plays for one setting, or null when it follows none. */
    fun automationOf(target: Int, kind: EngineCurveKind, effect: Int = 0, param: Int = 0): EngineCurve? = playing[settingOf(target, kind, effect, param)]

    private val _refusedAutomationCalls = mutableListOf<String>()

    /** The automation calls the engine would refuse, as recorded in [calls]: by state while no transport is open, or by a value outside its bounds. */
    val refusedAutomationCalls: List<String> get() = _refusedAutomationCalls

    /** What [readAutomation] copies; tests script its fields. */
    val automationSnapshot: AutomationSnapshot = AutomationSnapshot()

    /** How many times [readAutomation] was called. */
    var readAutomationCount: Int = 0
        private set

    override fun setAutomation(curve: EngineCurve) {
        val call = "setAutomation(${curve.target},${curve.kind.name.lowercase()},${curve.effect},${curve.param},n=${curve.points.count})"
        val setting = settingOf(curve)
        val accepted = audioState == AudioState.Transport && holds(curve) && (setting in playing || curve.points.count == 0 || playing.size < AutomationAudio.MAX_CURVES)
        if (!automationCall(call, accepted)) return
        if (curve.points.count == 0) playing.remove(setting) else playing[setting] = curve
    }

    override fun setAutomationTable(curves: List<EngineCurve>, withNextArrangement: Boolean) {
        val call = "setAutomationTable(n=${curves.size}${if (withNextArrangement) ",paired" else ""})"
        val accepted = audioState == AudioState.Transport && curves.size <= AutomationAudio.MAX_CURVES && curves.all(::holds)
        if (!automationCall(call, accepted)) return
        playing.clear()
        for (curve in curves) {
            // Of two curves for one setting the later stands, in the later one's place.
            playing.remove(settingOf(curve))
            if (curve.points.count > 0) playing[settingOf(curve)] = curve
        }
    }

    override fun readAutomation(into: AutomationSnapshot) {
        readAutomationCount++
        into.copyFrom(automationSnapshot)
    }

    private fun automationCall(call: String, accepted: Boolean): Boolean {
        _calls += call
        if (!accepted) _refusedAutomationCalls += call
        return accepted
    }

    private fun settingOf(curve: EngineCurve): Setting = settingOf(curve.target, curve.kind, curve.effect, curve.param)

    private fun settingOf(target: Int, kind: EngineCurveKind, effect: Int, param: Int): Setting =
        if (kind == EngineCurveKind.Effect) Setting(target, kind, effect, param) else Setting(target, kind, 0, 0)

    /** The engine's argument rules for one curve (`tembra_automation_set`). */
    private fun holds(curve: EngineCurve): Boolean {
        val points = curve.points
        if (curve.target !in 0..AutomationAudio.MASTER_TARGET) return false
        if (curve.kind == EngineCurveKind.Pan && curve.target == AutomationAudio.MASTER_TARGET) return false
        if (curve.kind == EngineCurveKind.Effect && curve.param !in 0 until EffectsAudio.MAX_PARAMS) return false
        if (points.count > AutomationAudio.MAX_POINTS) return false
        if (!curve.low.isFinite() || !curve.high.isFinite()) return false
        if (curve.law == TravelLaw.Logarithmic && (curve.low <= 0f || curve.high <= 0f)) return false
        for (index in 0 until points.count) {
            val place = points.beats[index]
            if (!place.isFinite() || (index > 0 && place < points.beats[index - 1])) return false
            if (index > 1 && place == points.beats[index - 2]) return false
            if (!points.values[index].isFinite() || points.travels[index] !in 0f..1f) return false
            if (points.bendX[index] !in 0f..1f || points.bendY[index] !in 0f..1f) return false
        }
        return true
    }

    /** What closing the transport does to the engine's effects: all destroyed, every rack empty and on, every slot empty. */
    private fun clearEffects() {
        _effects.clear()
        racks.fill(IntArray(0))
        rackOn.fill(true)
        watched.fill(0)
    }

    private companion object {
        /** `TEMBRA_ERR_STATE`. */
        const val STATE_ERROR = -1

        /** The tracks' racks and the master's. */
        const val RACK_TARGETS = EffectsAudio.MASTER_TARGET + 1

        /** `TEMBRA_EFFECT_DISTORTION` … `TEMBRA_EFFECT_DELAY`. */
        val EFFECT_KINDS = 1..5
    }
}
