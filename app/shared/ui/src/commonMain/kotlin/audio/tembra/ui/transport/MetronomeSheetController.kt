package audio.tembra.ui.transport

import audio.tembra.core.metronome.ClickSound
import audio.tembra.core.metronome.MetronomeSettings
import audio.tembra.core.metronome.MetronomeStyle
import audio.tembra.core.metronome.Subdivision
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.CountIn
import audio.tembra.core.project.EditRejection
import audio.tembra.core.project.SetTimeSignature
import audio.tembra.data.metronome.MetronomePreferences
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionState
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * What the metronome settings sheet shows (spec FR-037, FR-038, FR-039): the click's state, the global metronome's
 * [settings], the project's tempo, signature and count-in, and whether the count-in may change ([canEditCountIn]:
 * read-only during a take, spec FR-018).
 */
data class MetronomeSheetUi(
    val on: Boolean,
    val settings: MetronomeSettings,
    val tempo: Tempo,
    val signature: TimeSignature,
    val countIn: CountIn,
    val canEditCountIn: Boolean,
)

/**
 * The metronome settings sheet's state and intents, shared by every screen whose transport bar opens it (the Timeline,
 * the track settings screen, the master effects screen): the click toggle, the project's signature and count-in (edits
 * through the [session]; refused while a take runs) and the global metronome's sound, subdivision, accents and style
 * (the [preferences]). A plain class built by a ViewModel with that ViewModel's [scope]; [onRejected] receives the
 * reason a signature edit was refused, which the Timeline shows in its snackbar.
 *
 * `kotlin-concurrency-and-flow`: [settings] is the last value the preferences emitted, written by [observe] (a
 * suspending collector the owner launches while its screen is shown, or [shown] launches in [scope]); each preference
 * update is one launch in [scope].
 */
class MetronomeSheetController(
    private val session: ProjectSession,
    private val preferences: MetronomePreferences,
    private val scope: CoroutineScope,
    private val onRejected: (EditRejection) -> Unit = {},
) {
    private val _settings = MutableStateFlow(MetronomeSettings())

    /** The last global metronome settings the preferences emitted. */
    val settings: StateFlow<MetronomeSettings> = _settings

    private var observeJob: Job? = null

    /** The sheet's state following the session and the settings; null while no project is open. Cold. */
    val ui: Flow<MetronomeSheetUi?> = combine(session.state, _settings, ::map)

    /** [ui] now. */
    val current: MetronomeSheetUi? get() = map(session.state.value, _settings.value)

    /** Follows the preferences until cancelled. */
    suspend fun observe() = preferences.snapshot.collect { snapshot -> _settings.value = snapshot.settings }

    /** The screen is shown ([visible]) or left: the preferences are followed only while it is shown. */
    fun shown(visible: Boolean) {
        if (visible) {
            if (observeJob == null) observeJob = scope.launch(CoroutineName("observeMetronomePreferences")) { observe() }
        } else {
            observeJob?.cancel()
            observeJob = null
        }
    }

    fun toggle() = session.setMetronome(!session.state.value.metronomeOn)

    /** The project's signature (spec FR-039): an undoable project edit, refused while a take runs. */
    fun setTimeSignature(signature: TimeSignature) {
        if (takeRunning()) return
        session.edit(SetTimeSignature(signature))?.let(onRejected)
    }

    /** The project's count-in (spec FR-015): a project setting, read-only during a take (FR-018). */
    fun setCountIn(countIn: CountIn) {
        if (takeRunning()) return
        session.setCountIn(countIn)
    }

    fun selectClickSound(sound: ClickSound) = update { it.copy(sound = sound) }

    fun selectSubdivision(subdivision: Subdivision) = update { it.copy(subdivision = subdivision) }

    /** Cycles one accent cell of the pattern laid over the project's signature; a hand-edited pattern has no named style. */
    fun cycleBeat(index: Int) {
        val signature = session.state.value.project?.timeSignature ?: return
        update { settings ->
            val laid = settings.style?.pattern(signature) ?: settings.pattern.resizedTo(signature.beats)
            if (index !in laid.levels.indices) return@update settings
            val pattern = laid.cycle(index)
            settings.copy(pattern = pattern, style = MetronomeStyle.matching(pattern, signature))
        }
    }

    fun selectStyle(style: MetronomeStyle) {
        val signature = session.state.value.project?.timeSignature ?: return
        update { it.copy(style = style, pattern = style.pattern(signature)) }
    }

    private fun takeRunning(): Boolean = session.state.value.recording.takeRunning

    private fun update(transform: (MetronomeSettings) -> MetronomeSettings) {
        scope.launch(CoroutineName("updateMetronome")) {
            preferences.update { snapshot -> snapshot.copy(settings = transform(snapshot.settings)) }
        }
    }

    private fun map(state: SessionState, settings: MetronomeSettings): MetronomeSheetUi? {
        val project = state.project ?: return null
        return MetronomeSheetUi(
            on = state.metronomeOn,
            settings = settings,
            tempo = project.tempo,
            signature = project.timeSignature,
            countIn = project.countIn,
            canEditCountIn = !state.recording.takeRunning,
        )
    }
}
