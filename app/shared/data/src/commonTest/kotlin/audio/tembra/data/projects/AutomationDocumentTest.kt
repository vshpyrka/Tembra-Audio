package audio.tembra.data.projects

import audio.tembra.core.automation.EffectAutomation
import audio.tembra.core.automation.MasterAutomation
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.TrackAutomation
import audio.tembra.core.curve.Bend
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectDocument
import audio.tembra.data.projects.AutomationProjectFixture.curve
import audio.tembra.data.projects.AutomationProjectFixture.later
import audio.tembra.data.projects.AutomationProjectFixture.point
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The wire form of automation and the version rule (feature 015, contracts/document-and-session.md §1, §2 and §4): key
 * for key as the contract writes it, and the lowest version that holds the content.
 */
class AutomationDocumentTest {

    private val codec = ProjectDocumentCodec()
    private val demo = DemoProject.build(DemoProjectIds.fixed())
    private val drumProject = DrumProjectFixture.build()
    private val automated = AutomationProjectFixture.build()

    private fun text(project: Project): String = codec.encode(ProjectDocument(project = project))

    private fun decoded(text: String): ProjectDocument = assertIs<DecodeResult.Decoded>(codec.decode(text)).document

    /** [lines] as the document writes them [depth] levels deep. */
    private fun block(depth: Int, lines: String): String = lines.trimIndent().prependIndent("  ".repeat(depth))

    /** A project of one track named "Vocal", as the contract's example. */
    private fun oneTrack(automation: TrackAutomation?, effects: EffectRack = EffectRack.Empty): Project =
        DataFixtures.project(tracks = listOf(DataFixtures.track(1, name = "Vocal").copy(automation = automation, effects = effects)))

    // --- §1: the wire form ----------------------------------------------------------------------------------------------

    @Test
    fun aTracksCurvesAreWrittenAsTheContractWritesThem() {
        val project = oneTrack(
            TrackAutomation(
                volume = curve(true, point(0.0, Float.NEGATIVE_INFINITY), point(8.0, 0f), point(32.0, 0f), point(32.0, -6f)),
                kept = persistentListOf(later("width")),
            ),
        )
        val expected = block(
            4,
            """
            "automation": [
              {
                "setting": "volume",
                "on": true,
                "points": [
                  {
                    "beats": 0.0,
                    "value": -Infinity
                  },
                  {
                    "beats": 8.0,
                    "value": 0.0
                  },
                  {
                    "beats": 32.0,
                    "value": 0.0
                  },
                  {
                    "beats": 32.0,
                    "value": -6.0
                  }
                ]
              },
              {
                "setting": "width",
                "on": false,
                "points": [
                  {
                    "beats": 4.0,
                    "value": 0.25
                  }
                ]
              }
            ]
            """,
        )
        val written = text(project)
        assertTrue(expected in written, written)
        assertTrue("$expected\n      }\n    ]," in written, "automation is a track's last key:\n$written")
        assertEquals(project, decoded(written).project)
    }

    @Test
    fun anEffectsCurveCarriesItsBandAndItsBendAndFollowsTheSettings() {
        val eq = Effect(
            EffectId("fx-1"),
            settings = EqSettings.Default,
            automation = EffectAutomation(curves = persistentMapOf(SettingKey("frequency", 2) to curve(true, point(16.0, 400f, Bend(0.5f, 0.1f)), point(24.0, 6000f)))),
        )
        val project = oneTrack(automation = null, effects = EffectRack(chain = persistentListOf(eq)))
        val expected = block(
            7,
            """
            },
            "automation": [
              {
                "setting": "frequency",
                "band": 2,
                "on": true,
                "points": [
                  {
                    "beats": 16.0,
                    "value": 400.0,
                    "bend": {
                      "x": 0.5,
                      "y": 0.1
                    }
                  },
                  {
                    "beats": 24.0,
                    "value": 6000.0
                  }
                ]
              }
            ]
            """,
        )
        val written = text(project)
        assertTrue(expected in written, written)
        assertEquals(project, decoded(written).project)
    }

