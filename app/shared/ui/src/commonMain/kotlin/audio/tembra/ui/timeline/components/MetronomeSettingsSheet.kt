package audio.tembra.ui.timeline.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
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
import audio.tembra.ui.metronome.MetronomeCopy
import audio.tembra.ui.metronome.components.AccentCells
import audio.tembra.ui.metronome.components.ClickSoundPicker
import audio.tembra.ui.metronome.components.ClickSoundPickerLayout
import audio.tembra.ui.metronome.components.MenuPillLook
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
 * The transport's metronome settings (spec FR-037, FR-038, FR-039; D1), opened fully expanded and scrolling when the
 * window is too short for every row. Each setting is a labelled row: the label at the start of the line, its control
 * at the end, the control wrapping under the label when large fonts leave no room. The rows: the project's tempo
 * read-only ("124 BPM, from the project", tagged `timeline.metronomeSheet.tempo`); the project's time signature, chosen
 * with the metronome's [TimeSignatureMenu] ([onTimeSignature], an undoable project edit; tagged
 * `timeline.metronomeSheet.signature`); the count-in; then the global metronome's click sound, subdivision, accent
 * cells (unlabelled, full width) and style, edited here and stored with the Metronome's own preferences. The accent
 * pattern is the global one laid over the project's signature, as the engine plays it, so the cells follow a signature
 * change at once. Labels are tagged `timeline.metronomeSheet.label.<key>` ([metronomeSheetLabelTag]); only the
 * subdivision's is read aloud, the other controls already announce their own names. The title row ends in the click's
 * on/off switch ([on], [onToggle]; named "Metronome", tagged `timeline.metronomeSheet.switch`): the transport bar's
 * metronome button opens this sheet and the switch is where the click is turned on and off; every other setting stays
 * editable while it is off. Every dropdown in the sheet (signature, count-in, click sound, style) uses the click sound
 * pill's plain look ([MenuPillLook.Plain]). Tagged `timeline.metronomeSheet`.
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
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = colors.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = spacing.pageMargin).padding(bottom = spacing.lg).navigationBarsPadding(),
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
            // One read-only phrase for screen readers.
            SheetRow(
                label = TimelineCopy.tempo,
                labelTag = metronomeSheetLabelTag("tempo"),
                modifier = Modifier
                    .testTag(METRONOME_SHEET_TEMPO_TAG)
                    .clearAndSetSemantics { contentDescription = TimelineCopy.projectTempo(tempo.bpm) },
            ) {
                Row(
                    modifier = Modifier.heightIn(min = spacing.touchTargetMin),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(TimelineCopy.tempoPill(tempo.bpm), style = TembraTheme.typographyExtras.tabularParam, color = colors.onSurfaceVariant)
                    Text(TimelineCopy.fromTheProject, style = TembraTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            SheetRow(label = MetronomeCopy.timeSignature, labelTag = metronomeSheetLabelTag("signature")) {
                TimeSignatureMenu(selected = signature, onSelect = onTimeSignature, testTag = TimelineTestTags.METRONOME_SHEET_SIGNATURE, look = MenuPillLook.Plain)
            }
            // The count-in (feature 010, spec FR-015): a project setting, not an undo step.
            SheetRow(label = TimelineCopy.countIn, labelTag = metronomeSheetLabelTag("countIn")) {
                CountInMenu(value = countIn, enabled = countInEnabled, onSelect = onCountIn)
            }
            SheetRow(label = TimelineCopy.clickSound, labelTag = metronomeSheetLabelTag("sound")) {
                ClickSoundPicker(
                    sound = settings.sound,
                    customSound = customSound,
                    layout = ClickSoundPickerLayout.Dropdown,
                    onSelect = onClickSound,
                    onImportCustom = onImportCustomSound,
                    onReplaceCustom = onImportCustomSound,
                    testTag = METRONOME_SHEET_SOUND_TAG,
                )
            }
            // The tiles are tabs named "1/4", "1/8" with no group name, so this label stays readable aloud.
            SheetRow(label = TimelineCopy.subdivision, labelTag = metronomeSheetLabelTag("subdivision"), announceLabel = true) {
                SubdivisionTiles(selected = settings.subdivision, unit = signature.unit, onSelect = onSubdivision, testTag = METRONOME_SHEET_SUBDIVISION_TAG)
            }
            AccentCells(
                pattern = pattern,
                running = false,
                currentBeat = -1,
                telemetry = BeatTelemetry { -1 },
                onCycle = onCycleBeat,
                modifier = Modifier.fillMaxWidth(),
                testTag = METRONOME_SHEET_CELLS_TAG,
            )
            SheetRow(label = MetronomeCopy.style, labelTag = metronomeSheetLabelTag("style")) {
                StyleMenu(selected = settings.style, onSelect = onStyle, testTag = METRONOME_SHEET_STYLE_TAG, placeholder = TimelineCopy.noStyle, look = MenuPillLook.Plain)
            }
        }
    }
}

/**
 * One labelled row: [label] at the start of the line, [control] at its end; when the line is too narrow (large
 * fonts) the control wraps under the label. The label is silent for screen readers unless [announceLabel], since most
 * controls already announce their own name.
 */
@Composable
private fun SheetRow(
    label: String,
    labelTag: String,
    modifier: Modifier = Modifier,
    announceLabel: Boolean = false,
    control: @Composable () -> Unit,
) {
    val spacing = TembraTheme.spacing
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val labelModifier = Modifier.padding(end = spacing.sm).testTag(labelTag)
        Text(
            text = label,
            style = TembraTheme.typography.bodyLarge,
            color = TembraTheme.colors.onSurface,
            modifier = if (announceLabel) labelModifier else labelModifier.clearAndSetSemantics {},
        )
        control()
    }
}

internal const val METRONOME_SHEET_TAG = "timeline.metronomeSheet"
internal const val METRONOME_SHEET_TEMPO_TAG = "timeline.metronomeSheet.tempo"
internal const val METRONOME_SHEET_SOUND_TAG = "timeline.metronomeSheet.sound"
internal const val METRONOME_SHEET_SUBDIVISION_TAG = "timeline.metronomeSheet.subdivision"
internal const val METRONOME_SHEET_CELLS_TAG = "timeline.metronomeSheet.cells"
internal const val METRONOME_SHEET_STYLE_TAG = "timeline.metronomeSheet.style"

/** The drawn label of the sheet's row [key] (`signature`, `countIn`, `sound`, `subdivision`, `style`, `tempo`). */
internal fun metronomeSheetLabelTag(key: String): String = "$METRONOME_SHEET_TAG.label.$key"
