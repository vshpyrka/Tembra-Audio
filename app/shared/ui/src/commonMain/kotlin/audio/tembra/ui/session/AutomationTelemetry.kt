package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.Project
import audio.tembra.core.project.rack

/**
 * The values of the settings that follow a curve, at display rate (feature 015, spec FR-040; research R19). Nothing is
 * read back from the engine: Kotlin holds the same definition of a curve's value as the engine does, so a control's
 * value is the document's curve at the audible place, the place the playhead is drawn at.
 *
 * [valueOf] and [settingsOf] are asked when a screen's state is made and answer null for a setting, or an effect, that
 * follows no curve: such a control stays as it is today. What they return is read in draw lambdas only (Constitution
 * II's telemetry rule), with the frame's time; a reader looks its curve up again only when the project is another
 * object than at its last read, so a read allocates nothing and costs one search among the curve's points.
 *
 * `kotlin-concurrency-and-flow`: no coroutine and no flow. [project] and [place] are read on the thread that draws,
 * the session's own.
 */
class AutomationTelemetry(
    /** The open project as it is now; null when none is open. */
    private val project: () -> Project?,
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

    /** The live value of the setting at [target]; null while it follows no curve. */
    fun valueOf(target: AutomationTarget): LiveValue? {
        val now = project() ?: return null
        if (following(now, target) == null) return null
        return ValueReader(target)
    }

    /** The live settings of [effect] in the rack of [rack]; null while none of its knobs follows a curve. */
    fun settingsOf(rack: RackTarget, effect: EffectId): LiveSettings? {
        val now = project() ?: return null
        val held = now.rack(rack)?.chain?.firstOrNull { it.id == effect } ?: return null
        if (knobsOf(held).none { following(now, AutomationTarget.EffectKnob(rack, effect, it)) != null }) return null
        return SettingsReader(rack, effect)
    }

    /** The curve the setting at [target] follows in [project]: one that is on, of a setting its effect is using. */
    private fun following(project: Project, target: AutomationTarget): AutomationCurve? {
        val curve = project.automation(target)?.takeIf { it.on } ?: return null
        if (target is AutomationTarget.EffectKnob) {
            val effect = project.rack(target.rack)?.chain?.firstOrNull { it.id == target.effect } ?: return null
            val setting = effect.type?.let { target.key.settingOf(it) } ?: return null
            if (!setting.usedBy(effect.settings)) return null
        }
        return curve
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
            curve = now?.let { following(it, target) }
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
            val held = open.rack(rack)?.chain?.firstOrNull { it.id == effect } ?: return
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
                val curve = following(open, target) ?: continue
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
