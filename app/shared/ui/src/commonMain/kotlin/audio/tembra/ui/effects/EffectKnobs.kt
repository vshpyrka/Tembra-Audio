package audio.tembra.ui.effects

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectSetting
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.automation.AutomatedControl
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.automation.followsCurve
import audio.tembra.ui.designsystem.ChipAccent
import audio.tembra.ui.designsystem.ChipSpec
import audio.tembra.ui.designsystem.TembraChipRow
import audio.tembra.ui.designsystem.drawFocusRing
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.hoverArea
import audio.tembra.ui.session.LiveReadout
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.theme.TembraShapes
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The choices and the knobs of one effect (feature 013, contracts/effects-ui.md "EffectKnobs"; spec FR-016, FR-018,
 * FR-019, FR-021, FR-024, FR-026, FR-028, FR-031, FR-034): the type's chips, then one [KnobField] per continuous
 * setting in the DSP contract's order, wrapping. The distortion has its character; the equaliser the type and, for a
 * cut, the slope of the band it edits ([editedBand]) over that band's Frequency, Gain and Width, of which a knob the
 * band's type does not use is unavailable; the delay its Sync and Ping-pong, and a Time knob that steps through the ten
 * note values while the delay is in time with the project. An effect of a type this version does not know has neither.
 *
 * A knob's turn is [RackCallbacks.onAdjust] with the effect's settings at the new value, closed by `onSettled` after a
 * drag or a double tap and by `onStepSettled` after a key or wheel step; a chip is [RackCallbacks.onChoose], an undo
 * step by itself. Sync switches through `DelaySettings.withSync` at the rack's [tempo] and [signature]. Every knob is
 * named "[owner], effect, setting" for screen readers, with the band before the setting where there is one ("Track 1,
 * Parametric EQ, band 3, Gain"), says its value in words ("+4.2 dB", "4 to 1"; spec FR-066), and shares the card's
 * [hold] with the card's plot: it says while a pointer holds it and when a key or a notch made a single step, and it
 * shows in the same frame what a held handle of the plot sets (spec FR-043, FR-044).
 *
 * A knob whose setting the card's state names in [EffectUi.automation] stands in its [AutomatedControl] (feature 015, spec
 * FR-008, FR-039, FR-040): it carries the setting's mark and the ring of an armed one, offers "Show automation" and
 * "Record moves", and while the project plays and the setting follows a curve or is being written its pointer is
 * drawn from [controls]' values. The note-value knob of a delay in time with the project is a choice, and has none.
 *
 * [tempo] and [signature] have no default: a composable's default of the value class `Tempo` is built from zero on
 * iOS, which the class refuses.
 */