    @Test
    fun aTracksCurvesAreVolumeThenPanThenTheKeptOnes() {
        val settings = Regex("\"setting\": \"([a-zA-Z]+)\"")
        val project = oneTrack(TrackAutomation(volume = curve(true, point(0.0, 0f)), pan = curve(true, point(0.0, 0f)), kept = persistentListOf(later("width"), later("air"))))
        assertEquals(listOf("volume", "pan", "width", "air"), settings.findAll(text(project)).map { it.groupValues[1] }.toList())
    }

    @Test
    fun anEffectsCurvesAreWrittenInTheOrderOfItsSettingsWhateverTheOrderHeld() {
        for (type in EffectType.entries) {
            val keys = EffectSettings.settingsOf(type).map { SettingKey.of(it) }
            val curves = keys.reversed().associateWith { key -> curve(true, point(0.0, checkNotNull(key.settingOf(type)).default)) }
            val effect = Effect(EffectId("fx-1"), settings = EffectSettings.defaultOf(type), automation = EffectAutomation(curves.toPersistentMap(), persistentListOf(later("later"))))
            val project = oneTrack(automation = null, effects = EffectRack(chain = persistentListOf(effect)))
            val written = text(project)
            val read = Regex("\"setting\": \"([a-zA-Z]+)\"(?:,\\s+\"band\": (\\d))?").findAll(written).map { SettingKey(it.groupValues[1], it.groupValues[2].toIntOrNull()) }.toList()
            assertEquals(keys + SettingKey("later"), read, "$type")
            assertEquals(project, decoded(written).project, "$type")
        }
    }

    @Test
    fun theMastersCurvesFollowItsEffects() {
        val project = DataFixtures.project().copy(masterAutomation = MasterAutomation(volume = curve(false, point(4.0, 64.5f))))
        val expected = block(
            2,
            """
            "masterEffects": {
              "on": true,
              "chain": []
            },
            "masterAutomation": [
              {
                "setting": "volume",
                "on": false,
                "points": [
                  {
                    "beats": 4.0,
                    "value": 64.5
                  }
                ]
              }
            ]
            """,
        ) + "\n  }\n}\n"
        val written = text(project)
        assertTrue(written.endsWith(expected), written)
        assertEquals(project, decoded(written).project)
    }

    @Test
    fun anEmptyHolderIsNotWrittenAtAll() {
        for (project in listOf(demo, drumProject)) {
            val written = text(project)
            assertFalse("utomation\"" in written, "a project without automation wrote an automation key")
        }
        assertEquals(DemoProjectGolden.TEXT, text(demo))
        assertEquals(DrumProjectGolden.TEXT, text(drumProject))
        assertFalse("[]" in text(automated).replace("\"clips\": []", "").replace("\"chain\": []", "").replace("\"patternClips\": []", ""), "an empty array of curves was written")
    }

    @Test
    fun anAutomationKeyThatHoldsNothingReadsAsNoHolder() {
        val written = text(oneTrack(TrackAutomation(volume = curve(true, point(0.0, 0f)))))
        val emptied = written.replace(Regex("\"automation\": \\[.*?\\n        ]", RegexOption.DOT_MATCHES_ALL), "\"automation\": []")
        assertTrue("\"automation\": []" in emptied, emptied)
        val track = decoded(emptied).project.tracks[0]
        assertNull(track.automation, "an empty holder was kept")
        val withNull = written.replace(Regex("\"automation\": \\[.*?\\n        ]", RegexOption.DOT_MATCHES_ALL), "\"automation\": null")
        assertNull(decoded(withNull).project.tracks[0].automation)
    }

    // --- §4: the golden text --------------------------------------------------------------------------------------------

    @Test
    fun theAutomationDocumentMatchesItsGoldenTextAndReadsBackToIt() {
        assertEquals(AutomationProjectGolden.TEXT, text(automated))
        assertEquals(automated, decoded(AutomationProjectGolden.TEXT).project)
        assertEquals(AutomationProjectGolden.TEXT, codec.encode(decoded(AutomationProjectGolden.TEXT)))
    }

