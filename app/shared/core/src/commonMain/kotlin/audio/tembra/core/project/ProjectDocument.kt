package audio.tembra.core.project

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The on-disk envelope of `project.json` (contracts/project-document.md): the format version first, then the
 * project. Readers read [formatVersion] before anything else and migrate upward or refuse a newer document. Since
 * feature 014 the number written is the lowest that can hold the content ([versionOf]): a project without a drum track
 * is still written as version 1, byte for byte as before, and one with a drum track as version 2, which a version from
 * before the drum sequencer refuses instead of losing the drums (spec FR-063).
 */
@Serializable
data class ProjectDocument(
    @SerialName("formatVersion") val formatVersion: Int = CURRENT_VERSION,
    @SerialName("project") val project: Project,
) {
    companion object {
        const val CURRENT_VERSION = 2

        /** The version without drum tracks: what every document was before feature 014. */
        const val VERSION_WITHOUT_DRUMS = 1

        /** The format version [project] is written at: 2 when any track has drums, otherwise 1. */
        fun versionOf(project: Project): Int = if (project.hasDrums) CURRENT_VERSION else VERSION_WITHOUT_DRUMS
    }
}
