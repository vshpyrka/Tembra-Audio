package audio.tembra.ui.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties

/**
 * Material's dropdown menu in every respect but its place: the list always touches the control that calls it
 * ([AnchoredMenuPosition]), also at the window's foot. [modifier] sizes the list, which scrolls when it is taller.
 *
 * Down and Up move along the entries. `DropdownMenu` does that itself on iOS and `DropdownMenuPopup`, the variant that
 * takes a position, does not, so the list answers the keys here; it holds the pop-up's focus until an entry has it,
 * otherwise the first key would reach nothing.
 */
@Composable
internal fun AnchoredDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = MenuDefaults.shape,
    containerColor: Color = MenuDefaults.containerColor,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        popupPositionProvider = rememberAnchoredMenuPosition(),
        properties = PopupProperties(focusable = true),
    ) {
        val focusManager = LocalFocusManager.current
        val inputModeManager = LocalInputModeManager.current
        val list = remember { FocusRequester() }
        LaunchedEffect(list) { list.requestFocus() }
        Surface(
            modifier = Modifier
                .onKeyEvent { event ->
                    val direction = when (event.key) {
                        Key.DirectionDown -> FocusDirection.Next
                        Key.DirectionUp -> FocusDirection.Previous
                        else -> return@onKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) {
                        inputModeManager.requestInputMode(InputMode.Keyboard)
                        focusManager.moveFocus(direction)
                    }
                    true
                }
                .focusRequester(list)
                .focusTarget(),
            shape = shape,
            color = containerColor,
            shadowElevation = MenuDefaults.ShadowElevation,
        ) {
            Column(
                modifier = modifier.padding(vertical = ListVerticalPadding).verticalScroll(rememberScrollState()),
                content = content,
            )
        }
    }
}

/**
 * Where a dropdown list lies: right under its control, or right above it when there is no room under it, its start edge
 * at the control's (its end edge when it would pass the window's side).
 *
 * Material's own rule leaves a gap for a control near the window's foot. On Android a pop-up is given the window's height
 * without the system bars while its control is placed from the window's very top, and Material holds a list opening
 * upward to the bottom limit too, [margin] above that short height. A control under that limit then fails the check and
 * its list is moved up to the limit, away from it. A list above its control cannot pass the foot, so here only the top
 * limit counts for it. With room on neither side the list keeps inside the limits, over its control, as Material's does.
 */
internal class AnchoredMenuPosition(private val margin: Int) : DropdownMenuPopupPositionProvider {
    /** The corner or edge the list grows from: the one at its control. */
    override var transformOrigin: TransformOrigin by mutableStateOf(TransformOrigin.Center)
        private set

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = horizontal(anchorBounds, windowSize.width, layoutDirection, popupContentSize.width)
        val under = anchorBounds.bottom
        val above = anchorBounds.top - popupContentSize.height
        val lowest = windowSize.height - margin - popupContentSize.height
        val y = when {
            under <= lowest -> under
            above >= margin -> above
            lowest >= margin -> lowest
            else -> (windowSize.height - popupContentSize.height) / 2
        }
        val pivotX = if (popupContentSize.width == 0) 0f else (anchorBounds.center.x - x).toFloat() / popupContentSize.width
        val pivotY = when (y) {
            under -> 0f
            above -> 1f
            else -> 0.5f
        }
        transformOrigin = TransformOrigin(pivotX.coerceIn(0f, 1f), pivotY)
        return IntOffset(x, y)
    }

    private fun horizontal(anchor: IntRect, window: Int, direction: LayoutDirection, width: Int): Int {
        val leftAligned = anchor.left
        val rightAligned = anchor.right - width
        val candidates = if (direction == LayoutDirection.Ltr) listOf(leftAligned, rightAligned) else listOf(rightAligned, leftAligned)
        return candidates.firstOrNull { it >= 0 && it + width <= window } ?: candidates.first().coerceIn(0, (window - width).coerceAtLeast(0))
    }
}

/** The [AnchoredMenuPosition] of one menu, with Material's 48 dp kept free at the window's top and foot. */
@Composable
internal fun rememberAnchoredMenuPosition(): AnchoredMenuPosition {
    val margin = with(LocalDensity.current) { MenuVerticalMargin.roundToPx() }
    return remember(margin) { AnchoredMenuPosition(margin) }
}

private val MenuVerticalMargin = 48.dp

/** Material's padding over the first entry and under the last. */
private val ListVerticalPadding = 8.dp
