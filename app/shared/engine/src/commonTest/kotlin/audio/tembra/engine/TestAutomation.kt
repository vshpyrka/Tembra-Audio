package audio.tembra.engine

import audio.tembra.core.automation.TravelLaw

/**
 * Curves for the seam's tests (feature 015): the fake's and the real engine's on both platforms build the same ones,
 * so the fake is held to the refusals the engine makes.
 */
internal object TestAutomation {
    /** `TEMBRA_OK`, `TEMBRA_ERR_STATE` and `TEMBRA_ERR_ARGUMENT`. */
    const val OK = 0
    const val STATE_ERROR = -1
    const val ARGUMENT_ERROR = -3

    /** Points at [beats], each with the same value and travel and a straight stretch after it. */
    fun points(vararg beats: Double, value: Float = 0.5f, travel: Float = 0.5f): EnginePoints = EnginePoints(
        count = beats.size,
        beats = beats,
        values = FloatArray(beats.size) { value },
        travels = FloatArray(beats.size) { travel },
        bendX = FloatArray(beats.size) { 0.5f },
        bendY = FloatArray(beats.size) { 0.5f },
    )

    /** [count] points a quarter of a beat apart, rising and falling between travel 0.25 and 0.75 with a bend on every stretch. */
    fun ramp(count: Int): EnginePoints = EnginePoints(
        count = count,
        beats = DoubleArray(count) { it * 0.25 },
        values = FloatArray(count) { if (it % 2 == 0) 0.25f else 0.75f },
        travels = FloatArray(count) { if (it % 2 == 0) 0.25f else 0.75f },
        bendX = FloatArray(count) { 0.25f },
        bendY = FloatArray(count) { 0.75f },
    )

    fun volume(target: Int, points: EnginePoints = points(0.0, 4.0)): EngineCurve = EngineCurve(target, EngineCurveKind.Volume, law = TravelLaw.Fader, low = 0f, high = 2f, points = points)

    fun pan(target: Int, points: EnginePoints = points(0.0, 4.0)): EngineCurve = EngineCurve(target, EngineCurveKind.Pan, law = TravelLaw.Linear, low = -1f, high = 1f, points = points)

    /** A curve for parameter [param] of the effect [effect]; the range is a frequency's, so the logarithmic law has one above zero. */
    fun knob(target: Int, effect: Int, param: Int, points: EnginePoints = points(0.0, 4.0, value = 1000f)): EngineCurve =
        EngineCurve(target, EngineCurveKind.Effect, effect, param, TravelLaw.Logarithmic, low = 20f, high = 20_000f, points = points)

    /**
     * Curves `tembra_automation_set` refuses by a value alone, each with what is wrong with it: every refusal of
     * contracts/engine-c-abi-v13.md that the seam's types can express (an unknown kind or law cannot be built).
     */
    val refused: List<Pair<String, EngineCurve>> = listOf(
        "a target above the master" to volume(65),
        "a target below zero" to volume(-1),
        "a pan for the master" to pan(AutomationAudio.MASTER_TARGET),
        "a parameter the effect cannot have" to knob(0, effect = 1, param = EffectsAudio.MAX_PARAMS),
        "more than 4 000 points" to volume(0, ramp(AutomationAudio.MAX_POINTS + 1)),
        "places out of order" to volume(0, points(4.0, 2.0)),
        "a third point at one place" to volume(0, points(2.0, 2.0, 2.0)),
        "a place that is no number" to volume(0, points(0.0, Double.NaN)),
        "a place that is not finite" to volume(0, points(0.0, Double.POSITIVE_INFINITY)),
        "a value that is not finite" to volume(0, points(0.0, 4.0, value = Float.POSITIVE_INFINITY)),
        "a travel that is no number" to volume(0, points(0.0, 4.0, travel = Float.NaN)),
        "a travel above one" to volume(0, points(0.0, 4.0, travel = 1.5f)),
        "a bend outside the square" to volume(0, EnginePoints(1, doubleArrayOf(0.0), floatArrayOf(1f), floatArrayOf(0.5f), floatArrayOf(-0.1f), floatArrayOf(0.5f))),
        "a range that is not finite" to pan(0).copy(high = Float.NaN),
        "a logarithmic range that reaches zero" to knob(0, effect = 1, param = 0).copy(low = 0f),
    )
}
