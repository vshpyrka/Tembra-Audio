package audio.tembra.core.drums

import kotlinx.collections.immutable.persistentMapOf
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * A [Pattern] in the project document (feature 014; data-model §1.4; contracts/document-and-session.md §1.1, §1.3):
 * `{ "bars": 2, "rows": { "kick": ["n.......n", "n.....n.n"], … } }`, one string per bar and one character per step
 * from the bar's first: `.` empty, `s` Soft, `n` Normal, `a` Accent.
 *
 * Written in the canonical form: trailing empty steps are not written, a sound without hits has no key, the keys
 * stand in the kit's order and a sound with hits has exactly `bars` strings. Read leniently where a later version may
 * differ: up to twenty characters a string, fewer strings than `bars` (the missing bars are empty), more (the extra
 * ones are dropped) and a key that is no sound of this version (dropped, as the document contract drops unknown
 * keys). Any other character, a longer string, a row that is not an array of strings and a missing or non-integer
 * `bars` are refused. A bar count no pattern has is read as it is: the validator reports it.
 */
object PatternSerializer : KSerializer<Pattern> {

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("audio.tembra.core.drums.Pattern") {
        element<Int>(BARS)
        element<JsonObject>(ROWS)
    }

    override fun serialize(encoder: Encoder, value: Pattern) {
        val output = encoder as? JsonEncoder ?: throw SerializationException("A pattern is written as JSON only")
        output.encodeJsonElement(toJson(value))
    }

    override fun deserialize(decoder: Decoder): Pattern {
        val input = decoder as? JsonDecoder ?: throw SerializationException("A pattern is read from JSON only")
        val raw = input.decodeJsonElement() as? JsonObject ?: throw SerializationException("A pattern must be a JSON object")
        val bars = (raw[BARS] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: throw SerializationException("A pattern needs a whole number of \"$BARS\"")
        val rows = when (val element = raw[ROWS]) {
            null, JsonNull -> return Pattern(bars)
            is JsonObject -> element
            is JsonPrimitive, is JsonArray -> throw SerializationException("A pattern's \"$ROWS\" must be an object")
        }
        val hits = persistentMapOf<StepAddress, HitLevel>().builder()
        for ((key, row) in rows) {
            val sound = DrumSound.fromWire(key) ?: continue
            val strings = row as? JsonArray ?: throw SerializationException("The row \"$key\" must be an array of strings")
            for ((bar, element) in strings.withIndex()) {
                val steps = text(element) ?: throw SerializationException("The row \"$key\" must be an array of strings")
                if (steps.length > StepGrid.MAX_STEPS) throw SerializationException("A bar of \"$key\" holds ${steps.length} steps, more than ${StepGrid.MAX_STEPS}")
                for ((step, symbol) in steps.withIndex()) {
                    if (symbol == EMPTY) continue
                    val level = HitLevel.fromSymbol(symbol) ?: throw SerializationException("Unknown step \"$symbol\" in the row \"$key\"")
                    // A string beyond the pattern's bars is checked like the others and then dropped.
                    if (bar < bars) hits[StepAddress(sound, bar, step)] = level
                }
            }
        }
        return Pattern(bars, hits.build())
    }

    private fun toJson(pattern: Pattern): JsonObject = buildJsonObject {
        put(BARS, pattern.bars)
        put(
            ROWS,
            buildJsonObject {
                for (sound in DrumSound.entries) {
                    val ofSound = pattern.hits.filterKeys { it.sound == sound }
                    if (ofSound.isEmpty()) continue
                    put(
                        sound.wireName,
                        buildJsonArray {
                            for (bar in 0 until pattern.bars) add(JsonPrimitive(barText(ofSound, bar)))
                        },
                    )
                }
            },
        )
    }

    /** One bar of one sound: a character per step up to its last hit. */
    private fun barText(hits: Map<StepAddress, HitLevel>, bar: Int): String {
        val inBar = hits.filterKeys { it.bar == bar }
        val last = inBar.keys.maxOfOrNull { it.step } ?: return ""
        val text = CharArray(last + 1) { EMPTY }
        for ((address, level) in inBar) text[address.step] = level.symbol
        return text.concatToString()
    }

    private fun text(element: JsonElement): String? = (element as? JsonPrimitive)?.takeIf { it.isString }?.content

    private const val BARS = "bars"
    private const val ROWS = "rows"
    private const val EMPTY = '.'
}
