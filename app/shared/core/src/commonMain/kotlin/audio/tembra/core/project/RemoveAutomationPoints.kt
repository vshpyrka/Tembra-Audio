package audio.tembra.core.project

import audio.tembra.core.automation.AutomationTarget

/**
 * Removes [count] points of a setting's curve from [first] on (feature 015, spec FR-025); the point before them loses
 * its bend, so the line runs straight across the gap. When none is left the curve is removed, and if it was on the
 * setting's stored value becomes the curve's value at [at], the playhead's place, so nothing jumps.
 */
data class RemoveAutomationPoints(val target: AutomationTarget, val first: Int, val count: Int, val at: Beats) : ProjectEdit
