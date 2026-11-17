package audio.tembra.data.projects

import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Project
import audio.tembra.core.project.TrackId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Every named reason a document opens as "unavailable project" (contracts/project-document.md, validation on read). */
class ProjectValidatorTest {

    private val assetId = AudioAssetId("c".repeat(64))
    private val assets = mapOf(assetId to DataFixtures.stereoAsset())

    @Test
    fun aValidProjectHasNoFailures() {
        assertEquals(emptyList(), ProjectValidator.validate(DataFixtures.manyTracks(3)))
    }

    @Test
    fun duplicateTrackAndClipIds() {
        val tracks = listOf(DataFixtures.track(1, DataFixtures.clip(1, assetId)), DataFixtures.track(1, DataFixtures.clip(1, assetId, start = 100.0)))
        assertEquals(
            listOf(ValidationFailure.DuplicateId("track-1"), ValidationFailure.DuplicateId("clip-1")),
            ProjectValidator.validate(DataFixtures.project(tracks = tracks, assets = assets)),
        )
    }

    @Test
    fun aClipWhoseAssetIsMissingFromTheDocument() {
        val project = DataFixtures.project(tracks = listOf(DataFixtures.track(1, DataFixtures.clip(1, AudioAssetId("d".repeat(64))))), assets = assets)
        assertEquals(listOf(ValidationFailure.MissingAsset(ClipId("clip-1"), AudioAssetId("d".repeat(64)))), ProjectValidator.validate(project))
    }

    @Test
    fun aClipPastTheEndOfItsAsset() {
        val project = DataFixtures.project(tracks = listOf(DataFixtures.track(1, DataFixtures.clip(1, assetId, offset = 1, length = 1_536_000))), assets = assets)
        assertEquals(listOf(ValidationFailure.ClipOutsideAsset(ClipId("clip-1"))), ProjectValidator.validate(project))
    }

    @Test
    fun tempoAndSignatureOutOfRange() {
        assertEquals(ValidationFailure.TempoOutOfRange(300), ProjectValidator.validateTempo(300))
        assertEquals(ValidationFailure.TempoOutOfRange(39), ProjectValidator.validateTempo(39))
        assertNull(ProjectValidator.validateTempo(40))
        assertNull(ProjectValidator.validateTempo(240))
        assertEquals(ValidationFailure.UnknownTimeSignature("9/8"), ProjectValidator.validateTimeSignature("9/8"))
        assertNull(ProjectValidator.validateTimeSignature("7/8"))
    }

    @Test
    fun theEngineBounds() {
        assertEquals(listOf(ValidationFailure.TooManyTracks(65)), ProjectValidator.validate(DataFixtures.manyTracks(65)))
        val clips = (1..1025).map { DataFixtures.clip(it, assetId, start = (it - 1) * 70.0) }
        val project = DataFixtures.project(tracks = listOf(DataFixtures.track(1, *clips.toTypedArray())), assets = assets)
        assertEquals(listOf(ValidationFailure.TooManyClips(1025)), ProjectValidator.validate(project))
    }

    @Test
    fun namesOutOfLength() {
        assertEquals(listOf(ValidationFailure.ProjectNameLength(61)), ProjectValidator.validate(DataFixtures.project(name = "x".repeat(61))))
        assertEquals(listOf(ValidationFailure.ProjectNameLength(0)), ProjectValidator.validate(DataFixtures.project(name = "  ")))
        assertEquals(
            listOf(ValidationFailure.DescriptionLength(121)),
            ProjectValidator.validate(DataFixtures.project().copy(description = "x".repeat(121))),
        )
        val longTrack = DataFixtures.project(tracks = listOf(DataFixtures.track(1, name = "x".repeat(41))))
        assertEquals(listOf(ValidationFailure.TrackNameLength(TrackId("track-1"), 41)), ProjectValidator.validate(longTrack))
        val blankTrack = DataFixtures.project(tracks = listOf(DataFixtures.track(1, name = "")))
        assertEquals(listOf(ValidationFailure.TrackNameLength(TrackId("track-1"), 0)), ProjectValidator.validate(blankTrack))
    }

    @Test
    fun assetFactsMustBePlausible() {
        val bad = DataFixtures.stereoAsset().copy(channels = 4)
        val project = DataFixtures.project(assets = mapOf(assetId to bad), tracks = listOf(DataFixtures.track(1, DataFixtures.clip(1, assetId))).toPersistentList())
        assertEquals(listOf(ValidationFailure.AssetFactsInvalid(assetId)), ProjectValidator.validate(project))
    }

