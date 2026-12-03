package audio.tembra.ui.timeline.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import audio.tembra.core.metronome.ClickSound
import audio.tembra.core.metronome.MetronomeSettings
import audio.tembra.core.metronome.MetronomeStyle
import audio.tembra.core.metronome.Subdivision
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.CountIn
import audio.tembra.ui.metronome.BeatTelemetry
import audio.tembra.ui.metronome.CustomSoundState
import audio.tembra.ui.metronome.components.AccentCells
import audio.tembra.ui.metronome.components.ClickSoundPicker
import audio.tembra.ui.metronome.components.ClickSoundPickerLayout
import audio.tembra.ui.metronome.components.StyleMenu
import audio.tembra.ui.metronome.components.SubdivisionTiles
import audio.tembra.ui.metronome.components.TimeSignatureMenu
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.perf.anchorRoot
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCopy
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.transport.TransportCopy
import audio.tembra.ui.shortcuts.RegisterOverlay

/**
 * The transport's metronome settings (spec FR-037, FR-038, FR-039; D1): the project's tempo read-only ("124 BPM, from
 * the project", tagged `timeline.metronomeSheet.tempo`) beside the project's time signature, chosen here with the
 * metronome's [TimeSignatureMenu] ([onTimeSignature], an undoable project edit; tagged
 * `timeline.metronomeSheet.signature`); then the global metronome's sound, subdivision, accent cells and style,
 * edited here and stored with the Metronome's own preferences. The accent pattern is the global one laid over the
 * project's signature, as the engine plays it, so the cells follow a signature change at once. The title row ends in
 * the click's on/off switch ([on], [onToggle]; named "Metronome", tagged `timeline.metronomeSheet.switch`): the
 * transport bar's metronome button opens this sheet and the switch is where the click is turned on and off; every
 * other setting stays editable while it is off. Tagged `timeline.metronomeSheet`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MetronomeSettingsSheet(
    settings: MetronomeSettings,
    tempo: Tempo,
    signature: TimeSignature,
    onTimeSignature: (TimeSignature) -> Unit,
    onClickSound: (ClickSound) -> Unit,
    onImportCustomSound: () -> Unit,
    onSubdivision: (Subdivision) -> Unit,
    onCycleBeat: (Int) -> Unit,
    onStyle: (MetronomeStyle) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** Whether the click is on, and the switch's callback (the transport's former tap, `onMetronomeToggle`). */
    on: Boolean = false,
    onToggle: () -> Unit = {},
    /** The project's count-in (feature 010, spec FR-015), read-only while a take runs ([countInEnabled], FR-018). */
    countIn: CountIn = CountIn.ONE_BAR,
    countInEnabled: Boolean = true,
    onCountIn: (CountIn) -> Unit = {},
) {
    val spacing = TembraTheme.spacing
    val colors = TembraTheme.colors
    val pattern = settings.style?.pattern(signature) ?: settings.pattern.resizedTo(signature.beats)
    val customSound = settings.customSound?.let { CustomSoundState.Available(it.displayName) } ?: CustomSoundState.None
    RegisterOverlay(onDismiss)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier.anchorRoot().testTag(METRONOME_SHEET_TAG),
        containerColor = colors.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.pageMargin).padding(bottom = spacing.lg).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(TimelineCopy.metronomeSettings, style = TembraTheme.typography.headlineSmall, color = colors.onSurface)
                Switch(
                    checked = on,
                    onCheckedChange = { onToggle() },
                    modifier = Modifier
                        .semantics {
                            contentDescription = TransportCopy.metronome
                            stateDescription = if (on) TransportCopy.stateOn else TransportCopy.stateOff
                        }
                        .testTag(PerfAnchors.TIMELINE_METRONOME_SWITCH),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // One read-only phrase for screen readers; the signature beside it is its own control.
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .testTag(METRONOME_SHEET_TEMPO_TAG)
                        .clearAndSetSemantics { contentDescription = TimelineCopy.projectTempo(tempo.bpm) },
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(TimelineCopy.tempoPill(tempo.bpm), style = TembraTheme.typographyExtras.tabularParam, color = colors.onSurfaceVariant)
                    Text(TimelineCopy.fromTheProject, style = TembraTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                TimeSignatureMenu(selected = signature, onSelect = onTimeSignature, testTag = TimelineTestTags.METRONOME_SHEET_SIGNATURE)
            }
            // The count-in under the signature (feature 010, spec FR-015): a project setting, not an undo step.
            CountInMenu(value = countIn, enabled = countInEnabled, onSelect = onCountIn)
            ClickSoundPicker(
                sound = settings.sound,
                customSound = customSound,
                layout = ClickSoundPickerLayout.Dropdown,
                onSelect = onClickSound,
                onImportCustom = onImportCustomSound,
                onReplaceCustom = onImportCustomSound,
                testTag = METRONOME_SHEET_SOUND_TAG,
            )
            SubdivisionTiles(selected = settings.subdivision, unit = signature.unit, onSelect = onSubdivision, testTag = METRONOME_SHEET_SUBDIVISION_TAG)
            AccentCells(
                pattern = pattern,
                running = false,
                currentBeat = -1,
                telemetry = BeatTelemetry { -1 },
                onCycle = onCycleBeat,
                modifier = Modifier.fillMaxWidth(),
                testTag = METRONOME_SHEET_CELLS_TAG,
            )
            StyleMenu(selected = settings.style, onSelect = onStyle, testTag = METRONOME_SHEET_STYLE_TAG)
        }
    }
}

internal const val METRONOME_SHEET_TAG = "timeline.metronomeSheet"
internal const val METRONOME_SHEET_TEMPO_TAG = "timeline.metronomeSheet.tempo"
internal const val METRONOME_SHEET_SOUND_TAG = "timeline.metronomeSheet.sound"
internal const val METRONOME_SHEET_SUBDIVISION_TAG = "timeline.metronomeSheet.subdivision"
internal const val METRONOME_SHEET_CELLS_TAG = "timeline.metronomeSheet.cells"
internal const val METRONOME_SHEET_STYLE_TAG = "timeline.metronomeSheet.style"
