package audio.tembra.ui.designsystem

/**
 * How a [Fader] lies (feature 012; the compact form with feature 014, contracts/pads-ui.md §7):
 *
 * - [Full], the mixer's: upright, a rail with the lit track below the 44 × 28 dp handle and the scale's marks; a
 *   vertical drag moves it.
 * - [Compact], for a row that has no room for an upright fader: a flat bar as wide and as high as the caller makes
 *   it, lit from its start to the value, with a mark at the scale's unity and the readout over it; a horizontal drag
 *   moves it, along the bar's whole width.
 *
 * Everything else is the fader's in both: the scale, the double tap to unity, the wheel, the keys, the semantics.
 */
internal enum class FaderForm { Full, Compact }
