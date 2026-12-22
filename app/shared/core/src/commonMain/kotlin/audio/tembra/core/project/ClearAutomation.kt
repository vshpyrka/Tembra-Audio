package audio.tembra.core.project

import audio.tembra.core.automation.AutomationTarget

/**
 * "Clear automation" (feature 015, spec FR-044): the setting's curve is removed; if it was on, the setting's stored
 * value becomes the curve's value at [at], the playhead's place.
 */
data class ClearAutomation(val target: AutomationTarget, val at: Beats) : ProjectEdit
