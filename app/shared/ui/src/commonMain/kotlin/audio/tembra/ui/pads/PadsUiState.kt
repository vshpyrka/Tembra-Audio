package audio.tembra.ui.pads

import androidx.compose.runtime.Immutable
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.TrackId
import audio.tembra.ui.transport.TransportUiState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * What Pads shows (feature 014, data-model §4.2; spec FR-005, FR-006): the drum sequencer of one pattern of the open
 * project, or one of three sentences with one action each when there is none to show. Every case carries the transport
 * bar's state, with Record hidden (spec FR-003), and the snackbar's [message], which outlives a change of case: the
 * step undone that took the last drum track away is named over the empty state it left.
 *
 * What changes sixty times a second is not here: the sounding step, the pulses and the sounding bar's chip are drawn
 * from the transport's telemetry (contracts/pads-ui.md §6).
 */
sealed interface PadsUiState {
    val transport: TransportUiState
    val message: PadsMessage?

    /** No project is open: "Open a project to make a beat." with "Open Projects". */
    @Immutable
    data class NoProject(override val transport: TransportUiState = TransportUiState(), override val message: PadsMessage? = null) : PadsUiState

    /** The open project has no drum track: "This project has no drum track yet." with "Add drum track". */
    @Immutable
    data class NoDrumTrack(
        override val transport: TransportUiState = TransportUiState(),
        override val message: PadsMessage? = null,
        /** False while a count-in or a take runs: the action is unavailable (spec FR-013). */
        val editable: Boolean = true,
    ) : PadsUiState

    /**
     * The drum track [track] has no pattern clip: "[trackName] has no pattern yet." with "Add pattern", which adds to
     * that track. It is the track whose header or menu opened the sequencer, or the uppermost drum track when no drum
     * track has a pattern.
     */
    @Immutable
    data class NoPattern(
        val track: TrackId,
        val trackName: String,
        override val transport: TransportUiState = TransportUiState(),
        override val message: PadsMessage? = null,
        val editable: Boolean = true,
    ) : PadsUiState

    /** The sequencer of the pattern of [clip], which lies on [track]. */
    @Immutable
    data class Sequencer(
        val clip: ClipId,
        val track: TrackId,
        val patternName: String,
        /** The drum track's name, only when the project has more than one drum track (spec FR-030). */
        val trackName: String?,
        /** The track's place in the palette. */
        val trackTint: Int,
        val placement: PlacementUi,
        val kit: KitUi,
        /** 0 to 100. */
        val swing: Int,
        /** The pattern's length: 1, 2 or 4. */
        val bars: Int,
        /** The bar the steps show, from 0. */
        val barOnShow: Int,
        /** The steps of the project's signature. */
        val grid: StepGrid,
        /** The project's tempo, for the toolbar's pill (spec FR-030). */
        val tempo: Tempo,
        /** The pattern's clock for the draw phase: the sounding step and the pulses are drawn from it (spec FR-043). */
        val timing: PatternTiming,
        /** The eight sounds in the kit's order. */
        val sounds: ImmutableList<SoundUi>,
        val selectedSound: DrumSound,
        val steps: BarSteps,
        val mode: PadsMode = PadsMode.Steps,
        val loop: Boolean = true,
        val follow: Boolean = false,
        val cursor: StepCursor? = null,
        /** False while a count-in or a take runs: nothing of the pattern can be changed (spec FR-013). */
        val editable: Boolean = true,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        val playing: Boolean = false,
        val patterns: ImmutableList<PatternGroupUi> = persistentListOf(),
        val beats: ImmutableList<BeatUi> = persistentListOf(),
        /** False until the kits are in the engine: a pad pressed before is silent (spec FR-049). */
        val kitsReady: Boolean = true,
        override val transport: TransportUiState = TransportUiState(),
        override val message: PadsMessage? = null,
    ) : PadsUiState {
        /** The selected sound's settings. */
        val selected: SoundUi get() = sounds[selectedSound.ordinal]
    }
}
