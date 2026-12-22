package audio.tembra.data.projects

import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.Swing
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.project.AudioAssetId
import audio.tembra.core.project.ClipId
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.Pan
import audio.tembra.core.project.ProjectLimits
import audio.tembra.core.project.ProjectNames
import audio.tembra.core.project.TrackId

/** Every named reason a well-formed document is refused (contracts/project-document.md, validation on read). */
sealed interface ValidationFailure {
    val message: String

    data class DuplicateId(val id: String) : ValidationFailure {
        override val message: String get() = "Duplicate id \"$id\""
    }

    data class MissingAsset(val clipId: ClipId, val assetId: AudioAssetId) : ValidationFailure {
        override val message: String get() = "Clip ${clipId.value} refers to an audio copy the document does not list"
    }

    data class ClipOutsideAsset(val clipId: ClipId) : ValidationFailure {
        override val message: String get() = "Clip ${clipId.value} reaches past the end of its audio"
    }

    data class TooManyTracks(val count: Int) : ValidationFailure {
        override val message: String get() = "$count tracks is more than the ${ProjectLimits.MAX_TRACKS} the engine holds"
    }

    data class TooManyClips(val count: Int) : ValidationFailure {
        override val message: String get() = "$count clips is more than the ${ProjectLimits.MAX_CLIPS} the engine holds"
    }

    data class ProjectNameLength(val length: Int) : ValidationFailure {
        override val message: String get() = "The project name must be 1 to ${ProjectNames.MAX_PROJECT_NAME} characters, was $length"
    }

    data class DescriptionLength(val length: Int) : ValidationFailure {
        override val message: String get() = "The description must be at most ${ProjectNames.MAX_DESCRIPTION} characters, was $length"
    }

    data class TrackNameLength(val trackId: TrackId, val length: Int) : ValidationFailure {
        override val message: String get() = "Track ${trackId.value} has a name of $length characters, not 1 to ${ProjectNames.MAX_TRACK_NAME}"
    }

    data class TempoOutOfRange(val bpm: Int) : ValidationFailure {
        override val message: String get() = "Tempo $bpm is outside ${Tempo.MIN}..${Tempo.MAX}"
    }

    data class UnknownTimeSignature(val label: String) : ValidationFailure {
        override val message: String get() = "Unknown time signature \"$label\""
    }

    data class AssetFactsInvalid(val assetId: AudioAssetId) : ValidationFailure {
        override val message: String get() = "Audio copy ${assetId.sha256.take(8)} has impossible channel, rate or frame facts"
    }

    /** Feature 012 (spec FR-006): a track's pan must lie within −100..100 percent. */
    data class PanOutOfRange(val trackId: TrackId, val percent: Int) : ValidationFailure {
        override val message: String get() = "Track ${trackId.value} has a pan of $percent, outside −${Pan.MAX}..${Pan.MAX}"
    }

    /** Feature 013 (spec FR-009): a rack holds at most eight effects. */
    data class RackTooLong(val target: RackTarget, val count: Int) : ValidationFailure {
        override val message: String
            get() = when (target) {
                is RackTarget.Track -> "The rack of track ${target.id.value} holds $count effects, more than ${EffectRack.MAX}"
                RackTarget.Master -> "The master's rack holds $count effects, more than ${EffectRack.MAX}"
            }
    }

    /** Feature 013: a setting of an effect outside its range (contracts/effect-dsp.md "Settings"); [setting] is its key in the document. */
    data class EffectSettingOutOfRange(val effectId: EffectId, val setting: String, val value: Float) : ValidationFailure {
        override val message: String get() = "Effect ${effectId.value} has a $setting of $value, outside its range"
    }

    /** Feature 013 (spec FR-024): an equaliser has exactly four bands. */
    data class EqBandCount(val effectId: EffectId, val count: Int) : ValidationFailure {
        override val message: String get() = "Equaliser ${effectId.value} has $count bands, not ${EqSettings.BANDS}"
    }

    /** Feature 014 (spec FR-007): a drum track holds pattern clips and no audio clip. */
    data class DrumTrackHasAudioClips(val trackId: TrackId) : ValidationFailure {
        override val message: String get() = "Drum track ${trackId.value} holds audio clips"
    }

    /** Feature 014 (spec FR-048): a drum track has one setting for each of its eight sounds. */
    data class SoundSettingsIncomplete(val trackId: TrackId, val count: Int) : ValidationFailure {
        override val message: String get() = "Drum track ${trackId.value} has settings for $count sounds, not ${DrumSound.entries.size}"
    }

    /** Feature 014 (spec FR-050): a drum track's swing lies within 0..100 percent. */
    data class SwingOutOfRange(val trackId: TrackId, val percent: Int) : ValidationFailure {
        override val message: String get() = "Drum track ${trackId.value} has a swing of $percent, outside 0..${Swing.MAX}"
    }

    /** Feature 014 (spec FR-048): a sound's level is silence to +6 dB. */
    data class SoundGainOutOfRange(val trackId: TrackId, val sound: DrumSound, val gainDb: Float) : ValidationFailure {
        override val message: String get() = "The ${sound.wireName} of drum track ${trackId.value} has a level of $gainDb dB, above ${GainDb.MAX} or not a number"
    }

    /** Feature 014 (spec FR-025): a pattern is one, two or four bars long. */
    data class PatternBarsInvalid(val clipId: ClipId, val bars: Int) : ValidationFailure {
        override val message: String get() = "The pattern of clip ${clipId.value} is $bars bars long, not one of ${Pattern.LENGTHS.joinToString()}"
    }

    /** Feature 014: a pattern clip with a negative start, a length that is not positive or an offset outside its pattern. */
    data class PatternClipOutOfRange(val clipId: ClipId) : ValidationFailure {
        override val message: String get() = "Pattern clip ${clipId.value} has a start, a length or an offset out of range"
    }

    /** Feature 014 (spec FR-014): the engine's drum table holds 256 pattern clips. */
    data class TooManyPatternClips(val count: Int) : ValidationFailure {
        override val message: String get() = "$count pattern clips is more than the ${ProjectLimits.MAX_PATTERN_CLIPS} the engine holds"
    }
}
