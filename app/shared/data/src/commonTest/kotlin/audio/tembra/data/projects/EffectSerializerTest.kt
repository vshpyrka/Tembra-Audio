package audio.tembra.data.projects

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSerializer
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.project.ProjectDocument
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * An effect on the wire (feature 013, spec FR-038, FR-068; contracts/effects-session.md "Document and core"): the
 * shape `{id, type, on, settings}`, every type's keys, what a reader forgives and what it keeps as it was read.
 */
class EffectSerializerTest {

    private val codec = ProjectDocumentCodec()
    private val json = codec.json
    private val compact = Json { ignoreUnknownKeys = true }
    private val demo = DemoProject.build(DemoProjectIds.fixed())

    private fun read(text: String): Effect = json.decodeFromString(EffectSerializer, text)

    private fun write(effect: Effect): String = compact.encodeToString(EffectSerializer, effect)

    /** The demo project's document with [chain] as the master's rack, written by hand. */
    private fun documentWithMasterChain(chain: String): String =
        codec.encode(ProjectDocument(project = demo)).replace("\"masterEffects\": {\n      \"on\": true,\n      \"chain\": []\n    }", "\"masterEffects\": { \"on\": true, \"chain\": [ $chain ] }")

    // --- The wire shape ----------------------------------------------------------------------------------------------

    @Test
    fun theWireShapeIsTheContracts() {
        val rack = EffectRack(
            chain = persistentListOf(
                Effect(EffectId("e-1"), settings = CompressorSettings()),
                Effect(EffectId("e-2"), settings = DelaySettings()),
            ),
        )
        assertEquals(
            """
            {
              "on": true,
              "chain": [
                {
                  "id": "e-1",
                  "type": "compressor",
                  "on": true,
                  "settings": {
                    "threshold": -18.0,
                    "ratio": 4.0,
                    "attack": 10.0,
                    "release": 150.0,
                    "knee": 6.0,
                    "makeup": 0.0
                  }
                },
                {
                  "id": "e-2",
                  "type": "delay",
                  "on": true,
                  "settings": {
                    "sync": true,
                    "note": "1/4",
                    "timeMs": 350.0,
                    "feedback": 0.35,
                    "damping": 0.3,
                    "pingPong": false,
                    "mix": 0.3
                  }
                }
              ]
            }
            """.trimIndent(),
            json.encodeToString(EffectRack.serializer(), rack),
        )
    }

    @Test
    fun theTypesOnTheWireAreTheContractsFive() {
        val names = EffectType.entries.map { type -> write(Effect(EffectId("e"), settings = EffectSettings.defaultOf(type))).substringAfter("\"type\":\"").substringBefore("\"") }
        assertEquals(listOf("distortion", "eq", "compressor", "reverb", "delay"), names)
    }

    @Test
    fun aDistortionWritesItsCharacterInLowerCamelCase() {
        val effect = Effect(EffectId("e-1"), on = false, settings = DistortionSettings(character = DistortionCharacter.Tape, drive = 0.2f, toneHz = 12_000f, mix = 0.8f, outputDb = -2f))
        assertEquals(
            """{"id":"e-1","type":"distortion","on":false,"settings":{"character":"tape","drive":0.2,"tone":12000.0,"mix":0.8,"output":-2.0}}""",
            write(effect),
        )
        assertEquals(effect, read(write(effect)))
        assertEquals(listOf("\"tube\"", "\"tape\"", "\"clip\""), DistortionCharacter.entries.map { compact.encodeToString(DistortionCharacter.serializer(), it) })
    }

    @Test
    fun anEqualiserWritesItsFourBands() {
        val effect = Effect(
            EffectId("e-2"),
            settings = EqSettings(
                persistentListOf(
                    EqBand(type = EqBandType.LowCut, frequencyHz = 80f, slope = EqSlope.Db24),
                    EqBand(on = false, type = EqBandType.Bell, frequencyHz = 450f, gainDb = -3f, width = 1.4f),
                    EqBand(type = EqBandType.Notch, frequencyHz = 3200f),
                    EqBand(type = EqBandType.HighShelf, frequencyHz = 10_000f, gainDb = 1.5f),
                ),
            ),
        )
        assertEquals(
            """{"id":"e-2","type":"eq","on":true,"settings":{"bands":[""" +
                """{"on":true,"type":"lowCut","frequency":80.0,"gain":0.0,"width":1.0,"slope":"db24"},""" +
                """{"on":false,"type":"bell","frequency":450.0,"gain":-3.0,"width":1.4,"slope":"db12"},""" +
                """{"on":true,"type":"notch","frequency":3200.0,"gain":0.0,"width":1.0,"slope":"db12"},""" +
                """{"on":true,"type":"highShelf","frequency":10000.0,"gain":1.5,"width":1.0,"slope":"db12"}]}}""",
            write(effect),
        )
        assertEquals(effect, read(write(effect)))
        assertEquals(
            listOf("\"lowCut\"", "\"lowShelf\"", "\"bell\"", "\"notch\"", "\"highShelf\"", "\"highCut\""),
            EqBandType.entries.map { compact.encodeToString(EqBandType.serializer(), it) },
        )
    }

