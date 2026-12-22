package audio.tembra.ui.pads

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import audio.tembra.ui.theme.DawColors

/**
 * The colours of a step (feature 014, data-model §6; spec FR-040, FR-070), all the design system's own. An empty step
 * lies on [ground], and on [groundAlternate] in every second beat (the beats' shading), inside an [outline]. A hit is
 * a [hit] fill whose height says its level, [pulse] is what it moves towards as it sounds, and [accentMark] is the
 * mark an Accent carries at its top. No lighter surface is a step's ground: the hit keeps 3:1 against these two only.
 */
@Immutable
internal data class StepColors(
    val ground: Color,
    val groundAlternate: Color,
    val outline: Color,
    val hit: Color,
    val pulse: Color,
    val accentMark: Color,
    val sounding: Color,
    val number: Color,
) {
    companion object {
        fun of(daw: DawColors, scheme: ColorScheme): StepColors = StepColors(
            ground = daw.surfaceLevel1,
            groundAlternate = daw.canvasLevel0,
            outline = daw.surfaceLevel2Border,
            hit = daw.winePadActive,
            pulse = daw.roseLight,
            accentMark = daw.roseLight,
            sounding = daw.playhead,
            number = scheme.onSurfaceVariant,
        )
    }
}