@Composable
internal fun EffectKnobs(
    effect: EffectUi,
    callbacks: RackCallbacks,
    tempo: Tempo,
    signature: TimeSignature,
    modifier: Modifier = Modifier,
    owner: String = "",
    hold: CardHold = remember { CardHold {} },
    /** The automation the rack's screen shares with its controls (feature 015); without it the knobs are what they were. */
    controls: ControlAutomation = ControlAutomation.None,
) {
    if (effect.type == null) return
    // The controls' lambdas read the effect of the moment through this, so a turning knob recomposes itself alone.
    val current = rememberUpdatedState(effect)
    val index = effect.index
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TembraTheme.spacing.sm)) {
        when (val settings = effect.settings) {
            is DistortionSettings -> {
                TembraChipRow(
                    items = CharacterChips,
                    selectedId = settings.character.choice,
                    onSelect = { choice ->
                        val now = current.value
                        val character = DistortionCharacter.entries.firstOrNull { it.choice == choice }
                        val held = now.settings as? DistortionSettings
                        if (character != null && held != null) callbacks.onChoose(now.id, held.copy(character = character))
                    },
                    accent = ChipAccent.Primary,
                    testTag = chipRowTag(index),
                )
                SettingKnobs(DistortionSettings.Settings, current, callbacks, owner, hold, controls)
            }
            is EqSettings -> {
                val band = effect.editedBand
                val edited = settings.bands.getOrNull(band)
                if (edited != null) {
                    TembraChipRow(
                        items = BandTypeChips,
                        selectedId = edited.type.choice,
                        onSelect = { choice ->
                            val now = current.value
                            val type = EqBandType.entries.firstOrNull { it.choice == choice }
                            val held = now.settings as? EqSettings
                            if (type != null && held != null) callbacks.onChoose(now.id, held.withBand(now.editedBand) { it.copy(type = type) })
                        },
                        accent = ChipAccent.Primary,
                        testTag = chipRowTag(index),
                    )
                    if (edited.type.hasSlope) {
                        TembraChipRow(
                            items = SlopeChips,
                            selectedId = edited.slope.choice,
                            onSelect = { choice ->
                                val now = current.value
                                val slope = EqSlope.entries.firstOrNull { it.choice == choice }
                                val held = now.settings as? EqSettings
                                if (slope != null && held != null) callbacks.onChoose(now.id, held.withBand(now.editedBand) { it.copy(slope = slope) })
                            },
                            accent = ChipAccent.Primary,
                            testTag = chipRowTag(index),
                        )
                    }
                    // Keyed by the band: another band's three knobs are other knobs, which start where that band stands.
                    key(band) {
                        SettingKnobs(
                            settings = EqSettings.settingsOf(band),
                            current = current,
                            callbacks = callbacks,
                            owner = owner,
                            hold = hold,
                            controls = controls,
                            band = band,
                            gainUsed = edited.type.hasGain,
                            widthUsed = edited.type.hasWidth,
                        )
                    }
                }
            }
            is CompressorSettings -> SettingKnobs(CompressorSettings.Settings, current, callbacks, owner, hold, controls)
            is ReverbSettings -> SettingKnobs(ReverbSettings.Settings, current, callbacks, owner, hold, controls)
            is DelaySettings -> {
                val spacing = TembraTheme.spacing
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides spacing.touchTargetMin) {
                    // The gap between two chips is the one `TembraChipRow` keeps between its own.
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs + spacing.xs / 2), verticalAlignment = Alignment.CenterVertically) {
                        ToggleChip(
                            label = EffectsCopy.sync,
                            checked = settings.sync,
                            onCheckedChange = { on ->
                                val now = current.value
                                (now.settings as? DelaySettings)?.let { callbacks.onChoose(now.id, it.withSync(on, tempo, signature)) }
                            },
                            testTag = EffectsTestTags.chip(index, CHOICE_SYNC),
                        )
                        ToggleChip(
                            label = EffectsCopy.pingPong,
                            checked = settings.pingPong,
                            onCheckedChange = { on ->
                                val now = current.value
                                (now.settings as? DelaySettings)?.let { callbacks.onChoose(now.id, it.copy(pingPong = on)) }
                            },
                            testTag = EffectsTestTags.chip(index, CHOICE_PING_PONG),
                        )
                    }
                }
                SettingKnobs(DelaySettings.Settings, current, callbacks, owner, hold, controls, noteTime = settings.sync)
            }
            is UnknownEffectSettings -> Unit
        }
    }
}

