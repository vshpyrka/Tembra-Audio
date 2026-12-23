package audio.tembra.core.effects

import audio.tembra.core.automation.EffectAutomation
import audio.tembra.core.automation.EffectAutomationSerializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * An [Effect] in the project document (feature 013, spec FR-038, FR-068; contracts/effects-session.md "Document and
 * core"): the object `{ "id", "type", "on", "settings" }`, with the settings of the five known types written by
 * their own serializers, every default included.
 *
 * Reading never loses an effect. A missing `on` reads as on and a missing `settings` object as the type's defaults;
 * unknown keys inside a known effect's settings are ignored, whatever the caller's JSON configuration. An effect this
 * version cannot read (a `type` it does not know, or a known type whose settings hold a choice or a value it cannot
 * read) becomes [UnknownEffectSettings] holding the object as it was read, and is written back exactly so. That is
 * the one exception to "unknown content is not preserved" in the document contract. Values out of range are read as
 * they are: the validator reports them. Only an effect without a text `id` or `type`, or whose `on` is given and is
 * neither true nor false, is refused, whatever its type.
 *
 * Since feature 015 (contracts/document-and-session.md §1) a known effect's `automation`, the curves of its knobs,
 * follows `settings` when it holds something and is absent otherwise. An effect kept whole keeps its `automation`
 * inside the object. An `automation` that is no array, or a known curve in it that cannot be read, is refused.
 */
object EffectSerializer : KSerializer<Effect> {

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("audio.tembra.core.effects.Effect") {
        element<String>(ID)
        element<String>(TYPE)
        element<Boolean>(ON)
        element<JsonObject>(SETTINGS)
        element<JsonArray>(AUTOMATION, isOptional = true)
    }

    override fun serialize(encoder: Encoder, value: Effect) {
        val output = encoder as? JsonEncoder ?: throw SerializationException("An effect is written as JSON only")
        output.encodeJsonElement(toJson(value))
    }

    override fun deserialize(decoder: Decoder): Effect {
        val input = decoder as? JsonDecoder ?: throw SerializationException("An effect is read from JSON only")
        val raw = input.decodeJsonElement() as? JsonObject ?: throw SerializationException("An effect must be a JSON object")
        val id = text(raw[ID]) ?: throw SerializationException("An effect needs an \"$ID\"")
        val wireType = text(raw[TYPE]) ?: throw SerializationException("An effect needs a \"$TYPE\"")
        val on = when (val element = raw[ON]) {
            null, JsonNull -> true
            is JsonPrimitive -> element.booleanOrNull ?: throw SerializationException("An effect's \"$ON\" must be true or false")
            is JsonObject, is JsonArray -> throw SerializationException("An effect's \"$ON\" must be true or false")
        }
        val type = EffectType.fromWire(wireType)
        val settings = type?.let { readSettings(it, raw[SETTINGS]) } ?: return Effect(EffectId(id), on, UnknownEffectSettings(wireType, raw))
        val automation = when (val element = raw[AUTOMATION]) {
            null, JsonNull -> EffectAutomation.None
            // Anything else is the reader's to judge: it takes an array and refuses the rest.
            is JsonArray, is JsonObject, is JsonPrimitive -> EffectAutomationSerializer.of(type).fromJson(element)
        }
        return Effect(EffectId(id), on, settings, automation)
    }

    private fun text(element: JsonElement?): String? = (element as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** The settings of a known [type], or null when this version cannot read them. */
    private fun readSettings(type: EffectType, element: JsonElement?): EffectSettings? {
        val settings = when (element) {
            null, JsonNull -> JsonObject(emptyMap())
            is JsonObject -> element
            is JsonPrimitive, is JsonArray -> return null
        }
        return try {
            when (type) {
                EffectType.Distortion -> wire.decodeFromJsonElement(DistortionSettings.serializer(), settings)
                EffectType.ParametricEq -> wire.decodeFromJsonElement(EqSettings.serializer(), settings)
                EffectType.Compressor -> wire.decodeFromJsonElement(CompressorSettings.serializer(), settings)
                EffectType.Reverb -> wire.decodeFromJsonElement(ReverbSettings.serializer(), settings)
                EffectType.Delay -> wire.decodeFromJsonElement(DelaySettings.serializer(), settings)
            }
        } catch (_: SerializationException) {
            null
        }
    }

    private fun toJson(effect: Effect): JsonObject = when (val settings = effect.settings) {
        is DistortionSettings -> known(effect, settings.type, wire.encodeToJsonElement(DistortionSettings.serializer(), settings))
        is EqSettings -> known(effect, settings.type, wire.encodeToJsonElement(EqSettings.serializer(), settings))
        is CompressorSettings -> known(effect, settings.type, wire.encodeToJsonElement(CompressorSettings.serializer(), settings))
        is ReverbSettings -> known(effect, settings.type, wire.encodeToJsonElement(ReverbSettings.serializer(), settings))
        is DelaySettings -> known(effect, settings.type, wire.encodeToJsonElement(DelaySettings.serializer(), settings))
        is UnknownEffectSettings -> settings.raw
    }

    private fun known(effect: Effect, type: EffectType, settings: JsonElement): JsonObject = buildJsonObject {
        put(ID, effect.id.value)
        put(TYPE, type.wire)
        put(ON, effect.on)
        put(SETTINGS, settings)
        if (!effect.automation.isEmpty) put(AUTOMATION, EffectAutomationSerializer.of(type).toJson(effect.automation))
    }

    private const val ID = "id"
    private const val TYPE = "type"
    private const val ON = "on"
    private const val SETTINGS = "settings"
    private const val AUTOMATION = "automation"

    /**
     * The settings' own JSON, the same whoever reads or writes the document: unknown keys ignored, defaults written,
     * and values that are not finite numbers let through so that the validator, not the parser, refuses them.
     */
    private val wire: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        allowSpecialFloatingPointValues = true
    }
}
