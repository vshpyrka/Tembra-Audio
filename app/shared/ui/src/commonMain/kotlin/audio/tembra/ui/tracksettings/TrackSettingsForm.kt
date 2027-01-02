package audio.tembra.ui.tracksettings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import audio.tembra.core.project.ProjectNames
import audio.tembra.ui.designsystem.TembraTextField
import audio.tembra.ui.effects.EffectRackSection
import audio.tembra.ui.effects.RackLayout
import audio.tembra.ui.pads.LocalDrumSequencerShown
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.SpectrumTelemetry
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.DeleteTrackDialog
import audio.tembra.ui.timeline.components.GainReadout
import audio.tembra.ui.timeline.components.InstrumentGlyphs
import audio.tembra.ui.timeline.components.InstrumentLabelMenu
import audio.tembra.ui.timeline.components.MuteSoloButton
import audio.tembra.ui.timeline.TimelineCopy

/**
 * The fields of one track (spec FR-020, FR-023 to FR-025, FR-041), shared by the nested screen and the inline row:
 * the name (40 characters, committed when the field loses focus), the instrument label menu, the gain slider with
 * its readout, the pan slider with its readout (feature 012), the M/S toggles, the "Effects" section and "Delete
 * track" behind its confirmation.
 *
 * The "Effects" section is the track's rack (feature 013, spec FR-002, FR-003), in [rackLayout], the form its host
 * derives from its own size; [showHistory] puts Undo and Redo in the section's header where Timeline's toolbar is not
 * on show, [effectTelemetry] feeds a compressor card's meter and [spectrumTelemetry] an equaliser card's spectrum.
 * [viewportHeight] is the height of the host's viewport
 * where the host scrolls the form (the settings screen): a card that puts its plot beside its knobs fits into it, and
 * settings opened at the section ([TrackSettingsUiState.showSection]) keep at least that much from the section's header
 * down, so that the header can stand at the top of what is visible however short the rack is (spec FR-058).
 * [sectionModifier] is the section's own, for a host that needs to know where it lies.
 */