/**
 * The knobs of [settings] in their order, wrapping into further rows. [band] names the equaliser's band in each knob's
 * description; [gainUsed] and [widthUsed] make that band's Gain and Width unavailable for a type without them; with
 * [noteTime] the delay's Time is the note-value knob.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingKnobs(
    settings: List<EffectSetting>,
    current: State<EffectUi>,
    callbacks: RackCallbacks,
    owner: String,
    hold: CardHold,
    controls: ControlAutomation,
    band: Int? = null,
    gainUsed: Boolean = true,
    widthUsed: Boolean = true,
    noteTime: Boolean = false,
) {
    val spacing = TembraTheme.spacing
    val effect = current.value
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        for (setting in settings) {
            val description = EffectsCopy.control(owner, effect.name, band?.let { EffectsCopy.bandName(it + 1) }, setting.name)
            val testTag = EffectsTestTags.knob(effect.index, tagOf(setting))
            if (noteTime && setting === DelaySettings.Time) {
                NoteKnob(current, callbacks, description, testTag, hold)
            } else {
                // What the card shows: the curve's value at the playhead for a setting that follows one. A turn is built from the stored settings.
                val value = setting.valueIn(effect.shown)
                val key = remember(setting) { SettingKey.of(setting) }
                val automation = effect.automation[key]
                // The setting's source, asked for once: the knob reads it on its own travel and the value under it in its unit, each in its draw phase.
                val source = remember(controls, automation) { automation?.let { controls.liveOf(it) } }
                val live = remember(source, setting) { source?.let { LiveValue { frameNanos -> travelOf(setting, it.read(frameNanos)) } } }
                val written = remember(source, setting) { source?.let { LiveReadout(it, EffectSettingScale.of(setting)) } }
                val knob = @Composable {
                    KnobField(
                        name = setting.name,
                        readout = setting.format(value),
                        travel = setting.travelOf(value),
                        onTravel = { travel ->
                            val now = current.value
                            val next = setting.withValue(now.settings, setting.valueOf(travel))
                            hold.asked(next, from = now.settings)
                            // The value the setting holds already is no step of its own; where the knob's curve held it elsewhere, it is the hand's return there.
                            if (next == now.settings) callbacks.onReturn(now.id, key) else callbacks.onAdjust(now.id, next)
                        },
                        onSettled = callbacks.onSettled,
                        onStepped = callbacks.onStepSettled,
                        description = description,
                        home = setting.travelOf(setting.default),
                        enabled = when (setting.id) {
                            GAIN -> gainUsed
                            WIDTH -> widthUsed
                            else -> true
                        },
                        testTag = testTag,
                        words = setting.words(value),
                        step = remember(setting) { travelStep(setting, page = false) },
                        page = remember(setting) { travelStep(setting, page = true) },
                        onHeld = hold.onHeld,
                        onSingleStep = hold.onSingleStep,
                        followsAtOnce = hold.held,
                        live = live,
                        written = written,
                        // When the setting's automation goes on, its knob glides to the curve (spec FR-042).
                        followsCurve = automation?.followsCurve,
                    )
                }
                if (automation == null) {
                    knob()
                } else {
                    AutomatedControl(automation = automation, controls = controls, content = knob)
                }
            }
        }
    }
}

/** [value] of [setting] on the knob's travel; not a number stays one, which a knob reads as "no value at this frame". */
private fun travelOf(setting: EffectSetting, value: Float): Float = if (value.isNaN()) value else setting.travelOf(value)

/**
 * The delay's Time while it is in time with the project (spec FR-034): the ten note values from the shortest to the
 * longest across the knob's travel, one per step and per page, the quarter note its home. A turn within the same note
 * value reports nothing.
 */
@Composable
private fun NoteKnob(
    current: State<EffectUi>,
    callbacks: RackCallbacks,
    description: String,
    testTag: String,
    hold: CardHold,
) {
    val note = (current.value.settings as? DelaySettings)?.note ?: return
    KnobField(
        name = EffectsCopy.time,
        readout = note.label,
        travel = NotesByLength.indexOf(note) * NOTE_STEP,
        onTravel = { travel ->
            val now = current.value
            val held = now.settings as? DelaySettings
            val turned = NotesByLength[(travel / NOTE_STEP).roundToInt().coerceIn(0, NotesByLength.lastIndex)]
            if (held != null && turned != held.note) {
                val next = held.copy(note = turned)
                hold.asked(next, from = held)
                callbacks.onAdjust(now.id, next)
            }
        },
        onSettled = callbacks.onSettled,
        onStepped = callbacks.onStepSettled,
        description = description,
        home = NotesByLength.indexOf(NoteValue.Quarter) * NOTE_STEP,
        testTag = testTag,
        step = NOTE_STEP,
        page = NOTE_STEP,
        onHeld = hold.onHeld,
        onSingleStep = hold.onSingleStep,
        followsAtOnce = hold.held,
    )
}

