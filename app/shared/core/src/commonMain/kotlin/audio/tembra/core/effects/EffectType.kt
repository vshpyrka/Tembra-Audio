package audio.tembra.core.effects

/**
 * The five effects in the picker's order (feature 013, spec FR-009, FR-011). [wire] is the type's name in the project
 * document, [kind] its number at the engine's ABI, and [parameters] the wire keys of its settings in the ABI's
 * parameter order (contracts/effect-dsp.md "Settings"): the order of `EffectSettings.values`. An equaliser has six
 * parameters per band, so its list repeats for each of the four bands ([parameterAt]).
 */
enum class EffectType(val wire: String, val kind: Int, val parameters: List<String>) {
    Distortion("distortion", 1, listOf("character", "drive", "tone", "mix", "output")),
    ParametricEq("eq", 2, listOf("on", "type", "frequency", "gain", "width", "slope")),
    Compressor("compressor", 3, listOf("threshold", "ratio", "attack", "release", "knee", "makeup")),
    Reverb("reverb", 4, listOf("decay", "preDelay", "damping", "mix")),
    Delay("delay", 5, listOf("sync", "timeMs", "note", "feedback", "damping", "pingPong", "mix"));

    /** The wire key of the parameter at [index] of the ABI's block, from 0. */
    fun parameterAt(index: Int): String = parameters[index.mod(parameters.size)]

    companion object {
        /** The type a document names, or null for one this version does not know (spec FR-038). */
        fun fromWire(wire: String): EffectType? = entries.firstOrNull { it.wire == wire }
    }
}
