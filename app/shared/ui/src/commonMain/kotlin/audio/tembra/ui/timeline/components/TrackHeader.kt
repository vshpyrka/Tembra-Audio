package audio.tembra.ui.timeline.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import audio.tembra.core.project.GainDb
import audio.tembra.ui.session.InputTelemetry
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.designsystem.focusIdentity
import audio.tembra.ui.designsystem.onSecondaryClick
import audio.tembra.ui.designsystem.pointerMenuAnchor
import audio.tembra.ui.designsystem.pointerMenuItem
import audio.tembra.ui.designsystem.rememberPointerMenuAnchor
import audio.tembra.ui.theme.TembraIcon
import audio.tembra.ui.theme.TembraIcons
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCopy
import audio.tembra.ui.timeline.TimelineTestTags
import audio.tembra.ui.timeline.TrackUi
import audio.tembra.ui.transport.TransportButton

/**
 * The expanded track header (contracts/timeline-screen.md; the arranger tablet screen): the pinned 200 dp column
 * beside the lane with the colour dot, name, arm toggle and menu on the first row, the gain readout with the pan under
 * it (feature 012, spec FR-007), M, S and the chevron that opens the inline settings on the second (spec FR-041). The
 * instrument label lives in the description and the settings: feature 010's arm toggle left the second row no room for
 * the readout (16 dp), so the arm took the chip's place. Tapping the header selects the track.
 */
