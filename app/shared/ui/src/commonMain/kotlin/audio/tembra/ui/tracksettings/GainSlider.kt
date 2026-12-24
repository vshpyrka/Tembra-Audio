package audio.tembra.ui.tracksettings

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import audio.tembra.core.project.GainDb
import audio.tembra.ui.curve.rememberGlidingSource
import audio.tembra.ui.curve.rememberValueGlide
import audio.tembra.ui.designsystem.TembraSlider
import audio.tembra.ui.designsystem.TembraSliderDefaults
import audio.tembra.ui.designsystem.TembraSliderThumb
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.roundToInt

/**
 * The track gain as a slider over −60…+6 dB in tenths (spec FR-025) on the design system's track and handle; its
 * left end is silence (−∞). It reads "Gain, −2.4dB" and keeps Material's range semantics for `setProgress`.
 * Changes reach [onGain] while dragging, so the engine's ramp follows the finger.
 *
 * With [live] (feature 015, spec FR-040; contracts/automation-ui.md §10) the handle stands where the source says at
 * each frame, in decibels, and nothing composes for it; what the slider says of itself stays the composed [gain], and
 * a drag owns the handle while it lasts ([TembraSlider]). Without a source the slider is what it was.
 *
 * When the setting's automation goes on ([followsCurve]; spec FR-042, FR-057) the handle glides from where it stood to
 * the curve's value over the motion token's standard time, and is there at once under reduce motion. Material places
 * the handle at the composed value, which is the curve's from that moment, so for the glide's time the slider is
 * given a source that says the gliding value and moves the handle as a curve's source does; a hand that sets a value
 * ends it. Nothing else glides, and when the automation goes off the handle stays where it is.
 */
@Composable
internal fun GainSlider(
    gain: GainDb,
    onGain: (GainDb) -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    testTag: String? = null,
    /** The setting's playing value while it follows a curve: the handle and the value are drawn from it, once a frame (spec FR-040). */
    live: LiveValue? = null,
    /**
     * Whether the setting follows its curve now (feature 015, spec FR-042; contracts/automation-ui.md §10): false while
     * its curve is switched off, null for a setting without a curve. When it turns from false to true while the slider
     * is on show, the automation has gone on and the handle glides to the curve's value.
     */
    followsCurve: Boolean? = null,
) {
    val colors = TembraTheme.colors
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val value = if (gain == GainDb.Silence) MIN_DB else gain.value.coerceIn(MIN_DB, GainDb.MAX)
    // The glide to the curve when the setting's automation goes on, in decibels; a setting without a curve has none.
    val glide = if (followsCurve != null) rememberValueGlide(follows = followsCurve, composed = value) else null
    // What moves the handle: the setting's source, and for a glide's time the gliding value over it.
    val handleLive = if (glide != null && followsCurve != null) rememberGlidingSource(glide, followsCurve, live, value) else live
    TembraSlider(
        tooltip = TrackSettingsCopy.gain,
        value = value,
        onValueChange = { raw ->
            val next = sliderGain(raw)
            // A hand has the handle: a glide to the curve is over (contracts/automation-ui.md §10).
            if (next != gain) glide?.take(sourced = live != null)
            onGain(next)
        },
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .semantics {
                contentDescription = TrackSettingsCopy.gain
                stateDescription = gain.readout
            },
        valueRange = MIN_DB..GainDb.MAX,
        interactionSource = source,
        live = handleLive,
        thumb = { TembraSliderThumb(source) },
        track = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(TembraSliderDefaults.TrackHeight)
                    .background(colors.surfaceContainerHighest, CircleShape),
            )
        },
    )
}

/** The slider's floor; the readout shows "−∞" there (spec FR-025). */
internal const val MIN_DB = -60f

/**
 * [db] as the gain slider shows and reports it: in tenths of a decibel, silence from the slider's foot down. What a
 * report of the slider is held against where the gain on show is a curve's and no whole tenth (feature 015;
 * contracts/document-and-session.md §5 rule 6).
 */
internal fun sliderGain(db: Float): GainDb {
    if (db.isNaN()) return GainDb.clamped(db)
    val tenths = (db * 10f).roundToInt() / 10f
    return if (tenths <= MIN_DB) GainDb.Silence else GainDb.clamped(tenths)
}
