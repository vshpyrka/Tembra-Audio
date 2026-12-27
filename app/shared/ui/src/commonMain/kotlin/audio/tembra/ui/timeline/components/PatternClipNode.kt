package audio.tembra.ui.timeline.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.designsystem.PointerShapes
import audio.tembra.ui.designsystem.menuOffsetAt
import audio.tembra.ui.designsystem.onSecondaryClick
import audio.tembra.ui.pads.LocalDrumSequencerShown
import audio.tembra.ui.timeline.PatternClipUi
import audio.tembra.ui.timeline.TimelineCopy
import kotlin.math.roundToInt

/**
 * A pattern clip's node over what the lane's canvas draws of it (feature 014, spec FR-018, FR-019; contracts/pads-ui.md
 * §10), tagged [testTag] and announced as "Pattern 2, pattern, Drums, bar 9, 8 bars". A tap selects it at once; a
 * second tap within the double-tap time, or a double click, opens its pattern, so the first tap never waits to learn
 * whether a second follows. Enter on the focused clip, a key's click, selects it, and on the selected clip opens its
 * pattern, as Enter does on Timeline while it is selected. A secondary click selects it and opens its menu at the
 * pointer. The lift and move is the
 * caller's [gesture], the one an audio clip has.
 *
 * [left] and [right] are the clip's edges in lane pixels and [heightPx] the lane's height. While a count-in or a take
 * runs the clip is still selected by a tap, and nothing else ([canEdit], spec FR-013). For assistive technology it
 * carries the actions "Edit pattern", "Duplicate", "Longer by one bar", "Shorter by one bar" and "Delete" (spec FR-067;
 * contracts/pads-ui.md §9) while it can be edited; [onLonger] and [onShorter] act on this clip, selecting it first.
 */
@Composable
internal fun PatternClipNode(
    clip: PatternClipUi,
    trackName: String,
    testTag: String,
    left: Double,
    right: Double,
    heightPx: Float,
    selected: Boolean,
    lifted: Boolean,
    canEdit: Boolean,
    canSplit: Boolean,
    menuOpen: Boolean,
    onMenu: (Boolean) -> Unit,
    onSelect: () -> Unit,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onLonger: () -> Unit,
    onShorter: () -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    onHover: (Boolean) -> Unit,
    gesture: Modifier,
) {
    val density = LocalDensity.current
    val doubleTapMillis = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val description = TimelineCopy.patternClip(clip.name, trackName, clip.startBar, clip.bars)
    val interaction = remember(clip.id) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val hover by rememberUpdatedState(onHover)
    LaunchedEffect(hovered, clip.id) { hover(hovered) }
    val presses = remember(clip.id) { PressTimes() }
    // With the drum sequencer hidden (release builds, 2026-12-25) the clip opens nothing: a double tap and Enter select it.
    val canOpen = canEdit && LocalDrumSequencerShown.current
    var menuOffset by remember { mutableStateOf(DpOffset.Zero) }
    PatternClipMenu(
        expanded = menuOpen,
        canEdit = canEdit,
        canSplit = canSplit && selected,
        onDismiss = { onMenu(false) },
        onEdit = {
            onMenu(false)
            onOpen()
        },
        onDuplicate = {
            onMenu(false)
            onDuplicate()
        },
        onSplit = {
            onMenu(false)
            onSplit()
        },
        onDelete = {
            onMenu(false)
            onDelete()
        },
        modifier = Modifier.offset { IntOffset(left.roundToInt(), 0) },
        offset = menuOffset,
    ) {
        Box(
            modifier = Modifier
                .width(with(density) { (right - left).toFloat().toDp() })
                .height(with(density) { heightPx.toDp() })
                .testTag(testTag)
                .semantics {
                    contentDescription = description
                    this.selected = selected
                    // What the menu and the handle offer, offered without them; nothing while a take runs (FR-013, FR-067).
                    if (canEdit) {
                        customActions = listOfNotNull(
                            if (canOpen) CustomAccessibilityAction(TimelineCopy.editPattern) { true.also { onOpen() } } else null,
                            CustomAccessibilityAction(TimelineCopy.duplicate) { true.also { onDuplicate() } },
                            CustomAccessibilityAction(TimelineCopy.longerByOneBar) { true.also { onLonger() } },
                            CustomAccessibilityAction(TimelineCopy.shorterByOneBar) { true.also { onShorter() } },
                            CustomAccessibilityAction(TimelineCopy.delete) { true.also { onDelete() } },
                        )
                    }
                }
                // Before the click: a right-click opens the menu at the pointer and never selects twice (feature 011).
                .onSecondaryClick(clip.id) { position ->
                    PerfTrace.section(PerfSection.TIMELINE_CONTEXT_MENU) {
                        onSelect()
                        menuOffset = density.menuOffsetAt(position, heightPx.roundToInt())
                        onMenu(true)
                    }
                }
                .pointerHoverIcon(if (lifted) PointerShapes.grabbing else PointerShapes.grab)
                // When each press came down, seen before the click that follows it: the click is told from the second of two.
                .pointerInput(clip.id) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.firstOrNull { it.changedToDown() }?.let { presses.pressed(it.uptimeMillis) }
                        }
                    }
                }
                // A key that clicks, pressed on the focused clip: the click that follows is a key's.
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key in ClickKeys) presses.keyed()
                    false
                }
                .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                    when {
                        // Enter on the selected clip opens it, as Enter does on Timeline while it is selected (FR-018).
                        presses.takeKey() -> if (canOpen && selected) onOpen() else onSelect()
                        canOpen && presses.takeSecond(doubleTapMillis) -> onOpen()
                        else -> onSelect()
                    }
                }
                .then(gesture),
        )
    }
}

/**
 * When the press now handled came down and when the press of the last tap did, for telling a second tap from a first.
 * A plain holder: only the click reads it, nothing draws from it.
 */
private class PressTimes {
    private var down = NONE
    private var tapped = NONE
    private var pending = false
    private var keyed = false

    fun pressed(uptimeMillis: Long) {
        down = uptimeMillis
        pending = true
        keyed = false
    }

    /** A key that clicks went down on the focused clip: the click it makes is a key's, never a second tap. */
    fun keyed() {
        keyed = true
        pending = false
    }

    /** True, once, when the click now being handled is a key's. */
    fun takeKey(): Boolean = keyed.also { keyed = false }

    /**
     * True when the click now being handled follows the tap before it by no more than [withinMillis], press to press;
     * both are then forgotten, so a third tap is a first again. Only a press that became a click counts as the first:
     * one that became a scroll or a lift does not. A click no press came before, a key's, is never a second.
     */
    fun takeSecond(withinMillis: Long): Boolean {
        if (!pending) return false
        pending = false
        val second = tapped != NONE && down - tapped <= withinMillis
        tapped = if (second) NONE else down
        return second
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
    }
}

/** The keys whose press on a focused clickable is its click. */
private val ClickKeys = setOf(Key.Enter, Key.NumPadEnter, Key.DirectionCenter)
