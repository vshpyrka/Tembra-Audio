package audio.tembra.ui.pads

import androidx.compose.runtime.Immutable

/** A ready-made beat of the project's signature in the "Beats" menu (feature 014, spec FR-058): its stable id and its name. */
@Immutable
data class BeatUi(val id: String, val name: String)
