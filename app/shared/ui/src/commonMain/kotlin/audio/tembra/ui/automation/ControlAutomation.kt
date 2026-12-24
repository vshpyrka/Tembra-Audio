package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.effects.RackTarget
import audio.tembra.ui.effects.EffectUi
import audio.tembra.ui.session.AutomationTelemetry
import audio.tembra.ui.session.LiveSettings
import audio.tembra.ui.session.LiveValue

/**
 * What the controls of one screen share for their automation, beside each control's own [ControlAutomationUi] (feature
 * 015; contracts/automation-ui.md §10): the commands of their menus and their grips, the values a control draws from
 * while the project plays, and the two facts of the moment that decide what a control offers and reads. A screen builds
 * one and hands it down to whatever holds its faders, sliders and knobs; [None] is a screen without automation, whose
 * controls are what they were before.
 */
@Immutable
data class ControlAutomation(
    val callbacks: AutomationCallbacks = AutomationCallbacks.None,
    /** The settings' values as they sound; null where no control reads them. */
    val values: AutomationTelemetry? = null,
    /** The project plays: only then does a control read [values], and only then is a held touch a hand that performs. */
    val playing: Boolean = false,
    /** A count-in or a take runs: no setting is armed (spec FR-038). */
    val locked: Boolean = false,
) {
    /**
     * True where the screen gave commands. Only then do its controls stand in their own menus: a menu whose entries
     * would do nothing is not offered, so a preview or a host without automation shows the controls as they were.
     */
    val offered: Boolean get() = callbacks != AutomationCallbacks.None

    /**
     * The source the control of [control]'s setting draws from: while the project plays and the setting follows a curve
     * or is armed, so that it shows the curve, the value being written and its return (spec FR-040); null at every
     * other time, when the control's value comes through composition. The caller remembers it.
     */
    fun liveOf(control: ControlAutomationUi): LiveValue? = if (playing && (control.on || control.armed)) values?.valueOf(control.target) else null

    /** The source [effect]'s plot draws from: while the project plays and a knob of the effect follows a curve or is armed; null at every other time. The caller remembers it. */
    fun liveOf(rack: RackTarget, effect: EffectUi): LiveSettings? =
        if (playing && effect.automation.values.any { it.on || it.armed }) values?.settingsOf(rack, effect.id) else null

    companion object {
        val None = ControlAutomation()
    }
}

/**
 * Whether this setting follows its curve, as its control is told for its glide (spec FR-042; contracts/automation-ui.md
 * §10): a fader, a slider or a knob glides to the curve's value when this turns from false to true while it is on
 * show, which is the automation going on by its switch, by "Turn on" or by an undo. Null for a setting without a
 * curve: it has no automation to go on, and its control keeps nothing for a glide.
 */
internal val ControlAutomationUi.followsCurve: Boolean?
    get() = if (hasCurve) on else null
