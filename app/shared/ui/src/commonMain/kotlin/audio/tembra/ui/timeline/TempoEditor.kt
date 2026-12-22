package audio.tembra.ui.timeline

import audio.tembra.core.metronome.TapTempoSequence
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.project.SetTempo
import audio.tembra.ui.metronome.TapCaption
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The project's tempo as the tempo dialog changes it (feature 009, spec FR-035, FR-036), shared by Timeline and Pads
 * (feature 014, spec FR-029): a drag that the project follows at once and that ends as one undo step, and the tap
 * button, whose run of taps is averaged into the tempo at every tap and ends two seconds after the last one, one undo
 * step as well.
 *
 * The screen's ViewModel keeps what is its own: [edit] is its way to the session, which words a refusal; [editable] is
 * false while the tempo may not change (a take runs); [closeEditGroup] ends the undo step; [onCaption] is where the
 * tap button's caption is kept. The run's window runs in [scope], the ViewModel's.
 */
internal class TempoEditor(
    private val scope: CoroutineScope,
    private val editable: () -> Boolean,
    private val edit: (SetTempo) -> Unit,
    private val closeEditGroup: () -> Unit,
    private val onCaption: (TapCaption) -> Unit,
) {
    private var taps = TapTempoSequence()
    private var caption: TapCaption = TapCaption.Rest
    private var window: Job? = null

    /** The dialog's live drag: the project follows at once, so the ruler, the clips and the click show it. */
    fun dragging(tempo: Tempo) {
        if (!editable()) return
        edit(SetTempo(tempo))
    }

    /** "Done", or the dialog dismissed: the drag's last value, and the undo step ends. */
    fun commit(tempo: Tempo) {
        if (!editable()) return
        edit(SetTempo(tempo))
        closeEditGroup()
    }

    /** A tap on the tap button at [atNanos]: the run's average becomes the tempo at once. */
    fun tap(atNanos: Long) {
        if (!editable()) return
        taps = taps.tap(atNanos)
        val counted = when (val previous = caption) {
            TapCaption.Rest -> 0
            TapCaption.Again -> 1
            is TapCaption.Counting -> previous.taps
        }
        show(if (taps.count < 2) TapCaption.Again else TapCaption.Counting(counted + 1))
        taps.tempo?.let { edit(SetTempo(it)) }
        window?.cancel()
        window = scope.launch(CoroutineName("tapWindow")) {
            delay(TapTempoSequence.WINDOW_NANOS / NANOS_PER_MILLI)
            taps = TapTempoSequence()
            show(TapCaption.Rest)
            closeEditGroup()
        }
    }

    private fun show(next: TapCaption) {
        caption = next
        onCaption(next)
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000
    }
}
