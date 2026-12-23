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
 * The project's `"masterAutomation"` (feature 015, contracts/document-and-session.md §1): an array of the same form
 * as a track's, with `"volume"` as its one known setting. It answers no holder for an array that leaves nothing.
 */
internal object MasterAutomationSerializer : KSerializer<MasterAutomation?> {

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("audio.tembra.core.automation.MasterAutomation").nullable

    override fun serialize(encoder: Encoder, value: MasterAutomation?) {
        val output = encoder as? JsonEncoder ?: throw SerializationException("Automation is written as JSON only")
        if (value == null) return output.encodeJsonElement(JsonNull)
        output.encodeJsonElement(AutomationWire.write(listOfNotNull(value.volume?.let { AutomationWire.Volume to it }), value.kept))
    }

    override fun deserialize(decoder: Decoder): MasterAutomation? {
        val input = decoder as? JsonDecoder ?: throw SerializationException("Automation is read from JSON only")
        val element = input.decodeJsonElement()
        if (element is JsonNull) return null
        val read = AutomationWire.read(element) { key -> if (key == AutomationWire.Volume) MasterVolumeScale else null }
        return MasterAutomation(read.curves[AutomationWire.Volume], read.kept).orNull()
    }
}
