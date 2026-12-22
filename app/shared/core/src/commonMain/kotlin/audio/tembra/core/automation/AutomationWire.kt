package audio.tembra.core.automation

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * A holder's curves in the project document (feature 015, contracts/document-and-session.md §1 and §3): an array of
 * `{ "setting", "band", "on", "points" }`, `band` only for an equaliser's settings. The three holders' serializers
 * share this reading and writing.
 *
 * Reading sorts the objects into the curves this version knows for the holder and the kept ones, and mends a known
 * curve where the meaning is clear (`AutomationCurve.clamped`): a known curve left without a point is no curve, and
 * of two objects for one setting the first is the curve. An object whose setting the holder does not know is kept as
 * it was read. A known curve that cannot be read at all, an entry that is no object and an `automation` that is no
 * array throw: the document is malformed.
 */
internal object AutomationWire {
    val Volume: SettingKey = SettingKey("volume")
    val Pan: SettingKey = SettingKey("pan")

    /** What a holder's array held: the known curves by their keys, in the order read, and the kept objects. */
    class Read(val curves: Map<SettingKey, AutomationCurve>, val kept: PersistentList<JsonObject>)

    fun read(element: JsonElement, scaleOf: (SettingKey) -> SettingScale?): Read {
        val array = element as? JsonArray ?: throw SerializationException("\"automation\" must be an array")
        val curves = LinkedHashMap<SettingKey, AutomationCurve>()
        val read = HashSet<SettingKey>()
        val kept = ArrayList<JsonObject>()
        for (entry in array) {
            val raw = entry as? JsonObject ?: throw SerializationException("A curve must be a JSON object")
            val key = keyOf(raw)
            val scale = key?.let(scaleOf)
            if (key == null || scale == null) {
                kept += raw
            } else if (read.add(key)) {
                wire.decodeFromJsonElement(AutomationCurve.serializer(), raw).clamped(scale)?.let { curves[key] = it }
            }
        }
        return Read(curves, kept.toPersistentList())
    }

    /** [curves] in the order given, then [kept] in the order read. */
    fun write(curves: List<Pair<SettingKey, AutomationCurve>>, kept: List<JsonObject>): JsonArray =
        JsonArray(curves.map { (key, curve) -> toJson(key, curve) } + kept)

    private fun toJson(key: SettingKey, curve: AutomationCurve): JsonObject {
        val body = wire.encodeToJsonElement(AutomationCurve.serializer(), curve).jsonObject
        return buildJsonObject {
            put(SETTING, key.name)
            key.band?.let { put(BAND, it) }
            for ((name, value) in body) put(name, value)
        }
    }

    /** The key a curve object names; null when it names none this version can look up. */
    private fun keyOf(raw: JsonObject): SettingKey? {
        val name = (raw[SETTING] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        return when (val band = raw[BAND]) {
            null, JsonNull -> SettingKey(name)
            is JsonPrimitive -> band.takeUnless { it.isString }?.intOrNull?.let { SettingKey(name, it) }
            is JsonObject, is JsonArray -> null
        }
    }

    private const val SETTING = "setting"
    private const val BAND = "band"

    /**
     * A curve's own JSON, the same whoever reads or writes the document: the object's `setting` and `band` ignored,
     * no `bend` written for a straight stretch, and a silent fader's negative infinity let through.
     */
    private val wire: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        allowSpecialFloatingPointValues = true
    }
}