    // --- §2: the version ------------------------------------------------------------------------------------------------

    @Test
    fun theVersionWrittenFollowsTheContent() {
        assertEquals(3, ProjectDocument.CURRENT_VERSION)
        assertTrue(text(demo).startsWith("{\n  \"formatVersion\": 1,\n"))
        assertTrue(text(drumProject).startsWith("{\n  \"formatVersion\": 2,\n"))
        assertTrue(text(automated).startsWith("{\n  \"formatVersion\": 3,\n"))
        val curve = curve(true, point(0.0, 0f))
        val eq = Effect(EffectId("fx-1"), settings = EqSettings.Default)
        val holders: Map<String, Project> = mapOf(
            "a track's curve" to oneTrack(TrackAutomation(pan = curve)),
            "a track's kept object" to oneTrack(TrackAutomation(kept = persistentListOf(later("width")))),
            "the master's curve" to demo.copy(masterAutomation = MasterAutomation(volume = curve(true, point(0.0, 80f)))),
            "the master's kept object" to demo.copy(masterAutomation = MasterAutomation(kept = persistentListOf(later("width")))),
            "an effect's curve" to oneTrack(null, EffectRack(chain = persistentListOf(eq.copy(automation = EffectAutomation(persistentMapOf(SettingKey("gain", 1) to curve)))))),
            "an effect's kept object" to oneTrack(null, EffectRack(chain = persistentListOf(eq.copy(automation = EffectAutomation(kept = persistentListOf(later("air"))))))),
            "a master effect's curve" to demo.copy(masterEffects = EffectRack(chain = persistentListOf(eq.copy(automation = EffectAutomation(persistentMapOf(SettingKey("gain", 1) to curve)))))),
            "a drum track's curve" to drumProject.copy(tracks = drumProject.tracks.map { it.copy(automation = TrackAutomation(volume = curve)) }.toPersistentList()),
        )
        for ((what, project) in holders) {
            val written = text(project)
            assertTrue(written.startsWith("{\n  \"formatVersion\": 3,\n"), "$what: ${written.take(30)}")
            assertEquals(written, codec.encode(ProjectDocument(formatVersion = 1, project = project)), "$what: the document's own number is not what is written")
            assertEquals(project, decoded(written).project, what)
        }
    }

    @Test
    fun aProjectWhoseLastCurveIsGoneIsWrittenAtItsLowerVersionAgain() {
        val before = text(drumProject)
        val with = drumProject.copy(masterAutomation = MasterAutomation(volume = curve(true, point(0.0, 80f))))
        assertTrue(text(with).startsWith("{\n  \"formatVersion\": 3,\n"))
        assertEquals(before, text(with.copy(masterAutomation = null)))
    }

    @Test
    fun aVersionTwoDocumentOpens() {
        val document = decoded(DrumProjectGolden.TEXT)
        assertEquals(drumProject, document.project)
        assertEquals(ProjectDocument.CURRENT_VERSION, document.formatVersion)
        assertEquals(demo, decoded(DemoProjectGolden.TEXT).project)
    }

    @Test
    fun aVersionFourDocumentIsTooNew() {
        val later = AutomationProjectGolden.TEXT.replace("\"formatVersion\": 3", "\"formatVersion\": 4")
        assertEquals(DocumentTooNew(4), codec.decode(later))
    }

    @Test
    fun aVersionThreeDocumentIsTooNewForTheVersionBeforeAutomation() {
        val before = ProjectDocumentCodec(currentVersion = 2)
        assertEquals(DocumentTooNew(3), before.decode(AutomationProjectGolden.TEXT))
        // It still opens what it could always open, and a project whose curves are gone.
        assertEquals(drumProject, assertIs<DecodeResult.Decoded>(before.decode(DrumProjectGolden.TEXT)).document.project)
        val without = automated.copy(
            masterAutomation = null,
            masterEffects = EffectRack.Empty,
            tracks = automated.tracks.map { it.copy(automation = null, effects = EffectRack.Empty) }.toPersistentList(),
        )
        assertIs<DecodeResult.Decoded>(before.decode(text(without)))
    }
}
