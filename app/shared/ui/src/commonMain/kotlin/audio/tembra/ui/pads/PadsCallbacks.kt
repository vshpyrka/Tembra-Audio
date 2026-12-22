package audio.tembra.ui.pads

import androidx.compose.runtime.Stable
import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.project.ClipId

/**
 * Every intent of the sequencer as one holder (feature 014, contracts/pads-ui.md §2 to §8), built once by `PadsScreen`
 * from the ViewModel's functions, so nothing below the screen sees a ViewModel and no lambda is made again when the
 * state changes. A step is named by its sound and its place in the bar on show, from 0; the ViewModel knows the bar.
 */
@Stable
class PadsCallbacks(
    // Without a pattern (§3).
    val onOpenProjects: () -> Unit = {},
    val onAddDrumTrack: () -> Unit = {},
    val onAddPattern: () -> Unit = {},
    // The step field (§6.2, §6.3).
    /** A tap or a click on a step: what it does is the mode's. */
    val onStepTap: (sound: DrumSound, step: Int) -> Unit = { _, _ -> },
    /** The first step of a paint while no other paint is under way: the group of one undo step opens. */
    val onPaintStart: () -> Unit = {},
    /**
     * One step a paint reached, or a tap made while a paint is under way: the step gets [level], or loses its hit when
     * [level] is null. [audition] is true for the first step a paint adds and for a tap that adds.
     */
    val onPaint: (sound: DrumSound, step: Int, level: HitLevel?, audition: Boolean) -> Unit = { _, _, _, _ -> },
    /** The last painting pointer lifted, or was taken away: the group closes. */
    val onPaintEnd: () -> Unit = {},
    /** The level menu's choice for a step, or a key: [level], or null for "Remove". */
    val onStepLevel: (sound: DrumSound, step: Int, level: HitLevel?) -> Unit = { _, _, _ -> },
    // Sounds (§7).
    /** A sound's pad pressed: the sound is selected and heard, at the press. */
    val onSoundPress: (DrumSound) -> Unit = {},
    val onSoundMute: (DrumSound) -> Unit = {},
    val onSoundSolo: (DrumSound) -> Unit = {},
    /** A sound's level while its control moves, and [onSoundGainEnd] when the move ends: one undo step. */
    val onSoundGain: (sound: DrumSound, gainDb: Float) -> Unit = { _, _ -> },
    val onSoundGainEnd: () -> Unit = {},
    /** "Fill": a Normal hit on every [every]th step (1, 2 or 4) of every bar of the pattern on show, in place of the sound's hits. */
    val onFill: (sound: DrumSound, every: Int) -> Unit = { _, _ -> },
    val onClearSound: (DrumSound) -> Unit = {},
    // The toolbar and the controls (§4).
    val onSelectPattern: (ClipId) -> Unit = {},
    val onDuplicate: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onRedo: () -> Unit = {},
    val onTempo: () -> Unit = {},
    val onKit: (DrumKit) -> Unit = {},
    val onMode: (PadsMode) -> Unit = {},
    val onLoop: (Boolean) -> Unit = {},
    val onFollow: (Boolean) -> Unit = {},
    /** The swing while its stepper moves, and [onSwingEnd] when the move ends: one undo step. */
    val onSwing: (percent: Int) -> Unit = {},
    val onSwingEnd: () -> Unit = {},
    val onPatternLength: (bars: Int) -> Unit = {},
    val onBeat: (id: String) -> Unit = {},
    val onShorter: () -> Unit = {},
    val onLonger: () -> Unit = {},
    val onClearPattern: () -> Unit = {},
    val onBar: (bar: Int) -> Unit = {},
    // The keyboard's place in the field (§8): one step left (−1) or right (1), the bar's first or [last] step, and the
    // sound above (−1) or below (1) selected.
    val onCursorMove: (direction: Int) -> Unit = {},
    val onCursorEnd: (last: Boolean) -> Unit = {},
    val onNeighbourSound: (direction: Int) -> Unit = {},
    // The snackbar.
    /** The snackbar's action was pressed: "Undo" for a cleared pattern, "Show" for a pattern not on show. */
    val onMessageAction: () -> Unit = {},
    /** The message left the screen, by its time, by a swipe or after its action. */
    val onMessageDismissed: () -> Unit = {},
)
