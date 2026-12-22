package audio.tembra.core.drums

/**
 * The eight sounds of a kit (feature 014, spec FR-044; data-model §1.5). The order is the kit's order everywhere: the
 * rows and the pads on screen, the pattern's keys in the document and the engine's index 0..7.
 */
enum class DrumSound(val wireName: String) {
    Kick("kick"),
    Snare("snare"),
    Clap("clap"),
    ClosedHat("closedHat"),
    OpenHat("openHat"),
    LowTom("lowTom"),
    HighTom("highTom"),
    Crash("crash");

    companion object {
        /** The sound with this wire name; null for a name this version does not know. */
        fun fromWire(name: String): DrumSound? = entries.firstOrNull { it.wireName == name }
    }
}
