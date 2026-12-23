package audio.tembra.ui.session

import androidx.compose.runtime.Stable

/**
 * An effect's settings with the values of the knobs that follow a curve laid over the stored ones (feature 015,
 * research R19; data-model.md §4.3): what an effect's plot draws from, in its draw phase, once a frame. From
 * [AutomationTelemetry.settingsOf]; an effect none of whose knobs follows a curve has none. Reading allocates nothing.
 *
 * `compose-performance`: stable, as [LiveValue] is: passed down by identity and read in the draw phase only.
 */
@Stable
fun interface LiveSettings {
    /**
     * Fills [into] with the effect's values in the ABI's order (`EffectSettings.values`) as of [frameNanos]; an array
     * shorter than the effect's values takes as many as it holds.
     */
    fun read(frameNanos: Long, into: FloatArray)
}
