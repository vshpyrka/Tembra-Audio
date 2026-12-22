package audio.tembra.core.project

import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.curve.Bend

/**
 * Sets the bend of the stretch after point [index] of a setting's curve (feature 015, spec FR-027); null, and the
 * bend that is the straight line, make it straight. One step of the bend handle's drag; the session merges a run of
 * them on one stretch into one undo step.
 */
data class SetAutomationBend(val target: AutomationTarget, val index: Int, val bend: Bend?) : ProjectEdit
