package audio.tembra.core.automation

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.json.JsonObject

/**
 * The curves of one track's own settings (feature 015, spec FR-001; data-model.md §1.2): its fader's and its pan's,
 * one place for each, and [kept], the curve objects of settings this version does not know, exactly as they were read.
 * Nothing reads the kept ones: they are not listed, not counted, play nothing, are never changed by an edit and leave
 * only with the track. A track without anything here holds no holder at all (`Track.automation` is null): [orNull].
 */
data class TrackAutomation(
    val volume: AutomationCurve? = null,
    val pan: AutomationCurve? = null,
    val kept: PersistentList<JsonObject> = persistentListOf(),
) {
    /** How many curves this version knows here: what a count shows. */
    val curveCount: Int get() = (if (volume != null) 1 else 0) + (if (pan != null) 1 else 0)

    /** This holder, or null when nothing is left in it: the form the document keeps. */
    fun orNull(): TrackAutomation? = takeUnless { volume == null && pan == null && kept.isEmpty() }
}
