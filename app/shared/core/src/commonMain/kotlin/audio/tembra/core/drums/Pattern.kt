package audio.tembra.core.drums

import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.serialization.Serializable

/**
 * A drum pattern (feature 014, spec FR-025 to FR-028; data-model §1.4): one, two or four bars and the hits on their
 * steps. A bar stores twenty steps whatever the signature shows, so a hit on a step at or beyond the current bar's
 * count is kept, saved, silent and not shown ([isHidden]) and returns with a signature that has room for it.
 * Immutable: every change is a new pattern that shares what it did not touch, and a change that changes nothing
 * returns this instance. The bar count is a rule of `ProjectEditor` (rejecting) and `ProjectValidator` (reporting),
 * not of the constructor, so a document with a bad one can still be reported; [empty] and [withBars] refuse it.
 */
@Serializable(with = PatternSerializer::class)
data class Pattern(val bars: Int, val hits: PersistentMap<StepAddress, HitLevel> = persistentMapOf()) {

    /** True when the pattern is one, two or four bars long. */
    val barsValid: Boolean get() = isValidLength(bars)

    /** The level at [address]; null for an empty step. */
    operator fun get(address: StepAddress): HitLevel? = hits[address]

    /** True when [address] names a step this pattern stores: a bar of the pattern and one of its twenty steps. */
    fun holds(address: StepAddress): Boolean = address.bar in 0 until bars && address.step in 0 until StepGrid.MAX_STEPS

    /** This pattern with [level] at [address]. */
    fun with(address: StepAddress, level: HitLevel): Pattern {
        require(holds(address)) { "A hit must lie in bar 0..${bars - 1} on step 0..${StepGrid.MAX_STEPS - 1}, was bar ${address.bar}, step ${address.step}" }
        return if (hits[address] == level) this else copy(hits = hits.putting(address, level))
    }

    /** This pattern with the step at [address] empty. */
    fun without(address: StepAddress): Pattern = if (address in hits) copy(hits = hits.removing(address)) else this

    /**
     * "Pattern length" (spec FR-027): lengthened, every new bar `b` is a copy of bar `b mod bars`, the bar that sounded
     * in its place by repetition, hidden hits included; shortened, the later bars are dropped.
     */
    fun withBars(newBars: Int): Pattern {
        require(isValidLength(newBars)) { "A pattern is 1, 2 or 4 bars long, was $newBars" }
        if (newBars == bars) return this
        if (newBars < bars) return Pattern(newBars, hits.filterKeys { it.bar < newBars }.toPersistentMap())
        val builder = hits.builder()
        for ((address, level) in hits) {
            var bar = address.bar + bars
            while (bar < newBars) {
                builder[address.copy(bar = bar)] = level
                bar += bars
            }
        }
        return Pattern(newBars, builder.build())
    }

    /** "Clear pattern" (spec FR-060): no hits, the same length. */
    fun cleared(): Pattern = if (hits.isEmpty()) this else copy(hits = persistentMapOf())

    /** True when [grid] has no room for the step of [address]: the hit is kept and neither shown nor played (spec FR-028). */
    fun isHidden(address: StepAddress, grid: StepGrid): Boolean = address.step >= grid.stepsPerBar

    /**
     * The hits as the engine and the miniature read them: [MAX_BARS] × [StepGrid.MAX_STEPS] words, the word of bar `b`
     * and step `s` at `b × 20 + s`, two bits a sound from the kit's first ([HitLevel.code]; 0 is an empty step).
     */
    fun packedSteps(): ShortArray {
        val packed = IntArray(MAX_BARS * StepGrid.MAX_STEPS)
        for ((address, level) in hits) {
            if (address.bar !in 0 until MAX_BARS || address.step !in 0 until StepGrid.MAX_STEPS) continue
            val index = address.bar * StepGrid.MAX_STEPS + address.step
            packed[index] = packed[index] or (level.code shl (BITS_PER_SOUND * address.sound.ordinal))
        }
        return ShortArray(packed.size) { packed[it].toShort() }
    }

    companion object {
        /** The lengths "Pattern length" offers. */
        val LENGTHS: List<Int> = listOf(1, 2, 4)

        const val MAX_BARS = 4

        /** The bits a sound takes in a packed step. */
        const val BITS_PER_SOUND = 2

        fun isValidLength(bars: Int): Boolean = bars in LENGTHS

        /** A pattern of [bars] bars without a hit. */
        fun empty(bars: Int = 1): Pattern {
            require(isValidLength(bars)) { "A pattern is 1, 2 or 4 bars long, was $bars" }
            return Pattern(bars)
        }
    }
}
