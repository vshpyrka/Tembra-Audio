package audio.tembra.data.projects

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.curve.Bend
import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.Drums
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.SoundSetting
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.AudioAsset
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.AudioFormat
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Clip
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.ClipTemplate
import audio.tembra.core.project.CountIn
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.InstrumentLabel
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectDocument
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.RecordTake
import audio.tembra.core.project.Track
import audio.tembra.core.project.TrackId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The project document contract (contracts/project-document.md): round trips, golden text, evolution rules. */
class ProjectDocumentCodecTest {

    private val codec = ProjectDocumentCodec()
    private val demo = DemoProject.build(DemoProjectIds.fixed())
    private val drumProject = DrumProjectFixture.build()
    private val pathLike = Regex("""(/[A-Za-z0-9_.\-]+){2,}|file:|content:|[A-Za-z]:\\""")

    private fun decoded(text: String): ProjectDocument = assertIs<DecodeResult.Decoded>(codec.decode(text)).document

    @Test
    fun theDemoProjectRoundTrips() {
        val document = ProjectDocument(project = demo)
        assertEquals(document, decoded(codec.encode(document)))
    }

    @Test
    fun aThirtyTwoTrackProjectRoundTrips() {
        val document = ProjectDocument(project = DataFixtures.manyTracks(32))
        assertEquals(document, decoded(codec.encode(document)))
    }

    @Test
    fun theDemoDocumentMatchesTheGoldenText() {
        assertEquals(DemoProjectGolden.TEXT, codec.encode(ProjectDocument(project = demo)))
    }

    @Test
    fun unknownKeysAreIgnoredAtEveryLevel() {
        val text = codec.encode(ProjectDocument(project = demo))
            .replace("\"formatVersion\": 1,", "\"formatVersion\": 1,\n  \"grid\": \"sixteenth\",\n  \"zoom\": 12.5,")
            .replace("\"name\": \"Demo project\",", "\"name\": \"Demo project\",\n    \"cloud\": { \"synced\": true },")
            .replace("\"muted\": false,", "\"muted\": false,\n        \"pan\": 0.0,")
            .replace("\"offsetFrames\": 0,", "\"offsetFrames\": 0,\n            \"fadeIn\": 12,")
        assertEquals(demo, decoded(text).project)
    }

    @Test
    fun aNewerDocumentIsRefusedAsTooNew() {
        val newer = ProjectDocument.CURRENT_VERSION + 1
        val text = codec.encode(ProjectDocument(project = demo)).replace("\"formatVersion\": 1", "\"formatVersion\": $newer")
        assertEquals(DocumentTooNew(newer), codec.decode(text))
    }

    @Test
    fun silenceGainAndFullPrecisionBeatsRoundTrip() {
        val odd = Beats(0.1 + 0.2)
        val project = DataFixtures.project(
            tracks = listOf(DataFixtures.track(1, DataFixtures.clip(1, AudioAssetId("c".repeat(64)), start = odd.value), gainDb = GainDb.Silence)),
            assets = mapOf(AudioAssetId("c".repeat(64)) to DataFixtures.stereoAsset()),
        )
        val text = codec.encode(ProjectDocument(project = project))
        assertTrue("\"gainDb\": -Infinity" in text, text)
        val back = decoded(text).project
        assertEquals(GainDb.Silence, back.tracks[0].gainDb)
        assertEquals(odd, back.tracks[0].clips[0].startBeats)
    }

    @Test
    fun theSerialisedTextCarriesNoPath() {
        val text = codec.encode(ProjectDocument(project = demo))
        assertNull(pathLike.find(text), "a path-like token appeared in the document")
    }

