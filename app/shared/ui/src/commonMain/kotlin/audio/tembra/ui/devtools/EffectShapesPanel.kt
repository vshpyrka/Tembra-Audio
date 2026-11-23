package audio.tembra.ui.devtools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectSetting
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.plot.CompressorPlot
import audio.tembra.core.effects.plot.DelayPlot
import audio.tembra.core.effects.plot.DistortionPlot
import audio.tembra.core.effects.plot.EqPlot
import audio.tembra.core.effects.plot.PlotFrame
import audio.tembra.core.effects.plot.ReverbPlot
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.ui.effects.PlotCanvas
import audio.tembra.ui.effects.PlotDefaults
import audio.tembra.ui.effects.drawPlotGround
import audio.tembra.ui.effects.drawPlotPicture
import audio.tembra.ui.effects.rememberPlotStyle
import audio.tembra.ui.theme.TembraTheme

/**
 * The gallery's second panel (feature 013, contracts/curve-toolkit.md §C; spec FR-042): the five effect shapes, each
 * the picture its plot mathematics fills from a settings value held here and moved by one plain slider. No project, no
 * session, no engine and no rack stand behind them: a shape is `core.effects.plot`'s `fill` drawn through the curve
 * toolkit, by the same frame drawing an effect's plot uses, so the gallery shows the curves the cards show.
 */
@Composable
internal fun EffectShapesPanel(modifier: Modifier = Modifier) {
    GalleryPanel(heading = CurveGalleryCopy.shapesHeading, hint = CurveGalleryCopy.shapesHint, modifier = modifier) {
        DistortionShape()
        EqualiserShape()
        CompressorShape()
        ReverbShape()
        DelayShape()
    }
}

/** The distortion's curve of the sound going out against the sound coming in, bent by Drive. */
@Composable
private fun DistortionShape() {
    var settings by remember { mutableStateOf(DistortionSettings()) }
    EffectShape(
        type = EffectType.Distortion,
        fill = { frame -> DistortionPlot.fill(settings, frame) },
        description = { DistortionPlot.describe(settings) },
        setting = DistortionSettings.Drive,
        label = DistortionSettings.Drive.name,
        value = { settings.drive },
        onValueChange = { settings = settings.copy(drive = it) },
    )
}

/** The equaliser's level change against pitch, with the bell of its second band raised and lowered by that band's gain. */
@Composable
private fun EqualiserShape() {
    var settings by remember { mutableStateOf(EqSettings.Default) }
    EffectShape(
        type = EffectType.ParametricEq,
        fill = { frame -> EqPlot.fill(settings, frame) },
        description = { EqPlot.describe(settings) },
        setting = EqSettings.gain(SHOWN_BAND),
        label = CurveGalleryCopy.bandGain(SHOWN_BAND + 1),
        value = { EqSettings.gain(SHOWN_BAND).valueIn(settings) },
        onValueChange = { gain -> settings = settings.withBand(SHOWN_BAND) { it.copy(gainDb = gain) } },
        gridLabels = EqPlot.gridLabels,
    )
}

/** The compressor's level out against level in, its knee moved along the diagonal by Threshold. */
@Composable
private fun CompressorShape() {
    var settings by remember { mutableStateOf(CompressorSettings()) }
    EffectShape(
        type = EffectType.Compressor,
        fill = { frame -> CompressorPlot.fill(settings, frame) },
        description = { CompressorPlot.describe(settings) },
        setting = CompressorSettings.Threshold,
        label = CompressorSettings.Threshold.name,
        value = { settings.thresholdDb },
        onValueChange = { settings = settings.copy(thresholdDb = it) },
    )
}

/** The reverb's ring falling after its pre-delay, as long as Decay. */
@Composable
private fun ReverbShape() {
    var settings by remember { mutableStateOf(ReverbSettings()) }
    EffectShape(
        type = EffectType.Reverb,
        fill = { frame -> ReverbPlot.fill(settings, frame) },
        description = { ReverbPlot.describe(settings) },
        setting = ReverbSettings.Decay,
        label = ReverbSettings.Decay.name,
        value = { settings.decaySeconds },
        onValueChange = { settings = settings.copy(decaySeconds = it) },
    )
}

/** The delay's echoes and the curve through their tops, falling as fast as Feedback lets them, at 120 BPM in 4/4. */
@Composable
private fun DelayShape() {
    var settings by remember { mutableStateOf(DelaySettings()) }
    EffectShape(
        type = EffectType.Delay,
        fill = { frame -> DelayPlot.fill(settings, Tempo.Default, TimeSignature.Default, frame) },
        description = { DelayPlot.describe(settings) },
        setting = DelaySettings.Feedback,
        label = DelaySettings.Feedback.name,
        value = { settings.feedback },
        onValueChange = { settings = settings.copy(feedback = it) },
        gridLabels = remember { DelayPlot.gridLabels(DelaySettings()) },
    )
}

/**
 * One effect's shape under its name, with the slider that moves it. [fill] writes the effect's picture into the frame
 * the shape keeps and [description] says it in words; both read the settings their caller holds, here in the draw phase
 * and in the semantics, and [value] in the slider alone, so a drag draws the picture again and composes only the
 * slider. The picture is drawn as an effect's plot draws its frame: the ground with the grid and its [gridLabels], then
 * the curves, bars and markers through `CurvePath`, into paths the shape remembers. [setting] gives the slider its
 * range and its readout; it is called [label] under the picture and "<effect>, <label>" by a screen reader.
 */
@Composable
private fun EffectShape(
    type: EffectType,
    fill: (PlotFrame) -> Unit,
    description: () -> String,
    setting: EffectSetting,
    label: String,
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    gridLabels: List<String> = emptyList(),
) {
    val style = rememberPlotStyle()
    val canvas = remember { PlotCanvas() }
    val frame = remember { PlotFrame() }
    val measurer = rememberTextMeasurer()
    val labels = remember(gridLabels, style, measurer) { gridLabels.map { measurer.measure(it, style.labelStyle) } }
    val name = CurveGalleryCopy.effect(type)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(TembraTheme.spacing.sm)) {
        Text(text = name, style = TembraTheme.typography.labelLarge, color = TembraTheme.colors.onSurface)
        Box(
            Modifier
                .fillMaxWidth()
                .height(PlotDefaults.Height)
                .testTag(CurveGalleryTestTags.shape(type))
                .semantics { contentDescription = description() }
                .drawBehind {
                    canvas.transform.set(size.width, size.height, style.paddingLeft, style.paddingTop, style.paddingRight, style.paddingBottom)
                    fill(frame)
                    drawPlotGround(frame, canvas, style, labels)
                    drawPlotPicture(frame, type, canvas, style)
                },
        )
        GallerySlider(
            label = label,
            value = value,
            onValueChange = onValueChange,
            valueRange = setting.range,
            readout = { setting.format(it) },
            testTag = CurveGalleryTestTags.shapeSlider(type),
            name = CurveGalleryCopy.shapeSlider(name, label),
        )
    }
}

/** The equaliser's band the gallery moves, from 0: the bell at 400 Hz. */
private const val SHOWN_BAND = 1
