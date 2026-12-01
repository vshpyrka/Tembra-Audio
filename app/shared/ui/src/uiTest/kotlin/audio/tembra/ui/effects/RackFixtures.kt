package audio.tembra.ui.effects

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectPreset
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.metronome.Tempo
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.TrackId
import audio.tembra.ui.session.EffectTelemetry
import audio.tembra.ui.session.SpectrumTelemetry
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/**
 * The racks and cards the effects' UI tests render (feature 013, T080): the state a rack's owner would hand to the
 * section, built by hand so that every test drives the plain content composables with controlled state.
 */
internal object RackFixtures {
    const val OWNER = "Track 1"
    val Track: RackTarget = RackTarget.Track(TrackId("t1"))

    /** No readings: the cards under test here draw none. */
    val NoTelemetry = EffectTelemetry { _, _ -> }

    /** No bands: the equalisers under test here show no spectrum. */
    val NoSpectrum: SpectrumTelemetry = SpectrumTelemetry.None

    fun id(index: Int): EffectId = EffectId("e$index")

    fun nameOf(type: EffectType?): String = when (type) {
        EffectType.Distortion -> EffectsCopy.distortion
        EffectType.ParametricEq -> EffectsCopy.parametricEq
        EffectType.Compressor -> EffectsCopy.compressor
        EffectType.Reverb -> EffectsCopy.reverb
        EffectType.Delay -> EffectsCopy.delay
        null -> EffectsCopy.unavailableEffect
    }

    /**
     * One card's state: an effect of [type] at [settings] (its defaults unless given), the caption and the presets as
     * the rack's owner derives them. A null [type] is an effect this version does not know.
     */
    fun effect(
        index: Int,
        type: EffectType?,
        open: Boolean = true,
        on: Boolean = true,
        sounds: Boolean = on,
        settings: EffectSettings = EffectSettings.defaultOf(type ?: EffectType.Distortion),
        selectedBand: Int? = null,
        isFirst: Boolean = index == 0,
        isLast: Boolean = true,
        id: EffectId = id(index),
    ): EffectUi {
        val preset = if (type == null) null else EffectPresets.nameOf(settings)
        return EffectUi(
            id = id,
            index = index,
            type = type,
            name = nameOf(type),
            caption = if (type == null) "" else preset ?: EffectsCopy.presetCustom,
            on = on,
            sounds = sounds,
            open = open,
            settings = settings,
            selectedBand = selectedBand,
            isFirst = isFirst,
            isLast = isLast,
            presets = type?.let { EffectPresets.of(it).map(EffectPreset::name).toImmutableList() } ?: persistentListOf(),
            preset = preset,
        )
    }

    /** A rack of [effects] in their order: the places, the ends and what sounds are set from the list and the rack's switch. */
    fun rack(
        effects: List<EffectUi>,
        target: RackTarget = Track,
        on: Boolean = true,
        canUndo: Boolean = false,
        canRedo: Boolean = false,
        tempo: Tempo = Tempo.Default,
        signature: TimeSignature = TimeSignature.Default,
    ): RackUi = RackUi(
        target = target,
        owner = if (target == RackTarget.Master) EffectsCopy.master else OWNER,
        on = on,
        effects = effects.mapIndexed { place, effect ->
            effect.copy(index = place, isFirst = place == 0, isLast = place == effects.lastIndex, sounds = effect.on && on && effect.type != null)
        }.toImmutableList(),
        canAdd = effects.size < MAX,
        canUndo = canUndo,
        canRedo = canRedo,
        tempo = tempo,
        signature = signature,
    )

    /** A rack of one effect of each of [types], the card at [open] open and the others collapsed. */
    fun rackOf(vararg types: EffectType?, open: Int? = 0): RackUi =
        rack(types.mapIndexed { place, type -> effect(place, type, open = place == open) })

    /** A rack holds eight effects (spec FR-009). */
    const val MAX = 8
}