    @Test
    fun aReverbAndACompressorWriteTheirKeys() {
        val reverb = Effect(EffectId("e-4"), settings = ReverbSettings(decaySeconds = 2.4f, preDelayMs = 35f, damping = 0.45f, mix = 0.38f))
        assertEquals("""{"id":"e-4","type":"reverb","on":true,"settings":{"decay":2.4,"preDelay":35.0,"damping":0.45,"mix":0.38}}""", write(reverb))
        assertEquals(reverb, read(write(reverb)))
        val compressor = Effect(EffectId("e-3"), settings = CompressorSettings(thresholdDb = -6f, ratio = 20f, attackMs = 0.5f, releaseMs = 60f, kneeDb = 0f, makeupDb = 0f))
        assertEquals("""{"id":"e-3","type":"compressor","on":true,"settings":{"threshold":-6.0,"ratio":20.0,"attack":0.5,"release":60.0,"knee":0.0,"makeup":0.0}}""", write(compressor))
        assertEquals(compressor, read(write(compressor)))
    }

    @Test
    fun aDelayWritesBothTimesAndTheTenNoteValues() {
        val free = Effect(EffectId("e-5"), settings = DelaySettings(sync = false, note = NoteValue.TripletEighth, timeMs = 110f, feedback = 0f, damping = 0.2f, pingPong = true, mix = 0.35f))
        assertEquals("""{"id":"e-5","type":"delay","on":true,"settings":{"sync":false,"note":"1/8T","timeMs":110.0,"feedback":0.0,"damping":0.2,"pingPong":true,"mix":0.35}}""", write(free))
        assertEquals(free, read(write(free)))
        assertEquals(
            listOf("\"1/2\"", "\"1/4\"", "\"1/8\"", "\"1/16\"", "\"1/4.\"", "\"1/8.\"", "\"1/16.\"", "\"1/4T\"", "\"1/8T\"", "\"1/16T\""),
            NoteValue.entries.map { compact.encodeToString(NoteValue.serializer(), it) },
        )
        for (note in NoteValue.entries) {
            val effect = Effect(EffectId("e"), settings = DelaySettings(note = note))
            assertEquals(effect, read(write(effect)), note.name)
        }
    }

    @Test
    fun theSettingsAreWrittenInFullWhateverTheWritersConfiguration() {
        // Defaults are part of the wire shape: a reader without this version's defaults still gets every value.
        val bare = Json.encodeToString(EffectSerializer, Effect(EffectId("e-1"), settings = ReverbSettings()))
        assertEquals("""{"id":"e-1","type":"reverb","on":true,"settings":{"decay":1.8,"preDelay":20.0,"damping":0.4,"mix":0.25}}""", bare)
    }

    // --- What a reader forgives --------------------------------------------------------------------------------------

    @Test
    fun aMissingSettingsObjectReadsTheDefaults() {
        for (type in EffectType.entries) {
            assertEquals(Effect(EffectId("e-1"), on = false, settings = EffectSettings.defaultOf(type)), read("""{ "id": "e-1", "type": "${type.wire}", "on": false }"""), type.wire)
            assertEquals(EffectSettings.defaultOf(type), read("""{ "id": "e-1", "type": "${type.wire}", "settings": {} }""").settings, type.wire)
            assertEquals(EffectSettings.defaultOf(type), read("""{ "id": "e-1", "type": "${type.wire}", "settings": null }""").settings, type.wire)
        }
    }

    @Test
    fun aMissingSwitchReadsAsOnAndMissingValuesAsTheirDefaults() {
        val effect = read("""{ "id": "e-1", "type": "compressor", "settings": { "ratio": 8.0 } }""")
        assertEquals(Effect(EffectId("e-1"), on = true, settings = CompressorSettings(ratio = 8f)), effect)
        assertEquals(DelaySettings(sync = false), read("""{ "id": "e-2", "type": "delay", "settings": { "sync": false } }""").settings)
    }