    @Test
    fun aPanOutsideTheRangeIsReported() {
        // Feature 012 (spec FR-006): the constructor accepts the value so the document can be reported, the validator refuses it.
        val tracks = listOf(DataFixtures.track(1).copy(pan = Pan(101)), DataFixtures.track(2).copy(pan = Pan(-100)), DataFixtures.track(3).copy(pan = Pan(-101)))
        assertEquals(
            listOf(ValidationFailure.PanOutOfRange(TrackId("track-1"), 101), ValidationFailure.PanOutOfRange(TrackId("track-3"), -101)),
            ProjectValidator.validate(DataFixtures.project(tracks = tracks, assets = assets)),
        )
    }

    @Test
    fun failuresHaveMessages() {
        assertEquals("Duplicate id \"track-1\"", ValidationFailure.DuplicateId("track-1").message)
        assertEquals("Tempo 300 is outside 40..240", ValidationFailure.TempoOutOfRange(300).message)
        assertEquals("Track track-1 has a pan of 140, outside −100..100", ValidationFailure.PanOutOfRange(TrackId("track-1"), 140).message)
    }

    // --- Racks (feature 013, spec FR-009, FR-024, FR-068; contracts/effects-session.md "No value throws") -------------

    private fun effect(n: Int, settings: EffectSettings = ReverbSettings()): Effect = Effect(EffectId("effect-$n"), settings = settings)

    private fun rack(vararg effects: Effect): EffectRack = EffectRack(chain = effects.toList().toPersistentList())

    /** Three tracks sharing one asset, the racks given to the first track and to the master. */
    private fun withRacks(track: EffectRack = EffectRack.Empty, master: EffectRack = EffectRack.Empty): Project {
        val base = DataFixtures.manyTracks(3)
        return base.copy(tracks = base.tracks.replacingAt(0, base.tracks[0].copy(effects = track)), masterEffects = master)
    }

    @Test
    fun racksOfEveryTypeAtAnyValuesInsideTheRangesAreValid() {
        val one = EffectType.entries.mapIndexed { n, type -> effect(n, EffectSettings.defaultOf(type)) }.toTypedArray()
        val edges = rack(
            effect(10, CompressorSettings(thresholdDb = -60f, ratio = 20f, attackMs = 0.1f, releaseMs = 2000f, kneeDb = 24f, makeupDb = 24f)),
            effect(11, DelaySettings(sync = false, timeMs = 2000f, feedback = 0.95f, damping = 1f, pingPong = true, mix = 0f)),
            effect(12, DistortionSettings(drive = 0f, toneHz = 20_000f, mix = 0f, outputDb = -24f)),
        )
        assertEquals(emptyList(), ProjectValidator.validate(withRacks(track = rack(*one).copy(on = false), master = edges)))
        // Eight is the limit, not above it.
        assertEquals(emptyList(), ProjectValidator.validate(withRacks(master = rack(*Array(8) { effect(it) }))))
    }

    @Test
    fun aRackAboveEightIsTooLong() {
        val nine = rack(*Array(9) { effect(it) })
        assertEquals(listOf(ValidationFailure.RackTooLong(RackTarget.Track(TrackId("track-1")), 9)), ProjectValidator.validate(withRacks(track = nine)))
        assertEquals(listOf(ValidationFailure.RackTooLong(RackTarget.Master, 9)), ProjectValidator.validate(withRacks(master = nine)))
        // An effect of an unknown type takes a place as any other.
        val withUnknown = rack(*Array(8) { effect(it) }, effect(20, UnknownEffectSettings("limiter", JsonObject(emptyMap()))))
        assertEquals(listOf(ValidationFailure.RackTooLong(RackTarget.Master, 9)), ProjectValidator.validate(withRacks(master = withUnknown)))
    }

