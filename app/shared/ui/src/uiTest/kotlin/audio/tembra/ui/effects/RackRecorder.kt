package audio.tembra.ui.effects

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings

/**
 * A [RackCallbacks] that writes down what the section and its cards report (feature 013, T080): every call in order
 * as a word in [calls] ("adjust(e0)", "settled", "held(true)"), and the settings an adjustment or a choice carried in
 * [adjusted] and [chosen], so a test asserts the exact values.
 */
internal class RackRecorder {
    val calls = mutableListOf<String>()
    val adjusted = mutableListOf<Pair<EffectId, EffectSettings>>()
    val chosen = mutableListOf<Pair<EffectId, EffectSettings>>()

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
        onChoose = { id, settings ->
            calls += "choose(${id.value})"
            chosen += id to settings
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
