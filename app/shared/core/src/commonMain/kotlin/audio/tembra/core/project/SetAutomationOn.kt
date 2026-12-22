package audio.tembra.core.project

import audio.tembra.core.automation.AutomationTarget

/**
 * A curve's switch (feature 015, spec FR-042): on, the setting follows its curve; off, the curve is kept and the
 * setting is its stored value, which on the way off becomes the curve's value at [at], the playhead's place, so
 * nothing jumps.
 */
data class SetAutomationOn(val target: AutomationTarget, val on: Boolean, val at: Beats) : ProjectEdit
