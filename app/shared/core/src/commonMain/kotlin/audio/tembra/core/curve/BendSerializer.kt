package audio.tembra.core.curve

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * A [Bend] in the project document (feature 015, contracts/document-and-session.md §1 and §3): `{"x": …, "y": …}`. A
 * coordinate a document holds outside 0…1 is held to it when read, as an effect's settings are; one that is not a
 * number becomes the middle of the square.
 */
internal object BendSerializer : KSerializer<Bend> {
    @Serializable
    @SerialName("Bend")
    private class Wire(@SerialName("x") val x: Float, @SerialName("y") val y: Float)

    override val descriptor: SerialDescriptor = Wire.serializer().descriptor

    override fun serialize(encoder: Encoder, value: Bend) {
        encoder.encodeSerializableValue(Wire.serializer(), Wire(value.x, value.y))
    }

    override fun deserialize(decoder: Decoder): Bend {
        val wire = decoder.decodeSerializableValue(Wire.serializer())
        return Bend(held(wire.x), held(wire.y))
    }

    private fun held(coordinate: Float): Float = if (coordinate.isNaN()) Bend.Straight.x else coordinate.coerceIn(0f, 1f)
}
