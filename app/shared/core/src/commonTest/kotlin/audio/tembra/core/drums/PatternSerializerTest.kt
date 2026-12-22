package audio.tembra.core.drums

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** The pattern's wire form (data-model §1.4; contracts/document-and-session.md §1.1, §1.3). */
class PatternSerializerTest {

    private val json = Json

    private fun hit(sound: DrumSound, bar: Int, step: Int) = StepAddress(sound, bar, step)

    private fun encode(pattern: Pattern): String = json.encodeToString(PatternSerializer, pattern)

    private fun decode(text: String): Pattern = json.decodeFromString(PatternSerializer, text)

    @Test
    fun theCanonicalFormOfTheDataModelsExample() {
        var pattern = Pattern.empty(2)
        for (step in listOf(0, 8)) pattern = pattern.with(hit(DrumSound.Kick, 0, step), HitLevel.Normal)
        for (step in listOf(0, 6, 8)) pattern = pattern.with(hit(DrumSound.Kick, 1, step), HitLevel.Normal)
        for (bar in 0..1) for (step in listOf(4, 12)) pattern = pattern.with(hit(DrumSound.Snare, bar, step), HitLevel.Accent)
        pattern = pattern.with(hit(DrumSound.Snare, 1, 15), HitLevel.Soft)
        for (bar in 0..1) for (step in 0..14 step 2) pattern = pattern.with(hit(DrumSound.ClosedHat, bar, step), HitLevel.Normal)
        val text = """{"bars":2,"rows":{"kick":["n.......n","n.....n.n"],"snare":["....a.......a","....a.......a..s"],"closedHat":["n.n.n.n.n.n.n.n","n.n.n.n.n.n.n.n"]}}"""
        assertEquals(text, encode(pattern))
        assertEquals(pattern, decode(text))
    }

    @Test
    fun anEmptyPatternHasNoRows() {
        assertEquals("""{"bars":1,"rows":{}}""", encode(Pattern.empty()))
        assertEquals(Pattern.empty(4), decode("""{"bars":4,"rows":{}}"""))
        assertEquals(Pattern.empty(2), decode("""{"bars":2}"""))
    }

    @Test
    fun aSoundWithHitsHasExactlyBarsStringsAndTheKeysStandInTheKitsOrder() {
        val pattern = Pattern.empty(4)
            .with(hit(DrumSound.Crash, 2, 0), HitLevel.Accent)
            .with(hit(DrumSound.Kick, 3, 19), HitLevel.Soft)
        assertEquals("""{"bars":4,"rows":{"kick":["","","","...................s"],"crash":["","","a",""]}}""", encode(pattern))
    }

    @Test
    fun theReaderTakesMissingStringsAsEmptyAndDropsExtraOnes() {
        assertEquals(Pattern.empty(2).with(hit(DrumSound.Kick, 0, 0), HitLevel.Normal), decode("""{"bars":2,"rows":{"kick":["n"]}}"""))
        assertEquals(Pattern.empty(1).with(hit(DrumSound.Kick, 0, 0), HitLevel.Normal), decode("""{"bars":1,"rows":{"kick":["n","a","s"]}}"""))
    }

    @Test
    fun theReaderAcceptsUpToTwentyCharactersAndTrailingEmptySteps() {
        val full = "s".repeat(20)
        val decoded = decode("""{"bars":1,"rows":{"openHat":["$full"],"kick":["n..."]}}""")
        assertEquals(21, decoded.hits.size)
        assertEquals(HitLevel.Soft, decoded[hit(DrumSound.OpenHat, 0, 19)])
        // Written again in the canonical form: the kit's order, no trailing empty step.
        assertEquals("""{"bars":1,"rows":{"kick":["n"],"openHat":["$full"]}}""", encode(decoded))
        assertFailsWith<SerializationException> { decode("""{"bars":1,"rows":{"kick":["${".".repeat(21)}"]}}""") }
    }

    @Test
    fun aRowOfASoundThisVersionDoesNotKnowIsDropped() {
        val decoded = decode("""{"bars":1,"rows":{"cowbell":["n.n."],"snare":["....n"]}}""")
        assertEquals(1, decoded.hits.size)
        assertEquals(HitLevel.Normal, decoded[hit(DrumSound.Snare, 0, 4)])
        assertNull(decoded[hit(DrumSound.Kick, 0, 0)])
    }

    @Test
    fun anyOtherCharacterIsRefused() {
        assertFailsWith<SerializationException> { decode("""{"bars":1,"rows":{"kick":["n.x."]}}""") }
        assertFailsWith<SerializationException> { decode("""{"bars":1,"rows":{"kick":["N"]}}""") }
        assertFailsWith<SerializationException> { decode("""{"bars":1,"rows":{"kick":[1]}}""") }
        assertFailsWith<SerializationException> { decode("""{"bars":1,"rows":{"kick":"n..."}}""") }
        assertFailsWith<SerializationException> { decode("""{"rows":{}}""") }
        assertFailsWith<SerializationException> { decode("""{"bars":"two","rows":{}}""") }
        assertFailsWith<SerializationException> { decode("""["n"]""") }
    }

    @Test
    fun aBarCountNoPatternHasIsReadForTheValidatorToReport() {
        val decoded = decode("""{"bars":3,"rows":{"kick":["n","n","n","n"]}}""")
        assertEquals(3, decoded.bars)
        assertEquals(3, decoded.hits.size)
        assertEquals(false, decoded.barsValid)
    }
}
