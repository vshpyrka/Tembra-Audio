package audio.tembra.ui.pads

import androidx.compose.runtime.Immutable
import audio.tembra.core.project.ClipId

/** One pattern clip in the picker (feature 014, spec FR-030): "Pattern 2 · bars 9–16"; [shown] marks the one on show. */
@Immutable
data class PatternEntryUi(val clip: ClipId, val label: String, val shown: Boolean)
