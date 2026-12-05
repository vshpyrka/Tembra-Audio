package audio.tembra.ui.tuner

import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlin.test.Test
import kotlinx.coroutines.runBlocking

/** The phone form's icon-only loop toggle names itself in a tooltip on hover (spec 003 FR-024). */
@OptIn(ExperimentalTestApi::class)
class LoopToneButtonTest {

    @Test
    fun hoverShowsTheTooltipNamingTheToggle() = runComposeUiTest {
        val source = MutableInteractionSource()
        setContent {
            TembraTheme {
                LoopToneButton(checked = false, onCheckedChange = {}, interactionSource = source)
            }
        }
        // The button's own name is a content description, not text: only the tooltip adds a text node.
        onNodeWithText(TunerCopy.loopTone).assertDoesNotExist()
        runBlocking { source.emit(HoverInteraction.Enter()) }
        waitForIdle()
        onNodeWithText(TunerCopy.loopTone).assertExists()
    }
}