    @Test
    fun fieldOrderIsTheContractsWireOrder() {
        assertEquals(listOf("formatVersion", "project"), ProjectDocument.serializer().descriptor.names())
        assertEquals(
            listOf("id", "name", "description", "key", "tempo", "timeSignature", "masterVolume", "metronomeOn", "assets", "tracks", "countIn", "masterEffects", "masterAutomation"),
            Project.serializer().descriptor.names(),
        )
        assertEquals(listOf("id", "name", "label", "colorIndex", "gainDb", "muted", "soloed", "clips", "pan", "effects", "drums", "automation"), Track.serializer().descriptor.names())
        // Feature 014: a drum track's drums, a sound's settings, a pattern clip and its pattern (contracts/document-and-session.md §1.1).
        assertEquals(listOf("kit", "swing", "sounds", "patternClips"), Drums.serializer().descriptor.names())
        assertEquals(listOf("gainDb", "muted", "soloed"), SoundSetting.serializer().descriptor.names())
        assertEquals(listOf("id", "startBeats", "lengthBeats", "offsetBars", "name", "pattern"), PatternClip.serializer().descriptor.names())
        assertEquals(listOf("bars", "rows"), Pattern.serializer().descriptor.names())
        // Feature 013: the rack, an effect and each type's settings, in the wire order of contracts/effects-session.md.
        assertEquals(listOf("on", "chain"), EffectRack.serializer().descriptor.names())
        assertEquals(listOf("id", "type", "on", "settings", "automation"), Effect.serializer().descriptor.names())
        // Feature 015: a curve and a point (contracts/document-and-session.md §1); "setting" and "band" come before them.
        assertEquals(listOf("on", "points"), AutomationCurve.serializer().descriptor.names())
        assertEquals(listOf("beats", "value", "bend"), AutomationPoint.serializer().descriptor.names())
        assertEquals(listOf("x", "y"), Bend.serializer().descriptor.names())
        assertEquals(listOf("character", "drive", "tone", "mix", "output"), DistortionSettings.serializer().descriptor.names())
        assertEquals(listOf("bands"), EqSettings.serializer().descriptor.names())
        assertEquals(listOf("on", "type", "frequency", "gain", "width", "slope"), EqBand.serializer().descriptor.names())
        assertEquals(listOf("threshold", "ratio", "attack", "release", "knee", "makeup"), CompressorSettings.serializer().descriptor.names())
        assertEquals(listOf("decay", "preDelay", "damping", "mix"), ReverbSettings.serializer().descriptor.names())
        assertEquals(listOf("sync", "note", "timeMs", "feedback", "damping", "pingPong", "mix"), DelaySettings.serializer().descriptor.names())
        assertEquals(listOf("id", "assetId", "startBeats", "offsetFrames", "lengthFrames", "name", "tempo", "followsTempo"), Clip.serializer().descriptor.names())
        assertEquals(listOf("fileName", "format", "channels", "sampleRate", "frames", "byteSize"), AudioAsset.serializer().descriptor.names())
    }

    @Test
    fun unknownEnumValuesMapToTheDocumentedFallbacks() {
        val text = codec.encode(ProjectDocument(project = demo))
            .replace("\"label\": \"drums\"", "\"label\": \"theremin\"")
            .replace("\"key\": \"Dmin\"", "\"key\": \"Dbmin\"")
            .replace("\"fileName\": \"pad.wav\",\n        \"format\": \"wav\"", "\"fileName\": \"pad.wav\",\n        \"format\": \"opus\"")
            .replace("\"countIn\": \"ONE_BAR\"", "\"countIn\": \"THREE_BARS\"")
        val project = decoded(text).project
        assertEquals(InstrumentLabel.Other, project.tracks[0].label)
        assertNull(project.key)
        assertEquals(CountIn.ONE_BAR, project.countIn)
        val pad = project.assets.getValue(DemoProject.BUNDLED_ASSET_IDS.getValue("pad"))
        assertNull(pad.format)
        assertFalse(pad.isAvailable)
    }

    @Test
    fun aFeatureNineDocumentWithoutCountInReadsAsOneBar() {
        val text = codec.encode(ProjectDocument(project = demo)).replace(",\n    \"countIn\": \"ONE_BAR\"", "")
        assertFalse("countIn" in text, text)
        assertEquals(demo, decoded(text).project)
        assertEquals(CountIn.ONE_BAR, decoded(text).project.countIn)
    }

    /** Feature 012 (spec FR-006): a document from before the mixer has no `pan` key and opens with every track centred. */
    @Test
    fun oldDocumentReadsCentred() {
        val text = codec.encode(ProjectDocument(project = demo)).replace(",\n        \"pan\": 0", "")
        assertFalse("pan" in text, text)
        val project = decoded(text).project
        assertEquals(demo, project)
        assertTrue(project.tracks.all { it.pan == Pan.Centre })
    }

