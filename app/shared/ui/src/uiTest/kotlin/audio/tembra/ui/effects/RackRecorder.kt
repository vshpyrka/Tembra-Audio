package audio.tembra.ui.effects

import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings

/**
 * A [RackCallbacks] that writes down what the section and its cards report (feature 013, T080): every call in order
 * as a word in [calls] ("adjust(e0)", "settled", "held(true)"), and the settings an adjustment or a choice carried in
 * [adjusted] and [chosen], so a test asserts the exact values. A handle's return to its defaults is the choice it is,
 * "choose(e0)" in [chosen], with the settings it named in [homed]; a knob's return to the value it holds is
 * "return(e0,drive)" (the setting's wire name) in [returned].
 */
internal class RackRecorder {
    val calls = mutableListOf<String>()
    val adjusted = mutableListOf<Pair<EffectId, EffectSettings>>()
    val chosen = mutableListOf<Pair<EffectId, EffectSettings>>()
    val homed = mutableListOf<Set<SettingKey>>()
    val returned = mutableListOf<Pair<EffectId, SettingKey>>()

    /** What each step of a plot handle's gesture named as moved by the hand; the step itself is among [adjusted]. */
    val handled = mutableListOf<Set<SettingKey>>()

    val callbacks = RackCallbacks(
        onAdd = { calls += "add(${it.wire})" },
        onRemove = { calls += "remove(${it.value})" },
        onMove = { id, direction -> calls += "move(${id.value},$direction)" },
        onEffectOn = { id, on -> calls += "effectOn(${id.value},$on)" },
        onRackOn = { calls += "rackOn($it)" },
        onAdjust = { id, settings ->
            calls += "adjust(${id.value})"
            adjusted += id to settings
        },
        // A step of a handle's gesture is the adjustment it is, with the settings it named.
        onHandle = { id, settings, moved ->
            calls += "adjust(${id.value})"
            adjusted += id to settings
            handled += moved
        },
        onReturn = { id, key ->
            calls += "return(${id.value},${key.name})"
            returned += id to key
        },
        onChoose = { id, settings ->
            calls += "choose(${id.value})"
            chosen += id to settings
        },
        onHome = { id, settings, moved ->
            calls += "choose(${id.value})"
            chosen += id to settings
            homed += moved
        },
        onSettled = { calls += "settled" },
        onStepSettled = { calls += "stepSettled" },
        onPreset = { id, preset -> calls += "preset(${id.value},$preset)" },
        onReset = { calls += "reset(${it.value})" },
        onToggleCard = { calls += "toggle(${it.value})" },
        onSelectBand = { id, band -> calls += "selectBand(${id.value},$band)" },
        onUndo = { calls += "undo" },
        onRedo = { calls += "redo" },
        onHeld = { calls += "held($it)" },
    )
}
