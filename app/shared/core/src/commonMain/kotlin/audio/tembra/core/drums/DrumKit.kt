package audio.tembra.core.drums

/**
 * The four bundled kits (feature 014, spec FR-045; data-model §1.5). The order is the picker's and the engine's index
 * 0..3; the first is the default and the stand-in for a kit this version does not know.
 */
enum class DrumKit(val wireName: String) {
    Studio("studio"),
    Vintage("vintage"),
    Electro("electro"),
    LoFi("lofi");

    companion object {
        val Default: DrumKit = Studio

        /** The kit with this wire name; null for a name this version does not know. */
        fun fromWire(name: String): DrumKit? = entries.firstOrNull { it.wireName == name }
    }
}