@Composable
internal fun TrackSettingsForm(
    state: TrackSettingsUiState,
    callbacks: TrackSettingsCallbacks,
    rackLayout: RackLayout,
    modifier: Modifier = Modifier,
    effectTelemetry: EffectTelemetry = EffectTelemetry { _, _ -> },
    spectrumTelemetry: SpectrumTelemetry = SpectrumTelemetry.None,
    showHistory: Boolean = false,
    viewportHeight: Dp = Dp.Unspecified,
    sectionModifier: Modifier = Modifier,
) {
    val spacing = TembraTheme.spacing
    val colors = TembraTheme.colors
    val tint = TembraTheme.daw.trackTints[state.colorIndex % TembraTheme.daw.trackTints.size]
    var labelMenuOpen by remember { mutableStateOf(false) }
    var nameHadFocus by remember { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = spacing.pageMargin, vertical = spacing.md).testTag(TrackSettingsTestTags.FORM),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        TembraTextField(
            value = state.nameField,
            onValueChange = callbacks.onName,
            label = TrackSettingsCopy.name,
            maxLength = ProjectNames.MAX_TRACK_NAME,
            testTag = TrackSettingsTestTags.NAME,
            modifier = Modifier.fillMaxWidth().onFocusChanged { focus ->
                if (focus.isFocused) nameHadFocus = true else if (nameHadFocus) {
                    nameHadFocus = false
                    callbacks.onNameCommit()
                }
            },
        )
        InstrumentLabelMenu(
            expanded = labelMenuOpen,
            onDismiss = { labelMenuOpen = false },
            onSelect = { label ->
                labelMenuOpen = false
                callbacks.onLabel(label)
            },
            testTag = TrackSettingsTestTags.LABEL_MENU,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = spacing.touchTargetMin)
                    .testTag(TrackSettingsTestTags.LABEL)
                    .semantics { contentDescription = "${TrackSettingsCopy.label}, ${state.labelText}" }
                    .pointerHoverIcon(PointerIcon.Hand).selectable(selected = labelMenuOpen, role = Role.DropdownList, onClick = { labelMenuOpen = true }),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(TrackSettingsCopy.label, style = TembraTheme.typography.bodyLarge, color = colors.onSurface)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.label?.let { label ->
                        Icon(
                            imageVector = TembraIcons.vector(InstrumentGlyphs.of(label)),
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(spacing.pickerIconSize),
                        )
                    }
                    Text(state.labelText, style = TembraTheme.typography.bodyLarge, color = colors.primary)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            Text(TrackSettingsCopy.gain, style = TembraTheme.typography.bodyLarge, color = colors.onSurface)
            GainSlider(gain = state.gainDb, onGain = callbacks.onGain, modifier = Modifier.weight(1f), testTag = TrackSettingsTestTags.GAIN_SLIDER)
            GainReadout(gain = state.gainDb, onGain = callbacks.onGain, testTag = TrackSettingsTestTags.GAIN)
        }
        // The pan row after the gain (feature 012, spec FR-007): the slider with its readout.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            Text(TrackSettingsCopy.pan, style = TembraTheme.typography.bodyLarge, color = colors.onSurface)
            PanSlider(pan = state.pan, onPan = callbacks.onPan, onSettled = callbacks.onPanSettled, modifier = Modifier.weight(1f), testTag = TrackSettingsTestTags.PAN)
        }
        // A drum track's kit (feature 014, spec FR-011): the row names it and opens the sequencer, where it is chosen. With
        // the drum sequencer hidden (release builds, 2026-12-25) it only names the kit.
        val drumSequencer = LocalDrumSequencerShown.current
        state.kitName?.let { kit ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = spacing.touchTargetMin)
                    .testTag(TrackSettingsTestTags.KIT)
                    .then(
                        if (drumSequencer) {
                            Modifier
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(enabled = state.canOpenPads, role = Role.Button, onClickLabel = TimelineCopy.openDrumSequencer, onClick = callbacks.onOpenPads)
                        } else {
                            Modifier
                        },
                    )
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val active = state.canOpenPads || !drumSequencer
                Text(TimelineCopy.kit(kit), style = TembraTheme.typography.bodyLarge, color = if (active) colors.onSurface else colors.onSurface.copy(alpha = DisabledAlpha))
                if (drumSequencer) {
                    Icon(
                        imageVector = TembraIcons.vector(TembraIcon.GridView),
                        contentDescription = null,
                        tint = if (state.canOpenPads) colors.primary else colors.primary.copy(alpha = DisabledAlpha),
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            MuteSoloButton(letter = "M", description = TrackSettingsCopy.mute, checked = state.muted, tint = tint, onCheckedChange = callbacks.onMute, testTag = TrackSettingsTestTags.MUTE)
            MuteSoloButton(letter = "S", description = TrackSettingsCopy.solo, checked = state.soloed, tint = tint, onCheckedChange = callbacks.onSolo, testTag = TrackSettingsTestTags.SOLO)
        }
        // The rack and what follows it, at least a viewport tall while the settings were opened at the section.
        val fromSection = if (state.showSection != 0 && viewportHeight.isSpecified) Modifier.heightIn(min = viewportHeight) else Modifier
        Column(modifier = Modifier.fillMaxWidth().then(fromSection), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            state.rack?.let { rack ->
                EffectRackSection(
                    rack = rack,
                    callbacks = callbacks.rack,
                    telemetry = effectTelemetry,
                    spectrum = spectrumTelemetry,
                    layout = rackLayout,
                    modifier = sectionModifier,
                    showHistory = showHistory,
                    viewportHeight = viewportHeight,
                )
            }
            TextButton(onClick = callbacks.onDelete, modifier = Modifier.testTag(TrackSettingsTestTags.DELETE)) {
                Text(TrackSettingsCopy.deleteTrack, color = colors.error)
            }
        }
    }
    if (state.confirmDelete) {
        DeleteTrackDialog(trackName = state.name, onConfirm = callbacks.onConfirmDelete, onCancel = callbacks.onDismissDelete)
    }
}

/** Material's alpha for the content of a control that is not available. */
private const val DisabledAlpha = 0.38f
