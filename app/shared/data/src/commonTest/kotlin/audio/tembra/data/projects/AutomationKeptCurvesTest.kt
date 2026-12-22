package audio.tembra.data.projects

import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectDocument
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.SetMuted
import audio.tembra.data.projects.AutomationProjectFixture.later
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Curves of settings this version does not know (feature 015, contracts/document-and-session.md §1 and §4; research
 * R5): on a track, on the master and inside a known effect they survive open, an edit of something else, save and
 * reopen byte for byte, written after the known curves in the order read; an effect of an unknown type keeps its
 * `automation` with the rest of its object.
 */
class AutomationKeptCurvesTest {

    private val codec = ProjectDocumentCodec()
    private val fixture = AutomationProjectFixture.build()

    private fun decoded(text: String): Project = assertIs<DecodeResult.Decoded>(codec.decode(text)).document.project

    private fun text(project: Project): String = codec.encode(ProjectDocument(project = project))

    @Test
    fun keptCurvesSurviveOpenAnEditOfSomethingElseSaveAndReopenByteForByte() {
        val opened = decoded(AutomationProjectGolden.TEXT)
        val vocal = opened.tracks[0]
        assertEquals(listOf(later("width")), assertNotNull(vocal.automation).kept)
        assertEquals(listOf(later("width"), later("tilt", on = true)), assertNotNull(opened.masterAutomation).kept)
        assertEquals(listOf(later("shimmer", band = 1)), opened.masterEffects.chain[0].automation.kept)

        val edited = assertIs<EditResult.Applied>(ProjectEditor.apply(opened, SetMuted(vocal.id, true))).project
        val saved = text(edited)
        assertEquals(AutomationProjectGolden.TEXT.replaceFirst("\"muted\": false", "\"muted\": true"), saved)
        assertEquals(edited, decoded(saved))
        assertEquals(saved, text(decoded(saved)))
    }

    @Test
    fun keptCurvesAreWrittenAfterTheKnownOnesInTheOrderRead() {
        // The document holds the unknown curves first: what is written sorts the known ones before them.
        fun reordered(array: JsonArray): JsonArray = JsonArray(array.reversed())
        val root = codec.json.parseToJsonElement(AutomationProjectGolden.TEXT).jsonObject
        val project = root.getValue("project").jsonObject
        val master = project.getValue("masterAutomation").jsonArray
        assertEquals(listOf("volume", "width", "tilt"), master.map { it.jsonObject.getValue("setting").toString().trim('"') })
        val shuffled = JsonObject(root + ("project" to JsonObject(project + ("masterAutomation" to reordered(master)))))
        val read = decoded(codec.json.encodeToString(JsonObject.serializer(), shuffled))
        assertEquals(listOf(later("tilt", on = true), later("width")), assertNotNull(read.masterAutomation).kept, "the order read")
        assertEquals(fixture.masterAutomation?.volume, read.masterAutomation?.volume)
        val written = codec.json.parseToJsonElement(text(read)).jsonObject.getValue("project").jsonObject.getValue("masterAutomation").jsonArray
        assertEquals(listOf("volume", "tilt", "width"), written.map { it.jsonObject.getValue("setting").toString().trim('"') })
    }

    @Test
    fun aSettingAnotherHolderKnowsIsStillUnknownHere() {
        // "pan" on the master, "volume" with a band on a track, a known knob with the wrong band on an effect.
        val text = AutomationProjectGolden.TEXT
            .replace("\"setting\": \"tilt\"", "\"setting\": \"pan\"")
            .replace("\"setting\": \"width\"", "\"setting\": \"volume\",\n          \"band\": 0")
            .replace("\"setting\": \"shimmer\"", "\"setting\": \"mix\"")
        val read = decoded(text)
        assertEquals(listOf("volume", "pan"), assertNotNull(read.masterAutomation).kept.map { it.getValue("setting").toString().trim('"') })
        assertEquals(fixture.masterAutomation?.volume, read.masterAutomation?.volume)
        assertEquals(1, assertNotNull(read.tracks[0].automation).kept.size)
        assertEquals(fixture.tracks[0].automation?.volume, read.tracks[0].automation?.volume)
        val reverb = read.masterEffects.chain[0].automation
        assertEquals(setOf(SettingKey("mix")), reverb.curves.keys)
        assertEquals(1, reverb.kept.size, "a reverb's mix has no band: the object with one is kept")
    }

    @Test
    fun anEffectOfAnUnknownTypeKeepsItsAutomation() {
        val opened = decoded(AutomationProjectGolden.TEXT)
        val unknown = opened.tracks[0].effects.chain[2]
        val settings = assertIs<UnknownEffectSettings>(unknown.settings)
        assertEquals(AutomationProjectFixture.laterEffect, settings.raw)
        assertTrue(unknown.automation.isEmpty, "nothing of an unknown effect is read")
        assertTrue("\"setting\": \"amount\"" in text(opened))
    }
}
