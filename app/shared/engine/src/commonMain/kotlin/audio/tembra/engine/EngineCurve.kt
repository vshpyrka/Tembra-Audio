package audio.tembra.engine

import audio.tembra.core.automation.TravelLaw

/**
 * One setting's curve as the engine takes it (feature 015, data-model.md §2; `tembra_automation_curve`): [target] is
 * a track's arrangement index 0…63 or [AutomationAudio.MASTER_TARGET], [kind] which of its settings, and for
 * [EngineCurveKind.Effect] the effect's [effect] handle and the parameter's index [param] in it (both 0 otherwise).
 * [law] turns a travel between two points into a value inside [low]…[high], which are in the value's unit and unused
 * by [TravelLaw.Fader]. A curve without points removes the setting's curve ([AutomationAudio.setAutomation] only).
 *
 * Equal when the header is and the points are the same instance (see [EnginePoints]).
 */
data class EngineCurve(
    val target: Int,
    val kind: EngineCurveKind,
    val effect: Int = 0,
    val param: Int = 0,
    val law: TravelLaw,
    val low: Float,
    val high: Float,
    val points: EnginePoints,
)
