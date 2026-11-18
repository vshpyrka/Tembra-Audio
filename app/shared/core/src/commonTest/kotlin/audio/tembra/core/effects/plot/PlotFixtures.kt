package audio.tembra.core.effects.plot

import audio.tembra.core.curve.Curve
import audio.tembra.core.curve.SegmentKind
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectFixtures
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.EqSlope
import audio.tembra.core.effects.NoteValue
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.roundToInt

/**
 * The oracle's cases as the settings the plots take (feature 013; contracts/effect-dsp.md "The oracle and the
 * fixtures"): [EffectFixtures] writes an effect's settings as the engine's numbers in the ABI's parameter order, and
 * the plots are tested with the settings classes those numbers stand for.
 */
internal object PlotFixtures {

    /** character, drive, tone, mix, output. */
    fun distortion(values: FloatArray): DistortionSettings = DistortionSettings(
        character = DistortionCharacter.entries[values[0].roundToInt()],
        drive = values[1],
        toneHz = values[2],
        mix = values[3],
        outputDb = values[4],
    )

    /** Four bands of six: on, type, frequency, gain, width, slope. */
    fun eq(values: FloatArray): EqSettings = EqSettings(
        List(EqSettings.BANDS) { band ->
            val at = band * 6
            EqBand(
                on = values[at] >= 0.5f,
                type = EqBandType.entries[values[at + 1].roundToInt()],
                frequencyHz = values[at + 2],
                gainDb = values[at + 3],
                width = values[at + 4],
                slope = EqSlope.entries[values[at + 5].roundToInt()],
            )
        }.toPersistentList(),
    )

    /** threshold, ratio, attack, release, knee, make-up. */
    fun compressor(values: FloatArray): CompressorSettings = CompressorSettings(
        thresholdDb = values[0],
        ratio = values[1],
        attackMs = values[2],
        releaseMs = values[3],
        kneeDb = values[4],
        makeupDb = values[5],
    )

    /** decay, pre-delay, damping, mix. */
    fun reverb(values: FloatArray): ReverbSettings =
        ReverbSettings(decaySeconds = values[0], preDelayMs = values[1], damping = values[2], mix = values[3])

    /** sync, the free time, the note value (by its label in the case), feedback, damping, ping-pong, mix. */
    fun delay(case: EffectFixtures.DelayCase): DelaySettings = DelaySettings(
        sync = case.values[0] >= 0.5f,
        note = NoteValue.entries[EffectFixtures.noteValues.indexOfFirst { it.label == case.note }],
        timeMs = case.values[1],
        feedback = case.values[3],
        damping = case.values[4],
        pingPong = case.values[5] >= 0.5f,
        mix = case.values[6],
    )

    fun tempo(case: EffectFixtures.DelayCase): Tempo = Tempo(case.tempoBpm.roundToInt())

    fun signature(case: EffectFixtures.DelayCase): TimeSignature = TimeSignature.entries.first { it.label == case.signature }

    /** The position of the end point of every segment of [curve], the start point first: the row a curve through points was drawn through. */
    fun joinsOf(curve: Curve): List<Pair<Float, Float>> = buildList {
        if (curve.pointCount == 0) return@buildList
        add(curve.x(0) to curve.y(0))
        for (segment in 0 until curve.segmentCount) {
            val end = curve.endPoint(segment)
            add(curve.x(end) to curve.y(end))
        }
    }

    /** The kind of every segment of [curve], in order. */
    fun kindsOf(curve: Curve): List<SegmentKind> = List(curve.segmentCount) { curve.kind(it) }

    /** The heights of [curve] at nine fractions of every segment, in the order it is drawn: what "falling" is read from. */
    fun heightsAlong(curve: Curve): List<Float> = buildList {
        val point = FloatArray(2)
        for (segment in 0 until curve.segmentCount) {
            for (step in 0..8) {
                curve.pointAt(segment, step / 8f, point)
                add(point[1])
            }
        }
    }
}
