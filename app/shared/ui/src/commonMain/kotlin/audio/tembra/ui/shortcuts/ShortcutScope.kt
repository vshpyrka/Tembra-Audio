package audio.tembra.ui.shortcuts

/**
 * Where a shortcut works (feature 011, data-model.md "Keyboard shortcuts"): [Everywhere] on every destination, the
 * others only while their destination shows; [Mixer] (feature 012) on a focused strip of the mixer sheet, which lives
 * inside the Timeline; [Effects] (feature 013, spec FR-065) on a focused knob or curve handle of an effect, in a
 * track's settings or on the master effects screen, which are the Timeline's too. The order is the shortcut sheet's:
 * everywhere first, then the destinations in navigation order, the mixer and the effects after their Timeline.
 */
enum class ShortcutScope { Everywhere, Timeline, Mixer, Effects, Tuner, Metronome, Projects }
