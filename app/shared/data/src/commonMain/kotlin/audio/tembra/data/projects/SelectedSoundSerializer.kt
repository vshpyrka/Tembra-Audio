package audio.tembra.data.projects

import audio.tembra.core.drums.DrumSound
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * The sequencer's selected sound in `view.json` as its wire name (`"sound": "openHat"`). A name this version does not
 * know reads as the kick, the selection a project starts with, so a later version's file never costs the rest of the
 * view state.
 */
internal object SelectedSoundSerializer : KSerializer<DrumSound> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("audio.tembra.data.projects.SelectedSound", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: DrumSound) = encoder.encodeString(value.wireName)

    override fun deserialize(decoder: Decoder): DrumSound = DrumSound.fromWire(decoder.decodeString()) ?: DrumSound.Kick
}
