package audio.tembra.core.automation

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.TrackId

/**
 * The address of a setting that can follow a curve (feature 015, spec FR-002; data-model.md §1.4): a track's fader, a
 * track's pan, the master volume, or one knob of one effect. Closed, so every `when` over a target names all four. No
 * address names a switch or a choice (spec FR-003): there is none to name one with.
 */
sealed interface AutomationTarget {

    /** The track or the master the setting belongs to: the row its lane opens on. */
    val owner: RackTarget

    data class TrackVolume(val track: TrackId) : AutomationTarget {
        override val owner: RackTarget get() = RackTarget.Track(track)
    }

    data class TrackPan(val track: TrackId) : AutomationTarget {
        override val owner: RackTarget get() = RackTarget.Track(track)
    }

    data object MasterVolume : AutomationTarget {
        override val owner: RackTarget get() = RackTarget.Master
    }

    /** The knob [key] of the effect [effect] in the rack of [rack]. */
    data class EffectKnob(val rack: RackTarget, val effect: EffectId, val key: SettingKey) : AutomationTarget {
        override val owner: RackTarget get() = rack
    }
}
