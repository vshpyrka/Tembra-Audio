package audio.tembra.ui.session

import androidx.compose.runtime.Stable
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.followed
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Project
import audio.tembra.core.project.effect
import audio.tembra.ui.automation.WritingSource

/**
 * The values of the settings that follow a curve, at display rate (feature 015, spec FR-040; research R19). Nothing is
 * read back from the engine: Kotlin holds the same definition of a curve's value as the engine does, so a control's
 * value is the document's curve at the audible place, the place the playhead is drawn at.
 *
 * [valueOf] and [settingsOf] are asked when a screen's state is made and answer null for a setting, or an effect, that
 * has no curve switched on and is not armed: such a control stays as it is today. What they return is read in draw lambdas only (Constitution
 * II's telemetry rule), with the frame's time; a reader looks its curve up again only when the project is another
 * object than at its last read, so a read allocates nothing and costs one search among the curve's points.
 *
 * `kotlin-concurrency-and-flow`: no coroutine and no flow. [project] and [place] are read on the thread that draws,
 * the session's own.
 *
 * `compose-performance`: stable. The session has one for its life, the screens pass it down by identity, and nothing
 * of it is read in composition but the two lookups, whose answers their callers remember.
 */
@Stable
class AutomationTelemetry(
    /**
     * The open project as the listener has it now: the document, and over it what a pass that is being recorded has
     * written and holds (`AutomationRecorder.shown`); null when none is open.
     */
    private val project: () -> Project?,
    /**
     * True for a setting that is armed or that a hand has had in the open pass (contracts/document-and-session.md §6
     * rule 3): its controls are given a value to read although it may follow no curve yet, so that they show the
     * value being written, its return and the working curve without their screen's state being made again.
     */
    private val written: (AutomationTarget) -> Boolean = { false },
    /** What a pass is writing to a setting now (`AutomationRecorder.writing`); null where nothing records. */
    private val writing: (AutomationTarget) -> WritingSource? = { null },
    private val place: AudiblePlace,
) {
    /**
     * The audible place in beats as of a frame's time: where the listener is while the project plays, the stopped
     * playhead otherwise. The session reads the engine at most once for each frame. An interface of its own, so that
     * neither the time nor the place is boxed on the way.
     */
    fun interface AudiblePlace {
        fun beatsAt(frameNanos: Long): Double
    }

    /**
     * The live value of the setting at [target]; null while it has no curve that is on and is not armed or being
     * written, and for an address that does not resolve. A knob whose curve is on is given one although its effect may
     * not be using the setting now (a delay's time while it is synced): the control asks once, when its screen's state
     * is made, and the setting may come into use while the project plays. Until then the reader gives the stored value.
     */
    fun valueOf(target: AutomationTarget): LiveValue? {
        val now = project() ?: return null
        if (now.scale(target) == null) return null
        if (now.automation(target)?.on != true && !written(target)) return null
        return ValueReader(target)
    }

    /**
     * What the lane of [target] draws of the stretch a pass is writing to it (spec FR-035): asked when the lane is
     * composed for an armed setting, read in its draw block. Null where nothing records.
     */
    fun writingOf(target: AutomationTarget): WritingSource? = writing(target)

    /**
     * The live settings of [effect] in the rack of [rack]; null while none of its knobs has a curve that is on, is armed
     * or is being written. As for [valueOf], a knob the effect is not using now counts: its value is the stored one
     * until the effect uses it.
     */
    fun settingsOf(rack: RackTarget, effect: EffectId): LiveSettings? {
        val now = project() ?: return null
        val held = now.effect(rack, effect) ?: return null
        val live = knobsOf(held).any { key ->
            val target = AutomationTarget.EffectKnob(rack, effect, key)
            now.automation(target)?.on == true || written(target)
        }
        if (!live) return null
        return SettingsReader(rack, effect)
    }

    private fun knobsOf(effect: Effect): List<SettingKey> = effect.type?.let { type -> EffectSettings.settingsOf(type).map { SettingKey.of(it) } }.orEmpty()

    /** One setting's value: the curve it follows at the audible place, or its stored value once it follows none. */
    private inner class ValueReader(private val target: AutomationTarget) : LiveValue {
        private var seen: Project? = null
        private var curve: AutomationCurve? = null
        private var scale: SettingScale? = null
        private var stored = 0f

        override fun read(frameNanos: Long): Float {
            val now = project()
            if (now !== seen) look(now)
            val followed = curve
            val on = scale
            return if (followed != null && on != null) followed.valueAt(Beats(place.beatsAt(frameNanos)), on) else stored
        }

        private fun look(now: Project?) {
            seen = now
            curve = now?.followed(target)
            scale = now?.scale(target)
            stored = now?.plain(target) ?: stored
        }
    }

    /** One effect's values: the stored ones, and over them the value of each knob that follows a curve. */
    private inner class SettingsReader(private val rack: RackTarget, private val effect: EffectId) : LiveSettings {
        private var seen: Project? = null
        private var stored = NO_VALUES
        private var count = 0
        private var params = IntArray(0)
        private var curves = arrayOfNulls<AutomationCurve>(0)
        private var scales = arrayOfNulls<SettingScale>(0)

        override fun read(frameNanos: Long, into: FloatArray) {
            val now = project()
            if (now !== seen) look(now)
            stored.copyInto(into, endIndex = minOf(stored.size, into.size))
            if (count == 0) return
            val at = Beats(place.beatsAt(frameNanos))
            for (index in 0 until count) {
                val param = params[index]
                val curve = curves[index]
                val scale = scales[index]
                if (param < into.size && curve != null && scale != null) into[param] = curve.valueAt(at, scale)
            }
        }

        private fun look(now: Project?) {
            seen = now
            count = 0
            val open = now ?: return
            val held = open.effect(rack, effect) ?: return
            val type = held.type ?: return
            stored = held.settings.values(open.timeSignature)
            val knobs = EffectSettings.settingsOf(type)
            if (params.size < knobs.size) {
                params = IntArray(knobs.size)
                curves = arrayOfNulls(knobs.size)
                scales = arrayOfNulls(knobs.size)
            }
            for (setting in knobs) {
                val target = AutomationTarget.EffectKnob(rack, effect, SettingKey.of(setting))
                val curve = open.followed(target) ?: continue
                params[count] = AutomationMapper.parameterOf(type, target) ?: continue
                curves[count] = curve
                scales[count] = EffectSettingScale.of(setting)
                count++
            }
        }
    }

    private companion object {
        val NO_VALUES = FloatArray(0)
    }
}
