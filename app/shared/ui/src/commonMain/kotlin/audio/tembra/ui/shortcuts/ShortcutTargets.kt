package audio.tembra.ui.shortcuts

/**
 * The scopes that can act now (feature 011): null where the scope's destination is not showing; [mixer] is the focused
 * strip (feature 012), [effects] the focused knob or curve handle of an effect (feature 013) and [pads] the drum
 * sequencer's step field or its screen (feature 014), whichever handles the key.
 */
data class ShortcutTargets(
    val shell: ShellShortcuts? = null,
    val timeline: TimelineShortcuts? = null,
    val tuner: TunerShortcuts? = null,
    val metronome: MetronomeShortcuts? = null,
    val projects: ProjectsShortcuts? = null,
    val mixer: MixerShortcuts? = null,
    val effects: EffectShortcuts? = null,
    val pads: PadsShortcuts? = null,
)
