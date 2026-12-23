package audio.tembra.core.automation

import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder

/**
 * An effect's `"automation"` in the project document (feature 015, contracts/document-and-session.md §1): the array
 * of its curves in the order of `EffectSettings.settingsOf(type)`, then the kept objects in the order read. Which
 * settings are known depends on the effect's [type], so there is one serializer for each ([of]); `EffectSerializer`
 * calls it for an effect whose type it knows and writes nothing for an effect without automation.
 */
internal class EffectAutomationSerializer private constructor(private val type: EffectType) : KSerializer<EffectAutomation> {

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("audio.tembra.core.automation.EffectAutomation")

    override fun serialize(encoder: Encoder, value: EffectAutomation) {
        val output = encoder as? JsonEncoder ?: throw SerializationException("Automation is written as JSON only")
        output.encodeJsonElement(toJson(value))
    }

    override fun deserialize(decoder: Decoder): EffectAutomation {
        val input = decoder as? JsonDecoder ?: throw SerializationException("Automation is read from JSON only")
        return fromJson(input.decodeJsonElement())
    }

    /** The array for [automation]: the known curves in the settings' order, whatever order the map holds them in. */
    fun toJson(automation: EffectAutomation): JsonArray {
        val curves = EffectSettings.settingsOf(type).mapNotNull { setting ->
            val key = SettingKey.of(setting)
            automation.curves[key]?.let { key to it }
        }
        return AutomationWire.write(curves, automation.kept)
    }

    fun fromJson(element: JsonElement): EffectAutomation {
        val read = AutomationWire.read(element) { key -> key.settingOf(type)?.let { EffectSettingScale.of(it) } }
        return if (read.curves.isEmpty() && read.kept.isEmpty()) EffectAutomation.None else EffectAutomation(read.curves.toPersistentMap(), read.kept)
    }

    companion object {
        private val serializers: Map<EffectType, EffectAutomationSerializer> = EffectType.entries.associateWith { EffectAutomationSerializer(it) }

        /** The serializer for an effect of [type]. */
        fun of(type: EffectType): EffectAutomationSerializer = serializers.getValue(type)
    }
}
