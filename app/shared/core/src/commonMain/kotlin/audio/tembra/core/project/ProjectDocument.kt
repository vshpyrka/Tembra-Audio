package audio.tembra.core.project

import audio.tembra.core.automation.hasAutomation
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The on-disk envelope of `project.json` (contracts/project-document.md): the format version first, then the
 * project. Readers read [formatVersion] before anything else and migrate upward or refuse a newer document. Since
 * feature 014 the number written is the lowest that can hold the content ([versionOf]): a project without a drum track
 * is still written as version 1, byte for byte as before, and one with a drum track as version 2, which a version from
 * before the drum sequencer refuses instead of losing the drums (spec FR-063). Since feature 015 a project that holds
 * a curve is written as version 3, which a version from before automation refuses instead of losing the fades.
 */
@Serializable
data class ProjectDocument(
    @SerialName("formatVersion") val formatVersion: Int = CURRENT_VERSION,
    @SerialName("project") val project: Project,
) {
    companion object {
        const val CURRENT_VERSION = 3

        /** The version without drum tracks: what every document was before feature 014. */
        const val VERSION_WITHOUT_DRUMS = 1

        /** The version of a project with a drum track and no automation: feature 014's. */
        private const val VERSION_WITH_DRUMS = 2

        /** The version of a project that holds a curve, or a curve object kept from a later version: feature 015's. */
        private const val VERSION_WITH_AUTOMATION = 3

        /**
         * The format version [project] is written at, the lowest that can hold it: 3 when any holder holds a curve or
         * a kept curve object, else 2 when any track has drums, otherwise 1.
         */
        fun versionOf(project: Project): Int = when {
            project.hasAutomation -> VERSION_WITH_AUTOMATION
            project.hasDrums -> VERSION_WITH_DRUMS
            else -> VERSION_WITHOUT_DRUMS
        }
    }
}