/**
 * One of the delay's two modes: a chip that is on or off by itself, where [TembraChipRow] is one choice among several.
 * The same 32 dp chip in a 44 dp target, filled with the lavender container while on; hover raises its label and tints
 * its area, keyboard focus draws the `primary` ring.
 */
@Composable
private fun RowScope.ToggleChip(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, testTag: String) {
    val spacing = TembraTheme.spacing
    val colors = TembraTheme.colors
    val motion = TembraTheme.motion
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val fill = animateColorAsState(
        targetValue = if (checked) colors.primaryContainer else colors.surfaceContainerHigh,
        animationSpec = tween(motion.effectiveDuration, easing = motion.standardEasing),
        label = "toggleChipFill",
    )
    val content = when {
        checked -> colors.onPrimaryContainer
        hovered || pressed -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    val ring = spacing.focusRingWidth
    val ringColor = colors.primary
    Box(
        modifier = Modifier
            .weight(1f)
            .testTag(testTag)
            .focusIdentity(testTag)
            .hoverArea(hovered, TembraShapes.small)
            .pointerHoverIcon(PointerIcon.Hand)
            .toggleable(value = checked, interactionSource = source, indication = null, role = Role.Checkbox, onValueChange = onCheckedChange)
            .minimumInteractiveComponentSize(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = spacing.chipHeight)
                .drawBehind {
                    val radius = CornerRadius(TembraShapes.default.toPx())
                    drawRoundRect(color = fill.value, cornerRadius = radius)
                    if (focused) drawFocusRing(ringColor, ring.toPx(), radius)
                }
                .padding(horizontal = spacing.xs),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = label, style = TembraTheme.typography.labelMedium, color = content, textAlign = TextAlign.Center)
        }
    }
}

/**
 * [setting]'s step, or its page when [page] (spec FR-019: 0.5 dB and 6 dB, 1 % and 10 %, a semitone and an octave, a
 * hundredth and a tenth of the travel), as a share of the knob's travel. It is the same share wherever the knob
 * stands, because decibels and percentages are laid out in equal parts and pitches with the same travel for every
 * doubling; it is measured at the middle of the travel.
 */
private fun travelStep(setting: EffectSetting, page: Boolean): Float {
    val middle = setting.valueOf(MIDDLE)
    val moved = if (page) setting.page(middle) else setting.step(middle)
    return abs(setting.travelOf(moved) - setting.travelOf(middle))
}

/** What ends a knob's tag: the setting's key in the document, and `time` for the delay's one Time knob in both of its modes, as its plot's handle. */
private fun tagOf(setting: EffectSetting): String = if (setting === DelaySettings.Time) TIME else setting.id

/** The tag of a card's chip rows, which each chip's tag continues with its choice (`effects.chip.0` and `effects.chip.0.tube`). */
private fun chipRowTag(index: Int): String = EffectsTestTags.chip(index, "").removeSuffix(".")

private val CharacterChips = DistortionCharacter.entries.map { ChipSpec(it.choice, it.label) }
private val BandTypeChips = EqBandType.entries.map { ChipSpec(it.choice, it.label) }
private val SlopeChips = EqSlope.entries.map { ChipSpec(it.choice, it.label) }

/** The ten note values from the shortest to the longest: the order the Time knob and its plot's handle step through. */
private val NotesByLength = NoteValue.entries.sortedBy { it.quarterNotes }
private val NOTE_STEP = 1f / (NotesByLength.size - 1)

private const val MIDDLE = 0.5f
private const val GAIN = "gain"
private const val WIDTH = "width"
private const val TIME = "time"
private const val CHOICE_SYNC = "sync"
private const val CHOICE_PING_PONG = "pingPong"
