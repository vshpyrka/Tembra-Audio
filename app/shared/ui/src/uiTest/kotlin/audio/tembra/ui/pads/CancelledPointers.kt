package audio.tembra.ui.pads

/**
 * Whether this lane's test input can take a pointer away (`cancel()` in `performTouchInput`), declared per platform and
 * never probed silently: Android's does, as a system gesture or a parent that steals the pointer would; the iOS lane's
 * test input sends nothing for it (seen on the iPhone 18 Pro simulator, 2026-12-14). What a pointer taken away does to
 * a tap and to a paint is held on every platform by `StepFieldGesturesTest`; the lanes that can cancel also hold that
 * the field's pointer input passes it on.
 */
internal expect val testInputCancelsPointers: Boolean