    @Test
    fun aPannedTrackRoundTripsAsTheBareInteger() {
        val panned = demo.copy(tracks = demo.tracks.mapIndexed { index, track -> if (index == 1) track.copy(pan = Pan(-35)) else track }.toPersistentList())
        val text = codec.encode(ProjectDocument(project = panned))
        assertTrue("\"pan\": -35" in text, text)
        assertEquals(3, text.split("\"pan\": 0").size - 1)  // the other three tracks stay centred and still write the default
        val back = decoded(text).project
        assertEquals(Pan(-35), back.tracks[1].pan)
        assertEquals(Pan.Centre, back.tracks[0].pan)
        assertEquals(panned, back)
    }

    @Test
    fun aProjectWithARecordedTakeRoundTripsByContentIdWithoutAPath() {
        val loopId = AudioAssetId("c".repeat(64))
        val takeId = DataFixtures.assetId(byteArrayOf(1, 2, 3))
        val takeAsset = AudioAsset(fileName = "Take 1.wav", format = AudioFormat.Wav, channels = 1, sampleRate = 48000, frames = 96_000, byteSize = 288_044)
        val base = DataFixtures.project(tracks = listOf(DataFixtures.track(1, DataFixtures.clip(1, loopId))), assets = mapOf(loopId to DataFixtures.stereoAsset()))
        val edit = RecordTake(
            trackId = TrackId("track-1"),
            assetId = takeId,
            asset = takeAsset,
            clipId = ClipId("take-1"),
            clip = ClipTemplate(assetId = takeId, name = "Take 1", offsetFrames = 0, lengthFrames = 96_000),
            startBeats = Beats(16.0),
        )
        val recorded = assertIs<EditResult.Applied>(ProjectEditor.apply(base, edit)).project
        val document = ProjectDocument(project = recorded.copy(countIn = CountIn.TWO_BARS))
        val text = codec.encode(document)
        assertTrue("\"${takeId.sha256}\": {" in text, text)
        assertTrue("\"countIn\": \"TWO_BARS\"" in text, text)
        assertNull(pathLike.find(text), "a path-like token appeared in the document")
        val back = decoded(text)
        assertEquals(document, back)
        assertEquals(listOf(ClipId("clip-1"), ClipId("take-1"), ClipId("take-1-after-clip-1")), back.project.tracks[0].clips.map { it.id })
        assertEquals("Take 1", back.project.tracks[0].clips[1].name)
        assertEquals(takeAsset, back.project.assets[takeId])
    }

    @Test
    fun anUnknownFormatIsWrittenWithoutItsKeyAndReadsBackUnknown() {
        val padId = DemoProject.BUNDLED_ASSET_IDS.getValue("pad")
        val project = demo.copy(assets = demo.assets.putting(padId, demo.assets.getValue(padId).copy(format = null)))
        val text = codec.encode(ProjectDocument(project = project))
        assertTrue("\"fileName\": \"pad.wav\",\n        \"channels\":" in text, "the null format was written")
        assertEquals(project, decoded(text).project)
    }

    @Test
    fun malformedTextAndMissingVersionAreMalformed() {
        assertIs<DecodeResult.Malformed>(codec.decode("not json"))
        assertIs<DecodeResult.Malformed>(codec.decode("{ \"project\": {} }"))
        assertIs<DecodeResult.Malformed>(codec.decode("[]"))
    }

    @Test
    fun tempoAndSignatureOutOfRangeAreNamedValidationFailures() {
        val base = codec.encode(ProjectDocument(project = demo))
        assertEquals(DecodeResult.Invalid(listOf(ValidationFailure.TempoOutOfRange(300))), codec.decode(base.replaceFirst("\"tempo\": 124", "\"tempo\": 300")))
        assertEquals(DecodeResult.Invalid(listOf(ValidationFailure.UnknownTimeSignature("9/8"))), codec.decode(base.replace("\"timeSignature\": \"4/4\"", "\"timeSignature\": \"9/8\"")))
    }

    @Test
    fun aDocumentThatFailsValidationIsInvalidWithTheReasons() {
        val base = codec.encode(ProjectDocument(project = demo))
        val result = codec.decode(base.replace("\"lengthFrames\": 743226,\n            \"name\": \"pad\"", "\"lengthFrames\": 743227,\n            \"name\": \"pad\""))
        val invalid = assertIs<DecodeResult.Invalid>(result)
        assertEquals(listOf(ValidationFailure.ClipOutsideAsset(DemoProjectIds.fixed().clipIds[4])), invalid.failures)
    }

