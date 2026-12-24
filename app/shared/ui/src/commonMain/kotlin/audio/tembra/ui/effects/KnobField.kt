package audio.tembra.ui.effects

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import audio.tembra.ui.automation.rememberDrawnValue
import audio.tembra.ui.designsystem.Knob
import audio.tembra.ui.designsystem.KnobDefaults
import audio.tembra.ui.session.LiveReadout
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraTheme

/**
 * One continuous setting on a card (feature 013, contracts/effects-ui.md "KnobField"; spec FR-018, FR-019): the design
 * system's [Knob] over the setting's [name] and its [readout] in tabular figures, at least 64 dp wide so a row of them
 * keeps its columns. [travel], [home], [step] and [page] are shares of the knob's 0…1 travel; a drag and a double tap
 * end with [onSettled], a key or wheel step with [onStepped] (spec FR-014).
 *
 * [onHeld] is told when a pointer goes down on the knob (true) and when the last one leaves it (false), also when the
 * field leaves the screen under the finger: while a knob is held its card's plot follows the settings without a glide
 * (spec FR-043). The knob's own [interactionSource] carries hover and focus only, so the press is watched here, in the
 * pass before the knob's own, and nothing is consumed. Screen readers meet the knob, which names itself and says its
 * value in [words]; the two lines under it repeat that for the eye.
 *
 * While the project plays and the setting follows a curve or is being written (feature 015, spec FR-040), the knob
 * draws its pointer from [live] and the value under it is written from [written], each at every frame and without a
 * composition; [readout] keeps its place and is what stands there at every other time.
 */
@Composable
internal fun KnobField(
    name: String,
    readout: String,
    travel: Float,
    onTravel: (Float) -> Unit,
    onSettled: () -> Unit,
    onStepped: () -> Unit,
    description: String,
    home: Float,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String? = null,
    /** The value as a screen reader says it: [readout], unless its words differ from what is written ("+4.2 dB" for "+4.2dB"). */
    words: String = readout,
    step: Float = KnobDefaults.Step,
    page: Float = KnobDefaults.Page,
    onHeld: (Boolean) -> Unit = {},
    /** A single key or wheel step was just reported through [onTravel]: the card's plot shows it at once (spec FR-044). */
    onSingleStep: () -> Unit = {},
    /** Whether another control of the card is held: the knob then shows a change it did not make in the frame it arrives in (spec FR-043). */
    followsAtOnce: () -> Boolean = { false },
    interactionSource: MutableInteractionSource? = null,
    /** The setting's place on the knob's travel while the project plays and it follows a curve or is being written (feature 015, spec FR-040); the knob's own `live`. */
    live: LiveValue? = null,
    /** The same setting's value and the scale that writes it, for the value under the knob; null with [live], at every other time. */
    written: LiveReadout? = null,
    /** Whether the setting follows its curve now, null without a curve (feature 015, spec FR-042); the knob's own `followsCurve`, for its glide when the automation goes on. */
    followsCurve: Boolean? = null,
) {
    val colors = TembraTheme.colors
    val valueStyle = TembraTheme.typographyExtras.tabularParam
    val valueColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = DISABLED_ALPHA)
    // No tick and no second layout without a source: a value that follows no curve is the composed text alone.
    val drawn = if (written != null) rememberDrawnValue(written.value, written.scale, valueStyle, valueColor, centred = true) else null
    val currentOnHeld by rememberUpdatedState(onHeld)
    // Whether this field has said that its knob is held: written by the pointer and at disposal, never read in composition.
    val said = remember { booleanArrayOf(false) }

    fun say(held: Boolean) {
        if (said[0] == held) return
        said[0] = held
        currentOnHeld(held)
    }

    DisposableEffect(said) {
        onDispose { say(false) }
    }
    val watch = if (!enabled) {
        Modifier
    } else {
        Modifier.pointerInput(said) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                // A secondary press opens the card's menu and holds nothing.
                if (currentEvent.buttons.isSecondaryPressed) return@awaitEachGesture
                say(true)
                try {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                } finally {
                    // Also when the watch is cut short: the knob disabled or gone under the finger.
                    say(false)
                }
            }
        }
    }
    Column(modifier = modifier.widthIn(min = MinWidth), horizontalAlignment = Alignment.CenterHorizontally) {
        Knob(
            travel = travel,
            onTravel = onTravel,
            onSettled = onSettled,
            description = description,
            readout = words,
            modifier = watch,
            step = step,
            page = page,
            home = home,
            onStepped = onStepped,
            onSingleStep = onSingleStep,
            followsAtOnce = followsAtOnce,
            enabled = enabled,
            interactionSource = interactionSource,
            testTag = testTag,
            live = live,
            followsCurve = followsCurve,
        )
        Text(
            text = name,
            style = TembraTheme.typography.labelSmall,
            color = if (enabled) colors.onSurfaceVariant else colors.onSurfaceVariant.copy(alpha = DISABLED_ALPHA),
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { hideFromAccessibility() },
        )
        // The composed value keeps its room in either case; with a source it is not drawn and the source's is, in its place.
        Text(
            text = readout,
            style = valueStyle,
            color = valueColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { hideFromAccessibility() }.then(drawn?.modifier ?: Modifier),
        )
    }
}

/** The least a field measures across: four stand side by side on a 328 dp card. */
private val MinWidth = 64.dp

/** The opacity of an unavailable knob's name and value: Material's disabled content, as the knob's own arc. */
private const val DISABLED_ALPHA = 0.38f
