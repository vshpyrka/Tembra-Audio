package audio.tembra.core.project

import audio.tembra.core.automation.AutomationTarget

/**
 * Adds a point to a setting's curve at [beats], with the value the line has there (feature 015, spec FR-019): a
 * stretch it lands on is split so that both parts keep their shape and no value changes. A setting without a curve
 * gains one that is on, with this one point at the setting's stored value. Rejected for a curve that already holds
 * 4 000 points and for a place two points already share.
 */
data class AddAutomationPoint(val target: AutomationTarget, val beats: Beats) : ProjectEdit
