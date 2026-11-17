package audio.tembra.core.project

import audio.tembra.core.effects.EffectId
import kotlin.uuid.Uuid

/**
 * Fresh identities for projects, tracks, clips and effects: random UUID v4 strings (data-model.md section 1). Edits
 * that create entities carry their ids as constructor defaults taken from here, so `ProjectEditor.apply` itself stays
 * pure.
 */
object IdGenerator {
    fun projectId(): ProjectId = ProjectId(uuid())

    fun trackId(): TrackId = TrackId(uuid())

    fun clipId(): ClipId = ClipId(uuid())

    /** An effect's identity (feature 013), unique across the project like a track's and a clip's. */
    fun effectId(): EffectId = EffectId(uuid())

    private fun uuid(): String = Uuid.random().toString()
}