    // --- Clip tempo (contracts/clip-tempo.md, "Document") ------------------------------------------------------------

    /** The demo text with every clip's tempo and switch lines taken out, as an older document reads. */
    private fun withoutClipTempos(text: String): String =
        text.replace(",\n            \"tempo\": 124,\n            \"followsTempo\": true", "")

    @Test
    fun aClipWithoutTempoGetsTheOneItSoundedAt() {
        val old = withoutClipTempos(codec.encode(ProjectDocument(project = demo)))
        assertFalse("followsTempo" in old.substringAfter("\"clips\""), "the helper took the lines out")
        assertEquals(demo, decoded(old).project)
        // A project saved at 160 whose clips are the bundled loops still gives them 124; its own audio gets the
        // project's tempo.
        val faster = old.replace("\"tempo\": 124", "\"tempo\": 160")
        val clips = decoded(faster).project.tracks.flatMap { it.clips }
        assertEquals(160, decoded(faster).project.tempo.bpm)
        assertEquals(List(5) { 124 }, clips.map { it.tempo.bpm })
        assertTrue(clips.all { it.followsTempo })
    }

    @Test
    fun aClipOfAnImportedFileWithoutTempoTakesTheProjectsTempo() {
        val own = DataFixtures.assetId(ByteArray(8) { 9 })
        val project = DataFixtures.project(
            tracks = listOf(DataFixtures.track(1, DataFixtures.clip(1, own, tempo = Tempo(90)))),
            assets = mapOf(own to DataFixtures.stereoAsset()),
            tempo = Tempo(90),
        )
        val text = codec.encode(ProjectDocument(project = project)).replace(",\n            \"tempo\": 90,\n            \"followsTempo\": true", "")
        assertFalse("\"followsTempo\"" in text)
        assertEquals(project, decoded(text).project)
    }

    @Test
    fun theSwitchRoundTripsAndAClipTempoOutOfRangeRefusesTheDocument() {
        val own = DataFixtures.assetId(ByteArray(8) { 9 })
        val project = DataFixtures.project(
            tracks = listOf(DataFixtures.track(1, DataFixtures.clip(1, own, tempo = Tempo(100), followsTempo = false))),
            assets = mapOf(own to DataFixtures.stereoAsset()),
        )
        val text = codec.encode(ProjectDocument(project = project))
        assertEquals(project, decoded(text).project)
        assertEquals(DecodeResult.Invalid(listOf(ValidationFailure.TempoOutOfRange(300))), codec.decode(text.replace("\"tempo\": 100", "\"tempo\": 300")))
    }

    // --- Racks (feature 013, spec FR-068; contracts/effects-session.md "Document and core") ---------------------------

    /** One effect of each type away from its defaults, the delay off, behind a rack that is off. */
    private val oneOfEach = EffectRack(
        on = false,
        chain = persistentListOf(
            Effect(EffectId("fx-1"), settings = DistortionSettings(character = DistortionCharacter.Tape, drive = 0.2f, toneHz = 12_000f, mix = 0.8f, outputDb = -2f)),
            Effect(
                EffectId("fx-2"),
                settings = EqSettings(
                    persistentListOf(
                        EqBand(type = EqBandType.LowCut, frequencyHz = 80f, slope = EqSlope.Db24),
                        EqBand(on = false, type = EqBandType.Bell, frequencyHz = 450f, gainDb = -3f, width = 1.4f),
                        EqBand(type = EqBandType.Notch, frequencyHz = 3200f, width = 6f),
                        EqBand(type = EqBandType.HighShelf, frequencyHz = 10_000f, gainDb = 1.5f),
                    ),
                ),
            ),
            Effect(EffectId("fx-3"), settings = CompressorSettings(thresholdDb = -24f, ratio = 3f, attackMs = 0.5f, releaseMs = 120f, kneeDb = 8f, makeupDb = 5f)),
            Effect(EffectId("fx-4"), settings = ReverbSettings(decaySeconds = 2.4f, preDelayMs = 35f, damping = 0.45f, mix = 0.38f)),
            Effect(EffectId("fx-5"), on = false, settings = DelaySettings(sync = false, note = NoteValue.TripletEighth, timeMs = 110f, feedback = 0f, damping = 0.2f, pingPong = true, mix = 0.35f)),
        ),
    )

