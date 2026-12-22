package audio.tembra.ui.pads

/** Android's test input sends `ACTION_CANCEL`, which reaches a pointer input as its pointers lifting, already consumed. */
internal actual val testInputCancelsPointers: Boolean = true
