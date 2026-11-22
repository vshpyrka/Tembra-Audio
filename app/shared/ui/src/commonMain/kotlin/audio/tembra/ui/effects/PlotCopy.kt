package audio.tembra.ui.effects

import audio.tembra.core.effects.SettingUnit

/**
 * What a plot writes and says besides its values (feature 013, contracts/effects-ui.md "Semantics and anchors"; spec
 * FR-035, FR-066), kept as data so tests assert the exact text. The values' readouts, the settings' names and the
 * grid's labels are the core's own.
 */
internal object PlotCopy {
    /** The two sides of a delay's ping-pong, above and below the middle line (spec FR-035). */
    const val left = "L"
    const val right = "R"

    /** An equaliser's node by its band, from 1: "band 3". */
    fun band(number: Int): String = "band $number"

    /** A handle as a screen reader names it: "Track 1, Parametric EQ, band 3"; an effect without a named owner starts with itself. */
    fun handle(owner: String, effect: String, name: String): String = if (owner.isEmpty()) "$effect, $name" else "$owner, $effect, $name"

    /** The two actions that reach a handle's second setting: "Raise gain", "Lower gain". */
    fun raise(setting: String): String = "Raise ${setting.lowercase()}"
    fun lower(setting: String): String = "Lower ${setting.lowercase()}"

    /** A compressor's meter as a screen reader names it, and its value in words: "−4.5 dB", "0 dB" (spec FR-030, FR-066). */
    const val gainReduction = "Gain reduction"
    fun decibels(value: Float): String = "${SettingUnit.Width.format(value)} dB"
}