    @Test
    fun aDocumentWithoutTheRackKeysReadsEmptyRacks() {
        val full = codec.encode(ProjectDocument(project = demo))
        val text = full.replace(",\n        \"effects\": {\n          \"on\": true,\n          \"chain\": []\n        }", "")
            .replace(",\n    \"masterEffects\": {\n      \"on\": true,\n      \"chain\": []\n    }", "")
        assertFalse("effects" in text.lowercase(), text)
        val project = decoded(text).project
        assertEquals(demo, project)
        assertEquals(EffectRack.Empty, project.masterEffects)
        assertTrue(project.tracks.all { it.effects == EffectRack.Empty })
        // The racks did not move the format's version: the fields have defaults, as `pan` and `countIn` had. Since
        // feature 014 the current version is 2, and a project without a drum track is still written as version 1.
        assertEquals(1, ProjectDocument.versionOf(demo))
        assertTrue(full.startsWith("{\n  \"formatVersion\": 1,\n"), full.take(40))
        assertEquals(full, codec.encode(decoded(text)))
    }

    @Test
    fun aRackHoldingOneOfEachTypeRoundTrips() {
        val onTrack = demo.copy(tracks = demo.tracks.replacingAt(1, demo.tracks[1].copy(effects = oneOfEach)))
        assertEquals(ProjectDocument(project = onTrack), decoded(codec.encode(ProjectDocument(project = onTrack))))
        val onMaster = demo.copy(masterEffects = oneOfEach.copy(on = true))
        assertEquals(ProjectDocument(project = onMaster), decoded(codec.encode(ProjectDocument(project = onMaster))))
        val text = codec.encode(ProjectDocument(project = onTrack))
        assertEquals(text, codec.encode(decoded(text)))
        assertEquals(EffectType.entries.toList(), decoded(text).project.tracks[1].effects.chain.map { it.type })
        assertNull(pathLike.find(text), "a path-like token appeared in the document")
    }

    @Test
    fun theDefaultsOfEveryTypeRoundTrip() {
        val defaults = EffectRack(chain = EffectType.entries.mapIndexed { n, type -> Effect(EffectId("fx-$n"), settings = EffectSettings.defaultOf(type)) }.toPersistentList())
        val project = demo.copy(masterEffects = defaults)
        assertEquals(project, decoded(codec.encode(ProjectDocument(project = project))).project)
    }

    @Test
    fun aDelayInTimeIsStoredAsItsNoteValueNotATime() {
        val synced = demo.copy(masterEffects = EffectRack(chain = persistentListOf(Effect(EffectId("fx-1"), settings = DelaySettings(note = NoteValue.DottedEighth)))))
        val text = codec.encode(ProjectDocument(project = synced))
        assertTrue("\"note\": \"1/8.\"" in text, text)
        assertTrue("\"sync\": true" in text, text)
        assertEquals(DelaySettings(note = NoteValue.DottedEighth), decoded(text).project.masterEffects.chain[0].settings)
    }

    // --- Feature 014: drum tracks and the version rule (contracts/document-and-session.md §1.2 to §1.4) ---------------

    @Test
    fun aProjectWithoutDrumsIsWrittenAtVersionOneWhateverTheDocumentSays() {
        val text = codec.encode(ProjectDocument(project = demo))
        assertTrue(text.startsWith("{\n  \"formatVersion\": 1,\n"), text.take(40))
        assertFalse("\"drums\":" in text, "a project without a drum track wrote a drums key")
        assertEquals(DemoProjectGolden.TEXT, codec.encode(ProjectDocument(formatVersion = 2, project = demo)))
    }

    @Test
    fun aProjectWithADrumTrackIsWrittenAtVersionTwoAndRoundTrips() {
        val text = codec.encode(ProjectDocument(project = drumProject))
        assertTrue(text.startsWith("{\n  \"formatVersion\": 2,\n"), text.take(40))
        val back = decoded(text)
        assertEquals(ProjectDocument.CURRENT_VERSION, back.formatVersion)
        assertEquals(drumProject, back.project)
        assertEquals(text, codec.encode(back))
        assertEquals(text, codec.encode(ProjectDocument(formatVersion = 1, project = drumProject)))
    }