    @Test
    fun aSettingOutsideItsRangeIsReportedByName() {
        val bad = rack(
            effect(1, CompressorSettings(thresholdDb = 3f, ratio = 0.5f)),
            effect(2, ReverbSettings()),
            effect(3, DelaySettings(feedback = 1f)),
            effect(4, EqSettings().withBand(2) { it.copy(gainDb = 24f, width = 0.1f) }),
            effect(5, DistortionSettings(toneHz = Float.NaN)),
        )
        val expected = listOf(
            ValidationFailure.EffectSettingOutOfRange(EffectId("effect-1"), "threshold", 3f),
            ValidationFailure.EffectSettingOutOfRange(EffectId("effect-1"), "ratio", 0.5f),
            ValidationFailure.EffectSettingOutOfRange(EffectId("effect-3"), "feedback", 1f),
            ValidationFailure.EffectSettingOutOfRange(EffectId("effect-4"), "gain", 24f),
            ValidationFailure.EffectSettingOutOfRange(EffectId("effect-4"), "width", 0.1f),
            ValidationFailure.EffectSettingOutOfRange(EffectId("effect-5"), "tone", Float.NaN),
        )
        assertEquals(expected, ProjectValidator.validate(withRacks(track = bad)))
        assertEquals(expected, ProjectValidator.validate(withRacks(master = bad)))
    }

    @Test
    fun anEqualiserWithOtherThanFourBandsIsReported() {
        val three = EqSettings(EqSettings.Default.bands.removingAt(0))
        val five = EqSettings(EqSettings.Default.bands.adding(EqBand(type = EqBandType.Bell, frequencyHz = 1000f)))
        val none = EqSettings(persistentListOf())
        assertEquals(
            listOf(
                ValidationFailure.EqBandCount(EffectId("effect-1"), 3),
                ValidationFailure.EqBandCount(EffectId("effect-2"), 5),
                ValidationFailure.EqBandCount(EffectId("effect-3"), 0),
            ),
            ProjectValidator.validate(withRacks(track = rack(effect(1, three), effect(2, five), effect(3, none), effect(4, EqSettings())))),
        )
        // The bands that are there are still checked.
        val badThree = EqSettings(three.bands.replacingAt(1, three.bands[1].copy(frequencyHz = 5f)))
        assertEquals(
            listOf(ValidationFailure.EqBandCount(EffectId("effect-1"), 3), ValidationFailure.EffectSettingOutOfRange(EffectId("effect-1"), "frequency", 5f)),
            ProjectValidator.validate(withRacks(master = rack(effect(1, badThree)))),
        )
    }

    @Test
    fun effectIdsJoinTheOneSetOfIds() {
        // Twice in one rack, in two racks, and the same as a track's or a clip's.
        assertEquals(listOf(ValidationFailure.DuplicateId("effect-1")), ProjectValidator.validate(withRacks(track = rack(effect(1), effect(1)))))
        assertEquals(listOf(ValidationFailure.DuplicateId("effect-1")), ProjectValidator.validate(withRacks(track = rack(effect(1)), master = rack(effect(1)))))
        val asTrack = Effect(EffectId("track-2"), settings = ReverbSettings())
        val asClip = Effect(EffectId("clip-3"), settings = ReverbSettings())
        assertEquals(
            listOf(ValidationFailure.DuplicateId("track-2"), ValidationFailure.DuplicateId("clip-3")),
            ProjectValidator.validate(withRacks(track = rack(asTrack), master = rack(asClip))),
        )
        val unknown = Effect(EffectId("effect-1"), settings = UnknownEffectSettings("limiter", JsonObject(emptyMap())))
        assertEquals(listOf(ValidationFailure.DuplicateId("effect-1")), ProjectValidator.validate(withRacks(track = rack(effect(1), unknown))))
    }

    @Test
    fun anEffectOfAnUnknownTypeIsNeverOutOfRange() {
        val unknown = Effect(EffectId("effect-1"), on = false, settings = UnknownEffectSettings("limiter", JsonObject(emptyMap())))
        assertEquals(emptyList(), ProjectValidator.validate(withRacks(track = rack(unknown), master = rack(effect(2)))))
    }

    @Test
    fun rackFailuresHaveMessages() {
        assertEquals("The rack of track track-1 holds 9 effects, more than 8", ValidationFailure.RackTooLong(RackTarget.Track(TrackId("track-1")), 9).message)
        assertEquals("The master's rack holds 12 effects, more than 8", ValidationFailure.RackTooLong(RackTarget.Master, 12).message)
        assertEquals("Effect effect-1 has a threshold of 3.0, outside its range", ValidationFailure.EffectSettingOutOfRange(EffectId("effect-1"), "threshold", 3f).message)
        assertEquals("Equaliser effect-4 has 3 bands, not 4", ValidationFailure.EqBandCount(EffectId("effect-4"), 3).message)
    }
}
