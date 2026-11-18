package audio.tembra.ui.effects

import androidx.compose.runtime.Immutable
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * One rack as its section renders it (feature 013, data-model.md §4; Constitution II): whose it is, the section's
 * [title], the rack's switch, one [EffectUi] per card in the rack's order, and what the header and "Add effect" may do.
 * Immutable; a compressor's readings are read from the engine's telemetry in draw instead. Everything but [target] has
 * the value of an empty rack that is on, which is what a screen shows before its project is read.
 */
@Immutable
data class RackUi(
    val target: RackTarget,
    val title: String = EffectsCopy.effects,
    /** Whose rack it is in words, for screen readers: the track's name, or "Master" (spec FR-066: "Track 1, Parametric EQ, band 3"). */
    val owner: String = "",
    /** The rack's own switch (spec FR-013); each card keeps its own in [EffectUi.on]. */
    val on: Boolean = true,
    val effects: ImmutableList<EffectUi> = persistentListOf(),
    /** False at eight effects: "Add effect" is unavailable and says why (spec FR-011). */
    val canAdd: Boolean = true,
    /** The project's one history (spec FR-015); both false while a take runs. */
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /** The project's tempo and signature: a delay's time in step with the project and the beat lines of its plot (spec FR-034, FR-035). */
    val tempo: Tempo = Tempo.Default,
    val signature: TimeSignature = TimeSignature.Default,
)