    @Test
    fun theDrumDocumentMatchesItsGoldenTextAndReadsBackToIt() {
        assertEquals(DrumProjectGolden.TEXT, codec.encode(ProjectDocument(project = drumProject)))
        assertEquals(DrumProjectGolden.TEXT, codec.encode(decoded(DrumProjectGolden.TEXT)))
        assertNull(pathLike.find(DrumProjectGolden.TEXT), "a path-like token appeared in the document")
    }

    @Test
    fun aVersionTwoDocumentIsTooNewForTheVersionBeforeTheDrums() {
        val before = ProjectDocumentCodec(currentVersion = 1)
        assertEquals(DocumentTooNew(2), before.decode(DrumProjectGolden.TEXT))
        // It still opens what it wrote itself, and a project whose drums are gone.
        assertEquals(demo, assertIs<DecodeResult.Decoded>(before.decode(DemoProjectGolden.TEXT)).document.project)
    }

    @Test
    fun aVersionOneTextWithDrumsIsReadWithItsDrums() {
        val text = DrumProjectGolden.TEXT.replace("\"formatVersion\": 2", "\"formatVersion\": 1")
        assertEquals(drumProject, decoded(text).project)
    }

    @Test
    fun aKitThisVersionDoesNotKnowIsKeptThroughARoundTrip() {
        val text = codec.encode(ProjectDocument(project = drumProject))
        assertTrue("\"kit\": \"tape\"" in text, text)
        val kit = assertNotNull(decoded(text).project.tracks[2].drums).kit
        assertEquals(KitRef("tape"), kit)
        assertNull(kit.kit)
        assertEquals(DrumKit.Studio, kit.playing)
        assertTrue("\"kit\": \"tape\"" in codec.encode(decoded(text)))
    }

    @Test
    fun aProjectWhoseLastDrumTrackIsDeletedIsWrittenAtVersionOneAgain() {
        val loopId = AudioAssetId("c".repeat(64))
        val base = DataFixtures.project(tracks = listOf(DataFixtures.track(1, DataFixtures.clip(1, loopId))), assets = mapOf(loopId to DataFixtures.stereoAsset()))
        val before = codec.encode(ProjectDocument(project = base))
        val withDrums = assertIs<EditResult.Applied>(ProjectEditor.apply(base, AddDrumTrack(Beats.Zero, TrackId("drums-1"), ClipId("pattern-1")))).project
        assertTrue(codec.encode(ProjectDocument(project = withDrums)).startsWith("{\n  \"formatVersion\": 2,\n"))
        val without = assertIs<EditResult.Applied>(ProjectEditor.apply(withDrums, DeleteTrack(TrackId("drums-1")))).project
        assertEquals(before, codec.encode(ProjectDocument(project = without)))
        assertIs<DecodeResult.Decoded>(ProjectDocumentCodec(currentVersion = 1).decode(codec.encode(ProjectDocument(project = without))))
    }

    @Test
    fun aRowWithAnUnknownStepIsMalformedAndAnUnknownSoundIsDropped() {
        val text = DrumProjectGolden.TEXT
        assertTrue("\"n.....n.s\"" in text, "the golden lost the row this test edits")
        assertIs<DecodeResult.Malformed>(codec.decode(text.replace("\"n.....n.s\"", "\"n.....x.s\"")))
        assertIs<DecodeResult.Malformed>(codec.decode(text.replace("\"n.....n.s\"", "\"n.....n.s............\"")))
        // A later version's ninth sound: this one reads the rest and loses the row on save (rule 3 of the document contract).
        val withCowbell = text.replace("\"kick\": [\n                    \"n.....n.s\"", "\"cowbell\": [\n                    \"n.n\"\n                  ],\n                  \"kick\": [\n                    \"n.....n.s\"")
        assertTrue("cowbell" in withCowbell, "the golden's layout changed under this test")
        assertEquals(drumProject, decoded(withCowbell).project)
    }

    @Test
    fun aDrumDocumentThatBreaksARuleIsInvalidWithTheReason() {
        val text = DrumProjectGolden.TEXT.replace("\"swing\": 33", "\"swing\": 101")
        assertEquals(DecodeResult.Invalid(listOf(ValidationFailure.SwingOutOfRange(TrackId("drums-2"), 101))), codec.decode(text))
    }

    private fun SerialDescriptor.names(): List<String> = (0 until elementsCount).map { getElementName(it) }
}
