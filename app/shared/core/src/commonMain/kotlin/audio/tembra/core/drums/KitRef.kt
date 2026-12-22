package audio.tembra.core.drums

import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

/**
 * A drum track's kit as the document names it (feature 014, spec FR-045, FR-063): the wire name, kept as it was read
 * even when this version does not know it, so a project saved by a later version keeps its kit through this one.
 * Serialised as the bare string.
 */
@JvmInline
@Serializable
value class KitRef(val wireName: String) {

    /** The kit of this name; null when this version does not know it. */
    val kit: DrumKit? get() = DrumKit.fromWire(wireName)

    /** The kit that sounds: [kit], or the first kit in an unknown one's place (spec FR-063). */
    val playing: DrumKit get() = kit ?: DrumKit.Default

    companion object {
        val Default: KitRef = KitRef(DrumKit.Default.wireName)

        fun of(kit: DrumKit): KitRef = KitRef(kit.wireName)
    }
}
