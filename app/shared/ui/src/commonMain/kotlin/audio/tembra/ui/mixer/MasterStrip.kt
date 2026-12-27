package audio.tembra.ui.mixer

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import audio.tembra.core.automation.MasterVolumeScale
import audio.tembra.engine.MixSnapshot
import audio.tembra.engine.perf.PerfSection
import audio.tembra.ui.automation.AutomatedControl
import audio.tembra.ui.automation.AutomationCopy
import audio.tembra.ui.automation.ControlAutomation
import audio.tembra.ui.automation.followsCurve
import audio.tembra.ui.automation.rememberDrawnValue
import audio.tembra.ui.designsystem.Fader
import audio.tembra.ui.designsystem.FaderScale
import audio.tembra.ui.designsystem.LevelMeter
import audio.tembra.ui.designsystem.MeterReading
import audio.tembra.ui.effects.EffectsCopy
import audio.tembra.ui.effects.EffectsTestTags
import audio.tembra.ui.theme.TembraTheme
import audio.tembra.ui.timeline.TimelineCallbacks
import audio.tembra.ui.transport.MasterPercentWords
import audio.tembra.ui.transport.TransportCopy
import kotlin.math.roundToInt

/**
 * The master strip (feature 012, spec FR-001, FR-011, FR-012; contracts/mixer-ui.md "MasterStrip"): the strip's frame
 * with the "Master" label, the "FX" button that opens the master's effects (feature 013, spec FR-059; through
 * [TimelineCallbacks.onMasterEffects]), the master volume as a percent fader (feature 009's 0 … 100 % in whole steps,
 * its default 80 % as the fader's home), the summed output's level meter beside it with its own clip latch (reset
 * through [TimelineCallbacks.onResetMasterClip]) and the percentage under them. No knob, no toggles. Pinned at the right
 * of the strip row by the sheet, on the raised surface.
 *
 * The fader is the master volume's control as a track's fader is its volume's (feature 015, spec FR-006, FR-008,
 * FR-039, FR-040; contracts/automation-ui.md §10): with [controls] it stands in its own menu, carries the volume's
 * mark and the ring of an armed volume in its top corner, draws the curve's value at each frame while the project
 * plays, and glides to the curve when the volume's automation goes on. The percentage under it is drawn from the same
 * source at each frame, in the composed words' place and as they are written, so it moves with the handle and nothing
 * composes for it. Without them the strip is what it was.
 */
@Composable
internal fun MasterStrip(
    master: MasterUi,
    callbacks: TimelineCallbacks,
    feed: MeterFeed,
    modifier: Modifier = Modifier,
    /** What the mixer's controls share for their automation (feature 015): the fader's menu and its grip, its playing value, the two facts of the moment. */
    controls: ControlAutomation = ControlAutomation.None,
) {
    val colors = TembraTheme.colors
    val daw = TembraTheme.daw
    val spacing = TembraTheme.spacing
    val reading = remember(feed) { MeterReading.playback(feed.levels, MixSnapshot.MASTER_INDEX) }
    // The fader's source while the project plays and the volume follows a curve or is being written: asked for here,
    // once for the setting, and read by the fader in its draw phase alone (spec FR-040).
    val volumeLive = remember(controls, master.volume) { controls.liveOf(master.volume) }
    val percentStyle = TembraTheme.typographyExtras.tabularParam
    // The percentage's words from the same source, in the middle of their room as the composed ones stand in the
    // strip, and measured as those are, which have no alignment of their own. No tick and no second layout without a
    // source: a volume that follows no curve is the composed text alone.
    val percentDrawn = if (volumeLive != null) {
        rememberDrawnValue(volumeLive, MasterVolumeScale, percentStyle, colors.onSurfaceVariant, centred = true, align = TextAlign.Start, words = MasterPercentWords)
    } else {
        null
    }
    Column(
        modifier = modifier
            .width(MixerStripDefaults.Width)
            .fillMaxHeight()
            .testTag(MixerTestTags.MASTER)
            .focusGroup()
            // The catalogue's Mixer scope for the master: its fader's steps, pages and home (spec FR-028).
            .mixerKeyHandling(remember(master, callbacks) { MasterKeyTargets(master, callbacks) })
            .background(daw.surfaceLevel3)
            .padding(vertical = spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = MixerStripDefaults.LabelHeight), contentAlignment = Alignment.Center) {
            Text(MixerCopy.master, style = TembraTheme.typography.labelMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        // The toggles' row of the track strips, so the master's fader lines up with theirs: it holds the door to the
        // master's rack (feature 013, spec FR-059), as tall as the toggles, so the fader keeps its throw.
        FxButton(
            count = master.effects,
            lit = master.effectsSounding,
            onClick = callbacks.onMasterEffects,
            description = EffectsCopy.masterEffects,
            testTag = EffectsTestTags.MASTER_FX,
        )
        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(spacing.xs, Alignment.CenterHorizontally)) {
            // The fader's own menu; the volume's mark and the ring of an armed one are drawn over the fader, in its top
            // corner, as on a track's strip (feature 015, spec FR-008, FR-039), and nothing of the fader is placed or sized anew.
            AutomatedControl(automation = master.volume, controls = controls, modifier = Modifier.fillMaxHeight()) {
                Fader(
                    value = master.percent.toFloat(),
                    onValue = { callbacks.onMasterVolume(it.roundToInt()) },
                    onSettled = callbacks.onMasterSettled,
                    description = MixerCopy.masterVolume,
                    // The volume's mark is said after its value (spec FR-058); without a curve the readout is as it was.
                    readout = AutomationCopy.marked(TransportCopy.masterVolumeState(master.percent), master.volume.mark, master.volume.armed),
                    modifier = Modifier.fillMaxHeight(),
                    scale = FaderScale.Percent,
                    testTag = MixerTestTags.MASTER_FADER,
                    section = PerfSection.TRANSPORT_MASTER_DRAG,
                    live = volumeLive,
                    // When the volume's automation goes on, the fader glides to its curve (spec FR-042).
                    followsCurve = master.volume.followsCurve,
                )
            }
            LevelMeter(
                reading = reading,
                tick = feed.tick,
                level = feed.mirror.master,
                onResetClip = callbacks.onResetMasterClip,
                modifier = Modifier.fillMaxHeight(),
                testTag = MixerTestTags.MASTER_METER,
                clipTestTag = MixerTestTags.MASTER_CLIP,
            )
        }
        Box(Modifier.fillMaxWidth().heightIn(min = MixerStripDefaults.LabelHeight), contentAlignment = Alignment.Center) {
            // The composed words keep their room in either case; with a source they are not drawn and the source's are, in their place.
            Text(
                TransportCopy.masterVolumePercent(master.percent),
                modifier = percentDrawn?.modifier ?: Modifier,
                style = percentStyle,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
