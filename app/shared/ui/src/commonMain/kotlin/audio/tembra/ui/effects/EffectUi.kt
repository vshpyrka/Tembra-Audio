package audio.tembra.ui.effects

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.ui.automation.ControlAutomationUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf

/**
 * One effect as its card renders it (feature 013, data-model.md §4; spec FR-016, FR-017): the effect's fields from the
 * document, its place in the rack, and the card's own view state (open or collapsed, the selected band). Immutable: the
 * [settings] are the document's values, which never change in place.
 */
@Immutable
data class EffectUi(
    val id: EffectId,
    /** The effect's place in its rack from 0: the index of the card's tags (`effects.card.<index>`). */
    val index: Int,
    /** Null for an effect of a type this version does not know (spec FR-038): its card offers the moves and Remove only. */
    val type: EffectType?,
    val name: String,
    /** Under the name: "Default", a preset's name or "Custom" (spec FR-062). */
    val caption: String,
    /** The effect's own switch (spec FR-013). */
    val on: Boolean,
    /** Its own switch and the rack's: the card, its curve included, draws dimmed when false and stays editable. */
    val sounds: Boolean,
    /** The card's form (spec FR-017): open with its plot, chips and knobs, or collapsed to its header row. */
    val open: Boolean,
    val settings: EffectSettings,
    /**
     * [settings] with the value of every setting that follows a curve laid over it, the curve's at the session's place
     * (feature 015, spec FR-040; contracts/automation-ui.md §10); null when none of the effect's settings follows one.
     * What the card shows is [shown].
     */
    val followed: EffectSettings? = null,
    /** The equaliser band the chips and knobs edit, from 0; null when none is selected or the effect has no bands. */
    val selectedBand: Int? = null,
    /**
     * The slot of the engine's readings this card's live pictures read, from 0 (a compressor's meter, marker and input
     * level, an equaliser's spectrum, the lit part of a distortion's curve); [NO_WATCH] when it has none.
     */
    val watchSlot: Int = NO_WATCH,
    /** The first card offers no "Move up", the last no "Move down" (spec FR-012). */
    val isFirst: Boolean,
    val isLast: Boolean,
    /** The names of the type's presets in the menu's order, "Default" first (spec FR-061); empty for an unknown effect. */
    val presets: ImmutableList<String> = persistentListOf(),
    /** The preset whose values [settings] hold, which the menu checks; null when they are custom (spec FR-062). */
    val preset: String? = null,
    /**
     * A request to bring this card into view (spec FR-011): 0 when there is none, otherwise a value no earlier request
     * of the rack had, set when "Add effect" added this card. A host keys its effect on it, so the card is scrolled to
     * once per request; the request ends when the host leaves, so a screen shown again is not scrolled a second time.
     */
    val reveal: Int = 0,
    /**
     * True while a knob or a handle of this card is held and has changed it: the plot then follows the settings without
     * a glide (data-model.md §9 "Glide"). False again once every held control of the rack is let go.
     */
    val held: Boolean = false,
    /**
     * What each knob of the card needs for its mark and its menu, by its setting (feature 015, spec FR-008, FR-039);
     * empty where the rack's host offers no automation, and for an effect of an unknown type. A knob whose setting is
     * not named is the knob it was before.
     */
    val automation: ImmutableMap<SettingKey, ControlAutomationUi> = persistentMapOf(),
) {
    /**
     * Whether this card shows the sound that plays through its effect (spec FR-030, FR-073 to FR-076): it is open, its
     * effect sounds, and the effect is one whose plot has such a picture ([EffectType.showsPlayingSound]). Such a card
     * holds one of the engine's reading slots for as long, and [watchSlot] carries it.
     */
    val showsPlayingSound: Boolean get() = open && sounds && type?.showsPlayingSound == true

    /**
     * What the card shows (feature 015, spec FR-040), in its knobs, an equaliser's band rows, its plot and the small
     * picture of a closed card: the values the settings follow where they follow curves, else what is stored,
     * [settings] itself. An edit is built from [settings], never from these: what a curve says at the playhead is not
     * what a hand set.
     */
    val shown: EffectSettings get() = followed ?: settings

    companion object {
        /** [watchSlot] of a card that reads nothing from the engine: one that does not show the playing sound, or a ninth watcher's. */
        const val NO_WATCH = -1
    }
}

/**
 * Whether an open card of this effect shows the sound playing through it (the owner's session of 2026-11-24): the
 * compressor its reduction and the level coming in (spec FR-030, FR-074), the equaliser the spectrum behind its curve
 * (FR-073), the distortion the part of its curve the wave reaches (FR-075). The reverb's and the delay's plots are
 * pictures of time and show nothing live.
 */
internal val EffectType.showsPlayingSound: Boolean
    get() = when (this) {
        EffectType.Compressor, EffectType.ParametricEq, EffectType.Distortion -> true
        EffectType.Reverb, EffectType.Delay -> false
    }
