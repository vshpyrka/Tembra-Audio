package audio.tembra.data.projects

import audio.tembra.core.project.ProjectDocument
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Runs the registered [DocumentMigration]s upward, one version at a time, stamping `formatVersion` after each
 * (spec FR-046; contracts/project-document.md rule 2). A missing step answers null and the codec refuses the document.
 *
 * The format's own steps ([FORMAT_STEPS]) run for every instance: the one from version 1 to 2 (feature 014), which
 * changes nothing, because version 2 only adds the optional `drums` of a track, and the one from 2 to 3 (feature 015),
 * which changes nothing either, because version 3 only adds the optional `automation` of a track and of an effect and
 * the project's `masterAutomation`. [steps] are added to them and win where both name the same version.
 */
class ProjectDocumentMigrations(private val steps: List<DocumentMigration> = emptyList()) {

    fun migrate(document: JsonObject, fromVersion: Int, toVersion: Int = ProjectDocument.CURRENT_VERSION): JsonObject? {
        var current = document
        var version = fromVersion
        while (version < toVersion) {
            val step = steps.firstOrNull { it.fromVersion == version } ?: FORMAT_STEPS.firstOrNull { it.fromVersion == version } ?: return null
            version += 1
            current = JsonObject(step.transform(current) + ("formatVersion" to JsonPrimitive(version)))
        }
        return current
    }

    companion object {
        /** The steps between the versions the format has had. */
        val FORMAT_STEPS: List<DocumentMigration> = listOf(DocumentMigration(fromVersion = 1) { it }, DocumentMigration(fromVersion = 2) { it })
    }
}