@Composable
internal fun TrackHeader(
    track: TrackUi,
    index: Int,
    selected: Boolean,
    expanded: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onSelect: () -> Unit,
    onMute: (Boolean) -> Unit,
    onSolo: (Boolean) -> Unit,
    onGain: (GainDb) -> Unit,
    onExpand: (Boolean) -> Unit,
    onSettings: () -> Unit,
    onAddAudio: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    /** The menu's "Effects": the track's settings with its rack in view (feature 013, spec FR-057). */
    onEffects: () -> Unit = {},
    onArm: (Boolean) -> Unit = {},
    /** A drum track's button and its menu's "Drum sequencer" and "Add pattern" (feature 014, spec FR-010, FR-011). */
    onPads: () -> Unit = {},
    onAddPattern: () -> Unit = {},
    /** False while a count-in or a take runs: the ways into the sequencer and "Add pattern" are unavailable (spec FR-013). */
    canOpenPads: Boolean = true,
    /** False while a take runs: Move up, Move down and Delete track are unavailable (feature 010, spec FR-018). */
    canReorder: Boolean = true,
    /** The armed track's input, read per frame by the meter beneath row 2 (feature 010, spec FR-005); null leaves it out. */
    inputTelemetry: InputTelemetry? = null,
    onResetClip: () -> Unit = {},
    menuOpen: Boolean,
    onMenuOpen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = TembraTheme.colors
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val tint = daw.trackTints[track.colorIndex % daw.trackTints.size]
    // A secondary click anywhere on the header opens the track menu at the pointer (feature 011, spec FR-012).
    val density = LocalDensity.current
    val menuAnchor = rememberPointerMenuAnchor()
    var menuOffset by remember { mutableStateOf(DpOffset.Zero) }
    Box(
        modifier = modifier
            .width(spacing.headerColumnWidth)
            .fillMaxHeight()
            .background(if (selected) daw.surfaceLevel2 else daw.surfaceLevel1)
            .testTag(TimelineTestTags.header(index))
            // Keyboard focus follows the track, not the row index or the form (feature 011, spec FR-007).
            .focusIdentity("timeline.track.${track.id.value}")
            .pointerMenuItem(menuAnchor)
            .onSecondaryClick(track.id) { position ->
                PerfTrace.section(PerfSection.TIMELINE_CONTEXT_MENU) {
                    menuOffset = menuAnchor.offsetFor(position, density)
                    onMenuOpen(true)
                }
            }
            .pointerHoverIcon(PointerIcon.Hand).selectable(selected = selected, role = Role.Button, onClick = onSelect)
            .semantics { contentDescription = track.description },
    ) {
    // The input meter lies along the bottom edge, in the column's bottom padding, so the header keeps its height (spec
    // FR-005; T099: the 96 dp lane holds the two 44 dp rows and the padding with nothing to spare, so a bar placed in
    // the column's flow beneath the gain row was measured at 0 dp and never drawn).
    if (track.armed && inputTelemetry != null) {
        InputMeter(
            telemetry = inputTelemetry,
            armed = true,
            onResetClip = onResetClip,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = spacing.sm),
            height = spacing.meterHeightExpanded,
            testTag = TimelineTestTags.meter(index),
            clipTestTag = TimelineTestTags.clipIndicator(index),
        )
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = spacing.sm, vertical = spacing.xs),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            val leadColor = if (track.audible) tint else tint.copy(alpha = DimmedAlpha)
            if (track.label != null) {
                Icon(
                    imageVector = TembraIcons.vector(InstrumentGlyphs.of(track.label)),
                    contentDescription = null,
                    tint = leadColor,
                    modifier = Modifier.size(LeadIconSize),
                )
            } else {
                Box(Modifier.size(DotSize).background(leadColor, CircleShape))
            }
            Text(
                text = track.name,
                style = TembraTheme.typography.labelLarge,
                color = if (track.audible) colors.onSurface else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // The arm toggle on the first row (feature 012 moved it up from the second: the readout there had 16 dp left
            // beside the three toggles and the chevron; the instrument label stays in the description and the settings).
            // A drum track is never armed (feature 014, spec FR-010, FR-013): the way into the sequencer stands in its place.
            if (track.drum) {
                PadsButton(trackTint = tint, onClick = onPads, size = SmallToggle, enabled = canOpenPads, testTag = TimelineTestTags.pads(index))
            } else {
                ArmButton(armed = track.armed, trackTint = tint, onToggle = onArm, size = SmallToggle, testTag = TimelineTestTags.arm(index))
            }
            TrackMenu(
                expanded = menuOpen,
                isFirst = isFirst,
                isLast = isLast,
                onDismiss = { onMenuOpen(false) },
                onSettings = onSettings,
                onEffects = onEffects,
                onAddAudio = onAddAudio,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onDelete = onDelete,
                testTag = TimelineTestTags.TRACK_MENU,
                canReorder = canReorder,
                effectCount = track.effectCount,
                offset = menuOffset,
                drum = track.drum,
                onPads = onPads,
                onAddPattern = onAddPattern,
                canOpenPads = canOpenPads,
            ) {
                TransportButton(
                icon = TembraIcon.MoreVert,
                description = TRACK_MENU_DESCRIPTION,
                onClick = {
                    menuOffset = DpOffset.Zero
                    onMenuOpen(true)
                },
                modifier = Modifier.pointerMenuAnchor(menuAnchor),
                testTag = TimelineTestTags.trackMenu(index),
            )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            // The gain with the pan under it (feature 012, spec FR-007): the 200 dp column holds no further control here.
            GainReadout(gain = track.gainDb, onGain = onGain, modifier = Modifier.weight(1f), testTag = TimelineTestTags.gain(index), caption = track.pan.readout)
            MuteSoloButton(letter = "M", description = MUTE_DESCRIPTION, checked = track.muted, tint = tint, onCheckedChange = onMute, size = SmallToggle, testTag = TimelineTestTags.mute(index))
            MuteSoloButton(letter = "S", description = SOLO_DESCRIPTION, checked = track.soloed, tint = tint, onCheckedChange = onSolo, size = SmallToggle, testTag = TimelineTestTags.solo(index))
            TransportButton(
                icon = if (expanded) TembraIcon.ExpandLess else TembraIcon.ExpandMore,
                description = if (expanded) COLLAPSE_SETTINGS else TimelineCopy.trackSettings,
                onClick = { onExpand(!expanded) },
                testTag = TimelineTestTags.chevron(index),
            )
        }
    }
    }
}

internal const val COLLAPSE_SETTINGS = "Collapse track settings"
private val SmallToggle = androidx.compose.ui.unit.Dp(36f)