    @Test
    fun unknownKeysInsideAKnownEffectAreIgnored() {
        val text = """{ "id": "e-1", "type": "reverb", "on": true, "colour": "plum", "settings": { "decay": 4.5, "shimmer": 0.2, "mix": 0.3, "tail": { "freeze": true } } }"""
        val expected = Effect(EffectId("e-1"), settings = ReverbSettings(decaySeconds = 4.5f, mix = 0.3f))
        assertEquals(expected, read(text))
        // Whatever the reader's own configuration is.
        assertEquals(expected, Json.decodeFromString(EffectSerializer, text))
        val band = """{ "id": "e-2", "type": "eq", "settings": { "bands": [
            { "type": "bell", "frequency": 400.0, "solo": true }, { "type": "bell", "frequency": 800.0 },
            { "type": "bell", "frequency": 1600.0 }, { "type": "bell", "frequency": 3200.0 } ] } }"""
        assertEquals(listOf(400f, 800f, 1600f, 3200f), assertIs<EqSettings>(read(band).settings).bands.map { it.frequencyHz })
    }

    @Test
    fun wholeNumbersReadAsValues() {
        assertEquals(CompressorSettings(thresholdDb = -20f, ratio = 2f), read("""{ "id": "e-1", "type": "compressor", "settings": { "threshold": -20, "ratio": 2 } }""").settings)
    }

    // --- What a reader keeps as it was read (spec FR-038) ------------------------------------------------------------

    @Test
    fun anEffectOfAnUnknownTypeSurvivesARoundTripWithItsObjectUnchanged() {
        val text = """{"id":"e-9","type":"limiter","on":false,"settings":{"ceiling":-0.3,"lookahead":5,"mode":"brickwall","stages":[1,2,{"x":null}]},"vendor":{"build":7}}"""
        val effect = read(text)
        assertEquals(EffectId("e-9"), effect.id)
        assertEquals(false, effect.on)
        assertNull(effect.type)
        val settings = assertIs<UnknownEffectSettings>(effect.settings)
        assertEquals("limiter", settings.wireType)
        assertEquals(compact.parseToJsonElement(text), settings.raw)
        assertEquals(text, write(effect))
        assertEquals(effect, read(write(effect)))
    }

    @Test
    fun anUnknownEffectKeepsItsPlaceInARackThroughTheDocument() {
        val limiter = """{ "id": "e-9", "type": "limiter", "on": true, "settings": { "ceiling": -0.3 } }"""
        val reverb = """{ "id": "e-1", "type": "reverb", "on": true, "settings": { "decay": 2.4 } }"""
        val document = assertIs<DecodeResult.Decoded>(codec.decode(documentWithMasterChain("$reverb, $limiter, ${reverb.replace("e-1", "e-2")}"))).document
        val chain = document.project.masterEffects.chain
        assertEquals(listOf(EffectType.Reverb, null, EffectType.Reverb), chain.map { it.type })
        assertEquals(emptyList(), ProjectValidator.validate(document.project))
        // Saved and opened again, the unknown effect is as it was read.
        val again = assertIs<DecodeResult.Decoded>(codec.decode(codec.encode(document))).document
        assertEquals(document, again)
        assertEquals(compact.parseToJsonElement(limiter), assertIs<UnknownEffectSettings>(again.project.masterEffects.chain[1].settings).raw)
        assertTrue("\"ceiling\": -0.3" in codec.encode(document))
    }

    @Test
    fun aChoiceThisVersionDoesNotKnowKeepsTheEffectAsItWasRead() {
        val fuzz = """{"id":"e-1","type":"distortion","on":true,"settings":{"character":"fuzz","drive":0.5,"tone":8000.0,"mix":1.0,"output":0.0}}"""
        val effect = read(fuzz)
        assertNull(effect.type)
        assertEquals("distortion", assertIs<UnknownEffectSettings>(effect.settings).wireType)
        assertEquals(fuzz, write(effect))
        val dotted = """{"id":"e-2","type":"delay","on":true,"settings":{"sync":true,"note":"1/32"}}"""
        assertEquals(dotted, write(read(dotted)))
        assertIs<UnknownEffectSettings>(read(dotted).settings)
        val tilt = """{"id":"e-3","type":"eq","on":true,"settings":{"bands":[{"type":"tilt","frequency":650.0},{"type":"bell","frequency":800.0},{"type":"bell","frequency":1600.0},{"type":"bell","frequency":3200.0}]}}"""
        assertEquals(tilt, write(read(tilt)))
        assertIs<UnknownEffectSettings>(read(tilt).settings)
    }

