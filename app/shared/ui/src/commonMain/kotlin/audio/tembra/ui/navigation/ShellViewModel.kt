package audio.tembra.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import audio.tembra.core.project.Beats
import audio.tembra.core.project.TrackId
import audio.tembra.ui.drop.DropPlan
import audio.tembra.ui.drop.DropPlanner
import audio.tembra.ui.drop.DropZone
import audio.tembra.ui.drop.DroppedItem
import audio.tembra.ui.drop.OpenedFiles
import audio.tembra.ui.drop.ProjectFromAudio
import audio.tembra.ui.effects.MasterEffectsKey
import audio.tembra.ui.platform.WindowCapabilities
import audio.tembra.ui.session.DialogRequest
import audio.tembra.ui.session.PlaybackGuard
import audio.tembra.ui.session.SessionActivity
import audio.tembra.ui.tracksettings.SettingsSection
import audio.tembra.ui.tracksettings.TrackSettingsKey
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Holds the navigation state above the NavDisplay so it outlives destination switches, rotation and live resizes
 * (Constitution II). Intents are plain functions; a relaunch starts on the start destination (spec FR-001, FR-021 of
 * feature 002).
 *
 * Leaving the Timeline while a project plays asks the [guard] first (spec FR-008a of feature 009): [select] and
 * [back] navigate at once when nothing plays or the target stays on the Timeline (the screen nested above it
 * included: a track's settings or the master's effects, feature 013); otherwise one named `viewModelScope` launch
 * ([leaveGuarded]) awaits the stop-and-leave answer and navigates only on "Stop and leave". A second request while one
 * is pending is ignored.
 *
 * Pads (feature 014, contracts/pads-ui.md §1) carries the transport bar as the Timeline does: between the two nothing
 * stops and nothing is asked, and the question comes when a playing project is left from either for a destination
 * without the bar. Pads has no Record, so entering it while a count-in or a take runs asks as well. This class is the
 * one caller of [PlaybackGuard.padsVisible].
 */
