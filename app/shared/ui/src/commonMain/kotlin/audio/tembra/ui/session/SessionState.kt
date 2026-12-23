package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.Beats
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.Project
import audio.tembra.data.projects.OverviewStatus
import audio.tembra.data.projects.ProjectViewState
import audio.tembra.data.projects.WaveformOverview
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf

/**
 * The open project as the session publishes it (contracts/project-session.md "State"): the document, the restored
 * view state, each asset's overview status and the overview itself once readable, the assets whose file is missing or
 * undecodable, the playback state, the history flags, the save indicator and the metronome toggle. [project] stays
 * null until the first open completes; [unavailable] carries the reason when the last open failed.
 */
data class SessionState(
    val project: Project? = null,
    val viewState: ProjectViewState = ProjectViewState(),
    val assetsReady: PersistentMap<AudioAssetId, OverviewStatus> = persistentMapOf(),
    val overviews: PersistentMap<AudioAssetId, WaveformOverview> = persistentMapOf(),
    val missingAssets: PersistentSet<AudioAssetId> = persistentSetOf(),
    val playback: PlaybackState = PlaybackState.Stopped(Beats.Zero),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val saving: Boolean = false,
    val metronomeOn: Boolean = false,
    val unavailable: String? = null,
    /** The recording session (feature 010): the armed track, the phase, the monitor and the growing take. */
    val recording: RecordingUi = RecordingUi(),
    /**
     * The device could not keep up with the project's effects (feature 013, spec FR-056) or, since feature 014, with
     * its drums: the sound broke up three times within ten seconds while an effect sounded or the project had a drum
     * track. True from then until the screen in front has shown its notice and said so
     * (`ProjectSession.overloadNoticeShown`); once per opened project. The app switches nothing off.
     */
    val effectsOverloaded: Boolean = false,
    /**
     * How many steps the open project's history has taken since it opened (feature 013, spec FR-012): every applied
     * edit, one that joins the step before it included, every undo and every redo is one more; the metronome toggle and
     * the count-in, which are no history, are none. A message that offers to undo one step keeps the count it was sent
     * at: while the count stands, its step is the latest.
     */
    val historyStep: Int = 0,
    /**
     * The four kits are in the engine (feature 014, spec FR-049): false before their one load and while it runs, true
     * from its end for the app's life, whatever project is open. Until then no tap and no audition is sent, and Play
     * of a project with a drum track waits.
     */
    val kitsReady: Boolean = false,
    /**
     * What the session has to say about automation (feature 015, contracts/document-and-session.md §7): one notice
     * at a time, which stays until the screen in front has shown it and said so
     * (`ProjectSession.automationNoticeShown`); a newer notice takes the place of one not yet shown.
     */
    val automationNotice: AutomationNotice? = null,
    /**
     * The working curve of each setting the pass that is being recorded has written (feature 015, spec FR-035;
     * contracts/document-and-session.md §6 rule 3): what its lane draws in place of [project]'s curve until the pass
     * ends and becomes one step of the history. Empty outside a pass; never saved.
     */
    val passCurves: PersistentMap<AutomationTarget, AutomationCurve> = persistentMapOf(),
) {
    val isPlaying: Boolean get() = playback is PlaybackState.Playing || playback is PlaybackState.Starting
}
