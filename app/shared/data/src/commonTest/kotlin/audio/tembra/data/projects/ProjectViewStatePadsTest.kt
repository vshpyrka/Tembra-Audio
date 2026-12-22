package audio.tembra.data.projects

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.GridSize
import audio.tembra.core.project.ZoomLevel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The sequencer's part of `view.json` (feature 014; data-model §7; contracts/document-and-session.md §5). */
class ProjectViewStatePadsTest {

    private val json = ProjectDocumentCodec().json

    private fun read(text: String): ProjectViewState = json.decodeFromString(ProjectViewState.serializer(), text)

    @Test
    fun thePadsObjectRoundTripsInItsWireForm() {
        val state = ProjectViewState(
            zoom = ZoomLevel(24.0),
            grid = GridSize.Eighth,
            pads = PadsViewState(pattern = ClipId("pattern-2"), sound = DrumSound.OpenHat, bar = 3, loop = false, follow = true),
        )
        val text = json.encodeToString(ProjectViewState.serializer(), state)
        assertEquals(state, read(text))
        val pads = json.parseToJsonElement(text).jsonObject.getValue("pads").jsonObject
        assertEquals(listOf("pattern", "sound", "bar", "loop", "follow"), pads.keys.toList())
        assertEquals("\"openHat\"", pads.getValue("sound").toString())
        assertEquals("\"pattern-2\"", pads.getValue("pattern").toString())
    }

    @Test
    fun aMissingObjectIsTheDefaults() {
        val pads = read("{}").pads
        assertEquals(PadsViewState(), pads)
        assertNull(pads.pattern)
        assertEquals(DrumSound.Kick, pads.sound)
        assertEquals(0, pads.bar)
        assertTrue(pads.loop)
        assertFalse(pads.follow)
        // No pattern on show yet: the key is left out, as every null of the document is.
        val written = json.parseToJsonElement(json.encodeToString(ProjectViewState.serializer(), ProjectViewState())).jsonObject.getValue("pads").jsonObject
        assertEquals(listOf("sound", "bar", "loop", "follow"), written.keys.toList())
    }

    @Test
    fun aViewFileFromBeforeTheSequencerStillReadsItsZoomAndGrid() {
        val now = json.parseToJsonElement(json.encodeToString(ProjectViewState.serializer(), ProjectViewState(zoom = ZoomLevel(12.5), grid = GridSize.Bar))).jsonObject
        val before = JsonObject(now - "pads").toString()
        assertFalse("pads" in before)
        assertEquals(ProjectViewState(zoom = ZoomLevel(12.5), grid = GridSize.Bar), read(before))
    }

    @Test
    fun aSoundThisVersionDoesNotKnowReadsAsTheKickAndTheRestIsKept() {
        val state = read("""{ "pads": { "pattern": "pattern-9", "sound": "cowbell", "bar": 1, "loop": false, "follow": true, "mode": "level" } }""")
        assertEquals(PadsViewState(pattern = ClipId("pattern-9"), sound = DrumSound.Kick, bar = 1, loop = false, follow = true), state.pads)
    }
}