@Inject
@ContributesIntoMap(AppScope::class)
@ViewModelKey
class ShellViewModel(
    private val guard: PlaybackGuard,
    activity: SessionActivity,
    openedFiles: OpenedFiles,
    private val projectFromAudio: ProjectFromAudio,
    windowCapabilities: WindowCapabilities,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ShellUiState())
    val uiState: StateFlow<ShellUiState> = _uiState.asStateFlow()

    /** The pending stop-and-leave question the shell renders (null when none). */
    val dialog: StateFlow<DialogRequest?> = guard.dialog

    /** True while the session works for a noticeable time: the window shows the busy pointer (feature 011, FR-015a). */
    val busy: StateFlow<Boolean> = activity.busy

    /**
     * The mixer window's requests to show the master effects screen in this window (feature 013, spec FR-059), from the
     * platform's window capabilities. For one collector, the shell's wiring, which answers each with
     * [showMasterEffects]; a request made while the shell is not composed waits for it.
     */
    val masterEffectsRequests: Flow<Unit> = windowCapabilities.masterEffectsRequests

    private var pendingLeave: Job? = null

    init {
        // A new window's shell starts on the start destination: the session learns it shows, so it takes the device back
        // from the standalone metronome or tuner a previous window left it with (found on the desktop emulator, 011).
        guard.transportHostVisible(_uiState.value.selected.hostsTransport)
        // Audio opened with the app (feature 011, spec FR-026a): one request at a time, in order.
        viewModelScope.launch(CoroutineName("openedFiles")) {
            openedFiles.files.collect { items -> openFiles(items) }
        }
    }

    /** Shows [destination]; selecting the active destination changes nothing (spec FR-008). */
    fun select(destination: Destination) {
        if (destination == _uiState.value.selected) return
        leaveGuarded(to = destination) { _uiState.value = ShellUiState(selected = destination) }
    }

    /**
     * Pops the top entry: the nested screen (a track's settings, the master's effects) back to the Timeline, or any
     * destination back to the start destination. Reports true when consumed, false on the start destination so the
     * platform handles back (spec FR-010; feature 013, FR-060). Leaving the Timeline is guarded; a "Keep playing"
     * answer leaves the stack as it is, with back still consumed.
     */
    fun back(): Boolean {
        val state = _uiState.value
        if (state.nested != null && state.selected == Destination.Timeline) {
            _uiState.value = state.copy(nested = null)
            return true
        }
        if (state.selected == StartDestination) return false
        leaveGuarded(to = StartDestination) { _uiState.value = ShellUiState() }
        return true
    }

    /**
     * Shows Pads: the Timeline's way in (a drum track's button, a pattern clip opened, "Drum track" in the "+ Track"
     * menu; feature 014, spec FR-010, FR-018). What Pads shows is the request the Timeline left in the Pads view store.
     */
    fun openPads() = select(Destination.Pads)

    /**
     * Opens [trackId]'s settings above the Timeline (compact windows), through the door [section] names (feature 013,
     * spec FR-058): at their top, or with the "Effects" section in view; ignored elsewhere.
     */
    fun openTrackSettings(trackId: TrackId, section: SettingsSection = SettingsSection.Top) {
        val state = _uiState.value
        if (state.selected != Destination.Timeline) return
        _uiState.value = state.copy(nested = TrackSettingsKey(trackId, section), inlineTrackSettings = null)
    }

    /**
     * Opens the master effects screen above the Timeline, at every window width (feature 013, spec FR-004): the "FX"
     * button of the mixer's master strip; ignored elsewhere. It takes the one nested slot, so it replaces a track's
     * settings that were open there.
     */
    fun openMasterEffects() {
        val state = _uiState.value
        if (state.selected != Destination.Timeline) return
        _uiState.value = state.copy(nested = MasterEffectsKey, inlineTrackSettings = null)
    }

    /**
     * A track's settings leave the nested screen for the Timeline's inline form (feature 013, spec FR-006): the window
     * grew to where the Timeline shows settings inline while the screen was on top. The Timeline, which hands the open
     * form over the other way, is not composed under the screen, so the screen's own entry asks for this: the screen
     * closes and the Timeline, shown again, is told the track to expand ([ShellUiState.inlineTrackSettings]) and
     * answers with [inlineTrackSettingsTaken]. What the form held travels as it does the other way: the open card and
     * the selected band in the racks' store, a typed name through the session's draft. Nothing happens unless a
     * track's settings are the nested screen: the master's effects stay a screen at every width (spec FR-004).
     */
    fun moveTrackSettingsInline() {
        val state = _uiState.value
        val settings = state.trackSettings ?: return
        _uiState.value = state.copy(nested = null, inlineTrackSettings = settings.trackId)
    }

    /** The Timeline has taken the settings handed over by [moveTrackSettingsInline]: nothing is left to hand over. */
    fun inlineTrackSettingsTaken() {
        val state = _uiState.value
        if (state.inlineTrackSettings == null) return
        _uiState.value = state.copy(inlineTrackSettings = null)
    }

    /**
     * The mixer window's "FX": this window shows the master effects screen whatever it showed. Coming back to the
     * Timeline from another destination is never questioned, since only leaving a playing project is.
     */
    fun showMasterEffects() {
        select(Destination.Timeline)
        openMasterEffects()
    }

    /**
     * Makes [items] a new project shown on the Timeline (contracts/drop-import.md behaviour 5): planned as a drop on
     * Projects; while a project plays the stop-and-leave question comes first, and "Keep playing" drops the request.
     * With no audio file among them nothing happens.
     */
    private suspend fun openFiles(items: List<DroppedItem>) {
        val outcome = DropPlanner.plan(DropZone.ProjectsGrid, items, Beats.Zero)
        val plan = outcome.plan as? DropPlan.NewProject ?: return
        if (guard.isPlaying && !guard.confirmLeave()) return
        if (!projectFromAudio.start(plan.files, outcome.skipped)) return
        if (_uiState.value.selected == Destination.Pads) guard.padsVisible(false) // every way out of Pads says so
        guard.transportHostVisible(Destination.Timeline.hostsTransport)
        _uiState.value = ShellUiState(selected = Destination.Timeline)
    }

    private fun leaveGuarded(to: Destination, navigate: () -> Unit) {
        // The device changes hands before the destination does: the next screen's audio starts on an idle engine.
        // Pads is told that it leaves while the transport is still open (the repeat ends there), and that it shows
        // once the transport is the session's (feature 014).
        val go = {
            val from = _uiState.value.selected
            if (from == Destination.Pads && to != Destination.Pads) guard.padsVisible(false)
            guard.transportHostVisible(to.hostsTransport)
            if (to == Destination.Pads && from != Destination.Pads) guard.padsVisible(true)
            navigate()
        }
        // A playing project is left only towards a destination without the transport bar; a count-in or a take is left
        // towards every destination but the Timeline, the one screen with Record (feature 014, spec FR-004).
        val leavingPlayback = (guard.isPlaying && !to.hostsTransport) || (guard.capturing && to != Destination.Timeline)
        if (!leavingPlayback) {
            go()
            return
        }
        if (pendingLeave?.isActive == true) return
        pendingLeave = viewModelScope.launch {
            if (guard.confirmLeave()) go()
        }
    }
}
