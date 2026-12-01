package audio.tembra.data.projects

import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectLimits
import audio.tembra.core.project.ProjectNames
import audio.tembra.core.project.clipCount
import audio.tembra.core.project.rack
import audio.tembra.core.project.rackTargets

/**
 * The document rules a decoded [Project] must satisfy (contracts/project-document.md, validation on read): unique
 * ids (tracks, clips and effects share one set), every clip's asset listed and the clip inside it, the engine's
 * track and clip bounds, name lengths, plausible asset facts and, since feature 013, racks of at most eight effects
 * whose settings lie inside their ranges. Tempo and signature are typed, so their range is checked on the raw JSON
 * by the codec through [validateTempo] and [validateTimeSignature]. Returns every failure, empty for a valid project.
 */
object ProjectValidator {

    fun validate(project: Project): List<ValidationFailure> {
        val failures = ArrayList<ValidationFailure>()
        val seen = HashSet<String>()
        for (track in project.tracks) if (!seen.add(track.id.value)) failures += ValidationFailure.DuplicateId(track.id.value)
        for (track in project.tracks) for (clip in track.clips) if (!seen.add(clip.id.value)) failures += ValidationFailure.DuplicateId(clip.id.value)
        val racks = project.rackTargets.mapNotNull { target -> project.rack(target)?.let { target to it } }
        for ((_, rack) in racks) for (effect in rack.chain) if (!seen.add(effect.id.value)) failures += ValidationFailure.DuplicateId(effect.id.value)
        for (track in project.tracks) {
            for (clip in track.clips) {
                val asset = project.assets[clip.assetId]
                if (asset == null) {
                    failures += ValidationFailure.MissingAsset(clip.id, clip.assetId)
                } else if (!clip.fitsWithin(asset)) {
                    failures += ValidationFailure.ClipOutsideAsset(clip.id)
                }
            }
        }
        if (project.tracks.size > ProjectLimits.MAX_TRACKS) failures += ValidationFailure.TooManyTracks(project.tracks.size)
        val clips = project.clipCount
        if (clips > ProjectLimits.MAX_CLIPS) failures += ValidationFailure.TooManyClips(clips)
        if (!ProjectNames.isValidProjectName(project.name)) failures += ValidationFailure.ProjectNameLength(project.name.trim().length)
        if (!ProjectNames.isValidDescription(project.description)) failures += ValidationFailure.DescriptionLength(project.description.trim().length)
        for (track in project.tracks) {
            if (!ProjectNames.isValidTrackName(track.name)) failures += ValidationFailure.TrackNameLength(track.id, track.name.trim().length)
            if (!track.pan.inRange) failures += ValidationFailure.PanOutOfRange(track.id, track.pan.percent)
        }
        for ((id, asset) in project.assets) {
            if (asset.channels !in 1..2 || asset.sampleRate <= 0 || asset.frames <= 0 || asset.byteSize < 0) failures += ValidationFailure.AssetFactsInvalid(id)
        }
        for ((target, rack) in racks) {
            if (rack.chain.size > EffectRack.MAX) failures += ValidationFailure.RackTooLong(target, rack.chain.size)
            for (effect in rack.chain) failures += validateSettings(effect)
        }
        return failures
    }

    /**
     * The settings of one effect (feature 013): an equaliser's four bands, then every continuous setting inside its
     * range, in the settings' own order. An effect of a type this version does not know has nothing to check.
     */
    private fun validateSettings(effect: Effect): List<ValidationFailure> {
        val type = effect.type ?: return emptyList()
        val failures = ArrayList<ValidationFailure>()
        val settings = effect.settings
        if (settings is EqSettings && settings.bands.size != EqSettings.BANDS) failures += ValidationFailure.EqBandCount(effect.id, settings.bands.size)
        for (setting in EffectSettings.settingsOf(type)) {
            val value = setting.valueIn(settings)
            if (!setting.holds(value)) failures += ValidationFailure.EffectSettingOutOfRange(effect.id, setting.id, value)
        }
        return failures
    }

    fun validateTempo(bpm: Int): ValidationFailure? = if (bpm in Tempo.MIN..Tempo.MAX) null else ValidationFailure.TempoOutOfRange(bpm)

    fun validateTimeSignature(label: String): ValidationFailure? =
        if (TimeSignature.entries.any { it.label == label }) null else ValidationFailure.UnknownTimeSignature(label)
}
