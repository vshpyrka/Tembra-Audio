package audio.tembra.data.projects

import audio.tembra.core.project.ProjectDocument
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Reads and writes `project.json` (contracts/project-document.md): pretty-printed with two-space indentation in
 * declaration order, unknown keys ignored, nulls omitted, defaults written, `-Infinity` allowed. [decode] reads the
 * format version first, refuses a newer document, migrates an older one, reports tempo and signature out of range by
 * name before the typed decode, then validates. The same [json] serialises the library index and the view state.
 *
 * Since feature 014 [encode] writes the lowest version that can hold the project (`ProjectDocument.versionOf`): 1
 * without a drum track, byte for byte as before, 2 with one (014's contracts/document-and-session.md §1.2) and, since
 * feature 015, 3 with a curve (015's contracts/document-and-session.md §2). [decode] answers the document at
 * [currentVersion], the newest this reader opens; it is a parameter so a test can stand in for the version from before
 * the drum sequencer or from before automation.
 */
class ProjectDocumentCodec(
    private val migrations: ProjectDocumentMigrations = ProjectDocumentMigrations(),
    private val currentVersion: Int = ProjectDocument.CURRENT_VERSION,
) {

    @OptIn(ExperimentalSerializationApi::class)
    internal val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        prettyPrint = true
        prettyPrintIndent = "  "
        allowSpecialFloatingPointValues = true
    }

    /** The document text at the version its project needs, ending with a newline so the file diffs cleanly. */
    fun encode(document: ProjectDocument): String =
        json.encodeToString(ProjectDocument.serializer(), document.copy(formatVersion = ProjectDocument.versionOf(document.project))) + "\n"

    fun decode(text: String): DecodeResult {
        val root = try {
            json.parseToJsonElement(text)
        } catch (failure: SerializationException) {
            return DecodeResult.Malformed(failure.message ?: "The document is not valid JSON")
        }
        val envelope = root as? JsonObject ?: return DecodeResult.Malformed("The document is not a JSON object")
        val version = (envelope["formatVersion"] as? JsonPrimitive)?.intOrNull ?: return DecodeResult.Malformed("formatVersion is missing")
        if (version > currentVersion) return DocumentTooNew(version)
        val migrated = if (version < currentVersion) {
            migrations.migrate(envelope, fromVersion = version, toVersion = currentVersion) ?: return DecodeResult.Malformed("No migration from format version $version")
        } else {
            envelope
        }
        val rawProject = migrated["project"] as? JsonObject ?: return DecodeResult.Malformed("project is missing")
        val project = withClipTempos(rawProject)
        val headerFailures = listOfNotNull(
            (project["tempo"] as? JsonPrimitive)?.intOrNull?.let(ProjectValidator::validateTempo),
            (project["timeSignature"] as? JsonPrimitive)?.contentOrNull?.let(ProjectValidator::validateTimeSignature),
        ) + clipsOf(project).mapNotNull { (it["tempo"] as? JsonPrimitive)?.intOrNull?.let(ProjectValidator::validateTempo) }
        if (headerFailures.isNotEmpty()) return DecodeResult.Invalid(headerFailures)
        val document = try {
            json.decodeFromJsonElement(ProjectDocument.serializer(), JsonObject(migrated + ("project" to project)))
        } catch (failure: SerializationException) {
            return DecodeResult.Malformed(failure.message ?: "The document does not match the format")
        } catch (failure: IllegalArgumentException) {
            return DecodeResult.Malformed(failure.message ?: "The document holds a value out of range")
        }
        val failures = ProjectValidator.validate(document.project)
        if (failures.isNotEmpty()) return DecodeResult.Invalid(failures)
        return DecodeResult.Decoded(document.copy(formatVersion = currentVersion))
    }

    private fun clipsOf(project: JsonObject): List<JsonObject> =
        (project["tracks"] as? JsonArray).orEmpty().flatMap { track -> ((track as? JsonObject)?.get("clips") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject } }

    /**
     * Gives a clip saved without `tempo` the one it sounded at (contracts/clip-tempo.md, "Document"): 124 when its
     * asset is one of the bundled demo loops, the project's tempo otherwise. `followsTempo` absent reads as true by
     * its default. A project without a readable tempo is left for the typed decode to refuse.
     */
    private fun withClipTempos(project: JsonObject): JsonObject {
        val projectTempo = (project["tempo"] as? JsonPrimitive)?.intOrNull ?: return project
        val bundled = DemoProject.BUNDLED_ASSET_IDS.values.map { it.sha256 }.toSet()
        val tracks = project["tracks"] as? JsonArray ?: return project
        val filled = tracks.map { track ->
            val trackObject = track as? JsonObject ?: return@map track
            val clips = trackObject["clips"] as? JsonArray ?: return@map track
            JsonObject(
                trackObject + (
                    "clips" to JsonArray(
                        clips.map { clip ->
                            val clipObject = clip as? JsonObject ?: return@map clip
                            if ("tempo" in clipObject) {
                                clip
                            } else {
                                val bpm = if ((clipObject["assetId"] as? JsonPrimitive)?.contentOrNull in bundled) DemoProject.TEMPO.bpm else projectTempo
                                JsonObject(clipObject + ("tempo" to JsonPrimitive(bpm)))
                            }
                        },
                    )
                    ),
            )
        }
        return JsonObject(project + ("tracks" to JsonArray(filled)))
    }
}
