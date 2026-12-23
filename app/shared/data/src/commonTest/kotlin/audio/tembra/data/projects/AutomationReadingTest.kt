package audio.tembra.data.projects

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.MasterAutomation
import audio.tembra.core.automation.MasterVolumeScale
import audio.tembra.core.automation.PanScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.TrackAutomation
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.curve.Bend
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectDocument
import audio.tembra.data.projects.AutomationProjectFixture.curve
import audio.tembra.data.projects.AutomationProjectFixture.point
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Reading a document's automation (feature 015, contracts/document-and-session.md §3): forgiving where the meaning is
 * clear, malformed where a known curve cannot be read at all.
 */
class AutomationReadingTest {

    private val codec = ProjectDocumentCodec()

    private fun decoded(text: String): Project = assertIs<DecodeResult.Decoded>(codec.decode(text)).document.project

    /** A one-track project whose track holds [pan] and whose master holds [master], as the codec writes it. */
    private fun text(pan: AutomationCurve? = null, volume: AutomationCurve? = null, master: AutomationCurve? = null): String {
        val track = DataFixtures.track(1).copy(automation = TrackAutomation(volume = volume, pan = pan).orNull())
        return codec.encode(ProjectDocument(project = DataFixtures.project(tracks = listOf(track)).copy(masterAutomation = MasterAutomation(volume = master).orNull())))
    }

    @Test
    fun noAutomationKeyIsNoCurves() {
        val project = decoded(DemoProjectGolden.TEXT)
        assertNull(project.masterAutomation)
        assertTrue(project.tracks.all { it.automation == null })
        assertTrue(project.tracks.all { track -> track.effects.chain.all { it.automation.isEmpty } })
    }

    @Test
    fun aValueOutsideItsRangeIsHeldToIt() {
        val written = text(pan = curve(true, point(0.0, 20f), point(4.0, 60f)), volume = curve(true, point(0.0, -3f)), master = curve(true, point(0.0, 50f)))
        val read = decoded(written.replace("\"value\": 20.0", "\"value\": -250.0").replace("\"value\": 60.0", "\"value\": 101.0").replace("\"value\": -3.0", "\"value\": 24.0").replace("\"value\": 50.0", "\"value\": -1.0"))
        assertEquals(curve(true, point(0.0, -100f), point(4.0, 100f)), read.tracks[0].automation?.pan)
        assertEquals(curve(true, point(0.0, 6f)), read.tracks[0].automation?.volume)
        assertEquals(curve(true, point(0.0, 0f)), read.masterAutomation?.volume)
        assertTrue(assertNotNull(read.tracks[0].automation?.pan).holds(PanScale))
        assertTrue(assertNotNull(read.tracks[0].automation?.volume).holds(VolumeScale))
        assertTrue(assertNotNull(read.masterAutomation?.volume).holds(MasterVolumeScale))
    }

    @Test
    fun aBendOutsideTheUnitSquareIsHeldToIt() {
        val written = text(pan = curve(true, point(0.0, 20f, Bend(0.25f, 0.75f)), point(4.0, 60f)))
        val read = decoded(written.replace("\"x\": 0.25", "\"x\": -2.0").replace("\"y\": 0.75", "\"y\": 1.5"))
        assertEquals(curve(true, point(0.0, 20f, Bend(0f, 1f)), point(4.0, 60f)), read.tracks[0].automation?.pan)
    }

    @Test
    fun aStraightBendAndABendOnTheLastPointAreNotKept() {
        val written = text(pan = curve(true, point(0.0, 20f, Bend(0.25f, 0.75f)), point(4.0, 60f)))
        val straight = decoded(written.replace("\"x\": 0.25", "\"x\": 0.5").replace("\"y\": 0.75", "\"y\": 0.5"))
        assertEquals(curve(true, point(0.0, 20f), point(4.0, 60f)), straight.tracks[0].automation?.pan)
        val onTheLast = decoded(written.replace("\"value\": 60.0", "\"value\": 60.0,\n              \"bend\": {\n                \"x\": 0.0,\n                \"y\": 1.0\n              }"))
        assertEquals(curve(true, point(0.0, 20f, Bend(0.25f, 0.75f)), point(4.0, 60f)), onTheLast.tracks[0].automation?.pan)
    }

    @Test
    fun aPointThatGoesBackAndAThirdPointAtOnePlaceAreDropped() {
        val written = text(pan = curve(true, point(1.0, 10f), point(2.0, 20f), point(2.0, 30f), point(3.0, 40f), point(5.0, 50f)))
        val back = decoded(written.replace("\"beats\": 3.0", "\"beats\": 1.5"))
        assertEquals(curve(true, point(1.0, 10f), point(2.0, 20f), point(2.0, 30f), point(5.0, 50f)), back.tracks[0].automation?.pan)
        val third = decoded(written.replace("\"beats\": 3.0", "\"beats\": 2.0"))
        assertEquals(curve(true, point(1.0, 10f), point(2.0, 20f), point(2.0, 30f), point(5.0, 50f)), third.tracks[0].automation?.pan)
        val beforeZero = decoded(written.replace("\"beats\": 1.0", "\"beats\": -4.0"))
        assertEquals(Beats0, beforeZero.tracks[0].automation?.pan?.points?.first()?.beats?.value)
    }