    @Test
    fun settingsThisVersionCannotReadKeepTheEffectAsItWasRead() {
        val texts = listOf(
            """{"id":"e-1","type":"compressor","on":true,"settings":{"ratio":"four"}}""",
            """{"id":"e-1","type":"reverb","on":true,"settings":[1.8,20.0]}""",
            """{"id":"e-1","type":"delay","on":true,"settings":"slapback"}""",
            """{"id":"e-1","type":"eq","on":true,"settings":{"bands":[{"frequency":400.0}]}}""",
        )
        for (text in texts) {
            val effect = read(text)
            assertIs<UnknownEffectSettings>(effect.settings, text)
            assertEquals(text, write(effect))
        }
    }

    @Test
    fun anEffectWithoutAnIdOrATypeIsRefused() {
        assertFailsWith<SerializationException> { read("""{ "type": "reverb" }""") }
        assertFailsWith<SerializationException> { read("""{ "id": "e-1" }""") }
        assertFailsWith<SerializationException> { read("""{ "id": 7, "type": "reverb" }""") }
        assertFailsWith<SerializationException> { read("""{ "id": "e-1", "type": "reverb", "on": "yes" }""") }
        assertFailsWith<SerializationException> { read("""[ "e-1", "reverb" ]""") }
        assertIs<DecodeResult.Malformed>(codec.decode(documentWithMasterChain("""{ "type": "reverb" }""")))
    }

    // --- Ranges are the validator's (contracts/effects-session.md "No value throws") ---------------------------------

    @Test
    fun anOutOfRangeValueMakesTheDocumentInvalidNeverMalformed() {
        val loud = """{ "id": "e-1", "type": "compressor", "on": true, "settings": { "threshold": 5.0, "ratio": 40.0 } }"""
        assertEquals(
            DecodeResult.Invalid(
                listOf(
                    ValidationFailure.EffectSettingOutOfRange(EffectId("e-1"), "threshold", 5f),
                    ValidationFailure.EffectSettingOutOfRange(EffectId("e-1"), "ratio", 40f),
                ),
            ),
            codec.decode(documentWithMasterChain(loud)),
        )
        // The value itself is read as it stands; nothing clamps or throws on the way in.
        assertEquals(CompressorSettings(thresholdDb = 5f, ratio = 40f), read(loud).settings)
        val endless = """{ "id": "e-2", "type": "delay", "settings": { "feedback": 1.5 } }"""
        assertEquals(DecodeResult.Invalid(listOf(ValidationFailure.EffectSettingOutOfRange(EffectId("e-2"), "feedback", 1.5f))), codec.decode(documentWithMasterChain(endless)))
    }

    @Test
    fun anEqualiserWithThreeBandsANinthEffectAndATwiceUsedIdAreInvalidWithTheirReasons() {
        val threeBands = """{ "id": "e-1", "type": "eq", "settings": { "bands": [
            { "type": "bell", "frequency": 400.0 }, { "type": "bell", "frequency": 800.0 }, { "type": "bell", "frequency": 1600.0 } ] } }"""
        assertEquals(DecodeResult.Invalid(listOf(ValidationFailure.EqBandCount(EffectId("e-1"), 3))), codec.decode(documentWithMasterChain(threeBands)))
        val nine = (1..9).joinToString(", ") { """{ "id": "e-$it", "type": "reverb" }""" }
        assertEquals(
            DecodeResult.Invalid(listOf(ValidationFailure.RackTooLong(RackTarget.Master, 9))),
            codec.decode(documentWithMasterChain(nine)),
        )
        val twice = """{ "id": "e-1", "type": "reverb" }, { "id": "e-1", "type": "delay" }"""
        assertEquals(DecodeResult.Invalid(listOf(ValidationFailure.DuplicateId("e-1"))), codec.decode(documentWithMasterChain(twice)))
    }

    @Test
    fun everyPresetRoundTripsThroughTheDocument() {
        val presets = EffectType.entries.flatMap { EffectPresets.of(it) }
        for (group in presets.chunked(EffectRack.MAX)) {
            val rack = EffectRack(chain = group.mapIndexed { n, preset -> Effect(EffectId("e-$n"), settings = preset.settings) }.toPersistentList())
            val project = demo.copy(masterEffects = rack)
            assertEquals(project, assertIs<DecodeResult.Decoded>(codec.decode(codec.encode(ProjectDocument(project = project)))).document.project)
        }
    }
}
