package audio.tembra.data.projects

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The committed golden fixture `specs/015-automation/fixtures/automation-project.json` is byte-identical to the codec's
 * output for a project with every kind of curve (feature 015; contracts/document-and-session.md §4). JVM only because
 * it reads the repository file, as [DrumProjectGoldenFileTest] reads its own; the same text is encoded and decoded
 * again on both platforms by `AutomationDocumentTest`.
 */
class AutomationProjectGoldenFileTest {

    @Test
    fun theFixtureMatchesTheCodecOutput() {
        val workingDirectory = System.getProperty("user.dir") ?: "."
        var directory: File? = File(workingDirectory).absoluteFile
        while (directory != null && !File(directory, "specs/015-automation").isDirectory) directory = directory.parentFile
        val root = assertNotNull(directory, "repository root not found above $workingDirectory")
        val fixture = File(root, "specs/015-automation/fixtures/automation-project.json").readText()
        assertEquals(AutomationProjectGolden.TEXT, fixture)
        assertEquals(fixture, ProjectDocumentCodec().encode(audio.tembra.core.project.ProjectDocument(project = AutomationProjectFixture.build())))
    }
}
