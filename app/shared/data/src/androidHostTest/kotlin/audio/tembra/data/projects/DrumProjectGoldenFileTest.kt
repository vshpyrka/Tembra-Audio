package audio.tembra.data.projects

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The committed golden fixture `specs/014-drum-sequencer/fixtures/drum-project.json` is byte-identical to the codec's
 * output for a project with drum tracks (feature 014; contracts/document-and-session.md §1.4). JVM only because it
 * reads the repository file, as [DemoProjectGoldenFileTest] reads its own; the same text is decoded and encoded again
 * on both platforms by `ProjectDocumentCodecTest`.
 */
class DrumProjectGoldenFileTest {

    @Test
    fun theFixtureMatchesTheCodecOutput() {
        val workingDirectory = System.getProperty("user.dir") ?: "."
        var directory: File? = File(workingDirectory).absoluteFile
        while (directory != null && !File(directory, "specs/014-drum-sequencer").isDirectory) directory = directory.parentFile
        val root = assertNotNull(directory, "repository root not found above $workingDirectory")
        val fixture = File(root, "specs/014-drum-sequencer/fixtures/drum-project.json").readText()
        assertEquals(DrumProjectGolden.TEXT, fixture)
    }
}