    /** Skill review of Phase 2, finding 1: a document can spell a place no number reaches, and the engine would refuse the whole table for it. */
    @Test
    fun aPointAtNoFinitePlaceIsDropped() {
        val written = text(pan = curve(true, point(1.0, 10f), point(2.0, 20f), point(5.0, 50f)))
        val read = decoded(written.replace("\"beats\": 5.0", "\"beats\": 1e999"))
        assertEquals(curve(true, point(1.0, 10f), point(2.0, 20f)), read.tracks[0].automation?.pan)
        assertEquals(true, read.tracks[0].automation?.pan?.holds(PanScale))
    }

    @Test
    fun thePointsAfterTheFourThousandthAreDropped() {
        val long = AutomationCurve(true, List(4_050) { point(it * 0.25, (it % 100).toFloat()) }.toPersistentList())
        val read = assertNotNull(decoded(text(pan = long)).tracks[0].automation?.pan)
        assertEquals(AutomationCurve.MAX_POINTS, read.points.size)
        assertEquals(long.points.subList(0, 4_000), read.points)
    }

    @Test
    fun aKnownCurveWithNoPointIsNoCurve() {
        val written = text(pan = curve(true, point(1.0, 10f)), volume = curve(false, point(2.0, -6f)))
        val emptied = written.replace(Regex("\"points\": \\[\\s+\\{\\s+\"beats\": 1.0,\\s+\"value\": 10.0\\s+\\}\\s+]"), "\"points\": []")
        assertTrue("\"points\": []" in emptied, emptied)
        val automation = assertNotNull(decoded(emptied).tracks[0].automation)
        assertNull(automation.pan)
        assertEquals(curve(false, point(2.0, -6f)), automation.volume)
        assertTrue(automation.kept.isEmpty(), "an empty known curve is not kept as an unknown one")
        // The only curve of a holder: no holder is left.
        val alone = text(pan = curve(true, point(1.0, 10f))).replace(Regex("\"points\": \\[\\s+\\{\\s+\"beats\": 1.0,\\s+\"value\": 10.0\\s+\\}\\s+]"), "\"points\": []")
        assertNull(decoded(alone).tracks[0].automation)
    }

    @Test
    fun ofTwoCurvesForOneSettingTheFirstIsRead() {
        val written = text(pan = curve(true, point(1.0, 10f)))
        val one = Regex("\\{\\s+\"setting\": \"pan\".*?]\\s+\\}", RegexOption.DOT_MATCHES_ALL).find(written)!!.value
        val doubled = written.replace(one, one + ",\n          " + one.replace("\"value\": 10.0", "\"value\": 90.0"))
        val automation = assertNotNull(decoded(doubled).tracks[0].automation)
        assertEquals(curve(true, point(1.0, 10f)), automation.pan)
        assertTrue(automation.kept.isEmpty())
    }

    @Test
    fun aKnownCurveThatCannotBeReadIsMalformed() {
        val written = text(pan = curve(true, point(1.0, 10f), point(2.0, 20f)))
        val broken = mapOf(
            "a point without beats" to written.replace(Regex("\"beats\": 2.0,\\s+"), ""),
            "a point without a value" to written.replace(Regex(",\\s+\"value\": 20.0"), ""),
            "a value that is not a number" to written.replace("\"value\": 20.0", "\"value\": \"loud\""),
            "beats that are not a number" to written.replace("\"beats\": 2.0", "\"beats\": \"late\""),
            "a curve without its switch" to written.replace(Regex("\"on\": true,\\s+\"points\""), "\"points\""),
            "points that are no array" to written.replace(Regex("\"points\": \\[.*?]", RegexOption.DOT_MATCHES_ALL), "\"points\": 4"),
            "a curve that is no object" to written.replace(Regex("\"automation\": \\[.*?\\n        ]", RegexOption.DOT_MATCHES_ALL), "\"automation\": [4]"),
        )
        for ((what, text) in broken) {
            assertTrue(text != written, "$what: the text was not changed")
            assertIs<DecodeResult.Malformed>(codec.decode(text), what)
        }
    }

    @Test
    fun automationThatIsNotAnArrayIsMalformed() {
        val written = text(pan = curve(true, point(1.0, 10f)), master = curve(true, point(0.0, 50f)))
        val track = written.replace(Regex("\"automation\": \\[.*?\\n        ]", RegexOption.DOT_MATCHES_ALL), "\"automation\": { \"pan\": 4 }")
        val master = written.replace(Regex("\"masterAutomation\": \\[.*?\\n    ]", RegexOption.DOT_MATCHES_ALL), "\"masterAutomation\": \"none\"")
        val effect = AutomationProjectGolden.TEXT.replaceFirst(Regex("(\"settings\": \\{[^{}]*(\\{[^{}]*\\}[^{}]*)*\\},\\s+)\"automation\": \\[.*?\\n            ]", RegexOption.DOT_MATCHES_ALL), "$1\"automation\": 4")
        for ((what, text) in mapOf("a track's" to track, "the master's" to master, "an effect's" to effect)) {
            assertTrue(text != written && text != AutomationProjectGolden.TEXT, "$what: the text was not changed")
            assertIs<DecodeResult.Malformed>(codec.decode(text), what)
        }
    }

    @Test
    fun anEffectsCurveIsHeldToItsOwnSettingsRange() {
        val text = AutomationProjectGolden.TEXT.replace("\"value\": 6000.0", "\"value\": 96000.0").replace("\"value\": 8.0\n", "\"value\": 80.0\n")
        val chain = decoded(text).tracks[0].effects.chain
        assertEquals(20_000f, chain[0].automation.curves.getValue(SettingKey("frequency", 2)).points.last().value)
        assertEquals(20f, chain[1].automation.curves.getValue(SettingKey("ratio")).points.last().value)
    }

    private companion object {
        const val Beats0 = 0.0
    }
}
