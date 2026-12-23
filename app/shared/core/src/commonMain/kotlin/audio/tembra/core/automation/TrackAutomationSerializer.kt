package audio.tembra.core.automation

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull

/**
 * A track's `"automation"` in the project document (feature 015, contracts/document-and-session.md §1): the array of
 * its curves, volume then pan, then the kept objects in the order read. It answers no holder for an array that leaves
 * nothing, so a track never holds an empty one.
 */
internal object TrackAutomationSerializer : KSerializer<TrackAutomation?> {

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("audio.tembra.core.automation.TrackAutomation").nullable

    override fun serialize(encoder: Encoder, value: TrackAutomation?) {
        val output = encoder as? JsonEncoder ?: throw SerializationException("Automation is written as JSON only")
        if (value == null) return output.encodeJsonElement(JsonNull)
        val curves = listOfNotNull(value.volume?.let { AutomationWire.Volume to it }, value.pan?.let { AutomationWire.Pan to it })
        output.encodeJsonElement(AutomationWire.write(curves, value.kept))
    }

    override fun deserialize(decoder: Decoder): TrackAutomation? {
        val input = decoder as? JsonDecoder ?: throw SerializationException("Automation is read from JSON only")
        val element = input.decodeJsonElement()
        if (element is JsonNull) return null
        val read = AutomationWire.read(element) { key ->
            when (key) {
                AutomationWire.Volume -> VolumeScale
                AutomationWire.Pan -> PanScale
                else -> null
            }
        }
        return TrackAutomation(read.curves[AutomationWire.Volume], read.curves[AutomationWire.Pan], read.kept).orNull()
    }
}
