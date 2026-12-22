package audio.tembra.core.project

import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import kotlinx.collections.immutable.PersistentList

/**
 * Moves points of a setting's curve (feature 015, spec FR-021, FR-024): the points from [first] on are replaced by as
 * many given ones, each with the place, the value and the bend it has afterwards. One step of a drag, of a stepper or
 * of a key; the session merges a run of moves of the same points into one undo step. Rejected when the curve would
 * break a rule afterwards: places out of order, a third point at one place, a value outside the setting's range.
 */
data class MoveAutomationPoints(val target: AutomationTarget, val first: Int, val points: PersistentList<AutomationPoint>) : ProjectEdit
