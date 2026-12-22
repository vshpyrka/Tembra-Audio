package audio.tembra.ui.pads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.project.GainDb
import audio.tembra.ui.designsystem.Fader
import audio.tembra.ui.designsystem.FaderForm
import audio.tembra.ui.designsystem.FaderScale
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.components.MuteSoloButton

/**
 * A sound's controls (feature 014, contracts/pads-ui.md §7; spec FR-033, FR-048): M and S as a track header's are,
 * lit in the track's [tint]; the sound's level, the design system's fader in its compact form with a track gain's
 * scale and readout; and the sound's menu. They stand in one line, each a target of 44 dp with its 36 dp drawing in
 * the middle, so the drawings are 8 dp apart: after a sound's pad in its grid row and beside the selected sound's
 * name in the focus form. [levelInRow] is the layout's verdict on the
 * room ([PadsForm]): with it the level stands between S and the menu, without it the level is the menu's "Level…".
 *
 * M and S call [onMute] and [onSolo], each one undo step. The level calls [onGain] with decibels while it moves, what
 * is below the fader's floor as silence, and [onGainEnd] when a gesture ends, a double tap to 0 dB too. The menu's
 * "Fill" choices call [onFill] with their step count and its "Clear" [onClear] (FR-059). While not [enabled] the four
 * show their state and take nothing.
 */
@Composable
internal fun SoundControls(
    sound: SoundUi,
    tint: Color,
    levelInRow: Boolean,
    onMute: () -> Unit,
    onSolo: () -> Unit,
    onGain: (Float) -> Unit,
    onGainEnd: () -> Unit,
    onFill: (every: Int) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val target = TembraTheme.spacing.touchTargetMin
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        MuteSoloButton(
            letter = MUTE_LETTER,
            description = PadsCopy.mute,
            checked = sound.muted,
            tint = tint,
            onCheckedChange = { onMute() },
            size = SoundToggle,
            testTag = PadsTestTags.soundMute(sound.sound),
            enabled = enabled,
            target = target,
        )
        MuteSoloButton(
            letter = SOLO_LETTER,
            description = PadsCopy.solo,
            checked = sound.soloed,
            tint = tint,
            onCheckedChange = { onSolo() },
            size = SoundToggle,
            testTag = PadsTestTags.soundSolo(sound.sound),
            enabled = enabled,
            target = target,
        )
        if (levelInRow) {
            // The level gives way where whole pixels do not add up to the row (a density that is no whole number):
            // the three targets beside it keep their 44 dp, the bar is a pixel or two narrower. The weight is on a box
            // of its own because the fader puts a caller's modifier inside its tooltip's box, where a row cannot see it.
            Box(Modifier.weight(1f, fill = false)) {
                SoundLevel(
                    sound = sound,
                    onGain = onGain,
                    onGainEnd = onGainEnd,
                    modifier = Modifier.padding(horizontal = (target - SoundToggle) / 2).width(SoundLevelWidth).height(target),
                    enabled = enabled,
                )
            }
            SoundMenu(sound, onFill, onClear, enabled = enabled)
        } else {
            // In the sheet the level takes the sheet's width: a longer throw than a row has.
            SoundMenu(sound, onFill, onClear, enabled = enabled) { SoundLevel(sound, onGain, onGainEnd, Modifier.fillMaxWidth().height(target), enabled) }
        }
    }
}

/** A sound's level: the compact fader over a track gain's range, named "Snare level", its readout "−2.4dB" or "−∞". */
@Composable
private fun SoundLevel(sound: SoundUi, onGain: (Float) -> Unit, onGainEnd: () -> Unit, modifier: Modifier, enabled: Boolean) {
    val gain = GainDb.clamped(sound.gainDb)
    Fader(
        value = FaderScale.Gain.valueOf(gain),
        onValue = { value -> onGain(FaderScale.Gain.gainOf(value).value) },
        onSettled = onGainEnd,
        description = PadsCopy.soundLevel(sound.name),
        readout = gain.readout,
        modifier = modifier,
        scale = FaderScale.Gain,
        testTag = PadsTestTags.soundLevel(sound.sound),
        section = null,
        form = FaderForm.Compact,
        enabled = enabled,
    )
}

/** The drawn square of M and of S, as on a track's header. */
private val SoundToggle: Dp = 36.dp

/** The level's bar in a row: what [PadsLayout.LevelWidth] leaves between its neighbours' drawings, 8 dp from each. */
private val SoundLevelWidth: Dp = PadsLayout.LevelWidth - 8.dp
private const val MUTE_LETTER = "M"
private const val SOLO_LETTER = "S"
